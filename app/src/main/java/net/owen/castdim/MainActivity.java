// CastDim: local settings and recovery UI, implemented with platform widgets only.
// All user-visible text comes from resources: values/ is English, values-zh is Chinese.
package net.owen.castdim;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int INK = Color.rgb(25, 43, 40);
    private static final int SUB = Color.rgb(91, 110, 106);
    private static final int GREEN = Color.rgb(23, 104, 91);
    private TextView state;
    private TextView detail;
    private TextView diagnostic;
    private Button start;
    private boolean updating;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(26), dp(30), dp(26), dp(32));
        scroll.addView(root);
        setContentView(scroll);

        label(root, getString(R.string.brand_version), 12, GREEN, false);
        label(root, getString(R.string.app_name), 32, INK, true);
        label(root, getString(R.string.tagline), 16, SUB, false);
        gap(root, 24);
        LinearLayout card = card(root);
        label(card, getString(R.string.section_status), 12, SUB, false);
        state = label(card, getString(R.string.state_waiting), 21, INK, true);
        detail = label(card, "", 14, SUB, false);
        gap(root, 16);

        button(root, getString(R.string.btn_grant), false, () -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            launch(intent);
        });
        start = button(root, getString(R.string.btn_start), true, () -> {
            if (!Settings.System.canWrite(this)) {
                toast(getString(R.string.toast_need_permission));
                return;
            }
            BrightnessState.prefs(this).edit().putBoolean("enabled", true).putBoolean("paused", false)
                    .remove("error").commit();
            sendService(DimService.RESUME);
        });
        button(root, getString(R.string.btn_pause), false, () -> {
            if (DimService.running) sendService(DimService.PAUSE);
            else toast(BrightnessState.restore(this)
                    ? getString(R.string.toast_restored) : getString(R.string.toast_grant_again));
            refresh();
        });
        button(root, getString(R.string.btn_stop), false, () -> {
            BrightnessState.prefs(this).edit().putBoolean("enabled", false).putBoolean("paused", false).commit();
            stopService(new Intent(this, DimService.class));
            boolean ok = BrightnessState.restore(this);
            toast(ok ? getString(R.string.toast_stopped) : getString(R.string.toast_stop_failed));
            refresh();
        });

        gap(root, 20);
        LinearLayout options = card(root);
        label(options, getString(R.string.section_options), 17, INK, true);
        Switch boot = new Switch(this);
        boot.setText(getString(R.string.option_boot));
        boot.setTextColor(INK);
        boot.setTextSize(15);
        boot.setPadding(0, dp(12), 0, dp(12));
        boot.setChecked(BrightnessState.prefs(this).getBoolean("boot", false));
        options.addView(boot);
        boot.setOnCheckedChangeListener((view, checked) ->
                BrightnessState.prefs(this).edit().putBoolean("boot", checked).apply());
        label(options, getString(R.string.option_boot_hint), 13, SUB, false);
        gap(options, 12);
        Switch compatibility = new Switch(this);
        compatibility.setText(getString(R.string.option_compat));
        compatibility.setTextColor(INK);
        compatibility.setTextSize(15);
        compatibility.setChecked(BrightnessState.prefs(this).getBoolean("compatibility", false));
        options.addView(compatibility);
        compatibility.setOnCheckedChangeListener((view, checked) -> {
            BrightnessState.prefs(this).edit().putBoolean("compatibility", checked).apply();
            if (DimService.running) sendService("net.owen.castdim.REFRESH");
        });
        label(options, getString(R.string.option_compat_hint), 13, SUB, false);
        button(options, getString(R.string.btn_app_settings), false,
                () -> launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));

        gap(root, 20);
        LinearLayout notes = card(root);
        label(notes, getString(R.string.section_notes), 17, INK, true);
        label(notes, getString(R.string.notes_body), 14, SUB, false);

        gap(root, 20);
        LinearLayout debug = card(root);
        label(debug, getString(R.string.section_diagnostics), 17, INK, true);
        label(debug, getString(R.string.diagnostics_hint), 13, SUB, false);
        diagnostic = label(debug, "", 12, SUB, false);
        diagnostic.setTextIsSelectable(true);
        button(debug, getString(R.string.btn_refresh), false, this::refresh);
        button(debug, getString(R.string.btn_share), false, () -> {
            Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, getString(R.string.app_name) + "\n"
                            + Build.MANUFACTURER + " " + Build.MODEL + " / API " + Build.VERSION.SDK_INT
                            + "\n" + state.getText() + "\n" + diagnostic.getText());
            launch(Intent.createChooser(intent, getString(R.string.share_title)));
        });
        label(root, getString(R.string.footer), 12, SUB, false);
    }

    @Override protected void onResume() {
        super.onResume();
        BrightnessState.prefs(this).registerOnSharedPreferenceChangeListener(this);
        if (!DimService.running) BrightnessState.restore(this);
        refresh();
    }

    @Override protected void onPause() {
        BrightnessState.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (!updating) refresh();
    }

    private void refresh() {
        if (state == null) return;
        updating = true;
        SharedPreferences p = BrightnessState.prefs(this);
        boolean permission = Settings.System.canWrite(this);
        // The service stores a status code, not a sentence, so switching the system
        // language re-renders it in the new locale instead of showing stale text.
        state.setText(!permission ? getString(R.string.state_need_permission) : DimService.running
                ? DimService.statusText(this, p.getString("status", DimService.STATUS_CHECKING))
                : getString(R.string.status_not_running));
        String error = p.getString("error", "");
        detail.setText((permission ? getString(R.string.detail_permission_ok)
                : getString(R.string.detail_permission_missing))
                + (BrightnessState.active(this) ? "\n" + getString(R.string.detail_snapshot_saved)
                : "\n" + getString(R.string.detail_no_change))
                + (error.isEmpty() ? "" : "\n" + error));
        start.setText(DimService.running ? getString(R.string.btn_start_running) : getString(R.string.btn_start));
        diagnostic.setText(getString(R.string.diagnostics_device,
                Build.MODEL, Build.VERSION.SDK_INT)
                + "\n" + getString(R.string.diagnostics_hdmi,
                        DimService.running
                                ? getString(p.getBoolean("hdmi", false)
                                        ? R.string.hdmi_connected : R.string.hdmi_not_reported)
                                : getString(R.string.hdmi_not_running))
                + "\n\n" + DisplayProbe.diagnostics(this));
        updating = false;
    }

    private void sendService(String action) {
        try { startForegroundService(new Intent(this, DimService.class).setAction(action)); }
        catch (RuntimeException e) {
            toast(getString(R.string.error_service_start, e.getClass().getSimpleName()));
        }
        refresh();
    }

    private void launch(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) { toast(getString(R.string.error_no_settings_page)); }
    }

    private TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(3), 1.08f);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        parent.addView(view, params);
        return view;
    }

    private Button button(LinearLayout parent, String text, boolean primary, Runnable action) {
        Button view = new Button(this);
        view.setText(text);
        view.setTextSize(15);
        view.setAllCaps(false);
        view.setTextColor(primary ? Color.WHITE : GREEN);
        view.setBackgroundTintList(null);
        GradientDrawable background = new GradientDrawable();
        background.setColor(primary ? GREEN : Color.WHITE);
        background.setCornerRadius(dp(12));
        if (!primary) background.setStroke(dp(1), Color.rgb(215, 226, 223));
        view.setBackground(background);
        view.setMinHeight(dp(52));
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        parent.addView(view, params);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(20), dp(20), dp(20), dp(16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.WHITE);
        background.setCornerRadius(dp(18));
        view.setBackground(background);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private void gap(LinearLayout parent, int height) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height)));
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
