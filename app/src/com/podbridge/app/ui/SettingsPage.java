package com.podbridge.app.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.AppUpdater;
import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.AppleAtt;
import com.podbridge.app.core.Backup;
import com.podbridge.app.core.HearingLog;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Tab 3: settings hub — appearance, behavior, permissions, headphone controls, updates and about. */
public final class SettingsPage extends Page {
    private static final Object[][] CONN_TOGGLES = {
            {"自动连接", "自动连接此设备", Controls.AUTOMATIC_CONNECTION},
            {"允许自动回连", "固件级的自动连接开关", Controls.ALLOW_AUTO_CONNECT},
            {"自动接听来电", "来电自动接听", Controls.AUTO_ANSWER_MODE},
            {"软件静音", "通话中的软件静音", Controls.SOFTWARE_MUTE_CONFIG},
    };

    private Ui.Row permOverlay, permNotification, permNotify, permBattery, permPhone, permBluetooth;
    private AppleSwitch swAutoConnect, swPopup, swEarAuto, swStemKeys, swClaim, swHeadGestures, swAutoReconnect, swIsland;
    private LinearLayout headGestureAuthRow;
    private Ui.Slider lowBatterySlider;
    private SegmentedControl appearanceSeg;
    private View[] accentCells;
    private View[] accentDots;
    private TextView[] accentChecks;
    private FrameLayout[] bgThumbBoxes;
    private TextView[] bgThumbMarks;
    private View[] bgThumbCells;
    private TextView[] cycleChips;
    private final Map<Integer, AppleSwitch> unknownSwitches = new LinkedHashMap<>();

    private Ui.Choices singleChoice, doubleChoice, rightHoldChoice, leftHoldChoice;
    private final Map<Integer, AppleSwitch> connSwitches = new LinkedHashMap<>();
    private Ui.Choices crownChoice;
    private Ui.Choices micChoice, swipeChoice, dblSpeedChoice, holdSpeedChoice;
    private Ui.Slider chimeSlider, toneVolSlider;
    private AppleSwitch aidEnrolledSwitch, aidEnabledSwitch;
    private AppleSwitch eqEnableSwitch;
    private Ui.Choices eqPresetChoice;
    private Ui.Slider eqLowSlider, eqMidSlider, eqHighSlider;
    private final boolean[] eqOn = {false};
    private final int[] eqVals = {50, 50, 50};
    private String lastEqSig;
    private AppleSwitch tonePhoneSwitch, toneMediaSwitch;
    // AirPods ATT advanced audio
    private AppleSwitch attLoudSwitch, attTransEnabledSwitch, attTransConvSwitch, attHearConvSwitch;
    private Ui.Slider attTransNetSlider, attTransBalanceSlider, attTransAmbientSlider, attTransOwnVoiceSlider;
    private Ui.Slider attHearNetSlider, attHearBalanceSlider, attHearToneSlider, attHearAmbientSlider, attHearOwnVoiceSlider;
    private final Ui.Slider[][] attHearBands = new Ui.Slider[2][8];
    private static final int[] AUDIOGRAM_FREQS = {250, 500, 1000, 2000, 3000, 4000, 6000, 8000};
    private AppleAtt.TransparencySettings attTransDraft;
    private AppleAtt.HearingAidSettings attHearDraft;
    private TextView attStatus, attErrorView, attRetryBtn;
    private String lastAttValSig = "";
    // GitHub in-app update card
    private AppleSwitch swAutoCheckUpdate, swAutoDownloadUpdate, swWifiOnlyUpdate;
    private TextView updStatus, updDetail, updMsg, updCheckBtn, updActionBtn;
    private AppleSwitch swDevMode;
    private AppleSwitch swOffline;
    /** null = settings hub; otherwise one of appearance/behavior/headphones/permissions/update/developer/data/hearing/about. */
    private String settingsSubpage = null;
    /** Collapsed-by-default state for lower-frequency headphone cards. */
    private final Map<String, Boolean> foldState = new LinkedHashMap<>();
    private final AppUpdater updater;
    private final AppUpdater.Listener updateListener = this::refresh;

    public SettingsPage(Host host) {
        super(host);
        updater = AppUpdater.get(ctx);
        updater.addListener(updateListener);
    }

