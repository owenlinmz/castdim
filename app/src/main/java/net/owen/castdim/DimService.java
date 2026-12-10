// CastDim: event-driven foreground listener; no wake lock, polling or network.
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

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        paused = BrightnessState.prefs(this).getBoolean("paused", false);
        hadExternal = BrightnessState.prefs(this).getBoolean("external", false);
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "投屏连接监听", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("接入外屏时调暗平板，断开后恢复；不锁屏、不影响外屏画面。");
        manager.createNotificationChannel(channel);
        startForeground(NOTIFICATION, notification("正在检查外接显示器"));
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
        String state;
        if (!Settings.System.canWrite(this)) {
            state = "缺少修改系统设置权限，请打开应用授权";
        } else if (paused || !external || failed) {
            boolean restored = BrightnessState.restore(this);
            state = !restored ? "恢复未完成，请打开应用重试" : failed ? "调暗失败，已尝试恢复；点继续重试"
                    : paused ? "已暂停，亮度已恢复" : "监听中 · 等待有线外接屏";
        } else if (BrightnessState.dim(this)) {
            state = "投屏中 · 平板已调至最低亮度";
        } else {
            failed = true;
            boolean restored = BrightnessState.restore(this);
            state = restored ? "调暗失败，已恢复；点继续重试" : "调暗失败且恢复未完成，请打开应用";
        }
        BrightnessState.prefs(this).edit().putString("status", state).putBoolean("external", external)
                .putBoolean("hdmi", hdmi).apply();
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(state));
    }

    private Notification notification(String state) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause = PendingIntent.getService(this, 1,
                new Intent(this, DimService.class).setAction(paused || failed ? RESUME : PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, DimService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(net.owen.castdim.R.drawable.ic_cast)
                .setContentTitle("投屏省电").setContentText(state).setContentIntent(open)
                .setStyle(new Notification.BigTextStyle().bigText(state)).setOngoing(true)
                .setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(null, paused || failed ? "继续" : "恢复并暂停", pause).build())
                .addAction(new Notification.Action.Builder(null, "停止并恢复", stop).build()).build();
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
