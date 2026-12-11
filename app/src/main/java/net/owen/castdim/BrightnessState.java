// CastDim: persist the pre-projection state before touching system brightness.
package net.owen.castdim;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

final class BrightnessState {
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("cast_dim", Context.MODE_PRIVATE);
    }

    static boolean active(Context c) { return prefs(c).getBoolean("snapshot", false); }

    static boolean dim(Context c) {
        if (!Settings.System.canWrite(c)) return false;
        SharedPreferences p = prefs(c);
        try {
            if (!active(c)) {
                int value = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
                int mode = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE);
                if (!p.edit().putInt("original_value", value).putInt("original_mode", mode)
                        .putBoolean("snapshot", true).putBoolean("dim_applied", false).commit()) return false;
            }
            if (p.getBoolean("dim_applied", false)) return true;
            boolean manual = Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            if (!manual) return false;
            // Zero requests the device's supported minimum; this is not display power-off.
            boolean value = Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 0);
            if (value) p.edit().putBoolean("dim_applied", true).commit();
            return value;
        } catch (RuntimeException | Settings.SettingNotFoundException e) {
            p.edit().putString("error",
                    c.getString(R.string.error_brightness, e.getClass().getSimpleName())).apply();
            return false;
        }
    }

    static boolean restore(Context c) {
        if (!active(c)) return true;
        if (!Settings.System.canWrite(c)) return false;
        SharedPreferences p = prefs(c);
        try {
            boolean value = Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                    p.getInt("original_value", 100));
            // Restore the mode last: automatic brightness may immediately choose a new value.
            boolean mode = Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    p.getInt("original_mode", Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL));
            if (value && mode) return p.edit().remove("snapshot").remove("dim_applied")
                    .remove("original_value").remove("original_mode").commit();
        } catch (RuntimeException e) {
            p.edit().putString("error",
                    c.getString(R.string.error_restore, e.getClass().getSimpleName())).apply();
        }
        return false;
    }
}
