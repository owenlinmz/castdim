// CastDim: public display enumeration plus HDMI broadcasts; no USB attach heuristic.
package net.owen.castdim;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import java.util.Locale;
import java.util.regex.Pattern;

final class DisplayProbe {
    // Display type is not a public API on the target system. Use diagnostic text only
    // as a best-effort supplement to the HDMI broadcast, never as a guaranteed API.
    private static final Pattern WIRED = Pattern.compile("\\btype[ =]+(?:HDMI|EXTERNAL)\\b", Pattern.CASE_INSENSITIVE);

    static boolean connected(Context c, boolean hdmi) {
        if (hdmi) return true;
        DisplayManager manager = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        boolean compatibility = BrightnessState.prefs(c).getBoolean("compatibility", false);
        for (Display d : manager.getDisplays()) {
            if (d.getDisplayId() == Display.DEFAULT_DISPLAY || !d.isValid()) continue;
            String info = d.toString();
            if (WIRED.matcher(info).find()) return true;
            String name = d.getName().toLowerCase(Locale.ROOT);
            if (name.contains("hdmi") || name.contains("displayport")) return true;
            if (compatibility && (d.getFlags() & Display.FLAG_PRESENTATION) != 0) return true;
        }
        return false;
    }

    static String diagnostics(Context c) {
        StringBuilder text = new StringBuilder();
        DisplayManager manager = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        for (Display d : manager.getDisplays()) {
            text.append("ID ").append(d.getDisplayId()).append(" · ").append(d.getName())
                    .append("\n").append(d.toString()).append("\n\n");
        }
        return text.toString();
    }
}
