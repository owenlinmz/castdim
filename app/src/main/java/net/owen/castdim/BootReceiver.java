// CastDim: best-effort restart after user-enabled monitoring; never bypass force-stop.
package net.owen.castdim;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        // A previous abnormal exit must not leave the tablet at minimum brightness.
        BrightnessState.restore(context);
        if (BrightnessState.prefs(context).getBoolean("enabled", false)
                && (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())
                || BrightnessState.prefs(context).getBoolean("boot", false))) {
            try {
                context.startForegroundService(new Intent(context, DimService.class));
            } catch (RuntimeException e) {
                BrightnessState.prefs(context).edit()
                        .putString("error", context.getString(R.string.error_boot_blocked)).apply();
            }
        }
    }
}
