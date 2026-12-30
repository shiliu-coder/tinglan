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
import android.text.TextUtils;
import android.util.TypedValue;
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
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Firmware;
import com.podbridge.app.core.FirmwareTimeline;
import com.podbridge.app.core.HeartRate;
import com.podbridge.app.core.Messages;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.ThirdPartyInfo;
import com.podbridge.app.core.XiaomiProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Control page「当前耳机」: one unified connecting card, a matrix-gated device skeleton
 * card (monogram, name, model · firmware, rename, L readouts, meta, capability line)
 * and sections generated from {@link CapabilityMatrix#sectionsFor}: AirPods common/health/info,
 * Xiaomi common/audio/advanced/info, third-party common/info, Beats PB2 common/health.
 * Every card is gated by {@code CapabilityMatrix.display/readout} + runtime facts and
 * labelled with a {@link StatusBadge} when unverified / simulator / read-only.
 */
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
    private static final int MONOGRAM_DP = 28;
    private static final int CAP_LINE_HEIGHT_DP = 24;

    // retained widgets (reassigned on rebuild)
    private TextView statusMsg, statusSub, statusBtn, statusBtn2, statusError;
    // Shared connected-device skeleton card (monogram, name, subline, L readouts, meta, capability line)
    private TextView skelMonogram, nameView, subView, metaView, capLineView, skelError;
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
    private TextView xmFindBtn;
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
    /** Stable control-page section ids (single source: CapabilityMatrix.sectionsFor). */
    private static final String SEG_COMMON = CapabilityMatrix.SECTION_COMMON;
    private static final String SEG_HEALTH = "health";
    private static final String SEG_INFO = "info";
    private static final String SEG_AUDIO = "audio";
    private static final String SEG_ADVANCED = "advanced";
    /** Current section id; survives rebuilds and family upgrades when still valid. */
    private String deviceSectionId = SEG_COMMON;
    /** Section ids rendered by the current segmented control, in display order. */
    private String[] deviceSectionIds = {SEG_COMMON};
    private SegmentedControl deviceSeg;
    private String lastDeviceContext = "";

    // OPPO / HUAWEI / vivo / generic third-party page
    private TextView tpRefreshBtn, tpGuide, tpInfo;

    // Firmware update card (AirPods or Xiaomi, one per page build)
    private boolean fwIsXiaomi;
    private TextView fwStatus, fwDetail, fwMsg, fwButton, fwDetailsBtn, fwGuideBtn, fwOpenAppBtn;
    private TextView fwTimeline, fwPendingView, fwLogView, fwConfirmBtn, fwClearLogBtn;
    private TextView fwOtaInfo, fwOtaStaged, fwOtaStatus, fwDownloadBtn, fwPickBtn, fwStartBtn, fwClearFileBtn, fwStartHint;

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

    // ---- capability gates (R1) ---------------------------------------------
    /** Whether a writable control / data surface may render for the connected family. */
    private boolean capabilityDisplay(CapabilityMatrix.Capability cap, boolean runtime) {
        return CapabilityMatrix.display(rt.family(), cap, runtime);
    }

    /** Battery numbers may render only when the matrix allows a readout for this family. */
    private boolean batteryReadoutAllowed() {
        return CapabilityMatrix.readout(rt.family(), CapabilityMatrix.Capability.BATTERY);
    }

    /** Read-only firmware info (AirPods / Xiaomi / third-party) may show; Beats/UNKNOWN may not. */
    private boolean firmwareInfoAllowed() {
        CapabilityMatrix.Family fam = rt.family();
        return CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.FIRMWARE);
    }

    /** Health tab exists only when the heart-rate capability is displayable for this family + runtime. */
    private boolean healthTabAllowed(Session.State st) {
        boolean runtime = PodRuntime.heartRateSupported(st) || PodRuntime.heartRateBleDevice(st);
        return CapabilityMatrix.display(rt.family(), CapabilityMatrix.Capability.HEART_RATE, runtime);
    }

    /** Matrix status of a capability for the currently connected family. */
    private CapabilityMatrix.Status statusOf(CapabilityMatrix.Capability cap) {
        return CapabilityMatrix.cell(rt.family(), cap).status;
    }

    private static CapabilityMatrix.Status xiaomiExtraStatus(String key) {
        CapabilityMatrix.ExtraGroup g = CapabilityMatrix.xiaomiExtra(key);
        return g == null ? CapabilityMatrix.Status.PENDING : g.status;
    }

    /** Badges are shown for unverified / simulator / read-only / unsupported section headers (CAP-05 ⑦). */
    private static boolean showsStatusBadge(CapabilityMatrix.Status status) {
        return status == CapabilityMatrix.Status.PENDING
                || status == CapabilityMatrix.Status.SIMULATOR
                || status == CapabilityMatrix.Status.READ_ONLY
                || status == CapabilityMatrix.Status.UNSUPPORTED;
    }

    /**
     * Section card whose header carries the capability status badge on the right
     * (12sp {@link StatusBadge}) so unverified / simulator / read-only sections are
     * labelled without relying on colour alone.
     */
    private LinearLayout addDeviceCard(String title, CapabilityMatrix.Status status, View content) {
        boolean hasTitle = title != null && !title.isEmpty();
        if (hasTitle) {
            LinearLayout header = Ui.row(ctx);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setMinimumHeight(Tokens.space(ctx, Tokens.SPACE_24));
            header.setPadding(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_12),
                    Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
            TextView tv = Ui.text(ctx, title, Tokens.SP_13, ctx.getColor(R.color.sub), false);
            header.addView(tv, Ui.weight());
            if (showsStatusBadge(status)) header.addView(StatusBadge.of(ctx, status));
            container.addView(header, Ui.matchWrap());
        }
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_12);
        card.addView(content, Ui.matchWrap());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), hasTitle ? 0 : Tokens.space(ctx, Tokens.SPACE_12),
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
        container.addView(card, lp);
        return card;
    }

    /**
     * Collapsible section card with the same header chrome as {@link #addDeviceCard}
     * plus a chevron that rotates 180ms (Motion.DUR_RELEASE) when expanded/collapsed.
     */
    private void addFoldCard(String title, CapabilityMatrix.Status status, View content,
                             String stateKey, boolean defaultExpanded) {
        boolean expanded = foldState.containsKey(stateKey)
                ? Boolean.TRUE.equals(foldState.get(stateKey)) : defaultExpanded;
        LinearLayout header = Ui.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        header.setPadding(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_12),
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8));
        TextView tv = Ui.text(ctx, title, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        tv.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        header.addView(tv, Ui.weight());
        if (showsStatusBadge(status)) {
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
            header.addView(StatusBadge.of(ctx, status), blp);
        }
        TextView chevron = Ui.text(ctx, "›", Tokens.SP_17, ctx.getColor(R.color.sub), false);
        chevron.setIncludeFontPadding(false);
        chevron.setGravity(Gravity.CENTER);
        chevron.setRotation(expanded ? 90f : 0f);
        header.addView(chevron);
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_12);
        content.setVisibility(View.VISIBLE);
        card.addView(content, Ui.matchWrap());
        card.setVisibility(expanded ? View.VISIBLE : View.GONE);
        header.setContentDescription(title + (expanded ? "，已展开，点按收起" : "，已折叠，点按展开"));
        Ui.clickable(header, () -> {
            boolean next = card.getVisibility() != View.VISIBLE;
            card.setVisibility(next ? View.VISIBLE : View.GONE);
            foldState.put(stateKey, next);
            float target = next ? 90f : 0f;
            if (Motion.enabled(ctx)) {
                chevron.animate().rotation(target)
                        .setDuration(Motion.duration(ctx, Motion.DUR_RELEASE))
                        .setInterpolator(Motion.interpolator()).start();
            } else {
                chevron.animate().cancel();
                chevron.setRotation(target);
            }
            header.setContentDescription(title + (next ? "，已展开，点按收起" : "，已折叠，点按展开"));
        });
        container.addView(header);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), 0,
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
        container.addView(card, lp);
    }

    /** Row for capabilities the matrix marks unsupported: reason + route to the vendor app. */
    private View unavailableRow(String title, String reason, CapabilityMatrix.Status status, Runnable onClick) {
        LinearLayout row = Ui.row(ctx);
        row.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        row.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, Tokens.space(ctx, Tokens.SPACE_8));
        LinearLayout left = Ui.column(ctx);
        left.addView(Ui.text(ctx, title, Tokens.SP_15, ctx.getColor(R.color.text), false));
        TextView sub = Ui.text(ctx, reason, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.15f);
        left.addView(sub);
        row.addView(left, Ui.weight());
        if (status != null && showsStatusBadge(status)) {
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(StatusBadge.of(ctx, status), blp);
        }
        TextView arrow = Ui.text(ctx, "›", Tokens.SP_17, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams alp = Ui.wrap();
        alp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        row.addView(arrow, alp);
        if (onClick != null) {
            row.setContentDescription(title + "：" + reason + "，点按打开官方 App");
            Ui.clickable(row, onClick);
        }
        return row;
    }

    /** Capability summary line for the skeleton card (12sp text3, 24dp high, tappable). */
    private String capabilityLine() {
        CapabilityMatrix.Family fam = rt.family();
        CapabilityMatrix.Capability[] caps = {
                CapabilityMatrix.Capability.BATTERY,
                CapabilityMatrix.Capability.NOISE,
                CapabilityMatrix.Capability.FIND,
                CapabilityMatrix.Capability.MEDIA,
        };
        StringBuilder sb = new StringBuilder();
        for (CapabilityMatrix.Status status : CapabilityMatrix.Status.values()) {
            List<String> group = new ArrayList<>();
            for (CapabilityMatrix.Capability cap : caps) {
                if (CapabilityMatrix.cell(fam, cap).status == status) group.add(cap.label);
            }
            if (group.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(String.join("·", group)).append(' ').append(status.label);
        }
        return sb.length() == 0 ? "" : sb.append(" ›").toString();
    }

    private Brands.Brand vendorForFamily(CapabilityMatrix.Family fam) {
        if (fam == CapabilityMatrix.Family.XIAOMI) return Brands.Brand.XIAOMI;
        if (fam == CapabilityMatrix.Family.AIRPODS_PRO3 || fam == CapabilityMatrix.Family.AIRPODS_OTHER
                || fam == CapabilityMatrix.Family.BEATS_POWERBEATS_PRO2
                || fam == CapabilityMatrix.Family.BEATS_OTHER) {
            return Brands.Brand.APPLE;
        }
        return Brands.Brand.OTHER;
    }

    private Brands.Brand currentVendorBrand() {
        if (rt.thirdPartyMode()) return rt.thirdPartyBrand();
        if (rt.xiaomiMode()) return Brands.Brand.XIAOMI;
        return vendorForFamily(rt.family());
    }

    private void addCapabilityRows(LinearLayout content, CapabilityMatrix.Family fam, Brands.Brand vendor) {
        List<CapabilityMatrix.Capability> ordered = new ArrayList<>();
        ordered.add(CapabilityMatrix.Capability.CONNECTION);
        for (CapabilityMatrix.Capability cap : CapabilityMatrix.Capability.values()) {
            if (cap == CapabilityMatrix.Capability.CONNECTION) continue;
            if (CapabilityMatrix.cell(fam, cap).status != CapabilityMatrix.Status.UNSUPPORTED) ordered.add(cap);
        }
        for (CapabilityMatrix.Capability cap : CapabilityMatrix.Capability.values()) {
            if (cap == CapabilityMatrix.Capability.CONNECTION) continue;
            if (CapabilityMatrix.cell(fam, cap).status == CapabilityMatrix.Status.UNSUPPORTED) ordered.add(cap);
        }
        for (CapabilityMatrix.Capability cap : ordered) {
            CapabilityMatrix.Cell cell = CapabilityMatrix.cell(fam, cap);
            LinearLayout row = Ui.column(ctx);
            row.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
            row.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, Tokens.space(ctx, Tokens.SPACE_8));
            LinearLayout top = Ui.row(ctx);
            TextView name = Ui.text(ctx, cap.label, Tokens.SP_13, ctx.getColor(R.color.text), true);
            name.setIncludeFontPadding(false);
            top.addView(name);
            StatusBadge badge = StatusBadge.of(ctx, cell.status);
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            top.addView(badge, blp);
            row.addView(top);
            TextView note = Ui.text(ctx, cell.note, Tokens.SP_12, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            row.addView(note, nlp);
            if (cell.status == CapabilityMatrix.Status.UNSUPPORTED) {
                TextView path = Ui.text(ctx, "官方 App 路径 ›", Tokens.SP_12, Ui.accentColor(ctx), true);
                Ui.clickable(path, () -> openVendorApp(vendor));
                LinearLayout.LayoutParams plp = Ui.wrap();
                plp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                row.addView(path, plp);
            }
            content.addView(row);
            content.addView(Ui.divider(ctx));
        }
    }

    private void showCapabilityPanel() {
        boolean connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        String title = connected ? connectingName() + "在听澜能做什么" : "听澜能做什么";
        LinearLayout content = Ui.column(ctx);
        Tokens.pad(content, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16);
        if (connected) {
            addCapabilityRows(content, rt.family(), currentVendorBrand());
        } else {
            TextView intro = Ui.text(ctx,
                    "先查后控：连接前先看清楚每个品牌能做什么、不能做什么；不确定的会说明，不会假装能用。",
                    Tokens.SP_13, ctx.getColor(R.color.sub), false);
            intro.setLineSpacing(0f, 1.25f);
            content.addView(intro);
            for (CapabilityMatrix.Family fam : CapabilityMatrix.Family.values()) {
                TextView header = Ui.text(ctx, fam.label, Tokens.SP_17, ctx.getColor(R.color.text), true);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_16);
                content.addView(header, hlp);
                addCapabilityRows(content, fam, vendorForFamily(fam));
            }
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setFillViewport(true);
        sv.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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

    /**
     * Compatibility adapter for positional callers (Home / Settings quick links):
     * maps the index to the current section ids. Out-of-range indexes fall back to common.
     */
    public void setDeviceTab(int index) {
        String target = SEG_COMMON;
        String[] ids = deviceSectionIds;
        if (index >= 0 && ids != null && index < ids.length) target = ids[index];
        setDeviceSection(target);
    }

    /** Routes a requested section id; ids unavailable for the current state fall back to common. */
    public void setDeviceSection(String id) {
        String requested = id == null ? "" : id.trim();
        String resolved = SEG_COMMON;
        if (!requested.isEmpty() && rt.connection() == PodRuntime.Connection.CONNECTED) {
            for (String candidate : sectionIds(rt.state())) {
                if (candidate.equals(requested)) {
                    resolved = requested;
                    break;
                }
            }
        }
        applyDeviceSection(resolved, true);
    }

    /** Non-first control sections consume back to common (top of page); common yields to host. */
    @Override
    public boolean onBack() {
        if (rt.connection() == PodRuntime.Connection.CONNECTED && !SEG_COMMON.equals(deviceSectionId)) {
            applyDeviceSection(SEG_COMMON, false);
            return true;
        }
        return false;
    }

    private void applyDeviceSection(String id, boolean findAware) {
        final String target = id == null ? SEG_COMMON : id;
        deviceSectionId = target;
        themeChanged();
        if (Motion.enabled(ctx)) {
            container.setAlpha(0f);
            container.setTranslationY(Tokens.space(ctx, Tokens.SPACE_12));
            container.animate().alpha(1f).translationY(0f)
                    .setDuration(Motion.duration(ctx, Motion.DUR_STANDARD))
                    .setInterpolator(Motion.interpolator()).start();
        } else {
            container.animate().cancel();
            container.setAlpha(1f);
            container.setTranslationY(0f);
        }
        scroll.post(() -> {
            try {
                if (findAware && SEG_COMMON.equals(target) && rt.isFinding()
                        && !rt.xiaomiMode() && !rt.thirdPartyMode() && findCardView != null) {
                    scroll.smoothScrollTo(0, Math.max(0, findCardView.getTop() - Ui.dp(ctx, 56)));
                } else {
                    scroll.scrollTo(0, 0);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    /**
     * Stable section ids for the connected device, gated by runtime so no empty section
     * is ever rendered (e.g. health only when heart rate is available for this family).
     */
    private String[] sectionIds(Session.State st) {
        boolean apple = !rt.xiaomiMode() && !rt.thirdPartyMode();
        boolean healthAllowed = apple && healthTabAllowed(st);
        boolean infoAllowed = !apple || infoTabAllowed(st);
        List<String> out = new ArrayList<>();
        for (String id : CapabilityMatrix.sectionsFor(rt.family())) {
            if (SEG_HEALTH.equals(id) && !healthAllowed) continue;
            if (SEG_INFO.equals(id) && !infoAllowed) continue;
            if (rt.family() == CapabilityMatrix.Family.XIAOMI) {
                if (SEG_AUDIO.equals(id) && !xiaomiAudioAvailable(rt.xiaomi())) continue;
                if (SEG_ADVANCED.equals(id) && !xiaomiAdvancedAvailable(rt.xiaomi())) continue;
            }
            out.add(id);
        }
        if (out.isEmpty()) out.add(SEG_COMMON);
        return out.toArray(new String[0]);
    }

    private boolean infoTabAllowed(Session.State st) {
        return capabilityDisplay(CapabilityMatrix.Capability.RENAME_INFO, true)
                || firmwareInfoAllowed()
                || (st != null && !st.connectedDevices.isEmpty())
                || (st != null && st.audioSourceMac != null);
    }

    /** Audio tab exists only when at least one audio card is actually visible (no empty section). */
    private boolean xiaomiAudioAvailable(PodRuntime.XiaomiState xs) {
        if (xs == null || !capabilityDisplay(CapabilityMatrix.Capability.EQ, true)) return false;
        PodRuntime.XiaomiAdvanced adv = xs.adv;
        if (xs.eqPreset >= 0) return true;
        if (xs.customEq != null && xs.customEq.bandCount > 0) return true;
        if (adv.spatialAudioRaw >= 0 || adv.spatialMode >= 0 || adv.personalSpatialReady >= 0) return true;
        if (adv.sceneMode >= 0 || adv.immersion >= 0) return true;
        return xs.virtualSurround >= 0 || xs.adv.adaptiveSound >= 0;
    }

    /** Advanced tab exists only when at least one gated row is visible (no empty section). */
    private boolean xiaomiAdvancedAvailable(PodRuntime.XiaomiState xs) {
        if (xs == null) return false;
        PodRuntime.XiaomiAdvanced adv = xs.adv;
        if (capabilityDisplay(CapabilityMatrix.Capability.TOUCH, xs.hasTouch()) && xs.hasTouch()) return true;
        if (capabilityDisplay(CapabilityMatrix.Capability.FIT, adv.fitSupport == 1) && adv.fitSupport == 1) return true;
        if (adv.cycleLeft >= 0 && adv.cycleRight >= 0
                && CapabilityMatrix.xiaomiExtraVisible("cycleNoise", adv.cycleLeft)
                && CapabilityMatrix.xiaomiExtraVisible("cycleNoise", adv.cycleRight)) return true;
        if (xs.autoAnswer >= 0 && CapabilityMatrix.xiaomiExtraVisible("autoAnswer", xs.autoAnswer)) return true;
        if (adv.callAnswer >= 0 && CapabilityMatrix.xiaomiExtraVisible("callAnswer", adv.callAnswer)) return true;
        if (adv.dialogueDuration >= 0
                && CapabilityMatrix.xiaomiExtraVisible("dialogueDuration", adv.dialogueDuration)) return true;
        if (xs.adv.promptSounds >= 0
                && CapabilityMatrix.xiaomiExtraVisible("promptSounds", xs.adv.promptSounds)) return true;
        if (adv.promptVolume >= 0 && adv.promptVolumeMin >= 0 && adv.promptVolumeMax >= adv.promptVolumeMin
                && CapabilityMatrix.xiaomiExtraVisible("promptVolume", adv.promptVolume)) return true;
        for (int k = 0; k < 3; k++) {
            if (adv.caseVolumes[k] >= 0 && adv.caseSteps[k] >= 1
                    && CapabilityMatrix.xiaomiExtraVisible("casePrompt", adv.caseVolumes[k])) return true;
        }
        if (adv.swimLength >= 1 && CapabilityMatrix.xiaomiExtraVisible("swimLength", adv.swimLength)) return true;
        if (xs.adv.personalizedNoise >= 0
                && CapabilityMatrix.xiaomiExtraVisible("personalizedNoise", xs.adv.personalizedNoise)) return true;
        if (xs.adv.audibilityAdapt >= 0
                && CapabilityMatrix.xiaomiExtraVisible("audibilityAdapt", xs.adv.audibilityAdapt)) return true;
        if (xs.adv.smartNoise >= 0
                && CapabilityMatrix.xiaomiExtraVisible("smartNoise", xs.adv.smartNoise)) return true;
        if (xs.adv.assistantWake >= 0
                && CapabilityMatrix.xiaomiExtraVisible("assistantWake", xs.adv.assistantWake)) return true;
        return false;
    }

    private static String sectionLabel(String id) {
        if (SEG_HEALTH.equals(id)) return "健康";
        if (SEG_INFO.equals(id)) return "信息";
        if (SEG_AUDIO.equals(id)) return "音效";
        if (SEG_ADVANCED.equals(id)) return "高级";
        return "常用";
    }

    // ---- connected-device skeleton card ------------------------------------
    private static final class SkeletonSpec {
        String monogram;
        String name;
        String subline;
        String meta;
        boolean renameAllowed;
        Runnable renameAction;
        boolean readoutAllowed;
        String batteryNote;
        String[] readLabels;
    }

    private String monogramText() {
        switch (rt.family()) {
            case AIRPODS_PRO3:
            case AIRPODS_OTHER:
                return "A";
            case BEATS_POWERBEATS_PRO2:
            case BEATS_OTHER:
                return "B";
            case XIAOMI:
                return "米";
            case THIRD_PARTY: {
                Brands.Brand b = rt.thirdPartyBrand();
                if (b == Brands.Brand.OPPO) return "O";
                if (b == Brands.Brand.HUAWEI) return "华";
                if (b == Brands.Brand.VIVO) return "V";
                return "♪";
            }
            case WATCH:
                return "表";
            default:
                return "♪";
        }
    }

    /** Connection channel label shown in the skeleton meta line (matrix-aware). */
    private String connectionLabel() {
        CapabilityMatrix.Family fam = rt.family();
        if (fam == CapabilityMatrix.Family.XIAOMI) return "小米 RCSP";
        if (fam == CapabilityMatrix.Family.THIRD_PARTY) return "标准 BLE";
        if (fam == CapabilityMatrix.Family.AIRPODS_PRO3 || fam == CapabilityMatrix.Family.AIRPODS_OTHER) return "AACP";
        return "未知";
    }

    private String appleSubline(Session.State st) {
        String fwPart = firmwareInfoAllowed() && st.firmwareVersion() != null && !st.firmwareVersion().isEmpty()
                ? "固件 " + st.firmwareVersion() : null;
        return join(" · ", st.model() != null ? st.model().name : st.modelNumber(), fwPart);
    }

    private String thirdPartySubline(PodRuntime.ThirdPartyState ts) {
        String model = ts.model == null || ts.model.isEmpty() ? null : ts.model;
        String fw = ts.firmware == null || ts.firmware.isEmpty() ? null : "固件 " + ts.firmware;
        return join(" · ", Brands.label(ts.brand()), model, fw);
    }

    private String appleMetaText(Session.State st) {
        String ear = st.hasEar ? earLabel(st.earSummary()) : "未知";
        return "入耳状态：" + ear + " · 连接方式：" + connectionLabel();
    }

    private String xiaomiMetaText(PodRuntime.XiaomiState xs) {
        String ear = xs.inEarRaw >= 0 ? XiaomiProtocol.parseInEar(xs.inEarRaw).label() : "未知";
        return "入耳状态：" + ear + " · 连接方式：" + connectionLabel();
    }

    /**
     * Shared connected skeleton card: monogram + name, model · firmware subline,
     * rename (matrix-gated), three-way L readouts (UNKNOWN shows --), meta line
     * (in-ear state · connection channel), tappable capability status line.
     */
    private void buildSkeletonCard(SkeletonSpec s) {
        LinearLayout dev = Ui.column(ctx);
        LinearLayout head = Ui.row(ctx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        skelMonogram = Ui.text(ctx, s.monogram, Tokens.SP_13, Ui.accentColor(ctx), true);
        skelMonogram.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        skelMonogram.setIncludeFontPadding(false);
        skelMonogram.setGravity(Gravity.CENTER);
        GradientDrawable mbg = new GradientDrawable();
        mbg.setColor(Ui.accentSoftColor(ctx));
        mbg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_FULL));
        skelMonogram.setBackground(mbg);
        skelMonogram.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        head.addView(skelMonogram, new LinearLayout.LayoutParams(Ui.dp(ctx, MONOGRAM_DP), Ui.dp(ctx, MONOGRAM_DP)));

        LinearLayout nameCol = Ui.column(ctx);
        nameView = Ui.text(ctx, s.name, Tokens.SP_24, ctx.getColor(R.color.text), true);
        nameView.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        nameView.setIncludeFontPadding(false);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        nameCol.addView(nameView);
        subView = Ui.text(ctx, s.subline, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        subView.setIncludeFontPadding(false);
        subView.setLineSpacing(0f, 1.15f);
        subView.setMaxLines(2);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        if (s.subline == null || s.subline.isEmpty()) subView.setVisibility(View.GONE);
        nameCol.addView(subView);
        LinearLayout.LayoutParams nclp = Ui.weight();
        nclp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        head.addView(nameCol, nclp);

        if (s.renameAllowed && s.renameAction != null) {
            TextView rename = Ui.button(ctx, "重命名", false);
            Tokens.pad(rename, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
            rename.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.SP_13);
            Ui.clickable(rename, s.renameAction);
            LinearLayout.LayoutParams rlp = Ui.wrap();
            rlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            head.addView(rename, rlp);
        }
        dev.addView(head);

        dev.addView(Ui.divider(ctx));
        LinearLayout batRow = Ui.row(ctx);
        batRow.setGravity(Gravity.TOP);
        batRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_12), 0, Tokens.space(ctx, Tokens.SPACE_8));
        int count = s.readLabels == null || s.readLabels.length == 0 ? 3 : s.readLabels.length;
        for (int i = 0; i < count; i++) {
            String label = s.readLabels == null || i >= s.readLabels.length ? "" : s.readLabels[i];
            batRow.addView(batteryCol(i, label));
        }
        dev.addView(batRow);
        Ui.clickable(batRow, () -> BatteryDetailDialog.show(ctx));
        batRow.setContentDescription("电量读数，查看详情");
        if (!s.readoutAllowed && s.batteryNote != null && !s.batteryNote.isEmpty()) {
            TextView note = Ui.text(ctx, "电量未知：" + s.batteryNote, Tokens.SP_12, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_4);
            dev.addView(note, nlp);
        }

        dev.addView(Ui.divider(ctx));
        metaView = Ui.text(ctx, s.meta, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        metaView.setIncludeFontPadding(false);
        metaView.setGravity(Gravity.CENTER_VERTICAL);
        metaView.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        metaView.setLineSpacing(0f, 1.15f);
        dev.addView(metaView);

        String capLine = capabilityLine();
        capLineView = Ui.text(ctx, capLine, Tokens.SP_12, ctx.getColor(R.color.text3), false);
        capLineView.setIncludeFontPadding(false);
        capLineView.setGravity(Gravity.CENTER_VERTICAL);
        capLineView.setMinHeight(Tokens.space(ctx, CAP_LINE_HEIGHT_DP));
        capLineView.setSingleLine(true);
        capLineView.setEllipsize(TextUtils.TruncateAt.END);
        capLineView.setContentDescription(capLine);
        Ui.clickable(capLineView, this::showCapabilityPanel);
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        dev.addView(capLineView, clp);

        skelError = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.danger), false);
        skelError.setIncludeFontPadding(false);
        skelError.setLineSpacing(0f, 1.2f);
        skelError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        dev.addView(skelError, elp);

        addCard(null, dev);
    }

    private void buildAppleSkeleton(Session.State st) {
        SkeletonSpec s = new SkeletonSpec();
        s.monogram = monogramText();
        s.name = st.name();
        s.subline = appleSubline(st);
        s.meta = appleMetaText(st);
        s.renameAllowed = capabilityDisplay(CapabilityMatrix.Capability.RENAME_INFO, true);
        s.renameAction = () -> host.showRenameDialog(rt.state().name());
        s.readoutAllowed = batteryReadoutAllowed();
        s.batteryNote = CapabilityMatrix.cell(rt.family(), CapabilityMatrix.Capability.BATTERY).note;
        s.readLabels = st.batterySingle != null ? new String[]{"电量"} : new String[]{"左耳", "右耳", "充电盒"};
        buildSkeletonCard(s);
    }

    private void buildXiaomiSkeleton(PodRuntime.XiaomiState xs) {
        SkeletonSpec s = new SkeletonSpec();
        s.monogram = monogramText();
        s.name = xs.displayName();
        s.subline = xiaomiSubline(xs);
        s.meta = xiaomiMetaText(xs);
        s.renameAllowed = capabilityDisplay(CapabilityMatrix.Capability.RENAME_INFO, true);
        s.renameAction = () -> host.showRenameDialog(rt.xiaomi().displayName());
        s.readoutAllowed = batteryReadoutAllowed();
        s.batteryNote = CapabilityMatrix.cell(CapabilityMatrix.Family.XIAOMI,
                CapabilityMatrix.Capability.BATTERY).note;
        s.readLabels = new String[]{"左耳", "右耳", "充电盒"};
        buildSkeletonCard(s);
    }

    private void buildThirdPartySkeleton(PodRuntime.ThirdPartyState ts) {
        SkeletonSpec s = new SkeletonSpec();
        s.monogram = monogramText();
        s.name = ts.displayName();
        s.subline = thirdPartySubline(ts);
        s.meta = "入耳状态：未知 · 连接方式：" + connectionLabel();
        s.renameAllowed = capabilityDisplay(CapabilityMatrix.Capability.RENAME_INFO, true);
        s.renameAction = () -> host.showRenameDialog(rt.thirdParty().displayName());
        s.readoutAllowed = batteryReadoutAllowed();
        s.batteryNote = CapabilityMatrix.cell(CapabilityMatrix.Family.THIRD_PARTY,
                CapabilityMatrix.Capability.BATTERY).note;
        s.readLabels = new String[]{"耳机"};
        buildSkeletonCard(s);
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
            return "T" + deviceSectionId + "|" + conn.ordinal() + '|' + ts.brandKey + '|' + (ts.battery >= 0 ? 'b' : '-')
                    + '|' + ts.name + '\u0001' + ts.model + '\u0001' + ts.manufacturer + '\u0001'
                    + ts.firmware + '\u0001' + ts.serial + '\u0001' + ts.softwareRevision + '\u0001'
                    + ts.systemId + '\u0001' + ts.pnpId + '|' + (rt.heartRateEnabled() || rt.hasGenericBleHeartRate() ? 'h' : '-')
                    + '|' + (hasNotificationAccess() ? 'n' : '-')
                    + '|' + (recentHistoryValues().size() >= 2 ? 'h' : '-')
                    + "|fw:" + rt.firmwareTimelineSignature();
        }
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            StringBuilder x = new StringBuilder("X").append(deviceSectionId).append("|");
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
                x.append('|').append(rt.firmwareTimelineSignature());
                x.append('|').append(xiaomiOtaKey());
            }
            return x.toString();
        }
        StringBuilder k = new StringBuilder("A").append(deviceSectionId).append('|');
        k.append(conn.ordinal());
        k.append('|').append(rt.hasGenericBleHeartRate() ? 'b' : '-');
        if (conn != PodRuntime.Connection.CONNECTED) {
            k.append('|').append(rt.isFinding() ? 'f' : '-');
            k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
            return k.toString();
        }
        k.append('|').append(rt.family().name());
        k.append('|').append(st.batterySingle != null ? "S" : st.hasBattery() ? "B" : "-");
        k.append('|').append(st.hasEar ? "E" : "-");
        boolean mode = hasListeningMode(st) && rt.modeControllable();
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
        k.append('|').append(hasHeadGestures(st) ? 'g' : '-')
                .append(rt.headGesturesPref() ? 'G' : '-')
                .append(rt.phonePermissionGranted() ? 'P' : '-')
                .append(rt.attAvailable() ? 'A' : '-');
        k.append('|');
        if (st.infoFields != null && st.infoFields.size() > 2) k.append(String.join("\u0001", st.infoFields));
        k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
        k.append('|').append(rt.isFinding() ? 'f' : '-');
        k.append('|');
        for (Messages.ConnectedDevice d : st.connectedDevices) k.append(Bytes.hex(d.mac)).append(',');
        k.append('|').append(st.audioSourceMac != null ? Bytes.hex(st.audioSourceMac) : "-").append(':').append(st.audioSourceStatus);
        k.append('|').append(hasNotificationAccess() ? 'n' : '-');
        k.append('|').append(rt.firmwareTimelineSignature());
        return k.toString();
    }

    private String xiaomiOtaKey() {
        return (rt.xiaomiStagedFirmware() ? "S" : "-")
                + (rt.xiaomiStagedVerified() ? "V" : "-")
                + (rt.xiaomiOtaBusy() ? (rt.xiaomiOtaRunning() ? "R" : "D") : "-")
                + (rt.offline() ? "O" : "-")
                + (rt.isDemo() ? "M" : "-");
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
        if (!batteryReadoutAllowed()) return new ArrayList<>();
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
        skelMonogram = null;
        nameView = null;
        subView = null;
        metaView = null;
        capLineView = null;
        skelError = null;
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
        xmFindBtn = null;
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
        tpRefreshBtn = tpGuide = tpInfo = null;
        fwStatus = fwDetail = fwMsg = fwButton = fwDetailsBtn = fwGuideBtn = fwOpenAppBtn = null;
        fwTimeline = fwPendingView = fwLogView = fwConfirmBtn = fwClearLogBtn = null;
        fwOtaInfo = fwOtaStaged = fwOtaStatus = fwDownloadBtn = fwPickBtn = fwStartBtn = fwClearFileBtn = fwStartHint = null;
        deviceSeg = null;

        String ctxMode = rt.thirdPartyMode() ? "T" : rt.xiaomiMode() ? "X" : "A";
        if (!ctxMode.equals(lastDeviceContext)) {
            lastDeviceContext = ctxMode;
            deviceSectionId = SEG_COMMON;
            deviceSectionIds = new String[]{SEG_COMMON};
        }
        addLargeTitle("控制");

        // One unified onboarding / connecting experience for every brand.
        if (conn != PodRuntime.Connection.CONNECTED) {
            deviceSectionId = SEG_COMMON;
            deviceSectionIds = new String[]{SEG_COMMON};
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

        CapabilityMatrix.Family fam = rt.family();
        boolean airpodsFamily = fam == CapabilityMatrix.Family.AIRPODS_PRO3
                || fam == CapabilityMatrix.Family.AIRPODS_OTHER;
        boolean beatsFamily = fam == CapabilityMatrix.Family.BEATS_POWERBEATS_PRO2
                || fam == CapabilityMatrix.Family.BEATS_OTHER;

        // Connected skeleton card — every element maps to the capability matrix.
        buildAppleSkeleton(st);
        addDeviceTabs(sectionIds(st));

        if (SEG_COMMON.equals(deviceSectionId)) {
            // 1) listening mode — matrix NOISE AND runtime hasListeningMode
            if (rt.modeControllable() && hasListeningMode(st)
                    && capabilityDisplay(CapabilityMatrix.Capability.NOISE, hasListeningMode(st))) {
                LinearLayout mc = Ui.column(ctx);
                Controls.ListeningMode[] modes = Controls.ListeningMode.values();
                String[] labels = new String[modes.length];
                for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
                modeSeg = new SegmentedControl(ctx, labels, selectedModeIndex(st), i -> rt.setListeningMode(modes[i].value));
                LinearLayout.LayoutParams segLp = Ui.matchWrap();
                segLp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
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
                addDeviceCard("降噪模式", statusOf(CapabilityMatrix.Capability.NOISE), mc);
            }

            // 2) media transport (simulator-verified on AirPods / Beats)
            if (capabilityDisplay(CapabilityMatrix.Capability.MEDIA, true)) addMediaControlCard();

            // 3) find my earbuds — matrix FIND (AirPods only; Beats / UNKNOWN hidden)
            if (capabilityDisplay(CapabilityMatrix.Capability.FIND, true)) {
                LinearLayout fc = Ui.column(ctx);
                if (rt.isFinding()) {
                    findActive = true;
                    LinearLayout sr = Ui.row(ctx);
                    sr.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, Tokens.space(ctx, Tokens.SPACE_8));
                    LinearLayout left = Ui.column(ctx);
                    left.addView(Ui.text(ctx, "信号强度", Tokens.SP_15, ctx.getColor(R.color.text), false));
                    findLabel = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
                    left.addView(findLabel);
                    sr.addView(left, Ui.weight());
                    signalBars = new SignalBarsView(ctx);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(ctx, 104), Ui.dp(ctx, 26));
                    blp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_12));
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
                findCardView = addDeviceCard("查找耳机", statusOf(CapabilityMatrix.Capability.FIND), fc);
            }

            // 4) frequently used device switches (AirPods only)
            if (airpodsFamily) {
                LinearLayout toggleCol = Ui.column(ctx);
                for (Object[] t : TOGGLE_COMMON) {
                    final int id = (Integer) t[2];
                    if (id == Controls.CONVERSATION_DETECT_CONFIG
                            && !capabilityDisplay(CapabilityMatrix.Capability.CONVERSATION, true)) continue;
                    if (id == Controls.ONE_BUD_ANC_MODE
                            && !capabilityDisplay(CapabilityMatrix.Capability.NOISE, hasListeningMode(st))) continue;
                    Boolean val = st.toggle(id);
                    if (val == null) continue;
                    View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                        if (!binding) rt.toggle(id, on);
                    });
                    toggleSwitches.put(id, lastSwitch(row));
                    addSeparated(toggleCol, row);
                }
                if (toggleCol.getChildCount() > 0) addDeviceCard("常用功能", null, toggleCol);
            }

            // 5) hearing protection — toggle and cap slider share one card
            if (airpodsFamily && capabilityDisplay(CapabilityMatrix.Capability.HEARING_PROTECTION, true)) {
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
                if (hp.getChildCount() > 0) {
                    addDeviceCard("听力保护", statusOf(CapabilityMatrix.Capability.HEARING_PROTECTION), hp);
                }
            }

            // 6) head gestures (R1: effective state = saved preference AND phone permission)
            if (airpodsFamily && hasHeadGestures(st)) {
                LinearLayout gc = Ui.column(ctx);
                View row = Ui.switchItem(ctx, "点头 / 摇头控制来电", "来电时点头两下接听，摇头两下挂断（需通话权限）", rt.headGesturesEffective(), on -> {
                    if (binding) return;
                    rt.setHeadGestures(on);
                    if (on && !rt.phonePermissionGranted()) host.requestHeadGesturePermissions();
                });
                headGestureSwitch = lastSwitch(row);
                gc.addView(row);
                if (rt.headGesturesPref() && !rt.phonePermissionGranted()) {
                    LinearLayout auth = Ui.row(ctx);
                    auth.setGravity(Gravity.CENTER_VERTICAL);
                    TextView note = Ui.text(ctx, "已保存为开启，但缺少电话 / 通话权限，头部手势尚未生效。",
                            Tokens.SP_12, ctx.getColor(R.color.sub), false);
                    note.setLineSpacing(0f, 1.2f);
                    auth.addView(note, Ui.weight());
                    TextView grant = Ui.button(ctx, "授权并开启", true);
                    Tokens.pad(grant, Tokens.SPACE_12, Tokens.SPACE_4, Tokens.SPACE_12, Tokens.SPACE_4);
                    grant.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
                    grant.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.SP_13);
                    Ui.clickable(grant, host::requestHeadGesturePermissions);
                    LinearLayout.LayoutParams glp = Ui.wrap();
                    glp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
                    auth.addView(grant, glp);
                    LinearLayout.LayoutParams alp = Ui.matchWrap();
                    alp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                    gc.addView(auth, alp);
                }
                headGestureStatus = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
                headGestureStatus.setVisibility(View.GONE);
                gc.addView(headGestureStatus);
                // Head gestures have no own matrix cell and are not part of the
                // connection-channel capability, so no matrix badge is attached.
                addDeviceCard("头部手势", null, gc);
            }

            // 7) lower-frequency switches stay in the view tree but start collapsed
            if (airpodsFamily) {
                LinearLayout moreCol = Ui.column(ctx);
                for (Object[] t : TOGGLE_MORE) {
                    final int id = (Integer) t[2];
                    if ((id == Controls.HEARING_ASSIST_CONFIG || id == Controls.HPS_GAIN_SWIPE)
                            && !capabilityDisplay(CapabilityMatrix.Capability.ATT, rt.attAvailable())) continue;
                    Boolean val = st.toggle(id);
                    if (val == null) continue;
                    View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                        if (!binding) rt.toggle(id, on);
                    });
                    toggleSwitches.put(id, lastSwitch(row));
                    addSeparated(moreCol, row);
                }
                if (moreCol.getChildCount() > 0) addFoldCard("更多功能", null, moreCol, "apple_more", false);
            }

            // Beats degradation: media [simulator] + explicit explanation, no numbers/noise/find.
            if (beatsFamily) {
                LinearLayout note = Ui.column(ctx);
                TextView t = Ui.text(ctx,
                        "Beats 能力待真机确认，暂不提供电量/降噪/查找；请使用 Beats App 或系统「查找」。",
                        Tokens.SP_13, ctx.getColor(R.color.sub), false);
                t.setLineSpacing(0f, 1.25f);
                note.addView(t);
                addDeviceCard("能力说明", null, note);
            }
        } else if (SEG_HEALTH.equals(deviceSectionId)) {
            if (healthTabAllowed(st)) buildHeartRateCard(st);
        } else if (SEG_INFO.equals(deviceSectionId)) {
            if (firmwareInfoAllowed()) buildFirmwareCard(false);
            else {
                LinearLayout fwUnknown = Ui.column(ctx);
                TextView ut = Ui.text(ctx,
                        "当前固件未知 · 待真机确认。Beats 固件待真实设备验证，不提供「检查固件更新」主按钮。",
                        Tokens.SP_13, ctx.getColor(R.color.sub), false);
                ut.setLineSpacing(0f, 1.25f);
                fwUnknown.addView(ut);
                addDeviceCard("固件", statusOf(CapabilityMatrix.Capability.FIRMWARE), fwUnknown);
            }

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
                if (any) addDeviceCard("多设备与音频源", null, mc);
            }

            if (capabilityDisplay(CapabilityMatrix.Capability.RENAME_INFO, true)
                    && st.infoFields != null && st.infoFields.size() > 2) {
                LinearLayout ic = Ui.column(ctx);
                boolean any = false;
                for (int i = 0; i < INFO_LABELS.length && i < st.infoFields.size(); i++) {
                    String v = st.infoFields.get(i);
                    if (v == null || v.isEmpty()) continue;
                    addSeparated(ic, Ui.kv(ctx, INFO_LABELS[i], v));
                    any = true;
                }
                if (any) addDeviceCard("设备信息", statusOf(CapabilityMatrix.Capability.RENAME_INFO), ic);
            }

            addBatteryHistoryCard();
        }
    }

    /** Shared media transport card: works on every brand through the system MediaSession. */
    private void addMediaControlCard() {
        boolean access = hasNotificationAccess();
        LinearLayout mc = Ui.column(ctx);
        if (access) {
            mediaInfo = Ui.text(ctx, "控制手机当前播放的媒体", Tokens.SP_15, ctx.getColor(R.color.text), true);
            mediaInfo.setLineSpacing(0f, 1.15f);
            mediaInfo.setSingleLine(true);
            mediaInfo.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams milp = Ui.matchWrap();
            milp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_4);
            mc.addView(mediaInfo, milp);
        }
        TextView note = Ui.text(ctx, access
                        ? "通过系统媒体会话控制播放；耳机自带触控仍由系统处理。"
                        : "开启通知使用权后，可直接在应用内控制手机媒体播放。",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        note.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_8);
        mc.addView(note, nlp);
        if (!access) {
            TextView grant = Ui.button(ctx, "去开启通知使用权", false);
            Ui.clickable(grant, () -> host.openPage("notification", 0));
            LinearLayout.LayoutParams glp = Ui.wrap();
            mc.addView(grant, glp);
            addDeviceCard("媒体控制", statusOf(CapabilityMatrix.Capability.MEDIA), mc);
            return;
        }
        LinearLayout mr = Ui.row(ctx);
        TextView prev = Ui.button(ctx, "上一首", false);
        Tokens.pad(prev, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
        Ui.clickable(prev, () -> { if (access) rt.mediaPrevious(); else host.openPage("notification", 0); });
        mr.addView(prev, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView play = Ui.button(ctx, "播放 / 暂停", true);
        Tokens.pad(play, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
        Ui.clickable(play, () -> { if (access) rt.mediaPlayPause(); else host.openPage("notification", 0); });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f);
        plp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        plp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
        mr.addView(play, plp);
        TextView next = Ui.button(ctx, "下一首", false);
        Tokens.pad(next, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
        Ui.clickable(next, () -> { if (access) rt.mediaNext(); else host.openPage("notification", 0); });
        mr.addView(next, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mc.addView(mr);
        addDeviceCard("媒体控制", statusOf(CapabilityMatrix.Capability.MEDIA), mc);
    }

    /** Refreshes the now-playing line on bind only (never polls). */
    private void bindMediaInfo() {
        if (mediaInfo == null) return;
        // 2.5.1: 带上播放状态（播放中 / 已暂停 …），无会话时保持原文案。
        String state = rt.mediaPlaybackState();
        String np = rt.mediaNowPlaying();
        String text;
        if (np == null || np.isEmpty()) {
            text = state == null ? "控制手机当前播放的媒体" : "播放状态：" + state;
        } else {
            text = (state == null ? "" : state + " · ") + np;
        }
        syncText(mediaInfo, text);
    }

    /** Shared battery history card shown on every brand's info tab once two samples exist. */
    private void addBatteryHistoryCard() {
        if (recentHistoryValues().size() < 2) return;
        LinearLayout hc = Ui.column(ctx);
        TextView week = Ui.text(ctx, "7 天 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
        week.setGravity(Gravity.END);
        Ui.clickable(week, () -> BatteryDetailDialog.show(ctx));
        week.setContentDescription("查看 7 天电量趋势");
        hc.addView(week, Ui.matchWrap());
        sparkView = new SparkView(ctx);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 68));
        splp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        hc.addView(sparkView, splp);
        historySub = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams hslp = Ui.matchWrap();
        hslp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        hc.addView(historySub, hslp);
        addDeviceCard("电量历史（近 6 小时）", statusOf(CapabilityMatrix.Capability.BATTERY), hc);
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
            statusMsg = Ui.text(ctx, "正在连接…", Tokens.SP_24, ctx.getColor(R.color.text), true);
            statusMsg.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
            col.addView(statusMsg);
            String name = connectingName();
            String addr = connectingAddress();
            statusSub = Ui.text(ctx, join(" · ", name, addr.isEmpty() ? null : addr), Tokens.SP_15, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            col.addView(statusSub, slp);
            TextView hint = Ui.text(ctx, "请保持耳机开盖并靠近手机，连接完成后会自动进入控制页。", Tokens.SP_13, ctx.getColor(R.color.text3), false);
            hint.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(hint, hlp);
            statusBtn = Ui.button(ctx, "取消连接", false);
            Ui.clickable(statusBtn, () -> rt.disconnect());
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(statusBtn, lp);
            addCard(null, col);
            return;
        }

        statusMsg = Ui.text(ctx, "尚未连接耳机", Tokens.SP_24, ctx.getColor(R.color.text), true);
        statusMsg.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        col.addView(statusMsg);
        statusSub = Ui.text(ctx, rt.hasSavedDevice()
                        ? "上次使用的耳机还没有连上。可以重新连接，或前往设备页选择其他耳机。"
                        : "在首页或设备页选择耳机后，这里会按品牌显示降噪、音效、触控与设备信息。",
                Tokens.SP_15, ctx.getColor(R.color.sub), false);
        statusSub.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        col.addView(statusSub, slp);

        statusError = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.warn), false);
        statusError.setLineSpacing(0f, 1.2f);
        statusError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(statusError, elp);

        LinearLayout btnRow = Ui.row(ctx);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        statusBtn = Ui.button(ctx, "去设备页", true);
        Ui.clickable(statusBtn, () -> host.openRoute("devices"));
        btnRow.addView(statusBtn);
        if (rt.hasSavedDevice()) {
            statusBtn2 = Ui.button(ctx, "重新连接上次耳机", false);
            Ui.clickable(statusBtn2, () -> {
                if (rt.connection() == PodRuntime.Connection.DISCONNECTED) rt.reconnectSaved();
            });
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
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

    private void addDeviceTabs(String[] ids) {
        if (ids == null || ids.length == 0) ids = new String[]{SEG_COMMON};
        deviceSectionIds = ids;
        int selected = -1;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i].equals(deviceSectionId)) {
                selected = i;
                break;
            }
        }
        if (selected < 0) {
            deviceSectionId = SEG_COMMON;
            selected = 0;
            for (int i = 0; i < ids.length; i++) {
                if (ids[i].equals(SEG_COMMON)) {
                    selected = i;
                    break;
                }
            }
        }
        if (ids.length < 2) {
            deviceSeg = null;
            return;
        }
        String[] labels = new String[ids.length];
        for (int i = 0; i < ids.length; i++) labels[i] = sectionLabel(ids[i]);
        deviceSeg = new SegmentedControl(ctx, labels, selected, i -> {
            if (i < 0 || i >= deviceSectionIds.length) return;
            String next = deviceSectionIds[i];
            if (next.equals(deviceSectionId)) return;
            applyDeviceSection(next, false);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4),
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8));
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

        hrUnsupported = Ui.text(ctx, "当前耳机型号不支持心率监测，需要 AirPods Pro 3、Powerbeats Pro 2，或选择通用 BLE 心率设备。", Tokens.SP_13, ctx.getColor(R.color.warn), false);
        hrUnsupported.setVisibility(View.GONE);
        LinearLayout.LayoutParams ulp = Ui.matchWrap();
        ulp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(hrUnsupported, ulp);

        String nm = rt.genericBleHeartRateName();
        String ad = rt.genericBleHeartRateAddress();
        String genericLabel = genericBle ? ((nm == null || nm.isEmpty()) ? ad : nm + " (" + ad + ")") : null;
        TextView hint = Ui.text(ctx, genericBle
                ? "当前使用所选 BLE 心率设备：" + genericLabel + "。请保持设备开机并处于心率广播状态（标准 Heart Rate Service 0x180D/0x2A37）；数据仅供运动参考，不能用于医疗诊断。"
                : bleHr
                ? "需佩戴双耳并在 Beats / 耳机上开启心率共享（双击并长按 b 键直到提示音），读取标准 BLE 心率服务 0x180D；数据仅供运动参考，不能用于医疗诊断。"
                : "需保持至少一只耳机佩戴，开始后需数秒校准；心率数据仅供运动参考，不能用于医疗诊断。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        hint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(hint, hlp);

        LinearLayout brow = Ui.row(ctx);
        brow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        hrBleDeviceView = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        hrBleDeviceView.setLineSpacing(0f, 1.15f);
        brow.addView(hrBleDeviceView, Ui.weight());
        hrBleClearBtn = Ui.button(ctx, "清除", false);
        Ui.clickable(hrBleClearBtn, () -> { if (!binding) rt.clearGenericBleHeartRateDevice(); });
        LinearLayout.LayoutParams cblp = Ui.wrap();
        cblp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
        brow.addView(hrBleClearBtn, cblp);
        hrBlePickBtn = Ui.button(ctx, "选择", false);
        Ui.clickable(hrBlePickBtn, () -> { if (!binding) host.chooseBleHeartRateDevice(); });
        brow.addView(hrBlePickBtn);
        col.addView(brow, brlp);

        hrHistoryView = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        hrHistoryView.setLineSpacing(0f, 1.2f);
        hrHistoryView.setVisibility(View.GONE);
        LinearLayout.LayoutParams hhlp = Ui.matchWrap();
        hhlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(hrHistoryView, hhlp);

        hrLiveBox = Ui.column(ctx);

        LinearLayout statusRow = Ui.row(ctx);
        statusRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_12), 0, 0);
        hrStatusView = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.sub), false);
        statusRow.addView(hrStatusView, Ui.weight());
        hrRetryBtn = Ui.button(ctx, "重试", false);
        Ui.clickable(hrRetryBtn, () -> rt.retryHeartRate());
        hrRetryBtn.setVisibility(View.GONE);
        statusRow.addView(hrRetryBtn);
        hrLiveBox.addView(statusRow);

        LinearLayout bpmRow = Ui.row(ctx);
        bpmRow.setGravity(Gravity.BOTTOM);
        hrBpmView = Ui.text(ctx, "--", Tokens.SP_64, ctx.getColor(R.color.text), true);
        hrBpmView.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        hrBpmView.setIncludeFontPadding(false);
        bpmRow.addView(hrBpmView);
        LinearLayout bpmUnitCol = Ui.column(ctx);
        bpmUnitCol.setPadding(Tokens.space(ctx, Tokens.SPACE_8), 0, 0, Tokens.space(ctx, Tokens.SPACE_12));
        bpmUnitCol.addView(Ui.text(ctx, "BPM", Tokens.SP_15, ctx.getColor(R.color.sub), true));
        hrZoneView = Ui.text(ctx, "", Tokens.SP_13, Ui.accentColor(ctx), true);
        bpmUnitCol.addView(hrZoneView);
        bpmRow.addView(bpmUnitCol);
        hrLiveBox.addView(bpmRow);

        hrSpark = new SparkView(ctx);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 92));
        splp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        hrLiveBox.addView(hrSpark, splp);
        hrGraphSub = Ui.text(ctx, "暂无心率数据", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        LinearLayout.LayoutParams gslp = Ui.matchWrap();
        gslp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        hrLiveBox.addView(hrGraphSub, gslp);

        LinearLayout statsRow = Ui.row(ctx);
        statsRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_12), 0, Tokens.space(ctx, Tokens.SPACE_4));
        String[] statLabels = {"最低", "平均", "最高"};
        for (int i = 0; i < 3; i++) {
            LinearLayout c = Ui.column(ctx);
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hrStatVal[i] = Ui.text(ctx, "--", Tokens.SP_24, ctx.getColor(R.color.text), true);
            hrStatVal[i].setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
            c.addView(hrStatVal[i]);
            c.addView(Ui.text(ctx, statLabels[i] + " BPM", Tokens.SP_12, ctx.getColor(R.color.sub), false));
            statsRow.addView(c);
        }
        hrLiveBox.addView(statsRow);

        hrDurationView = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        hrLiveBox.addView(hrDurationView, dlp);

        hrLiveBox.addView(Ui.divider(ctx));

        hrMaxSlider = Ui.slider(ctx, "最大心率（心率区间基准）", HeartRate.MIN_CONFIGURED_MAX_HR,
                HeartRate.MAX_CONFIGURED_MAX_HR, rt.heartRateMax(), v -> rt.setHeartRateMax(v));
        hrLiveBox.addView(hrMaxSlider.view);

        TextView zoneTitle = Ui.text(ctx, "心率区间", Tokens.SP_15, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams ztlp = Ui.matchWrap();
        ztlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        hrLiveBox.addView(zoneTitle, ztlp);

        for (int i = 0; i < 6; i++) {
            LinearLayout zr = Ui.row(ctx);
            zr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams zrlp = Ui.matchWrap();
            zrlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            TextView label = Ui.text(ctx, HR_ZONE_LABELS[i], Tokens.SP_12, ctx.getColor(R.color.sub), false);
            label.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 104), ViewGroup.LayoutParams.WRAP_CONTENT));
            zr.addView(label);
            LinearLayout track = new LinearLayout(ctx);
            track.setOrientation(LinearLayout.HORIZONTAL);
            track.setBackground(rounded(ctx.getColor(R.color.fill), Tokens.RADIUS_FULL));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 6), 1f);
            tlp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
            zr.addView(track, tlp);
            hrZoneFill[i] = new View(ctx);
            hrZoneFill[i].setBackground(rounded(HR_ZONE_COLORS[i], Tokens.RADIUS_FULL));
            track.addView(hrZoneFill[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f));
            hrZoneRest[i] = new View(ctx);
            track.addView(hrZoneRest[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            hrZoneCount[i] = Ui.text(ctx, "0 次", Tokens.SP_12, ctx.getColor(R.color.sub), false);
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
        eblp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        col.addView(hrExportBtn, eblp);
        hrHealthBtn = Ui.button(ctx, "同步到 Health Connect", false);
        Ui.clickable(hrHealthBtn, () -> { if (!binding) host.syncHeartRateToHealthConnect(); });
        hrHealthBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams hblp = Ui.wrap();
        hblp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        col.addView(hrHealthBtn, hblp);
        addDeviceCard("心率监测", statusOf(CapabilityMatrix.Capability.HEART_RATE), col);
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
                // 2.5.2: zone distribution of the persisted last session (active is empty here).
                if (activeN == 0) {
                    String zoneSum = HeartRate.zoneSummary(rt.heartRateSamplesForExport(), rt.heartRateMax());
                    if (!zoneSum.isEmpty()) hist += "\n上次区间分布：" + zoneSum;
                }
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
            dlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            dlp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_12);
            group.addView(d, dlp);
        }
        TextView h = Ui.text(ctx, title, Tokens.SP_15, ctx.getColor(R.color.text), true);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        hlp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_4);
        group.addView(h, hlp);
        group.addView(body, Ui.matchWrap());
    }

    // ---- OPPO / HUAWEI / vivo / generic BLE layout -------------------------
    private void rebuildThirdParty(PodRuntime.Connection conn) {
        PodRuntime.ThirdPartyState ts = rt.thirdParty();
        Brands.Brand brand = ts.brand();
        buildThirdPartySkeleton(ts);
        addDeviceTabs(sectionIds(rt.state()));
        boolean tpControl = SEG_COMMON.equals(deviceSectionId);
        boolean tpInfoTab = SEG_INFO.equals(deviceSectionId);

        // ---- 常用：媒体控制[待验证] → 官方 App UnavailableRow（降噪由官方 App 提供）----
        if (tpControl) {
            if (capabilityDisplay(CapabilityMatrix.Capability.MEDIA, true)) addMediaControlCard();
            LinearLayout off = Ui.column(ctx);
            off.addView(unavailableRow("降噪", "由官方 App 提供",
                    statusOf(CapabilityMatrix.Capability.NOISE), () -> openVendorApp(brand)));
            TextView note = Ui.text(ctx, "降噪、通透、均衡器等完整功能由官方 App 提供；听澜与官方 App 可同时使用。",
                    Tokens.SP_13, ctx.getColor(R.color.sub), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            off.addView(note, nlp);
            if (Brands.officialAppPackages(brand).length > 0) {
                TextView open = Ui.button(ctx, "打开 " + Brands.officialAppName(brand), false);
                Ui.clickable(open, () -> openVendorApp(brand));
                LinearLayout.LayoutParams olp = Ui.wrap();
                olp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
                off.addView(open, olp);
            }
            addDeviceCard("官方 App", null, off);
        }

        // ---- 信息：设备信息 → 电量历史 → 固件升级指引 → 兼容说明 ----
        if (tpInfoTab) {
            LinearLayout info = Ui.column(ctx);
            tpInfo = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.text), false);
            tpInfo.setLineSpacing(0f, 1.35f);
            StringBuilder infoText = new StringBuilder();
            infoText.append("品牌：").append(Brands.label(brand))
                    .append("\n型号：").append(emptyDash(ts.model))
                    .append("\n制造商：").append(emptyDash(ts.manufacturer))
                    .append("\n固件版本：").append(emptyDash(ts.firmware));
            if (!ts.softwareRevision.isEmpty()) infoText.append("\n软件版本：").append(ts.softwareRevision);
            // 2.5.1: 0x2BED Battery Level Status（充电状态），设备未提供时不显示。
            if (ts.batteryStatus != null) infoText.append("\n电量状态：").append(ThirdPartyInfo.describe(ts.batteryStatus));
            infoText.append("\n序列号：").append(emptyDash(ts.serial));
            if (!ts.systemId.isEmpty()) infoText.append("\nSystem ID：").append(ts.systemId);
            if (!ts.pnpId.isEmpty()) infoText.append("\nPnP ID：").append(ts.pnpId);
            infoText.append("\n蓝牙地址：").append(emptyDash(ts.address))
                    .append("\n连接方式：标准 BLE（").append(ts.gattConnected ? "已连接" : "未连接").append("）");
            if (ts.updatedAt > 0) infoText.append("\n更新时间：").append(formatCheckedAt(ts.updatedAt));
            tpInfo.setText(infoText.toString());
            info.addView(tpInfo);
            LinearLayout actRow = Ui.row(ctx);
            actRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
            tpRefreshBtn = Ui.button(ctx, "刷新电量", false);
            Ui.clickable(tpRefreshBtn, () -> rt.refreshThirdParty());
            actRow.addView(tpRefreshBtn);
            TextView sysBtn = Ui.button(ctx, "系统蓝牙", false);
            Ui.clickable(sysBtn, () -> host.openPage("bluetooth", 0));
            LinearLayout.LayoutParams slp2 = Ui.wrap();
            slp2.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            actRow.addView(sysBtn, slp2);
            info.addView(actRow);
            addDeviceCard("设备信息", statusOf(CapabilityMatrix.Capability.RENAME_INFO), info);

            addBatteryHistoryCard();

            // Firmware version comparison and official-app upgrade guidance.
            LinearLayout fw = Ui.column(ctx);
            tpGuide = Ui.text(ctx, "当前固件：" + emptyDash(ts.firmware)
                    + "\n版本对照与官方 App 升级指引；未提供公开固件刷写通道。",
                    Tokens.SP_13, ctx.getColor(R.color.sub), false);
            tpGuide.setLineSpacing(0f, 1.3f);
            fw.addView(tpGuide);
            addFirmwareTimelineViews(fw);
            LinearLayout fwRow = Ui.row(ctx);
            fwRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_12), 0, 0);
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
                olp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
                fwRow.addView(openOfficial, olp);
            }
            fw.addView(fwRow);
            addDeviceCard("固件升级", statusOf(CapabilityMatrix.Capability.FIRMWARE), fw);

            // standard BLE capabilities & boundaries (kept short; details live in the official guide)
            LinearLayout caps = Ui.column(ctx);
            TextView capText = Ui.text(ctx,
                    "待验证：标准 BLE 连接、BLE 电量（0x180F）、设备信息（DIS）与重命名、媒体控制均待真机验证，当前只做标准 BLE 通用尝试。\n"
                            + "• 系统音频播放/通话由系统蓝牙负责；降噪、通透、均衡器等厂商私有功能未公开，本应用不做猜测性写入；需要完整控制请使用官方 App，两者可共存。\n"
                            + "• 本应用为第三方兼容工具，与各耳机品牌无关联。",
                    Tokens.SP_13, ctx.getColor(R.color.sub), false);
            capText.setLineSpacing(0f, 1.3f);
            caps.addView(capText);
            addDeviceCard("兼容说明", null, caps);
        }

        if (tpControl && (rt.heartRateEnabled() || rt.hasGenericBleHeartRate())) {
            LinearLayout hr = Ui.column(ctx);
            String hrName = rt.genericBleHeartRateName();
            String hrAddr = rt.genericBleHeartRateAddress();
            TextView hrText = Ui.text(ctx, "通用 BLE 心率设备：" + (hrName == null || hrName.isEmpty()
                    ? (hrAddr == null || hrAddr.isEmpty() ? "未选择" : hrAddr) : hrName + "（" + hrAddr + "）")
                    + "\n可在第三方耳机连接期间同时使用独立 BLE 心率传感器（0x180D）。", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            hrText.setLineSpacing(0f, 1.25f);
            hr.addView(hrText);
            LinearLayout hrRow = Ui.row(ctx);
            hrRow.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
            TextView pick = Ui.button(ctx, "选择心率设备", false);
            Ui.clickable(pick, () -> host.chooseBleHeartRateDevice());
            hrRow.addView(pick);
            if (rt.hasGenericBleHeartRate()) {
                TextView clear = Ui.button(ctx, "清除", false);
                Ui.clickable(clear, () -> rt.clearGenericBleHeartRateDevice());
                LinearLayout.LayoutParams clp = Ui.wrap();
                clp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
                hrRow.addView(clear, clp);
            }
            hr.addView(hrRow);
            LinearLayout hrRow2 = Ui.row(ctx);
            hrRow2.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
            TextView export = Ui.button(ctx, "导出 CSV", false);
            Ui.clickable(export, () -> host.exportHeartRateCsv());
            hrRow2.addView(export);
            TextView hc = Ui.button(ctx, "同步健康", false);
            Ui.clickable(hc, () -> host.syncHeartRateToHealthConnect());
            LinearLayout.LayoutParams hclp = Ui.wrap();
            hclp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            hrRow2.addView(hc, hclp);
            hr.addView(hrRow2);
            addDeviceCard("心率监测（通用 BLE）", null, hr);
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

    /** Firmware checklist + official guidance + Xiaomi experimental OTA notes. */
    private static String firmwareGuideBody(Brands.Brand brand, String currentFw) {
        StringBuilder sb = new StringBuilder();
        sb.append("当前固件：").append(emptyDash(currentFw)).append("\n\n");
        sb.append("固件更新说明：\n")
                .append("耳机固件写入依赖厂商协议、签名校验与防回滚机制；错误型号/区域或第三方固件可能导致功能异常甚至永久损坏，且通常没有通用恢复手段。AirPods 与第三方品牌不提供应用内刷写通道，请使用官方 App/系统升级；小米/Redmi 可优先使用官方 App，也可在本应用校验目录或本机固件后尝试 RCSP 更新（实验性，风险自负）。\n\n");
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
                    .append("• 优先打开「小米耳机」官方 App → 选择设备 → 固件更新，按提示升级。\n")
                    .append("• 本应用实验性更新：在设备页「下载固件」或「选择文件」，先校验 MD5，再确认写入；目录来自社区 MiBudsM8 索引，不保证官方签名或完整性。\n")
                    .append("• 更新前确认型号/区域匹配、双耳电量≥30%（建议≥50%）、保持连接；更新中不要断开蓝牙或关闭应用。\n")
                    .append("• 小米官方 App 不支持降级；跨区域或第三方固件可能导致不可逆变更或设备不可用，请谨慎决定。");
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
        syncText(nameView, ts.displayName());
        if (subView != null) {
            String sub = thirdPartySubline(ts);
            syncText(subView, sub);
            subView.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (metaView != null) syncText(metaView, "入耳状态：未知 · 连接方式：" + connectionLabel());
        boolean readout = batteryReadoutAllowed();
        bindBattery(0, readout ? ts.battery : -1, false);
        if (batteryHint[0] != null) {
            syncText(batteryHint[0], readout
                    ? (ts.battery >= 0 ? "耳机上报的当前电量" : "耳机暂未上报电量") : "");
        }
        if (skelError != null) {
            String err = ts.error == null ? "" : ts.error;
            syncText(skelError, err);
            skelError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (tpRefreshBtn != null) {
            boolean busy = conn == PodRuntime.Connection.CONNECTING;
            Ui.styleButton(ctx, tpRefreshBtn, busy ? "连接中…" : "刷新电量", false);
            tpRefreshBtn.setEnabled(!busy);
            tpRefreshBtn.setAlpha(busy ? 0.55f : 1f);
        }
        bindBatteryHistory();
        bindMediaInfo();
        bindFirmwareTimeline();
    }

    // ---- Xiaomi / Redmi / POCO layout --------------------------------------
    private void rebuildXiaomi(PodRuntime.Connection conn) {
        PodRuntime.XiaomiState xs = rt.xiaomi();
        buildXiaomiSkeleton(xs);
        addDeviceTabs(sectionIds(rt.state()));
        boolean tabControl = SEG_COMMON.equals(deviceSectionId);
        boolean tabAudio = SEG_AUDIO.equals(deviceSectionId);
        boolean tabAdv = SEG_ADVANCED.equals(deviceSectionId);
        boolean tabInfo = SEG_INFO.equals(deviceSectionId);
        PodRuntime.XiaomiAdvanced adv = xs.adv;

        // ---- 常用：降噪[待验证] → 媒体[模拟器] → 响铃查找[待验证] → 常用开关 ----
        if (tabControl) {
            if (capabilityDisplay(CapabilityMatrix.Capability.NOISE, xs.noiseMode >= 0) && xs.noiseMode >= 0) {
                LinearLayout nc = Ui.column(ctx);
                String[] labels = {"关闭", "降噪", "通透"};
                xmNoiseSeg = new SegmentedControl(ctx, labels, xs.noiseMode <= 2 ? xs.noiseMode : -1,
                        i -> rt.xiaomiSetNoise(i));
                LinearLayout.LayoutParams nlp = Ui.matchWrap();
                nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                nc.addView(xmNoiseSeg, nlp);
                TextView hint = Ui.text(ctx, "切换后会读回确认；建议双耳佩戴时操作。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                nc.addView(hint);
                if (xs.noiseMode > 0 && xs.noiseLevel >= 0) {
                    nc.addView(Ui.divider(ctx));
                    LinearLayout.LayoutParams llp = Ui.matchWrap();
                    llp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                    final int[] levelValues = XiaomiProtocol.noiseLevelValues(xs.noiseMode);
                    String[] levelLabels = XiaomiProtocol.noiseLevelNames(xs.noiseMode);
                    if (xs.noiseMode == XiaomiProtocol.NOISE_TRANSPARENCY) {
                        // Compact labels so the four segments fit narrow screens without clipping.
                        levelLabels = new String[]{"标准", "人声", "环境", "人声+"};
                    }
                    nc.addView(Ui.text(ctx, "降噪等级（因机型而异）", Tokens.SP_13, ctx.getColor(R.color.sub), false), llp);
                    int lv = XiaomiProtocol.noiseLevelIndex(xs.noiseMode, xs.noiseLevel);
                    xmNoiseLevelSeg = new SegmentedControl(ctx, levelLabels, lv,
                            i -> rt.xiaomiSetNoiseLevel(levelValues[i]));
                    LinearLayout.LayoutParams nllp = Ui.matchWrap();
                    nllp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                    nc.addView(xmNoiseLevelSeg, nllp);
                }
                addDeviceCard("降噪模式", statusOf(CapabilityMatrix.Capability.NOISE), nc);
            }

            if (capabilityDisplay(CapabilityMatrix.Capability.MEDIA, true)) addMediaControlCard();

            if (capabilityDisplay(CapabilityMatrix.Capability.FIND, true)) {
                LinearLayout fc = Ui.column(ctx);
                TextView note = Ui.text(ctx, "让左耳、右耳或充电盒响铃，请先取出耳机；再次点击停止。", Tokens.SP_13, ctx.getColor(R.color.sub), false);
                note.setLineSpacing(0f, 1.2f);
                fc.addView(note);
                xmFindBtn = Ui.button(ctx, "查找耳机（响铃）", true);
                Ui.clickable(xmFindBtn, () -> rt.xiaomiFind(!rt.xiaomi().ringing));
                LinearLayout.LayoutParams blp = Ui.wrap();
                blp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
                fc.addView(xmFindBtn, blp);
                addDeviceCard("查找耳机", statusOf(CapabilityMatrix.Capability.FIND), fc);
            }

            LinearLayout common = Ui.column(ctx);
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_DUAL_CONNECTION, "dualConnection",
                    "双连接", "同时连接两台设备");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_LOW_LATENCY, "lowLatency",
                    "低延迟 / 游戏模式", "降低音频延迟，适合游戏");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME, "adaptiveVolume",
                    "自适应音量", "按环境自动调整音量");
            addXiaomiAdvSwitch(common, xs, XiaomiProtocol.CONFIG_AUTO_ANC, "adaptiveNoise",
                    "自动降噪", "根据环境自动切换降噪");
            if (common.getChildCount() > 0) {
                addDeviceCard("常用开关", xiaomiExtraStatus("dualConnection"), common);
            }
        }

        // ---- 音效：均衡器[待验证] → 自定义均衡器[待验证] → 空间音频与音效[待验证] ----
        if (tabAudio && capabilityDisplay(CapabilityMatrix.Capability.EQ, true) && xs.eqPreset >= 0) {
            LinearLayout ec = Ui.column(ctx);
            int[] presets = XiaomiProtocol.COMMON_EQ_PRESETS;
            String[] labels = new String[presets.length];
            for (int i = 0; i < presets.length; i++) labels[i] = XiaomiProtocol.eqPresetName(presets[i]);
            xmEqChoice = Ui.selectableChoices(ctx, "预设", labels, xiaomiPresetIndex(xs.eqPreset),
                    i -> rt.xiaomiSetEq(presets[i]));
            ec.addView(xmEqChoice.view);
            TextView hint = Ui.text(ctx, "不同型号支持的预设不同，以实际可用为准。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            ec.addView(hint, hlp);
            addDeviceCard("均衡器", statusOf(CapabilityMatrix.Capability.EQ), ec);
        }

        if (tabAudio && capabilityDisplay(CapabilityMatrix.Capability.EQ, true)
                && xs.customEq != null && xs.customEq.bandCount > 0) {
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
            TextView info = Ui.text(ctx, "自定义均衡 · " + ceq.bandCount + " 段 · ±" + lim + " dB", Tokens.SP_13, ctx.getColor(R.color.sub), false);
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
            row.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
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
            rlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(resetEq, rlp);
            ce.addView(row);
            xmEqHintView = Ui.text(ctx, XM_EQ_HINT_IDLE, Tokens.SP_12, ctx.getColor(R.color.text3), false);
            xmEqHintView.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            ce.addView(xmEqHintView, hlp);
            syncXmEqUi();
            addFoldCard("自定义均衡器", statusOf(CapabilityMatrix.Capability.EQ), ce, "xm_eq", false);
        }

        if (tabAudio && capabilityDisplay(CapabilityMatrix.Capability.EQ, true)) {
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
                        : "在小米空间音频与 Dolby 之间切换。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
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
                            Tokens.SP_13, ctx.getColor(R.color.sub), false);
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
                TextView hint = Ui.text(ctx, "按内容类型优化音效。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                sc.addView(hint, hlp);
                addSubGroup(audioGroup, "场景渲染", sc);
            }
            if (adv.immersion >= 0) {
                LinearLayout im = Ui.column(ctx);
                String[] labels = {"关闭", "飞机", "地铁", "高铁"};
                xmImmersionChoice = Ui.selectableChoices(ctx, "通勤沉浸", labels, Math.max(0, Math.min(3, adv.immersion)),
                        i -> rt.xiaomiSetImmersion(i));
                im.addView(xmImmersionChoice.view);
                TextView hint = Ui.text(ctx, "按交通工具自动调整降噪与音效（需双耳佩戴）。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                im.addView(hint, hlp);
                addSubGroup(audioGroup, "通勤沉浸", im);
            }
            addXiaomiAdvSwitch(audioGroup, xs, XiaomiProtocol.CONFIG_VIRTUAL_SURROUND, null, "虚拟环绕", "空间环绕效果");
            addXiaomiAdvSwitch(audioGroup, xs, XiaomiProtocol.CONFIG_ADAPTIVE_SOUND, null, "自适应音效", "按耳道与佩戴状态调整音效");
            if (audioGroup.getChildCount() > 0) {
                addDeviceCard("空间音频与音效", statusOf(CapabilityMatrix.Capability.EQ), audioGroup);
            }
        }

        // ---- 高级：触控[待验证] → 贴合度[待验证] → 通话与提示音[待验证] → 提示音[待验证]
        //           → 运动[待验证] → 高级降噪与语音助手[待验证] (XIAOMI_EXTRA_GROUPS gated) ----
        if (tabAdv) {
            if (capabilityDisplay(CapabilityMatrix.Capability.TOUCH, xs.hasTouch()) && xs.hasTouch()) {
                LinearLayout tc = Ui.column(ctx);
                TextView hint = Ui.text(ctx, "点击左/右按钮循环切换动作；不同机型可用动作不同。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                tc.addView(hint);
                for (int i = 0; i < XiaomiProtocol.TOUCH_SLOTS.length; i++) {
                    final int slot = XiaomiProtocol.TOUCH_SLOTS[i];
                    LinearLayout row = Ui.row(ctx);
                    LinearLayout.LayoutParams rlp = Ui.matchWrap();
                    rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                    TextView label = Ui.text(ctx, XiaomiProtocol.touchSlotName(slot), Tokens.SP_13, ctx.getColor(R.color.sub), false);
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
                    lp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_4));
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
                    rp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_4));
                    row.addView(rightBtn, rp);
                    xmTouchLeft[i] = leftBtn;
                    xmTouchRight[i] = rightBtn;
                    tc.addView(row, rlp);
                }
                addDeviceCard("触控设置", statusOf(CapabilityMatrix.Capability.TOUCH), tc);
            }

            if (capabilityDisplay(CapabilityMatrix.Capability.FIT, adv.fitSupport == 1) && adv.fitSupport == 1) {
                LinearLayout fit = Ui.column(ctx);
                TextView note = Ui.text(ctx, "点击开始后手机会播放低频测试音并让耳机测量贴合度，请保持双耳佩戴；收到左右耳结果后自动结束。",
                        Tokens.SP_13, ctx.getColor(R.color.sub), false);
                note.setLineSpacing(0f, 1.2f);
                fit.addView(note);
                xmFitStatus = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.text), true);
                LinearLayout.LayoutParams slp = Ui.matchWrap();
                slp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
                fit.addView(xmFitStatus, slp);
                LinearLayout resRow = Ui.row(ctx);
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                xmFitLeft = Ui.text(ctx, "左耳：未测试", Tokens.SP_15, ctx.getColor(R.color.sub), false);
                resRow.addView(xmFitLeft, Ui.weight());
                xmFitRight = Ui.text(ctx, "右耳：未测试", Tokens.SP_15, ctx.getColor(R.color.sub), false);
                resRow.addView(xmFitRight);
                fit.addView(resRow, rlp);
                xmFitBtn = Ui.button(ctx, "开始贴合度测试", true);
                Ui.clickable(xmFitBtn, () -> {
                    if (binding) return;
                    if (rt.xiaomi().adv.fitRunning) rt.xiaomiStopFitTest();
                    else rt.xiaomiStartFitTest();
                });
                LinearLayout.LayoutParams blp = Ui.wrap();
                blp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
                fit.addView(xmFitBtn, blp);
                addDeviceCard("耳塞贴合度测试", statusOf(CapabilityMatrix.Capability.FIT), fit);
            }

            // 通话与提示音：循环模式、自动接听（开关与延时同卡）、连续对话时长
            LinearLayout callGroup = Ui.column(ctx);
            if (adv.cycleLeft >= 0 && adv.cycleRight >= 0
                    && CapabilityMatrix.xiaomiExtraVisible("cycleNoise", adv.cycleLeft)
                    && CapabilityMatrix.xiaomiExtraVisible("cycleNoise", adv.cycleRight)) {
                LinearLayout cc = Ui.column(ctx);
                TextView hint = Ui.text(ctx, "长按耳机切换时依次循环的模式（左右耳分别设置，至少保留一种）。",
                        Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                cc.addView(hint);
                final int[] bits = {1, 2, 4};
                final String[] modeNames = {"关闭", "降噪", "通透"};
                final String[] earNames = {"左耳", "右耳"};
                for (int side = 0; side < 2; side++) {
                    LinearLayout row = Ui.row(ctx);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams rlp = Ui.matchWrap();
                    rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                    TextView ear = Ui.text(ctx, earNames[side], Tokens.SP_13, ctx.getColor(R.color.sub), false);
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
                        clp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
                        row.addView(chip, clp);
                        xmCycleChips[side][j] = chip;
                    }
                    cc.addView(row, rlp);
                }
                addSubGroup(callGroup, "长按降噪循环", cc);
            }
            addXiaomiAdvSwitch(callGroup, xs, XiaomiProtocol.CONFIG_AUTO_ANSWER, "autoAnswer",
                    "自动接听", "来电自动接听");
            if (adv.callAnswer >= 0 && CapabilityMatrix.xiaomiExtraVisible("callAnswer", adv.callAnswer)) {
                LinearLayout ca = Ui.column(ctx);
                int[] codes = {0, 5, 10, 15, 255};
                String[] labels = new String[codes.length];
                for (int i = 0; i < codes.length; i++) labels[i] = XiaomiProtocol.autoAnswerDelayName(codes[i]);
                xmCallAnswerChoice = Ui.selectableChoices(ctx, "自动接听延时", labels, callAnswerIndex(adv.callAnswer),
                        i -> rt.xiaomiSetCallAnswer(codes[i]));
                ca.addView(xmCallAnswerChoice.view);
                TextView hint = Ui.text(ctx, "来电等待指定时间后自动接听。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                ca.addView(hint, hlp);
                addSubGroup(callGroup, "自动接听延时", ca);
            }
            if (adv.dialogueDuration >= 0
                    && CapabilityMatrix.xiaomiExtraVisible("dialogueDuration", adv.dialogueDuration)) {
                LinearLayout dc = Ui.column(ctx);
                String[] labels = {"10 秒", "20 秒", "30 秒"};
                xmDialogueChoice = Ui.selectableChoices(ctx, "连续对话时长", labels,
                        Math.max(0, Math.min(2, adv.dialogueDuration)),
                        i -> rt.xiaomiSetDialogueDuration(i));
                dc.addView(xmDialogueChoice.view);
                TextView hint = Ui.text(ctx, "语音助手连续对话的等待时长。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                dc.addView(hint, hlp);
                addSubGroup(callGroup, "连续对话时长", dc);
            }
            if (callGroup.getChildCount() > 0) {
                addDeviceCard("通话与提示音", xiaomiExtraStatus("autoAnswer"), callGroup);
            }

            // 提示音（默认折叠）：提示音开关、提示音音量与充电盒提示音
            LinearLayout toneCol = Ui.column(ctx);
            addXiaomiAdvSwitch(toneCol, xs, XiaomiProtocol.CONFIG_PROMPT_SOUNDS, "promptSounds",
                    "提示音", "操作与状态提示音");
            if (adv.promptVolume >= 0 && adv.promptVolumeMin >= 0 && adv.promptVolumeMax >= adv.promptVolumeMin
                    && CapabilityMatrix.xiaomiExtraVisible("promptVolume", adv.promptVolume)) {
                if (toneCol.getChildCount() > 0) toneCol.addView(Ui.divider(ctx));
                int cur = Math.max(adv.promptVolumeMin, Math.min(adv.promptVolumeMax, adv.promptVolume));
                xmPromptVolSlider = Ui.slider(ctx, "提示音音量（" + adv.promptVolumeMin + "–" + adv.promptVolumeMax + "）",
                        adv.promptVolumeMin, adv.promptVolumeMax, cur, v -> rt.xiaomiSetPromptVolume(v));
                toneCol.addView(xmPromptVolSlider.view);
                TextView hint = Ui.text(ctx, "调节提示音音量。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                toneCol.addView(hint, hlp);
            }
            boolean anyCaseSound = false;
            for (int k = 0; k < 3; k++) {
                if (adv.caseVolumes[k] >= 0 && adv.caseSteps[k] >= 1
                        && CapabilityMatrix.xiaomiExtraVisible("casePrompt", adv.caseVolumes[k])) {
                    anyCaseSound = true;
                }
            }
            if (anyCaseSound) {
                if (toneCol.getChildCount() > 0) toneCol.addView(Ui.divider(ctx));
                TextView caseTitle = Ui.text(ctx, "充电盒提示音", Tokens.SP_15, ctx.getColor(R.color.text), true);
                LinearLayout.LayoutParams ctlp = Ui.matchWrap();
                ctlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                ctlp.bottomMargin = Tokens.space(ctx, Tokens.SPACE_4);
                toneCol.addView(caseTitle, ctlp);
                for (int k = 0; k < 3; k++) {
                    if (adv.caseVolumes[k] < 0 || adv.caseSteps[k] < 1) continue;
                    if (!CapabilityMatrix.xiaomiExtraVisible("casePrompt", adv.caseVolumes[k])) continue;
                    final int kind = k;
                    int max = adv.caseSteps[k] - 1;
                    int val = Math.max(0, Math.min(max, adv.caseVolumes[k]));
                    Ui.Slider sl = Ui.slider(ctx, XiaomiProtocol.caseSoundKindName(k) + "提示音音量（0–" + max + "）",
                            0, max, val, v -> { if (!binding) rt.xiaomiSetCaseSoundVolume(kind, v); });
                    toneCol.addView(sl.view);
                    xmCaseSoundSliders[k] = sl;
                }
                TextView hint = Ui.text(ctx, "分别调节开盖、合盖与充电提示音音量。",
                        Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                toneCol.addView(hint, hlp);
            }
            if (toneCol.getChildCount() > 0) {
                addFoldCard("提示音", xiaomiExtraStatus("promptSounds"), toneCol, "xm_tone", false);
            }

            // 运动
            LinearLayout miscGroup = Ui.column(ctx);
            if (adv.swimLength >= 1 && CapabilityMatrix.xiaomiExtraVisible("swimLength", adv.swimLength)) {
                LinearLayout sw = Ui.column(ctx);
                xmSwimChoice = Ui.selectableChoices(ctx, "泳池长度", new String[]{"25 米", "50 米"},
                        adv.swimLength == 2 ? 1 : (adv.swimLength == 1 ? 0 : -1),
                        i -> rt.xiaomiSetSwimLength(i == 0 ? 1 : 2));
                sw.addView(xmSwimChoice.view);
                String note = adv.swimLength == 255
                        ? "当前为自定义泳池长度；选择 25 米 / 50 米会覆盖。"
                        : "按泳池长度校准游泳数据。";
                TextView hint = Ui.text(ctx, note, Tokens.SP_12, ctx.getColor(R.color.text3), false);
                hint.setLineSpacing(0f, 1.2f);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                sw.addView(hint, hlp);
                addSubGroup(miscGroup, "泳池长度", sw);
            }
            if (miscGroup.getChildCount() > 0) {
                addDeviceCard("运动", xiaomiExtraStatus("swimLength"), miscGroup);
            }

            // 高级降噪与语音助手
            LinearLayout advNoise = Ui.column(ctx);
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_PERSONALIZED_NOISE, "personalizedNoise",
                    "个性化降噪", "针对个人耳道定制降噪");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION, "audibilityAdapt",
                    "可听度自适应", "按环境自动调整可听度");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_SMART_NOISE, "smartNoise",
                    "智能降噪", "智能识别环境噪声");
            addXiaomiAdvSwitch(advNoise, xs, XiaomiProtocol.CONFIG_ASSISTANT_WAKE, "assistantWake",
                    "语音助手唤醒", "语音助手常驻唤醒");
            if (advNoise.getChildCount() > 0) {
                addDeviceCard("高级降噪与语音助手", xiaomiExtraStatus("personalizedNoise"), advNoise);
            }
        }

        // ---- 信息：固件更新（小米 RCSP OTA / 官方指引）→ 设备信息 → 电量历史 ----
        if (tabInfo) {
            buildFirmwareCard(true);
            LinearLayout ic = Ui.column(ctx);
            addSeparated(ic, Ui.kv(ctx, "名称", xs.displayName()));
            addSeparated(ic, Ui.kv(ctx, "协议", "小米 / Redmi / POCO"));
            addSeparated(ic, Ui.kv(ctx, "VID / PID", String.format(Locale.ROOT, "%04X / %04X", xs.vendor, xs.product)));
            addSeparated(ic, Ui.kv(ctx, "固件版本", xs.version == null || xs.version.isEmpty() ? "未上报" : xs.version));
            addSeparated(ic, Ui.kv(ctx, "序列号", xs.serial == null || xs.serial.isEmpty() ? "未上报" : xs.serial));
            addSeparated(ic, Ui.kv(ctx, "蓝牙地址", rt.address() == null ? "未知" : rt.address()));
            TextView note = Ui.text(ctx, "耳机数据只保存在本机；固件可下载/选择并校验后尝试更新（实验性），也可使用官方 App。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            ic.addView(note, nlp);
            addDeviceCard("设备信息", statusOf(CapabilityMatrix.Capability.RENAME_INFO), ic);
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

    /**
     * Adds one Xiaomi CONFIG_* switch row when the device reported it and (for extra
     * groups tracked in {@link CapabilityMatrix#XIAOMI_EXTRA_GROUPS}) the runtime field
     * is not -1; returns true when added.
     */
    private boolean addXiaomiAdvSwitch(LinearLayout col, PodRuntime.XiaomiState xs, int configId,
                                       String extraKey, String label, String sub) {
        int val = xiaomiBoolValue(xs, configId);
        if (val < 0) return false;
        if (extraKey != null && !CapabilityMatrix.xiaomiExtraVisible(extraKey, val)) return false;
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
        syncText(nameView, xs.displayName());
        if (subView != null) {
            String sub = xiaomiSubline(xs);
            syncText(subView, sub);
            subView.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (metaView != null) syncText(metaView, xiaomiMetaText(xs));
        boolean readout = batteryReadoutAllowed();
        for (int i = 0; i < 3; i++) {
            int level = readout ? (i == 0 ? xs.left : i == 1 ? xs.right : xs.caseLevel) : -1;
            boolean chg = readout && (i == 0 ? xs.leftCharging : i == 1 ? xs.rightCharging : xs.caseCharging);
            if (batteryVal[i] != null) syncText(batteryVal[i], level >= 0 ? level + "%" : "--");
            if (batteryHint[i] != null) syncText(batteryHint[i], level >= 0 && chg ? "充电中" : "");
            if (batteryIcons[i] != null) batteryIcons[i].set(level, chg);
        }
        if (skelError != null) {
            String err = xs.error == null ? "" : xs.error;
            syncText(skelError, err);
            skelError.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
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
        fwStatus = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.text), true);
        col.addView(fwStatus);
        fwDetail = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
        fwDetail.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams dlp = Ui.matchWrap();
        dlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        col.addView(fwDetail, dlp);
        TextView fwNote = Ui.text(ctx, xiaomi
                        ? "版本对照 + 固件下载/本机文件校验 + RCSP 更新（实验性，需真机验证；也可使用官方 App）。"
                        : "版本对照与 Apple 官方升级指引；Android 无公开刷写通道，请在 iPhone/iPad/Mac 或官方 App 完成升级。",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        fwNote.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams rnlp = Ui.matchWrap();
        rnlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        col.addView(fwNote, rnlp);
        if (xiaomi) {
            fwOtaInfo = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            fwOtaInfo.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams oilp = Ui.matchWrap();
            oilp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(fwOtaInfo, oilp);
            fwOtaStaged = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.sub), false);
            fwOtaStaged.setLineSpacing(0f, 1.2f);
            fwOtaStaged.setVisibility(View.GONE);
            LinearLayout.LayoutParams oslp = Ui.matchWrap();
            oslp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(fwOtaStaged, oslp);
            fwOtaStatus = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            fwOtaStatus.setLineSpacing(0f, 1.2f);
            fwOtaStatus.setVisibility(View.GONE);
            LinearLayout.LayoutParams ostlp = Ui.matchWrap();
            ostlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(fwOtaStatus, ostlp);
            LinearLayout otaRow1 = Ui.row(ctx);
            LinearLayout.LayoutParams or1 = Ui.matchWrap();
            or1.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            fwDownloadBtn = Ui.button(ctx, "下载固件", false);
            Ui.clickable(fwDownloadBtn, this::confirmDownloadXiaomiFirmware);
            otaRow1.addView(fwDownloadBtn);
            fwPickBtn = Ui.button(ctx, "选择文件", false);
            Ui.clickable(fwPickBtn, this::pickXiaomiFirmwareFile);
            LinearLayout.LayoutParams pklp = Ui.wrap();
            pklp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            otaRow1.addView(fwPickBtn, pklp);
            col.addView(otaRow1, or1);
            LinearLayout otaRow2 = Ui.row(ctx);
            LinearLayout.LayoutParams or2 = Ui.matchWrap();
            or2.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            fwStartBtn = Ui.button(ctx, "开始更新", true);
            Ui.clickable(fwStartBtn, this::confirmStartXiaomiOta);
            otaRow2.addView(fwStartBtn);
            fwClearFileBtn = Ui.button(ctx, "移除固件", false);
            fwClearFileBtn.setVisibility(View.GONE);
            Ui.clickable(fwClearFileBtn, () -> {
                rt.clearXiaomiStagedFirmware();
                host.toast("已移除已选固件");
                refresh();
            });
            LinearLayout.LayoutParams cflp = Ui.wrap();
            cflp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            otaRow2.addView(fwClearFileBtn, cflp);
            col.addView(otaRow2, or2);
            // 2.5.0: 「开始更新」常驻可见；未就绪时用提示行说明下一步，避免"没有更新按钮"的困惑。
            fwStartHint = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            fwStartHint.setLineSpacing(0f, 1.15f);
            fwStartHint.setVisibility(View.GONE);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(fwStartHint, hlp);
        }
        addFirmwareTimelineViews(col);
        LinearLayout row = Ui.row(ctx);
        row.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
        fwButton = Ui.button(ctx, "检查固件更新", false);
        Ui.clickable(fwButton, () -> rt.checkFirmwareUpdates());
        row.addView(fwButton);
        fwMsg = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        fwMsg.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams mlp = Ui.weight();
        mlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        row.addView(fwMsg, mlp);
        col.addView(row);
        LinearLayout row2 = Ui.row(ctx);
        row2.setPadding(0, Tokens.space(ctx, Tokens.SPACE_8), 0, 0);
        fwDetailsBtn = Ui.button(ctx, "固件详情", false);
        Ui.clickable(fwDetailsBtn, () -> showFirmwareDetailsDialog(fwIsXiaomi));
        row2.addView(fwDetailsBtn);
        fwGuideBtn = Ui.button(ctx, "升级指引", false);
        Ui.clickable(fwGuideBtn, () -> showFirmwareGuideDialog(fwIsXiaomi));
        LinearLayout.LayoutParams glp = Ui.wrap();
        glp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        row2.addView(fwGuideBtn, glp);
        col.addView(row2);
        if (xiaomi) {
            fwOpenAppBtn = Ui.button(ctx, "打开小米耳机", false);
            Ui.clickable(fwOpenAppBtn, () -> openVendorApp(Brands.Brand.XIAOMI));
            LinearLayout.LayoutParams olp = Ui.wrap();
            olp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(fwOpenAppBtn, olp);
        }
        addDeviceCard("固件更新", statusOf(CapabilityMatrix.Capability.FIRMWARE), col);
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
            sb.append("\n\n说明：以上目录来自社区维护的 MiBudsM8 固件版本索引；带 HTTPS 链接与 MD5 的条目可在设备页「下载固件」并校验后尝试 RCSP 更新（实验性，需真机验证），也可手动选择本机固件文件；也可打开「小米耳机」官方 App 完成升级。第三方固件存在风险，请自行确认来源并承担后果。");
            showFirmwareDialog("小米固件详情", sb.toString(), "", "", "", Brands.Brand.XIAOMI);
        } else {
            sb.append("\n官方支持页：").append(Firmware.APPLE_FW_PAGE);
            sb.append("\n\n升级方式：AirPods / Beats 固件由 iOS / iPadOS / macOS 或 Android 系统在后台自动推送（连接并充电时）。Android 暂无公开的 AACP/UARP 刷写通道，本应用提供版本对照与 Apple 官方升级指引，不执行 AirPods 刷写。若长时间未更新，可参考 Apple 官方支持页。");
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
        int pad = Tokens.space(ctx, Tokens.SPACE_16);
        sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, 0);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView tv = Ui.text(ctx, body, Tokens.SP_13, ctx.getColor(R.color.text), false);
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
            if (brand == Brands.Brand.APPLE) {
                host.toast("AirPods / Beats 请使用 iPhone 系统设置或 Beats App");
                return;
            }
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
        if (fwIsXiaomi) bindXiaomiFirmwareUpdate();
        bindFirmwareTimeline();
    }

    private void bindXiaomiFirmwareUpdate() {
        if (fwOtaInfo == null) return;
        Firmware.XiaomiEntry pkg = rt.xiaomiFirmwarePackage();
        boolean busy = rt.xiaomiOtaBusy();
        boolean staged = rt.xiaomiStagedFirmware();
        boolean offline = rt.offline();
        StringBuilder info = new StringBuilder();
        if (pkg != null) {
            info.append("目录固件包：").append(pkg.model).append(' ').append(pkg.version);
            if (pkg.region != null && !pkg.region.isEmpty()) info.append(" · ").append(pkg.region);
            info.append("\nMD5：").append(pkg.md5).append(" · 来源：MiBudsM8 在线目录");
        } else {
            info.append("目录暂无带 HTTPS 链接与 MD5 的固件包；可点「检查固件更新」刷新在线目录，或点「选择文件」使用本机固件。");
        }
        syncText(fwOtaInfo, info.toString());
        if (fwOtaStaged != null) {
            if (staged) {
                fwOtaStaged.setVisibility(View.VISIBLE);
                syncText(fwOtaStaged, "已选固件：" + rt.xiaomiStagedLabel()
                        + "\nMD5：" + rt.xiaomiStagedMd5()
                        + (rt.xiaomiStagedVerified() ? "（已匹配目录 MD5）" : "（未匹配目录 MD5，请谨慎确认来源）"));
                fwOtaStaged.setTextColor(ctx.getColor(rt.xiaomiStagedVerified() ? R.color.sub : R.color.warn));
            } else {
                fwOtaStaged.setVisibility(View.GONE);
            }
        }
        if (fwOtaStatus != null) {
            String err = rt.xiaomiOtaError();
            String msg = rt.xiaomiOtaMessage();
            String text;
            int color;
            if (err != null && !err.isEmpty()) {
                text = err;
                color = R.color.danger;
            } else if (rt.xiaomiOtaRunning()) {
                text = "正在更新：" + (msg == null ? "" : msg);
                color = R.color.accent;
            } else if (rt.xiaomiOtaDownloading()) {
                text = "正在下载：" + (msg == null ? "" : msg);
                color = R.color.accent;
            } else if (msg != null && !msg.isEmpty()) {
                text = msg;
                color = R.color.sub;
            } else {
                text = "";
                color = R.color.text3;
            }
            fwOtaStatus.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            syncText(fwOtaStatus, text);
            fwOtaStatus.setTextColor(ctx.getColor(color));
        }
        boolean connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        boolean canDownload = !busy && pkg != null && !offline && connected;
        if (fwDownloadBtn != null) {
            fwDownloadBtn.setEnabled(canDownload);
            fwDownloadBtn.setAlpha(canDownload ? 1f : 0.45f);
            Ui.styleButton(ctx, fwDownloadBtn, rt.xiaomiOtaDownloading() ? "下载中…" : "下载固件", false);
        }
        if (fwPickBtn != null) {
            boolean en = !busy;
            fwPickBtn.setEnabled(en);
            fwPickBtn.setAlpha(en ? 1f : 0.45f);
        }
        if (fwStartBtn != null) {
            // 常驻可见：未暂存固件时置灰，由下方提示行解释原因（2.5.0 可发现性修复）。
            fwStartBtn.setVisibility(View.VISIBLE);
            boolean en = staged && !busy && connected && !rt.isDemo();
            fwStartBtn.setEnabled(en);
            fwStartBtn.setAlpha(en ? 1f : 0.45f);
        }
        if (fwClearFileBtn != null) {
            boolean show = staged && !busy;
            fwClearFileBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (fwStartHint != null) {
            String hint;
            if (busy) {
                hint = "";
            } else if (!staged) {
                hint = "提示：先点「下载固件」或「选择文件」备好固件包，「开始更新」才会可点。";
            } else if (!connected) {
                hint = "提示：请先连接耳机，再开始更新。";
            } else if (rt.isDemo()) {
                hint = "提示：演示模式不支持写入固件。";
            } else {
                hint = "";
            }
            fwStartHint.setVisibility(hint.isEmpty() ? View.GONE : View.VISIBLE);
            syncText(fwStartHint, hint);
        }
    }

    private void confirmDownloadXiaomiFirmware() {
        Firmware.XiaomiEntry pkg = rt.xiaomiFirmwarePackage();
        if (pkg == null) {
            host.toast("目录暂无可用固件包，请先检查固件更新或选择本机文件");
            return;
        }
        new AlertDialog.Builder(ctx)
                .setTitle("下载固件")
                .setMessage("将从在线目录下载 " + pkg.model + " " + pkg.version
                        + (pkg.region == null || pkg.region.isEmpty() ? "" : "（" + pkg.region + "）")
                        + "，校验 MD5 后保存到应用缓存，不会立即写入耳机。\n\n来源为社区维护的 MiBudsM8 索引，第三方固件存在风险，请确认型号/区域匹配。")
                .setPositiveButton("下载并校验", (d, w) -> rt.downloadXiaomiFirmware())
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickXiaomiFirmwareFile() {
        if (rt.xiaomiOtaBusy()) {
            host.toast("固件任务进行中，请稍候");
            return;
        }
        host.pickXiaomiFirmwareFile();
    }

    private void confirmStartXiaomiOta() {
        if (!rt.xiaomiStagedFirmware()) {
            host.toast("请先下载或选择固件文件");
            return;
        }
        final String label = rt.xiaomiStagedLabel();
        final boolean verified = rt.xiaomiStagedVerified();
        PodRuntime.XiaomiState xs = rt.xiaomi();
        String battery = xs == null ? "未知" : (xs.left + "/" + xs.right + "%"
                + (xs.leftCharging || xs.rightCharging ? "（充电中）" : ""));
        String msg = "即将写入固件：" + label
                + "\n当前版本：" + (rt.xiaomi().version == null || rt.xiaomi().version.isEmpty() ? "未上报" : rt.xiaomi().version)
                + "\n双耳电量：" + battery
                + "\nMD5：" + (verified ? "已匹配目录" : "未匹配目录（来源未经校验）")
                + "\n\n更新期间请保持耳机与手机连接、不要关闭应用或蓝牙；固件写入失败或第三方固件可能导致耳机无法使用且通常无法回滚。确认开始更新？";
        new AlertDialog.Builder(ctx)
                .setTitle("确认固件更新")
                .setMessage(msg)
                .setPositiveButton("开始更新", (d, w) -> {
                    rt.startXiaomiOta();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addFirmwareTimelineViews(LinearLayout parent) {
        fwTimeline = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        fwTimeline.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(fwTimeline, tlp);
        fwPendingView = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.warn), true);
        fwPendingView.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = Ui.matchWrap();
        plp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(fwPendingView, plp);
        fwConfirmBtn = Ui.button(ctx, "确认升级完成", false);
        fwConfirmBtn.setVisibility(View.GONE);
        Ui.clickable(fwConfirmBtn, () -> {
            rt.confirmFirmwareChange();
            host.toast("已确认版本变化并写入固件时间线");
        });
        LinearLayout.LayoutParams clp = Ui.wrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(fwConfirmBtn, clp);
        fwLogView = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        fwLogView.setLineSpacing(0f, 1.2f);
        fwLogView.setVisibility(View.GONE);
        LinearLayout.LayoutParams llp = Ui.matchWrap();
        llp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(fwLogView, llp);
        fwClearLogBtn = Ui.button(ctx, "清除记录", false);
        fwClearLogBtn.setVisibility(View.GONE);
        Ui.clickable(fwClearLogBtn, () -> {
            rt.clearFirmwareLog();
            host.toast("固件时间线记录已清除");
        });
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        parent.addView(fwClearLogBtn, blp);
    }

    private void bindFirmwareTimeline() {
        if (fwTimeline == null) return;
        FirmwareTimeline.Pending pending = rt.firmwarePending();
        FirmwareTimeline.Seen seen = rt.firmwareSeen();
        String cur = rt.currentFirmwareVersion();
        StringBuilder sb = new StringBuilder();
        sb.append("升级时间线：更新前核对 → 写入固件/官方 App 升级 → 重连确认版本\n");
        sb.append("升级前检查：电量≥30%（建议≥50%）· 双耳在盒/开盖 · 保持连接与前台\n");
        if (pending != null) {
            sb.append("待确认：版本曾记录为 ").append(pending.from).append("，当前为 ").append(pending.to);
        } else if (cur.isEmpty()) {
            sb.append("当前固件未上报；重新连接后自动比对");
        } else if (seen != null) {
            sb.append("上次记录：").append(seen.version).append("（").append(formatCheckedAt(seen.at)).append("）");
        } else {
            sb.append("升级完成后重新连接，这里会自动比对");
        }
        syncText(fwTimeline, sb.toString());
        if (fwPendingView != null) {
            boolean show = pending != null;
            syncText(fwPendingView, show ? "检测到版本变为 " + pending.to + " · 待确认（不代表升级成功）" : "");
            fwPendingView.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (fwConfirmBtn != null) fwConfirmBtn.setVisibility(pending != null ? View.VISIBLE : View.GONE);
        List<FirmwareTimeline.Entry> log = rt.firmwareLog();
        if (fwLogView != null) {
            if (log.isEmpty()) {
                fwLogView.setVisibility(View.GONE);
            } else {
                StringBuilder lb = new StringBuilder("本机固件记录（最多 10 条，仅本机保存版本与时间，不上传）");
                for (int i = Math.max(0, log.size() - 10); i < log.size(); i++) {
                    FirmwareTimeline.Entry e = log.get(i);
                    lb.append('\n').append(formatCheckedAt(e.t)).append("  ").append(e.from).append(" → ").append(e.to);
                }
                syncText(fwLogView, lb.toString());
                fwLogView.setVisibility(View.VISIBLE);
            }
        }
        if (fwClearLogBtn != null) fwClearLogBtn.setVisibility(log.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String formatCheckedAt(long t) {
        try {
            return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new java.util.Date(t));
        } catch (Throwable e) {
            return "";
        }
    }

    /** L-scale readout unit: 12sp label + icon, 32sp/600 value (auto-fits at 1.3×), 12sp hint. */
    private LinearLayout batteryCol(int index, String label) {
        LinearLayout col = Ui.column(ctx);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout labelRow = Ui.row(ctx);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView lbl = Ui.text(ctx, label, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        lbl.setIncludeFontPadding(false);
        lbl.setSingleLine(true);
        labelRow.addView(lbl);
        batteryIcons[index] = new BatteryIconView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 10));
        ilp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_4));
        labelRow.addView(batteryIcons[index], ilp);
        col.addView(labelRow);
        batteryVal[index] = Ui.text(ctx, "--", Tokens.SP_32, ctx.getColor(R.color.text), true);
        batteryVal[index].setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        batteryVal[index].setIncludeFontPadding(false);
        batteryVal[index].setSingleLine(true);
        batteryVal[index].setAutoSizeTextTypeUniformWithConfiguration(
                (int) Tokens.SP_24, (int) Tokens.SP_32, 1, TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams vlp = Ui.matchWrap();
        vlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
        col.addView(batteryVal[index], vlp);
        batteryHint[index] = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.green), true);
        batteryHint[index].setIncludeFontPadding(false);
        batteryHint[index].setSingleLine(true);
        col.addView(batteryHint[index]);
        return col;
    }

    private boolean hasHeadGestures(Session.State st) {
        // Head gestures are an AirPods capability; Beats / unknown families stay gated.
        CapabilityMatrix.Family fam = rt.family();
        if (fam != CapabilityMatrix.Family.AIRPODS_PRO3 && fam != CapabilityMatrix.Family.AIRPODS_OTHER) return false;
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
            String subline = appleSubline(st);
            syncText(subView, subline);
            subView.setVisibility(subline.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (metaView != null) syncText(metaView, appleMetaText(st));
        if (skelError != null) skelError.setVisibility(View.GONE);
        if (batteryReadoutAllowed() && st.batterySingle != null) {
            bindBattery(0, st.batterySingle.level, st.batterySingle.status == 1);
        } else if (batteryReadoutAllowed() && st.hasBattery()) {
            bindBattery(0, st.batteryLeft != null ? st.batteryLeft.level : -1, st.batteryLeft != null && st.batteryLeft.status == 1);
            bindBattery(1, st.batteryRight != null ? st.batteryRight.level : -1, st.batteryRight != null && st.batteryRight.status == 1);
            bindBattery(2, st.batteryCase != null ? st.batteryCase.level : -1, st.batteryCase != null && st.batteryCase.status == 1);
        } else {
            for (int i = 0; i < 3; i++) bindBattery(i, -1, false);
        }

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
        if (headGestureSwitch != null) syncSwitch(headGestureSwitch, rt.headGesturesEffective());
        if (headGestureStatus != null) {
            String status = rt.headGesturesEffective() ? rt.gestureStatus() : "";
            if ((status == null || status.isEmpty()) && rt.headGesturesEffective()) {
                status = rt.callState() == 1 ? "检测到来电，等待手势…" : "";
            }
            syncText(headGestureStatus, status);
            headGestureStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        }
        bindBatteryHistory();
        if (findActive && findLabel != null && signalBars != null) {
            String scanErr = rt.scanError();
            if (scanErr != null && !scanErr.isEmpty()) {
                syncText(findLabel, scanErr);
                signalBars.setBars(0, null);
            } else {
                int bars = signalBars(rt.scanRssi(), rt.scanRssiAt());
                boolean searching = rt.scanRssiAt() == 0 || rt.scanRssi() == 0
                        || System.currentTimeMillis() - rt.scanRssiAt() > 10000;
                syncText(findLabel, signalLabel(rt.scanRssi(), rt.scanRssiAt()));
                signalBars.setBars(bars, searching ? null : SignalBarsView.levelText(bars));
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
