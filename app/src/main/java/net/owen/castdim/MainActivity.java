// CastDim: local settings and recovery UI, implemented with platform widgets only.
package net.owen.castdim;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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

        label(root, "CAST DIM  /  1.0", 12, GREEN, false);
        label(root, "投屏省电", 32, INK, true);
        label(root, "大屏照常使用，平板自动调暗。", 16, SUB, false);
        gap(root, 24);
        LinearLayout card = card(root);
        label(card, "连接状态", 12, SUB, false);
        state = label(card, "等待开启", 21, INK, true);
        detail = label(card, "", 14, SUB, false);
        gap(root, 16);

        button(root, "① 授权修改系统设置", false, () -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            launch(intent);
        });
        start = button(root, "② 开启自动监听", true, () -> {
            if (!Settings.System.canWrite(this)) {
                toast("请先允许本应用修改系统设置");
                return;
            }
            BrightnessState.prefs(this).edit().putBoolean("enabled", true).putBoolean("paused", false)
                    .remove("error").commit();
            sendService(DimService.RESUME);
        });
        button(root, "恢复亮度并暂停本次投屏", false, () -> {
            if (DimService.running) sendService(DimService.PAUSE);
            else toast(BrightnessState.restore(this) ? "亮度已恢复" : "请先重新授予修改系统设置权限");
            refresh();
        });
        button(root, "停止监听并恢复亮度", false, () -> {
            BrightnessState.prefs(this).edit().putBoolean("enabled", false).putBoolean("paused", false).commit();
            stopService(new Intent(this, DimService.class));
            boolean ok = BrightnessState.restore(this);
            toast(ok ? "已停止，原亮度已恢复" : "恢复失败，请重新授权后再点此按钮");
            refresh();
        });

        gap(root, 20);
        LinearLayout options = card(root);
        label(options, "运行设置", 17, INK, true);
        Switch boot = new Switch(this);
        boot.setText("开机后尝试恢复监听");
        boot.setTextColor(INK);
        boot.setTextSize(15);
        boot.setPadding(0, dp(12), 0, dp(12));
        boot.setChecked(BrightnessState.prefs(this).getBoolean("boot", false));
        options.addView(boot);
        boot.setOnCheckedChangeListener((view, checked) ->
                BrightnessState.prefs(this).edit().putBoolean("boot", checked).apply());
        label(options, "仅在你开启过监听后生效。华为系统可能限制自启动，需要允许应用后台活动。", 13, SUB, false);
        gap(options, 12);
        Switch compatibility = new Switch(this);
        compatibility.setText("外屏识别兼容模式");
        compatibility.setTextColor(INK);
        compatibility.setTextSize(15);
        compatibility.setChecked(BrightnessState.prefs(this).getBoolean("compatibility", false));
        options.addView(compatibility);
        compatibility.setOnCheckedChangeListener((view, checked) -> {
            BrightnessState.prefs(this).edit().putBoolean("compatibility", checked).apply();
            if (DimService.running) sendService("net.owen.castdim.REFRESH");
        });
        label(options, "有线投屏未识别时再开启：会同时识别其他演示外屏，可能包含无线投屏。", 13, SUB, false);
        button(options, "打开本应用系统设置", false,
                () -> launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));

        gap(root, 20);
        LinearLayout notes = card(root);
        label(notes, "使用须知", 17, INK, true);
        label(notes, "接入外屏：保存原亮度与自动亮度状态，再调至最低。\n断开外屏：自动恢复。暂停仅针对本次连接，拔线后重新接入会继续自动调暗。\n\n最低亮度不等于熄屏；不会锁屏，也不会覆盖黑色画面。若原来开启自动亮度，恢复后由系统按环境光重新调节。\n\n请在华为应用启动管理中允许后台活动，并保留通知。强行停止或系统杀进程后，无法保证及时恢复；重新打开应用可恢复。卸载前请先停止监听并恢复亮度。", 14, SUB, false);
        gap(root, 20);
        LinearLayout debug = card(root);
        label(debug, "显示器诊断", 17, INK, true);
        label(debug, "若插线后没有自动调暗，接着显示器刷新，并把诊断信息发给开发者。", 13, SUB, false);
        diagnostic = label(debug, "", 12, SUB, false);
        diagnostic.setTextIsSelectable(true);
        button(debug, "刷新诊断", false, this::refresh);
        button(debug, "分享诊断信息", false, () -> {
            Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "投屏省电 1.0\n" + android.os.Build.MANUFACTURER + " "
                            + android.os.Build.MODEL + " / API " + android.os.Build.VERSION.SDK_INT
                            + "\n" + state.getText() + "\n" + diagnostic.getText());
            launch(Intent.createChooser(intent, "分享诊断"));
        });
        label(root, "本地运行 · 不联网 · 无广告 · 无 Root", 12, SUB, false);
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
        state.setText(!permission ? "需要设置权限" : DimService.running
                ? p.getString("status", "正在检查连接…") : "监听未运行");
        String error = p.getString("error", "");
        detail.setText((permission ? "系统设置权限已允许" : "请点击下方第一个按钮完成授权")
                + (BrightnessState.active(this) ? "\n已保存原始亮度，待恢复" : "\n未修改亮度 / 已完成恢复")
                + (error.isEmpty() ? "" : "\n" + error));
        start.setText(DimService.running ? "继续 / 重新检查外屏" : "② 开启自动监听");
        diagnostic.setText("设备：" + android.os.Build.MODEL + " / API " + android.os.Build.VERSION.SDK_INT
                + "\nHDMI 连接广播：" + (DimService.running ? (p.getBoolean("hdmi", false) ? "已连接" : "未报告连接") : "监听未启动")
                + "\n\n" + DisplayProbe.diagnostics(this));
        updating = false;
    }

    private void sendService(String action) {
        try { startForegroundService(new Intent(this, DimService.class).setAction(action)); }
        catch (RuntimeException e) { toast("系统不允许启动服务：" + e.getClass().getSimpleName()); }
        refresh();
    }

    private void launch(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) { toast("系统未提供此入口，请手动前往系统设置"); }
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
