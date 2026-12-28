package com.podbridge.app.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.AppUpdater;
import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.core.Firmware;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Home dashboard: active earbud stage, one-tap controls, battery trend,
 * paired-device switching, firmware status and To-C recommendations.
 */
public final class HomePage extends Page {
    private final AppUpdater updater;
    private final AppUpdater.Listener updateListener = this::refresh;

    // welcome / connecting
    private TextView welcomeTitle, welcomeSub, welcomePrimary, welcomeSecondary, welcomeError;

    // active device stage
    private TextView heroKicker, heroName, heroSub, heroStatus;
    private TextView heroError;
    private BatteryRingView heroRing;
    private final TextView[] batVal = new TextView[3];
    private final String[] batLabels = new String[3];
    private boolean batMulti;
    private SegmentedControl modeSeg;
    private TextView findAction;
    private TextView mediaInfo;
    private LinearLayout modeBox;

    // battery trend
    private SparkView sparkView;
    private TextView historySub;
    private float[] historyValues;

    // firmware card
    private TextView fwStatus, fwDetail, fwMsg, fwButton;

    // optimisation card (collapsed by default; expansion survives rebuilds)
    private LinearLayout optList;
    private TextView optIndicator;
    private boolean optExpanded;

    // app update banner
    private TextView updTitle, updDetail, updBtn;
    private boolean findAfterPermission;

    public HomePage(Host host) {
        super(host);
        updater = AppUpdater.get(ctx);
        updater.addListener(updateListener);
    }

    @Override
    public void onDestroy() {
        updater.removeListener(updateListener);
        super.onDestroy();
    }

    @Override
    public void onPermissionResult() {
        if (!findAfterPermission) return;
        findAfterPermission = false;
        if (!scanPermOk()) {
            host.toast("未授予蓝牙扫描/定位权限，无法查找耳机");
            return;
        }
        if (rt.connection() == PodRuntime.Connection.CONNECTED
                && !rt.xiaomiMode() && !rt.thirdPartyMode()
                && !rt.isFinding()) {
            rt.setFinding(true);
            host.openDeviceTab(0);
        }
    }

    // ---- helpers -----------------------------------------------------------
    private boolean corePermOk() {
        return ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean scanPermOk() {
        return ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasModeControl(Session.State st) {
        if (rt.thirdPartyMode()) return false;
        if (rt.xiaomiMode()) return rt.xiaomi().noiseMode >= 0;
        return hasListeningMode(st);
    }

    private String connectingName() {
        try {
            if (rt.thirdPartyMode()) return rt.thirdParty().displayName();
            if (rt.xiaomiMode()) return rt.xiaomi().displayName();
            return rt.state().name();
        } catch (Throwable t) {
            return "耳机";
        }
    }

    private String connectingAddress() {
        String a = rt.address();
        return a == null || a.isEmpty() ? "" : a;
    }

    private static int blend(int from, int to, float t) {
        float f = Math.max(0f, Math.min(1f, t));
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.rgb(r, g, b);
    }

    private int infoTab() {
        return rt.thirdPartyMode() ? 1 : rt.xiaomiMode() ? 3 : 2;
    }

    private List<Float> recentHistory() {
        List<PodRuntime.BatterySample> hist = rt.batteryHistoryFor(rt.address(),
                !rt.xiaomiMode() && !rt.thirdPartyMode());
        long cutoff = System.currentTimeMillis() - 6L * 3600 * 1000;
        List<Float> out = new ArrayList<>();
        for (PodRuntime.BatterySample s : hist) {
            if (s.t < cutoff) continue;
            int head = -1;
            if (s.left >= 0 && s.right >= 0) head = Math.min(s.left, s.right);
            else if (s.left >= 0) head = s.left;
            else if (s.right >= 0) head = s.right;
            else if (s.single >= 0) head = s.single;
            if (head >= 0) out.add((float) head);
        }
        return out;
    }

    private boolean showUpdaterBanner() {
        AppUpdater.State us = updater.state();
        return us.hasUpdate || us.readyToInstall || us.downloading;
    }

    private String permissionSummary() {
        List<String> missing = new ArrayList<>();
        if (!corePermOk()) missing.add("蓝牙与附近设备");
        if (!hasNotificationAccess()) missing.add("通知使用权");
        if (!notificationsEnabled()) missing.add("通知权限");
        if (!batteryIgnored()) missing.add("电池优化白名单");
        if (rt.island() && !Settings.canDrawOverlays(ctx)) missing.add("悬浮窗");
        if (missing.isEmpty()) return "权限与保活已就绪";
        if (missing.size() == 1) return "待开启：" + missing.get(0);
        return "待开启：" + missing.get(0) + " 等 " + missing.size() + " 项";
    }

    private List<PodRuntime.DeviceEntry> safeBonded() {
        List<PodRuntime.DeviceEntry> out = new ArrayList<>();
        if (!corePermOk() || !rt.isBluetoothEnabled()) return out;
        try {
            out.addAll(rt.bondedDevices());
        } catch (Throwable ignored) {
        }
        return out;
    }

    private String monogram(PodRuntime.DeviceEntry d) {
        if (d.kind == DeviceProfiles.Kind.WATCH) return "表";
        if (d.brand != null) {
            switch (d.brand) {
                case APPLE: return "A";
                case XIAOMI: return "米";
                case OPPO: return "O";
                case HUAWEI: return "华";
                case VIVO: return "V";
                default: return "♪";
            }
        }
        if (d.airpods) return "A";
        if (d.xiaomi) return "米";
        return "♪";
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder("H|").append(conn.ordinal()).append('|')
                .append(rt.thirdPartyMode() ? 'T' : rt.xiaomiMode() ? 'X' : 'A').append('|')
                .append(hasNotificationAccess() ? 'n' : '-').append('|')
                .append(notificationsEnabled() ? 'N' : '-').append('|')
                .append(batteryIgnored() ? 'b' : '-').append('|')
                .append(Settings.canDrawOverlays(ctx) ? 'o' : '-').append(rt.island() ? 'I' : '-').append('|')
                .append(corePermOk() ? 'p' : '-').append('|')
                .append(scanPermOk() ? 's' : '-').append('|')
                .append(rt.isBluetoothEnabled() ? 'B' : '-').append('|')
                .append(rt.hasSavedDevice() ? 'r' : '-');
        AppUpdater.State us = updater.state();
        k.append('|').append(us.hasUpdate ? 'U' : '-').append(us.readyToInstall ? 'R' : '-')
                .append(us.downloading ? 'D' : '-').append(us.canInstallPackages ? 'i' : '-');
        if (conn != PodRuntime.Connection.CONNECTED) {
            k.append('|').append(rt.isDemo() ? 'd' : '-');
            if (conn == PodRuntime.Connection.CONNECTING) {
                k.append('|').append(connectingName()).append('|').append(connectingAddress());
            }
            return k.toString();
        }
        k.append('|').append(hasModeControl(st) ? 'm' : '-');
        k.append('|').append(recentHistory().size() >= 2 ? 'h' : '-');
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            k.append("|T|").append(ts.brandKey).append('|').append(ts.name).append('|')
                    .append(ts.battery >= 0 ? '1' : '0').append('|').append(ts.firmware);
        } else if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            k.append("|X|").append(xs.name).append('|').append(xs.hasBattery() ? '1' : '0').append('|')
                    .append(xs.version).append('|').append(xs.noiseMode >= 0 ? 'm' : '-');
            Firmware.Result r = rt.xiaomiFirmwareResult();
            k.append('|').append(r.status).append('|').append(r.current).append('|').append(r.latest);
        } else {
            k.append("|A|").append(st.name()).append('|')
                    .append(st.batterySingle != null ? 'S' : st.hasBattery() ? 'M' : '-').append('|')
                    .append(st.model() != null ? st.model().name : st.modelNumber()).append('|')
                    .append(st.firmwareVersion()).append('|').append(hasListeningMode(st) ? 'm' : '-');
            Firmware.Result r = rt.appleFirmwareResult();
            k.append('|').append(r.status).append('|').append(r.current).append('|').append(r.latest);
        }
        k.append('|');
        for (PodRuntime.DeviceEntry d : safeBonded()) {
            k.append(d.name).append('\u0001').append(d.address).append('\u0001')
                    .append(d.kind == null ? "" : d.kind.name()).append('\u0001')
                    .append(d.systemConnected == null ? "?" : d.systemConnected ? "1" : "0").append('\u0002');
        }
        return k.toString();
    }

    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        welcomeTitle = welcomeSub = welcomePrimary = welcomeSecondary = welcomeError = null;
        heroKicker = heroName = heroSub = heroStatus = null;
        heroError = null;
        heroRing = null;
        Arrays.fill(batVal, null);
        Arrays.fill(batLabels, null);
        batMulti = false;
        modeSeg = null;
        findAction = null;
        mediaInfo = null;
        modeBox = null;
        sparkView = null;
        historySub = null;
        historyValues = null;
        fwStatus = fwDetail = fwMsg = fwButton = null;
        optList = null;
        optIndicator = null;
        updTitle = updDetail = updBtn = null;