    @Override
    public void onDestroy() {
        updater.removeListener(updateListener);
        super.onDestroy();
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal()).append('|').append(settingsSubpage == null ? "hub" : settingsSubpage);
        // Family + device identity: switching AirPods → Beats while both are CONNECTED must
        // still change the key so the hub hides "耳机与操作" and summaries rebuild.
        CapabilityMatrix.Family fam = conn == PodRuntime.Connection.CONNECTED
                ? rt.family() : CapabilityMatrix.Family.UNKNOWN;
        Models.Model model = st == null ? null : st.model();
        String modelKind = model == null || model.kind == null ? "" : model.kind;
        String deviceName = st == null ? "" : st.name();
        String deviceAddr = rt.address() == null ? "" : rt.address();
        k.append('|').append(fam.name()).append('|').append(deviceName)
                .append('@').append(deviceAddr).append('#').append(modelKind);
        k.append('|').append(rt.developerMode() ? 'D' : '-');
        k.append('|').append(rt.appearance()).append(':').append(rt.accent()).append(':').append(rt.backgroundStyle());
        k.append('|').append(Readiness.fingerprint(ctx));
        AppUpdater.State us = updater.state();
        k.append('|').append(us.hasUpdate ? 'U' : '-').append(us.readyToInstall ? 'R' : '-')
                .append(us.downloading ? 'D' : '-').append(us.latestVersion);
        k.append('|').append(rt.offline() ? 'O' : '-');
        if ("data".equals(settingsSubpage) || "hearing".equals(settingsSubpage)) {
            List<PodRuntime.BatterySample> hist = rt.batteryHistory();
            List<HearingLog.Record> hrs = hearingRecords();
            long histLast = hist.isEmpty() ? 0L : hist.get(hist.size() - 1).t;
            long hearLast = hrs.isEmpty() ? 0L : hrs.get(hrs.size() - 1).at;
            k.append("|d:").append(rt.profiles().size()).append(':').append(hist.size())
                    .append(':').append(histLast).append(':').append(hrs.size()).append(':').append(hearLast);
            return k.toString();
        }
        if (!"headphones".equals(settingsSubpage)) return k.toString();
        if (conn != PodRuntime.Connection.CONNECTED || !isAirpodsFamily(fam)) {
            return k.append("|no|").append(fam.name()).toString();
        }
        k.append('|');
        for (Object[] t : CONN_TOGGLES) {
            int id = (Integer) t[2];
            if (st.toggle(id) != null) k.append(id).append(',');
        }
        k.append('|').append(st.byteValue(Controls.CROWN_ROTATION_DIRECTION) != null ? 'c' : '-');
        k.append('|').append(st.byteValue(Controls.CHIME_VOLUME) != null ? 'v' : '-');
        k.append('|').append(st.byteValue(Controls.IN_CASE_TONE_VOLUME) != null ? 'i' : '-');
        k.append('|').append(st.control(Controls.HEARING_AID) != null ? 'h' : '-');
        k.append('|').append(st.hasPme ? 't' : '-');
        k.append('|').append(st.hasEq ? 'e' : '-');
        k.append('|').append(attSignature(st));
        k.append('|').append(unknownControlSignature(st));
        return k.toString();
    }

    public void openSubpage(String id) {
        if (id == null || id.isEmpty()) return;
        settingsSubpage = "hub".equals(id) ? null : id;
        themeChanged();
        animateContentIn();
        scroll.post(() -> {
            try {
                scroll.scrollTo(0, 0);
            } catch (Throwable ignored) {
            }
        });
    }

    private void goBackToHub() {
        settingsSubpage = null;
        themeChanged();
        animateContentIn();
        scroll.post(() -> {
            try {
                scroll.scrollTo(0, 0);
            } catch (Throwable ignored) {
            }
        });
    }

    private void animateContentIn() {
        container.setAlpha(1f);
        container.setTranslationY(0f);
        if (!Motion.enabled(ctx)) return;
        container.setAlpha(0f);
        container.setTranslationY(Tokens.space(ctx, Tokens.SPACE_12));
        container.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(ctx, Motion.DUR_STANDARD))
                .setInterpolator(Motion.interpolator()).start();
    }

    @Override
    public boolean onBack() {
        if (settingsSubpage != null) {
            goBackToHub();
            return true;
        }
        return false;
    }

    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        permOverlay = permNotification = permNotify = permBattery = permPhone = permBluetooth = null;
        swAutoConnect = swPopup = swEarAuto = swStemKeys = swClaim = swHeadGestures = swAutoReconnect = swIsland = null;
        headGestureAuthRow = null;
        lowBatterySlider = null;
        appearanceSeg = null;
        accentCells = null;
        accentDots = null;
        accentChecks = null;
        bgThumbBoxes = null;
        bgThumbMarks = null;
        bgThumbCells = null;
        cycleChips = null;
        unknownSwitches.clear();
        singleChoice = doubleChoice = rightHoldChoice = leftHoldChoice = null;
        connSwitches.clear();
        crownChoice = null;
        micChoice = swipeChoice = dblSpeedChoice = holdSpeedChoice = null;
        chimeSlider = toneVolSlider = null;
        aidEnrolledSwitch = aidEnabledSwitch = null;
        eqEnableSwitch = null;
        eqPresetChoice = null;
        eqLowSlider = eqMidSlider = eqHighSlider = null;
        lastEqSig = null;
        tonePhoneSwitch = toneMediaSwitch = null;
        attLoudSwitch = attTransEnabledSwitch = attTransConvSwitch = attHearConvSwitch = null;
        attTransNetSlider = attTransBalanceSlider = attTransAmbientSlider = attTransOwnVoiceSlider = null;
        attHearNetSlider = attHearBalanceSlider = attHearToneSlider = attHearAmbientSlider = attHearOwnVoiceSlider = null;
        for (Ui.Slider[] row : attHearBands) java.util.Arrays.fill(row, null);
        attTransDraft = null;
        attHearDraft = null;
        attStatus = attErrorView = attRetryBtn = null;
        lastAttValSig = "";
        swAutoCheckUpdate = swAutoDownloadUpdate = swWifiOnlyUpdate = null;
        updStatus = updDetail = updMsg = updCheckBtn = updActionBtn = null;
        swDevMode = null;
        swOffline = null;

        boolean airpodsConnected = conn == PodRuntime.Connection.CONNECTED && isAirpodsFamily(rt.family());

        if (settingsSubpage == null) {
            addLargeTitle("设置");
            buildSettingsHub(conn);
            return;
        }
        switch (settingsSubpage) {
            case "appearance":
                addSubpageHeader("外观与主题", "深色模式、主题色与背景样式");
                buildAppearancePage();
                break;
            case "behavior":
                addSubpageHeader("使用偏好", "自动连接、重连、弹窗、灵动岛、低电量与桌面小组件");
                buildBehaviorPage();
                break;
            case "headphones":
                addSubpageHeader("耳机与操作", "AirPods 专属按键、长按、听力与均衡器设置");
                if (airpodsConnected) buildConnectedSections(st);
                else buildHeadphonesEmpty();
                break;
            case "permissions":
                addSubpageHeader("权限与保活", "权限状态与厂商后台保活入口");
                buildPermissionsPage();
                break;
            case "update":
                addSubpageHeader("软件更新", "从 GitHub Releases 检查、下载并校验更新");
                buildUpdatePage();
                break;
            case "developer":
                addSubpageHeader("开发者与诊断", "极客遥测、数据包日志与脱敏诊断导出");
                buildDeveloperPage(conn);
                break;
            case "data":
                addSubpageHeader("数据与联网", "本机数据、备份恢复与联网控制");
                buildDataPage();
                break;
            case "hearing":
                addSubpageHeader("听力自测与记录", "5 频应用内筛查 · 非医疗 · 仅本机");
                buildHearingPage();
                break;
            case "about":
                addSubpageHeader("关于与帮助", "版本信息、使用指南与隐私说明");
                buildAboutPage();
                break;
            default:
                settingsSubpage = null;
                addLargeTitle("设置");
                buildSettingsHub(conn);
                break;
        }
    }

    // ---- settings hub ------------------------------------------------------
    private void buildSettingsHub(PodRuntime.Connection conn) {
        CapabilityMatrix.Family family = conn == PodRuntime.Connection.CONNECTED
                ? rt.family() : CapabilityMatrix.Family.UNKNOWN;
        boolean airpodsConnected = conn == PodRuntime.Connection.CONNECTED && isAirpodsFamily(family);

        LinearLayout person = Ui.column(ctx);
        person.addView(hubRow("外", "外观与主题", "深色模式、主题色与背景样式", "appearance"));
        person.addView(Ui.divider(ctx));
        person.addView(hubRow("偏", "使用偏好", "自动连接、重连、开盖弹窗、灵动岛与低电量提醒", "behavior"));
        person.addView(Ui.divider(ctx));
        person.addView(hubRow("听", "听力自测与记录", "5 频应用内筛查 · 非医疗 · 仅本机", "hearing"));
        addCard("个性化", person);

        // Current-headphone card: only AirPods families get the real subpage; Xiaomi /
        // third-party / Beats / UNKNOWN stay hidden (no empty shell entry). While
        // disconnected the explanation row stays so users can still reach the guide.
        if (conn != PodRuntime.Connection.CONNECTED || isAirpodsFamily(family)) {
            String headphonesSummary;
            if (airpodsConnected) {
                headphonesSummary = family == CapabilityMatrix.Family.AIRPODS_PRO3
                        ? "按键、长按、助听、ATT 与均衡器"
                        : "按键、长按与均衡器等专属设置";
            } else {
                headphonesSummary = "连接 AirPods 后可调整专属操作";
            }
            LinearLayout device = Ui.column(ctx);
            device.addView(hubRow("耳", "耳机与操作", headphonesSummary, "headphones"));
            addCard("当前耳机", device);
        }

        LinearLayout app = Ui.column(ctx);
        app.addView(hubRow("权", "权限与保活", Readiness.hubSummary(ctx, PodRuntime.phoneOsLabel()), "permissions"));
        app.addView(Ui.divider(ctx));
        app.addView(hubRow("数", "数据与联网", rt.offline()
                ? "离线模式已开启 · 备份与恢复" : "备份与恢复 · 4 个联网目的地 · 离线开关", "data"));
        app.addView(Ui.divider(ctx));
        app.addView(hubRow("更", "软件更新", updateHubSummary(), "update"));
        app.addView(Ui.divider(ctx));
        app.addView(hubRow("关", "关于与帮助", "使用指南、隐私与数据、版本信息", "about"));
        addCard("信任与系统", app);

        TextView ver = Ui.text(ctx, "听澜 TingLan · 版本 " + appVersion() + " · 本地优先，无账号无广告",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8),
                Tokens.space(ctx, Tokens.SPACE_16), 0);
        container.addView(ver, vlp);
    }

    private LinearLayout hubRow(String badgeText, String title, String sub, String id) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, Tokens.space(ctx, Tokens.SPACE_8));
        r.setMinimumHeight(Ui.dp(ctx, 56));
        TextView badge = Ui.text(ctx, badgeText, Tokens.SP_15, Ui.accentColor(ctx), true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
        badge.setBackground(bg);
        r.addView(badge, new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38)));
        LinearLayout texts = Ui.column(ctx);
        texts.addView(Ui.text(ctx, title, Tokens.SP_15, ctx.getColor(R.color.text), false));
        TextView s = Ui.text(ctx, sub, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        s.setLineSpacing(0f, 1.15f);
        texts.addView(s);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        r.addView(texts, tlp);
        ImageView chev = Ui.icon(ctx, R.drawable.ic_chevron, 16, ctx.getColor(R.color.text3));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        clp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_4));
        r.addView(chev, clp);
        Ui.clickable(r, () -> openSubpage(id));
        return r;
    }

    private void addSubpageHeader(String title, String subtitle) {
        LinearLayout back = Ui.row(ctx);
        back.setGravity(Gravity.CENTER_VERTICAL);
        Tokens.pad(back, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_0);
        TextView arrow = Ui.text(ctx, "‹", Tokens.SP_24, Ui.accentColor(ctx), false);
        arrow.setPadding(0, 0, Tokens.space(ctx, Tokens.SPACE_4), 0);
        back.addView(arrow);
        back.addView(Ui.text(ctx, "设置", Tokens.SP_15, Ui.accentColor(ctx), false));
        Ui.clickable(back, this::goBackToHub);
        container.addView(back);
        TextView tv = Ui.text(ctx, title, Tokens.SP_32, ctx.getColor(R.color.text), true);
        tv.setTypeface(Ui.font(700));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), 0, Tokens.space(ctx, Tokens.SPACE_16), 0);
        container.addView(tv, tlp);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = Ui.text(ctx, subtitle, Tokens.SP_13, ctx.getColor(R.color.sub), false);
            sub.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), 0, Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8));
            container.addView(sub, slp);
        }
    }

    private String updateHubSummary() {
        AppUpdater.State us = updater.state();
        if (us.readyToInstall) return "更新已下载，点击安装";
        if (us.downloading) return "正在下载更新 " + us.progress + "%";
        if (us.hasUpdate) return "发现新版本 v" + us.latestVersion;
        return "当前版本 v" + appVersion();
    }

    // ---- appearance --------------------------------------------------------
    private static final int ACCENT_COUNT = 6;
    private static final int BG_THUMB_COUNT = 6;
    private static final int PREVIEW_RING_DP = 112;
    private static final int PREVIEW_COMPACT_RING_DP = 78;
    private static final int PREVIEW_GLOW_DP = 144;
    private static final int COLOR_DOT_DP = 32;
    private static final int BG_THUMB_W_DP = 44;
    private static final int BG_THUMB_H_DP = 36;
    private static final String[] ACCENT_LABELS = {"系统蓝", "青绿", "紫色", "橙色", "粉色", "绿色"};
    private static final String[] BG_LABELS = {"默认", "晨雾", "海洋", "暮色", "极光", "图片"};
    // Same palettes as MainActivity.buildAppBackground (light/dark, TL→BR). UI index 4 is
    // stored style 5 (aurora); UI index 5 is stored style 4 (custom photo placeholder).
    private static final int[][] BG_LIGHT = {
            {},
            {0xFFEAF2FF, 0xFFF5F7FB, 0xFFE6F4F3},
            {0xFFDCEBFF, 0xFFF0F6FF, 0xFFD9F3F1},
            {0xFFFFE9E2, 0xFFF8ECFF, 0xFFE9E5FF},
            {0xFFE7F0FF, 0xFFF1EAFF, 0xFFE2FBF4},
            {0xFFE6E8EC, 0xFFF7F8FA},
    };
    private static final int[][] BG_DARK = {
            {},
            {0xFF0B1220, 0xFF111214, 0xFF0A191B},
            {0xFF071B2E, 0xFF0A1928, 0xFF062026},
            {0xFF2A1322, 0xFF1A1226, 0xFF101322},
            {0xFF081426, 0xFF141029, 0xFF07201C},
            {0xFF1A1C20, 0xFF2A2D32},
    };

    private void buildAppearancePage() {
        addAppearancePreview();

        LinearLayout ac = Ui.column(ctx);
        String[] lookLabels = {"跟随系统", "浅色", "深色"};
        int look = Math.max(0, Math.min(2, rt.appearance()));
        appearanceSeg = new SegmentedControl(ctx, lookLabels, look, i -> rt.setAppearance(i));
        ac.addView(appearanceSeg);
        TextView lookHint = Ui.text(ctx, "外观、主题色与背景会立即生效，无需重启。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        LinearLayout.LayoutParams lhlp = Ui.matchWrap();
        lhlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        ac.addView(lookHint, lhlp);
        ac.addView(Ui.divider(ctx));
        TextView accentLabel = Ui.text(ctx, "主题色", Tokens.SP_15, ctx.getColor(R.color.text), false);
        LinearLayout.LayoutParams al = Ui.matchWrap();
        al.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        ac.addView(accentLabel, al);
        ac.addView(buildAccentDots());
        ac.addView(Ui.divider(ctx));
        TextView bgLabel = Ui.text(ctx, "背景", Tokens.SP_15, ctx.getColor(R.color.text), false);
        LinearLayout.LayoutParams bl = Ui.matchWrap();
        bl.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        ac.addView(bgLabel, bl);
        ac.addView(buildBackgroundThumbs());
        TextView bgHint = Ui.text(ctx, "“极光”为柔和渐变背景；“相册图片”会打开系统文件选择器，仅保存图片访问授权，不申请存储权限。使用自定义背景时卡片会自动变为半透明玻璃。", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        bgHint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams bhlp = Ui.matchWrap();
        bhlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        ac.addView(bgHint, bhlp);
        addCard(null, ac);
    }

    /** Home-style hero sample card: 112dp ring, 3 readings, mode segment and 78dp preview ring. */
    private void addAppearancePreview() {
        container.addView(Ui.sectionHeader(ctx, "外观预览"));
        FrameLayout root = new FrameLayout(ctx);
        applyCardBackground(root, Tokens.RADIUS_CARD);
        StageWavesView waves = new StageWavesView(ctx);
        waves.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(waves, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout content = Ui.column(ctx);
        Tokens.pad(content, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_12);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout badgeRow = Ui.row(ctx);
        TextView mono = Ui.text(ctx, "A", Tokens.SP_13, Ui.accentColor(ctx), true);
        mono.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        mono.setGravity(Gravity.CENTER);
        mono.setIncludeFontPadding(false);
        GradientDrawable monoBg = new GradientDrawable();
        monoBg.setColor(Ui.accentSoftColor(ctx));
        monoBg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_FULL));
        mono.setBackground(monoBg);
        badgeRow.addView(mono, new LinearLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28)));
        TextView pill = Ui.text(ctx, "已连接", Tokens.SP_12, ctx.getColor(R.color.green), true);
        pill.setIncludeFontPadding(false);
        pill.setGravity(Gravity.CENTER);
        Ui.stylePill(pill, ctx.getColor(R.color.green), ctx.getColor(R.color.greenSoft));
        LinearLayout.LayoutParams plp = Ui.wrap();
        plp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        badgeRow.addView(pill, plp);
        content.addView(badgeRow);

        TextView name = Ui.text(ctx, "AirPods Pro 3", Tokens.SP_24, ctx.getColor(R.color.text), true);
        name.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        name.setIncludeFontPadding(false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        content.addView(name, nlp);

        LinearLayout mid = Ui.row(ctx);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setClipChildren(false);
        LinearLayout left = Ui.column(ctx);
        TextView sub = Ui.text(ctx, "听澜 · 主题已应用", Tokens.SP_13, ctx.getColor(R.color.sub), false);
        sub.setIncludeFontPadding(false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(sub);
        TextView cap = Ui.text(ctx, "连接通道 真机验证 · 媒体 模拟器", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        cap.setIncludeFontPadding(false);
        cap.setLineSpacing(0f, 1.15f);
        cap.setMaxLines(2);
        cap.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        left.addView(cap, clp);
        mid.addView(left, Ui.weight());

        LinearLayout ringCol = Ui.column(ctx);
        ringCol.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout ringBox = new FrameLayout(ctx);
        ringBox.setClipChildren(false);
        GlowView glow = new GlowView(ctx);
        ringBox.addView(glow, new FrameLayout.LayoutParams(
                Ui.dp(ctx, PREVIEW_GLOW_DP), Ui.dp(ctx, PREVIEW_GLOW_DP), Gravity.CENTER));
        BatteryRingView ring = new BatteryRingView(ctx);
        ring.set(88, false);
        ringBox.addView(ring, new FrameLayout.LayoutParams(
                Ui.dp(ctx, PREVIEW_RING_DP), Ui.dp(ctx, PREVIEW_RING_DP), Gravity.CENTER));
        ringCol.addView(ringBox, new LinearLayout.LayoutParams(
                Ui.dp(ctx, PREVIEW_RING_DP), Ui.dp(ctx, PREVIEW_RING_DP)));
        LinearLayout.LayoutParams rclp = Ui.wrap();
        rclp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        mid.addView(ringCol, rclp);
        LinearLayout.LayoutParams mlp = Ui.matchWrap();
        mlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        content.addView(mid, mlp);

        // 3 格读数 (M scale: 12 / 24 / 12)
        LinearLayout readings = Ui.row(ctx);
        readings.setGravity(Gravity.TOP);
        String[] labels = {"左耳", "右耳", "充电盒"};
        String[] values = {"92%", "88%", "45%"};
        boolean largeText = ctx.getResources().getConfiguration().fontScale >= Tokens.RING_MAX_INLINE_FONT_SCALE;
        for (int i = 0; i < labels.length; i++) {
            LinearLayout cell = Ui.column(ctx);
            GradientDrawable cellBg = new GradientDrawable();
            cellBg.setColor(ctx.getColor(R.color.fill));
            cellBg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
            cell.setBackground(cellBg);
            if (largeText) Tokens.pad(cell, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4);
            else Tokens.pad(cell, Tokens.SPACE_8, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_4);
            TextView l = Ui.text(ctx, labels[i], Tokens.SP_12, ctx.getColor(R.color.sub), false);
            l.setIncludeFontPadding(false);
            l.setSingleLine(true);
            cell.addView(l);
            TextView v = Ui.text(ctx, values[i], Tokens.SP_24, ctx.getColor(R.color.text), true);
            v.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
            v.setIncludeFontPadding(false);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vlp = Ui.matchWrap();
            vlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            cell.addView(v, vlp);
            TextView n = Ui.text(ctx, "待验证", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            n.setIncludeFontPadding(false);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp2 = Ui.matchWrap();
            nlp2.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            cell.addView(n, nlp2);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            readings.addView(cell, lp);
        }
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        content.addView(readings, rlp);

        // 降噪分段 (sample only; does not change runtime state)
        LinearLayout modeCol = Ui.column(ctx);
        LinearLayout modeHead = Ui.row(ctx);
        TextView modeLabel = Ui.text(ctx, "降噪", Tokens.SP_12, ctx.getColor(R.color.sub), true);
        modeLabel.setIncludeFontPadding(false);
        modeHead.addView(modeLabel);
        StatusBadge badge = StatusBadge.of(ctx, CapabilityMatrix.Family.AIRPODS_PRO3,
                CapabilityMatrix.Capability.NOISE);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        modeHead.addView(badge, blp);
        modeCol.addView(modeHead);
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        String[] modeLabels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) modeLabels[i] = modes[i].label;
        SegmentedControl previewSeg = new SegmentedControl(ctx, modeLabels, 1, i -> { });
        LinearLayout.LayoutParams mslp = Ui.matchWrap();
        mslp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        modeCol.addView(previewSeg, mslp);
        LinearLayout.LayoutParams mlp2 = Ui.matchWrap();
        mlp2.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        content.addView(modeCol, mlp2);

        // 78dp compact preview ring: BatteryRing hides its in-ring label below 0.14 × width.
        content.addView(Ui.divider(ctx));
        LinearLayout compact = Ui.row(ctx);
        compact.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout compactText = Ui.column(ctx);
        compactText.addView(Ui.text(ctx, "小尺寸预览", Tokens.SP_13, ctx.getColor(R.color.text), false));
        TextView cs = Ui.text(ctx, "78dp 环自动隐藏环内标签；112dp 环在 1.0× 显示 12sp 标签", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        cs.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams cslp = Ui.matchWrap();
        cslp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        compactText.addView(cs, cslp);
        compact.addView(compactText, Ui.weight());
        BatteryRingView smallRing = new BatteryRingView(ctx);
        smallRing.set(88, false);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, PREVIEW_COMPACT_RING_DP), Ui.dp(ctx, PREVIEW_COMPACT_RING_DP));
        srp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        compact.addView(smallRing, srp);
        LinearLayout.LayoutParams clp2 = Ui.matchWrap();
        clp2.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        content.addView(compact, clp2);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), 0,
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
        container.addView(root, cardLp);
    }

    private LinearLayout buildAccentDots() {
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        accentCells = new View[ACCENT_COUNT];
        accentDots = new View[ACCENT_COUNT];
        accentChecks = new TextView[ACCENT_COUNT];
        for (int i = 0; i < ACCENT_COUNT; i++) {
            final int index = i;
            FrameLayout touch = new FrameLayout(ctx);
            touch.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
            FrameLayout dot = new FrameLayout(ctx);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                    Ui.dp(ctx, COLOR_DOT_DP), Ui.dp(ctx, COLOR_DOT_DP), Gravity.CENTER);
            TextView check = Ui.text(ctx, "✓", Tokens.SP_13, Ui.onAccentColor(ctx), true);
            check.setGravity(Gravity.CENTER);
            check.setIncludeFontPadding(false);
            dot.addView(check, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            touch.addView(dot, dlp);
            Ui.clickable(touch, () -> rt.setAccent(index));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(touch, lp);
            accentCells[i] = touch;
            accentDots[i] = dot;
            accentChecks[i] = check;
        }
        bindAccentDots();
        return row;
    }

    private void bindAccentDots() {
        if (accentDots == null) return;
        int selected = Math.max(0, Math.min(ACCENT_COUNT - 1, rt.accent()));
        for (int i = 0; i < accentDots.length; i++) {
            boolean sel = i == selected;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(Ui.accentColorForIndex(ctx, i));
            if (sel) bg.setStroke(Ui.dp(ctx, 2), ctx.getColor(R.color.text));
            accentDots[i].setBackground(bg);
            if (accentChecks[i] != null) accentChecks[i].setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            if (accentCells[i] != null) {
                accentCells[i].setSelected(sel);
                accentCells[i].setContentDescription("主题色：" + ACCENT_LABELS[i] + (sel ? "，已选中" : ""));
            }
        }
    }

    private LinearLayout buildBackgroundThumbs() {
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.TOP);
        bgThumbBoxes = new FrameLayout[BG_THUMB_COUNT];
        bgThumbMarks = new TextView[BG_THUMB_COUNT];
        bgThumbCells = new View[BG_THUMB_COUNT];
        for (int i = 0; i < BG_THUMB_COUNT; i++) {
            final int index = i;
            LinearLayout touch = Ui.column(ctx);
            touch.setGravity(Gravity.CENTER_HORIZONTAL);
            touch.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
            FrameLayout box = new FrameLayout(ctx);
            TextView mark = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text), true);
            mark.setGravity(Gravity.CENTER);
            mark.setIncludeFontPadding(false);
            box.addView(mark, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            touch.addView(box, new LinearLayout.LayoutParams(
                    Ui.dp(ctx, BG_THUMB_W_DP), Ui.dp(ctx, BG_THUMB_H_DP)));
            TextView label = Ui.text(ctx, BG_LABELS[i], Tokens.SP_12, ctx.getColor(R.color.sub), false);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setIncludeFontPadding(false);
            LinearLayout.LayoutParams llp = Ui.matchWrap();
            llp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            touch.addView(label, llp);
            Ui.clickable(touch, () -> {
                if (index == 5) host.pickBackgroundImage();
                else if (index == 4) applyAuroraBackground();
                else rt.setBackgroundStyle(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(touch, lp);
            bgThumbBoxes[i] = box;
            bgThumbMarks[i] = mark;
            bgThumbCells[i] = touch;
        }
        bindBackgroundThumbs();
        return row;
    }

    private void bindBackgroundThumbs() {
        if (bgThumbBoxes == null) return;
        int selected = Math.max(0, Math.min(BG_THUMB_COUNT - 1, displayBgIndex(rt.backgroundStyle())));
        boolean night = Ui.isNight(ctx);
        for (int i = 0; i < bgThumbBoxes.length; i++) {
            boolean sel = i == selected;
            GradientDrawable bg = new GradientDrawable();
            int[] colors = (night ? BG_DARK : BG_LIGHT)[i];
            if (i != 0 && colors.length >= 2) {
                bg.setOrientation(GradientDrawable.Orientation.TL_BR);
                bg.setColors(colors);
            } else {
                bg.setColor(ctx.getColor(R.color.bg));
            }
            bg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
            bg.setStroke(Ui.dp(ctx, sel ? 2 : 1),
                    sel ? Ui.accentColor(ctx) : ctx.getColor(R.color.line));
            bgThumbBoxes[i].setBackground(bg);
            TextView mark = bgThumbMarks[i];
            if (mark != null) {
                if (i == 5) {
                    mark.setText(sel ? "✓" : "图");
                    mark.setVisibility(View.VISIBLE);
                } else {
                    mark.setText(sel ? "✓" : "");
                    mark.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
                }
                mark.setTextColor(night ? 0xFFFFFFFF : ctx.getColor(R.color.text));
            }
            if (bgThumbCells[i] != null) {
                bgThumbCells[i].setSelected(sel);
                bgThumbCells[i].setContentDescription("背景：" + BG_LABELS[i] + (sel ? "，已选中" : ""));
            }
        }
    }

    /** Accent radial glow behind the sample ring, matching HomePage's hero stage. */
    private static final class GlowView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent;
        private final float alpha;
        private Shader shader;

        GlowView(Context c) {
            super(c);
            accent = Ui.accentColor(c);
            alpha = Ui.isNight(c) ? 0.26f : 0.18f;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWillNotDraw(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float r = Math.max(w, h) / 2f;
            int center = (accent & 0x00FFFFFF) | (Math.round(alpha * 255f) << 24);
            int edge = accent & 0x00FFFFFF;
            shader = new RadialGradient(w / 2f, h / 2f, r, center, edge, Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (shader == null) return;
            paint.setShader(shader);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f,
                    Math.min(getWidth(), getHeight()) / 2f, paint);
        }
    }

    // ---- behaviour ---------------------------------------------------------
    private void buildBehaviorPage() {
        CapabilityMatrix.Family fam = rt.family();
        boolean airpods = isAirpodsFamily(fam);
        LinearLayout ab = Ui.column(ctx);
        View r1 = Ui.switchItem(ctx, "打开应用时自动连接",
                "仅在系统未占用耳机时自动连接上次设备，不会抢占系统已建立的连接",
                rt.autoConnect(), on -> { if (!binding) rt.setAutoConnect(on); });
        swAutoConnect = lastSwitch(r1);
        addSeparated(ab, r1);
        View r2 = Ui.switchItem(ctx, "断线自动重连", "连接意外断开时自动重试（最多 3 次）", rt.autoReconnect(), on -> { if (!binding) rt.setAutoReconnect(on); });
        swAutoReconnect = lastSwitch(r2);
        addSeparated(ab, r2);
        if (CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY)) {
            lowBatterySlider = Ui.slider(ctx, "低电量提醒阈值（0 为关闭）", 0, 50, rt.lowBatteryThreshold(), v -> {
                if (!binding) rt.setLowBatteryThreshold(v);
            });
            addSeparated(ab, lowBatterySlider.view);
        } else {
            TextView reason = Ui.text(ctx, "当前耳机电量读数未知，低电量提醒暂不可用",
                    Tokens.SP_12, ctx.getColor(R.color.text3), false);
            reason.setLineSpacing(0f, 1.2f);
            addSeparated(ab, reason);
        }
        addSeparated(ab, Ui.item(ctx, "桌面小组件", "电量 / 设备卡 / 状态条，添加到桌面", "添加", false, true, host::requestPinWidget));
        addCard(null, ab);

        // Current-headphone-only group: AirPods families only; Beats / Xiaomi / third-party /
        // UNKNOWN hide the whole group. Each row maps to a matrix cell.
        if (!airpods) return;
        LinearLayout hd = Ui.column(ctx);
        if (CapabilityMatrix.popupAllowed(fam)) {
            View popupRow = Ui.switchItem(ctx, "开盖弹窗",
                    "若系统自带开盖弹窗，可能出现双弹窗；目前未核实任何 ROM 可默认关闭，统一默认开启，可在此手动关闭",
                    rt.popup(), on -> { if (!binding) rt.setPopup(on); });
            swPopup = lastSwitch(popupRow);
            addSeparated(hd, popupRow);
        }
        if (CapabilityMatrix.display(fam, CapabilityMatrix.Capability.MEDIA, true)) {
            View earRow = Ui.switchItem(ctx, "入耳自动播放", "取下任一耳自动暂停，放回恢复；双耳都取下后不自动续播", rt.earAuto(), on -> { if (!binding) rt.setEarAuto(on); });
            swEarAuto = lastSwitch(earRow);
            addSeparated(hd, earRow);
            View stemRow = Ui.switchItem(ctx, "耳机柄按键控制媒体", "单击播放/暂停、双击下一首、三击上一首、长按切换模式", rt.stemKeys(), on -> { if (!binding) rt.setStemKeys(on); });
            swStemKeys = lastSwitch(stemRow);
            addSeparated(hd, stemRow);
        }
        if (CapabilityMatrix.display(fam, CapabilityMatrix.Capability.CONNECTION, true)) {
            View claimRow = Ui.switchItem(ctx, "连接时接管音频", "发送 OwnsConnection 请求，模仿苹果设备的行为", rt.claimOwnership(), on -> { if (!binding) rt.setClaimOwnership(on); });
            swClaim = lastSwitch(claimRow);
            addSeparated(hd, claimRow);
        }
        if (CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY)) {
            View islandRow = Ui.switchItem(ctx, "灵动岛悬浮胶囊", "屏幕顶部显示耳机电量与降噪切换（需悬浮窗权限）", rt.island(), on -> {
                if (binding) return;
                rt.setIsland(on);
                if (on && !Settings.canDrawOverlays(ctx)) host.openPage("overlay", 0);
            });
            swIsland = lastSwitch(islandRow);
            addSeparated(hd, islandRow);
        }
        if (hd.getChildCount() > 0) addCard("当前耳机专属", hd);
    }

    // ---- headphones empty --------------------------------------------------
    private void buildHeadphonesEmpty() {
        LinearLayout col = Ui.column(ctx);
        boolean connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        CapabilityMatrix.Family fam = rt.family();
        String message;
        String actionLabel;
        Runnable action;
        if (connected && fam == CapabilityMatrix.Family.XIAOMI) {
            message = "当前连接的是小米 / Redmi 耳机。音效空间、触控、贴合度与通话提示音等设置已整理在“控制”页；这里仅提供 AirPods 专属的按键、助听与 ATT 高级音频设置。";
            actionLabel = "前往控制页";
            action = () -> host.openRoute("control");
        } else if (connected && fam == CapabilityMatrix.Family.THIRD_PARTY) {
            message = "当前连接的是第三方耳机（标准 BLE）。媒体控制位于“控制”页，设备信息与固件升级指引位于“信息”栏；这里仅提供 AirPods 专属设置。";
            actionLabel = "前往信息栏";
            action = () -> host.openRoute("control/info");
        } else if (connected && (fam == CapabilityMatrix.Family.BEATS_POWERBEATS_PRO2
                || fam == CapabilityMatrix.Family.BEATS_OTHER)) {
            message = "当前连接的是 Beats 耳机。听澜暂不提供 Beats 专属的按键、助听与 ATT 设置，请使用 Beats App 或 iPhone 系统设置调整。";
            actionLabel = "去设备页查看";
            action = () -> host.openRoute("devices");
        } else if (connected) {
            message = "当前耳机的品牌或型号尚未识别，听澜暂不提供专属按键与高级音频设置；连接 AirPods 后这里会自动出现对应设置。";
            actionLabel = "去设备页查看";
            action = () -> host.openRoute("devices");
        } else {
            message = "连接 AirPods 后，这里可以调整耳机柄按键、长按循环、连接与通话、助听器、ATT 高级音频、均衡器等专属设置。";
            actionLabel = "去设备页连接";
            action = () -> host.openRoute("devices");
        }
        TextView tv = Ui.text(ctx, message, Tokens.SP_15, ctx.getColor(R.color.sub), false);
        tv.setLineSpacing(0f, 1.25f);
        col.addView(tv);
        TextView btn = Ui.button(ctx, actionLabel, true);
        Ui.clickable(btn, action);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        col.addView(btn, blp);
        addCard(null, col);
    }

    // ---- permissions -------------------------------------------------------
    private void buildPermissionsPage() {
        buildReadinessCard();
        LinearLayout pc = Ui.column(ctx);
        boolean hyperOs = PodRuntime.isHyperOs();
        boolean colorOs = PodRuntime.isColorOs();
        boolean harmonyOs = PodRuntime.isHarmonyOs();
        boolean originOs = PodRuntime.isOriginOs();
        permBluetooth = Ui.itemRow(ctx, "蓝牙与附近设备权限", "连接、扫描与查找耳机需要此权限", "授权", false, null);
        Ui.clickable(permBluetooth.button, host::requestCorePermissions);
        Ui.clickable(permBluetooth.view, host::requestCorePermissions);
        addSeparated(pc, permBluetooth.view);
        if (hyperOs) {
            addPermissionRow(pc, "自启动", "允许开机后自动重连", "autostart", 1624);
            addPermissionRow(pc, "后台弹出界面", "开盖弹窗需要（HyperOS 默认拒绝）", "hyperos", 1625);
            addPermissionRow(pc, "蓝牙自主重新配对", "Android 17 / HyperOS 4 新增", "hyperos", 2297);
        } else if (colorOs) {
            addPermissionRow(pc, "允许自启动", "ColorOS / 一加 / realme 后台保活", "autostart", 1624);
            addPermissionRow(pc, "电池与后台运行", "关闭省电限制，允许后台运行", "background", 0);
        } else if (harmonyOs) {
            addPermissionRow(pc, "应用启动管理", "HarmonyOS / 荣耀：允许自启动、关联启动与后台活动", "autostart", 1624);
            addPermissionRow(pc, "电池与后台活动", "避免后台被系统清理", "background", 0);
        } else if (originOs) {
            addPermissionRow(pc, "自启动与后台高耗电", "OriginOS / iQOO：允许后台运行", "autostart", 1624);
            addPermissionRow(pc, "权限管理", "悬浮窗、通知等应用权限", "permissions", 0);
        }
        permOverlay = addPermissionRow(pc, "显示在其他应用上层", "灵动岛悬浮胶囊（开盖弹窗另需后台弹出界面权限）", "overlay", 0);
        permNotification = addPermissionRow(pc, "通知使用权", "耳机柄媒体控制 / 入耳自动播放暂停（推荐开启）", "notification", 0);
        permNotify = addPermissionRow(pc, "通知权限", "常驻状态通知与低电量提醒", "appnotify", 0);
        permBattery = addPermissionRow(pc, "电池优化白名单", "避免后台被清理", "battery", 0);
        permPhone = Ui.itemRow(ctx, "头部手势（电话状态与通话权限）",
                "来电时点头接听 / 摇头挂断。无保存值时默认关闭；开启头部手势后才单独申请电话/通话权限，未授权也能完成连接与控制",
                "授权", false, null);
        Ui.clickable(permPhone.button, host::requestHeadGesturePermissions);
        Ui.clickable(permPhone.view, host::requestHeadGesturePermissions);
        addSeparated(pc, permPhone.view);
        String hintText;
        if (hyperOs) hintText = "检测到小米 / HyperOS 系统：以上权限未开启时，弹窗和后台保活会被系统拦截。";
        else if (colorOs) hintText = "检测到 OPPO / 一加 / realme（ColorOS）系统：自启动与后台运行入口在不同机型上可能回退到应用详情页，请按系统提示手动允许。";
        else if (harmonyOs) hintText = "检测到华为 / 荣耀（HarmonyOS）系统：请在应用启动管理中允许自启动与后台活动，并在电池设置中允许后台运行。";
        else if (originOs) hintText = "检测到 vivo / iQOO（OriginOS）系统：请在自启动/后台高耗电与权限管理中允许本应用后台运行和悬浮窗。";
        else hintText = "非 HyperOS / ColorOS / HarmonyOS / OriginOS 设备：以上入口在部分机型上会回退到应用详情页。";
        TextView hint = Ui.text(ctx, hintText, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        hint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        pc.addView(hint, hlp);
        addCard(null, pc);
    }

    /**
     * Readiness checkup card (R1): single-source summary of configuration gaps in
     * priority order. Read-only; phone/call permissions are intentionally excluded and
     * this is not a liveness check.
     */
    private void buildReadinessCard() {
        LinearLayout col = Ui.column(ctx);
        List<Readiness.Item> pending = Readiness.pending(ctx);
        boolean ready = pending.isEmpty();
        col.addView(Ui.text(ctx, Readiness.summary(ctx), Tokens.SP_15,
                ctx.getColor(ready ? R.color.green : R.color.text), true));
        if (!ready) {
            for (Readiness.Item item : pending) {
                col.addView(Ui.divider(ctx));
                LinearLayout row = Ui.column(ctx);
                Tokens.pad(row, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_8);
                row.addView(Ui.text(ctx, "待开启 · " + item.label, Tokens.SP_13, ctx.getColor(R.color.text), true));
                TextView desc = Ui.text(ctx, item.description, Tokens.SP_12, ctx.getColor(R.color.sub), false);
                desc.setLineSpacing(0f, 1.15f);
                row.addView(desc);
                col.addView(row);
            }
        }
        TextView note = Ui.text(ctx, "仅检查连接与保活所需配置（不含电话权限），不代表后台进程存活。",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        note.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(note, nlp);
        addCard("配置体检", col);
    }

    // ---- software update ---------------------------------------------------
    private void buildUpdatePage() {
        LinearLayout up = Ui.column(ctx);
        updStatus = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.text), true);
        up.addView(updStatus);
        updDetail = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
        updDetail.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams udlp = Ui.matchWrap();
        udlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        up.addView(updDetail, udlp);
        LinearLayout upRow = Ui.row(ctx);
        Tokens.pad(upRow, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_0);
        updCheckBtn = Ui.button(ctx, "检查更新", false);
        Ui.clickable(updCheckBtn, () -> updater.checkNow(true));
        upRow.addView(updCheckBtn);
        updActionBtn = Ui.button(ctx, "下载更新", true);
        Ui.clickable(updActionBtn, () -> {
            AppUpdater.State us = updater.state();
            if (us.readyToInstall) {
                if (!us.canInstallPackages) updater.openInstallPermissionSettings();
                else updater.installReady();
            } else if (us.downloading || us.checking) {
                // no-op while busy
            } else if (us.hasUpdate) {
                updater.downloadNow();
            } else {
                updater.checkNow(true);
            }
        });
        LinearLayout.LayoutParams ualp = Ui.wrap();
        ualp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        upRow.addView(updActionBtn, ualp);
        up.addView(upRow);
        updMsg = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        updMsg.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams umlp = Ui.matchWrap();
        umlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        up.addView(updMsg, umlp);
        up.addView(Ui.divider(ctx));
        View ur1 = Ui.switchItem(ctx, "自动检查更新", "启动应用时从 GitHub Releases 检查新版本（30 分钟内不重复请求）", updater.autoCheck(), on -> {
            if (!binding) updater.setAutoCheck(on);
        });
        swAutoCheckUpdate = lastSwitch(ur1);
        up.addView(ur1);
        up.addView(Ui.divider(ctx));
        View ur2 = Ui.switchItem(ctx, "自动下载更新包", "发现新版本后自动从 GitHub 拉取 APK 并校验 SHA-256 与签名", updater.autoDownload(), on -> {
            if (!binding) updater.setAutoDownload(on);
        });
        swAutoDownloadUpdate = lastSwitch(ur2);
        up.addView(ur2);
        up.addView(Ui.divider(ctx));
        View ur3 = Ui.switchItem(ctx, "仅 Wi-Fi 下载", "避免使用移动数据下载安装包", updater.wifiOnly(), on -> {
            if (!binding) updater.setWifiOnly(on);
        });
        swWifiOnlyUpdate = lastSwitch(ur3);
        up.addView(ur3);
        addCard(null, up);
    }

    // ---- developer ---------------------------------------------------------
    private void buildDeveloperPage(PodRuntime.Connection conn) {
        LinearLayout dev = Ui.column(ctx);
        View dr = Ui.switchItem(ctx, "开发者模式", "显示极客遥测条与诊断入口；一键导出运行状态、最近事件、崩溃记录和协议帧，便于排查问题（不上传数据）", rt.developerMode(), on -> {
            if (!binding) rt.setDeveloperMode(on);
        });
        swDevMode = lastSwitch(dr);
        dev.addView(dr);
        addSeparated(dev, Ui.item(ctx, "刷新当前耳机数据", "立即向耳机请求一次状态（通常无需手动操作）", "刷新", false,
                conn == PodRuntime.Connection.CONNECTED, () -> rt.refresh()));
        addSeparated(dev, Ui.item(ctx, "导出诊断日志", "自动隐藏序列号与蓝牙地址中间位，不含 IRK/ENC 密钥", "导出", false, true, host::exportDiagnostics));
        addSeparated(dev, Ui.item(ctx, "数据包日志", "AirPods 收发的十六进制帧", "查看", false, true, host::showLogDialog));
        if (rt.developerMode()) {
            addSeparated(dev, Ui.item(ctx, "最近诊断事件", "连接、协议、固件与更新关键事件（内存 240 条）", "查看", false, true, this::showDiagEventsDialog));
        }
        TextView devHint = Ui.text(ctx, rt.developerMode()
                ? "开发者模式已开启：页面顶部会显示实时遥测条（链路/模式/电量/固件/更新时间）。遇到问题请点击“导出”，把复制的文本或分享内容发给开发者。"
                : "遇到闪退、连不上或功能异常时，开启开发者模式并导出诊断日志发给开发者即可定位问题。", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        devHint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams dhlp = Ui.matchWrap();
        dhlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        dev.addView(devHint, dhlp);
        addCard(null, dev);
    }

    // ---- about -------------------------------------------------------------
    private void buildAboutPage() {
        LinearLayout about = Ui.column(ctx);
        about.addView(Ui.kv(ctx, "听澜 TingLan", appVersion()));
        about.addView(Ui.divider(ctx));
        about.addView(Ui.item(ctx, "新手引导", "重新查看连接、权限与首次使用流程", "查看", false, true, this::replayOnboarding));
        about.addView(Ui.divider(ctx));
        about.addView(Ui.item(ctx, "使用指南", "连接、权限、媒体控制与固件升级说明", "查看", false, true, this::showGuideDialog));
        about.addView(Ui.divider(ctx));
        about.addView(Ui.item(ctx, "隐私与数据", "数据只保存在本机；了解哪些场景会联网", "查看", false, true, this::showPrivacyDialog));
        about.addView(Ui.divider(ctx));
        about.addView(Ui.item(ctx, "许可与合规", "源码可用协议、商标与非关联声明", "查看", false, true, this::showLicenseDialog));
        // Secondary entry: developer tools live under "关于与帮助" (no top-level hub row).
        about.addView(Ui.divider(ctx));
        about.addView(Ui.item(ctx, "开发者与诊断", "极客遥测、数据包日志与脱敏诊断导出", "查看", false, true,
                () -> openSubpage("developer")));
        TextView desc = Ui.text(ctx, "免 root 的蓝牙耳机管理工具：AirPods / Beats、小米 / Redmi 深度控制，以及 OPPO / 华为 / vivo 等第三方耳机的标准 BLE 管理。本地优先，无账号、无广告。", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        desc.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        about.addView(desc, dlp);
        addCard(null, about);
    }

    private void replayOnboarding() {
        try {
            android.content.Intent i = new android.content.Intent(ctx, com.podbridge.app.OnboardingActivity.class);
            i.putExtra("replay", true);
            ctx.startActivity(i);
        } catch (Throwable t) {
            host.toast("无法打开新手引导");
        }
    }

    private void buildConnectedSections(Session.State st) {
        CapabilityMatrix.Family fam = rt.family();
        boolean mediaAllowed = CapabilityMatrix.display(fam, CapabilityMatrix.Capability.MEDIA, true);
        boolean connectionAllowed = CapabilityMatrix.display(fam, CapabilityMatrix.Capability.CONNECTION, true);
        boolean noiseAllowed = CapabilityMatrix.display(fam, CapabilityMatrix.Capability.NOISE, hasListeningMode(st));
        boolean attAllowed = CapabilityMatrix.display(fam, CapabilityMatrix.Capability.ATT, true);
        boolean eqAllowed = CapabilityMatrix.display(fam, CapabilityMatrix.Capability.EQ, true);

        // 1) headphone stem controls → 媒体 [模拟器]
        if (mediaAllowed) {
            LinearLayout ec = Ui.column(ctx);
            String[] buttonLabels = new String[Controls.BUTTON_CHOICES.length];
            for (int i = 0; i < buttonLabels.length; i++) buttonLabels[i] = Controls.BUTTON_CHOICES[i].label;
            singleChoice = Ui.selectableChoices(ctx, "单击", buttonLabels, indexOfButton(st.byteValue(Controls.SINGLE_CLICK_MODE)),
                    i -> rt.apply(Controls.SINGLE_CLICK_MODE, Controls.BUTTON_CHOICES[i].value));
            ec.addView(singleChoice.view);
            ec.addView(Ui.divider(ctx));
            doubleChoice = Ui.selectableChoices(ctx, "双击", buttonLabels, indexOfButton(st.byteValue(Controls.DOUBLE_CLICK_MODE)),
                    i -> rt.apply(Controls.DOUBLE_CLICK_MODE, Controls.BUTTON_CHOICES[i].value));
            ec.addView(doubleChoice.view);
            ec.addView(Ui.divider(ctx));
            Controls.PressHold[] holds = Controls.PressHold.values();
            String[] holdLabels = new String[holds.length];
            for (int i = 0; i < holds.length; i++) holdLabels[i] = holds[i].label;
            byte[] holdRaw = st.control(Controls.CLICK_HOLD_MODE);
            rightHoldChoice = Ui.selectableChoices(ctx, "长按右耳", holdLabels, indexOfHold(holdRaw, 0),
                    i -> rt.apply(Controls.CLICK_HOLD_MODE, holds[i].value, currentHold(1, Controls.PressHold.ASSISTANT.value)));
            ec.addView(rightHoldChoice.view);
            ec.addView(Ui.divider(ctx));
            leftHoldChoice = Ui.selectableChoices(ctx, "长按左耳", holdLabels, indexOfHold(holdRaw, 1),
                    i -> rt.apply(Controls.CLICK_HOLD_MODE, currentHold(0, Controls.PressHold.ASSISTANT.value), holds[i].value));
            ec.addView(leftHoldChoice.view);
            addCard("耳机控制", ec);
        }

        // 2) long-press cycle modes → 降噪/通透 [待验证] (LISTENING_MODE_CONFIGS bitmask)
        if (noiseAllowed) {
            LinearLayout cyc = Ui.column(ctx);
            Controls.ListeningMode[] lm = Controls.ListeningMode.values();
            cycleChips = new TextView[lm.length];
            LinearLayout cr = Ui.row(ctx);
            Tokens.pad(cr, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_4);
            int maskInit = cycleMask(st);
            for (int i = 0; i < lm.length; i++) {
                final int mv = lm[i].value;
                boolean sel = (maskInit & (1 << (mv - 1))) != 0;
                TextView chip = Ui.chip(ctx, lm[i].label, sel);
                Ui.clickable(chip, () -> {
                    int cur = cycleMask(rt.state());
                    int next = cur ^ (1 << (mv - 1));
                    if (next == 0) next = cur; // keep at least one mode in the cycle
                    rt.apply(Controls.LISTENING_MODE_CONFIGS, next);
                });
                LinearLayout.LayoutParams clp = Ui.wrap();
                clp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
                cr.addView(chip, clp);
                cycleChips[i] = chip;
            }
            cyc.addView(cr);
            cyc.addView(Ui.text(ctx, "选择长按耳机柄时可在哪些模式之间循环（至少保留一个）。", Tokens.SP_12, ctx.getColor(R.color.sub), false));
            addCard("长按循环模式", cyc);
        }

        // 3) connection & call toggles + head gestures → 连接通道 [待验证]
        if (connectionAllowed) {
            LinearLayout cc = Ui.column(ctx);
            for (Object[] t : CONN_TOGGLES) {
                final int id = (Integer) t[2];
                Boolean val = st.toggle(id);
                if (val == null) continue;
                View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                    if (!binding) rt.toggle(id, on);
                });
                connSwitches.put(id, lastSwitch(row));
                addSeparated(cc, row);
            }
            if (hasHeadGestures(st)) {
                View hg = Ui.switchItem(ctx, "点头 / 摇头控制来电",
                        "来电时点头两下接听，摇头两下挂断（需通话权限）", rt.headGesturesEffective(), on -> {
                            if (binding) return;
                            rt.setHeadGestures(on);
                            if (on && !rt.phonePermissionGranted()) host.requestHeadGesturePermissions();
                        });
                swHeadGestures = lastSwitch(hg);
                addSeparated(cc, hg);
                headGestureAuthRow = Ui.row(ctx);
                headGestureAuthRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView note = Ui.text(ctx, "已保存为开启，但缺少电话 / 通话权限，头部手势尚未生效。",
                        Tokens.SP_12, ctx.getColor(R.color.sub), false);
                note.setLineSpacing(0f, 1.2f);
                headGestureAuthRow.addView(note, Ui.weight());
                TextView grant = Ui.button(ctx, "授权并开启", true);
                Ui.clickable(grant, host::requestHeadGesturePermissions);
                LinearLayout.LayoutParams glp = Ui.wrap();
                glp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
                headGestureAuthRow.addView(grant, glp);
                LinearLayout.LayoutParams halp = Ui.matchWrap();
                halp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                cc.addView(headGestureAuthRow, halp);
                headGestureAuthRow.setVisibility(rt.headGesturesPref() && !rt.phonePermissionGranted()
                        ? View.VISIBLE : View.GONE);
            }
            if (cc.getChildCount() > 0) addCard("连接与通话", cc);
        }

        Integer crown = st.byteValue(Controls.CROWN_ROTATION_DIRECTION);
        if (connectionAllowed && crown != null) {
            String[] crownLabels = {Controls.CrownDirection.FRONT_TO_BACK.label, Controls.CrownDirection.BACK_TO_FRONT.label};
            crownChoice = Ui.selectableChoices(ctx, null, crownLabels, crown == 1 ? 0 : crown == 2 ? 1 : -1,
                    i -> rt.apply(Controls.CROWN_ROTATION_DIRECTION, i + 1));
            addCard("数码旋钮方向", crownChoice.view);
        }

        // 4) microphone & volume → 连接通道
        if (connectionAllowed) {
            LinearLayout mv = Ui.column(ctx);
            Controls.MicMode[] mics = Controls.MicMode.values();
            String[] micLabels = new String[mics.length];
            for (int i = 0; i < mics.length; i++) micLabels[i] = mics[i].label;
            micChoice = Ui.selectableChoices(ctx, "通话麦克风", micLabels, indexOfMic(st.byteValue(Controls.MIC_MODE)),
                    i -> rt.apply(Controls.MIC_MODE, mics[i].value));
            mv.addView(micChoice.view);
            mv.addView(Ui.divider(ctx));
            Controls.SwipeSpeed[] swipes = Controls.SwipeSpeed.values();
            String[] swipeLabels = new String[swipes.length];
            for (int i = 0; i < swipes.length; i++) swipeLabels[i] = swipes[i].label;
            swipeChoice = Ui.selectableChoices(ctx, "音量滑动速度", swipeLabels, indexOrMinusOne(st.byteValue(Controls.VOLUME_SWIPE_INTERVAL)),
                    i -> rt.apply(Controls.VOLUME_SWIPE_INTERVAL, swipes[i].value));
            mv.addView(swipeChoice.view);
            mv.addView(Ui.divider(ctx));
            Controls.PressSpeed[] speeds = Controls.PressSpeed.values();
            String[] speedLabels = new String[speeds.length];
            for (int i = 0; i < speeds.length; i++) speedLabels[i] = speeds[i].label;
            dblSpeedChoice = Ui.selectableChoices(ctx, "双击间隔", speedLabels, indexOrMinusOne(st.byteValue(Controls.DOUBLE_CLICK_INTERVAL)),
                    i -> rt.apply(Controls.DOUBLE_CLICK_INTERVAL, speeds[i].value));
            mv.addView(dblSpeedChoice.view);
            mv.addView(Ui.divider(ctx));
            holdSpeedChoice = Ui.selectableChoices(ctx, "长按持续时间", speedLabels, indexOrMinusOne(st.byteValue(Controls.CLICK_HOLD_INTERVAL)),
                    i -> rt.apply(Controls.CLICK_HOLD_INTERVAL, speeds[i].value));
            mv.addView(holdSpeedChoice.view);
            Integer chime = st.byteValue(Controls.CHIME_VOLUME);
            if (chime != null) {
                mv.addView(Ui.divider(ctx));
                chimeSlider = Ui.slider(ctx, "提示音音量", 0, 100, chime, v -> rt.apply(Controls.CHIME_VOLUME, v));
                mv.addView(chimeSlider.view);
            }
            Integer toneVol = st.byteValue(Controls.IN_CASE_TONE_VOLUME);
            if (toneVol != null) {
                mv.addView(Ui.divider(ctx));
                toneVolSlider = Ui.slider(ctx, "入盒提示音音量", 0, 100, toneVol, v -> rt.apply(Controls.IN_CASE_TONE_VOLUME, v));
                mv.addView(toneVolSlider.view);
            }
            addCollapsibleCard("麦克风与音量", mv, "mic", false, foldState);
        }

        // 5) hearing aid → 格 ATT (AIRPODS_PRO3 PENDING; AIRPODS_OTHER UNKNOWN hidden)
        byte[] aid = st.control(Controls.HEARING_AID);
        if (attAllowed && aid != null) {
            LinearLayout hc = Ui.column(ctx);
            View row = Ui.switchItem(ctx, "已录入听力图", "使用听力测试结果进行补偿", (aid[0] & 0xFF) == 1, on -> {
                if (binding) return;
                byte[] cur = rt.state().control(Controls.HEARING_AID);
                boolean enabled = cur != null && (cur[1] & 0xFF) == 1;
                rt.apply(Controls.HEARING_AID, on ? 1 : 2, enabled ? 1 : 2);
            });
            aidEnrolledSwitch = lastSwitch(row);
            hc.addView(row);
            hc.addView(Ui.divider(ctx));
            View row2 = Ui.switchItem(ctx, "助听器模式", "把耳机当作助听器使用", (aid[1] & 0xFF) == 1, on -> {
                if (binding) return;
                byte[] cur = rt.state().control(Controls.HEARING_AID);
                boolean enrolled = cur != null && (cur[0] & 0xFF) == 1;
                rt.apply(Controls.HEARING_AID, enrolled ? 1 : 2, on ? 1 : 2);
            });
            aidEnabledSwitch = lastSwitch(row2);
            hc.addView(row2);
            addCollapsibleCard("助听与听力", hc, "hearing", false, foldState);
        }

        buildAppleAttSection(st);

        // 6) equalizer → EQ/空间音频 PENDING; also requires runtime 0x63 EQ state or
        // most AirPods firmwares would show a dead control.
        if (eqAllowed && st.hasEq) {
            // equalizer: edits are a local draft until "应用" sends them
            LinearLayout eqc = Ui.column(ctx);
            eqOn[0] = st.hasEq && st.eqState == 2;
            eqVals[0] = st.hasEq ? st.eqLow : 50;
            eqVals[1] = st.hasEq ? st.eqMid : 50;
            eqVals[2] = st.hasEq ? st.eqHigh : 50;
            View eqRow = Ui.switchItem(ctx, "自定义均衡器", null, eqOn[0], on -> { if (!binding) eqOn[0] = on; });
            eqEnableSwitch = lastSwitch(eqRow);
            eqc.addView(eqRow);
            eqPresetChoice = Ui.selectableChoices(ctx, "预设", new String[]{"平直", "低音", "人声", "高音"}, eqPresetIndex(eqVals), i -> {
                int[] preset = EQ_PRESETS[i];
                eqVals[0] = preset[0];
                eqVals[1] = preset[1];
                eqVals[2] = preset[2];
                eqOn[0] = true;
                syncSwitch(eqEnableSwitch, true);
                if (eqLowSlider != null) eqLowSlider.bind(eqVals[0]);
                if (eqMidSlider != null) eqMidSlider.bind(eqVals[1]);
                if (eqHighSlider != null) eqHighSlider.bind(eqVals[2]);
                if (eqPresetChoice != null) eqPresetChoice.setSelected(i);
            });
            eqc.addView(eqPresetChoice.view);
            eqc.addView(Ui.divider(ctx));
            eqLowSlider = Ui.slider(ctx, "低频", 0, 100, eqVals[0], v -> {
                eqVals[0] = v;
                if (eqPresetChoice != null) eqPresetChoice.setSelected(eqPresetIndex(eqVals));
            });
            eqc.addView(eqLowSlider.view);
            eqMidSlider = Ui.slider(ctx, "中频", 0, 100, eqVals[1], v -> {
                eqVals[1] = v;
                if (eqPresetChoice != null) eqPresetChoice.setSelected(eqPresetIndex(eqVals));
            });
            eqc.addView(eqMidSlider.view);
            eqHighSlider = Ui.slider(ctx, "高频", 0, 100, eqVals[2], v -> {
                eqVals[2] = v;
                if (eqPresetChoice != null) eqPresetChoice.setSelected(eqPresetIndex(eqVals));
            });
            eqc.addView(eqHighSlider.view);
            LinearLayout applyRow = Ui.row(ctx);
            applyRow.setGravity(Gravity.END);
            Tokens.pad(applyRow, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_0);
            applyRow.addView(Ui.item(ctx, null, null, "应用", true, true, () -> rt.setEq(eqOn[0], eqVals[0], eqVals[1], eqVals[2])));
            eqc.addView(applyRow);
            addCollapsibleCard("均衡器", eqc, "eq", false, foldState);
        }

        // 7) tone enhancement → 媒体
        if (mediaAllowed && st.hasPme) {
            LinearLayout tc = Ui.column(ctx);
            View row = Ui.switchItem(ctx, "通话增强", "电话音频均衡", st.pmePhone, on -> {
                if (binding) return;
                Session.State cur = rt.state();
                rt.setTone(on, cur.pmeMedia, cur.pmeEq);
            });
            tonePhoneSwitch = lastSwitch(row);
            tc.addView(row);
            tc.addView(Ui.divider(ctx));
            View row2 = Ui.switchItem(ctx, "媒体增强", "媒体音频均衡", st.pmeMedia, on -> {
                if (binding) return;
                Session.State cur = rt.state();
                rt.setTone(cur.pmePhone, on, cur.pmeEq);
            });
            toneMediaSwitch = lastSwitch(row2);
            tc.addView(row2);
            addCollapsibleCard("音调增强", tc, "tone", false, foldState);
        }

        // 8) device-reported extra controls → 连接通道
        if (connectionAllowed) {
            List<Integer> unknown = unknownControlIds(st);
            if (!unknown.isEmpty()) {
                LinearLayout uc = Ui.column(ctx);
                unknownSwitches.clear();
                for (int id : unknown) {
                    byte[] raw = st.control(id);
                    if (raw == null || raw.length == 0) continue;
                    int v = raw[0] & 0xFF;
                    String name = Controls.name(id);
                    String title = name != null ? name : String.format(Locale.ROOT, "控制项 0x%02X", id);
                    if (v == 1 || v == 2) {
                        View row = Ui.switchItem(ctx, title, "设备上报的高级控制项", v == 1, on -> {
                            if (!binding) rt.toggle(id, on);
                        });
                        unknownSwitches.put(id, lastSwitch(row));
                        addSeparated(uc, row);
                    } else if (v == 0) {
                        View row = Ui.switchItem(ctx, title, "设备上报的高级控制项", false, on -> {
                            if (!binding) rt.apply(id, on ? 1 : 0);
                        });
                        unknownSwitches.put(id, lastSwitch(row));
                        addSeparated(uc, row);
                    } else {
                        addSeparated(uc, Ui.kv(ctx, title, "值 " + v));
                    }
                }
                if (uc.getChildCount() > 0) addCollapsibleCard("高级控制（设备上报）", uc, "unknown", false, foldState);
            }
        }
    }

    private static boolean isAirpodsFamily(CapabilityMatrix.Family fam) {
        return fam == CapabilityMatrix.Family.AIRPODS_PRO3 || fam == CapabilityMatrix.Family.AIRPODS_OTHER;
    }

    private boolean hasHeadGestures(Session.State st) {
        CapabilityMatrix.Family fam = rt.family();
        if (!isAirpodsFamily(fam)) return false;
        return st.supports(Models.CAP_HEAD_GESTURES) || st.model() == null;
    }

    // ---- AirPods ATT advanced audio ----------------------------------------
    private String attSignature(Session.State st) {
        if (!PodRuntime.appleAttSupported(st)) return "-";
        if (rt.attChecking()) return "C";
        if (!rt.attAvailable()) return rt.attError() == null ? "N" : "E";
        StringBuilder sb = new StringBuilder("A");
        sb.append(rt.attHasLoud() ? 'l' : '-');
        AppleAtt.TransparencySettings ts = rt.attTransparency();
        if (rt.attHasTransparency() && ts != null) {
            sb.append('t');
            sb.append(ts.ownVoiceAmplification != null ? 'v' : '-');
        }
        if (rt.attHasHearing() && rt.attHearingAid() != null) sb.append('h');
        return sb.toString();
    }

    private void buildAppleAttSection(Session.State st) {
        if (!CapabilityMatrix.display(rt.family(), CapabilityMatrix.Capability.ATT, true)) return;
        if (!PodRuntime.appleAttSupported(st)) return;
        attTransDraft = rt.attTransparency();
        attHearDraft = rt.attHearingAid();
        LinearLayout col = Ui.column(ctx);
        TextView intro = Ui.text(ctx, "通过 AirPods 的 Apple ATT 通道（L2CAP PSM 31）读写响度保护、通透自定义与助听器微调；需要系统将手机识别为 Apple 设备（Android 17 / HyperOS 4 适配），否则会被系统拒绝。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        intro.setLineSpacing(0f, 1.2f);
        col.addView(intro);
        if (rt.attChecking()) {
            attStatus = Ui.text(ctx, "正在检测 AirPods ATT 高级音频通道…", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(attStatus, lp);
            addCollapsibleCard("AirPods 高级音频（ATT）", col, "att", false, foldState);
            return;
        }
        if (!rt.attAvailable()) {
            String err = rt.attError();
            attStatus = Ui.text(ctx, err != null && !err.isEmpty() ? err : "尚未检测到 ATT 高级音频通道", Tokens.SP_13, ctx.getColor(err != null && !err.isEmpty() ? R.color.danger : R.color.sub), false);
            attStatus.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(attStatus, lp);
            attRetryBtn = Ui.button(ctx, "重试检测", false);
            Ui.clickable(attRetryBtn, () -> rt.attRetry());
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(attRetryBtn, blp);
            addCollapsibleCard("AirPods 高级音频（ATT）", col, "att", false, foldState);
            return;
        }

        if (rt.attHasLoud()) {
            col.addView(Ui.divider(ctx));
            View loudRow = Ui.switchItem(ctx, "响度保护",
                    "Loud Sound Reduction：降低突发大音量（ATT 0x1B）", rt.attLoudEnabled(),
                    on -> { if (!binding) rt.attSetLoud(on); });
            attLoudSwitch = lastSwitch(loudRow);
            col.addView(loudRow);
        }

        if (rt.attHasTransparency() && attTransDraft != null) {
            final AppleAtt.TransparencySettings ts = attTransDraft;
            col.addView(Ui.divider(ctx));
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(Ui.text(ctx, "通透模式自定义（ATT 0x18）", Tokens.SP_15, ctx.getColor(R.color.text), true), slp);
            View enRow = Ui.switchItem(ctx, "启用通透自定义参数", "关闭时使用耳机默认通透曲线",
                    ts.enabled, on -> { if (!binding) ts.enabled = on; });
            attTransEnabledSwitch = lastSwitch(enRow);
            col.addView(enRow);
            attTransNetSlider = Ui.slider(ctx, "整体放大（-100 ~ 100）", -100, 100,
                    Math.round(ts.netAmplification() * 100f), v -> ts.setNetAmplification(v / 100f));
            col.addView(attTransNetSlider.view);
            attTransBalanceSlider = Ui.slider(ctx, "左右平衡（-100 左 / +100 右）", -100, 100,
                    Math.round(ts.balance() * 100f), v -> ts.setBalance(v / 100f));
            col.addView(attTransBalanceSlider.view);
            View convRow = Ui.switchItem(ctx, "对话增强", "同时增强左右耳对话语音",
                    ts.leftConversationBoost || ts.rightConversationBoost,
                    on -> { if (!binding) ts.setConversationBoost(on); });
            attTransConvSwitch = lastSwitch(convRow);
            col.addView(convRow);
            attTransAmbientSlider = Ui.slider(ctx, "环境噪声降低（-100 ~ 100）", -100, 100,
                    Math.round(ts.netAmbientNoiseReduction() * 100f), v -> ts.setNetAmbientNoiseReduction(v / 100f));
            col.addView(attTransAmbientSlider.view);
            if (ts.ownVoiceAmplification != null) {
                attTransOwnVoiceSlider = Ui.slider(ctx, "自身语音放大（-100 ~ 100）", -100, 100,
                        Math.round(ts.ownVoiceAmplification * 100f), v -> ts.ownVoiceAmplification = v / 100f);
                col.addView(attTransOwnVoiceSlider.view);
            }
            TextView applyTrans = Ui.button(ctx, "应用通透设置", true);
            Ui.clickable(applyTrans, () -> {
                if (attTransDraft != null) rt.attSetTransparency(attTransDraft);
            });
            LinearLayout.LayoutParams atlp = Ui.wrap();
            atlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(applyTrans, atlp);
        }

        if (rt.attHasHearing() && attHearDraft != null) {
            final AppleAtt.HearingAidSettings hs = attHearDraft;
            col.addView(Ui.divider(ctx));
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(Ui.text(ctx, "助听器微调（ATT 0x2A）", Tokens.SP_15, ctx.getColor(R.color.text), true), hlp);
            TextView hint = Ui.text(ctx, "需先在“助听与听力”中开启助听器模式；微调会保留设备原始 EQ 与曲线。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            hint.setLineSpacing(0f, 1.2f);
            col.addView(hint);
            attHearNetSlider = Ui.slider(ctx, "整体增益（-100 ~ 100）", -100, 100,
                    Math.round(hs.netAmplification() * 100f), v -> hs.setNetAmplification(v / 100f));
            col.addView(attHearNetSlider.view);
            attHearBalanceSlider = Ui.slider(ctx, "左右平衡（-100 左 / +100 右）", -100, 100,
                    Math.round(hs.balance() * 100f), v -> hs.setBalance(v / 100f));
            col.addView(attHearBalanceSlider.view);
            attHearToneSlider = Ui.slider(ctx, "音调（-100 ~ 100）", -100, 100,
                    Math.round(hs.netTone() * 100f), v -> hs.setNetTone(v / 100f));
            col.addView(attHearToneSlider.view);
            View convRow = Ui.switchItem(ctx, "对话增强", "同时增强左右耳对话语音",
                    hs.leftConversationBoost || hs.rightConversationBoost,
                    on -> { if (!binding) hs.setConversationBoost(on); });
            attHearConvSwitch = lastSwitch(convRow);
            col.addView(convRow);
            attHearAmbientSlider = Ui.slider(ctx, "环境噪声降低（-100 ~ 100）", -100, 100,
                    Math.round(hs.netAmbientNoiseReduction() * 100f), v -> hs.setNetAmbientNoiseReduction(v / 100f));
            col.addView(attHearAmbientSlider.view);
            attHearOwnVoiceSlider = Ui.slider(ctx, "自身语音放大（-100 ~ 100）", -100, 100,
                    Math.round(hs.ownVoiceAmplification * 100f), v -> hs.ownVoiceAmplification = v / 100f);
            col.addView(attHearOwnVoiceSlider.view);

            // Audiogram thresholds (8 bands, dB HL) map to the 8 left/right EQ floats of
            // the 0x2A hearing-aid payload. Apple's guided test is not implemented; users
            // can enter/import a known audiogram here and apply it to the earbuds.
            col.addView(Ui.divider(ctx));
            LinearLayout.LayoutParams aglp = Ui.matchWrap();
            aglp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(Ui.text(ctx, "听力图 / 听阈（8 段 250–8000 Hz，dB HL）", Tokens.SP_15, ctx.getColor(R.color.text), true), aglp);
            TextView agHint = Ui.text(ctx, "对应 0x2A 载荷中左右耳各 8 个频段值（125/750 Hz 按苹果格式忽略）。本应用不执行苹果引导式听力测试，可手动填入或按已验证的听力图结果调整后应用。",
                    Tokens.SP_12, ctx.getColor(R.color.text3), false);
            agHint.setLineSpacing(0f, 1.2f);
            col.addView(agHint);
            for (int band = 0; band < 8; band++) {
                LinearLayout row = Ui.row(ctx);
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                for (int ear = 0; ear < 2; ear++) {
                    final int earF = ear;
                    final int bandF = band;
                    float cur = ear == 0 ? hs.leftEq[band] : hs.rightEq[band];
                    int val = Math.max(0, Math.min(120, Math.round(cur)));
                    Ui.Slider sl = Ui.slider(ctx, (ear == 0 ? "左 " : "右 ") + AUDIOGRAM_FREQS[band] + " Hz",
                            0, 120, val, v -> {
                                if (binding) return;
                                if (earF == 0) hs.leftEq[bandF] = v;
                                else hs.rightEq[bandF] = v;
                            });
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (ear == 0) slp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
                    row.addView(sl.view, slp);
                    attHearBands[ear][band] = sl;
                }
                col.addView(row, rlp);
            }
            TextView selfTestBtn = Ui.button(ctx, "运行听力自测（应用内筛查）", false);
            Ui.clickable(selfTestBtn, () -> {
                if (binding) return;
                if (attHearDraft == null) {
                    host.toast("听力图尚未就绪");
                    return;
                }
                HearingTestDialog.show(ctx, bands -> {
                    if (attHearDraft == null) return;
                    for (int i = 0; i < 8; i++) {
                        attHearDraft.leftEq[i] = bands[0][i];
                        attHearDraft.rightEq[i] = bands[1][i];
                        if (attHearBands[0][i] != null) attHearBands[0][i].bind(bands[0][i]);
                        if (attHearBands[1][i] != null) attHearBands[1][i].bind(bands[1][i]);
                    }
                    host.toast("听力图已填入，请点击“应用助听器微调与听力图”");
                }, bands -> saveHearingRecord(bands));
            });
            LinearLayout.LayoutParams stlp = Ui.wrap();
            stlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(selfTestBtn, stlp);
            TextView applyHear = Ui.button(ctx, "应用助听器微调与听力图", true);
            Ui.clickable(applyHear, () -> {
                if (attHearDraft != null) rt.attSetHearingAid(attHearDraft);
            });
            LinearLayout.LayoutParams ahlp = Ui.wrap();
            ahlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(applyHear, ahlp);
        }

        attErrorView = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.danger), false);
        attErrorView.setLineSpacing(0f, 1.2f);
        attErrorView.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(attErrorView, elp);
        lastAttValSig = attValueSignature(rt.attTransparency(), rt.attHearingAid());
        addCollapsibleCard("AirPods 高级音频（ATT）", col, "att", false, foldState);
    }

    private static String attValueSignature(AppleAtt.TransparencySettings ts, AppleAtt.HearingAidSettings hs) {
        StringBuilder sb = new StringBuilder();
        if (ts != null) {
            sb.append(ts.enabled).append('|').append(Math.round(ts.leftAmplification * 100))
                    .append('|').append(Math.round(ts.rightAmplification * 100))
                    .append('|').append(Math.round(ts.leftTone * 100)).append('|').append(Math.round(ts.rightTone * 100))
                    .append('|').append(ts.leftConversationBoost).append(ts.rightConversationBoost)
                    .append('|').append(Math.round(ts.leftAmbientNoiseReduction * 100))
                    .append('|').append(Math.round(ts.rightAmbientNoiseReduction * 100))
                    .append('|').append(ts.ownVoiceAmplification == null ? "n" : Math.round(ts.ownVoiceAmplification * 100));
        }
        sb.append('#');
        if (hs != null) {
            sb.append(Math.round(hs.leftAmplification * 100)).append('|').append(Math.round(hs.rightAmplification * 100))
                    .append('|').append(Math.round(hs.leftTone * 100)).append('|').append(Math.round(hs.rightTone * 100))
                    .append('|').append(hs.leftConversationBoost).append(hs.rightConversationBoost)
                    .append('|').append(Math.round(hs.leftAmbientNoiseReduction * 100))
                    .append('|').append(Math.round(hs.rightAmbientNoiseReduction * 100))
                    .append('|').append(Math.round(hs.ownVoiceAmplification * 100))
                    .append("|L:");
            for (float f : hs.leftEq) sb.append(Math.round(f)).append(',');
            sb.append("R:");
            for (float f : hs.rightEq) sb.append(Math.round(f)).append(',');
        }
        return sb.toString();
    }

    private static void copyTransparency(AppleAtt.TransparencySettings dst, AppleAtt.TransparencySettings src) {
        dst.enabled = src.enabled;
        System.arraycopy(src.leftEq, 0, dst.leftEq, 0, 8);
        System.arraycopy(src.rightEq, 0, dst.rightEq, 0, 8);
        dst.leftAmplification = src.leftAmplification;
        dst.rightAmplification = src.rightAmplification;
        dst.leftTone = src.leftTone;
        dst.rightTone = src.rightTone;
        dst.leftConversationBoost = src.leftConversationBoost;
        dst.rightConversationBoost = src.rightConversationBoost;
        dst.leftAmbientNoiseReduction = src.leftAmbientNoiseReduction;
        dst.rightAmbientNoiseReduction = src.rightAmbientNoiseReduction;
        dst.ownVoiceAmplification = src.ownVoiceAmplification;
    }

    private static void copyHearing(AppleAtt.HearingAidSettings dst, AppleAtt.HearingAidSettings src) {
        System.arraycopy(src.leftEq, 0, dst.leftEq, 0, 8);
        System.arraycopy(src.rightEq, 0, dst.rightEq, 0, 8);
        dst.leftAmplification = src.leftAmplification;
        dst.rightAmplification = src.rightAmplification;
        dst.leftTone = src.leftTone;
        dst.rightTone = src.rightTone;
        dst.leftConversationBoost = src.leftConversationBoost;
        dst.rightConversationBoost = src.rightConversationBoost;
        dst.leftAmbientNoiseReduction = src.leftAmbientNoiseReduction;
        dst.rightAmbientNoiseReduction = src.rightAmbientNoiseReduction;
        dst.ownVoiceAmplification = src.ownVoiceAmplification;
    }

    private boolean attSlidersDragging() {
        return (attTransNetSlider != null && attTransNetSlider.isDragging())
                || (attTransBalanceSlider != null && attTransBalanceSlider.isDragging())
                || (attTransAmbientSlider != null && attTransAmbientSlider.isDragging())
                || (attTransOwnVoiceSlider != null && attTransOwnVoiceSlider.isDragging())
                || (attHearNetSlider != null && attHearNetSlider.isDragging())
                || (attHearBalanceSlider != null && attHearBalanceSlider.isDragging())
                || (attHearToneSlider != null && attHearToneSlider.isDragging())
                || (attHearAmbientSlider != null && attHearAmbientSlider.isDragging())
                || (attHearOwnVoiceSlider != null && attHearOwnVoiceSlider.isDragging())
                || bandsDragging();
    }

    private boolean bandsDragging() {
        for (Ui.Slider[] row : attHearBands) {
            for (Ui.Slider s : row) if (s != null && s.isDragging()) return true;
        }
        return false;
    }

    private void bindAppleAtt() {
        if (attLoudSwitch != null) syncSwitch(attLoudSwitch, rt.attLoudEnabled());
        AppleAtt.TransparencySettings tsNow = rt.attTransparency();
        AppleAtt.HearingAidSettings hsNow = rt.attHearingAid();
        String sig = attValueSignature(tsNow, hsNow);
        if (!sig.equals(lastAttValSig) && !attSlidersDragging()) {
            lastAttValSig = sig;
            if (tsNow != null) {
                if (attTransDraft == null) attTransDraft = tsNow;
                else copyTransparency(attTransDraft, tsNow);
                AppleAtt.TransparencySettings ts = attTransDraft;
                if (attTransEnabledSwitch != null) syncSwitch(attTransEnabledSwitch, ts.enabled);
                if (attTransNetSlider != null) attTransNetSlider.bind(Math.round(ts.netAmplification() * 100f));
                if (attTransBalanceSlider != null) attTransBalanceSlider.bind(Math.round(ts.balance() * 100f));
                if (attTransConvSwitch != null) syncSwitch(attTransConvSwitch, ts.leftConversationBoost || ts.rightConversationBoost);
                if (attTransAmbientSlider != null) attTransAmbientSlider.bind(Math.round(ts.netAmbientNoiseReduction() * 100f));
                if (attTransOwnVoiceSlider != null && ts.ownVoiceAmplification != null) {
                    attTransOwnVoiceSlider.bind(Math.round(ts.ownVoiceAmplification * 100f));
                }
            }
            if (hsNow != null) {
                if (attHearDraft == null) attHearDraft = hsNow;
                else copyHearing(attHearDraft, hsNow);
                AppleAtt.HearingAidSettings hs = attHearDraft;
                if (attHearNetSlider != null) attHearNetSlider.bind(Math.round(hs.netAmplification() * 100f));
                if (attHearBalanceSlider != null) attHearBalanceSlider.bind(Math.round(hs.balance() * 100f));
                if (attHearToneSlider != null) attHearToneSlider.bind(Math.round(hs.netTone() * 100f));
                if (attHearConvSwitch != null) syncSwitch(attHearConvSwitch, hs.leftConversationBoost || hs.rightConversationBoost);
                if (attHearAmbientSlider != null) attHearAmbientSlider.bind(Math.round(hs.netAmbientNoiseReduction() * 100f));
                if (attHearOwnVoiceSlider != null) attHearOwnVoiceSlider.bind(Math.round(hs.ownVoiceAmplification * 100f));
                for (int band = 0; band < 8; band++) {
                    if (attHearBands[0][band] != null && !attHearBands[0][band].isDragging()) {
                        attHearBands[0][band].bind(Math.max(0, Math.min(120, Math.round(hs.leftEq[band]))));
                    }
                    if (attHearBands[1][band] != null && !attHearBands[1][band].isDragging()) {
                        attHearBands[1][band].bind(Math.max(0, Math.min(120, Math.round(hs.rightEq[band]))));
                    }
                }
            }
        }
        if (attErrorView != null) {
            String err = rt.attError();
            syncText(attErrorView, err == null ? "" : err);
            attErrorView.setVisibility(err == null || err.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private static final Set<Integer> KNOWN_CONTROLS = new HashSet<>();

    static {
        int[] known = {
                Controls.EAR_DETECTION, Controls.LISTENING_MODE, Controls.VOICE_TRIGGER,
                Controls.SINGLE_CLICK_MODE, Controls.DOUBLE_CLICK_MODE, Controls.CLICK_HOLD_MODE,
                Controls.DOUBLE_CLICK_INTERVAL, Controls.CLICK_HOLD_INTERVAL, Controls.LISTENING_MODE_CONFIGS,
                Controls.ONE_BUD_ANC_MODE, Controls.CROWN_ROTATION_DIRECTION, Controls.AUTO_ANSWER_MODE,
                Controls.CHIME_VOLUME, Controls.AUTOMATIC_CONNECTION, Controls.VOLUME_SWIPE_INTERVAL,
                Controls.VOLUME_SWIPE_MODE, Controls.ADAPTIVE_VOLUME_CONFIG, Controls.SOFTWARE_MUTE_CONFIG,
                Controls.CONVERSATION_DETECT_CONFIG, Controls.HEARING_AID, Controls.AUTO_ANC_STRENGTH,
                Controls.HPS_GAIN_SWIPE, Controls.HRM_STATE, Controls.IN_CASE_TONE_CONFIG,
                Controls.SIRI_MULTITONE_CONFIG, Controls.HEARING_ASSIST_CONFIG, Controls.ALLOW_OFF_OPTION,
                Controls.SLEEP_DETECTION_CONFIG, Controls.ALLOW_AUTO_CONNECT, Controls.PPE_TOGGLE_CONFIG,
                Controls.PPE_CAP_LEVEL_CONFIG, Controls.DYNAMIC_END_OF_CHARGE, Controls.IN_CASE_TONE_VOLUME,
                Controls.OWNS_CONNECTION,
        };
        for (int id : known) KNOWN_CONTROLS.add(id);
    }

    private static List<Integer> unknownControlIds(Session.State st) {
        List<Integer> out = new ArrayList<>();
        for (Integer id : st.controls.keySet()) {
            if (id != null && !KNOWN_CONTROLS.contains(id)) out.add(id);
        }
        Collections.sort(out);
        return out;
    }

    private static String unknownControlSignature(Session.State st) {
        StringBuilder sb = new StringBuilder();
        for (Integer id : unknownControlIds(st)) {
            byte[] raw = st.control(id);
            sb.append(id).append(':').append(raw == null ? "" : com.podbridge.app.core.Bytes.hex(raw)).append(',');
        }
        return sb.toString();
    }

    // ---- DATA-10 data & network / HEAR-12 hearing log ---------------------
    private List<HearingLog.Record> hearingRecords() {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
            return HearingLog.decode(sp.getString("hearing.records", ""));
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    private String currentDeviceDisplayName() {
        try {
            if (rt.connection() != PodRuntime.Connection.CONNECTED) return "未连接";
            if (rt.thirdPartyMode()) return rt.thirdParty().displayName();
            if (rt.xiaomiMode()) return rt.xiaomi().displayName();
            String n = rt.state().name();
            return n == null || n.trim().isEmpty() ? "耳机" : n;
        } catch (Throwable t) {
            return "耳机";
        }
    }

    private void saveHearingRecord(int[][] bands) {
        try {
            List<HearingLog.Record> list = hearingRecords();
            list = HearingLog.add(list, new HearingLog.Record(System.currentTimeMillis(),
                    currentDeviceDisplayName(), bands));
            persistHearingRecords(list);
            host.toast("听力自测记录已保存到本机");
            refresh();
        } catch (Throwable t) {
            host.toast("听力记录保存失败");
        }
    }

    private void persistHearingRecords(List<HearingLog.Record> list) {
        SharedPreferences sp = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
        if (list == null || list.isEmpty()) sp.edit().remove("hearing.records").apply();
        else sp.edit().putString("hearing.records", HearingLog.encode(list)).apply();
    }

    private void buildDataPage() {
        SharedPreferences sp = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
        int profileCount = rt.profiles().size();
        int batteryCount = rt.batteryHistory().size();
        int hearingCount = hearingRecords().size();
        int hrLast = rt.heartRateLastCount();

        LinearLayout data = Ui.column(ctx);
        data.addView(Ui.text(ctx, "本机只保存运行所需数据；不上传账号或云端。", Tokens.SP_13,
                ctx.getColor(R.color.sub), false));
        data.addView(Ui.divider(ctx));
        data.addView(Ui.kv(ctx, "耳机档案（名称/配对密钥）", profileCount + " 条"));
        data.addView(Ui.divider(ctx));
        data.addView(Ui.kv(ctx, "电量历史样本", batteryCount + " 条"));
        data.addView(Ui.divider(ctx));
        data.addView(Ui.kv(ctx, "听力自测记录", hearingCount + " 条"));
        data.addView(Ui.divider(ctx));
        data.addView(Ui.kv(ctx, "上次心率记录", hrLast > 0 ? hrLast + " 次采样" : "暂无"));
        data.addView(Ui.divider(ctx));
        data.addView(Ui.kv(ctx, "诊断日志", "仅内存，按需导出"));
        LinearLayout clears = Ui.column(ctx);
        TextView clearBat = Ui.button(ctx, "清除电量历史", false);
        Ui.clickable(clearBat, () -> confirmClear("清除电量历史",
                "将删除本机保存的全部电量历史样本，不影响耳机配对与当前连接。", () -> {
                    rt.clearBatteryHistory();
                    host.toast("电量历史已清除");
                    refresh();
                }));
        clears.addView(clearBat, Ui.wrap());
        TextView clearProf = Ui.button(ctx, "清除耳机档案", false);
        Ui.clickable(clearProf, () -> confirmClear("清除耳机档案",
                "将删除本机保存的耳机档案名称与配对密钥（IRK/ENC），可能需要重新连接/配对；当前连接不会立即断开。", () -> {
                    rt.clearProfiles();
                    host.toast("耳机档案已清除");
                    refresh();
                }));
        LinearLayout.LayoutParams clp = Ui.wrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        clears.addView(clearProf, clp);
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        data.addView(clears, rlp);
        addCard("本机数据", data);

        LinearLayout backup = Ui.column(ctx);
        TextView bdesc = Ui.text(ctx,
                "导出本机设置与本地记录为 JSON：不含配对密钥（IRK/ENC）、蓝牙地址、完整 MAC、组件令牌或更新缓存；导入时只合并安全设置、本机记录与电量历史，不修改配对密钥/地址。备份文件未加密，请妥善保管。",
                Tokens.SP_13, ctx.getColor(R.color.sub), false);
        bdesc.setLineSpacing(0f, 1.25f);
        backup.addView(bdesc);
        LinearLayout brow = Ui.row(ctx);
        TextView exp = Ui.button(ctx, "导出备份", false);
        Ui.clickable(exp, host::exportBackup);
        brow.addView(exp);
        TextView imp = Ui.button(ctx, "导入备份", false);
        Ui.clickable(imp, () -> confirmClear("导入备份",
                "将打开系统文件选择器读取 JSON 备份；校验通过后合并安全设置、本机记录与电量历史，损坏文件不会修改现有数据。现有配对密钥与蓝牙地址保持不变。",
                host::importBackup));
        LinearLayout.LayoutParams ilp = Ui.wrap();
        ilp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        brow.addView(imp, ilp);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        backup.addView(brow, brlp);
        addCard("备份与恢复", backup);

        LinearLayout offlineCard = Ui.column(ctx);
        View off = Ui.switchItem(ctx, "离线模式",
                "开启后不发起更新检查/下载与固件目录联网请求；已进行中的下载会暂停。",
                rt.offline(), on -> {
                    if (binding) return;
                    rt.setOffline(on);
                    refresh();
                });
        swOffline = lastSwitch(off);
        offlineCard.addView(off);
        TextView offlineNote = Ui.text(ctx,
                "外部浏览器 / 官方 App 链接仍由你主动打开，将离开听澜并联网。",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        offlineNote.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams onlp = Ui.matchWrap();
        onlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        offlineCard.addView(offlineNote, onlp);
        addCard("离线模式", offlineCard);

        LinearLayout net = Ui.column(ctx);
        addNetDestination(net, "1. 应用更新（GitHub Releases）",
                "api.github.com/repos/shiliu-coder/tinglan/releases/latest 与 github.com / *.githubusercontent.com 安装包地址；仅检查或下载更新时联网，可关闭自动检查/下载。");
        net.addView(Ui.divider(ctx));
        addNetDestination(net, "2. 固件目录刷新",
                "support.apple.com/en-us/106340（Apple 支持页）与 raw.githubusercontent.com/BurgerZ/MiBudsM8/master/firmwares/README.md（社区固件索引）；仅在你点击检查固件更新时联网。");
        net.addView(Ui.divider(ctx));
        addNetDestination(net, "3. 打开官方链接 / 官方 App",
                "只有你主动打开固件指引、隐私说明或厂商官方 App 时才会离开听澜并联网；本应用不自动跳转。");
        net.addView(Ui.divider(ctx));
        addNetDestination(net, "4. 小米固件包下载（仅你主动点击）",
                "仅当你点击「下载固件」时，从目录条目提供的 HTTPS 链接（通常 raw.githubusercontent.com/BurgerZ/MiBudsM8）下载固件文件到应用缓存并校验 MD5；上限 64 MB，离线模式下不会发起；不上传设备信息。");
        addCard("联网目的地", net);
    }

    private void addNetDestination(LinearLayout parent, String title, String body) {
        TextView t = Ui.text(ctx, title, Tokens.SP_13, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(t, tlp);
        TextView b = Ui.text(ctx, body, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        b.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        parent.addView(b, blp);
    }

    private void confirmClear(String title, String msg, Runnable ok) {
        try {
            new AlertDialog.Builder(ctx)
                    .setTitle(title)
                    .setMessage(msg)
                    .setPositiveButton("确认", (d, w) -> ok.run())
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Throwable t) {
            host.toast("无法打开确认对话框");
        }
    }

    private void buildHearingPage() {
        List<HearingLog.Record> records = hearingRecords();
        LinearLayout intro = Ui.column(ctx);
        TextView desc = Ui.text(ctx,
                "在安静环境中佩戴当前耳机、音量适中，按提示完成左/右耳 5 个频点的应用内筛查（约 2–3 分钟）。记录仅用于个人留档与复测对比，不是苹果官方测试，也不能替代医院检查；所有数据只保存在本机。",
                Tokens.SP_13, ctx.getColor(R.color.sub), false);
        desc.setLineSpacing(0f, 1.25f);
        intro.addView(desc);
        TextView start = Ui.button(ctx, "开始自测（约 2–3 分钟）", true);
        Ui.clickable(start, () -> HearingTestDialog.show(ctx,
                bands -> host.toast("如需填入 AirPods 听力图，请在「耳机与操作 → AirPods 高级音频」中使用"),
                bands -> saveHearingRecord(bands)));
        LinearLayout.LayoutParams slp = Ui.wrap();
        slp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        intro.addView(start, slp);
        addCard("听力自测说明", intro);

        LinearLayout latest = Ui.column(ctx);
        if (records.isEmpty()) {
            latest.addView(Ui.text(ctx, "暂无听力记录；完成一次自测后，这里会显示最近一次 8 段图与复测对比。",
                    Tokens.SP_13, ctx.getColor(R.color.sub), false));
        } else {
            HearingLog.Record rec = records.get(records.size() - 1);
            latest.addView(Ui.text(ctx, formatDateTime(rec.at) + " · " + (rec.device.isEmpty() ? "未知设备" : rec.device),
                    Tokens.SP_12, ctx.getColor(R.color.sub), false));
            HearingChartView chart = new HearingChartView(ctx);
            chart.setBands(rec.bands);
            LinearLayout.LayoutParams clp = Ui.matchWrap();
            clp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            latest.addView(chart, clp);
            TextView sum = Ui.text(ctx, HearingChartView.summary(rec.bands), Tokens.SP_13,
                    ctx.getColor(R.color.text), false);
            latest.addView(sum, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
            if (records.size() >= 2) {
                HearingLog.Record prev = records.get(records.size() - 2);
                int[][] d = HearingLog.delta(prev.bands, rec.bands);
                if (d != null) {
                    TextView diff = Ui.text(ctx,
                            "较上次变化（本次 - 上次，dB HL）：\n左耳 " + deltaText(d[0]) + "\n右耳 " + deltaText(d[1]),
                            Tokens.SP_12, ctx.getColor(R.color.text3), false);
                    diff.setLineSpacing(0f, 1.2f);
                    latest.addView(diff, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
                }
                attachOverlayCompare(chart, records, records.size() - 1, latest);
            }
        }
        addCard("最近一次记录", latest);

        LinearLayout hist = Ui.column(ctx);
        if (records.isEmpty()) {
            hist.addView(Ui.text(ctx, "暂无记录", Tokens.SP_13, ctx.getColor(R.color.sub), false));
        } else {
            final List<HearingLog.Record> snapshot = records;
            for (int i = Math.max(0, records.size() - HearingLog.MAX_RECORDS); i < records.size(); i++) {
                final int recIndex = i;
                HearingLog.Record r = records.get(i);
                if (i > Math.max(0, records.size() - HearingLog.MAX_RECORDS)) hist.addView(Ui.divider(ctx));
                LinearLayout hrow = Ui.row(ctx);
                hrow.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
                hrow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, Tokens.space(ctx, Tokens.SPACE_8));
                LinearLayout texts = Ui.column(ctx);
                String dev = r.device.isEmpty() ? "未知设备" : r.device;
                texts.addView(Ui.text(ctx, formatDateTime(r.at) + " · " + dev,
                        Tokens.SP_13, ctx.getColor(R.color.text), false));
                TextView sub = Ui.text(ctx, HearingChartView.summary(r.bands),
                        Tokens.SP_12, ctx.getColor(R.color.sub), false);
                sub.setLineSpacing(0f, 1.2f);
                texts.addView(sub, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
                hrow.addView(texts, Ui.weight());
                TextView view = Ui.text(ctx, "查看 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
                LinearLayout.LayoutParams vlp = Ui.wrap();
                vlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
                hrow.addView(view, vlp);
                hrow.setContentDescription("查看 " + formatDateTime(r.at) + " 听力记录，" + HearingChartView.summary(r.bands));
                Ui.clickable(hrow, () -> showHearingRecordDialog(snapshot, recIndex));
                hist.addView(hrow);
            }
            LinearLayout row = Ui.row(ctx);
            TextView exp = Ui.button(ctx, "导出 CSV", false);
            Ui.clickable(exp, () -> host.exportHearingCsv(HearingLog.csv(records)));
            row.addView(exp);
            TextView clear = Ui.button(ctx, "清除记录", false);
            Ui.clickable(clear, () -> confirmClear("清除听力记录",
                    "将删除本机保存的全部听力自测记录；不会删除 AirPods 听力图草稿或设备状态。", () -> {
                        persistHearingRecords(new ArrayList<>());
                        host.toast("听力记录已清除");
                        refresh();
                    }));
            LinearLayout.LayoutParams clp = Ui.wrap();
            clp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(clear, clp);
            LinearLayout.LayoutParams rlp = Ui.matchWrap();
            rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            hist.addView(row, rlp);
        }
        addCard("记录列表（最多 10 条）", hist);
        TextView note = Ui.text(ctx, "记录仅保存在本机；CSV 由你主动导出。", Tokens.SP_12,
                ctx.getColor(R.color.text3), false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8), Tokens.space(ctx, Tokens.SPACE_16), 0);
        container.addView(note, nlp);
    }

    private void showHearingRecordDialog(final List<HearingLog.Record> snapshot, final int index) {
        if (snapshot == null || index < 0 || index >= snapshot.size()) return;
        final HearingLog.Record rec = snapshot.get(index);
        final String device = rec.device.isEmpty() ? "未知设备" : rec.device;
        final AlertDialog[] dialogRef = new AlertDialog[1];

        LinearLayout content = Ui.column(ctx);
        LinearLayout head = Ui.row(ctx);
        head.addView(Ui.text(ctx, formatDateTime(rec.at) + " · " + device,
                Tokens.SP_15, ctx.getColor(R.color.text), true), Ui.weight());
        TextView badge = Ui.text(ctx, "非医疗", Tokens.SP_12, Ui.accentColor(ctx), true);
        Ui.stylePill(badge, Ui.accentColor(ctx), Ui.accentSoftColor(ctx));
        badge.setMinHeight(Ui.dp(ctx, 24));
        badge.setGravity(Gravity.CENTER);
        head.addView(badge);
        content.addView(head);

        HearingChartView chart = new HearingChartView(ctx);
        chart.setBands(rec.bands);
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        content.addView(chart, clp);

        TextView summary = Ui.text(ctx, HearingChartView.summary(rec.bands),
                Tokens.SP_13, ctx.getColor(R.color.text), false);
        content.addView(summary, topGap(Tokens.space(ctx, Tokens.SPACE_4)));

        if (index > 0) {
            HearingLog.Record prev = snapshot.get(index - 1);
            int[][] d = HearingLog.delta(prev.bands, rec.bands);
            if (d != null) {
                TextView diff = Ui.text(ctx,
                        "较上一条变化（本次 - 上次，dB HL）：\n左耳 " + deltaText(d[0]) + "\n右耳 " + deltaText(d[1]),
                        Tokens.SP_12, ctx.getColor(R.color.text3), false);
                diff.setLineSpacing(0f, 1.2f);
                content.addView(diff, topGap(Tokens.space(ctx, Tokens.SPACE_8)));
            }
        }
        if (snapshot.size() >= 2) {
            attachOverlayCompare(chart, snapshot, index, content);
        }

        LinearLayout bandsBox = Ui.column(ctx);
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(ctx.getColor(R.color.fill));
        bbg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
        bandsBox.setBackground(bbg);
        Tokens.pad(bandsBox, Tokens.SPACE_12, Tokens.SPACE_12, Tokens.SPACE_12, Tokens.SPACE_12);
        bandsBox.addView(Ui.text(ctx, "8 段读数（dB HL）", Tokens.SP_12, ctx.getColor(R.color.text3), false));
        TextView freqs = Ui.text(ctx, "250 / 500 / 1k / 2k / 3k / 4k / 6k / 8k",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        bandsBox.addView(freqs, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
        TextView left = Ui.text(ctx, "左耳：" + joinBands(rec.bands[0]),
                Tokens.SP_13, ctx.getColor(R.color.text), false);
        bandsBox.addView(left, topGap(Tokens.space(ctx, Tokens.SPACE_8)));
        TextView right = Ui.text(ctx, "右耳：" + joinBands(rec.bands[1]),
                Tokens.SP_13, ctx.getColor(R.color.text), false);
        bandsBox.addView(right, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
        content.addView(bandsBox, topGap(Tokens.space(ctx, Tokens.SPACE_12)));

        TextView note = Ui.text(ctx,
                "记录仅保存在本机，仅用于个人留档与复测对比，不是医疗结论，不能替代医院检查。",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        note.setLineSpacing(0f, 1.2f);
        content.addView(note, topGap(Tokens.space(ctx, Tokens.SPACE_12)));

        LinearLayout footer = Ui.row(ctx);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        TextView delete = Ui.text(ctx, "删除这条记录", Tokens.SP_13, ctx.getColor(R.color.danger), true);
        delete.setGravity(Gravity.CENTER);
        delete.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
        Tokens.pad(delete, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
        Ui.clickable(delete, () -> confirmClear("删除这条听力记录",
                "将删除 " + formatDateTime(rec.at) + " 的听力记录；其余记录保持不变。", () -> {
                    List<HearingLog.Record> current = hearingRecords();
                    int pos = -1;
                    if (index < current.size() && current.get(index).at == rec.at) {
                        pos = index;
                    } else {
                        for (int j = current.size() - 1; j >= 0; j--) {
                            if (current.get(j).at == rec.at) {
                                pos = j;
                                break;
                            }
                        }
                    }
                    if (pos < 0) {
                        host.toast("记录已不存在");
                    } else {
                        persistHearingRecords(HearingLog.removeAt(current, pos));
                        host.toast("已删除这条听力记录");
                        refresh();
                    }
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                }));
        footer.addView(delete);
        View spacer = new View(ctx);
        footer.addView(spacer, Ui.weight());
        TextView close = Ui.text(ctx, "关闭", Tokens.SP_15, Ui.accentColor(ctx), true);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
        Tokens.pad(close, Tokens.SPACE_12, Tokens.SPACE_8, Tokens.SPACE_12, Tokens.SPACE_8);
        Ui.clickable(close, () -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
        });
        footer.addView(close);
        content.addView(footer, topGap(Tokens.space(ctx, Tokens.SPACE_8)));

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        int pad = Tokens.space(ctx, Tokens.SPACE_16);
        sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, Tokens.space(ctx, Tokens.SPACE_8));
        sv.addView(content, Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(ctx).setView(sv).create();
        dialogRef[0] = dialog;
        dialog.show();
        try {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Adds a "叠加对比" toggle that overlays any other record on the chart as a thin ghost line. */
    private void attachOverlayCompare(final HearingChartView chart, final List<HearingLog.Record> snapshot,
                                      final int index, final LinearLayout parent) {
        final boolean[] on = {false};
        TextView btn = Ui.text(ctx, "叠加对比 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
        btn.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
        Ui.clickable(btn, () -> {
            if (on[0]) {
                chart.clearCompare();
                btn.setText("叠加对比 ›");
                on[0] = false;
                return;
            }
            final String[] labels = new String[snapshot.size() - 1];
            final int[] targets = new int[labels.length];
            int t = 0;
            for (int i = 0; i < snapshot.size(); i++) {
                if (i == index) continue;
                HearingLog.Record r = snapshot.get(i);
                labels[t] = formatDateTime(r.at) + " · " + (r.device.isEmpty() ? "未知设备" : r.device);
                targets[t] = i;
                t++;
            }
            try {
                new AlertDialog.Builder(ctx)
                        .setTitle("选择叠加对比的记录")
                        .setItems(labels, (d, which) -> {
                            chart.setCompare(snapshot.get(targets[which]).bands, labels[which]);
                            btn.setText("取消叠加");
                            on[0] = true;
                        })
                        .setNegativeButton("取消", null)
                        .show();
            } catch (Throwable ignored) {
                host.toast("无法打开选择对话框");
            }
        });
        parent.addView(btn, topGap(Tokens.space(ctx, Tokens.SPACE_8)));
    }

    private static String joinBands(int[] b) {
        if (b == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(b[i]);
        }
        return sb.toString();
    }

    private LinearLayout.LayoutParams topGap(int px) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = px;
        return lp;
    }

    private static String deltaText(int[] d) {
        boolean any = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length && i < HearingLog.BANDS; i++) {
            if (d[i] != 0) any = true;
            if (i > 0) sb.append(" · ");
            sb.append(HearingLog.FREQS[i]).append("Hz ").append(d[i] > 0 ? "+" : "").append(d[i]);
        }
        return any ? sb.toString() : "各频点无变化";
    }

    private static String formatDateTime(long t) {
        try {
            return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new java.util.Date(t));
        } catch (Throwable e) {
            return "";
        }
    }

    private Ui.Row addPermissionRow(LinearLayout col, String title, String sub, String what, int pid) {
        Ui.Row row = Ui.itemRow(ctx, title, sub, "去设置", false, null);
        Runnable open = () -> host.openPage(what, pid);
        Ui.clickable(row.button, open);
        Ui.clickable(row.view, open);
        addSeparated(col, row.view);
        return row;
    }

    private static int indexOfButton(Integer value) {
        if (value == null) return -1;
        for (int i = 0; i < Controls.BUTTON_CHOICES.length; i++) {
            if (Controls.BUTTON_CHOICES[i].value == value) return i;
        }
        return -1;
    }

    private static int indexOfHold(byte[] raw, int index) {
        if (raw == null) return -1;
        int value = raw[index] & 0xFF;
        Controls.PressHold[] holds = Controls.PressHold.values();
        for (int i = 0; i < holds.length; i++) {
            if (holds[i].value == value) return i;
        }
        return -1;
    }

    private static int indexOfMic(Integer value) {
        if (value == null) return -1;
        Controls.MicMode[] modes = Controls.MicMode.values();
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].value == value) return i;
        }
        return -1;
    }

    private int currentHold(int index, int fallback) {
        byte[] raw = rt.state().control(Controls.CLICK_HOLD_MODE);
        if (raw == null) return fallback;
        return raw[index] & 0xFF;
    }

    private String appVersion() {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "2.5.2" : v;
        } catch (Throwable e) {
            return "2.5.2";
        }
    }

    private void bindPermRow(Ui.Row row, boolean ok, String offAction) {
        if (row == null) return;
        // Keep the row description intact; the action button carries the on/off state,
        // avoiding the old duplicated "已开启 / 已开启" title+subtitle+button layout.
        if (row.sub != null) row.sub.setTextColor(ctx.getColor(ok ? R.color.green : R.color.sub));
        if (row.button != null) {
            Ui.styleButton(ctx, row.button, ok ? "已开启" : offAction, false);
            row.button.setEnabled(!ok);
            row.button.setAlpha(ok ? 0.55f : 1f);
        }
        row.view.setEnabled(!ok);
    }

    /**
     * Phone/call permission row for head gestures: saved-on-but-ungranted shows
     * "授权并开启" (mirrors the headphone subpage); no saved preference defaults off.
     */
    private void bindPhonePermRow() {
        if (permPhone == null) return;
        boolean granted = rt.phonePermissionGranted();
        boolean pref = rt.headGesturesPref();
        boolean effective = rt.headGesturesEffective();
        if (permPhone.sub != null) permPhone.sub.setTextColor(ctx.getColor(effective ? R.color.green : R.color.sub));
        if (permPhone.button != null) {
            String label;
            if (granted) label = pref ? "已开启" : "已授权";
            else label = pref ? "授权并开启" : "授权";
            Ui.styleButton(ctx, permPhone.button, label, false);
            permPhone.button.setEnabled(!granted);
            permPhone.button.setAlpha(granted ? 0.55f : 1f);
        }
        permPhone.view.setEnabled(!granted);
    }

    // ---- bind (in place) ---------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        boolean overlay = Readiness.isOverlayGranted(ctx);
        bindPermRow(permBluetooth, Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION), "授权");
        bindPermRow(permOverlay, overlay, "去设置");
        bindPermRow(permNotification, hasNotificationAccess(), "去设置");
        bindPermRow(permNotify, notificationsEnabled(), "去设置");
        bindPermRow(permBattery, batteryIgnored(), "去设置");
        bindPhonePermRow();

        syncSwitch(swAutoConnect, rt.autoConnect());
        syncSwitch(swPopup, rt.popup());
        syncSwitch(swEarAuto, rt.earAuto());
        syncSwitch(swStemKeys, rt.stemKeys());
        syncSwitch(swClaim, rt.claimOwnership());
        syncSwitch(swAutoReconnect, rt.autoReconnect());
        syncSwitch(swIsland, rt.island());
        syncSwitch(swHeadGestures, rt.headGesturesEffective());
        if (headGestureAuthRow != null) {
            boolean needAuth = rt.headGesturesPref() && !rt.phonePermissionGranted();
            headGestureAuthRow.setVisibility(needAuth ? View.VISIBLE : View.GONE);
        }
        if (appearanceSeg != null) appearanceSeg.select(Math.max(0, Math.min(2, rt.appearance())));
        bindAccentDots();
        bindBackgroundThumbs();
        if (lowBatterySlider != null) lowBatterySlider.bind(rt.lowBatteryThreshold());
        bindUpdateCard();
        syncSwitch(swDevMode, rt.developerMode());
        syncSwitch(swOffline, rt.offline());

        if (conn != PodRuntime.Connection.CONNECTED) return;

        if (singleChoice != null) singleChoice.setSelected(indexOfButton(st.byteValue(Controls.SINGLE_CLICK_MODE)));
        if (doubleChoice != null) doubleChoice.setSelected(indexOfButton(st.byteValue(Controls.DOUBLE_CLICK_MODE)));
        byte[] holdRaw = st.control(Controls.CLICK_HOLD_MODE);
        if (rightHoldChoice != null) rightHoldChoice.setSelected(indexOfHold(holdRaw, 0));
        if (leftHoldChoice != null) leftHoldChoice.setSelected(indexOfHold(holdRaw, 1));
        for (Map.Entry<Integer, AppleSwitch> e : connSwitches.entrySet()) {
            Boolean v = st.toggle(e.getKey());
            if (v != null) syncSwitch(e.getValue(), v);
        }
        if (crownChoice != null) {
            Integer crown = st.byteValue(Controls.CROWN_ROTATION_DIRECTION);
            crownChoice.setSelected(crown == null ? -1 : crown == 1 ? 0 : crown == 2 ? 1 : -1);
        }
        if (micChoice != null) micChoice.setSelected(indexOfMic(st.byteValue(Controls.MIC_MODE)));
        if (swipeChoice != null) swipeChoice.setSelected(indexOrMinusOne(st.byteValue(Controls.VOLUME_SWIPE_INTERVAL)));
        if (dblSpeedChoice != null) dblSpeedChoice.setSelected(indexOrMinusOne(st.byteValue(Controls.DOUBLE_CLICK_INTERVAL)));
        if (holdSpeedChoice != null) holdSpeedChoice.setSelected(indexOrMinusOne(st.byteValue(Controls.CLICK_HOLD_INTERVAL)));
        if (cycleChips != null) {
            int mask = cycleMask(st);
            for (int i = 0; i < cycleChips.length; i++) {
                Ui.styleChip(cycleChips[i], (mask & (1 << i)) != 0);
            }
        }
        if (chimeSlider != null) chimeSlider.bind(intOr(st.byteValue(Controls.CHIME_VOLUME), 60));
        if (toneVolSlider != null) toneVolSlider.bind(intOr(st.byteValue(Controls.IN_CASE_TONE_VOLUME), 50));

        byte[] aid = st.control(Controls.HEARING_AID);
        if (aid != null) {
            syncSwitch(aidEnrolledSwitch, (aid[0] & 0xFF) == 1);
            syncSwitch(aidEnabledSwitch, (aid[1] & 0xFF) == 1);
        }

        // Equalizer: only pull from state when the accessory-side values changed,
        // otherwise the user's unsent draft would be overwritten by battery polls.
        String eqSig = (st.hasEq ? st.eqState : -1) + "/" + (st.hasEq ? st.eqLow : -1) + "/" + (st.hasEq ? st.eqMid : -1) + "/" + (st.hasEq ? st.eqHigh : -1);
        if (!eqSig.equals(lastEqSig)) {
            lastEqSig = eqSig;
            eqOn[0] = st.hasEq && st.eqState == 2;
            eqVals[0] = st.hasEq ? st.eqLow : 50;
            eqVals[1] = st.hasEq ? st.eqMid : 50;
            eqVals[2] = st.hasEq ? st.eqHigh : 50;
            syncSwitch(eqEnableSwitch, eqOn[0]);
            if (eqLowSlider != null) eqLowSlider.bind(eqVals[0]);
            if (eqMidSlider != null) eqMidSlider.bind(eqVals[1]);
            if (eqHighSlider != null) eqHighSlider.bind(eqVals[2]);
        }

        if (tonePhoneSwitch != null) syncSwitch(tonePhoneSwitch, st.pmePhone);
        if (toneMediaSwitch != null) syncSwitch(toneMediaSwitch, st.pmeMedia);
        bindAppleAtt();
        for (Map.Entry<Integer, AppleSwitch> e : unknownSwitches.entrySet()) {
            byte[] raw = st.control(e.getKey());
            if (raw != null && raw.length > 0) syncSwitch(e.getValue(), (raw[0] & 0xFF) == 1);
        }
    }

    private void bindUpdateCard() {
        if (updStatus == null) return;
        AppUpdater.State us = updater.state();
        String title;
        int color;
        boolean accentText = false;
        boolean offline = rt.offline();
        if (offline && !us.readyToInstall && !us.downloading && !us.checking) {
            title = "离线模式已开启";
            color = R.color.sub;
        } else if (us.checking) {
            title = "正在检查更新…";
            color = R.color.sub;
        } else if (us.downloading) {
            title = "正在下载更新包…";
            color = R.color.accent;
            accentText = true;
        } else if (us.readyToInstall) {
            title = "更新已下载并通过校验";
            color = R.color.green;
        } else if (us.hasUpdate) {
            title = "发现新版本 v" + us.latestVersion;
            color = R.color.warn;
        } else if (!us.error.isEmpty() && us.latestVersion.isEmpty()) {
            title = "检查更新失败";
            color = R.color.danger;
        } else if (us.lastCheckAt > 0) {
            title = "已是最新版本";
            color = R.color.green;
        } else {
            title = "尚未检查更新";
            color = R.color.sub;
        }
        syncText(updStatus, title);
        updStatus.setTextColor(accentText ? Ui.accentColor(ctx) : ctx.getColor(color));
        StringBuilder sb = new StringBuilder();
        sb.append("当前版本：v").append(us.currentVersion);
        if (!us.latestVersion.isEmpty()) sb.append("\n最新版本：v").append(us.latestVersion);
        if (us.downloading && us.progress >= 0) sb.append("\n下载进度：").append(us.progress).append("%");
        else if (us.downloading) sb.append("\n下载进度：正在连接…");
        if (us.readyToInstall) sb.append("\n安装包：").append(us.assetName).append("（SHA-256 与签名校验通过）");
        if (!us.releaseNotes.isEmpty()) {
            String notes = us.releaseNotes.trim();
            if (notes.length() > 500) notes = notes.substring(0, 500) + "…";
            sb.append("\n更新说明：").append(notes.replace("\r", ""));
        }
        if (us.lastCheckAt > 0) {
            try {
                sb.append("\n上次检查：").append(new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                        .format(new java.util.Date(us.lastCheckAt)));
            } catch (Throwable ignored) {
            }
        }
        syncText(updDetail, sb.toString());
        String msg = us.error == null ? "" : us.error;
        if (us.downloading) {
            msg = updater.wifiOnly() ? "仅 Wi-Fi 下载已开启；下载完成后会自动校验并提示安装。" : "下载完成后会自动校验并提示安装。";
        } else if (us.readyToInstall && !us.canInstallPackages) {
            msg = "需要允许“安装未知应用”才能拉起系统安装器；系统会要求手动点击“安装”。";
        }
        if (offline) {
            if (us.readyToInstall) msg = "离线模式已开启；已下载并通过校验的更新仍可安装。";
            else if (!us.downloading) msg = "离线模式已开启，未发起联网；可在「数据与联网」中关闭。";
        }
        syncText(updMsg, msg);
        boolean busy = us.checking || us.downloading;
        Ui.styleButton(ctx, updCheckBtn, us.checking ? "检查中…" : "检查更新", false);
        updCheckBtn.setEnabled(!busy && !offline);
        updCheckBtn.setAlpha(!busy && !offline ? 1f : 0.55f);
        String actionLabel;
        boolean actionPrimary = false;
        boolean actionEnabled = true;
        if (us.downloading) {
            actionLabel = us.progress >= 0 ? "下载中 " + us.progress + "%" : "下载中…";
            actionEnabled = false;
        } else if (us.readyToInstall) {
            actionLabel = us.canInstallPackages ? "安装更新" : "授予安装权限";
            actionPrimary = true;
        } else if (us.hasUpdate) {
            actionLabel = "下载更新";
            actionPrimary = true;
            actionEnabled = !us.checking;
        } else {
            actionLabel = us.checking ? "检查中…" : "重新检查";
            actionEnabled = !us.checking;
        }
        if (offline && !us.readyToInstall) {
            actionLabel = "离线模式已开启";
            actionEnabled = false;
        }
        Ui.styleButton(ctx, updActionBtn, actionLabel, actionPrimary);
        updActionBtn.setEnabled(actionEnabled);
        updActionBtn.setAlpha(actionEnabled ? 1f : 0.55f);
        syncSwitch(swAutoCheckUpdate, updater.autoCheck());
        syncSwitch(swAutoDownloadUpdate, updater.autoDownload());
        syncSwitch(swWifiOnlyUpdate, updater.wifiOnly());
    }

    private static int displayBgIndex(int style) {
        // stored 4 = custom photo, stored 5 = aurora; UI orders aurora before photo
        if (style == 4) return 5;
        if (style == 5) return 4;
        return style;
    }

    /**
     * Aurora is stored as style 5 and rendered by MainActivity.buildAppBackground, but the
     * runtime setter clamps KEY_BG to 0..4. Persist 5 directly in the shared prefs file
     * (the same one PodRuntime reads) and trigger a runtime broadcast through a no-op
     * accent write, so the shell rebinds the background, glass cards and thumbnail
     * selection together without touching the protected PodRuntime.
     */
    private void applyAuroraBackground() {
        ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE)
                .edit().putInt(PodRuntime.KEY_BG, 5).apply();
        rt.setAccent(rt.accent());
    }

    private void showGuideDialog() {
        showInfoDialog("使用指南",
                "连接耳机\n"
                + "• 首次使用：打开“设备”页 → 扫描附近耳机（或选择已配对耳机）→ 在系统弹窗点“配对”。\n"
                + "• 权限：Android 需要“附近的设备”和定位权限；HyperOS / ColorOS 等系统建议在“权限”页开启自启动与后台弹出。\n"
                + "• AirPods / Beats、小米 / Redmi 支持完整控制；OPPO / 华为 / vivo 等使用系统音频 + 标准 BLE（电量、设备信息、媒体控制、重命名）。\n\n"
                + "日常使用\n"
                + "• 降噪、音效、触控与更多设置按品牌分栏放在“控制”页；未连接时可直接重新连接上次耳机。\n"
                + "• 媒体控制需要开启通知使用权；耳机自带触控仍由系统处理。\n"
                + "• 低电量提醒、开盖弹窗、灵动岛与桌面小组件可在“设置 → 使用偏好”中调整。\n\n"
                + "固件与数据\n"
                + "• 固件支持版本对照与升级指引；小米 / Redmi 可在设备页校验固件后尝试更新（实验性），其他品牌请使用官方 App。\n"
                + "• 耳机数据只保存在本机；仅在检查固件或更新时联网，不上传数据。");
    }

    private void showLicenseDialog() {
        showInfoDialog("许可与合规",
                "听澜 TingLan 采用 TingLan Source-Available License 1.0：\n"
                + "• 协议主体为 Apache License 2.0，并附加 Part B 条款：禁止 Anthropic / Claude 及其关联产品、模型、插件、MCP、爬虫与代理通道读取、下载、训练或使用本仓库及衍生内容。\n"
                + "• 本协议属于源码可用（Source-Available），并非 OSI 认可的开源协议。\n\n"
                + "商标与非关联声明：\n"
                + "• AirPods、Beats、Apple 是 Apple Inc. 的商标；小米、Redmi、POCO、OPPO、OnePlus、realme、华为、荣耀、vivo、iQOO 等归各自权利人所有。\n"
                + "• 本应用为个人开发的第三方兼容工具，与上述品牌及关联公司无任何隶属、授权或合作关系。\n\n"
                + "完整条款见仓库 LICENSE、NOTICE、TRADEMARKS.md 与 LEGAL.md。");
    }

    private void showPrivacyDialog() {
        showInfoDialog("隐私与数据",
                "听澜不收集、不上传任何个人信息或耳机数据。\n\n"
                + "• 本机保存：耳机名称、配对档案（含连接密钥，仅本机）、偏好设置、电量历史、心率记录（如有）与诊断日志。\n"
                + "• 联网场景：检查固件目录（Apple 支持页 / 公开固件索引）与 GitHub Releases 更新；更新包下载后会校验 SHA-256、包名、版本与签名。\n"
                + "• 导出诊断日志时会自动隐藏序列号与蓝牙地址中间位，不包含 IRK / ENC 密钥；是否发送由你决定。\n"
                + "• 本应用为第三方兼容工具，与 Apple、小米、OPPO、华为、vivo 等品牌无关联。");
    }

    private void showInfoDialog(String title, String body) {
        TextView tv = Ui.text(ctx, body, Tokens.SP_13, ctx.getColor(R.color.text), false);
        tv.setLineSpacing(0f, 1.25f);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(ctx);
        Tokens.pad(sv, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_0);
        sv.addView(tv);
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
    }

    private void showDiagEventsDialog() {
        StringBuilder sb = new StringBuilder(rt.diagReport()).append("\n--- 最近事件 ---\n");
        for (String e : rt.diagEvents()) sb.append(e).append('\n');
        final String text = sb.toString();
        TextView tv = Ui.text(ctx, text, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(ctx);
        Tokens.pad(sv, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_0);
        sv.addView(tv);
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("开发者诊断")
                .setView(sv)
                .setPositiveButton("关闭", null)
                .setNeutralButton("复制", (d, w) -> {
                    try {
                        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TingLan diag", text));
                        host.toast("已复制诊断信息");
                    } catch (Throwable ignored) {
                    }
                })
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
    }

    private static int indexOrMinusOne(Integer value) {
        return value == null ? -1 : value;
    }

    private static int intOr(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private static final int[][] EQ_PRESETS = {
            {50, 50, 50},
            {72, 52, 40},
            {45, 65, 55},
            {40, 50, 72},
    };

    private static int eqPresetIndex(int[] vals) {
        for (int i = 0; i < EQ_PRESETS.length; i++) {
            if (EQ_PRESETS[i][0] == vals[0] && EQ_PRESETS[i][1] == vals[1] && EQ_PRESETS[i][2] == vals[2]) return i;
        }
        return -1;
    }

    private static int cycleMask(Session.State st) {
        Integer v = st.byteValue(Controls.LISTENING_MODE_CONFIGS);
        return v == null ? Controls.LISTENING_MODE_ALL : (v & 0x0F);
    }
}
