package com.podbridge.app.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.Bytes;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Firmware;
import com.podbridge.app.core.HeartRate;
import com.podbridge.app.core.Messages;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Tab 1: connection status, battery, listening mode, toggles, info, history, find. */
public final class DevicePage extends Page {
    private static final Object[][] TOGGLE_COMMON = {
            {"对话感知", "检测到说话时自动降低音量", Controls.CONVERSATION_DETECT_CONFIG},
            {"入耳检测", "摘下耳机自动暂停", Controls.EAR_DETECTION},
            {"个性化音量", null, Controls.ADAPTIVE_VOLUME_CONFIG},
            {"单耳降噪", null, Controls.ONE_BUD_ANC_MODE},
            {"音量滑动", "在耳机柄上滑动调节音量", Controls.VOLUME_SWIPE_MODE},
    };
    private static final Object[][] TOGGLE_MORE = {
            {"睡眠检测", null, Controls.SLEEP_DETECTION_CONFIG},
            {"入盒提示音", null, Controls.IN_CASE_TONE_CONFIG},
            {"助听增强", null, Controls.HEARING_ASSIST_CONFIG},
            {"高增益滑动", "在耳机柄上滑动调节增益", Controls.HPS_GAIN_SWIPE},
            {"Siri 多音调", "Siri 提示音使用多音调", Controls.SIRI_MULTITONE_CONFIG},
            {"动态结束充电", null, Controls.DYNAMIC_END_OF_CHARGE},
            {"语音唤醒", null, Controls.VOICE_TRIGGER},
    };
    /** Hearing-protection toggle is rendered inside the unified 听力保护 card together with its cap slider. */
    private static final Object[] PPE_TOGGLE_DEF = {"听力保护", "防止突发大音量（AirPods Pro 3）", Controls.PPE_TOGGLE_CONFIG};

    private static final String[] INFO_LABELS = {"名称", "型号", "制造商", "序列号", "固件版本", "待更新固件", "硬件版本", "更新器", "左耳序列号", "右耳序列号", "版本"};

    private static final String[] HR_ZONE_LABELS = {
            "低于目标 <50%", "恢复 50–59%", "耐力 60–69%", "节奏 70–79%", "阈值 80–89%", "峰值 ≥90%",
    };
    private static final String[] HR_ZONE_SHORT = {"低于目标", "恢复", "耐力", "节奏", "阈值", "峰值"};
    private static final int[] HR_ZONE_COLORS = {
            0xFF8E8E93, 0xFF34C759, 0xFF32ADE6, 0xFFFFCC00, 0xFFFF9500, 0xFFFF3B30,
    };

    // retained widgets (reassigned on rebuild)
    private TextView statusMsg, statusSub, statusBtn, statusBtn2, statusError;
    private TextView nameView, subView, earView;
    private final TextView[] batteryVal = new TextView[3];
    private final TextView[] batteryHint = new TextView[3];
    private final BatteryIconView[] batteryIcons = new BatteryIconView[3];
    private SegmentedControl modeSeg;
    private Ui.Slider strengthSlider;
    private AppleSwitch allowOffSwitch;
    private final Map<Integer, AppleSwitch> toggleSwitches = new LinkedHashMap<>();
    private Ui.Slider hpLevelSlider;
    private AppleSwitch headGestureSwitch;
    private TextView headGestureStatus;
    private SparkView sparkView;
    private TextView historySub;
    private float[] historyValues;
    private boolean findActive;
    private boolean findAfterPermission;
    private View findCardView;
    private TextView findLabel;
    private SignalBarsView signalBars;
    private TextView mediaInfo;
    private AppleSwitch earAutoSwitch;
    private AppleSwitch hrSwitch;
    private TextView hrUnsupported, hrStatusView, hrRetryBtn, hrBpmView, hrZoneView, hrGraphSub, hrDurationView;
    private TextView hrHistoryView, hrExportBtn, hrHealthBtn;
    private TextView hrBleDeviceView, hrBlePickBtn, hrBleClearBtn;
    private LinearLayout hrLiveBox;
    private SparkView hrSpark;
    private float[] hrSparkValues;
    private Ui.Slider hrMaxSlider;
    private final TextView[] hrStatVal = new TextView[3];
    private final TextView[] hrZoneCount = new TextView[6];
    private final View[] hrZoneFill = new View[6];
    private final View[] hrZoneRest = new View[6];

    // Xiaomi / Redmi / POCO page
    private TextView xmStatus, xmName, xmSub, xmEar, xmError, xmFindBtn;
    private final TextView[] xmBatVal = new TextView[3];
    private final TextView[] xmBatHint = new TextView[3];
    private final BatteryIconView[] xmBatIcons = new BatteryIconView[3];
    private SegmentedControl xmNoiseSeg;
    private SegmentedControl xmNoiseLevelSeg;
    private Ui.Choices xmEqChoice;
    private final Map<Integer, AppleSwitch> xmAdvSwitches = new LinkedHashMap<>();
    private final TextView[] xmTouchLeft = new TextView[4];
    private final TextView[] xmTouchRight = new TextView[4];
    private Ui.Choices xmSceneChoice, xmSpatialChoice, xmImmersionChoice, xmCallAnswerChoice;
    private Ui.Slider xmPromptVolSlider;
    private TextView xmFitStatus, xmFitLeft, xmFitRight, xmFitBtn;
    private final TextView[][] xmCycleChips = new TextView[2][3];
    private AppleSwitch xmSpatialAudioSwitch, xmHeadTrackingSwitch, xmPersonalSpatialSwitch;
    private Ui.Choices xmSpatialPrefChoice, xmSwimChoice, xmDialogueChoice;
    private Ui.Slider[] xmEqBandSliders;
    private final Ui.Slider[] xmCaseSoundSliders = new Ui.Slider[3];
    private static final int XM_EQ_PENDING_APPLY = 1;
    private static final int XM_EQ_PENDING_RESET = 2;
    private static final long XM_EQ_PENDING_TIMEOUT_MS = 15000;
    private static final String XM_EQ_HINT_IDLE = "调节后点击“应用”，系统会写入并读回确认。";
    private static final String XM_EQ_HINT_DIRTY = "有未应用的调整";
    private static final String XM_EQ_HINT_APPLYING = "正在写入并等待设备读回…";
    private static final String XM_EQ_HINT_RESETTING = "正在重置并等待设备读回…";
    private static final String XM_EQ_HINT_TIMEOUT = "写入超时，已恢复为设备值";
    private String xmEqDeviceKey;
    private int[] xmEqDraft;
    private boolean xmEqDirty;
    private boolean xmEqPending;
    private int xmEqPendingKind;
    private String xmEqPendingFromSig;
    private String xmEqPendingTargetSig;
    private PodRuntime.XiaomiState xmEqPendingSnap;
    private long xmEqPendingUpdatedAt;
    private long xmEqPendingAt;
    private String xmEqErrorAtApply = "";
    private String xmEqStateSig = "";
    private TextView xmEqApplyBtn, xmEqResetBtn, xmEqHintView;

    /** Expansion state for collapsible cards (survives page rebuilds). */
    private final Map<String, Boolean> foldState = new LinkedHashMap<>();
    /** Internal per-brand category tab inside the device page (0 = control, …). */
    private int deviceTab = 0;
    private SegmentedControl deviceSeg;
    private String lastDeviceContext = "";

    // OPPO / HUAWEI / vivo / generic third-party page
    private TextView tpStatus, tpName, tpSub, tpBattery, tpBatteryHint, tpError, tpRenameBtn, tpRefreshBtn, tpGuide, tpInfo;
    private BatteryIconView tpBatteryIcon;

    // Firmware update card (AirPods or Xiaomi, one per page build)
    private boolean fwIsXiaomi;
    private TextView fwStatus, fwDetail, fwMsg, fwButton, fwDetailsBtn, fwGuideBtn, fwOpenAppBtn;

    public DevicePage(Host host) {
        super(host);
    }

    @Override
    public void onPermissionResult() {
        if (!findAfterPermission) return;
        findAfterPermission = false;
        if (rt.connection() == PodRuntime.Connection.CONNECTED
                && !rt.xiaomiMode() && !rt.thirdPartyMode()
                && scanPermOk() && !rt.isFinding()) {
            rt.setFinding(true);
        }
    }

