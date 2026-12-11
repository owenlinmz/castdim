// CastDim: event-driven foreground listener; no wake lock, polling or network.
// User-visible text comes from resources; the persisted status is a code, not a sentence,
// so a system language change is picked up on the next render instead of showing stale text.
package net.owen.castdim;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

public final class DimService extends Service implements DisplayManager.DisplayListener {
    static final String STOP = "net.owen.castdim.STOP";
    static final String PAUSE = "net.owen.castdim.PAUSE";
    static final String RESUME = "net.owen.castdim.RESUME";

    static final String STATUS_CHECKING = "checking";
    static final String STATUS_PERMISSION = "permission";
    static final String STATUS_RESTORE_INCOMPLETE = "restore_incomplete";
    static final String STATUS_FAILED = "failed";
    static final String STATUS_PAUSED = "paused";
    static final String STATUS_LISTENING = "listening";
    static final String STATUS_DIMMED = "dimmed";
    static final String STATUS_FAILED_INCOMPLETE = "failed_incomplete";

    private static final String HDMI = "android.intent.action.HDMI_PLUGGED";
    private static final String CHANNEL = "cast_monitor";
    private static final int NOTIFICATION = 41;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean hdmi;
    private boolean paused;
    private boolean hadExternal;
    private boolean failed;
    private DisplayManager displays;
    private final Runnable evaluate = this::evaluateNow;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (HDMI.equals(intent.getAction())) {
                hdmi = intent.getBooleanExtra("state", false);
                schedule();
            } else if (Intent.ACTION_SHUTDOWN.equals(intent.getAction())) {
                BrightnessState.restore(context);
            }
        }
    };

    static boolean running;

    static String statusText(Context context, String code) {
        int id;
        if (STATUS_PERMISSION.equals(code)) id = R.string.status_permission;
        else if (STATUS_RESTORE_INCOMPLETE.equals(code)) id = R.string.status_restore_incomplete;
        else if (STATUS_FAILED.equals(code)) id = R.string.status_failed;
        else if (STATUS_PAUSED.equals(code)) id = R.string.status_paused;
        else if (STATUS_LISTENING.equals(code)) id = R.string.status_listening;
        else if (STATUS_DIMMED.equals(code)) id = R.string.status_dimmed;
        else if (STATUS_FAILED_INCOMPLETE.equals(code)) id = R.string.status_failed_incomplete;
        else id = R.string.status_checking;
        return context.getString(id);
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        paused = BrightnessState.prefs(this).getBoolean("paused", false);
        hadExternal = BrightnessState.prefs(this).getBoolean("external", false);
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_desc));
        manager.createNotificationChannel(channel);
        startForeground(NOTIFICATION, notification(statusText(this, STATUS_CHECKING)));
        displays = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        displays.registerDisplayListener(this, handler);
        IntentFilter filter = new IntentFilter(HDMI);
        filter.addAction(Intent.ACTION_SHUTDOWN);
        Intent sticky = registerReceiver(receiver, filter);
        if (sticky != null && HDMI.equals(sticky.getAction())) hdmi = sticky.getBooleanExtra("state", false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            BrightnessState.prefs(this).edit().putBoolean("enabled", false).putBoolean("paused", false).commit();
            BrightnessState.restore(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (PAUSE.equals(action)) {
            paused = true;
            BrightnessState.prefs(this).edit().putBoolean("paused", true).commit();
        } else if (RESUME.equals(action)) {
            paused = false;
            failed = false;
            BrightnessState.prefs(this).edit().putBoolean("paused", false).remove("error").commit();
        }
        if (!BrightnessState.prefs(this).getBoolean("enabled", false)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        schedule();
        return START_STICKY;
    }

    private void schedule() {
        handler.removeCallbacks(evaluate);
        // Coalesce display renegotiation without holding a CPU wake lock.
        handler.postDelayed(evaluate, 700);
    }

    private void evaluateNow() {
        boolean external = DisplayProbe.connected(this, hdmi);
        if (!external && hadExternal) {
            paused = false;
            failed = false;
            BrightnessState.prefs(this).edit().putBoolean("paused", false).apply();
        }
        hadExternal = external;
        String status;
        if (!Settings.System.canWrite(this)) {
            status = STATUS_PERMISSION;
        } else if (paused || !external || failed) {
            boolean restored = BrightnessState.restore(this);
            status = !restored ? STATUS_RESTORE_INCOMPLETE : failed ? STATUS_FAILED
                    : paused ? STATUS_PAUSED : STATUS_LISTENING;
        } else if (BrightnessState.dim(this)) {
            status = STATUS_DIMMED;
        } else {
            failed = true;
            boolean restored = BrightnessState.restore(this);
            status = restored ? STATUS_FAILED : STATUS_FAILED_INCOMPLETE;
        }
        BrightnessState.prefs(this).edit().putString("status", status).putBoolean("external", external)
                .putBoolean("hdmi", hdmi).apply();
        getSystemService(NotificationManager.class).notify(NOTIFICATION,
                notification(statusText(this, status)));
    }

    private Notification notification(String state) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause = PendingIntent.getService(this, 1,
                new Intent(this, DimService.class).setAction(paused || failed ? RESUME : PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, DimService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_cast)
                .setContentTitle(getString(R.string.app_name)).setContentText(state).setContentIntent(open)
                .setStyle(new Notification.BigTextStyle().bigText(state)).setOngoing(true)
                .setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(null,
                        getString(paused || failed ? R.string.action_resume : R.string.action_pause), pause).build())
                .addAction(new Notification.Action.Builder(null, getString(R.string.action_stop), stop).build())
                .build();
    }

    @Override public void onDisplayAdded(int id) { schedule(); }
    @Override public void onDisplayRemoved(int id) { schedule(); }
    @Override public void onDisplayChanged(int id) { schedule(); }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (displays != null) displays.unregisterDisplayListener(this);
        unregisterReceiver(receiver);
        BrightnessState.restore(this);
        running = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
