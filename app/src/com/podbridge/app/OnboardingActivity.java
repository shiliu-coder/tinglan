package com.podbridge.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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

import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.ui.BatteryRingView;
import com.podbridge.app.ui.Motion;
import com.podbridge.app.ui.Readiness;
import com.podbridge.app.ui.StageWavesView;
import com.podbridge.app.ui.Tokens;
import com.podbridge.app.ui.Ui;

import java.util.ArrayList;
import java.util.List;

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
        if (root != null && (step == 1 || step == 2)) renderStep(false);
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
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout column = Ui.column(this);
        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Tokens.pad(top, Tokens.SPACE_24, Tokens.SPACE_8, Tokens.SPACE_24, Tokens.SPACE_4);
        TextView brand = Ui.text(this, "◆ " + getString(R.string.app_name), Tokens.SP_15, Ui.accentColor(this), true);
        brand.setLetterSpacing(0.06f);
        Tokens.pad(brand, Tokens.SPACE_12, Tokens.SPACE_4, Tokens.SPACE_12, Tokens.SPACE_4);
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(Ui.accentSoftColor(this));
        bb.setCornerRadius(Ui.dp(this, Tokens.RADIUS_CARD));
        brand.setBackground(bb);
        top.addView(brand);
        TextView spacer = new TextView(this);
        top.addView(spacer, Ui.weight());
        skipBtn = Ui.text(this, "稍后连接", Tokens.SP_15, getColor(R.color.sub), false);
        Tokens.pad(skipBtn, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
        skipBtn.setGravity(Gravity.CENTER);
        skipBtn.setMinHeight(Ui.dp(this, Tokens.HEIGHT_ROW));
        Ui.clickable(skipBtn, () -> finishToRoute("home"));
        top.addView(skipBtn);
        column.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        content = Ui.column(this);
        Tokens.pad(content, Tokens.SPACE_24, Tokens.SPACE_8, Tokens.SPACE_24, Tokens.SPACE_12);
        sv.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = Ui.column(this);
        Tokens.pad(bottom, Tokens.SPACE_24, Tokens.SPACE_8, Tokens.SPACE_24, Tokens.SPACE_16);
        dots = Ui.row(this);
        dots.setGravity(Gravity.CENTER);
        bottom.addView(dots, Ui.matchWrap());
        primaryBtn = Ui.button(this, "开始", true);
        Tokens.pad(primaryBtn, Tokens.SPACE_16, Tokens.SPACE_12, Tokens.SPACE_16, Tokens.SPACE_12);
        primaryBtn.setTextSize(Tokens.SP_15);
        Ui.clickable(primaryBtn, () -> {
            if (step < 2) {
                step++;
                renderStep(true);
            } else {
                finishToRoute("devices/scan");
            }
        });
        LinearLayout.LayoutParams plp = Ui.matchWrap();
        plp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        bottom.addView(primaryBtn, plp);
        secondaryBtn = Ui.text(this, "", Tokens.SP_15, Ui.accentColor(this), true);
        secondaryBtn.setGravity(Gravity.CENTER);
        Tokens.pad(secondaryBtn, Tokens.SPACE_0, Tokens.SPACE_12, Tokens.SPACE_0, Tokens.SPACE_4);
        secondaryBtn.setMinHeight(Ui.dp(this, Tokens.HEIGHT_ROW));
        Ui.clickable(secondaryBtn, () -> {
            if (step == 1) {
                step = 2;
                renderStep(true);
            } else {
                finishToRoute("home");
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
        if (replay) {
            skipBtn.setText("关闭");
            skipBtn.setVisibility(View.VISIBLE);
        } else if (step < 2) {
            skipBtn.setText("稍后连接");
            skipBtn.setVisibility(View.VISIBLE);
        } else {
            skipBtn.setVisibility(View.GONE);
        }
        if (step == 0) buildWelcomeStep();
        else if (step == 1) buildPermissionStep();
        else buildConnectStep();
        buildDots();
        if (animate && Motion.enabled(this)) {
            content.setAlpha(0f);
            content.setTranslationY(Tokens.space(this, Tokens.SPACE_12));
            content.animate().alpha(1f).translationY(0f).setDuration(Motion.DUR_STANDARD)
                    .setInterpolator(Motion.interpolator()).start();
        } else {
            content.setAlpha(1f);
            content.setTranslationY(0f);
        }
    }

    private void buildDots() {
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(i == step ? Ui.accentColor(this) : (getColor(R.color.sub) & 0x00FFFFFF) | 0x55000000);
            gd.setCornerRadius(Ui.dp(this, Tokens.RADIUS_FULL));
            dot.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, i == step ? 22 : 7), Ui.dp(this, 7));
            lp.setMarginStart(Tokens.space(this, Tokens.SPACE_4));
            lp.setMarginEnd(Tokens.space(this, Tokens.SPACE_4));
            dots.addView(dot, lp);
        }
    }

    private void buildWelcomeStep() {
        FrameLayout stage = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.card));
        bg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_LARGE));
        stage.setBackground(bg);
        StageWavesView waves = new StageWavesView(this);
        stage.addView(waves, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        BatteryRingView ring = new BatteryRingView(this);
        ring.set(88, false);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 150), Gravity.CENTER);
        stage.addView(ring, rlp);
        content.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 240)));

        TextView title = Ui.text(this, "让每一副耳机，\n都更好用。", Tokens.SP_32, getColor(R.color.text), true);
        title.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        title.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Tokens.space(this, Tokens.SPACE_24);
        content.addView(title, tlp);
        TextView sub = Ui.text(this, "先查后控：连接前先告诉你，这副耳机能做什么、不能做什么；不确定的会说明，不会假装能用。免 root、无账号、无广告，数据只留在本机。", Tokens.SP_15, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.35f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        content.addView(sub, slp);

        TextView brandLine = Ui.text(this, "可查询：AirPods / Beats（待确认）/ 小米 / Redmi / OPPO / 华为 / vivo", Tokens.SP_13, getColor(R.color.sub), false);
        brandLine.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Tokens.space(this, Tokens.SPACE_16);
        content.addView(brandLine, blp);

        TextView overviewLink = Ui.text(this, "能做什么 / 不能做什么 ›", Tokens.SP_15, Ui.accentColor(this), true);
        Tokens.pad(overviewLink, Tokens.SPACE_0, Tokens.SPACE_12, Tokens.SPACE_0, Tokens.SPACE_4);
        overviewLink.setMinHeight(Ui.dp(this, Tokens.HEIGHT_ROW));
        overviewLink.setGravity(Gravity.CENTER_VERTICAL);
        Ui.clickable(overviewLink, this::showCapabilityOverview);
        content.addView(overviewLink, Ui.matchWrap());

        primaryBtn.setText("开始");
        secondaryBtn.setText("已有耳机，直接进入");
    }

    private void buildPermissionStep() {
        TextView title = Ui.text(this, "先开启必要权限", Tokens.SP_32, getColor(R.color.text), true);
        title.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        content.addView(title);
        TextView sub = Ui.text(this, "所有权限只在本机使用，用于连接耳机、显示通知与控制媒体；听澜不会上传任何数据。", Tokens.SP_15, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Tokens.space(this, Tokens.SPACE_8);
        content.addView(sub, slp);

        LinearLayout card = Ui.column(this);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(getColor(R.color.card));
        cbg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_CARD));
        card.setBackground(cbg);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_8);

        boolean corePerm = Readiness.isOk(this, Readiness.Item.BLUETOOTH_PERMISSION);
        boolean btOn = Readiness.isOk(this, Readiness.Item.SYSTEM_BLUETOOTH);
        boolean notify = Readiness.isOk(this, Readiness.Item.NOTIFICATION_PERMISSION);
        boolean listener = Readiness.isOk(this, Readiness.Item.NOTIFICATION_ACCESS);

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
        clp.topMargin = Tokens.space(this, Tokens.SPACE_16);
        content.addView(card, clp);

        TextView phoneNote = Ui.text(this, "电话/通话权限仅在开启头部手势时单独申请；未授权也能完成连接与控制", Tokens.SP_12, getColor(R.color.text3), false);
        phoneNote.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams pnlp = Ui.matchWrap();
        pnlp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        content.addView(phoneNote, pnlp);

        TextView tip = Ui.text(this, "部分小米 / OPPO / 华为 / vivo 系统还需要在“设置 → 权限与保活”中允许自启动与后台运行，稍后可以随时调整。", Tokens.SP_12, getColor(R.color.text3), false);
        tip.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams tiplp = Ui.matchWrap();
        tiplp.topMargin = Tokens.space(this, Tokens.SPACE_12);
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
        TextView title = Ui.text(this, "连接第一副耳机", Tokens.SP_32, getColor(R.color.text), true);
        title.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        content.addView(title);
        TextView sub = Ui.text(this, "让耳机进入配对模式并靠近手机；可以直接连接已配对耳机，或扫描附近新设备。", Tokens.SP_15, getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Tokens.space(this, Tokens.SPACE_8);
        content.addView(sub, slp);

        LinearLayout paired = Ui.column(this);
        Tokens.pad(paired, Tokens.SPACE_16, Tokens.SPACE_4, Tokens.SPACE_16, Tokens.SPACE_4);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(getColor(R.color.card));
        pbg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_CARD));
        paired.setBackground(pbg);
        addPairedDevices(paired);
        LinearLayout.LayoutParams pairLp = Ui.matchWrap();
        pairLp.topMargin = Tokens.space(this, Tokens.SPACE_16);
        content.addView(paired, pairLp);

        LinearLayout steps = Ui.column(this);
        Tokens.pad(steps, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_0);
        steps.addView(stepLine("1", "打开充电盒，让耳机进入配对模式", "AirPods 长按/双击盒身；其他品牌长按盒身配对键"));
        steps.addView(stepLine("2", "在设备页选择耳机或扫描附近设备", "系统会弹出一次配对确认框，点“配对”即可"));
        steps.addView(stepLine("3", "回到首页开始控制", "电量、降噪、媒体、固件与设备切换都会出现在首页"));
        LinearLayout.LayoutParams stlp = Ui.matchWrap();
        stlp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        content.addView(steps, stlp);

        LinearLayout tip = Ui.column(this);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Ui.accentSoftColor(this));
        tbg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_CARD));
        tip.setBackground(tbg);
        Tokens.pad(tip, Tokens.SPACE_16, Tokens.SPACE_12, Tokens.SPACE_16, Tokens.SPACE_12);
        tip.addView(Ui.text(this, "连接一次，自动记住", Tokens.SP_15, Ui.accentColor(this), true));
        TextView d = Ui.text(this, "之后打开听澜会自动重连上次使用的耳机；可以在首页或设备页随时切换多副耳机。", Tokens.SP_13, getColor(R.color.sub), false);
        d.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Tokens.space(this, Tokens.SPACE_4);
        tip.addView(d, dlp);
        LinearLayout.LayoutParams tilp = Ui.matchWrap();
        tilp.topMargin = Tokens.space(this, Tokens.SPACE_16);
        content.addView(tip, tilp);

        primaryBtn.setText("扫描附近耳机");
        secondaryBtn.setText("先进入首页");
    }

    /** Up to three paired earbuds that connect straight from onboarding (or a clear gate). */
    private void addPairedDevices(LinearLayout parent) {
        boolean perm = Readiness.isOk(this, Readiness.Item.BLUETOOTH_PERMISSION);
        boolean bt = Readiness.isOk(this, Readiness.Item.SYSTEM_BLUETOOTH);
        if (!perm) {
            Ui.Row row = Ui.itemRow(this, "蓝牙与附近设备权限", "授权后可在这里直接连接已配对耳机", "去授权", false, null);
            styleRowAction(row, true, this::requestCorePermissions);
            parent.addView(row.view);
            return;
        }
        if (!bt) {
            Ui.Row row = Ui.itemRow(this, "系统蓝牙", "请打开系统蓝牙，便于连接耳机", "去开启", false, null);
            styleRowAction(row, true, this::openBluetoothSettings);
            parent.addView(row.view);
            return;
        }
        List<PodRuntime.DeviceEntry> all = new ArrayList<>();
        try {
            all = PodRuntime.get(this).bondedDevices();
        } catch (Throwable ignored) {
        }
        List<PodRuntime.DeviceEntry> primary = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : all) {
            if ((d.airpods || d.xiaomi || d.thirdParty) && DeviceProfiles.isEarbudKind(d.kind)) primary.add(d);
        }
        List<PodRuntime.DeviceEntry> pick = primary.isEmpty() ? all : primary;
        if (pick.isEmpty()) {
            parent.addView(Ui.text(this, "还没有已配对耳机，点击下方「扫描附近耳机」开始配对。", Tokens.SP_13, getColor(R.color.sub), false));
            return;
        }
        int count = Math.min(3, pick.size());
        for (int i = 0; i < count; i++) {
            final PodRuntime.DeviceEntry d = pick.get(i);
            String title = d.name;
            try {
                String saved = PodRuntime.get(this).profileName(d.address);
                if (saved != null && !saved.isEmpty()) title = saved;
            } catch (Throwable ignored) {
            }
            String brandLabel = d.airpods ? "AirPods / Beats" : d.xiaomi ? "小米 / Redmi" : "第三方耳机";
            String sys = d.systemConnected == null ? null : d.systemConnected ? "系统已连接" : "系统未连接";
            String subLine = sys == null ? brandLabel : brandLabel + " · " + sys;
            Ui.Row row = Ui.itemRow(this, title, subLine, "连接", false, null);
            styleRowAction(row, true, () -> connectFromOnboarding(d.address));
            if (i > 0) addSeparated(parent, row.view);
            else parent.addView(row.view);
        }
    }

    private void connectFromOnboarding(String address) {
        try {
            PodRuntime rt = PodRuntime.get(this);
            if (rt.connection() == PodRuntime.Connection.CONNECTED
                    && address != null && address.equalsIgnoreCase(rt.address())) {
                finishToRoute("home");
                return;
            }
            rt.connect(address);
        } catch (Throwable t) {
            PodApp.report(this, "onboardingConnect", t);
        }
        finishToRoute("home");
    }

    private LinearLayout stepLine(String num, String title, String sub) {
        LinearLayout row = Ui.row(this);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        row.setLayoutParams(lp);
        TextView n = Ui.text(this, num, Tokens.SP_15, Ui.accentColor(this), true);
        n.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.accentSoftColor(this));
        bg.setShape(GradientDrawable.OVAL);
        n.setBackground(bg);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28));
        row.addView(n, nlp);
        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, title, Tokens.SP_15, getColor(R.color.text), true));
        TextView d = Ui.text(this, sub, Tokens.SP_13, getColor(R.color.sub), false);
        d.setLineSpacing(0f, 1.2f);
        texts.addView(d);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Tokens.space(this, Tokens.SPACE_12));
        row.addView(texts, tlp);
        return row;
    }

    private void addSeparated(LinearLayout col, View item) {
        if (col.getChildCount() > 0) col.addView(Ui.divider(this));
        col.addView(item);
    }

    private void requestCorePermissions() {
        String[] need = Readiness.missingCorePermissions(this);
        if (need.length > 0) requestPermissions(need, REQ_PERMS);
    }

    /** Simplified "what can / cannot do" overview for all 8 families, from the matrix. */
    private void showCapabilityOverview() {
        try {
            LinearLayout col = Ui.column(this);
            Tokens.pad(col, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_12);
            TextView intro = Ui.text(this, "连接前先看能力；不确定的会写明待验证，不会假装能用。状态：真机验证 / 模拟器验证 / 待验证 / 只读（仅展示信息，不写入）/ 未知（不显示控件与读数）。", Tokens.SP_13, getColor(R.color.sub), false);
            intro.setLineSpacing(0f, 1.25f);
            col.addView(intro, Ui.matchWrap());
            for (CapabilityMatrix.Family family : CapabilityMatrix.Family.values()) {
                LinearLayout.LayoutParams lp = Ui.matchWrap();
                lp.topMargin = Tokens.space(this, Tokens.SPACE_8);
                col.addView(buildFamilyOverviewCard(family), lp);
            }
            ScrollView sv = new ScrollView(this);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.addView(col);
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("听澜能做什么 / 不能做什么")
                    .setView(sv)
                    .setPositiveButton("知道了", null)
                    .create();
            dialog.show();
            try {
                if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            PodApp.report(this, "capabilityOverview", t);
        }
    }

    private LinearLayout buildFamilyOverviewCard(CapabilityMatrix.Family family) {
        LinearLayout card = Ui.column(this);
        Tokens.pad(card, Tokens.SPACE_12, Tokens.SPACE_8, Tokens.SPACE_12, Tokens.SPACE_8);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.card));
        bg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_INNER));
        card.setBackground(bg);
        card.addView(Ui.text(this, family.label, Tokens.SP_15, getColor(R.color.text), true));
        CapabilityMatrix.Cell conn = CapabilityMatrix.cell(family, CapabilityMatrix.Capability.CONNECTION);
        if (family == CapabilityMatrix.Family.WATCH || family == CapabilityMatrix.Family.UNKNOWN) {
            addOverviewLine(card, "连接通道 · " + conn.status.label
                    + (conn.note.isEmpty() ? "" : "：" + conn.note));
            addOverviewLine(card, family == CapabilityMatrix.Family.WATCH
                    ? "结论：当前版本仅预留设备中枢，耳机能力暂不支持。"
                    : "结论：不显示控件与读数，不猜测能力。");
            return card;
        }
        StringBuilder can = new StringBuilder();
        StringBuilder ro = new StringBuilder();
        StringBuilder cannot = new StringBuilder();
        for (CapabilityMatrix.Capability cap : CapabilityMatrix.Capability.values()) {
            if (cap == CapabilityMatrix.Capability.CONNECTION) continue;
            CapabilityMatrix.Cell cell = CapabilityMatrix.cell(family, cap);
            switch (cell.status) {
                case VERIFIED:
                case SIMULATOR:
                case PENDING:
                    if (can.length() > 0) can.append("、");
                    can.append(cap.label).append("（").append(cell.status.label);
                    if (cell.requirement != CapabilityMatrix.Requirement.NONE) {
                        can.append("·").append(cell.requirement.label);
                    }
                    can.append("）");
                    break;
                case READ_ONLY:
                    if (ro.length() > 0) ro.append("、");
                    ro.append(cap.label).append("（只读）");
                    break;
                default:
                    if (cannot.length() > 0) cannot.append("、");
                    cannot.append(cap.label).append("（").append(cell.status.label).append("）");
                    break;
            }
        }
        addOverviewLine(card, "连接通道 · " + conn.status.label
                + (conn.note.isEmpty() ? "" : "：" + conn.note));
        if (can.length() > 0) addOverviewLine(card, "能做：" + can);
        if (ro.length() > 0) addOverviewLine(card, "只读：" + ro);
        if (cannot.length() > 0) addOverviewLine(card, "不能做 / 未确认：" + cannot);
        return card;
    }

    private void addOverviewLine(LinearLayout card, String text) {
        TextView tv = Ui.text(this, text, Tokens.SP_12, getColor(R.color.sub), false);
        tv.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Tokens.space(this, Tokens.SPACE_4);
        card.addView(tv, lp);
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

    private void finishToRoute(String route) {
        SharedPreferences prefs = getSharedPreferences(PodRuntime.PREFS, MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_DONE, true).apply();
        if (replay) {
            finish();
            return;
        }
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("route", route == null || route.isEmpty() ? "home" : route);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
        finish();
    }
}