    private boolean scanPermOk() {
        return ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Jump to a brand tab from another page (Home / Settings quick links). */
    public void setDeviceTab(int index) {
        if (index < 0) index = 0;
        final int targetTab = index;
        deviceTab = targetTab;
        themeChanged();
        container.setAlpha(0f);
        container.setTranslationY(Ui.dp(ctx, 10));
        container.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        scroll.post(() -> {
            try {
                if (targetTab == 0 && rt.isFinding() && !rt.xiaomiMode() && !rt.thirdPartyMode() && findCardView != null) {
                    scroll.smoothScrollTo(0, Math.max(0, findCardView.getTop() - Ui.dp(ctx, 56)));
                } else {
                    scroll.scrollTo(0, 0);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        if (conn != PodRuntime.Connection.CONNECTED) {
            String mode = rt.thirdPartyMode() ? "T" : rt.xiaomiMode() ? "X" : "A";
            return "D|" + conn.ordinal() + '|' + mode + '|' + (rt.hasSavedDevice() ? 's' : '-')
                    + '|' + connectingName() + '|' + (rt.address() == null ? "" : rt.address());
        }
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            return "T" + deviceTab + "|" + conn.ordinal() + '|' + ts.brandKey + '|' + (ts.battery >= 0 ? 'b' : '-')
                    + '|' + ts.name + '\u0001' + ts.model + '\u0001' + ts.manufacturer + '\u0001'
                    + ts.firmware + '\u0001' + ts.serial + '\u0001' + ts.softwareRevision + '\u0001'
                    + ts.systemId + '\u0001' + ts.pnpId + '|' + (rt.heartRateEnabled() || rt.hasGenericBleHeartRate() ? 'h' : '-')
                    + '|' + (hasNotificationAccess() ? 'n' : '-')
                    + '|' + (recentHistoryValues().size() >= 2 ? 'h' : '-');
        }
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            StringBuilder x = new StringBuilder("X").append(deviceTab).append("|");
            x.append(conn.ordinal());
            x.append('|').append(xs.hasBattery() ? 'b' : '-');
            x.append('|').append(xs.noiseMode >= 0 && conn == PodRuntime.Connection.CONNECTED ? xs.noiseMode : '-');
            x.append('|').append(xs.noiseMode > 0 && xs.noiseLevel >= 0 && conn == PodRuntime.Connection.CONNECTED ? 'l' : '-');
            x.append('|').append(xs.eqPreset >= 0 && conn == PodRuntime.Connection.CONNECTED ? 'e' : '-');
            x.append('|').append(xs.inEarRaw >= 0 ? 'i' : '-');
            if (conn == PodRuntime.Connection.CONNECTED) {
                int mask = 0;
                int[] ids = {XiaomiProtocol.CONFIG_AUTO_ANSWER, XiaomiProtocol.CONFIG_DUAL_CONNECTION,
                        XiaomiProtocol.CONFIG_LOW_LATENCY, XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME,
                        XiaomiProtocol.CONFIG_AUTO_ANC, XiaomiProtocol.CONFIG_VIRTUAL_SURROUND,
                        XiaomiProtocol.CONFIG_ADAPTIVE_SOUND, XiaomiProtocol.CONFIG_PROMPT_SOUNDS,
                        XiaomiProtocol.CONFIG_PERSONALIZED_NOISE, XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION,
                        XiaomiProtocol.CONFIG_SMART_NOISE, XiaomiProtocol.CONFIG_ASSISTANT_WAKE};
                for (int i = 0; i < ids.length; i++) {
                    if (xiaomiBoolValue(xs, ids[i]) >= 0) mask |= (1 << i);
                }
                x.append('|').append(mask);
                x.append('|').append(xs.hasTouch() ? 't' : '-');
                PodRuntime.XiaomiAdvanced adv = xs.adv;
                x.append('|').append(adv.sceneMode >= 0 ? adv.sceneMode : '-');
                x.append('|').append(adv.spatialMode >= 0 ? adv.spatialMode : '-');
                x.append('|').append(adv.immersion >= 0 ? adv.immersion : '-');
                x.append('|').append(adv.callAnswer >= 0 ? adv.callAnswer : '-');
                x.append('|').append(adv.promptVolume >= 0 && adv.promptVolumeMin >= 0 && adv.promptVolumeMax >= adv.promptVolumeMin ? 'v' : '-');
                x.append('|').append(adv.fitSupport == 1 ? 'F' : '-');
                x.append('|').append(adv.fitRunning ? 'r' : '-');
                x.append('|').append(adv.fitLeft).append(':').append(adv.fitRight);
                x.append('|').append(adv.cycleLeft).append(':').append(adv.cycleRight);
                x.append('|').append(adv.spatialAudioRaw >= 0 ? adv.spatialAudioRaw : '-');
                x.append('|').append(adv.personalSpatialReady).append(':').append(adv.personalSpatialOn);
                x.append('|').append(adv.swimLength);
                x.append('|').append(adv.dialogueDuration >= 0 ? adv.dialogueDuration : '-');
                int caseMask = (adv.caseVolumes[0] >= 0 ? 1 : 0) | (adv.caseVolumes[1] >= 0 ? 2 : 0) | (adv.caseVolumes[2] >= 0 ? 4 : 0);
                x.append('|').append(caseMask);
                x.append('|').append(xs.customEq == null ? '-' : xs.customEq.bandCount + "x" + xs.customEq.maxDb);
                x.append('|').append(hasNotificationAccess() ? 'n' : '-');
                x.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
            }
            return x.toString();
        }
        StringBuilder k = new StringBuilder("A").append(deviceTab).append('|');
        k.append(conn.ordinal());
        k.append('|').append(rt.hasGenericBleHeartRate() ? 'b' : '-');
        if (conn != PodRuntime.Connection.CONNECTED) {
            k.append('|').append(rt.isFinding() ? 'f' : '-');
            k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
            return k.toString();
        }
        k.append('|').append(st.batterySingle != null ? "S" : st.hasBattery() ? "B" : "-");
        k.append('|').append(st.hasEar ? "E" : "-");
        boolean mode = hasListeningMode(st);
        k.append('|').append(mode ? 'M' : '-');
        if (mode) {
            k.append(st.byteValue(Controls.AUTO_ANC_STRENGTH) != null ? 'a' : '-');
            k.append(st.toggle(Controls.ALLOW_OFF_OPTION) != null ? 'o' : '-');
        }
        k.append('|');
        for (Object[] t : TOGGLE_COMMON) {
            int id = (Integer) t[2];
            if (st.toggle(id) != null) k.append(id).append(',');
        }
        for (Object[] t : TOGGLE_MORE) {
            int id = (Integer) t[2];
            if (st.toggle(id) != null) k.append(id).append(',');
        }
        int ppeToggleId = (Integer) PPE_TOGGLE_DEF[2];
        if (st.toggle(ppeToggleId) != null) k.append(ppeToggleId).append(',');
        k.append('|').append(st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) != null ? 'p' : '-');
        k.append('|').append(hasHeadGestures(st) ? 'g' : '-');
        k.append('|');
        if (st.infoFields != null && st.infoFields.size() > 2) k.append(String.join("\u0001", st.infoFields));
        k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
        k.append('|').append(rt.isFinding() ? 'f' : '-');
        k.append('|');
        for (Messages.ConnectedDevice d : st.connectedDevices) k.append(Bytes.hex(d.mac)).append(',');
        k.append('|').append(st.audioSourceMac != null ? Bytes.hex(st.audioSourceMac) : "-").append(':').append(st.audioSourceStatus);
        k.append('|').append(hasNotificationAccess() ? 'n' : '-');
        return k.toString();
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
        String addr = rt.address();
        return addr == null || addr.isEmpty() ? "" : addr;
    }

    /** Battery history for the current device only (legacy entries belong to AirPods). */
    private List<Float> recentHistoryValues() {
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


    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        statusMsg = null;
        statusSub = null;
        statusBtn = null;
        statusBtn2 = null;
        statusError = null;
        nameView = null;
        subView = null;
        earView = null;
        for (int i = 0; i < 3; i++) {
            batteryVal[i] = null;
            batteryHint[i] = null;
            batteryIcons[i] = null;
        }
        modeSeg = null;
        strengthSlider = null;
        allowOffSwitch = null;
        toggleSwitches.clear();
        hpLevelSlider = null;
        headGestureSwitch = null;
        headGestureStatus = null;
        sparkView = null;
        historySub = null;
        historyValues = null;
        findActive = false;
        findCardView = null;
        findLabel = null;
        signalBars = null;
        mediaInfo = null;
        earAutoSwitch = null;
        hrSwitch = null;
        hrUnsupported = null;
        hrStatusView = null;
        hrRetryBtn = null;
        hrHistoryView = null;
        hrExportBtn = null;
        hrHealthBtn = null;
        hrBleDeviceView = null;
        hrBlePickBtn = null;
        hrBleClearBtn = null;
        hrBpmView = null;
        hrZoneView = null;
        hrGraphSub = null;
        hrDurationView = null;
        hrLiveBox = null;
        hrSpark = null;
        hrSparkValues = null;
        hrMaxSlider = null;
        Arrays.fill(hrStatVal, null);
        Arrays.fill(hrZoneCount, null);
        Arrays.fill(hrZoneFill, null);
        Arrays.fill(hrZoneRest, null);
        xmStatus = xmName = xmSub = xmEar = xmError = xmFindBtn = null;
        for (int i = 0; i < 3; i++) {
            xmBatVal[i] = null;
            xmBatHint[i] = null;
            xmBatIcons[i] = null;
        }
        xmNoiseSeg = null;
        xmNoiseLevelSeg = null;
        xmEqChoice = null;
        xmAdvSwitches.clear();
        Arrays.fill(xmTouchLeft, null);
        Arrays.fill(xmTouchRight, null);
        xmSceneChoice = xmSpatialChoice = xmImmersionChoice = xmCallAnswerChoice = null;
        xmPromptVolSlider = null;
        xmFitStatus = xmFitLeft = xmFitRight = xmFitBtn = null;
        for (TextView[] row : xmCycleChips) Arrays.fill(row, null);
        xmSpatialAudioSwitch = xmHeadTrackingSwitch = xmPersonalSpatialSwitch = null;
        xmSpatialPrefChoice = xmSwimChoice = xmDialogueChoice = null;
        xmEqBandSliders = null;
        xmEqApplyBtn = xmEqResetBtn = xmEqHintView = null;
        Arrays.fill(xmCaseSoundSliders, null);
        if (rt.xiaomiMode() && rt.connection() == PodRuntime.Connection.CONNECTED) {
            PodRuntime.XiaomiState xsEq = rt.xiaomi();
            String eqKey = xiaomiEqDeviceKey(xsEq);
            if (xsEq == null || xsEq.customEq == null || !eqKey.equals(xmEqDeviceKey)) resetXmEqState();
        } else {
            resetXmEqState();
        }
        tpStatus = tpName = tpSub = tpBattery = tpBatteryHint = tpError = tpRenameBtn = tpRefreshBtn = tpGuide = tpInfo = null;
        tpBatteryIcon = null;
        fwStatus = fwDetail = fwMsg = fwButton = fwDetailsBtn = fwGuideBtn = fwOpenAppBtn = null;
        deviceSeg = null;

        String ctxMode = rt.thirdPartyMode() ? "T" : rt.xiaomiMode() ? "X" : "A";
        if (!ctxMode.equals(lastDeviceContext)) {
            lastDeviceContext = ctxMode;
            deviceTab = 0;
        }
        addLargeTitle("控制");

        // One unified onboarding / connecting experience for every brand.
        if (conn != PodRuntime.Connection.CONNECTED) {
            rebuildDisconnected(conn);
            return;
        }

        if (rt.thirdPartyMode()) {
            rebuildThirdParty(conn);
            return;
        }
        if (rt.xiaomiMode()) {
            rebuildXiaomi(conn);
            return;
        }

        // hero device card (name, quick actions, battery, ear) — always visible for context
        LinearLayout dev = Ui.column(ctx);
        LinearLayout nameRow = Ui.row(ctx);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nameCol = Ui.column(ctx);
        nameView = Ui.text(ctx, st.name(), 22, ctx.getColor(R.color.text), true);
        nameCol.addView(nameView);
        String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null);
        subView = Ui.text(ctx, subline, 13, ctx.getColor(R.color.sub), false);
        subView.setLineSpacing(0f, 1.15f);
        if (subline.isEmpty()) subView.setVisibility(View.GONE);
        nameCol.addView(subView);
        nameRow.addView(nameCol, Ui.weight());
        TextView rename = Ui.button(ctx, "重命名", false);
        rename.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 6));
        Ui.clickable(rename, () -> host.showRenameDialog(rt.state().name()));
        LinearLayout.LayoutParams rlp = Ui.wrap();
        rlp.setMarginStart(Ui.dp(ctx, 8));
        nameRow.addView(rename, rlp);
        dev.addView(nameRow);
        dev.addView(Ui.divider(ctx));
        if (st.batterySingle != null) {
            LinearLayout batRow = Ui.row(ctx);
            batRow.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 6));
            batRow.addView(batteryCol(0, "电量"));
            dev.addView(batRow);
        } else if (st.hasBattery()) {
            LinearLayout batRow = Ui.row(ctx);
            batRow.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 6));
            batRow.addView(batteryCol(0, "左耳"));
            batRow.addView(batteryCol(1, "右耳"));
            batRow.addView(batteryCol(2, "充电盒"));
            dev.addView(batRow);
        } else {
            dev.addView(Ui.text(ctx, "暂无电量数据", 14, ctx.getColor(R.color.sub), false));
        }
        if (st.hasEar) {
            dev.addView(Ui.divider(ctx));
            LinearLayout er = Ui.row(ctx);
            er.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 4));
            er.addView(Ui.text(ctx, "入耳状态", 15, ctx.getColor(R.color.sub), false), Ui.weight());
            earView = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), false);
            er.addView(earView);
            dev.addView(er);
        }
        addCard(null, dev);
        addDeviceTabs(new String[]{"控制", "健康", "信息"});

        if (deviceTab == 0) {
            // 1) listening mode — the most frequent control
            if (hasListeningMode(st)) {
                LinearLayout mc = Ui.column(ctx);
                Controls.ListeningMode[] modes = Controls.ListeningMode.values();
                String[] labels = new String[modes.length];
                for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
                modeSeg = new SegmentedControl(ctx, labels, selectedModeIndex(st), i -> rt.setListeningMode(modes[i].value));
                LinearLayout.LayoutParams segLp = Ui.matchWrap();
                segLp.topMargin = Ui.dp(ctx, 6);
                mc.addView(modeSeg, segLp);
                if (st.byteValue(Controls.AUTO_ANC_STRENGTH) != null) {
                    strengthSlider = Ui.slider(ctx, "自适应强度", 0, 100, st.byteValue(Controls.AUTO_ANC_STRENGTH), v -> rt.apply(Controls.AUTO_ANC_STRENGTH, v));
                    mc.addView(strengthSlider.view);
                }
                if (st.toggle(Controls.ALLOW_OFF_OPTION) != null) {
                    mc.addView(Ui.divider(ctx));
                    View row = Ui.switchItem(ctx, "允许完全关闭", "长按切换时可选择“关闭”", st.toggle(Controls.ALLOW_OFF_OPTION),
                            on -> { if (!binding) rt.toggle(Controls.ALLOW_OFF_OPTION, on); });
                    allowOffSwitch = lastSwitch(row);
                    mc.addView(row);
                }
                addCard("降噪模式", mc);
            }

            // 2) find my earbuds — promoted above the switch lists
            LinearLayout fc = Ui.column(ctx);
            if (rt.isFinding()) {
                findActive = true;
                LinearLayout sr = Ui.row(ctx);
                sr.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6));
                LinearLayout left = Ui.column(ctx);
                left.addView(Ui.text(ctx, "信号强度", 16, ctx.getColor(R.color.text), false));
                findLabel = Ui.text(ctx, "", 13, ctx.getColor(R.color.sub), false);
                left.addView(findLabel);
                sr.addView(left, Ui.weight());
                signalBars = new SignalBarsView(ctx);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 26));
                blp.setMarginEnd(Ui.dp(ctx, 12));
                sr.addView(signalBars, blp);
                TextView stop = Ui.button(ctx, "停止", false);
                Ui.clickable(stop, () -> rt.setFinding(false));
                sr.addView(stop);
                fc.addView(sr);
            } else {
                Ui.Row idle = Ui.itemRow(ctx, "信号探测", "用 BLE 信号强弱判断耳机远近（开盖或取出时更容易发现）", "开始", false, null);
                Runnable startFind = () -> {
                    if (!scanPermOk()) {
                        findAfterPermission = true;
                        host.requestCorePermissions();
                    } else {
                        rt.setFinding(true);
                    }
                };
                Ui.clickable(idle.button, startFind);
                Ui.clickable(idle.view, startFind);
                fc.addView(idle.view);
            }
            findCardView = addCard("查找耳机", fc);

            // 3) media transport
            addMediaControlCard();

            // 4) frequently used device switches
            LinearLayout toggleCol = Ui.column(ctx);
            for (Object[] t : TOGGLE_COMMON) {
                final int id = (Integer) t[2];
                Boolean val = st.toggle(id);
                if (val == null) continue;
                View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                    if (!binding) rt.toggle(id, on);
                });
                toggleSwitches.put(id, lastSwitch(row));
                addSeparated(toggleCol, row);
            }
            if (toggleCol.getChildCount() > 0) addCard("常用功能", toggleCol);

            // 5) hearing protection — toggle and cap slider share one card
            LinearLayout hp = Ui.column(ctx);
            final int ppeId = (Integer) PPE_TOGGLE_DEF[2];
            Boolean ppeVal = st.toggle(ppeId);
            if (ppeVal != null) {
                View row = Ui.switchItem(ctx, (String) PPE_TOGGLE_DEF[0], (String) PPE_TOGGLE_DEF[1], ppeVal, on -> {
                    if (!binding) rt.toggle(ppeId, on);
                });
                toggleSwitches.put(ppeId, lastSwitch(row));
                hp.addView(row);
            }
            if (st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) != null) {
                if (hp.getChildCount() > 0) hp.addView(Ui.divider(ctx));
                hpLevelSlider = Ui.slider(ctx, "保护等级上限", 0, 100, st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG), v -> rt.apply(Controls.PPE_CAP_LEVEL_CONFIG, v));
                hp.addView(hpLevelSlider.view);
            }
            if (hp.getChildCount() > 0) addCard("听力保护", hp);

            // 6) lower-frequency switches stay in the view tree but start collapsed
            LinearLayout moreCol = Ui.column(ctx);
            for (Object[] t : TOGGLE_MORE) {
                final int id = (Integer) t[2];
                Boolean val = st.toggle(id);
                if (val == null) continue;
                View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                    if (!binding) rt.toggle(id, on);
                });
                toggleSwitches.put(id, lastSwitch(row));
                addSeparated(moreCol, row);
            }
            if (moreCol.getChildCount() > 0) addCollapsibleCard("更多功能", moreCol, "apple_more", false, foldState);

            // 7) head gestures
            if (hasHeadGestures(st)) {
                LinearLayout gc = Ui.column(ctx);
                View row = Ui.switchItem(ctx, "点头 / 摇头控制来电", "来电时点头两下接听，摇头两下挂断（需通话权限）", rt.headGestures(), on -> {
                    if (!binding) rt.setHeadGestures(on);
                });
                headGestureSwitch = lastSwitch(row);
                gc.addView(row);
                headGestureStatus = Ui.text(ctx, "", 13, ctx.getColor(R.color.sub), false);
                headGestureStatus.setVisibility(View.GONE);
                gc.addView(headGestureStatus);
                addCard("头部手势", gc);
            }
        } else if (deviceTab == 1) {
            buildHeartRateCard(st);
        } else {
            buildFirmwareCard(false);

            if (!st.connectedDevices.isEmpty() || st.audioSourceMac != null) {
                LinearLayout mc = Ui.column(ctx);
                boolean any = false;
                for (Messages.ConnectedDevice d : st.connectedDevices) {
                    addSeparated(mc, Ui.kv(ctx, "已连接设备", Bytes.macToString(d.mac)));
                    any = true;
                }
                if (st.audioSourceMac != null) {
                    addSeparated(mc, Ui.kv(ctx, "当前音频源", Bytes.macToString(st.audioSourceMac)));
                    addSeparated(mc, Ui.kv(ctx, "音频状态", audioStatusLabel(st.audioSourceStatus)));
                    any = true;
                }
                if (any) addCard("多设备与音频源", mc);
            }

            if (st.infoFields != null && st.infoFields.size() > 2) {
                LinearLayout ic = Ui.column(ctx);
                boolean any = false;
                for (int i = 0; i < INFO_LABELS.length && i < st.infoFields.size(); i++) {
                    String v = st.infoFields.get(i);
                    if (v == null || v.isEmpty()) continue;
                    addSeparated(ic, Ui.kv(ctx, INFO_LABELS[i], v));
                    any = true;
                }
                if (any) addCard("设备信息", ic);
            }

            addBatteryHistoryCard();
        }
    }

    /** Shared media transport card: works on every brand through the system MediaSession. */
    private void addMediaControlCard() {
        boolean access = hasNotificationAccess();
        LinearLayout mc = Ui.column(ctx);
        if (access) {
            mediaInfo = Ui.text(ctx, "控制手机当前播放的媒体", 15, ctx.getColor(R.color.text), true);
            mediaInfo.setLineSpacing(0f, 1.15f);
            mediaInfo.setSingleLine(true);
            mediaInfo.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams milp = Ui.matchWrap();
            milp.bottomMargin = Ui.dp(ctx, 4);
            mc.addView(mediaInfo, milp);
        }
        TextView note = Ui.text(ctx, access
                        ? "通过系统媒体会话控制播放；耳机自带触控仍由系统处理。"
                        : "开启通知使用权后，可直接在应用内控制手机媒体播放。",
                12, ctx.getColor(R.color.text3), false);
        note.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.bottomMargin = Ui.dp(ctx, 6);
        mc.addView(note, nlp);
        if (!access) {
            TextView grant = Ui.button(ctx, "去开启通知使用权", false);
            Ui.clickable(grant, () -> host.openPage("notification", 0));
            LinearLayout.LayoutParams glp = Ui.wrap();
            mc.addView(grant, glp);
            addCard("媒体控制", mc);
            return;
        }
        LinearLayout mr = Ui.row(ctx);
        TextView prev = Ui.button(ctx, "上一首", false);
        prev.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8));
        Ui.clickable(prev, () -> { if (access) rt.mediaPrevious(); else host.openPage("notification", 0); });
        mr.addView(prev, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView play = Ui.button(ctx, "播放 / 暂停", true);
        play.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8));
        Ui.clickable(play, () -> { if (access) rt.mediaPlayPause(); else host.openPage("notification", 0); });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f);
        plp.setMarginStart(Ui.dp(ctx, 6));
        plp.setMarginEnd(Ui.dp(ctx, 6));
        mr.addView(play, plp);
        TextView next = Ui.button(ctx, "下一首", false);
        next.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8));
        Ui.clickable(next, () -> { if (access) rt.mediaNext(); else host.openPage("notification", 0); });
        mr.addView(next, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mc.addView(mr);
        addCard("媒体控制", mc);
    }

    /** Refreshes the now-playing line on bind only (never polls). */
    private void bindMediaInfo() {
        if (mediaInfo == null) return;
        String np = rt.mediaNowPlaying();
        syncText(mediaInfo, np == null || np.isEmpty() ? "控制手机当前播放的媒体" : np);
    }

    /** Shared battery history card shown on every brand's info tab once two samples exist. */
    private void addBatteryHistoryCard() {
        if (recentHistoryValues().size() < 2) return;
        LinearLayout hc = Ui.column(ctx);
        sparkView = new SparkView(ctx);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 68));
        splp.topMargin = Ui.dp(ctx, 4);
        hc.addView(sparkView, splp);
        historySub = Ui.text(ctx, "", 13, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams hslp = Ui.matchWrap();
        hslp.topMargin = Ui.dp(ctx, 4);
        hc.addView(historySub, hslp);
        addCard("电量历史（近 6 小时）", hc);
    }

    private void bindBatteryHistory() {
        List<Float> recent = recentHistoryValues();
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

    /** Unified empty / connecting state shared by AirPods, Xiaomi and third-party earbuds. */
    private void rebuildDisconnected(PodRuntime.Connection conn) {
        LinearLayout col = Ui.column(ctx);
        if (conn == PodRuntime.Connection.CONNECTING) {
            statusMsg = Ui.text(ctx, "正在连接…", 22, ctx.getColor(R.color.text), true);
            col.addView(statusMsg);
            String name = connectingName();
            String addr = connectingAddress();
            statusSub = Ui.text(ctx, join(" · ", name, addr.isEmpty() ? null : addr), 14, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(statusSub, slp);
            TextView hint = Ui.text(ctx, "请保持耳机开盖并靠近手机，连接完成后会自动进入控制页。", 13, ctx.getColor(R.color.text3), false);
            hint.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 10);
            col.addView(hint, hlp);
            statusBtn = Ui.button(ctx, "取消连接", false);
            Ui.clickable(statusBtn, () -> rt.disconnect());
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 12);
            col.addView(statusBtn, lp);
            addCard(null, col);
            return;
        }

        statusMsg = Ui.text(ctx, "尚未连接耳机", 22, ctx.getColor(R.color.text), true);
        col.addView(statusMsg);
        statusSub = Ui.text(ctx, rt.hasSavedDevice()
                        ? "上次使用的耳机还没有连上。可以重新连接，或前往设备页选择其他耳机。"
                        : "在首页或设备页选择耳机后，这里会按品牌显示降噪、音效、触控与设备信息。",
                14, ctx.getColor(R.color.sub), false);
        statusSub.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 4);
        col.addView(statusSub, slp);

        statusError = Ui.text(ctx, "", 13, ctx.getColor(R.color.warn), false);
        statusError.setLineSpacing(0f, 1.2f);
        statusError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(ctx, 8);
        col.addView(statusError, elp);

        LinearLayout btnRow = Ui.row(ctx);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Ui.dp(ctx, 14);
        statusBtn = Ui.button(ctx, "去设备页", true);
        Ui.clickable(statusBtn, () -> host.switchTab(2));
        btnRow.addView(statusBtn);
        if (rt.hasSavedDevice()) {
            statusBtn2 = Ui.button(ctx, "重新连接上次耳机", false);
            Ui.clickable(statusBtn2, () -> {
                if (rt.connection() == PodRuntime.Connection.DISCONNECTED) rt.reconnectSaved();
            });
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginStart(Ui.dp(ctx, 8));
            btnRow.addView(statusBtn2, blp);
        }
        col.addView(btnRow, brlp);
        addCard(null, col);
    }

    private void bindDisconnected(PodRuntime.Connection conn) {
        if (conn == PodRuntime.Connection.CONNECTING) {
            syncText(statusMsg, "正在连接…");
            syncText(statusSub, join(" · ", connectingName(), connectingAddress().isEmpty() ? null : connectingAddress()));
            Ui.styleButton(ctx, statusBtn, "取消连接", false);
            if (statusError != null) statusError.setVisibility(View.GONE);
            return;
        }
        syncText(statusMsg, "尚未连接耳机");
        Ui.styleButton(ctx, statusBtn, "去设备页", true);
        if (statusBtn2 != null) Ui.styleButton(ctx, statusBtn2, "重新连接上次耳机", false);
        if (statusError != null) {
            String err = rt.error() == null ? "" : rt.error();
            syncText(statusError, err);
            statusError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void addDeviceTabs(String[] labels) {
        if (deviceTab < 0 || deviceTab >= labels.length) deviceTab = 0;
        deviceSeg = new SegmentedControl(ctx, labels, deviceTab, i -> {
            if (i == deviceTab) return;
            deviceTab = i;
            themeChanged();
            container.setAlpha(0f);
            container.setTranslationY(Ui.dp(ctx, 10));
            container.animate().alpha(1f).translationY(0f).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            scroll.post(() -> {
                try {
                    scroll.scrollTo(0, 0);
                } catch (Throwable ignored) {
                }
            });
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), Ui.dp(ctx, 2), Ui.dp(ctx, 16), Ui.dp(ctx, 8));
        container.addView(deviceSeg, lp);
    }

    private void buildHeartRateCard(Session.State st) {
        LinearLayout col = Ui.column(ctx);
        boolean genericBle = rt.hasGenericBleHeartRate();
        boolean bleHr = PodRuntime.heartRateBleDevice(st) || genericBle;
        View row = Ui.switchItem(ctx, "启用实时心率",
                genericBle ? "BLE 心率设备广播（0x180D）· 本地显示不上传"
                        : bleHr ? "Powerbeats Pro 2 BLE 心率广播 · 本地显示不上传" : "AirPods Pro 3 光学心率 · 本地显示不上传",
                rt.heartRateEnabled(), on -> {
            if (!binding) rt.setHeartRateEnabled(on);
        });
        hrSwitch = lastSwitch(row);
        col.addView(row);

        hrUnsupported = Ui.text(ctx, "当前耳机型号不支持心率监测，需要 AirPods Pro 3、Powerbeats Pro 2，或选择通用 BLE 心率设备。", 13, ctx.getColor(R.color.warn), false);
        hrUnsupported.setVisibility(View.GONE);
        LinearLayout.LayoutParams ulp = Ui.matchWrap();
        ulp.topMargin = Ui.dp(ctx, 6);
        col.addView(hrUnsupported, ulp);

        String nm = rt.genericBleHeartRateName();
        String ad = rt.genericBleHeartRateAddress();
        String genericLabel = genericBle ? ((nm == null || nm.isEmpty()) ? ad : nm + " (" + ad + ")") : null;
        TextView hint = Ui.text(ctx, genericBle
                ? "当前使用所选 BLE 心率设备：" + genericLabel + "。请保持设备开机并处于心率广播状态（标准 Heart Rate Service 0x180D/0x2A37）；数据仅供运动参考，不能用于医疗诊断。"
                : bleHr
                ? "需佩戴双耳并在 Beats / 耳机上开启心率共享（双击并长按 b 键直到提示音），读取标准 BLE 心率服务 0x180D；数据仅供运动参考，不能用于医疗诊断。"
                : "需保持至少一只耳机佩戴，开始后需数秒校准；心率数据仅供运动参考，不能用于医疗诊断。", 12, ctx.getColor(R.color.text3), false);
        hint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Ui.dp(ctx, 6);
        col.addView(hint, hlp);

        LinearLayout brow = Ui.row(ctx);
        brow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Ui.dp(ctx, 8);
        hrBleDeviceView = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
        hrBleDeviceView.setLineSpacing(0f, 1.15f);
        brow.addView(hrBleDeviceView, Ui.weight());
        hrBleClearBtn = Ui.button(ctx, "清除", false);
        Ui.clickable(hrBleClearBtn, () -> { if (!binding) rt.clearGenericBleHeartRateDevice(); });
        LinearLayout.LayoutParams cblp = Ui.wrap();
        cblp.setMarginEnd(Ui.dp(ctx, 6));
        brow.addView(hrBleClearBtn, cblp);
        hrBlePickBtn = Ui.button(ctx, "选择", false);
        Ui.clickable(hrBlePickBtn, () -> { if (!binding) host.chooseBleHeartRateDevice(); });
        brow.addView(hrBlePickBtn);
        col.addView(brow, brlp);

        hrHistoryView = Ui.text(ctx, "", 12, ctx.getColor(R.color.text3), false);
        hrHistoryView.setLineSpacing(0f, 1.2f);
        hrHistoryView.setVisibility(View.GONE);
        LinearLayout.LayoutParams hhlp = Ui.matchWrap();
        hhlp.topMargin = Ui.dp(ctx, 6);
        col.addView(hrHistoryView, hhlp);

        hrLiveBox = Ui.column(ctx);

        LinearLayout statusRow = Ui.row(ctx);
        statusRow.setPadding(0, Ui.dp(ctx, 12), 0, 0);
        hrStatusView = Ui.text(ctx, "", 14, ctx.getColor(R.color.sub), false);
        statusRow.addView(hrStatusView, Ui.weight());
        hrRetryBtn = Ui.button(ctx, "重试", false);
        Ui.clickable(hrRetryBtn, () -> rt.retryHeartRate());
        hrRetryBtn.setVisibility(View.GONE);
        statusRow.addView(hrRetryBtn);
        hrLiveBox.addView(statusRow);

        LinearLayout bpmRow = Ui.row(ctx);
        bpmRow.setGravity(Gravity.BOTTOM);
        hrBpmView = Ui.text(ctx, "--", 64, ctx.getColor(R.color.text), true);
        hrBpmView.setTypeface(Ui.font(700));
        hrBpmView.setIncludeFontPadding(false);
        bpmRow.addView(hrBpmView);
        LinearLayout bpmUnitCol = Ui.column(ctx);
        bpmUnitCol.setPadding(Ui.dp(ctx, 8), 0, 0, Ui.dp(ctx, 10));
        bpmUnitCol.addView(Ui.text(ctx, "BPM", 14, ctx.getColor(R.color.sub), true));
        hrZoneView = Ui.text(ctx, "", 13, Ui.accentColor(ctx), true);
        bpmUnitCol.addView(hrZoneView);
        bpmRow.addView(bpmUnitCol);
        hrLiveBox.addView(bpmRow);

        hrSpark = new SparkView(ctx);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 92));
        splp.topMargin = Ui.dp(ctx, 2);
        hrLiveBox.addView(hrSpark, splp);
        hrGraphSub = Ui.text(ctx, "暂无心率数据", 12, ctx.getColor(R.color.text3), false);
        LinearLayout.LayoutParams gslp = Ui.matchWrap();
        gslp.topMargin = Ui.dp(ctx, 2);
        hrLiveBox.addView(hrGraphSub, gslp);

        LinearLayout statsRow = Ui.row(ctx);
        statsRow.setPadding(0, Ui.dp(ctx, 14), 0, Ui.dp(ctx, 2));
        String[] statLabels = {"最低", "平均", "最高"};
        for (int i = 0; i < 3; i++) {
            LinearLayout c = Ui.column(ctx);
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hrStatVal[i] = Ui.text(ctx, "--", 22, ctx.getColor(R.color.text), true);
            hrStatVal[i].setTypeface(Ui.font(600));
            c.addView(hrStatVal[i]);
            c.addView(Ui.text(ctx, statLabels[i] + " BPM", 11, ctx.getColor(R.color.sub), false));
            statsRow.addView(c);
        }
        hrLiveBox.addView(statsRow);

        hrDurationView = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Ui.dp(ctx, 8);
        hrLiveBox.addView(hrDurationView, dlp);

        hrLiveBox.addView(Ui.divider(ctx));

        hrMaxSlider = Ui.slider(ctx, "最大心率（心率区间基准）", HeartRate.MIN_CONFIGURED_MAX_HR,
                HeartRate.MAX_CONFIGURED_MAX_HR, rt.heartRateMax(), v -> rt.setHeartRateMax(v));
        hrLiveBox.addView(hrMaxSlider.view);

        TextView zoneTitle = Ui.text(ctx, "心率区间", 14, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams ztlp = Ui.matchWrap();
        ztlp.topMargin = Ui.dp(ctx, 10);
        hrLiveBox.addView(zoneTitle, ztlp);

        for (int i = 0; i < 6; i++) {
            LinearLayout zr = Ui.row(ctx);
            zr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams zrlp = Ui.matchWrap();
            zrlp.topMargin = Ui.dp(ctx, 7);
            TextView label = Ui.text(ctx, HR_ZONE_LABELS[i], 12, ctx.getColor(R.color.sub), false);
            label.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 104), ViewGroup.LayoutParams.WRAP_CONTENT));
            zr.addView(label);
            LinearLayout track = new LinearLayout(ctx);
            track.setOrientation(LinearLayout.HORIZONTAL);
            track.setBackground(rounded(ctx.getColor(R.color.fill), 3));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 6), 1f);
            tlp.setMarginEnd(Ui.dp(ctx, 8));
            zr.addView(track, tlp);
            hrZoneFill[i] = new View(ctx);
            hrZoneFill[i].setBackground(rounded(HR_ZONE_COLORS[i], 3));
            track.addView(hrZoneFill[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f));
            hrZoneRest[i] = new View(ctx);
            track.addView(hrZoneRest[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            hrZoneCount[i] = Ui.text(ctx, "0 次", 12, ctx.getColor(R.color.sub), false);
            hrZoneCount[i].setGravity(Gravity.END);
            hrZoneCount[i].setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 84), ViewGroup.LayoutParams.WRAP_CONTENT));
            zr.addView(hrZoneCount[i]);
            hrLiveBox.addView(zr, zrlp);
        }
        View spacer = new View(ctx);
        hrLiveBox.addView(spacer, new LinearLayout.LayoutParams(1, Ui.dp(ctx, 4)));

        col.addView(hrLiveBox);
        hrExportBtn = Ui.button(ctx, "导出心率 CSV", false);
        Ui.clickable(hrExportBtn, () -> { if (!binding) host.exportHeartRateCsv(); });
        hrExportBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams eblp = Ui.wrap();
        eblp.topMargin = Ui.dp(ctx, 10);
        col.addView(hrExportBtn, eblp);
        hrHealthBtn = Ui.button(ctx, "同步到 Health Connect", false);
        Ui.clickable(hrHealthBtn, () -> { if (!binding) host.syncHeartRateToHealthConnect(); });
        hrHealthBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams hblp = Ui.wrap();
        hblp.topMargin = Ui.dp(ctx, 8);
        col.addView(hrHealthBtn, hblp);
        addCard("心率监测", col);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Ui.dp(ctx, radiusDp));
        return d;
    }

    private void bindHeartRate(Session.State st) {
        if (hrSwitch == null) return;
        boolean enabled = rt.heartRateEnabled();
        syncSwitch(hrSwitch, enabled);
        boolean genericBle = rt.hasGenericBleHeartRate();
        if (hrBleDeviceView != null) {
            String addr = rt.genericBleHeartRateAddress();
            String name = rt.genericBleHeartRateName();
            String label = genericBle
                    ? "当前 BLE 心率设备：" + ((name == null || name.isEmpty()) ? addr : name + " (" + addr + ")")
                    : "BLE 心率设备：自动（Powerbeats HR / 标准 0x180D）";
            syncText(hrBleDeviceView, label);
            if (hrBlePickBtn != null) Ui.styleButton(ctx, hrBlePickBtn, genericBle ? "更换" : "选择", false);
            if (hrBleClearBtn != null) hrBleClearBtn.setVisibility(genericBle ? View.VISIBLE : View.GONE);
        }
        boolean supported = rt.connection() != PodRuntime.Connection.CONNECTED || PodRuntime.heartRateSupported(st) || genericBle;
        if (hrUnsupported != null) hrUnsupported.setVisibility(supported ? View.GONE : View.VISIBLE);
        PodRuntime.HrState hr = rt.heartRate();
        int activeN = hr.samples.size();
        int lastN = rt.heartRateLastCount();
        long lastAt = rt.heartRateLastSavedAt();
        boolean hasExport = activeN > 0 || (!rt.isDemo() && lastN > 0);
        if (hrExportBtn != null) hrExportBtn.setVisibility(hasExport ? View.VISIBLE : View.GONE);
        if (hrHealthBtn != null) hrHealthBtn.setVisibility(hasExport && rt.healthConnectAvailable() ? View.VISIBLE : View.GONE);
        if (hrHistoryView != null) {
            String hist = "";
            if (!rt.isDemo() && lastN > 0 && (!enabled || activeN == 0)) {
                hist = "上次记录：" + lastN + " 次采样"
                        + (lastAt > 0 ? " · 保存于 " + formatCheckedAt(lastAt) : "");
            }
            syncText(hrHistoryView, hist);
            hrHistoryView.setVisibility(hist.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (hrLiveBox != null) hrLiveBox.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!enabled) return;

        syncText(hrStatusView, hrStatusLabel(hr, PodRuntime.heartRateBleDevice(st) || genericBle));
        if (hrRetryBtn != null) hrRetryBtn.setVisibility(hr.status == PodRuntime.HrStatus.ERROR ? View.VISIBLE : View.GONE);
        boolean live = hr.status == PodRuntime.HrStatus.LIVE && hr.bpm > 0;
        syncText(hrBpmView, live ? String.valueOf(hr.bpm) : "--");
        int maxHr = rt.heartRateMax();
        if (live) {
            int zi = HeartRate.zoneIndex(hr.bpm, maxHr);
            int pct = Math.round(hr.bpm * 100f / maxHr);
            syncText(hrZoneView, HR_ZONE_SHORT[zi] + " · " + pct + "%");
        } else {
            syncText(hrZoneView, "");
        }

        List<HeartRate.Sample> samples = hr.samples;
        int n = samples.size();
        int win = Math.min(60, n);
        if (hrSpark != null) {
            if (win >= 2) {
                float[] vals = new float[win];
                for (int i = 0; i < win; i++) vals[i] = samples.get(n - win + i).bpm;
                if (hrSparkValues == null || !Arrays.equals(hrSparkValues, vals)) {
                    hrSparkValues = vals;
                    hrSpark.setValues(vals);
                }
            } else if (hrSparkValues != null) {
                hrSparkValues = null;
                hrSpark.setValues(null);
            }
            if (hrGraphSub != null) {
                syncText(hrGraphSub, n == 0 ? "暂无心率数据"
                        : ("曲线显示最近 " + win + " 秒 · 本次共 " + n + " 次采样"));
            }
        }

        int min = Integer.MAX_VALUE, max = 0, sum = 0;
        for (HeartRate.Sample s : samples) {
            if (s.bpm < min) min = s.bpm;
            if (s.bpm > max) max = s.bpm;
            sum += s.bpm;
        }
        syncText(hrStatVal[0], n > 0 ? String.valueOf(min) : "--");
        syncText(hrStatVal[1], n > 0 ? String.valueOf(Math.round(sum / (float) n)) : "--");
        syncText(hrStatVal[2], n > 0 ? String.valueOf(max) : "--");
        if (hrDurationView != null) {
            long end = n > 0 ? samples.get(n - 1).atMillis : 0;
            long dur = (hr.startedAt > 0 && end >= hr.startedAt) ? (end - hr.startedAt) / 1000 : 0;
            syncText(hrDurationView, "本次监测 " + formatDuration(dur) + " · " + n + " 次有效采样");
        }

        int[] counts = HeartRate.zoneDistribution(samples, maxHr);
        for (int i = 0; i < 6; i++) {
            int c = counts != null && i < counts.length ? counts[i] : 0;
            int permille = n > 0 ? Math.round(c * 1000f / n) : 0;
            int pct = n > 0 ? Math.round(c * 100f / n) : 0;
            if (hrZoneCount[i] != null) {
                syncText(hrZoneCount[i], n > 0 ? (c + " 次 · " + pct + "%") : "0 次");
            }
            if (hrZoneFill[i] != null && hrZoneRest[i] != null) {
                ViewGroup.LayoutParams raw = hrZoneFill[i].getLayoutParams();
                if (raw instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams flp = (LinearLayout.LayoutParams) raw;
                    float wanted = c > 0 ? Math.max(1, permille) : 0f;
                    if (flp.weight != wanted) {
                        flp.weight = wanted;
                        hrZoneFill[i].setLayoutParams(flp);
                        LinearLayout.LayoutParams rlp = (LinearLayout.LayoutParams) hrZoneRest[i].getLayoutParams();
                        rlp.weight = 1000f - wanted;
                        hrZoneRest[i].setLayoutParams(rlp);
                    }
                }
            }
        }
        if (hrMaxSlider != null && !hrMaxSlider.isDragging()) hrMaxSlider.bind(maxHr);
    }

    private static String hrStatusLabel(PodRuntime.HrState hr, boolean ble) {
        switch (hr.status) {
            case WAITING_FOR_DEVICE: return "等待连接耳机";
            case WAITING_TO_BE_WORN: return "请佩戴任意一只耳机";
            case STARTING: return ble ? "正在查找 BLE 心率广播…" : "正在启动心率传感器…";
            case CALIBRATING: return "校准中，请保持佩戴（" + hr.warmupDone + "/" + hr.warmupTotal + "）";
            case LIVE: return ble ? "实时监测中 · BLE 心率广播" : "实时监测中 · 1 次/秒";
            case RECONNECTING: return "正在重新启动监测…";
            case ERROR: return hr.error != null && !hr.error.isEmpty() ? hr.error : "启动失败，请重试";
            case OFF:
            default: return "未启用";
        }
    }

    private static String formatDuration(long seconds) {
        if (seconds < 3600) {
            return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        }
        return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }

    /** Adds a titled sub-section inside a collapsible group card. */
    private void addSubGroup(LinearLayout group, String title, View body) {
        if (group.getChildCount() > 0) {
            View d = Ui.divider(ctx);
            LinearLayout.LayoutParams dlp = Ui.matchWrap();
            dlp.topMargin = Ui.dp(ctx, 12);
            dlp.bottomMargin = Ui.dp(ctx, 12);
            group.addView(d, dlp);
        }
        TextView h = Ui.text(ctx, title, 14, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Ui.dp(ctx, 4);
        hlp.bottomMargin = Ui.dp(ctx, 2);
        group.addView(h, hlp);
        group.addView(body, Ui.matchWrap());
    }

    // ---- OPPO / HUAWEI / vivo / generic BLE layout -------------------------
    private void rebuildThirdParty(PodRuntime.Connection conn) {
        PodRuntime.ThirdPartyState ts = rt.thirdParty();
        Brands.Brand brand = ts.brand();
        if (conn != PodRuntime.Connection.CONNECTED) {
            LinearLayout col = Ui.column(ctx);
            tpStatus = Ui.text(ctx, conn == PodRuntime.Connection.CONNECTING ? "正在连接第三方耳机…" : "未连接",
                    20, ctx.getColor(R.color.text), true);
            col.addView(tpStatus);
            TextView sub = Ui.text(ctx,
                    conn == PodRuntime.Connection.CONNECTING
                            ? (ts.address == null ? "" : ts.address)
                            : "请在“设备”页选择已配对的 OPPO / 一加 / realme / 华为 / 荣耀 / vivo / iQOO 耳机；未配对可在设备页使用应用内扫描配对。第三方耳机使用系统音频与标准 BLE（0x180F/0x180A）读取电量与设备信息。",
                    14, ctx.getColor(R.color.sub), false);
            sub.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(sub, slp);
            TextView btn = Ui.button(ctx, "去设备页", true);
            Ui.clickable(btn, () -> host.switchTab(2));
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 12);
            col.addView(btn, lp);
            addCard(null, col);
        }

        LinearLayout dev = Ui.column(ctx);
        LinearLayout nameRow = Ui.row(ctx);
        LinearLayout nameCol = Ui.column(ctx);
        tpName = Ui.text(ctx, ts.displayName(), 22, ctx.getColor(R.color.text), true);
        nameCol.addView(tpName);
        tpSub = Ui.text(ctx, Brands.label(brand) + " · 标准 BLE 连接",
                13, ctx.getColor(R.color.sub), false);
        nameCol.addView(tpSub);
        nameRow.addView(nameCol, Ui.weight());
        if (conn == PodRuntime.Connection.CONNECTED) {
            tpRenameBtn = Ui.button(ctx, "重命名", false);
            Ui.clickable(tpRenameBtn, () -> host.showRenameDialog(ts.displayName()));
            LinearLayout.LayoutParams rlp = Ui.wrap();
            rlp.setMarginStart(Ui.dp(ctx, 10));
            nameRow.addView(tpRenameBtn, rlp);
        }
        dev.addView(nameRow);
        dev.addView(Ui.divider(ctx));
        LinearLayout batRow = Ui.row(ctx);
        batRow.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 6));
        batRow.setGravity(Gravity.CENTER_VERTICAL);
        tpBattery = Ui.text(ctx, ts.battery >= 0 ? ts.battery + "%" : "--", 32, ctx.getColor(R.color.text), true);
        tpBattery.setTypeface(Ui.font(600));
        batRow.addView(tpBattery);
        tpBatteryIcon = new BatteryIconView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 32), Ui.dp(ctx, 16));
        ilp.setMarginStart(Ui.dp(ctx, 8));
        batRow.addView(tpBatteryIcon, ilp);
        tpBatteryHint = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams bhlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bhlp.setMarginStart(Ui.dp(ctx, 10));
        batRow.addView(tpBatteryHint, bhlp);
        dev.addView(batRow);
        tpError = Ui.text(ctx, "", 13, ctx.getColor(R.color.warn), false);
        tpError.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(ctx, 4);
        dev.addView(tpError, elp);
        addCard(null, dev);
        if (conn == PodRuntime.Connection.CONNECTED) {
            addDeviceTabs(new String[]{"控制", "信息"});
        }
        boolean tpControl = conn == PodRuntime.Connection.CONNECTED && deviceTab == 0;
        boolean tpInfoTab = conn == PodRuntime.Connection.CONNECTED && deviceTab == 1;

        // media transport (shared card; works through the system MediaSession)
        if (tpControl) {
            addMediaControlCard();
            if (brand == Brands.Brand.OPPO || brand == Brands.Brand.HUAWEI || brand == Brands.Brand.VIVO) {
                LinearLayout off = Ui.column(ctx);
                TextView note = Ui.text(ctx, "降噪、通透、均衡器等完整功能由官方 App 提供；听澜与官方 App 可同时使用。", 12.5f, ctx.getColor(R.color.sub), false);
                note.setLineSpacing(0f, 1.2f);
                off.addView(note);
                TextView open = Ui.button(ctx, "打开 " + Brands.officialAppName(brand), false);
                Ui.clickable(open, () -> openVendorApp(brand));
                LinearLayout.LayoutParams olp = Ui.wrap();
                olp.topMargin = Ui.dp(ctx, 10);
                off.addView(open, olp);
                addCard("官方 App", off);
            }
        }

        if (tpInfoTab) {
        // device information
        LinearLayout info = Ui.column(ctx);
        tpInfo = Ui.text(ctx, "", 14, ctx.getColor(R.color.text), false);
        tpInfo.setLineSpacing(0f, 1.35f);
        StringBuilder infoText = new StringBuilder();
        infoText.append("品牌：").append(Brands.label(brand))
                .append("\n型号：").append(emptyDash(ts.model))
                .append("\n制造商：").append(emptyDash(ts.manufacturer))
                .append("\n固件版本：").append(emptyDash(ts.firmware));
        if (!ts.softwareRevision.isEmpty()) infoText.append("\n软件版本：").append(ts.softwareRevision);
        infoText.append("\n序列号：").append(emptyDash(ts.serial));
        if (!ts.systemId.isEmpty()) infoText.append("\nSystem ID：").append(ts.systemId);
        if (!ts.pnpId.isEmpty()) infoText.append("\nPnP ID：").append(ts.pnpId);
        infoText.append("\n蓝牙地址：").append(emptyDash(ts.address))
                .append("\n连接方式：标准 BLE（").append(ts.gattConnected ? "已连接" : "未连接").append("）");
        if (ts.updatedAt > 0) infoText.append("\n更新时间：").append(formatCheckedAt(ts.updatedAt));
        tpInfo.setText(infoText.toString());
        info.addView(tpInfo);
        LinearLayout actRow = Ui.row(ctx);
        actRow.setPadding(0, Ui.dp(ctx, 8), 0, 0);
        tpRefreshBtn = Ui.button(ctx, "刷新电量", false);
        Ui.clickable(tpRefreshBtn, () -> rt.refreshThirdParty());
        actRow.addView(tpRefreshBtn);
        TextView sysBtn = Ui.button(ctx, "系统蓝牙", false);
        Ui.clickable(sysBtn, () -> host.openPage("bluetooth", 0));
        LinearLayout.LayoutParams slp2 = Ui.wrap();
        slp2.setMarginStart(Ui.dp(ctx, 8));
        actRow.addView(sysBtn, slp2);
        info.addView(actRow);
        addCard("设备信息", info);

        addBatteryHistoryCard();

        // firmware assistant (read-only; detailed checklist lives in the dialog to keep the page compact)
        LinearLayout fw = Ui.column(ctx);
        tpGuide = Ui.text(ctx, "当前固件：" + emptyDash(ts.firmware)
                + "\n仅做版本对照与官方升级指引，不下载、不刷写固件。",
                13, ctx.getColor(R.color.sub), false);
        tpGuide.setLineSpacing(0f, 1.3f);
        fw.addView(tpGuide);
        LinearLayout fwRow = Ui.row(ctx);
        fwRow.setPadding(0, Ui.dp(ctx, 10), 0, 0);
        TextView fwDetails = Ui.button(ctx, "详情 / 升级指引", false);
        Ui.clickable(fwDetails, () -> showFirmwareDialog(
                Brands.shortLabel(brand) + " 升级指引",
                firmwareGuideBody(brand, ts.firmware),
                "", "", "",
                (brand == Brands.Brand.OPPO || brand == Brands.Brand.HUAWEI || brand == Brands.Brand.VIVO)
                        ? brand : null));
        fwRow.addView(fwDetails);
        if (brand == Brands.Brand.OPPO || brand == Brands.Brand.HUAWEI || brand == Brands.Brand.VIVO) {
            TextView openOfficial = Ui.button(ctx, "打开官方 App", true);
            Ui.clickable(openOfficial, () -> openVendorApp(brand));
            LinearLayout.LayoutParams olp = Ui.wrap();
            olp.setMarginStart(Ui.dp(ctx, 8));
            fwRow.addView(openOfficial, olp);
        }
        fw.addView(fwRow);
        addCard("固件与升级", fw);

        // standard BLE capabilities & boundaries (kept short; details live in the official guide)
        LinearLayout caps = Ui.column(ctx);
        TextView capText = Ui.text(ctx,
                "✓ 已支持：系统音频播放/通话、BLE 电量、设备信息、重命名、媒体控制。\n"
                        + "• 降噪、通透、均衡器等厂商私有功能未公开，本应用不做猜测性写入；需要完整控制请使用官方 App，两者可共存。\n"
                        + "• 本应用为第三方兼容工具，与各耳机品牌无关联。",
                13, ctx.getColor(R.color.sub), false);
        capText.setLineSpacing(0f, 1.3f);
        caps.addView(capText);
        addCard("兼容说明", caps);
        }

        if (tpControl && (rt.heartRateEnabled() || rt.hasGenericBleHeartRate())) {
            LinearLayout hr = Ui.column(ctx);
            String hrName = rt.genericBleHeartRateName();
            String hrAddr = rt.genericBleHeartRateAddress();
            TextView hrText = Ui.text(ctx, "通用 BLE 心率设备：" + (hrName == null || hrName.isEmpty()
                    ? (hrAddr == null || hrAddr.isEmpty() ? "未选择" : hrAddr) : hrName + "（" + hrAddr + "）")
                    + "\n可在第三方耳机连接期间同时使用独立 BLE 心率传感器（0x180D）。", 13, ctx.getColor(R.color.sub), false);
            hrText.setLineSpacing(0f, 1.25f);
            hr.addView(hrText);
            LinearLayout hrRow = Ui.row(ctx);
            hrRow.setPadding(0, Ui.dp(ctx, 8), 0, 0);
            TextView pick = Ui.button(ctx, "选择心率设备", false);
            Ui.clickable(pick, () -> host.chooseBleHeartRateDevice());
            hrRow.addView(pick);
            if (rt.hasGenericBleHeartRate()) {
                TextView clear = Ui.button(ctx, "清除", false);
                Ui.clickable(clear, () -> rt.clearGenericBleHeartRateDevice());
                LinearLayout.LayoutParams clp = Ui.wrap();
                clp.setMarginStart(Ui.dp(ctx, 8));
                hrRow.addView(clear, clp);
            }
            hr.addView(hrRow);
            LinearLayout hrRow2 = Ui.row(ctx);
            hrRow2.setPadding(0, Ui.dp(ctx, 8), 0, 0);
            TextView export = Ui.button(ctx, "导出 CSV", false);
            Ui.clickable(export, () -> host.exportHeartRateCsv());
            hrRow2.addView(export);
            TextView hc = Ui.button(ctx, "同步健康", false);
            Ui.clickable(hc, () -> host.syncHeartRateToHealthConnect());
            LinearLayout.LayoutParams hclp = Ui.wrap();
            hclp.setMarginStart(Ui.dp(ctx, 8));
            hrRow2.addView(hc, hclp);
            hr.addView(hrRow2);
            addCard("心率监测（通用 BLE）", hr);
        }
    }

    private static String emptyDash(String s) {
        return s == null || s.isEmpty() ? "未上报" : s;
    }

    private static String thirdPartyFirmwareGuide(PodRuntime.ThirdPartyState ts) {
        StringBuilder sb = new StringBuilder();
        sb.append("型号：").append(emptyDash(ts.model)).append('\n');
        sb.append("品牌：").append(Brands.label(ts.brand())).append("\n\n");
        sb.append(firmwareGuideBody(ts.brand(), ts.firmware));
        return sb.toString();
    }

    /** Read-only firmware assistant: checklist + official guidance; never flashes or downloads firmware. */
    private static String firmwareGuideBody(Brands.Brand brand, String currentFw) {
        StringBuilder sb = new StringBuilder();
        sb.append("当前固件：").append(emptyDash(currentFw)).append("\n\n");
        sb.append("为什么不在应用内直接刷写固件？\n")
                .append("耳机固件刷写依赖厂商私有 OTA 协议、签名校验与防回滚机制；第三方刷写工具多为非官方实现，跨区域或错误型号可能导致功能异常甚至永久损坏，且没有通用恢复手段。本应用只做版本识别、官方升级指引与官方 App 跳转，不下载、不刷写固件。\n\n");
        sb.append("升级前检查清单：\n")
                .append("1. 核对耳机具体型号与区域版本（CHINA / GLOBAL 等），不要混用其他区域固件。\n")
                .append("2. 电量保持 50% 以上（最好充满），并把双耳放回充电盒、保持开盖/靠近手机。\n")
                .append("3. 升级时让官方 App 保持前台、屏幕常亮，不要断开蓝牙、关闭耳机或清理后台。\n")
                .append("4. 第三方耳机升级前先在本应用断开连接，避免控制通道冲突（AirPods 请忽略此条）。\n")
                .append("5. 升级完成后耳机会重启；重新连接后可回到本应用点击“检查固件更新”确认版本。\n")
                .append("6. 官方 App 通常不支持降级/回滚；如非必要不要跨区域或刷入非官方包。\n\n");
        if (brand == Brands.Brand.APPLE) {
            sb.append("AirPods / Beats：\n")
                    .append("• 固件由 iOS / iPadOS / macOS / Android 系统自动推送，没有第三方手动刷写通道。\n")
                    .append("• 将耳机与已配对的 iPhone 等设备连接并充电、保持靠近，等待系统后台完成更新。\n")
                    .append("• 可在“固件详情”打开 Apple 官方支持页核对最新版本。");
        } else if (brand == Brands.Brand.XIAOMI) {
            sb.append("小米 / Redmi / POCO：\n")
                    .append("• 打开「小米耳机」官方 App → 选择设备 → 固件更新，按提示升级；本应用提供“打开小米耳机”快捷入口。\n")
                    .append("• “固件详情”里的版本目录来自社区维护的 MiBudsM8 固件索引，仅用于版本对照，不保证官方性或完整性，本应用不提供固件下载链接。\n")
                    .append("• 小米官方 App 不支持降级；跨区域刷写可能导致不可逆的区域变更，请以官方 App 识别结果为准。");
        } else if (brand == Brands.Brand.OPPO || brand == Brands.Brand.HUAWEI || brand == Brands.Brand.VIVO) {
            sb.append(Brands.officialAppName(brand)).append("：\n• ").append(Brands.firmwareGuide(brand)).append('\n')
                    .append("• 本应用不通过私有通道写入厂商固件；请通过官方 App 或系统蓝牙更新。\n")
                    .append("• 当前版本通过标准 BLE 设备信息服务（0x2A26）读取，若设备未开放该服务则无法显示。");
        } else {
            sb.append("其他品牌：\n• ").append(Brands.firmwareGuide(brand));
        }
        return sb.toString();
    }

    private void bindThirdParty(PodRuntime.Connection conn) {
        PodRuntime.ThirdPartyState ts = rt.thirdParty();
        if (tpStatus != null) {
            syncText(tpStatus, conn == PodRuntime.Connection.CONNECTING ? "正在连接第三方耳机…" : "未连接");
        }
        syncText(tpName, ts.displayName());
        syncText(tpSub, Brands.label(ts.brand()) + " · 标准 BLE 连接");
        syncText(tpBattery, ts.battery >= 0 ? ts.battery + "%" : "--");
        if (tpBatteryIcon != null) tpBatteryIcon.set(ts.battery, false);
        syncText(tpBatteryHint, ts.battery >= 0 ? "耳机上报的当前电量" : "耳机暂未上报电量");
        if (tpError != null) {
            String err = ts.error == null ? "" : ts.error;
            syncText(tpError, err);
            tpError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (tpRefreshBtn != null) {
            boolean busy = conn == PodRuntime.Connection.CONNECTING;
            Ui.styleButton(ctx, tpRefreshBtn, busy ? "连接中…" : "刷新电量", false);
            tpRefreshBtn.setEnabled(!busy);
            tpRefreshBtn.setAlpha(busy ? 0.55f : 1f);
        }
        if (tpRenameBtn != null) tpRenameBtn.setEnabled(conn == PodRuntime.Connection.CONNECTED);
        bindBatteryHistory();
        bindMediaInfo();
    }

    // ---- Xiaomi / Redmi / POCO layout --------------------------------------
    private void rebuildXiaomi(PodRuntime.Connection conn) {
        PodRuntime.XiaomiState xs = rt.xiaomi();
        if (conn != PodRuntime.Connection.CONNECTED) {
            LinearLayout col = Ui.column(ctx);
            xmStatus = Ui.text(ctx, conn == PodRuntime.Connection.CONNECTING ? "正在连接小米耳机…" : "未连接",
                    20, ctx.getColor(R.color.text), true);
            col.addView(xmStatus);
            TextView sub = Ui.text(ctx, conn == PodRuntime.Connection.CONNECTING
                            ? (rt.address() == null ? "" : rt.address())
                            : "请在“设备”页选择已配对的 Redmi / Xiaomi / POCO 耳机；未配对可在设备页使用应用内扫描配对。控制通道使用小米 RCSP（RFCOMM）。",
                    14, ctx.getColor(R.color.sub), false);
            sub.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(sub, slp);
            TextView btn = Ui.button(ctx, "去设备页", true);
            Ui.clickable(btn, () -> host.switchTab(2));
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 12);
            col.addView(btn, lp);
            addCard(null, col);
        }

        LinearLayout dev = Ui.column(ctx);
        LinearLayout nameRow = Ui.row(ctx);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nameCol = Ui.column(ctx);
        xmName = Ui.text(ctx, xs.displayName(), 22, ctx.getColor(R.color.text), true);
        nameCol.addView(xmName);
        xmSub = Ui.text(ctx, xiaomiSubline(xs), 13, ctx.getColor(R.color.sub), false);
        xmSub.setLineSpacing(0f, 1.15f);
        if (xmSub.getText().length() == 0) xmSub.setVisibility(View.GONE);
        nameCol.addView(xmSub);
        nameRow.addView(nameCol, Ui.weight());
        TextView rename = Ui.button(ctx, "重命名", false);
        rename.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 6));
        Ui.clickable(rename, () -> host.showRenameDialog(rt.xiaomi().displayName()));
        LinearLayout.LayoutParams renameLp = Ui.wrap();
        renameLp.setMarginStart(Ui.dp(ctx, 8));
        nameRow.addView(rename, renameLp);
        dev.addView(nameRow);
        if (xs.hasBattery()) {
            dev.addView(Ui.divider(ctx));
            LinearLayout batRow = Ui.row(ctx);
            batRow.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 6));
            batRow.addView(xiaomiBatteryCol(0, "左耳", xs.left, xs.leftCharging));
            batRow.addView(xiaomiBatteryCol(1, "右耳", xs.right, xs.rightCharging));
            batRow.addView(xiaomiBatteryCol(2, "充电盒", xs.caseLevel, xs.caseCharging));
            dev.addView(batRow);
        } else if (conn == PodRuntime.Connection.CONNECTED) {
            dev.addView(Ui.divider(ctx));
            dev.addView(Ui.text(ctx, "暂无电量数据", 14, ctx.getColor(R.color.sub), false));
        }
        if (xs.inEarRaw >= 0) {
            dev.addView(Ui.divider(ctx));
            LinearLayout er = Ui.row(ctx);
            er.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 4));
            er.addView(Ui.text(ctx, "佩戴状态", 15, ctx.getColor(R.color.sub), false), Ui.weight());
            xmEar = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), false);
            er.addView(xmEar);
            dev.addView(er);
        }
        xmError = Ui.text(ctx, "", 13, ctx.getColor(R.color.danger), false);
        xmError.setLineSpacing(0f, 1.2f);
        xmError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(ctx, 8);
        dev.addView(xmError, elp);
        addCard(null, dev);
        if (conn == PodRuntime.Connection.CONNECTED) {
            addDeviceTabs(new String[]{"控制", "音效", "高级", "信息"});
        }
        boolean tabControl = conn == PodRuntime.Connection.CONNECTED && deviceTab == 0;
        boolean tabAudio = conn == PodRuntime.Connection.CONNECTED && deviceTab == 1;
        boolean tabAdv = conn == PodRuntime.Connection.CONNECTED && deviceTab == 2;
        boolean tabInfo = conn == PodRuntime.Connection.CONNECTED && deviceTab == 3;
        PodRuntime.XiaomiAdvanced adv = xs.adv;

        // ---- Tab 0: 控制 ------------------------------------------------------
        if (tabControl) {
            if (xs.noiseMode >= 0) {
                LinearLayout nc = Ui.column(ctx);
                String[] labels = {"关闭", "降噪", "通透"};
                xmNoiseSeg = new SegmentedControl(ctx, labels, xs.noiseMode <= 2 ? xs.noiseMode : -1,
                        i -> rt.xiaomiSetNoise(i));
                LinearLayout.LayoutParams nlp = Ui.matchWrap();
                nlp.topMargin = Ui.dp(ctx, 6);
                nc.addView(xmNoiseSeg, nlp);
                TextView hint = Ui.text(ctx, "切换后会读回确认；建议双耳佩戴时操作。", 12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                nc.addView(hint);
                if (xs.noiseMode > 0 && xs.noiseLevel >= 0) {
                    nc.addView(Ui.divider(ctx));
                    LinearLayout.LayoutParams llp = Ui.matchWrap();
                    llp.topMargin = Ui.dp(ctx, 8);
                    final int[] levelValues = XiaomiProtocol.noiseLevelValues(xs.noiseMode);
                    String[] levelLabels = XiaomiProtocol.noiseLevelNames(xs.noiseMode);
                    if (xs.noiseMode == XiaomiProtocol.NOISE_TRANSPARENCY) {
                        // Compact labels so the four segments fit narrow screens without clipping.
                        levelLabels = new String[]{"标准", "人声", "环境", "人声+"};
                    }
                    nc.addView(Ui.text(ctx, "降噪等级（因机型而异）", 13, ctx.getColor(R.color.sub), false), llp);
                    int lv = XiaomiProtocol.noiseLevelIndex(xs.noiseMode, xs.noiseLevel);
                    xmNoiseLevelSeg = new SegmentedControl(ctx, levelLabels, lv,
                            i -> rt.xiaomiSetNoiseLevel(levelValues[i]));
                    LinearLayout.LayoutParams nllp = Ui.matchWrap();
                    nllp.topMargin = Ui.dp(ctx, 6);
                    nc.addView(xmNoiseLevelSeg, nllp);
                }
                addCard("降噪模式", nc);
            }

            addMediaControlCard();

            LinearLayout fc = Ui.column(ctx);
            TextView note = Ui.text(ctx, "让左耳、右耳或充电盒响铃，请先取出耳机；再次点击停止。", 13, ctx.getColor(R.color.sub), false);
            note.setLineSpacing(0f, 1.2f);
            fc.addView(note);
            xmFindBtn = Ui.button(ctx, "查找耳机（响铃）", true);
            Ui.clickable(xmFindBtn, () -> rt.xiaomiFind(!rt.xiaomi().ringing));
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Ui.dp(ctx, 10);
            fc.addView(xmFindBtn, blp);
            addCard("查找耳机", fc);

            LinearLayout common = Ui.column(ctx);
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_DUAL_CONNECTION, "双连接", "同时连接两台设备");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_LOW_LATENCY, "低延迟 / 游戏模式", "降低音频延迟，适合游戏");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME, "自适应音量", "按环境自动调整音量");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_AUTO_ANC, "自动降噪", "根据环境自动切换降噪");
            if (common.getChildCount() > 0) addCard("常用开关", common);
        }

        // ---- Tab 1: 音效 ------------------------------------------------------
        if (tabAudio && xs.eqPreset >= 0) {
            LinearLayout ec = Ui.column(ctx);
            int[] presets = XiaomiProtocol.COMMON_EQ_PRESETS;
            String[] labels = new String[presets.length];
            for (int i = 0; i < presets.length; i++) labels[i] = XiaomiProtocol.eqPresetName(presets[i]);
            xmEqChoice = Ui.selectableChoices(ctx, "预设", labels, xiaomiPresetIndex(xs.eqPreset),
                    i -> rt.xiaomiSetEq(presets[i]));
            ec.addView(xmEqChoice.view);
            TextView hint = Ui.text(ctx, "不同型号支持的预设不同，以实际可用为准。", 12, ctx.getColor(R.color.text3), false);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 6);
            ec.addView(hint, hlp);
            addCard("均衡器", ec);
        }

        if (tabAudio && xs.customEq != null && xs.customEq.bandCount > 0) {
            XiaomiProtocol.CustomEq ceq = xs.customEq;
            int lim = ceq.maxDb > 0 ? ceq.maxDb : 10;
            String currentSig = gainsSignature(ceq.gains);
            String devKey = xiaomiEqDeviceKey(xs);
            boolean firstForDevice = !devKey.equals(xmEqDeviceKey) || xmEqDraft == null || xmEqDraft.length != ceq.bandCount;
            if (firstForDevice) {
                // First build for this device (or after disconnect): start from device values.
                xmEqDeviceKey = devKey;
                xmEqDraft = ceq.gains.clone();
                xmEqDirty = false;
                clearXmEqPending();
                xmEqStateSig = currentSig;
            } else if (xmEqPending) {
                // Keep draft + pending state across rebuilds; do not touch stateSig.
            } else if (!xmEqDirty) {
                // Clean draft follows external device changes made while this tab was hidden.
                if (!currentSig.equals(xmEqStateSig)) {
                    xmEqDraft = ceq.gains.clone();
                    xmEqStateSig = currentSig;
                }
            } else {
                // Dirty draft survives tab switches; record the latest device baseline.
                xmEqStateSig = currentSig;
            }

            LinearLayout ce = Ui.column(ctx);
            TextView info = Ui.text(ctx, "自定义均衡 · " + ceq.bandCount + " 段 · ±" + lim + " dB", 13, ctx.getColor(R.color.sub), false);
            info.setLineSpacing(0f, 1.2f);
            ce.addView(info);
            xmEqBandSliders = new Ui.Slider[ceq.bandCount];
            for (int i = 0; i < ceq.bandCount; i++) {
                final int idx = i;
                Ui.Slider sl = Ui.slider(ctx, XiaomiProtocol.customEqFreqLabel(ceq.freqHz[i]), -lim, lim,
                        ceq.clampGain(xmEqDraft[i]), v -> {
                            if (binding || xmEqPending) return;
                            if (xmEqDraft == null || idx >= xmEqDraft.length) return;
                            xmEqDraft[idx] = Math.max(-lim, Math.min(lim, v));
                            PodRuntime.XiaomiState cur = rt.xiaomi();
                            xmEqDirty = cur.customEq == null
                                    || !gainsSignature(xmEqDraft).equals(gainsSignature(cur.customEq.gains));
                            syncXmEqUi();
                        });
                ce.addView(sl.view);
                xmEqBandSliders[i] = sl;
            }
            LinearLayout row = Ui.row(ctx);
            row.setPadding(0, Ui.dp(ctx, 8), 0, 0);
            TextView applyEq = Ui.button(ctx, "应用自定义均衡", true);
            xmEqApplyBtn = applyEq;
            Ui.clickable(applyEq, () -> {
                if (binding || xmEqPending || xmEqDraft == null) return;
                PodRuntime.XiaomiState snap = rt.xiaomi();
                if (snap.customEq == null || snap.customEq.gains == null) return;
                String liveSig = gainsSignature(snap.customEq.gains);
                int[] target = xmEqDraft.clone();
                String targetSig = gainsSignature(target);
                if (targetSig.equals(liveSig)) {
                    xmEqDirty = false;
                    syncXmEqUi();
                    return;
                }
                xmEqPending = true;
                xmEqPendingKind = XM_EQ_PENDING_APPLY;
                xmEqPendingFromSig = liveSig;
                xmEqPendingTargetSig = targetSig;
                xmEqPendingSnap = snap;
                xmEqPendingUpdatedAt = snap.updatedAt;
                xmEqPendingAt = System.currentTimeMillis();
                xmEqErrorAtApply = snap.error == null ? "" : snap.error;
                xmEqDirty = true;
                syncXmEqUi();
                rt.xiaomiSetCustomEqGains(target.clone());
            });
            row.addView(applyEq);
            TextView resetEq = Ui.button(ctx, "重置", false);
            xmEqResetBtn = resetEq;
            Ui.clickable(resetEq, () -> {
                if (binding || xmEqPending) return;
                PodRuntime.XiaomiState snap = rt.xiaomi();
                if (snap.customEq == null || snap.customEq.gains == null) return;
                String liveSig = gainsSignature(snap.customEq.gains);
                String targetSig = gainsSignature(new int[snap.customEq.bandCount]);
                xmEqPending = true;
                xmEqPendingKind = XM_EQ_PENDING_RESET;
                xmEqPendingFromSig = liveSig;
                xmEqPendingTargetSig = targetSig;
                xmEqPendingSnap = snap;
                xmEqPendingUpdatedAt = snap.updatedAt;
                xmEqPendingAt = System.currentTimeMillis();
                xmEqErrorAtApply = snap.error == null ? "" : snap.error;
                xmEqDirty = true;
                syncXmEqUi();
                rt.xiaomiResetCustomEq();
            });
            LinearLayout.LayoutParams rlp = Ui.wrap();
            rlp.setMarginStart(Ui.dp(ctx, 8));
            row.addView(resetEq, rlp);
            ce.addView(row);
            xmEqHintView = Ui.text(ctx, XM_EQ_HINT_IDLE, 12, ctx.getColor(R.color.text3), false);
            xmEqHintView.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 6);
            ce.addView(xmEqHintView, hlp);
            syncXmEqUi();
            addCollapsibleCard("自定义均衡器", ce, "xm_eq", false, foldState);
        }

        if (tabAudio) {
            LinearLayout audioGroup = Ui.column(ctx);
            if (adv.spatialAudioRaw >= 0 || adv.spatialMode >= 0) {
                LinearLayout sa = Ui.column(ctx);
                if (adv.spatialAudioRaw >= 0) {
                    View row1 = Ui.switchItem(ctx, "空间音频", "开启空间音频效果",
                            XiaomiProtocol.spatialAudioEnabled(adv.spatialAudioRaw),
                            on -> { if (!binding) rt.xiaomiSetSpatialAudio(on); });
                    xmSpatialAudioSwitch = lastSwitch(row1);
                    sa.addView(row1);
                }
                if (adv.spatialMode >= 0) {
                    if (sa.getChildCount() > 0) sa.addView(Ui.divider(ctx));
                    xmSpatialChoice = Ui.selectableChoices(ctx, "空间音频模式", new String[]{"小米空间音频", "Dolby"},
                            Math.max(0, Math.min(1, adv.spatialMode)),
                            i -> rt.xiaomiSetSpatialMode(i));
                    sa.addView(xmSpatialChoice.view);
                }
                if (adv.spatialAudioRaw >= 0) {
                    if (sa.getChildCount() > 0) sa.addView(Ui.divider(ctx));
                    View row2 = Ui.switchItem(ctx, "头部追踪", "随头部转动调整声场方向",
                            XiaomiProtocol.spatialHeadTracking(adv.spatialAudioRaw),
                            on -> { if (!binding) rt.xiaomiSetHeadTracking(on); });
                    xmHeadTrackingSwitch = lastSwitch(row2);
                    sa.addView(row2);
                    if (sa.getChildCount() > 0) sa.addView(Ui.divider(ctx));
                    xmSpatialPrefChoice = Ui.selectableChoices(ctx, "音质偏好", new String[]{"高音质", "低延迟"},
                            Math.min(1, XiaomiProtocol.spatialAudioPreference(adv.spatialAudioRaw)),
                            i -> rt.xiaomiSetSpatialPreference(i));
                    sa.addView(xmSpatialPrefChoice.view);
                }
                TextView hint = Ui.text(ctx, adv.spatialAudioRaw >= 0
                        ? "需要耳机支持；切换后会读回确认。"
                        : "在小米空间音频与 Dolby 之间切换。", 12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                sa.addView(hint, hlp);
                addSubGroup(audioGroup, "空间音频", sa);
            }
            if (adv.personalSpatialReady >= 0) {
                LinearLayout ps = Ui.column(ctx);
                if (adv.personalSpatialReady == 1) {
                    View row = Ui.switchItem(ctx, "使用个性化空间音频",
                            "使用已在小米官方 App 创建的个性化配置；本应用不支持测量与创建",
                            adv.personalSpatialOn == 1, on -> { if (!binding) rt.xiaomiSetPersonalSpatial(on); });
                    xmPersonalSpatialSwitch = lastSwitch(row);
                    ps.addView(row);
                } else {
                    TextView note = Ui.text(ctx, "尚未创建个性化空间音频配置；测量与创建需使用小米官方 App。",
                            13, ctx.getColor(R.color.sub), false);
                    note.setLineSpacing(0f, 1.2f);
                    ps.addView(note);
                }
                addSubGroup(audioGroup, "个性化空间音频", ps);
            }
            if (adv.sceneMode >= 0) {
                LinearLayout sc = Ui.column(ctx);
                String[] labels = {"关闭", "标准", "音乐", "视频", "游戏", "有声书"};
                xmSceneChoice = Ui.selectableChoices(ctx, "场景", labels, adv.sceneMode,
                        i -> rt.xiaomiSetSceneMode(i));
                sc.addView(xmSceneChoice.view);
                TextView hint = Ui.text(ctx, "按内容类型优化音效。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                sc.addView(hint, hlp);
                addSubGroup(audioGroup, "场景渲染", sc);
            }
            if (adv.immersion >= 0) {
                LinearLayout im = Ui.column(ctx);
                String[] labels = {"关闭", "飞机", "地铁", "高铁"};
                xmImmersionChoice = Ui.selectableChoices(ctx, "通勤沉浸", labels, Math.max(0, Math.min(3, adv.immersion)),
                        i -> rt.xiaomiSetImmersion(i));
                im.addView(xmImmersionChoice.view);
                TextView hint = Ui.text(ctx, "按交通工具自动调整降噪与音效（需双耳佩戴）。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                im.addView(hint, hlp);
                addSubGroup(audioGroup, "通勤沉浸", im);
            }
            addXiaomiAdvSwitch(audioGroup, xs, XiaomiProtocol.CONFIG_VIRTUAL_SURROUND, "虚拟环绕", "空间环绕效果");
            addXiaomiAdvSwitch(audioGroup, xs, XiaomiProtocol.CONFIG_ADAPTIVE_SOUND, "自适应音效", "按耳道与佩戴状态调整音效");
            if (audioGroup.getChildCount() > 0) addCard("空间音频与音效", audioGroup);
        }

        // ---- Tab 2: 高级 ------------------------------------------------------
        if (tabAdv) {
            if (xs.hasTouch()) {
                LinearLayout tc = Ui.column(ctx);
                TextView hint = Ui.text(ctx, "点击左/右按钮循环切换动作；不同机型可用动作不同。", 12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                tc.addView(hint);
                for (int i = 0; i < XiaomiProtocol.TOUCH_SLOTS.length; i++) {
                    final int slot = XiaomiProtocol.TOUCH_SLOTS[i];
                    LinearLayout row = Ui.row(ctx);
                    LinearLayout.LayoutParams rlp = Ui.matchWrap();
                    rlp.topMargin = Ui.dp(ctx, 8);
                    TextView label = Ui.text(ctx, XiaomiProtocol.touchSlotName(slot), 13, ctx.getColor(R.color.sub), false);
                    label.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 42), ViewGroup.LayoutParams.WRAP_CONTENT));
                    row.addView(label);
                    TextView leftBtn = Ui.button(ctx, "", false);
                    Ui.clickable(leftBtn, () -> {
                        if (binding) return;
                        PodRuntime.XiaomiState cur = rt.xiaomi();
                        int[] act = cur.touch(slot);
                        int curA = act == null ? 8 : act[0];
                        rt.xiaomiSetTouch(slot, 0, nextTouchAction(curA));
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    lp.setMarginEnd(Ui.dp(ctx, 5));
                    row.addView(leftBtn, lp);
                    TextView rightBtn = Ui.button(ctx, "", false);
                    Ui.clickable(rightBtn, () -> {
                        if (binding) return;
                        PodRuntime.XiaomiState cur = rt.xiaomi();
                        int[] act = cur.touch(slot);
                        int curA = act == null ? 8 : act[1];
                        rt.xiaomiSetTouch(slot, 1, nextTouchAction(curA));
                    });
                    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    rp.setMarginStart(Ui.dp(ctx, 5));
                    row.addView(rightBtn, rp);
                    xmTouchLeft[i] = leftBtn;
                    xmTouchRight[i] = rightBtn;
                    tc.addView(row, rlp);
                }
                addCard("触控设置", tc);
            }

            if (adv.fitSupport == 1) {
                LinearLayout fit = Ui.column(ctx);
                TextView note = Ui.text(ctx, "点击开始后手机会播放低频测试音并让耳机测量贴合度，请保持双耳佩戴；收到左右耳结果后自动结束。",
                        13, ctx.getColor(R.color.sub), false);
                note.setLineSpacing(0f, 1.2f);
                fit.addView(note);
                xmFitStatus = Ui.text(ctx, "", 14, ctx.getColor(R.color.text), true);
                LinearLayout.LayoutParams slp = Ui.matchWrap();
                slp.topMargin = Ui.dp(ctx, 10);
                fit.addView(xmFitStatus, slp);
                LinearLayout resRow = Ui.row(ctx);
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Ui.dp(ctx, 8);
                xmFitLeft = Ui.text(ctx, "左耳：未测试", 14, ctx.getColor(R.color.sub), false);
                resRow.addView(xmFitLeft, Ui.weight());
                xmFitRight = Ui.text(ctx, "右耳：未测试", 14, ctx.getColor(R.color.sub), false);
                resRow.addView(xmFitRight);
                fit.addView(resRow, rlp);
                xmFitBtn = Ui.button(ctx, "开始贴合度测试", true);
                Ui.clickable(xmFitBtn, () -> {
                    if (binding) return;
                    if (rt.xiaomi().adv.fitRunning) rt.xiaomiStopFitTest();
                    else rt.xiaomiStartFitTest();
                });
                LinearLayout.LayoutParams blp = Ui.wrap();
                blp.topMargin = Ui.dp(ctx, 10);
                fit.addView(xmFitBtn, blp);
                addCard("耳塞贴合度测试", fit);
            }

            // 通话与提示音：循环模式、自动接听（开关与延时同卡）、连续对话时长
            LinearLayout callGroup = Ui.column(ctx);
            if (adv.cycleLeft >= 0 && adv.cycleRight >= 0) {
                LinearLayout cc = Ui.column(ctx);
                TextView hint = Ui.text(ctx, "长按耳机切换时依次循环的模式（左右耳分别设置，至少保留一种）。",
                        12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                cc.addView(hint);
                final int[] bits = {1, 2, 4};
                final String[] modeNames = {"关闭", "降噪", "通透"};
                final String[] earNames = {"左耳", "右耳"};
                for (int side = 0; side < 2; side++) {
                    LinearLayout row = Ui.row(ctx);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams rlp = Ui.matchWrap();
                    rlp.topMargin = Ui.dp(ctx, 8);
                    TextView ear = Ui.text(ctx, earNames[side], 13, ctx.getColor(R.color.sub), false);
                    ear.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 42), ViewGroup.LayoutParams.WRAP_CONTENT));
                    row.addView(ear);
                    for (int j = 0; j < 3; j++) {
                        final int sideF = side;
                        final int bit = bits[j];
                        int mask = side == 0 ? adv.cycleLeft : adv.cycleRight;
                        TextView chip = Ui.chip(ctx, modeNames[j], (mask & bit) != 0);
                        Ui.clickable(chip, () -> {
                            if (binding) return;
                            PodRuntime.XiaomiAdvanced cur = rt.xiaomi().adv;
                            int curMask = sideF == 0 ? cur.cycleLeft : cur.cycleRight;
                            int next = curMask ^ bit;
                            if (next == 0) return; // keep at least one mode in the cycle
                            rt.xiaomiSetNoiseCycle(sideF, next);
                        });
                        LinearLayout.LayoutParams clp = Ui.wrap();
                        clp.setMarginEnd(Ui.dp(ctx, 7));
                        row.addView(chip, clp);
                        xmCycleChips[side][j] = chip;
                    }
                    cc.addView(row, rlp);
                }
                addSubGroup(callGroup, "长按降噪循环", cc);
            }
            addXiaomiAdvSwitch(callGroup, xs, XiaomiProtocol.CONFIG_AUTO_ANSWER, "自动接听", "来电自动接听");
            if (adv.callAnswer >= 0) {
                LinearLayout ca = Ui.column(ctx);
                int[] codes = {0, 5, 10, 15, 255};
                String[] labels = new String[codes.length];
                for (int i = 0; i < codes.length; i++) labels[i] = XiaomiProtocol.autoAnswerDelayName(codes[i]);
                xmCallAnswerChoice = Ui.selectableChoices(ctx, "自动接听延时", labels, callAnswerIndex(adv.callAnswer),
                        i -> rt.xiaomiSetCallAnswer(codes[i]));
                ca.addView(xmCallAnswerChoice.view);
                TextView hint = Ui.text(ctx, "来电等待指定时间后自动接听。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                ca.addView(hint, hlp);
                addSubGroup(callGroup, "自动接听延时", ca);
            }
            if (adv.dialogueDuration >= 0) {
                LinearLayout dc = Ui.column(ctx);
                String[] labels = {"10 秒", "20 秒", "30 秒"};
                xmDialogueChoice = Ui.selectableChoices(ctx, "连续对话时长", labels,
                        Math.max(0, Math.min(2, adv.dialogueDuration)),
                        i -> rt.xiaomiSetDialogueDuration(i));
                dc.addView(xmDialogueChoice.view);
                TextView hint = Ui.text(ctx, "语音助手连续对话的等待时长。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                dc.addView(hint, hlp);
                addSubGroup(callGroup, "连续对话时长", dc);
            }
            if (callGroup.getChildCount() > 0) addCard("通话与提示音", callGroup);

            // 提示音（默认折叠）：提示音开关、提示音音量与充电盒提示音
            LinearLayout toneCol = Ui.column(ctx);
            addXiaomiAdvSwitch(toneCol, xs, XiaomiProtocol.CONFIG_PROMPT_SOUNDS, "提示音", "操作与状态提示音");
            if (adv.promptVolume >= 0 && adv.promptVolumeMin >= 0 && adv.promptVolumeMax >= adv.promptVolumeMin) {
                if (toneCol.getChildCount() > 0) toneCol.addView(Ui.divider(ctx));
                int cur = Math.max(adv.promptVolumeMin, Math.min(adv.promptVolumeMax, adv.promptVolume));
                xmPromptVolSlider = Ui.slider(ctx, "提示音音量（" + adv.promptVolumeMin + "–" + adv.promptVolumeMax + "）",
                        adv.promptVolumeMin, adv.promptVolumeMax, cur, v -> rt.xiaomiSetPromptVolume(v));
                toneCol.addView(xmPromptVolSlider.view);
                TextView hint = Ui.text(ctx, "调节提示音音量。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 4);
                toneCol.addView(hint, hlp);
            }
            boolean anyCaseSound = false;
            for (int k = 0; k < 3; k++) {
                if (adv.caseVolumes[k] >= 0 && adv.caseSteps[k] >= 1) anyCaseSound = true;
            }
            if (anyCaseSound) {
                if (toneCol.getChildCount() > 0) toneCol.addView(Ui.divider(ctx));
                TextView caseTitle = Ui.text(ctx, "充电盒提示音", 14, ctx.getColor(R.color.text), true);
                LinearLayout.LayoutParams ctlp = Ui.matchWrap();
                ctlp.topMargin = Ui.dp(ctx, 6);
                ctlp.bottomMargin = Ui.dp(ctx, 2);
                toneCol.addView(caseTitle, ctlp);
                for (int k = 0; k < 3; k++) {
                    if (adv.caseVolumes[k] < 0 || adv.caseSteps[k] < 1) continue;
                    final int kind = k;
                    int max = adv.caseSteps[k] - 1;
                    int val = Math.max(0, Math.min(max, adv.caseVolumes[k]));
                    Ui.Slider sl = Ui.slider(ctx, XiaomiProtocol.caseSoundKindName(k) + "提示音音量（0–" + max + "）",
                            0, max, val, v -> { if (!binding) rt.xiaomiSetCaseSoundVolume(kind, v); });
                    toneCol.addView(sl.view);
                    xmCaseSoundSliders[k] = sl;
                }
                TextView hint = Ui.text(ctx, "分别调节开盖、合盖与充电提示音音量。",
                        12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 4);
                toneCol.addView(hint, hlp);
            }
            if (toneCol.getChildCount() > 0) addCollapsibleCard("提示音", toneCol, "xm_tone", false, foldState);

            // 运动
            LinearLayout miscGroup = Ui.column(ctx);
            if (adv.swimLength >= 1) {
                LinearLayout sw = Ui.column(ctx);
                xmSwimChoice = Ui.selectableChoices(ctx, "泳池长度", new String[]{"25 米", "50 米"},
                        adv.swimLength == 2 ? 1 : (adv.swimLength == 1 ? 0 : -1),
                        i -> rt.xiaomiSetSwimLength(i == 0 ? 1 : 2));
                sw.addView(xmSwimChoice.view);
                String note = adv.swimLength == 255
                        ? "当前为自定义泳池长度；选择 25 米 / 50 米会覆盖。"
                        : "按泳池长度校准游泳数据。";
                TextView hint = Ui.text(ctx, note, 12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                sw.addView(hint, hlp);
                addSubGroup(miscGroup, "泳池长度", sw);
            }
            if (miscGroup.getChildCount() > 0) addCard("运动", miscGroup);

            // 高级降噪与语音助手
            LinearLayout advNoise = Ui.column(ctx);
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_PERSONALIZED_NOISE, "个性化降噪", "针对个人耳道定制降噪");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION, "可听度自适应", "按环境自动调整可听度");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_SMART_NOISE, "智能降噪", "智能识别环境噪声");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_ASSISTANT_WAKE, "语音助手唤醒", "语音助手常驻唤醒");
            if (advNoise.getChildCount() > 0) addCard("高级降噪与语音助手", advNoise);
        }

        // ---- Tab 3: 信息 ------------------------------------------------------
        if (tabInfo) {
            buildFirmwareCard(true);
            LinearLayout ic = Ui.column(ctx);
            addSeparated(ic, Ui.kv(ctx, "名称", xs.displayName()));
            addSeparated(ic, Ui.kv(ctx, "协议", "小米 / Redmi / POCO"));
            addSeparated(ic, Ui.kv(ctx, "VID / PID", String.format(Locale.ROOT, "%04X / %04X", xs.vendor, xs.product)));
            addSeparated(ic, Ui.kv(ctx, "固件版本", xs.version == null || xs.version.isEmpty() ? "未上报" : xs.version));
            addSeparated(ic, Ui.kv(ctx, "序列号", xs.serial == null || xs.serial.isEmpty() ? "未上报" : xs.serial));
            addSeparated(ic, Ui.kv(ctx, "蓝牙地址", rt.address() == null ? "未知" : rt.address()));
            TextView note = Ui.text(ctx, "耳机数据只保存在本机；固件升级仅提供官方 App 指引。", 12, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.topMargin = Ui.dp(ctx, 6);
            ic.addView(note, nlp);
            addCard("设备信息", ic);
            addBatteryHistoryCard();
        }
    }

    private static int xiaomiBoolValue(PodRuntime.XiaomiState xs, int configId) {
        switch (configId) {
            case XiaomiProtocol.CONFIG_AUTO_ANSWER: return xs.autoAnswer;
            case XiaomiProtocol.CONFIG_DUAL_CONNECTION: return xs.dualConnection;
            case XiaomiProtocol.CONFIG_LOW_LATENCY: return xs.lowLatency;
            case XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME: return xs.adaptiveVolume;
            case XiaomiProtocol.CONFIG_AUTO_ANC: return xs.adaptiveNoise;
            case XiaomiProtocol.CONFIG_VIRTUAL_SURROUND: return xs.virtualSurround;
            case XiaomiProtocol.CONFIG_ADAPTIVE_SOUND: return xs.adv.adaptiveSound;
            case XiaomiProtocol.CONFIG_PROMPT_SOUNDS: return xs.adv.promptSounds;
            case XiaomiProtocol.CONFIG_PERSONALIZED_NOISE: return xs.adv.personalizedNoise;
            case XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION: return xs.adv.audibilityAdapt;
            case XiaomiProtocol.CONFIG_SMART_NOISE: return xs.adv.smartNoise;
            case XiaomiProtocol.CONFIG_ASSISTANT_WAKE: return xs.adv.assistantWake;
            default: return -1;
        }
    }

    /** Adds one Xiaomi CONFIG_* switch row when the device reported it; returns true when added. */
    private boolean addXiaomiAdvSwitch(LinearLayout col, PodRuntime.XiaomiState xs, int configId, String label, String sub) {
        int val = xiaomiBoolValue(xs, configId);
        if (val < 0) return false;
        View row = Ui.switchItem(ctx, label, sub, val == 1,
                on -> { if (!binding) rt.xiaomiSetConfigBool(configId, on); });
        xmAdvSwitches.put(configId, lastSwitch(row));
        addSeparated(col, row);
        return true;
    }

    private String xiaomiEqDeviceKey(PodRuntime.XiaomiState xs) {
        int bands = xs == null || xs.customEq == null ? 0 : xs.customEq.bandCount;
        return rt.address() + ":" + bands;
    }

    /** Drops every EQ draft/pending reference (device change, disconnect, or custom EQ unsupported). */
    private void resetXmEqState() {
        xmEqDeviceKey = null;
        xmEqDraft = null;
        xmEqDirty = false;
        xmEqStateSig = "";
        clearXmEqPending();
    }

    private void clearXmEqPending() {
        xmEqPending = false;
        xmEqPendingKind = 0;
        xmEqPendingFromSig = null;
        xmEqPendingTargetSig = null;
        xmEqPendingSnap = null;
        xmEqPendingUpdatedAt = 0;
        xmEqPendingAt = 0;
        xmEqErrorAtApply = "";
    }

    /** Copies the device's current EQ gains into the draft and syncs band sliders. */
    private void syncXmEqToDevice(PodRuntime.XiaomiState xs) {
        XiaomiProtocol.CustomEq eq = xs == null ? null : xs.customEq;
        if (eq == null || eq.gains == null) return;
        xmEqDraft = eq.gains.clone();
        if (xmEqBandSliders != null && xmEqBandSliders.length == xmEqDraft.length) {
            for (int i = 0; i < xmEqBandSliders.length; i++) {
                if (xmEqBandSliders[i] != null) xmEqBandSliders[i].bind(eq.clampGain(xmEqDraft[i]));
            }
        }
    }

    /** Single place that enables/disables custom EQ controls and picks the hint copy. */
    private void syncXmEqUi() {
        boolean pending = xmEqPending;
        if (xmEqApplyBtn != null) {
            xmEqApplyBtn.setEnabled(!pending);
            xmEqApplyBtn.setAlpha(pending ? 0.55f : 1f);
        }
        if (xmEqResetBtn != null) {
            xmEqResetBtn.setEnabled(!pending);
            xmEqResetBtn.setAlpha(pending ? 0.55f : 1f);
        }
        if (xmEqBandSliders != null) {
            for (Ui.Slider sl : xmEqBandSliders) {
                if (sl != null) sl.bar.setEnabled(!pending);
            }
        }
        if (xmEqHintView != null) {
            String hint;
            if (pending) {
                hint = xmEqPendingKind == XM_EQ_PENDING_RESET ? XM_EQ_HINT_RESETTING : XM_EQ_HINT_APPLYING;
            } else if (xmEqDirty) {
                hint = XM_EQ_HINT_DIRTY;
            } else {
                hint = XM_EQ_HINT_IDLE;
            }
            syncText(xmEqHintView, hint);
        }
    }

    /** Ends a pending apply/reset and snaps the draft to whatever the device currently reports. */
    private void finishXmEqPending(PodRuntime.XiaomiState xs, String sig, String hintOverride) {
        clearXmEqPending();
        xmEqDirty = false;
        xmEqStateSig = sig;
        syncXmEqToDevice(xs);
        syncXmEqUi();
        if (hintOverride != null) syncText(xmEqHintView, hintOverride);
    }

    private static String gainsSignature(int[] gains) {
        StringBuilder sb = new StringBuilder();
        if (gains != null) for (int g : gains) sb.append(g).append(',');
        return sb.toString();
    }

    private boolean eqBandsDragging() {
        if (xmEqBandSliders == null) return false;
        for (Ui.Slider s : xmEqBandSliders) if (s != null && s.isDragging()) return true;
        return false;
    }

    private static int callAnswerIndex(int code) {
        if (code == 5) return 1;
        if (code == 10) return 2;
        if (code == 15) return 3;
        if (code == 255) return 4;
        return 0;
    }

    private static int nextTouchAction(int current) {
        int[] actions = XiaomiProtocol.TOUCH_ACTIONS;
        for (int i = 0; i < actions.length; i++) {
            if (actions[i] == current) return actions[(i + 1) % actions.length];
        }
        return actions[0];
    }

    private LinearLayout xiaomiBatteryCol(int index, String label, int level, boolean charging) {
        LinearLayout col = Ui.column(ctx);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(ctx, label, 12, ctx.getColor(R.color.sub), false));
        LinearLayout valueRow = Ui.row(ctx);
        valueRow.setGravity(Gravity.CENTER);
        xmBatVal[index] = Ui.text(ctx, "--", 28, ctx.getColor(R.color.text), true);
        xmBatVal[index].setTypeface(Ui.font(600));
        valueRow.addView(xmBatVal[index]);
        xmBatIcons[index] = new BatteryIconView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 27), Ui.dp(ctx, 14));
        ilp.setMarginStart(Ui.dp(ctx, 5));
        valueRow.addView(xmBatIcons[index], ilp);
        col.addView(valueRow);
        xmBatHint[index] = Ui.text(ctx, "", 11, ctx.getColor(R.color.green), true);
        col.addView(xmBatHint[index]);
        return col;
    }

    private static String xiaomiSubline(PodRuntime.XiaomiState xs) {
        if (xs.version != null && !xs.version.isEmpty()) return "小米 / Redmi 耳机 · 固件 " + xs.version;
        return "小米 / Redmi 耳机";
    }

    private static int xiaomiPresetIndex(int preset) {
        for (int i = 0; i < XiaomiProtocol.COMMON_EQ_PRESETS.length; i++) {
            if (XiaomiProtocol.COMMON_EQ_PRESETS[i] == preset) return i;
        }
        return -1;
    }

    private void bindXiaomi(PodRuntime.Connection conn) {
        PodRuntime.XiaomiState xs = rt.xiaomi();
        if (xmStatus != null) {
            syncText(xmStatus, conn == PodRuntime.Connection.CONNECTING ? "正在连接小米耳机…" : "未连接");
        }
        syncText(xmName, xs.displayName());
        if (xmSub != null) {
            String sub = xiaomiSubline(xs);
            syncText(xmSub, sub);
            xmSub.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        }
        for (int i = 0; i < 3; i++) {
            if (xmBatVal[i] == null) continue;
            int level = i == 0 ? xs.left : i == 1 ? xs.right : xs.caseLevel;
            boolean chg = i == 0 ? xs.leftCharging : i == 1 ? xs.rightCharging : xs.caseCharging;
            syncText(xmBatVal[i], level >= 0 ? level + "%" : "--");
            syncText(xmBatHint[i], level >= 0 && chg ? "充电中" : "");
            if (xmBatIcons[i] != null) xmBatIcons[i].set(level, chg);
        }
        if (xmEar != null) syncText(xmEar, xs.inEarRaw >= 0 ? XiaomiProtocol.parseInEar(xs.inEarRaw).label() : "");
        if (xmError != null) {
            String err = xs.error == null ? "" : xs.error;
            syncText(xmError, err);
            xmError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (xmNoiseSeg != null && xs.noiseMode >= 0 && xs.noiseMode <= 2) xmNoiseSeg.select(xs.noiseMode);
        if (xmNoiseLevelSeg != null && xs.noiseMode > 0 && xs.noiseLevel >= 0) xmNoiseLevelSeg.select(XiaomiProtocol.noiseLevelIndex(xs.noiseMode, xs.noiseLevel));
        for (Map.Entry<Integer, AppleSwitch> e : xmAdvSwitches.entrySet()) {
            int v = xiaomiBoolValue(xs, e.getKey());
            if (v >= 0) syncSwitch(e.getValue(), v == 1);
        }
        for (int i = 0; i < XiaomiProtocol.TOUCH_SLOTS.length; i++) {
            if (xmTouchLeft[i] == null || xmTouchRight[i] == null) continue;
            int slot = XiaomiProtocol.TOUCH_SLOTS[i];
            int[] act = xs.touch(slot);
            String l = act == null ? "未设置" : XiaomiProtocol.touchActionShort(act[0]);
            String rtext = act == null ? "未设置" : XiaomiProtocol.touchActionShort(act[1]);
            syncText(xmTouchLeft[i], "左：" + l);
            syncText(xmTouchRight[i], "右：" + rtext);
        }
        if (xmEqChoice != null) xmEqChoice.setSelected(xiaomiPresetIndex(xs.eqPreset));
        PodRuntime.XiaomiAdvanced adv = xs.adv;
        if (xmSceneChoice != null) xmSceneChoice.setSelected(adv.sceneMode);
        if (xmSpatialChoice != null) xmSpatialChoice.setSelected(adv.spatialMode);
        if (xmImmersionChoice != null) xmImmersionChoice.setSelected(adv.immersion);
        if (xmCallAnswerChoice != null) xmCallAnswerChoice.setSelected(callAnswerIndex(adv.callAnswer));
        if (xmDialogueChoice != null) xmDialogueChoice.setSelected(adv.dialogueDuration);
        for (int k = 0; k < 3; k++) {
            Ui.Slider sl = xmCaseSoundSliders[k];
            if (sl != null && !sl.isDragging() && adv.caseVolumes[k] >= 0 && adv.caseSteps[k] >= 1) {
                sl.bind(Math.max(0, Math.min(adv.caseSteps[k] - 1, adv.caseVolumes[k])));
            }
        }
        if (xs.customEq != null) {
            String sig = gainsSignature(xs.customEq.gains);
            if (xmEqPending) {
                // Pending apply/reset: keep the user's draft until the device confirms or fails.
                long now = System.currentTimeMillis();
                boolean snapshotAdvanced = xs != xmEqPendingSnap && xs.updatedAt != xmEqPendingUpdatedAt;
                boolean wroteError = xs != xmEqPendingSnap && sig.equals(xmEqPendingFromSig)
                        && xs.error != null && xs.error.contains("均衡");
                if (sig.equals(xmEqPendingTargetSig)) {
                    finishXmEqPending(xs, sig, null);
                } else if (snapshotAdvanced || !sig.equals(xmEqPendingFromSig)) {
                    finishXmEqPending(xs, sig, null);
                } else if (wroteError) {
                    finishXmEqPending(xs, sig, null);
                } else if (now - xmEqPendingAt > XM_EQ_PENDING_TIMEOUT_MS) {
                    finishXmEqPending(xs, sig, XM_EQ_HINT_TIMEOUT);
                }
                // Otherwise keep pending state; never overwrite draft/sliders while waiting.
            } else if (xmEqBandSliders != null && xmEqBandSliders.length == xs.customEq.bandCount) {
                if (!sig.equals(xmEqStateSig) && !eqBandsDragging()) {
                    xmEqStateSig = sig;
                    if (!xmEqDirty) syncXmEqToDevice(xs);
                }
            }
        }
        if (adv.spatialAudioRaw >= 0) {
            if (xmSpatialAudioSwitch != null) syncSwitch(xmSpatialAudioSwitch, XiaomiProtocol.spatialAudioEnabled(adv.spatialAudioRaw));
            if (xmHeadTrackingSwitch != null) syncSwitch(xmHeadTrackingSwitch, XiaomiProtocol.spatialHeadTracking(adv.spatialAudioRaw));
            if (xmSpatialPrefChoice != null) xmSpatialPrefChoice.setSelected(Math.min(1, XiaomiProtocol.spatialAudioPreference(adv.spatialAudioRaw)));
        }
        if (xmPersonalSpatialSwitch != null) syncSwitch(xmPersonalSpatialSwitch, adv.personalSpatialOn == 1);
        if (xmSwimChoice != null) xmSwimChoice.setSelected(adv.swimLength == 2 ? 1 : (adv.swimLength == 1 ? 0 : -1));
        if (adv.cycleLeft >= 0 && adv.cycleRight >= 0) {
            int[] bits = {1, 2, 4};
            for (int side = 0; side < 2; side++) {
                int mask = side == 0 ? adv.cycleLeft : adv.cycleRight;
                for (int j = 0; j < 3; j++) {
                    if (xmCycleChips[side][j] != null) Ui.styleChip(xmCycleChips[side][j], (mask & bits[j]) != 0);
                }
            }
        }
        if (xmPromptVolSlider != null && !xmPromptVolSlider.isDragging() && adv.promptVolume >= 0) {
            xmPromptVolSlider.bind(adv.promptVolume);
        }
        if (xmFitStatus != null) {
            String status;
            if (adv.fitRunning) status = "正在测量中，请保持双耳佩戴…";
            else if (adv.fitLeft < 0 && adv.fitRight < 0) status = "尚未测试";
            else status = "测量完成";
            syncText(xmFitStatus, status);
            syncText(xmFitLeft, "左耳：" + XiaomiProtocol.fitResultName(adv.fitLeft));
            syncText(xmFitRight, "右耳：" + XiaomiProtocol.fitResultName(adv.fitRight));
            if (xmFitBtn != null) {
                Ui.styleButton(ctx, xmFitBtn, adv.fitRunning ? "停止测试" : "开始贴合度测试", !adv.fitRunning);
            }
        }
        if (xmFindBtn != null) {
            Ui.styleButton(ctx, xmFindBtn, xs.ringing ? "停止响铃" : "查找耳机（响铃）", !xs.ringing);
        }
        bindFirmwareCard();
        bindBatteryHistory();
        bindMediaInfo();
    }

    // ---- firmware update card ----------------------------------------------
    private void buildFirmwareCard(boolean xiaomi) {
        fwIsXiaomi = xiaomi;
        LinearLayout col = Ui.column(ctx);
        fwStatus = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), true);
        col.addView(fwStatus);
        fwDetail = Ui.text(ctx, "", 13, ctx.getColor(R.color.sub), false);
        fwDetail.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Ui.dp(ctx, 4);
        col.addView(fwDetail, dlp);
        LinearLayout row = Ui.row(ctx);
        row.setPadding(0, Ui.dp(ctx, 8), 0, 0);
        fwButton = Ui.button(ctx, "检查固件更新", false);
        Ui.clickable(fwButton, () -> rt.checkFirmwareUpdates());
        row.addView(fwButton);
        fwMsg = Ui.text(ctx, "", 12, ctx.getColor(R.color.text3), false);
        fwMsg.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams mlp = Ui.weight();
        mlp.setMarginStart(Ui.dp(ctx, 10));
        row.addView(fwMsg, mlp);
        col.addView(row);
        LinearLayout row2 = Ui.row(ctx);
        row2.setPadding(0, Ui.dp(ctx, 8), 0, 0);
        fwDetailsBtn = Ui.button(ctx, "固件详情", false);
        Ui.clickable(fwDetailsBtn, () -> showFirmwareDetailsDialog(fwIsXiaomi));
        row2.addView(fwDetailsBtn);
        fwGuideBtn = Ui.button(ctx, "升级指引", false);
        Ui.clickable(fwGuideBtn, () -> showFirmwareGuideDialog(fwIsXiaomi));
        LinearLayout.LayoutParams glp = Ui.wrap();
        glp.setMarginStart(Ui.dp(ctx, 8));
        row2.addView(fwGuideBtn, glp);
        if (xiaomi) {
            fwOpenAppBtn = Ui.button(ctx, "打开小米耳机", false);
            Ui.clickable(fwOpenAppBtn, () -> openVendorApp(Brands.Brand.XIAOMI));
            LinearLayout.LayoutParams olp = Ui.wrap();
            olp.setMarginStart(Ui.dp(ctx, 8));
            row2.addView(fwOpenAppBtn, olp);
        }
        col.addView(row2);
        addCard("固件更新", col);
    }

    private void showFirmwareDetailsDialog(boolean xiaomi) {
        Firmware.Result r = xiaomi ? rt.xiaomiFirmwareResult() : rt.appleFirmwareResult();
        StringBuilder sb = new StringBuilder();
        sb.append("当前固件：").append(r.current == null || r.current.isEmpty() ? "未上报" : r.current);
        if (r.latest != null) sb.append("\n目录最新：").append(r.latest);
        if (r.source != null) sb.append("\n来源：").append(r.source);
        if (r.note != null && !r.note.isEmpty()) sb.append("\n说明：").append(r.note);
        if (xiaomi) {
            List<Firmware.XiaomiEntry> entries = rt.xiaomiFirmwareEntries();
            sb.append("\n\n匹配目录条目（").append(entries.size()).append("）：");
            if (entries.isEmpty()) {
                sb.append("\n• 暂无匹配条目，请点击“检查固件更新”刷新在线目录。");
            } else {
                for (Firmware.XiaomiEntry e : entries) {
                    sb.append("\n• 版本 ").append(e.version);
                    if (e.region != null && !e.region.isEmpty()) sb.append(" · 区域 ").append(e.region);
                }
            }
            sb.append("\n\n说明：以上目录来自社区维护的 MiBudsM8 固件版本索引，仅用于版本对照；社区索引与 MD5 不能证明固件经过厂商签名或授权，本应用不提供固件下载、不解压也不刷写。请打开「小米耳机」官方 App 完成升级。");
            showFirmwareDialog("小米固件详情", sb.toString(), "", "", "", Brands.Brand.XIAOMI);
        } else {
            sb.append("\n官方支持页：").append(Firmware.APPLE_FW_PAGE);
            sb.append("\n\n升级方式：AirPods / Beats 固件由 iOS / iPadOS / macOS 或 Android 系统在后台自动推送（连接并充电时）。安卓上没有官方手动刷写通道，本应用只检查目录版本并提示，不执行刷写。若长时间未更新，可参考 Apple 官方支持页。");
            showFirmwareDialog("AirPods 固件详情", sb.toString(), Firmware.APPLE_FW_PAGE, "复制支持页链接", "打开官方支持页", null);
        }
    }

    private void showFirmwareGuideDialog(boolean xiaomi) {
        Brands.Brand brand = xiaomi ? Brands.Brand.XIAOMI : Brands.Brand.APPLE;
        String current = xiaomi ? rt.xiaomi().version : rt.state().firmwareVersion();
        String body = firmwareGuideBody(brand, current);
        if (xiaomi) {
            body += "\n\n官方 App：小米耳机（包名 com.mi.earphone）。点击下方按钮可直接打开已安装的官方 App。";
        } else {
            body += "\n\n官方支持页：" + Firmware.APPLE_FW_PAGE;
        }
        showFirmwareDialog("固件升级指引", body, "", "", "", xiaomi ? Brands.Brand.XIAOMI : null);
    }

    private void showFirmwareDialog(String title, String body, String link, String copyLabel, String openLabel,
                                    Brands.Brand appBrand) {
        ScrollView sv = new ScrollView(ctx);
        int pad = Ui.dp(ctx, 18);
        sv.setPadding(pad, pad / 2, pad, 0);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView tv = Ui.text(ctx, body, 13, ctx.getColor(R.color.text), false);
        tv.setLineSpacing(0f, 1.3f);
        sv.addView(tv);
        AlertDialog.Builder b = new AlertDialog.Builder(ctx).setTitle(title).setView(sv);
        if (link != null && !link.isEmpty()) {
            b.setPositiveButton(openLabel, (d, w) -> openExternalLink(link));
            b.setNeutralButton(copyLabel, (d, w) -> copyFirmwareText(link, copyLabel.replace("复制", "")));
            b.setNegativeButton("关闭", null);
        } else if (appBrand != null && Brands.officialAppPackages(appBrand).length > 0) {
            b.setPositiveButton("打开官方 App", (d, w) -> openVendorApp(appBrand));
            b.setNegativeButton("关闭", null);
        } else {
            b.setPositiveButton("关闭", null);
        }
        AlertDialog dialog = b.create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
    }

    private void openVendorApp(Brands.Brand brand) {
        try {
            PackageManager pm = ctx.getPackageManager();
            for (String pkg : Brands.officialAppPackages(brand)) {
                Intent i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    host.toast("已打开" + Brands.officialAppName(brand) + "，请按应用内指引升级");
                    return;
                }
            }
            host.toast("未安装「" + Brands.officialAppName(brand) + "」，请先在官方应用商店安装");
        } catch (Throwable t) {
            host.toast("无法打开官方 App");
        }
    }

    private void openExternalLink(String link) {
        try {
            if (link == null || !(link.startsWith("https://") || link.startsWith("http://"))) return;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            host.toast("无法打开链接，请复制后在浏览器访问");
        }
    }

    private void copyFirmwareText(String text, String label) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TingLan", text));
            host.toast("已复制" + label);
        } catch (Throwable t) {
            host.toast("复制失败");
        }
    }

    private void bindFirmwareCard() {
        if (fwStatus == null) return;
        Firmware.Result r = fwIsXiaomi ? rt.xiaomiFirmwareResult() : rt.appleFirmwareResult();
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
            case UNKNOWN:
            default:
                title = "暂无固件目录数据";
                color = R.color.sub;
                break;
        }
        syncText(fwStatus, title);
        fwStatus.setTextColor(ctx.getColor(color));
        StringBuilder sb = new StringBuilder();
        sb.append("当前固件：").append(r.current == null || r.current.isEmpty() ? "未上报" : r.current);
        if (r.latest != null) sb.append("\n目录版本：").append(r.latest);
        if (r.note != null && !r.note.isEmpty()) sb.append("\n说明：").append(r.note);
        if (r.source != null) sb.append("\n来源：").append(r.source);
        if (rt.firmwareCheckedAt() > 0) sb.append("\n上次检查：").append(formatCheckedAt(rt.firmwareCheckedAt()));
        syncText(fwDetail, sb.toString());
        boolean busy = rt.firmwareBusy();
        Ui.styleButton(ctx, fwButton, busy ? "检查中…" : "检查固件更新", false);
        fwButton.setEnabled(!busy);
        fwButton.setAlpha(busy ? 0.55f : 1f);
        String msg = rt.firmwareMessage();
        if (msg == null) msg = "";
        syncText(fwMsg, msg);
    }

    private static String formatCheckedAt(long t) {
        try {
            return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new java.util.Date(t));
        } catch (Throwable e) {
            return "";
        }
    }

    private LinearLayout batteryCol(int index, String label) {
        LinearLayout col = Ui.column(ctx);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(ctx, label, 12, ctx.getColor(R.color.sub), false));
        LinearLayout valueRow = Ui.row(ctx);
        valueRow.setGravity(Gravity.CENTER);
        batteryVal[index] = Ui.text(ctx, "--", 28, ctx.getColor(R.color.text), true);
        batteryVal[index].setTypeface(Ui.font(600));
        valueRow.addView(batteryVal[index]);
        batteryIcons[index] = new BatteryIconView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 27), Ui.dp(ctx, 14));
        ilp.setMarginStart(Ui.dp(ctx, 5));
        valueRow.addView(batteryIcons[index], ilp);
        col.addView(valueRow);
        batteryHint[index] = Ui.text(ctx, "", 11, ctx.getColor(R.color.green), true);
        col.addView(batteryHint[index]);
        return col;
    }

    private static boolean hasHeadGestures(Session.State st) {
        return st.supports(Models.CAP_HEAD_GESTURES) || st.model() == null;
    }

    private static int selectedModeIndex(Session.State st) {
        int mode = st.listeningMode();
        for (Controls.ListeningMode m : Controls.ListeningMode.values()) {
            if (m.value == mode) return m.value - 1;
        }
        return -1;
    }

    // ---- bind (in place) ---------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        if (conn != PodRuntime.Connection.CONNECTED) {
            bindDisconnected(conn);
            return;
        }
        if (rt.thirdPartyMode()) {
            bindThirdParty(conn);
            return;
        }
        if (rt.xiaomiMode()) {
            bindXiaomi(conn);
            return;
        }
        syncText(nameView, st.name());
        if (subView != null) {
            String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                    st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null);
            syncText(subView, subline);
            subView.setVisibility(subline.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (st.batterySingle != null) {
            bindBattery(0, st.batterySingle.level, st.batterySingle.status == 1);
        } else if (st.hasBattery()) {
            bindBattery(0, st.batteryLeft != null ? st.batteryLeft.level : -1, st.batteryLeft != null && st.batteryLeft.status == 1);
            bindBattery(1, st.batteryRight != null ? st.batteryRight.level : -1, st.batteryRight != null && st.batteryRight.status == 1);
            bindBattery(2, st.batteryCase != null ? st.batteryCase.level : -1, st.batteryCase != null && st.batteryCase.status == 1);
        }
        if (earView != null) syncText(earView, earLabel(st.earSummary()));

        if (modeSeg != null) {
            int mask = st.listeningModeSet();
            for (int i = 0; i < 4; i++) {
                int bit = 1 << i;
                boolean allowed = mask == 0 || (mask & bit) != 0;
                modeSeg.setSegmentEnabled(i, allowed);
            }
            int idx = selectedModeIndex(st);
            if (idx >= 0) modeSeg.select(idx);
        }
        if (strengthSlider != null) strengthSlider.bind(st.byteValue(Controls.AUTO_ANC_STRENGTH) != null ? st.byteValue(Controls.AUTO_ANC_STRENGTH) : 65);
        if (allowOffSwitch != null) syncSwitch(allowOffSwitch, Boolean.TRUE.equals(st.toggle(Controls.ALLOW_OFF_OPTION)));
        for (Map.Entry<Integer, AppleSwitch> e : toggleSwitches.entrySet()) {
            Boolean v = st.toggle(e.getKey());
            if (v != null) syncSwitch(e.getValue(), v);
        }
        if (hpLevelSlider != null) hpLevelSlider.bind(st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) != null ? st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) : 100);
        if (headGestureSwitch != null) syncSwitch(headGestureSwitch, rt.headGestures());
        if (headGestureStatus != null) {
            String status = rt.gestureStatus();
            if (status == null || status.isEmpty()) status = rt.callState() == 1 ? "检测到来电，等待手势…" : "";
            syncText(headGestureStatus, status);
            headGestureStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        }
        bindBatteryHistory();
        if (findActive && findLabel != null && signalBars != null) {
            String scanErr = rt.scanError();
            if (scanErr != null && !scanErr.isEmpty()) {
                syncText(findLabel, scanErr);
                signalBars.setBars(0);
            } else {
                syncText(findLabel, signalLabel(rt.scanRssi(), rt.scanRssiAt()));
                signalBars.setBars(signalBars(rt.scanRssi(), rt.scanRssiAt()));
            }
        }
        if (earAutoSwitch != null) syncSwitch(earAutoSwitch, rt.earAuto());
        bindHeartRate(st);
        bindFirmwareCard();
        bindMediaInfo();
    }

    private void bindBattery(int index, int level, boolean charging) {
        if (batteryVal[index] != null) syncText(batteryVal[index], level >= 0 ? level + "%" : "--");
        if (batteryHint[index] != null) syncText(batteryHint[index], charging ? "充电中" : "");
        if (batteryIcons[index] != null) batteryIcons[index].set(level, charging);
    }

    private static String audioStatusLabel(int status) {
        switch (status & 0xFF) {
            case 0: return "空闲";
            case 1: return "通话中";
            case 2: return "播放媒体";
            default: return "状态 " + (status & 0xFF);
        }
    }

    private static int signalBars(int rssi, long at) {
        if (at == 0 || System.currentTimeMillis() - at > 10000) return 0;
        if (rssi >= -55) return 5;
        if (rssi >= -65) return 4;
        if (rssi >= -75) return 3;
        if (rssi >= -85) return 2;
        return rssi == 0 ? 0 : 1;
    }

    private static String signalLabel(int rssi, long at) {
        if (at == 0 || rssi == 0 || System.currentTimeMillis() - at > 10000) return "搜索中…";
        String word;
        if (rssi >= -55) word = "非常近";
        else if (rssi >= -65) word = "很近";
        else if (rssi >= -75) word = "较近";
        else if (rssi >= -85) word = "有点远";
        else word = "很远";
        return word + "（" + rssi + " dBm）";
    }
}
