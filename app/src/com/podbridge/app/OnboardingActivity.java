package com.podbridge.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.ui.BatteryRingView;
import com.podbridge.app.ui.StageWavesView;
import com.podbridge.app.ui.Ui;

/** Three-step first-run flow: welcome → permissions → connect. */
public final class OnboardingActivity extends Activity {
    private static final String KEY_DONE = "onboarding.done";
    private static final int REQ_PERMS = 71;

    private boolean replay;
    private int step = 0;
    private FrameLayout root;
    private LinearLayout content;
    private LinearLayout dots;
    private TextView primaryBtn;
    private TextView secondaryBtn;
    private TextView skipBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            replay = getIntent() != null && getIntent().getBooleanExtra("replay", false);
            buildRoot();
            applyBars();
            renderStep(false);
        } catch (Throwable t) {
            PodApp.report(this, "onboarding", t);
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (root != null && step == 1) renderStep(false);
    }

    @Override
    public void onBackPressed() {
        if (step > 0) {
            step--;
            renderStep(true);
            return;
        }
        super.onBackPressed();
    }

    private static int blend(int from, int to, float t) {
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.rgb(r, g, b);
    }

    private boolean night() {
        return (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyBars() {
        try {
            Window w = getWindow();
            w.setStatusBarColor(getColor(R.color.bg));
            w.setNavigationBarColor(getColor(R.color.bg));
            WindowInsetsController wic = w.getInsetsController();
            if (wic != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                wic.setSystemBarsAppearance(night() ? 0 : mask, mask);
            }
        } catch (Throwable ignored) {
        }
    }

    private void buildRoot() {
        root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        int bg = getColor(R.color.bg);
        int accent = Ui.accentColor(this);
        GradientDrawable bgd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                blend(bg, accent, night() ? 0.16f : 0.10f),
                bg,
                blend(bg, accent, night() ? 0.08f : 0.05f)
        });
        root.setBackground(bgd);

        LinearLayout column = Ui.column(this);
        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 4));
        TextView brand = Ui.text(this, "◆ " + getString(R.string.app_name), 14, accent, true);
        brand.setLetterSpacing(0.06f);
        brand.setPadding(Ui.dp(this, 11), Ui.dp(this, 5), Ui.dp(this, 11), Ui.dp(this, 5));
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(Ui.accentSoftColor(this));
        bb.setCornerRadius(Ui.dp(this, 12));
        brand.setBackground(bb);
        top.addView(brand);
        TextView spacer = new TextView(this);
        top.addView(spacer, Ui.weight());
        skipBtn = Ui.text(this, "跳过", 14, getColor(R.color.sub), false);
        skipBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        Ui.clickable(skipBtn, () -> finishTo(0));
        top.addView(skipBtn);
        column.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), Ui.dp(this, 12));
        sv.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = Ui.column(this);
        bottom.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 16));
        dots = Ui.row(this);
        dots.setGravity(Gravity.CENTER);
        bottom.addView(dots, Ui.matchWrap());
        primaryBtn = Ui.button(this, "开始", true);
        primaryBtn.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        primaryBtn.setTextSize(16);
        Ui.clickable(primaryBtn, () -> {
            if (step < 2) {
                step++;
                renderStep(true);
            } else {
                finishTo(2);
            }
        });
        LinearLayout.LayoutParams plp = Ui.matchWrap();
        plp.topMargin = Ui.dp(this, 12);
        bottom.addView(primaryBtn, plp);
        secondaryBtn = Ui.text(this, "", 14, Ui.accentColor(this), true);
        secondaryBtn.setGravity(Gravity.CENTER);
        secondaryBtn.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        Ui.clickable(secondaryBtn, () -> {
            if (step == 1) {
                step = 2;
                renderStep(true);
            } else {
                finishTo(0);
            }
        });
        bottom.addView(secondaryBtn, Ui.matchWrap());
        column.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

    }

    private void renderStep(boolean animate) {
        content.removeAllViews();
        dots.removeAllViews();
        skipBtn.setText(replay ? "关闭" : "跳过");
        skipBtn.setVisibility(step == 2 && !replay ? View.GONE : View.VISIBLE);
        if (step == 0) buildWelcomeStep();
        else if (step == 1) buildPermissionStep();
        else buildConnectStep();
        buildDots();
        if (animate) {
            content.setAlpha(0f);
            content.setTranslationY(Ui.dp(this, 14));
            content.animate().alpha(1f).translationY(0f).setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
    }

    private void buildDots() {
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(i == step ? Ui.accentColor(this) : (getColor(R.color.sub) & 0x00FFFFFF) | 0x55000000);
            gd.setCornerRadius(Ui.dp(this, 4));
            dot.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, i == step ? 22 : 7), Ui.dp(this, 7));
            lp.setMarginStart(Ui.dp(this, 4));
            lp.setMarginEnd(Ui.dp(this, 4));
            dots.addView(dot, lp);
        }
    }

    private void buildWelcomeStep() {
        FrameLayout stage = new FrameLayout(this);
        int card = getColor(R.color.card);
        int accent = Ui.accentColor(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                blend(card, accent, night() ? 0.34f : 0.20f),
                blend(card, accent, night() ? 0.14f : 0.07f),
                card
        });
        bg.setCornerRadius(Ui.dp(this, 30));
        bg.setStroke(Ui.dp(this, 1), blend(card, accent, 0.22f));
        stage.setBackground(bg);
        StageWavesView waves = new StageWavesView(this);
        stage.addView(waves, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        BatteryRingView ring = new BatteryRingView(this);
        ring.set(88, false);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 150), Gravity.CENTER);
        stage.addView(ring, rlp);
        content.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 240)));

        TextView kicker = Ui.text(this, "TINGLAN · 2.0", 10.5f, accent, true);
        kicker.setTypeface(Typeface.MONOSPACE);
        kicker.setLetterSpacing(0.14f);
        LinearLayout.LayoutParams klp = Ui.matchWrap();
        klp.topMargin = Ui.dp(this, 26);
        content.addView(kicker, klp);
        TextView title = Ui.text(this, "让每一副耳机，\n都更好用。", 32, getColor(R.color.text), true);
        title.setTypeface(Ui.font(700));
        title.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(this, 6);
        content.addView(title, tlp);
        TextView sub = Ui.text(this, "免 root 连接与管理 AirPods、小米 / Redmi，以及 OPPO / 华为 / vivo 等第三方耳机。电量、降噪、媒体、健康与固件升级，收进一个本地优先的原生应用。", 14.5f, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.35f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(this, 12);
        content.addView(sub, slp);

        LinearLayout row1 = Ui.row(this);
        LinearLayout.LayoutParams r1lp = Ui.matchWrap();
        r1lp.topMargin = Ui.dp(this, 18);
        row1.addView(brandChip("AirPods / Beats"));
        LinearLayout.LayoutParams gap = Ui.wrap();
        gap.setMarginStart(Ui.dp(this, 8));
        row1.addView(brandChip("小米 / Redmi"), gap);
        content.addView(row1, r1lp);
        LinearLayout row2 = Ui.row(this);
        LinearLayout.LayoutParams r2lp = Ui.matchWrap();
        r2lp.topMargin = Ui.dp(this, 8);
        row2.addView(brandChip("OPPO / 华为 / vivo"));
        content.addView(row2, r2lp);

        primaryBtn.setText("开始");
        secondaryBtn.setText("已有耳机，直接进入");
    }

    private TextView brandChip(String label) {
        TextView tv = Ui.text(this, label, 12.5f, Ui.accentColor(this), true);
        tv.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Ui.accentSoftColor(this));
        gd.setCornerRadius(Ui.dp(this, 18));
        tv.setBackground(gd);
        return tv;
    }

    private void buildPermissionStep() {
        TextView kicker = Ui.text(this, "STEP 02 / PERMISSIONS", 10.5f, Ui.accentColor(this), true);
        kicker.setTypeface(Typeface.MONOSPACE);
        kicker.setLetterSpacing(0.12f);
        content.addView(kicker);
        TextView title = Ui.text(this, "先开启必要权限", 30, getColor(R.color.text), true);
        title.setTypeface(Ui.font(700));
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(this, 6);
        content.addView(title, tlp);
        TextView sub = Ui.text(this, "所有权限只在本机使用，用于连接耳机、显示通知与控制媒体；听澜不会上传任何数据。", 14, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(this, 8);
        content.addView(sub, slp);

        LinearLayout card = Ui.column(this);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(getColor(R.color.card));
        cbg.setCornerRadius(Ui.dp(this, 22));
        card.setBackground(cbg);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));

        boolean corePerm = ctxPerm(Manifest.permission.BLUETOOTH_CONNECT) && ctxPerm(Manifest.permission.BLUETOOTH_SCAN)
                && ctxPerm(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean btOn = isBluetoothOn();
        boolean notify = notificationsEnabled();
        boolean listener = hasNotificationAccess();

        addPermRow(card, "蓝牙与附近设备", corePerm ? "已授权" : "用于连接、扫描与定位附近的耳机",
                corePerm, "授权", this::requestCorePermissions);
        Ui.Row btRow = Ui.itemRow(this, "系统蓝牙", btOn ? "已开启" : "请打开系统蓝牙，便于连接耳机",
                btOn ? "已开启" : "去开启", false, null);
        styleRowAction(btRow, !btOn, this::openBluetoothSettings);
        addSeparated(card, btRow.view);
        Ui.Row notifyRow = Ui.itemRow(this, "通知权限", notify ? "已开启" : "常驻状态通知与低电量提醒",
                notify ? "已开启" : "去开启", false, null);
        styleRowAction(notifyRow, !notify, this::openAppNotificationSettings);
        addSeparated(card, notifyRow.view);
        Ui.Row listenerRow = Ui.itemRow(this, "通知使用权", listener ? "已开启" : "媒体控制与入耳自动播放",
                listener ? "已开启" : "去开启", false, null);
        styleRowAction(listenerRow, !listener, this::openNotificationListenerSettings);
        addSeparated(card, listenerRow.view);

        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Ui.dp(this, 20);
        content.addView(card, clp);

        TextView tip = Ui.text(this, "部分小米 / OPPO / 华为 / vivo 系统还需要在“设置 → 权限与保活”中允许自启动与后台运行，稍后可以随时调整。", 12, getColor(R.color.text3), false);
        tip.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams tiplp = Ui.matchWrap();
        tiplp.topMargin = Ui.dp(this, 14);
        content.addView(tip, tiplp);

        primaryBtn.setText("下一步");
        secondaryBtn.setText("稍后设置");
    }

    private void addPermRow(LinearLayout card, String title, String sub, boolean ok, String btn, Runnable action) {
        Ui.Row row = Ui.itemRow(this, title, sub, ok ? "已开启" : btn, !ok, ok ? null : action);
        if (!ok && action != null) Ui.clickable(row.view, action);
        if (row.button != null) {
            row.button.setEnabled(!ok);
            row.button.setAlpha(ok ? 0.4f : 1f);
        }
        card.addView(row.view);
    }

    private void styleRowAction(Ui.Row row, boolean enabled, Runnable action) {
        if (row == null || row.button == null) return;
        if (enabled) {
            Ui.clickable(row.button, action);
            Ui.clickable(row.view, action);
        } else {
            row.button.setEnabled(false);
            row.button.setAlpha(0.4f);
        }
    }

    private void buildConnectStep() {
        TextView kicker = Ui.text(this, "STEP 03 / CONNECT", 10.5f, Ui.accentColor(this), true);
        kicker.setTypeface(Typeface.MONOSPACE);
        kicker.setLetterSpacing(0.12f);
        content.addView(kicker);
        TextView title = Ui.text(this, "连接第一副耳机", 30, getColor(R.color.text), true);
        title.setTypeface(Ui.font(700));
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(this, 6);
        content.addView(title, tlp);
        TextView sub = Ui.text(this, "让耳机进入配对模式并靠近手机；在设备页选择已配对耳机或直接扫描新设备。", 14, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(this, 8);
        content.addView(sub, slp);

        LinearLayout steps = Ui.column(this);
        steps.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, 0);
        steps.addView(stepLine("1", "打开充电盒，让耳机进入配对模式", "AirPods 长按/双击盒身；其他品牌长按盒身配对键"));
        steps.addView(stepLine("2", "在设备页选择耳机或扫描附近设备", "系统会弹出一次配对确认框，点“配对”即可"));
        steps.addView(stepLine("3", "回到首页开始控制", "电量、降噪、媒体、固件与设备切换都会出现在首页"));
        LinearLayout.LayoutParams stlp = Ui.matchWrap();
        stlp.topMargin = Ui.dp(this, 14);
        content.addView(steps, stlp);

        LinearLayout tip = Ui.column(this);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Ui.accentSoftColor(this));
        tbg.setCornerRadius(Ui.dp(this, 18));
        tip.setBackground(tbg);
        tip.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        tip.addView(Ui.text(this, "连接一次，自动记住", 14, Ui.accentColor(this), true));
        TextView d = Ui.text(this, "之后打开听澜会自动重连上次使用的耳机；可以在首页或设备页随时切换多副耳机。", 12.5f, getColor(R.color.sub), false);
        d.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Ui.dp(this, 3);
        tip.addView(d, dlp);
        LinearLayout.LayoutParams tilp = Ui.matchWrap();
        tilp.topMargin = Ui.dp(this, 20);
        content.addView(tip, tilp);

        primaryBtn.setText("前往设备页");
        secondaryBtn.setText("先进入首页");
    }

    private LinearLayout stepLine(String num, String title, String sub) {
        LinearLayout row = Ui.row(this);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, 12);
        row.setLayoutParams(lp);
        TextView n = Ui.text(this, num, 14, Ui.accentColor(this), true);
        n.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.accentSoftColor(this));
        bg.setShape(GradientDrawable.OVAL);
        n.setBackground(bg);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28));
        row.addView(n, nlp);
        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, title, 14.5f, getColor(R.color.text), true));
        TextView d = Ui.text(this, sub, 12.5f, getColor(R.color.sub), false);
        d.setLineSpacing(0f, 1.2f);
        texts.addView(d);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Ui.dp(this, 12));
        row.addView(texts, tlp);
        return row;
    }

    private void addSeparated(LinearLayout col, View item) {
        if (col.getChildCount() > 0) col.addView(Ui.divider(this));
        col.addView(item);
    }

    private boolean ctxPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isBluetoothOn() {
        try {
            android.bluetooth.BluetoothManager bm = getSystemService(android.bluetooth.BluetoothManager.class);
            return bm != null && bm.getAdapter() != null && bm.getAdapter().isEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean notificationsEnabled() {
        try {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    private boolean hasNotificationAccess() {
        try {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            if (nm != null) {
                return nm.isNotificationListenerAccessGranted(
                        new android.content.ComponentName(this, PodNotificationListener.class));
            }
        } catch (Throwable ignored) {
        }
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private void requestCorePermissions() {
        java.util.List<String> need = new java.util.ArrayList<>();
        if (!ctxPerm(Manifest.permission.BLUETOOTH_CONNECT)) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!ctxPerm(Manifest.permission.BLUETOOTH_SCAN)) need.add(Manifest.permission.BLUETOOTH_SCAN);
        if (!ctxPerm(Manifest.permission.ACCESS_FINE_LOCATION)) need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33 && !ctxPerm(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    private void openBluetoothSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (Throwable ignored) {
        }
    }

    private void openAppNotificationSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            } catch (Throwable ignored) {
            }
        }
    }

    private void openNotificationListenerSettings() {
        try {
            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) renderStep(false);
    }

    private void finishTo(int tab) {
        SharedPreferences prefs = getSharedPreferences(PodRuntime.PREFS, MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_DONE, true).apply();
        if (replay) {
            finish();
            return;
        }
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("tab", tab);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
        finish();
    }
}