        addLargeTitle("首页");

        if (showUpdaterBanner()) buildUpdaterBanner();

        if (conn != PodRuntime.Connection.CONNECTED) {
            buildWelcome(conn);
            return;
        }

        if (rt.thirdPartyMode()) {
            buildThirdPartyStage();
        } else if (rt.xiaomiMode()) {
            buildXiaomiStage();
        } else {
            buildAirpodsStage(st);
        }

        buildToolGrid();
        buildOptimizationCard();
        buildHistoryCard();
        buildDevicesCard();
        buildFirmwareCard();
    }

    // ---- welcome -----------------------------------------------------------
    private void buildWelcome(PodRuntime.Connection conn) {
        LinearLayout col = newStageCard();
        if (conn == PodRuntime.Connection.CONNECTING) {
            heroKicker = Ui.text(ctx, "TINGLAN · CONNECTING", 10, Ui.accentColor(ctx), true);
            heroKicker.setTypeface(Typeface.MONOSPACE);
            heroKicker.setLetterSpacing(0.12f);
            col.addView(heroKicker);
            welcomeTitle = Ui.text(ctx, "正在连接…", 26, ctx.getColor(R.color.text), true);
            LinearLayout.LayoutParams tlp = Ui.matchWrap();
            tlp.topMargin = Ui.dp(ctx, 4);
            col.addView(welcomeTitle, tlp);
            welcomeSub = Ui.text(ctx, join(" · ", connectingName(),
                    connectingAddress().isEmpty() ? null : connectingAddress()), 14, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(welcomeSub, slp);
            TextView hint = Ui.text(ctx, "请保持耳机开盖并靠近手机，连接完成后会自动进入首页。", 12.5f, ctx.getColor(R.color.text3), false);
            hint.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 10);
            col.addView(hint, hlp);
            welcomePrimary = Ui.button(ctx, "取消连接", false);
            Ui.clickable(welcomePrimary, () -> rt.disconnect());
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Ui.dp(ctx, 12);
            col.addView(welcomePrimary, blp);
            return;
        }

        heroKicker = Ui.text(ctx, "TINGLAN · 耳机控制中心", 10.5f, Ui.accentColor(ctx), true);
        heroKicker.setTypeface(Typeface.MONOSPACE);
        heroKicker.setLetterSpacing(0.12f);
        col.addView(heroKicker);
        welcomeTitle = Ui.text(ctx, rt.hasSavedDevice() ? "重新连接你的耳机" : "连接你的第一副耳机", 26, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(ctx, 4);
        col.addView(welcomeTitle, tlp);
        welcomeSub = Ui.text(ctx, rt.hasSavedDevice()
                        ? "上次使用的耳机还没有连上。打开充电盒靠近手机，或直接重新连接。"
                        : "连接一次后，听澜会在打开应用时自动重连；电量、降噪、媒体与固件都在这一个应用里。",
                14, ctx.getColor(R.color.sub), false);
        welcomeSub.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 6);
        col.addView(welcomeSub, slp);

        TextView brands = Ui.text(ctx, "支持 AirPods / Beats · 小米 / Redmi · OPPO / 一加 / realme / 华为 / 荣耀 / vivo / iQOO",
                12, ctx.getColor(R.color.text3), false);
        brands.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dp(ctx, 8);
        col.addView(brands, blp);

        LinearLayout btnRow = Ui.row(ctx);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Ui.dp(ctx, 14);
        welcomePrimary = Ui.button(ctx, "去设备页", true);
        Ui.clickable(welcomePrimary, () -> host.switchTab(2));
        btnRow.addView(welcomePrimary);
        if (rt.hasSavedDevice()) {
            welcomeSecondary = Ui.button(ctx, "重新连接上次耳机", false);
            Ui.clickable(welcomeSecondary, () -> {
                if (rt.connection() == PodRuntime.Connection.DISCONNECTED) rt.reconnectSaved();
            });
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.setMarginStart(Ui.dp(ctx, 8));
            btnRow.addView(welcomeSecondary, lp);
        }
        col.addView(btnRow, brlp);

        welcomeError = Ui.text(ctx, "", 12.5f, ctx.getColor(R.color.danger), false);
        welcomeError.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(ctx, 8);
        col.addView(welcomeError, elp);

        buildFeatureIntro();
        buildWelcomeChecklist();
    }

    private void buildFeatureIntro() {
        LinearLayout row1 = Ui.row(ctx);
        addTile(row1, R.drawable.ic_ui_control, "AirPods 深度控制", "降噪、听力保护、头部手势与心率", null);
        addTile(row1, R.drawable.ic_ui_sound, "小米全量配置", "均衡器、空间音频、触控与贴合度", null);
        addTileRow(row1, true);
        LinearLayout row2 = Ui.row(ctx);
        addTile(row2, R.drawable.ic_ui_shield, "第三方标准 BLE", "OPPO / 华为 / vivo 电量与设备信息", null);
        addTile(row2, R.drawable.ic_ui_firmware, "本地优先", "无账号、无广告，数据只保存在本机", null);
        addTileRow(row2, false);
    }

    private void buildWelcomeChecklist() {
        LinearLayout col = Ui.column(ctx);
        boolean perm = corePermOk();
        boolean bt = rt.isBluetoothEnabled();
        addSeparated(col, Ui.item(ctx, "蓝牙与附近设备权限", perm ? "已授权" : "连接与扫描耳机需要此权限", perm ? "已开启" : "去授权",
                !perm, true, host::requestCorePermissions));
        if (!perm) {
            // disable handled via alpha in bind only; rebuild occurs when permission changes
        }
        addSeparated(col, Ui.item(ctx, "系统蓝牙", bt ? "已开启" : "请先打开系统蓝牙", bt ? "已开启" : "去开启",
                false, !bt, () -> host.openPage("bluetooth", 0)));
        addSeparated(col, Ui.item(ctx, "通知权限", notificationsEnabled() ? "已开启" : "用于常驻状态与低电量提醒",
                notificationsEnabled() ? "已开启" : "去开启", false, !notificationsEnabled(), () -> host.openPage("appnotify", 0)));
        addSeparated(col, Ui.item(ctx, "通知使用权", hasNotificationAccess() ? "已开启" : "用于媒体控制与入耳自动播放",
                hasNotificationAccess() ? "已开启" : "去开启", false, !hasNotificationAccess(), () -> host.openPage("notification", 0)));
        addCard("开始前检查", col);
    }

    // ---- active device stage ----------------------------------------------
    private LinearLayout newStageCard() {
        FrameLayout stage = new FrameLayout(ctx);
        int card = ctx.getColor(R.color.card);
        int accent = Ui.accentColor(ctx);
        boolean night = (ctx.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                blend(card, accent, night ? 0.28f : 0.16f),
                blend(card, accent, night ? 0.12f : 0.06f),
                card
        });
        bg.setCornerRadius(Ui.dp(ctx, 26));
        bg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), blend(card, accent, night ? 0.30f : 0.18f));
        stage.setBackground(bg);
        StageWavesView waves = new StageWavesView(ctx);
        stage.addView(waves, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout content = Ui.column(ctx);
        content.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 16), Ui.dp(ctx, 16), Ui.dp(ctx, 14));
        stage.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), Ui.dp(ctx, 8), Ui.dp(ctx, 16), Ui.dp(ctx, 4));
        container.addView(stage, lp);
        return content;
    }

    private void buildAirpodsStage(Session.State st) {
        LinearLayout col = newStageCard();
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = Ui.column(ctx);
        heroKicker = Ui.text(ctx, "AIRPODS · 已连接", 10, Ui.accentColor(ctx), true);
        heroKicker.setTypeface(Typeface.MONOSPACE);
        heroKicker.setLetterSpacing(0.12f);
        left.addView(heroKicker);
        heroName = Ui.text(ctx, st.name(), 25, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroName, nlp);
        String sub = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null);
        heroSub = Ui.text(ctx, sub, 12.5f, ctx.getColor(R.color.sub), false);
        heroSub.setLineSpacing(0f, 1.15f);
        if (sub.isEmpty()) heroSub.setVisibility(View.GONE);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroSub, slp);
        heroStatus = Ui.text(ctx, "", 12, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams stlp = Ui.matchWrap();
        stlp.topMargin = Ui.dp(ctx, 6);
        left.addView(heroStatus, stlp);
        top.addView(left, Ui.weight());
        heroRing = new BatteryRingView(ctx);
        int head = st.headlineBattery();
        boolean anyCharge = (st.batteryLeft != null && st.batteryLeft.status == 1)
                || (st.batteryRight != null && st.batteryRight.status == 1)
                || (st.batteryCase != null && st.batteryCase.status == 1)
                || (st.batterySingle != null && st.batterySingle.status == 1);
        heroRing.set(head, anyCharge);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 104), Ui.dp(ctx, 104));
        rlp.setMarginStart(Ui.dp(ctx, 6));
        top.addView(heroRing, rlp);
        col.addView(top, Ui.matchWrap());

        // battery pills
        if (st.hasBattery()) {
            LinearLayout row = Ui.row(ctx);
            LinearLayout.LayoutParams blp = Ui.matchWrap();
            blp.topMargin = Ui.dp(ctx, 10);
            if (st.batterySingle != null) {
                batMulti = false;
                batLabels[0] = "耳机";
                TextView pill = batteryPill(0);
                row.addView(pill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                batMulti = true;
                batLabels[0] = "左耳";
                batLabels[1] = "右耳";
                batLabels[2] = "充电盒";
                for (int i = 0; i < 3; i++) {
                    TextView pill = batteryPill(i);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i > 0) lp.setMarginStart(Ui.dp(ctx, 6));
                    row.addView(pill, lp);
                }
            }
            col.addView(row, blp);
        }

        if (hasListeningMode(st)) {
            addModeBox(col, true, -1);
        }
        addMediaRow(col);
        LinearLayout actions = buildActionRow(st.name(), true, false);
        col.addView(actions, topMargin(Ui.dp(ctx, 12)));
    }

    private void buildXiaomiStage() {
        PodRuntime.XiaomiState xs = rt.xiaomi();
        LinearLayout col = newStageCard();
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = Ui.column(ctx);
        heroKicker = Ui.text(ctx, "XIAOMI · 已连接", 10, Ui.accentColor(ctx), true);
        heroKicker.setTypeface(Typeface.MONOSPACE);
        heroKicker.setLetterSpacing(0.12f);
        left.addView(heroKicker);
        heroName = Ui.text(ctx, xs.displayName(), 25, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroName, nlp);
        String sub = xs.version != null && !xs.version.isEmpty() ? "小米 / Redmi 耳机 · 固件 " + xs.version : "小米 / Redmi 耳机";
        heroSub = Ui.text(ctx, sub, 12.5f, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroSub, slp);
        heroStatus = Ui.text(ctx, "", 12, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams stlp = Ui.matchWrap();
        stlp.topMargin = Ui.dp(ctx, 6);
        left.addView(heroStatus, stlp);
        top.addView(left, Ui.weight());
        heroRing = new BatteryRingView(ctx);
        int head = -1;
        if (xs.left >= 0) head = xs.left;
        if (xs.right >= 0) head = head < 0 ? xs.right : Math.min(head, xs.right);
        if (xs.caseLevel >= 0) head = head < 0 ? xs.caseLevel : Math.min(head, xs.caseLevel);
        heroRing.set(head, xs.leftCharging || xs.rightCharging || xs.caseCharging);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 104), Ui.dp(ctx, 104));
        rlp.setMarginStart(Ui.dp(ctx, 6));
        top.addView(heroRing, rlp);
        col.addView(top, Ui.matchWrap());
        addHeroError(col);

        if (xs.hasBattery()) {
            LinearLayout row = Ui.row(ctx);
            LinearLayout.LayoutParams blp = Ui.matchWrap();
            blp.topMargin = Ui.dp(ctx, 10);
            batMulti = true;
            batLabels[0] = "左耳";
            batLabels[1] = "右耳";
            batLabels[2] = "充电盒";
            for (int i = 0; i < 3; i++) {
                TextView pill = batteryPill(i);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) lp.setMarginStart(Ui.dp(ctx, 6));
                row.addView(pill, lp);
            }
            col.addView(row, blp);
        }
        if (xs.noiseMode >= 0) addModeBox(col, false, xs.noiseMode);
        addMediaRow(col);
        LinearLayout actions = buildActionRow(xs.displayName(), true, false);
        col.addView(actions, topMargin(Ui.dp(ctx, 12)));
    }

    private void buildThirdPartyStage() {
        PodRuntime.ThirdPartyState ts = rt.thirdParty();
        LinearLayout col = newStageCard();
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = Ui.column(ctx);
        heroKicker = Ui.text(ctx, Brands.shortLabel(ts.brand()).toUpperCase(Locale.ROOT) + " · BLE", 10, Ui.accentColor(ctx), true);
        heroKicker.setTypeface(Typeface.MONOSPACE);
        heroKicker.setLetterSpacing(0.08f);
        left.addView(heroKicker);
        heroName = Ui.text(ctx, ts.displayName(), 25, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroName, nlp);
        heroSub = Ui.text(ctx, "标准 BLE 连接 · 电量与设备信息", 12.5f, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 2);
        left.addView(heroSub, slp);
        heroStatus = Ui.text(ctx, "", 12, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams stlp = Ui.matchWrap();
        stlp.topMargin = Ui.dp(ctx, 6);
        left.addView(heroStatus, stlp);
        top.addView(left, Ui.weight());
        heroRing = new BatteryRingView(ctx);
        heroRing.set(ts.battery, false);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 104), Ui.dp(ctx, 104));
        rlp.setMarginStart(Ui.dp(ctx, 6));
        top.addView(heroRing, rlp);
        col.addView(top, Ui.matchWrap());
        addHeroError(col);

        addMediaRow(col);
        LinearLayout actions = buildActionRow(ts.displayName(), false, true);
        col.addView(actions, topMargin(Ui.dp(ctx, 12)));
    }

    /** Full-width error line under the stage top row (Xiaomi / third-party). Updated in bind(). */
    private void addHeroError(LinearLayout col) {
        heroError = Ui.text(ctx, "", 12.5f, ctx.getColor(R.color.danger), false);
        heroError.setLineSpacing(0f, 1.2f);
        heroError.setMaxLines(3);
        heroError.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroError.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 8);
        col.addView(heroError, lp);
    }

    private void bindHeroError(String err) {
        if (heroError == null) return;
        String text = err == null ? "" : err;
        syncText(heroError, text);
        heroError.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private TextView batteryPill(int index) {
        TextView tv = Ui.text(ctx, "--", 12, ctx.getColor(R.color.text), true);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(blend(ctx.getColor(R.color.card), Ui.accentColor(ctx), 0.07f));
        bg.setCornerRadius(Ui.dp(ctx, 13));
        tv.setBackground(bg);
        tv.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6));
        batVal[index] = tv;
        return tv;
    }

    private LinearLayout.LayoutParams topMargin(int dp) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = dp;
        return lp;
    }

    private void addModeBox(LinearLayout col, boolean airpods, int xiaomiMode) {
        modeBox = Ui.column(ctx);
        LinearLayout.LayoutParams boxLp = Ui.matchWrap();
        boxLp.topMargin = Ui.dp(ctx, 12);
        TextView label = Ui.text(ctx, "降噪模式", 11.5f, ctx.getColor(R.color.sub), true);
        modeBox.addView(label);
        if (airpods) {
            Controls.ListeningMode[] modes = Controls.ListeningMode.values();
            String[] labels = new String[modes.length];
            for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
            modeSeg = new SegmentedControl(ctx, labels, selectedModeIndex(rt.state()),
                    i -> rt.setListeningMode(modes[i].value));
        } else {
            String[] labels = {"关闭", "降噪", "通透"};
            modeSeg = new SegmentedControl(ctx, labels, xiaomiMode <= 2 ? xiaomiMode : -1,
                    i -> rt.xiaomiSetNoise(i));
        }
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 6);
        modeBox.addView(modeSeg, slp);
        col.addView(modeBox, boxLp);
    }

    private void addMediaRow(LinearLayout col) {
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 12);
        LinearLayout mcol = Ui.column(ctx);
        mcol.addView(Ui.text(ctx, "媒体控制", 11.5f, ctx.getColor(R.color.sub), true));
        if (hasNotificationAccess()) {
            mediaInfo = Ui.text(ctx, "控制手机当前媒体播放", 11, ctx.getColor(R.color.text3), false);
            mediaInfo.setSingleLine(true);
            mediaInfo.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mcol.addView(mediaInfo);
        }
        row.addView(mcol, Ui.weight());
        if (hasNotificationAccess()) {
            row.addView(mediaButton(R.drawable.ic_media_prev, "上一首", () -> rt.mediaPrevious()));
            View play = mediaButton(R.drawable.ic_media_playpause, "播放或暂停", () -> rt.mediaPlayPause());
            LinearLayout.LayoutParams plp = Ui.wrap();
            plp.setMarginStart(Ui.dp(ctx, 8));
            plp.setMarginEnd(Ui.dp(ctx, 8));
            row.addView(play, plp);
            row.addView(mediaButton(R.drawable.ic_media_next, "下一首", () -> rt.mediaNext()));
        } else {
            TextView grant = Ui.button(ctx, "开启通知使用权", false);
            grant.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 5), Ui.dp(ctx, 12), Ui.dp(ctx, 5));
            Ui.clickable(grant, () -> host.openPage("notification", 0));
            row.addView(grant);
        }
        col.addView(row, lp);
    }

    private View mediaButton(int iconRes, String desc, Runnable action) {
        FrameLayout box = new FrameLayout(ctx);
        box.setContentDescription(desc);
        box.setBackground(Ui.rippleCapsule(ctx, Ui.accentSoftColor(ctx), ctx.getColor(R.color.ripple)));
        ImageView iv = Ui.icon(ctx, iconRes, 18, Ui.accentColor(ctx));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18), Gravity.CENTER);
        box.addView(iv, ip);
        box.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38)));
        Ui.clickable(box, action);
        return box;
    }

    private LinearLayout buildActionRow(String currentName, boolean canFind, boolean thirdParty) {
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (canFind) {
            findAction = actionChip("查找耳机", false);
            Ui.clickable(findAction, () -> {
                if (rt.xiaomiMode()) {
                    rt.xiaomiFind(!rt.xiaomi().ringing);
                } else if (rt.thirdPartyMode()) {
                    // not offered
                } else {
                    if (rt.isFinding()) {
                        rt.setFinding(false);
                    } else if (!scanPermOk()) {
                        findAfterPermission = true;
                        host.requestCorePermissions();
                    } else {
                        rt.setFinding(true);
                        host.openDeviceTab(0);
                    }
                }
            });
            row.addView(findAction);
        }
        TextView rename = actionChip("重命名", false);
        Ui.clickable(rename, () -> host.showRenameDialog(currentName));
        LinearLayout.LayoutParams rlp = Ui.wrap();
        if (row.getChildCount() > 0) rlp.setMarginStart(Ui.dp(ctx, 8));
        row.addView(rename, rlp);
        TextView more = actionChip(thirdParty ? "设备信息" : "全部控制", true);
        Ui.clickable(more, () -> {
            if (thirdParty) host.openDeviceTab(1);
            else host.openDeviceTab(0);
        });
        LinearLayout.LayoutParams mlp = Ui.wrap();
        mlp.setMarginStart(Ui.dp(ctx, 8));
        row.addView(more, mlp);
        return row;
    }

    private TextView actionChip(String label, boolean primary) {
        TextView tv = Ui.button(ctx, label, primary);
        tv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 5), Ui.dp(ctx, 12), Ui.dp(ctx, 5));
        tv.setMinHeight(Ui.dp(ctx, 34));
        tv.setTextSize(13);
        return tv;
    }

    private static int selectedModeIndex(Session.State st) {
        int mode = st.listeningMode();
        for (Controls.ListeningMode m : Controls.ListeningMode.values()) {
            if (m.value == mode) return m.value - 1;
        }
        return -1;
    }

    // ---- quick tools -------------------------------------------------------
    private void buildToolGrid() {
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            boolean officialApp = Brands.isThirdParty(ts.brand());
            LinearLayout row1 = Ui.row(ctx);
            addTile(row1, R.drawable.ic_ui_control, "控制中心",
                    officialApp ? "媒体控制 · 官方 App" : "媒体控制",
                    () -> host.openDeviceTab(0));
            addTile(row1, R.drawable.ic_ui_info, "设备信息与固件", "型号 · 序列号 · 升级指引",
                    () -> host.openDeviceTab(1));
            addTileRow(row1, true);

            LinearLayout row2 = Ui.row(ctx);
            addTile(row2, R.drawable.ic_ui_shield, "权限与保活", permissionSummary(),
                    () -> host.openSettingsSubpage("permissions"));
            addTile(row2, R.drawable.ic_ui_settings, "使用偏好", "自动重连 · 弹窗 · 灵动岛",
                    () -> host.openSettingsSubpage("behavior"));
            addTileRow(row2, false);
            return;
        }
        if (rt.xiaomiMode()) {
            LinearLayout row1 = Ui.row(ctx);
            addTile(row1, R.drawable.ic_ui_control, "控制中心", "降噪 · 媒体 · 查找",
                    () -> host.openDeviceTab(0));
            addTile(row1, R.drawable.ic_ui_sound, "音效空间", "均衡器 · 空间音频",
                    () -> host.openDeviceTab(1));
            addTileRow(row1, true);

            LinearLayout row2 = Ui.row(ctx);
            addTile(row2, R.drawable.ic_ui_settings, "触控与高级", "触控 · 贴合 · 通话",
                    () -> host.openDeviceTab(2));
            addTile(row2, R.drawable.ic_ui_shield, "权限与保活", permissionSummary(),
                    () -> host.openSettingsSubpage("permissions"));
            addTileRow(row2, false);
            return;
        }
        LinearLayout row1 = Ui.row(ctx);
        addTile(row1, R.drawable.ic_ui_control, "控制中心", "降噪 · 媒体 · 查找",
                () -> host.openDeviceTab(0));
        addTile(row1, R.drawable.ic_ui_health, "听力与健康", "实时心率（兼容设备）",
                () -> host.openDeviceTab(1));
        addTileRow(row1, true);

        LinearLayout row2 = Ui.row(ctx);
        addTile(row2, R.drawable.ic_ui_sound, "按键与音效", "按键 · 均衡器 · 助听与 ATT",
                () -> host.openSettingsSubpage("headphones"));
        addTile(row2, R.drawable.ic_ui_shield, "权限与保活", permissionSummary(),
                () -> host.openSettingsSubpage("permissions"));
        addTileRow(row2, false);
    }

    private void addTileRow(LinearLayout row, boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), first ? Ui.dp(ctx, 8) : Ui.dp(ctx, 8), Ui.dp(ctx, 16), Ui.dp(ctx, 0));
        container.addView(row, lp);
    }

    private void addTile(LinearLayout row, int iconRes, String title, String sub, Runnable action) {
        LinearLayout tile = Ui.column(ctx);
        applyCardBackground(tile, 20);
        tile.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        tile.setMinimumHeight(Ui.dp(ctx, 94));
        FrameLayout badge = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, 11));
        badge.setBackground(bg);
        ImageView iv = Ui.icon(ctx, iconRes, 20, Ui.accentColor(ctx));
        badge.addView(iv, new FrameLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Gravity.CENTER));
        tile.addView(badge, new LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
        TextView t = Ui.text(ctx, title, 14, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(ctx, 8);
        tile.addView(t, tlp);
        TextView s = Ui.text(ctx, sub, 11.5f, ctx.getColor(R.color.sub), false);
        s.setLineSpacing(0f, 1.15f);
        s.setMaxLines(2);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 2);
        tile.addView(s, slp);
        if (action != null) Ui.clickable(tile, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(Ui.dp(ctx, 8));
        row.addView(tile, lp);
    }

    // ---- battery history ---------------------------------------------------
    private void buildHistoryCard() {
        if (recentHistory().size() < 2) return;
        LinearLayout hc = Ui.column(ctx);
        sparkView = new SparkView(ctx);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 68));
        splp.topMargin = Ui.dp(ctx, 4);
        hc.addView(sparkView, splp);
        historySub = Ui.text(ctx, "", 12.5f, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams hslp = Ui.matchWrap();
        hslp.topMargin = Ui.dp(ctx, 4);
        hc.addView(historySub, hslp);
        addCard("电量趋势（近 6 小时）", hc);
    }

    // ---- firmware ----------------------------------------------------------
    private void buildFirmwareCard() {
        LinearLayout col = Ui.column(ctx);
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            String fw = ts.firmware == null || ts.firmware.isEmpty() ? "未上报" : ts.firmware;
            fwStatus = Ui.text(ctx, "当前固件：" + fw, 15, ctx.getColor(R.color.text), true);
            col.addView(fwStatus);
            fwDetail = Ui.text(ctx, "仅提供版本查看与官方升级指引，不下载、不刷写固件。", 12.5f, ctx.getColor(R.color.sub), false);
            fwDetail.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams dlp = Ui.matchWrap();
            dlp.topMargin = Ui.dp(ctx, 4);
            col.addView(fwDetail, dlp);
            fwButton = Ui.button(ctx, "查看升级指引", false);
            Ui.clickable(fwButton, () -> host.openDeviceTab(1));
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Ui.dp(ctx, 10);
            col.addView(fwButton, blp);
            addCard("固件与升级", col);
            return;
        }
        fwStatus = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), true);
        col.addView(fwStatus);
        fwDetail = Ui.text(ctx, "", 12.5f, ctx.getColor(R.color.sub), false);
        fwDetail.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Ui.dp(ctx, 4);
        col.addView(fwDetail, dlp);
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Ui.dp(ctx, 10);
        fwButton = Ui.button(ctx, "检查固件更新", false);
        Ui.clickable(fwButton, () -> rt.checkFirmwareUpdates());
        row.addView(fwButton);
        TextView details = Ui.button(ctx, "查看详情", false);
        Ui.clickable(details, () -> host.openDeviceTab(infoTab()));
        LinearLayout.LayoutParams dtlp = Ui.wrap();
        dtlp.setMarginStart(Ui.dp(ctx, 8));
        row.addView(details, dtlp);
        col.addView(row, rlp);
        fwMsg = Ui.text(ctx, "", 11.5f, ctx.getColor(R.color.text3), false);
        fwMsg.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams mlp = Ui.matchWrap();
        mlp.topMargin = Ui.dp(ctx, 6);
        col.addView(fwMsg, mlp);
        addCard("固件与升级", col);
    }

    // ---- devices -----------------------------------------------------------
    private void buildDevicesCard() {
        LinearLayout col = Ui.column(ctx);
        if (!corePermOk()) {
            col.addView(Ui.text(ctx, "授权蓝牙权限后，可在这里查看并切换已配对的耳机。", 13, ctx.getColor(R.color.sub), false));
            TextView grant = Ui.button(ctx, "去授权", false);
            Ui.clickable(grant, host::requestCorePermissions);
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 10);
            col.addView(grant, lp);
            addCard("我的设备", col);
            return;
        }
        if (!rt.isBluetoothEnabled()) {
            col.addView(Ui.text(ctx, "系统蓝牙未开启，无法读取已配对耳机。", 13, ctx.getColor(R.color.sub), false));
            TextView open = Ui.button(ctx, "去开启蓝牙", false);
            Ui.clickable(open, () -> host.openPage("bluetooth", 0));
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 10);
            col.addView(open, lp);
            addCard("我的设备", col);
            return;
        }
        List<PodRuntime.DeviceEntry> all = safeBonded();
        List<PodRuntime.DeviceEntry> earbuds = new ArrayList<>();
        int watchCount = 0;
        for (PodRuntime.DeviceEntry d : all) {
            if (DeviceProfiles.isEarbudKind(d.kind) || d.airpods || d.xiaomi || d.thirdParty) earbuds.add(d);
            else if (DeviceProfiles.isPreparedFutureKind(d.kind)) watchCount++;
        }
        PodRuntime.Connection conn = rt.connection();
        if (earbuds.isEmpty()) {
            col.addView(Ui.text(ctx, "还没有已配对的耳机，去设备页扫描或先在系统蓝牙里配对。", 13, ctx.getColor(R.color.sub), false));
        } else {
            int shown = 0;
            for (PodRuntime.DeviceEntry d : earbuds) {
                if (shown >= 4) break;
                boolean connectingThis = conn == PodRuntime.Connection.CONNECTING && d.address.equals(rt.address());
                boolean connectedThis = conn == PodRuntime.Connection.CONNECTED && d.address.equals(rt.address());
                String title = d.name;
                String saved = rt.profileName(d.address);
                if (saved != null && !saved.isEmpty()) title = saved;
                String sys = d.systemConnected == null ? "" : d.systemConnected ? "系统已连接" : "系统未连接";
                String brand = DeviceProfiles.label(d.kind == null ? DeviceProfiles.kindOf(d.name) : d.kind);
                String sub = join(" · ", brand, sys);
                String actionLabel = connectedThis ? "断开" : connectingThis ? "取消" : "连接";
                Runnable action;
                if (connectingThis) action = () -> rt.disconnect();
                else if (connectedThis) action = () -> rt.disconnect();
                else action = () -> rt.connect(d.address);
                View row = deviceRow(monogram(d), title, sub, actionLabel, connectedThis, action);
                if (shown > 0) col.addView(Ui.divider(ctx));
                col.addView(row);
                shown++;
            }
            if (earbuds.size() > 4) {
                TextView more = Ui.text(ctx, "还有 " + (earbuds.size() - 4) + " 个已配对耳机，前往设备页查看全部。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams lp = Ui.matchWrap();
                lp.topMargin = Ui.dp(ctx, 8);
                col.addView(more, lp);
            }
        }
        if (watchCount > 0) {
            TextView note = Ui.text(ctx, "另外识别到 " + watchCount + " 个手表 / 手环设备，设备中枢将在后续版本支持。", 11.5f, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(ctx, 8);
            col.addView(note, lp);
        }
        col.addView(Ui.divider(ctx));
        col.addView(Ui.item(ctx, null, "配对、扫描与全部设备", "管理设备", false, true, () -> host.switchTab(2)));
        addCard("我的设备", col);
    }

    private View deviceRow(String badgeText, String title, String sub, String actionLabel,
                           boolean connected, Runnable action) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10));
        r.setMinimumHeight(Ui.dp(ctx, 46));
        TextView badge = Ui.text(ctx, badgeText, 15, connected ? Ui.onAccentColor(ctx) : Ui.accentColor(ctx), true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(connected ? Ui.accentColor(ctx) : Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, 12));
        badge.setBackground(bg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38));
        r.addView(badge, blp);
        LinearLayout text = Ui.column(ctx);
        TextView t = Ui.text(ctx, title, 15, ctx.getColor(R.color.text), connected);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(t);
        TextView s = Ui.text(ctx, sub, 12, ctx.getColor(R.color.sub), false);
        s.setMaxLines(1);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(s);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Ui.dp(ctx, 11));
        r.addView(text, tlp);
        TextView btn = Ui.button(ctx, actionLabel, false);
        btn.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 5), Ui.dp(ctx, 12), Ui.dp(ctx, 5));
        btn.setMinHeight(Ui.dp(ctx, 34));
        btn.setTextSize(13);
        if (action != null) Ui.clickable(btn, action);
        LinearLayout.LayoutParams lp = Ui.wrap();
        lp.setMarginStart(Ui.dp(ctx, 8));
        r.addView(btn, lp);
        return r;
    }

    // ---- optimisation card ------------------------------------------------
    private void buildOptimizationCard() {
        boolean needNotif = !hasNotificationAccess();
        boolean needNotifyPerm = !notificationsEnabled();
        boolean needBattery = !batteryIgnored();
        boolean needOverlay = rt.island() && !Settings.canDrawOverlays(ctx);
        int count = (needNotif ? 1 : 0) + (needNotifyPerm ? 1 : 0)
                + (needBattery ? 1 : 0) + (needOverlay ? 1 : 0);
        if (count == 0) return;
        List<View> rows = new ArrayList<>();
        if (needNotif) rows.add(Ui.item(ctx, "开启通知使用权", "媒体控制与入耳自动暂停需要", "去开启", false, true, () -> host.openPage("notification", 0)));
        if (needNotifyPerm) rows.add(Ui.item(ctx, "开启通知权限", "常驻状态通知与低电量提醒", "去开启", false, true, () -> host.openPage("appnotify", 0)));
        if (needBattery) rows.add(Ui.item(ctx, "电池优化白名单", "避免后台被系统清理", "去设置", false, true, () -> host.openPage("battery", 0)));
        if (needOverlay) rows.add(Ui.item(ctx, "悬浮窗权限", "灵动岛悬浮胶囊需要", "去设置", false, true, () -> host.openPage("overlay", 0)));

        LinearLayout col = Ui.column(ctx);
        LinearLayout header = Ui.row(ctx);
        header.setMinimumHeight(Ui.dp(ctx, 48));
        header.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
        TextView title = Ui.text(ctx, "体验优化 · " + count + " 项待开启", 15, ctx.getColor(R.color.text), true);
        header.addView(title, Ui.weight());
        optIndicator = Ui.text(ctx, optExpanded ? "收起 ▴" : "展开 ▾", 12, Ui.accentColor(ctx), true);
        header.addView(optIndicator);
        col.addView(header, Ui.matchWrap());

        optList = Ui.column(ctx);
        for (View row : rows) {
            optList.addView(Ui.divider(ctx));
            optList.addView(row);
        }
        optList.setVisibility(optExpanded ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams llp = Ui.matchWrap();
        llp.topMargin = Ui.dp(ctx, 2);
        col.addView(optList, llp);

        Ui.clickable(header, () -> {
            optExpanded = !optExpanded;
            optList.setVisibility(optExpanded ? View.VISIBLE : View.GONE);
            optIndicator.setText(optExpanded ? "收起 ▴" : "展开 ▾");
        });
        addCard(null, col);
    }

    // ---- update banner -----------------------------------------------------
    private void buildUpdaterBanner() {
        LinearLayout col = Ui.column(ctx);
        updTitle = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), true);
        col.addView(updTitle);
        updDetail = Ui.text(ctx, "", 12.5f, ctx.getColor(R.color.sub), false);
        updDetail.setLineSpacing(0f, 1.2f);
        updDetail.setMaxLines(2);
        updDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Ui.dp(ctx, 3);
        col.addView(updDetail, dlp);
        updBtn = Ui.button(ctx, "下载更新", true);
        Ui.clickable(updBtn, () -> {
            AppUpdater.State us = updater.state();
            if (us.readyToInstall) {
                if (!us.canInstallPackages) updater.openInstallPermissionSettings();
                else updater.installReady();
            } else if (us.downloading) {
                // busy
            } else if (us.hasUpdate) {
                updater.downloadNow();
            }
        });
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.topMargin = Ui.dp(ctx, 8);
        col.addView(updBtn, blp);
        addCard("软件更新", col);
    }

    // ---- bind --------------------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        if (conn != PodRuntime.Connection.CONNECTED) {
            if (conn == PodRuntime.Connection.CONNECTING) {
                syncText(welcomeTitle, "正在连接…");
                syncText(welcomeSub, join(" · ", connectingName(), connectingAddress().isEmpty() ? null : connectingAddress()));
                if (welcomeError != null) welcomeError.setVisibility(View.GONE);
            } else if (welcomeError != null) {
                String err = rt.error() == null ? "" : rt.error();
                syncText(welcomeError, err);
                welcomeError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
            }
            bindUpdater();
            return;
        }
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            syncText(heroName, ts.displayName());
            syncText(heroStatus, ts.gattConnected ? "标准 BLE 已连接" : "系统音频已连接");
            bindHeroError(ts.error);
            if (heroRing != null) heroRing.set(ts.battery, false);
        } else if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            syncText(heroName, xs.displayName());
            String sub = xs.version != null && !xs.version.isEmpty() ? "小米 / Redmi 耳机 · 固件 " + xs.version : "小米 / Redmi 耳机";
            syncText(heroSub, sub);
            String wearing = xs.inEarRaw >= 0 ? XiaomiProtocol.parseInEar(xs.inEarRaw).label() : "";
            String charging = (xs.leftCharging || xs.rightCharging || xs.caseCharging) ? "充电中" : "";
            syncText(heroStatus, join(" · ", wearing, charging));
            bindHeroError(xs.error);
            if (heroRing != null) {
                int head = -1;
                if (xs.left >= 0) head = xs.left;
                if (xs.right >= 0) head = head < 0 ? xs.right : Math.min(head, xs.right);
                if (xs.caseLevel >= 0) head = head < 0 ? xs.caseLevel : Math.min(head, xs.caseLevel);
                heroRing.set(head, xs.leftCharging || xs.rightCharging || xs.caseCharging);
            }
            if (batMulti && batVal[0] != null) {
                syncText(batVal[0], "左 " + (xs.left >= 0 ? xs.left + "%" : "--") + (xs.leftCharging ? " ⚡" : ""));
                syncText(batVal[1], "右 " + (xs.right >= 0 ? xs.right + "%" : "--") + (xs.rightCharging ? " ⚡" : ""));
                syncText(batVal[2], "盒 " + (xs.caseLevel >= 0 ? xs.caseLevel + "%" : "--") + (xs.caseCharging ? " ⚡" : ""));
            }
            if (modeSeg != null && xs.noiseMode >= 0 && xs.noiseMode <= 2) modeSeg.select(xs.noiseMode);
            if (findAction != null) {
                Ui.styleButton(ctx, findAction, xs.ringing ? "停止响铃" : "查找耳机", false);
                findAction.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 5), Ui.dp(ctx, 12), Ui.dp(ctx, 5));
            }
        } else {
            syncText(heroName, st.name());
            String sub = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                    st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null);
            syncText(heroSub, sub);
            if (heroSub != null) heroSub.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
            String ear = st.hasEar ? earLabel(st.earSummary()) : "";
            boolean charging = (st.batteryLeft != null && st.batteryLeft.status == 1)
                    || (st.batteryRight != null && st.batteryRight.status == 1)
                    || (st.batteryCase != null && st.batteryCase.status == 1)
                    || (st.batterySingle != null && st.batterySingle.status == 1);
            syncText(heroStatus, join(" · ", ear, charging ? "充电中" : ""));
            if (heroRing != null) heroRing.set(st.headlineBattery(), charging);
            if (batVal[0] != null) {
                if (batMulti) {
                    syncText(batVal[0], "左 " + (st.batteryLeft != null ? st.batteryLeft.level + "%" : "--")
                            + (st.batteryLeft != null && st.batteryLeft.status == 1 ? " ⚡" : ""));
                    syncText(batVal[1], "右 " + (st.batteryRight != null ? st.batteryRight.level + "%" : "--")
                            + (st.batteryRight != null && st.batteryRight.status == 1 ? " ⚡" : ""));
                    syncText(batVal[2], "盒 " + (st.batteryCase != null ? st.batteryCase.level + "%" : "--")
                            + (st.batteryCase != null && st.batteryCase.status == 1 ? " ⚡" : ""));
                } else if (st.batterySingle != null) {
                    syncText(batVal[0], "耳机 " + st.batterySingle.level + "%" + (st.batterySingle.status == 1 ? " ⚡" : ""));
                }
            }
            if (modeSeg != null) {
                int mask = st.listeningModeSet();
                for (int i = 0; i < 4; i++) {
                    boolean allowed = mask == 0 || (mask & (1 << i)) != 0;
                    modeSeg.setSegmentEnabled(i, allowed);
                }
                int idx = selectedModeIndex(st);
                if (idx >= 0) modeSeg.select(idx);
            }
            if (findAction != null) {
                Ui.styleButton(ctx, findAction, rt.isFinding() ? "停止查找" : "查找耳机", false);
            }
        }
        if (mediaInfo != null) {
            String np = rt.mediaNowPlaying();
            syncText(mediaInfo, np == null || np.isEmpty() ? "控制手机当前媒体播放" : np);
        }
        bindHistory();
        bindFirmware();
        bindUpdater();
    }

    private void bindHistory() {
        List<Float> recent = recentHistory();
        if (sparkView == null || recent.size() < 2) return;
        float[] values = new float[recent.size()];
        float min = 100, max = 0;
        for (int i = 0; i < values.length; i++) {
            values[i] = recent.get(i);
            min = Math.min(min, values[i]);
            max = Math.max(max, values[i]);
        }
        if (historyValues == null || !Arrays.equals(historyValues, values)) {
            historyValues = values;
            sparkView.setValues(values);
        }
        syncText(historySub, "最低 " + (int) min + "% · 最高 " + (int) max + "% · 采样 " + values.length + " 次");
    }

    private void bindFirmware() {
        if (fwStatus == null) return;
        if (rt.thirdPartyMode()) {
            String fw = rt.thirdParty().firmware;
            syncText(fwStatus, "当前固件：" + (fw == null || fw.isEmpty() ? "未上报" : fw));
            return;
        }
        Firmware.Result r = rt.xiaomiMode() ? rt.xiaomiFirmwareResult() : rt.appleFirmwareResult();
        String title;
        int color;
        switch (r.status) {
            case CURRENT:
                title = "已是最新版本";
                color = R.color.green;
                break;
            case UPDATE_AVAILABLE:
                title = "发现可用更新";
                color = R.color.warn;
                break;
            case DIFFERENT:
                title = "版本与目录记录不同";
                color = R.color.sub;
                break;
            default:
                title = "暂无固件目录数据";
                color = R.color.sub;
                break;
        }
        syncText(fwStatus, title);
        fwStatus.setTextColor(ctx.getColor(color));
        StringBuilder sb = new StringBuilder();
        sb.append("当前固件：").append(r.current == null || r.current.isEmpty() ? "未上报" : r.current);
        if (r.latest != null) sb.append(" · 目录：").append(r.latest);
        if (r.note != null && !r.note.isEmpty()) sb.append("\n说明：").append(r.note);
        syncText(fwDetail, sb.toString());
        boolean busy = rt.firmwareBusy();
        Ui.styleButton(ctx, fwButton, busy ? "检查中…" : "检查固件更新", false);
        fwButton.setEnabled(!busy);
        fwButton.setAlpha(busy ? 0.55f : 1f);
        String msg = rt.firmwareMessage();
        syncText(fwMsg, msg == null ? "" : msg);
    }

    private void bindUpdater() {
        if (updTitle == null) return;
        AppUpdater.State us = updater.state();
        if (us.readyToInstall) {
            syncText(updTitle, "更新已下载 · v" + us.latestVersion);
            syncText(updDetail, us.canInstallPackages ? "点击安装并确认，即可升级到新版本。" : "需要先允许“安装未知应用”，再回来安装。");
            syncText(updBtn, us.canInstallPackages ? "安装更新" : "去授权安装");
            updBtn.setEnabled(true);
            updBtn.setAlpha(1f);
        } else if (us.downloading) {
            syncText(updTitle, "正在下载 v" + us.latestVersion + " · " + us.progress + "%");
            syncText(updDetail, us.error == null || us.error.isEmpty() ? "下载完成后会校验 SHA-256 与签名。" : us.error);
            syncText(updBtn, "下载中 " + us.progress + "%");
            updBtn.setEnabled(false);
            updBtn.setAlpha(0.55f);
        } else {
            syncText(updTitle, "发现新版本 v" + us.latestVersion);
            String err = us.error == null ? "" : us.error;
            if (!err.isEmpty()) {
                syncText(updDetail, err);
                syncText(updBtn, "重试下载");
            } else {
                syncText(updDetail, us.releaseNotes == null || us.releaseNotes.isEmpty() ? "从 GitHub Releases 获取更新。" : us.releaseNotes);
                syncText(updBtn, "下载更新");
            }
            updBtn.setEnabled(true);
            updBtn.setAlpha(1f);
        }
    }
}
