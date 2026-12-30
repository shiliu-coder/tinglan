package com.podbridge.app.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.core.Firmware;
import com.podbridge.app.core.FirmwareTimeline;
import com.podbridge.app.core.Policy;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 首页「此刻」: 0–1 exception strip, the tide hero card (112dp ring + halo + waves),
 * capability status line, M-scale readings, trusted battery freshness micro line,
 * mode segment, media controls, ≤2 actions, device switcher row and ≤3 new-info rows.
 *
 * <p>All visibility and readout decisions come from {@link CapabilityMatrix} plus the
 * runtime flags on {@link PodRuntime}; the classic 2.0.2 home lives in {@link HomeLegacy}
 * and is used only when {@link PodRuntime#homeClassic()} is on.</p>
 */
public final class HomePage extends Page {
    private static final int HERO_RING_DP = 112;
    private static final int HERO_GLOW_DP = 144;
    private static final int HERO_MONOGRAM_DP = 28;
    private static final int CAP_LINE_HEIGHT_DP = 24;
    private static final int SPARK_HEIGHT_LEGACY_DP = 68;
    private static final int STRIP_MIN_HEIGHT_DP = 56;
    private static final long SLOW_CONNECT_MS = 8000L;
    private static final long BATTERY_STALE_MS = 10L * 60L * 1000L;

    private static final int READ_AIRPODS_MULTI = 0;
    private static final int READ_AIRPODS_SINGLE = 1;
    private static final int READ_XIAOMI = 2;
    private static final int READ_THIRDPARTY = 3;

    private final AppUpdater updater;
    private final AppUpdater.Listener updateListener = this::refresh;
    private final HomeLegacy legacy;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable slowHintRunnable = new Runnable() {
        @Override
        public void run() {
            if (slowHint != null && rt.connection() == PodRuntime.Connection.CONNECTING) {
                slowHint.setVisibility(View.VISIBLE);
            }
        }
    };

    // exception strip
    private int stripLevel;
    private TextView stripTitle, stripDetail, stripBtn;
    private boolean lowBatteryDismissed;
    private boolean corePermissionRequested;

    // connecting
    private TextView slowHint;

    // hero card
    private TextView heroName, heroSub, heroCapLine, heroMicro, heroUnderRing, heroError;
    private BatteryRingView heroRing;
    private TextView[] readVal = new TextView[3];
    private TextView[] readNote = new TextView[3];
    private int readCount;
    private int readMode;
    private SegmentedControl modeSeg;
    private LinearLayout findActionBox;
    private TextView findAction;
    private TextView mediaInfo;
    private TextView infoCharge;

    // new info trend
    private SparkView sparkView;
    private TextView historySub;
    private float[] historyValues;

    private boolean findAfterPermission;

    public HomePage(Host host) {
        super(host);
        updater = AppUpdater.get(ctx);
        updater.addListener(updateListener);
        legacy = new HomeLegacy(this);
    }

    @Override
    public void onDestroy() {
        updater.removeListener(updateListener);
        handler.removeCallbacks(slowHintRunnable);
        super.onDestroy();
    }

    @Override
    public void onPermissionResult() {
        if (rt.homeClassic()) {
            legacy.onPermissionResult();
            return;
        }
        if (corePermissionRequested && Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION)) {
            corePermissionRequested = false;
        }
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
            host.openRoute("control");
        }
    }

    // ---- helpers -----------------------------------------------------------
    private boolean scanPermOk() {
        return ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean capabilityDisplay(CapabilityMatrix.Capability cap, boolean runtime) {
        return CapabilityMatrix.display(rt.family(), cap, runtime);
    }

    /** Battery numbers may render only when the matrix allows a readout for this family. */
    private boolean batteryReadoutAllowed() {
        return CapabilityMatrix.readout(rt.family(), CapabilityMatrix.Capability.BATTERY);
    }

    private boolean mediaAllowed() {
        return CapabilityMatrix.display(rt.family(), CapabilityMatrix.Capability.MEDIA, true);
    }

    private boolean findAllowed() {
        if (rt.thirdPartyMode()) return false;
        return CapabilityMatrix.display(rt.family(), CapabilityMatrix.Capability.FIND, true);
    }

    private boolean firmwareInfoAllowed() {
        CapabilityMatrix.Family fam = rt.family();
        return CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.FIRMWARE);
    }

    private String errorText() {
        String e = rt.error();
        return e == null ? "" : e.trim();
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
        return a == null ? "" : a;
    }

    private String deviceName(Session.State st) {
        if (rt.thirdPartyMode()) return rt.thirdParty().displayName();
        if (rt.xiaomiMode()) return rt.xiaomi().displayName();
        return st.name();
    }

    private String connectedDeviceName() {
        return deviceName(rt.state());
    }

    private Firmware.Result firmwareResult() {
        if (rt.connection() != PodRuntime.Connection.CONNECTED) return null;
        if (rt.thirdPartyMode()) return null;
        return rt.xiaomiMode() ? rt.xiaomiFirmwareResult() : rt.appleFirmwareResult();
    }

    private boolean firmwareCatalogUpdate() {
        Firmware.Result r = firmwareResult();
        return r != null && r.status == Firmware.Status.UPDATE_AVAILABLE;
    }

    private String lowBatteryDetail(Session.State st) {
        if (rt.connection() != PodRuntime.Connection.CONNECTED) return null;
        if (!batteryReadoutAllowed()) return null;
        int threshold = rt.effectiveLowBatteryThreshold();
        if (threshold <= 0) return null;
        Policy.LowBatteryResult hit;
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            if (ts.battery < 0) return null;
            hit = Policy.lowBatteryHit(threshold, null, null, Policy.level(ts.battery, false), null);
        } else if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            hit = Policy.lowBatteryHit(threshold,
                    Policy.level(xs.left, xs.leftCharging),
                    Policy.level(xs.right, xs.rightCharging),
                    null,
                    Policy.level(xs.caseLevel, xs.caseCharging));
        } else {
            hit = Policy.lowBatteryHit(threshold,
                    st.batteryLeft == null ? null : Policy.level(st.batteryLeft.level, st.batteryLeft.status == 1),
                    st.batteryRight == null ? null : Policy.level(st.batteryRight.level, st.batteryRight.status == 1),
                    st.batterySingle == null ? null : Policy.level(st.batterySingle.level, st.batterySingle.status == 1),
                    null);
        }
        if (!hit.isLow()) return null;
        String which;
        switch (hit.hit) {
            case LEFT:
                which = "左耳";
                break;
            case RIGHT:
                which = "右耳";
                break;
            case CASE:
                which = "充电盒";
                break;
            case SINGLE:
            default:
                which = "耳机";
                break;
        }
        return which + "电量 " + hit.level + "%，请注意充电";
    }

    /** 7-level priority: permission → bluetooth → connect error → update ready/downloading →
     * new version → firmware catalog update → low battery (readout gate + session dismiss). */
    private int exceptionLevel(Session.State st, PodRuntime.Connection conn) {
        if (!Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION)) return 1;
        if (!Readiness.isOk(ctx, Readiness.Item.SYSTEM_BLUETOOTH)) return 2;
        if (conn == PodRuntime.Connection.DISCONNECTED && !errorText().isEmpty()) return 3;
        if (conn != PodRuntime.Connection.CONNECTED) return 0;
        AppUpdater.State us = updater.state();
        if (us.readyToInstall || us.downloading) return 4;
        if (us.hasUpdate) return 5;
        if (firmwareCatalogUpdate()) return 6;
        if (!lowBatteryDismissed && lowBatteryDetail(st) != null) return 7;
        return 0;
    }

    private boolean anyCharging(Session.State st) {
        if (rt.connection() != PodRuntime.Connection.CONNECTED) return false;
        if (!batteryReadoutAllowed()) return false;
        if (rt.thirdPartyMode()) return false;
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            return xs.leftCharging || xs.rightCharging || xs.caseCharging;
        }
        return (st.batteryLeft != null && st.batteryLeft.status == 1)
                || (st.batteryRight != null && st.batteryRight.status == 1)
                || (st.batteryCase != null && st.batteryCase.status == 1)
                || (st.batterySingle != null && st.batterySingle.status == 1);
    }

    private int headlineBattery(Session.State st) {
        if (!batteryReadoutAllowed()) return -1;
        if (rt.thirdPartyMode()) return rt.thirdParty().battery;
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            int head = -1;
            if (xs.left >= 0) head = xs.left;
            if (xs.right >= 0) head = head < 0 ? xs.right : Math.min(head, xs.right);
            if (xs.caseLevel >= 0) head = head < 0 ? xs.caseLevel : Math.min(head, xs.caseLevel);
            return head;
        }
        return st.headlineBattery();
    }

    private List<Float> recentHistory() {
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

    private List<PodRuntime.DeviceEntry> safeBonded() {
        List<PodRuntime.DeviceEntry> out = new ArrayList<>();
        if (!Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION) || !rt.isBluetoothEnabled()) return out;
        try {
            out.addAll(rt.bondedDevices());
        } catch (Throwable ignored) {
        }
        return out;
    }

    private List<PodRuntime.DeviceEntry> bondedEarbuds() {
        List<PodRuntime.DeviceEntry> out = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : safeBonded()) {
            if (DeviceProfiles.isEarbudKind(d.kind) || d.airpods || d.xiaomi || d.thirdParty) out.add(d);
        }
        return out;
    }

    private boolean isCurrentDevice(PodRuntime.DeviceEntry d) {
        String cur = rt.address();
        return cur != null && d.address != null && cur.equalsIgnoreCase(d.address);
    }

    private String bondedName(PodRuntime.DeviceEntry d) {
        String saved = rt.profileName(d.address);
        return saved != null && !saved.isEmpty() ? saved : d.name;
    }

    private List<String> otherEarbudNames() {
        List<String> out = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : bondedEarbuds()) {
            if (!isCurrentDevice(d)) out.add(bondedName(d));
        }
        return out;
    }

    private static String joinList(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(s);
        }
        return sb.toString();
    }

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
            sb.append(joinList(group, "·")).append(' ').append(status.label);
        }
        return sb.length() == 0 ? "" : sb.append(" ›").toString();
    }

    private String deviceSubtitle(Session.State st) {
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            String fw = ts.firmware == null || ts.firmware.isEmpty() ? null : "固件 " + ts.firmware;
            return join(" · ", ts.gattConnected ? "标准 BLE 已连接" : "系统音频已连接", fw);
        }
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            String fw = xs.version != null && !xs.version.isEmpty() ? "固件 " + xs.version : null;
            String ear = xs.inEarRaw >= 0 ? XiaomiProtocol.parseInEar(xs.inEarRaw).label() : null;
            String charging = anyCharging(st) ? "充电中" : null;
            return join(" · ", "小米 / Redmi 耳机", fw, ear, charging);
        }
        String model = st.model() != null ? st.model().name : st.modelNumber();
        String fw = firmwareInfoAllowed() && st.firmwareVersion() != null && !st.firmwareVersion().isEmpty()
                ? "固件 " + st.firmwareVersion() : null;
        String ear = st.hasEar ? earLabel(st.earSummary()) : null;
        return join(" · ", model, fw, ear, anyCharging(st) ? "充电中" : null);
    }

    private String batteryFreshnessText() {
        if (!batteryReadoutAllowed()) return "更新时间未知";
        com.podbridge.app.core.BatteryStamp stamp = rt.batteryStamp();
        if (stamp == null || !stamp.known()) return "更新时间未知";
        long age = stamp.age(System.currentTimeMillis());
        String src = stamp.displaySource();
        if (age < 0) return src + " · 更新时间未知";
        if (age < 60_000L) return src + " · 刚刚更新";
        long minutes = Math.max(1L, age / 60_000L);
        if (age < BATTERY_STALE_MS) return src + " · " + minutes + " 分钟前更新";
        return src + " · 已 " + minutes + " 分钟未更新 · 可能已过期";
    }

    private String findButtonLabel() {
        if (rt.xiaomiMode()) return rt.xiaomi().ringing ? "停止响铃" : "查找耳机";
        return rt.isFinding() ? "停止查找" : "查找耳机";
    }

    private void onFindClick() {
        if (rt.xiaomiMode()) {
            rt.xiaomiFind(!rt.xiaomi().ringing);
        } else if (!rt.thirdPartyMode()) {
            if (rt.isFinding()) {
                rt.setFinding(false);
            } else if (!scanPermOk()) {
                findAfterPermission = true;
                host.requestCorePermissions();
            } else {
                rt.setFinding(true);
                host.openRoute("control");
            }
        }
    }

    private static int selectedModeIndex(Session.State st) {
        int mode = st.listeningMode();
        for (Controls.ListeningMode m : Controls.ListeningMode.values()) {
            if (m.value == mode) return m.value - 1;
        }
        return -1;
    }

    private GradientDrawable surfaceBackground(int radiusToken) {
        GradientDrawable bg = new GradientDrawable();
        if (rt.backgroundStyle() != 0) {
            int cardColor = ctx.getColor(R.color.card);
            bg.setColor((cardColor & 0x00FFFFFF) | 0xD9000000);
            bg.setStroke(Math.max(1, Ui.dp(ctx, 0.5f)), ctx.getColor(R.color.glassStroke));
        } else {
            bg.setColor(ctx.getColor(R.color.card));
        }
        bg.setCornerRadius(Ui.dp(ctx, radiusToken));
        return bg;
    }

    private LinearLayout.LayoutParams topMargin(int px) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = px;
        return lp;
    }

    private void addSurfaceCard(View card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8),
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
        container.addView(card, lp);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        if (rt.homeClassic()) return "L|" + legacy.key(st, conn);
        StringBuilder k = new StringBuilder("H|").append(conn.ordinal()).append('|')
                .append(rt.thirdPartyMode() ? 'T' : rt.xiaomiMode() ? 'X' : 'A').append('|')
                .append(rt.family().ordinal()).append('|')
                .append(Readiness.fingerprint(ctx)).append('|')
                .append(scanPermOk() ? 's' : '-').append('|')
                .append(rt.hasSavedDevice() ? 'r' : '-').append('|')
                .append(exceptionLevel(st, conn));
        AppUpdater.State us = updater.state();
        k.append('|').append(us.hasUpdate ? 'U' : '-').append(us.readyToInstall ? 'R' : '-')
                .append(us.downloading ? 'D' : '-').append(us.canInstallPackages ? 'i' : '-');
        if (conn != PodRuntime.Connection.CONNECTED) {
            k.append('|').append(rt.isDemo() ? 'd' : '-');
            k.append('|').append(errorText());
            if (conn == PodRuntime.Connection.CONNECTING) {
                k.append('|').append(connectingName()).append('|').append(connectingAddress());
            }
            return k.toString();
        }
        k.append('|').append(rt.modeControllable() ? 'm' : '-');
        k.append('|').append(mediaAllowed() ? 'M' : '-');
        k.append('|').append(findAllowed() ? 'F' : '-');
        k.append('|').append(batteryReadoutAllowed() ? 'b' : '-');
        k.append('|').append(recentHistory().size() >= 2 ? 'h' : '-');
        k.append('|').append(anyCharging(st) ? 'c' : '-');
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
        k.append("|fwT:").append(rt.firmwareTimelineSignature());
        k.append('|');
        for (PodRuntime.DeviceEntry d : safeBonded()) {
            k.append(d.name).append('\u0001').append(d.address).append('\u0001')
                    .append(d.kind == null ? "" : d.kind.name()).append('\u0001')
                    .append(d.systemConnected == null ? "?" : d.systemConnected ? "1" : "0").append('\u0002');
        }
        return k.toString();
    }

    // ---- rebuild -----------------------------------------------------------
    private void resetFields() {
        stripTitle = stripDetail = stripBtn = null;
        slowHint = null;
        heroRing = null;
        heroName = heroSub = heroCapLine = heroMicro = heroUnderRing = heroError = null;
        readVal = new TextView[3];
        readNote = new TextView[3];
        readCount = 0;
        readMode = READ_AIRPODS_MULTI;
        modeSeg = null;
        findActionBox = null;
        findAction = null;
        mediaInfo = null;
        infoCharge = null;
        sparkView = null;
        historySub = null;
        historyValues = null;
    }

    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        resetFields();
        handler.removeCallbacks(slowHintRunnable);
        if (rt.homeClassic()) {
            legacy.build(this, st, conn);
            return;
        }
        addLargeTitle("首页");
        stripLevel = exceptionLevel(st, conn);
        if (stripLevel != 0) buildExceptionStrip(st, conn);
        if (conn == PodRuntime.Connection.CONNECTING) {
            buildConnectingCard();
            handler.postDelayed(slowHintRunnable, SLOW_CONNECT_MS);
            return;
        }
        if (conn != PodRuntime.Connection.CONNECTED) {
            buildWelcomeCard();
            return;
        }
        buildHeroCard(st);
        buildSwitcherRow();
        buildNewInfo(st);
    }

    // ---- exception strip ---------------------------------------------------
    private String updaterStripTitle(AppUpdater.State us) {
        if (us.readyToInstall) return "更新已就绪";
        if (us.downloading) return "正在下载更新 v" + us.latestVersion;
        return "发现新版本 v" + us.latestVersion;
    }

    private String updaterStripDetail(AppUpdater.State us) {
        if (us.readyToInstall) {
            return us.canInstallPackages ? "安装并确认即可升级到新版本。" : "需要先允许“安装未知应用”，再回来安装。";
        }
        if (us.downloading) {
            return us.error == null || us.error.isEmpty()
                    ? "已下载 " + us.progress + "% · 下载完成后会校验 SHA-256 与签名。"
                    : us.error;
        }
        String err = us.error == null ? "" : us.error;
        if (!err.isEmpty()) return err;
        return us.releaseNotes == null || us.releaseNotes.isEmpty() ? "从 GitHub Releases 获取更新。" : us.releaseNotes;
    }

    private String updaterStripButton(AppUpdater.State us) {
        if (us.readyToInstall) return us.canInstallPackages ? "安装" : "去授权";
        return "查看";
    }

    private void retryConnect() {
        if (rt.hasSavedDevice()) {
            rt.reconnectSaved();
            return;
        }
        String addr = rt.address();
        if (addr != null && !addr.isEmpty()) rt.connect(addr);
        else host.openRoute("devices/scan");
    }

    private void buildExceptionStrip(final Session.State st, PodRuntime.Connection conn) {
        String title;
        String detail;
        String btn;
        Runnable action;
        AppUpdater.State us = updater.state();
        switch (stripLevel) {
            case 1:
                title = "缺少蓝牙与附近设备权限";
                detail = corePermissionRequested
                        ? "连接与扫描耳机前需要授权；如已拒绝，请到系统权限页手动开启。"
                        : "连接与扫描耳机前需要授权；未授权时听澜无法发现或连接耳机。";
                btn = "去授权";
                action = () -> {
                    if (corePermissionRequested && !Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION)) {
                        host.openRoute("settings/permissions");
                    } else {
                        corePermissionRequested = true;
                        host.requestCorePermissions();
                    }
                };
                break;
            case 2:
                title = "系统蓝牙未开启";
                detail = "请先打开系统蓝牙，才能连接、扫描与查找附近的耳机。";
                btn = "去开启";
                action = () -> host.openPage("bluetooth", 0);
                break;
            case 3:
                if (errorText().contains("系统已连接")) {
                    title = "系统已连接 · 点按接管";
                    detail = "听澜不会抢占系统已连接的耳机；点按接管后可在这里查看与控制。";
                    btn = "接管";
                    action = () -> rt.reconnectSaved();
                } else {
                    title = "连接失败";
                    detail = errorText();
                    btn = "重试";
                    action = this::retryConnect;
                }
                break;
            case 4:
            case 5:
                title = updaterStripTitle(us);
                detail = updaterStripDetail(us);
                btn = updaterStripButton(us);
                action = () -> host.openRoute("settings/update");
                break;
            case 6: {
                Firmware.Result r = firmwareResult();
                title = "固件有新版本";
                String cur = r == null || r.current == null || r.current.isEmpty() ? "未上报" : r.current;
                String latest = r == null || r.latest == null ? "" : r.latest;
                detail = "当前 " + cur + (latest.isEmpty() ? "" : " · 目录 " + latest) + " · 查看固件详情与更新方式";
                btn = "查看";
                action = () -> host.openRoute("control/info");
                break;
            }
            case 7:
            default:
                title = "电量偏低";
                detail = lowBatteryDetail(st) == null ? "" : lowBatteryDetail(st);
                btn = "知道了";
                action = () -> {
                    lowBatteryDismissed = true;
                    refresh();
                };
                break;
        }
        LinearLayout strip = Ui.row(ctx);
        strip.setMinimumHeight(Ui.dp(ctx, STRIP_MIN_HEIGHT_DP));
        Tokens.pad(strip, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_8);
        strip.setBackground(surfaceBackground(Tokens.RADIUS_INNER));
        try {
            strip.setElevation(Ui.dp(ctx, 0.9f));
        } catch (Throwable ignored) {
        }
        LinearLayout texts = Ui.column(ctx);
        stripTitle = Ui.text(ctx, title, Tokens.SP_15, ctx.getColor(R.color.text), true);
        stripTitle.setIncludeFontPadding(false);
        texts.addView(stripTitle);
        stripDetail = Ui.text(ctx, detail, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        stripDetail.setIncludeFontPadding(false);
        stripDetail.setLineSpacing(0f, 1.15f);
        stripDetail.setMaxLines(2);
        stripDetail.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(stripDetail, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        strip.addView(texts, Ui.weight());
        stripBtn = Ui.button(ctx, btn, true);
        Ui.clickable(stripBtn, action);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        strip.addView(stripBtn, blp);
        addSurfaceCard(strip);
    }

    // ---- unconnected / connecting ------------------------------------------
    private void buildConnectingCard() {
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card, Tokens.RADIUS_LARGE);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_24, Tokens.SPACE_16, Tokens.SPACE_16);
        TextView title = Ui.text(ctx, "正在连接…", Tokens.SP_24, ctx.getColor(R.color.text), true);
        title.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        card.addView(title);
        String subText = join(" · ", connectingName(),
                connectingAddress().isEmpty() ? null : connectingAddress());
        TextView sub = Ui.text(ctx, subText, Tokens.SP_13, ctx.getColor(R.color.sub), false);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(sub, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        TextView hint = Ui.text(ctx, "请保持耳机开盖并靠近手机，连接完成后会自动进入首页。",
                Tokens.SP_13, ctx.getColor(R.color.text3), false);
        hint.setLineSpacing(0f, 1.2f);
        card.addView(hint, topMargin(Tokens.space(ctx, Tokens.SPACE_12)));
        slowHint = Ui.text(ctx, "连接比预期慢：请确认耳机已开盖且在手机附近，或取消后重试。",
                Tokens.SP_12, ctx.getColor(R.color.warn), false);
        slowHint.setLineSpacing(0f, 1.2f);
        slowHint.setVisibility(View.GONE);
        card.addView(slowHint, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        TextView cancel = Ui.button(ctx, "取消连接", false);
        Ui.clickable(cancel, () -> rt.disconnect());
        LinearLayout.LayoutParams clp = Ui.wrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_16);
        card.addView(cancel, clp);
        addSurfaceCard(card);
    }

    private void buildWelcomeCard() {
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card, Tokens.RADIUS_LARGE);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_24, Tokens.SPACE_16, Tokens.SPACE_16);
        TextView title = Ui.text(ctx, rt.hasSavedDevice() ? "上次的耳机还没连上" : "先查后控，再连接",
                Tokens.SP_24, ctx.getColor(R.color.text), true);
        title.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        card.addView(title);
        TextView sub = Ui.text(ctx,
                "连接前先告诉你这副耳机能做什么、不能做什么；不确定的会说明，不会假装能用。",
                Tokens.SP_13, ctx.getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.25f);
        card.addView(sub, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        TextView brands = Ui.text(ctx,
                "可查询：AirPods / Beats（待确认）/ 小米 / Redmi / OPPO / 华为 / vivo",
                Tokens.SP_12, ctx.getColor(R.color.text3), false);
        brands.setLineSpacing(0f, 1.2f);
        card.addView(brands, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        LinearLayout overview = Ui.row(ctx);
        overview.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        TextView overviewText = Ui.text(ctx, "能做什么 / 不能做什么 ›", Tokens.SP_13,
                Ui.accentColor(ctx), true);
        overviewText.setIncludeFontPadding(false);
        overview.addView(overviewText, Ui.weight());
        Ui.clickable(overview, this::showCapabilityPanel);
        card.addView(overview, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        TextView connect = Ui.button(ctx, "去连接", true);
        Ui.clickable(connect, () -> host.openRoute("devices/scan"));
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        card.addView(connect, clp);
        if (rt.hasSavedDevice()) {
            TextView reconnect = Ui.button(ctx, "重新连接上次耳机", false);
            Ui.clickable(reconnect, () -> {
                if (rt.connection() == PodRuntime.Connection.DISCONNECTED) rt.reconnectSaved();
            });
            LinearLayout.LayoutParams rlp = Ui.matchWrap();
            rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            card.addView(reconnect, rlp);
        }
        addSurfaceCard(card);
    }

    // ---- tide hero card ----------------------------------------------------
    private String monogramText(Session.State st) {
        CapabilityMatrix.Family fam = rt.family();
        switch (fam) {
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

    private TextView monogramView(Session.State st) {
        TextView v = Ui.text(ctx, monogramText(st), Tokens.SP_13, Ui.accentColor(ctx), true);
        v.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_FULL));
        v.setBackground(bg);
        return v;
    }

    private void buildHeroCard(Session.State st) {
        FrameLayout root = new FrameLayout(ctx);
        applyCardBackground(root, Tokens.RADIUS_LARGE);
        StageWavesView waves = new StageWavesView(ctx);
        waves.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(waves, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout content = Ui.column(ctx);
        Tokens.pad(content, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_12);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout badgeRow = Ui.row(ctx);
        badgeRow.addView(monogramView(st), new LinearLayout.LayoutParams(
                Ui.dp(ctx, HERO_MONOGRAM_DP), Ui.dp(ctx, HERO_MONOGRAM_DP)));
        TextView pill = Ui.text(ctx, "已连接", Tokens.SP_12, ctx.getColor(R.color.green), true);
        pill.setIncludeFontPadding(false);
        pill.setGravity(Gravity.CENTER);
        Ui.stylePill(pill, ctx.getColor(R.color.green), ctx.getColor(R.color.greenSoft));
        LinearLayout.LayoutParams plp = Ui.wrap();
        plp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        badgeRow.addView(pill, plp);
        content.addView(badgeRow);

        heroName = Ui.text(ctx, deviceName(st), Tokens.SP_24, ctx.getColor(R.color.text), true);
        heroName.setTypeface(Ui.font(Tokens.WEIGHT_BOLD));
        heroName.setIncludeFontPadding(false);
        heroName.setSingleLine(true);
        heroName.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(heroName, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));

        LinearLayout mid = Ui.row(ctx);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setClipChildren(false);
        LinearLayout left = Ui.column(ctx);
        heroSub = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
        heroSub.setIncludeFontPadding(false);
        heroSub.setLineSpacing(0f, 1.15f);
        heroSub.setMaxLines(ctx.getResources().getConfiguration().fontScale >= 1.25f ? 3 : 2);
        heroSub.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(heroSub);
        final String capLine = capabilityLine();
        heroCapLine = Ui.text(ctx, capLine, Tokens.SP_12, ctx.getColor(R.color.text3), false);
        heroCapLine.setIncludeFontPadding(false);
        heroCapLine.setGravity(Gravity.CENTER_VERTICAL);
        heroCapLine.setMinHeight(Ui.dp(ctx, CAP_LINE_HEIGHT_DP));
        heroCapLine.setSingleLine(false);
        heroCapLine.setMaxLines(3);
        heroCapLine.setLineSpacing(0f, 1.15f);
        heroCapLine.setEllipsize(TextUtils.TruncateAt.END);
        heroCapLine.setContentDescription(capLine);
        Ui.clickable(heroCapLine, this::showCapabilityPanel);
        left.addView(heroCapLine, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        heroError = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.danger), false);
        heroError.setIncludeFontPadding(false);
        heroError.setLineSpacing(0f, 1.15f);
        heroError.setMaxLines(2);
        heroError.setEllipsize(TextUtils.TruncateAt.END);
        heroError.setVisibility(View.GONE);
        left.addView(heroError, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        mid.addView(left, Ui.weight());

        LinearLayout ringCol = Ui.column(ctx);
        ringCol.setGravity(Gravity.CENTER_HORIZONTAL);
        ringCol.setClipChildren(false);
        FrameLayout ringBox = new FrameLayout(ctx);
        ringBox.setClipChildren(false);
        GlowView glow = new GlowView(ctx);
        ringBox.addView(glow, new FrameLayout.LayoutParams(
                Ui.dp(ctx, HERO_GLOW_DP), Ui.dp(ctx, HERO_GLOW_DP), Gravity.CENTER));
        heroRing = new BatteryRingView(ctx);
        ringBox.addView(heroRing, new FrameLayout.LayoutParams(
                Ui.dp(ctx, HERO_RING_DP), Ui.dp(ctx, HERO_RING_DP), Gravity.CENTER));
        ringCol.addView(ringBox, new LinearLayout.LayoutParams(
                Ui.dp(ctx, HERO_RING_DP), Ui.dp(ctx, HERO_RING_DP)));
        heroUnderRing = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.sub), false);
        heroUnderRing.setIncludeFontPadding(false);
        heroUnderRing.setGravity(Gravity.CENTER);
        heroUnderRing.setSingleLine(true);
        heroUnderRing.setVisibility(View.GONE);
        ringCol.addView(heroUnderRing, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        LinearLayout.LayoutParams rclp = Ui.wrap();
        rclp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        mid.addView(ringCol, rclp);
        content.addView(mid, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));

        buildReadings(content, st);
        heroMicro = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
        heroMicro.setIncludeFontPadding(false);
        heroMicro.setLineSpacing(0f, 1.15f);
        heroMicro.setMaxLines(2);
        heroMicro.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(heroMicro, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        Ui.clickable(heroMicro, () -> BatteryDetailDialog.show(ctx));

        if (rt.modeControllable()) buildModeBox(content);
        if (mediaAllowed()) buildMediaRow(content);
        buildActions(content);
        addSurfaceCard(root);
    }

    private void buildReadings(LinearLayout content, Session.State st) {
        String[] labels;
        if (rt.thirdPartyMode()) {
            readMode = READ_THIRDPARTY;
            labels = new String[]{"耳机"};
        } else if (rt.xiaomiMode()) {
            readMode = READ_XIAOMI;
            labels = new String[]{"左耳", "右耳", "充电盒"};
        } else if (st.batterySingle != null && st.batteryLeft == null && st.batteryRight == null) {
            readMode = READ_AIRPODS_SINGLE;
            labels = new String[]{"耳机"};
        } else {
            readMode = READ_AIRPODS_MULTI;
            labels = new String[]{"左耳", "右耳", "充电盒"};
        }
        readCount = labels.length;
        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.TOP);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout cell = Ui.column(ctx);
            GradientDrawable cellBg = new GradientDrawable();
            cellBg.setColor(ctx.getColor(R.color.fill));
            cellBg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
            cell.setBackground(cellBg);
            boolean largeText = ctx.getResources().getConfiguration().fontScale >= Tokens.RING_MAX_INLINE_FONT_SCALE;
            if (largeText) {
                Tokens.pad(cell, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4);
            } else {
                Tokens.pad(cell, Tokens.SPACE_8, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_4);
            }
            TextView label = Ui.text(ctx, labels[i], Tokens.SP_12, ctx.getColor(R.color.sub), false);
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            cell.addView(label);
            TextView value = Ui.text(ctx, "--", Tokens.SP_24, ctx.getColor(R.color.text), true);
            value.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
            value.setIncludeFontPadding(false);
            value.setSingleLine(true);
            cell.addView(value, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            TextView note = Ui.text(ctx, "", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            note.setIncludeFontPadding(false);
            note.setSingleLine(true);
            note.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(note, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            readVal[i] = value;
            readNote[i] = note;
            Ui.clickable(cell, () -> BatteryDetailDialog.show(ctx));
            cell.setContentDescription(labels[i] + "电量读数，查看详情");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(cell, lp);
        }
        content.addView(row, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
    }

    private void buildModeBox(LinearLayout content) {
        LinearLayout col = Ui.column(ctx);
        LinearLayout head = Ui.row(ctx);
        TextView label = Ui.text(ctx, "降噪", Tokens.SP_12, ctx.getColor(R.color.sub), true);
        label.setIncludeFontPadding(false);
        head.addView(label);
        StatusBadge badge = StatusBadge.of(ctx, rt.family(), CapabilityMatrix.Capability.NOISE);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        head.addView(badge, blp);
        col.addView(head);
        if (rt.xiaomiMode()) {
            String[] labels = {"关闭", "降噪", "通透"};
            PodRuntime.XiaomiState xs = rt.xiaomi();
            modeSeg = new SegmentedControl(ctx, labels, xs.noiseMode <= 2 ? xs.noiseMode : -1,
                    i -> rt.xiaomiSetNoise(i));
        } else {
            Controls.ListeningMode[] modes = Controls.ListeningMode.values();
            String[] labels = new String[modes.length];
            for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
            modeSeg = new SegmentedControl(ctx, labels, selectedModeIndex(rt.state()),
                    i -> rt.setListeningMode(modes[i].value));
        }
        col.addView(modeSeg, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        content.addView(col, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
    }

    private void buildMediaRow(LinearLayout content) {
        LinearLayout col = Ui.column(ctx);
        LinearLayout head = Ui.row(ctx);
        TextView label = Ui.text(ctx, "媒体控制", Tokens.SP_12, ctx.getColor(R.color.sub), true);
        label.setIncludeFontPadding(false);
        head.addView(label);
        StatusBadge badge = StatusBadge.of(ctx, rt.family(), CapabilityMatrix.Capability.MEDIA);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        head.addView(badge, blp);
        col.addView(head);
        LinearLayout row = Ui.row(ctx);
        if (hasNotificationAccess()) {
            mediaInfo = Ui.text(ctx, "控制手机当前媒体播放", Tokens.SP_12, ctx.getColor(R.color.text3), false);
            mediaInfo.setIncludeFontPadding(false);
            mediaInfo.setMaxLines(2);
            mediaInfo.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(mediaInfo, Ui.weight());
            row.addView(mediaButton(R.drawable.ic_media_prev, "上一首", () -> rt.mediaPrevious()));
            View play = mediaButton(R.drawable.ic_media_playpause, "播放或暂停", () -> rt.mediaPlayPause());
            LinearLayout.LayoutParams plp = Ui.wrap();
            plp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            plp.setMarginEnd(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(play, plp);
            row.addView(mediaButton(R.drawable.ic_media_next, "下一首", () -> rt.mediaNext()));
        } else {
            TextView grant = Ui.button(ctx, "开启通知使用权", false);
            Ui.clickable(grant, () -> host.openPage("notification", 0));
            row.addView(grant);
        }
        col.addView(row, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        content.addView(col, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
    }

    private View mediaButton(int iconRes, String desc, Runnable action) {
        FrameLayout box = new FrameLayout(ctx);
        box.setContentDescription(desc);
        box.setBackground(Ui.rippleCapsule(ctx, Ui.accentSoftColor(ctx), ctx.getColor(R.color.ripple)));
        ImageView iv = Ui.icon(ctx, iconRes, 20, Ui.accentColor(ctx));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Gravity.CENTER);
        box.addView(iv, ip);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(ctx, Tokens.HEIGHT_CONTROL), Ui.dp(ctx, Tokens.HEIGHT_CONTROL)));
        Ui.clickable(box, action);
        return box;
    }

    private void buildActions(LinearLayout content) {
        boolean canFind = findAllowed();
        TextView more = Ui.button(ctx, "更多控制", true);
        Ui.clickable(more, () -> host.openRoute("control"));
        if (canFind) {
            // The find action stacks its own matrix status badge under the label so the
            // 待验证 annotation is always visible inside the 144dp action slot at 360dp.
            findActionBox = new LinearLayout(ctx);
            findActionBox.setOrientation(LinearLayout.VERTICAL);
            findActionBox.setGravity(Gravity.CENTER);
            findActionBox.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
            findActionBox.setBackground(Ui.rippleCapsule(ctx, Ui.accentSoftColor(ctx),
                    ctx.getColor(R.color.ripple)));
            findAction = Ui.text(ctx, findButtonLabel(), Tokens.SP_13, Ui.accentColor(ctx), true);
            findAction.setIncludeFontPadding(false);
            findAction.setGravity(Gravity.CENTER);
            findAction.setSingleLine(true);
            findActionBox.addView(findAction);
            StatusBadge findBadge = StatusBadge.of(ctx, rt.family(), CapabilityMatrix.Capability.FIND);
            LinearLayout.LayoutParams fblp = Ui.wrap();
            fblp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            findActionBox.addView(findBadge, fblp);
            findActionBox.setContentDescription(findActionDescription());
            Ui.clickable(findActionBox, this::onFindClick);
            LinearLayout row = Ui.row(ctx);
            row.addView(findActionBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(more, mlp);
            content.addView(row, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        } else {
            LinearLayout row = Ui.row(ctx);
            row.addView(more, Ui.weight());
            content.addView(row, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
        }
    }

    private String findActionDescription() {
        CapabilityMatrix.Status status = CapabilityMatrix.cell(
                rt.family(), CapabilityMatrix.Capability.FIND).status;
        return findButtonLabel() + "，能力状态：" + StatusBadge.label(status);
    }

    // ---- switcher row ------------------------------------------------------
    private void buildSwitcherRow() {
        List<PodRuntime.DeviceEntry> earbuds = bondedEarbuds();
        if (earbuds.size() < 2) return;
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card, Tokens.RADIUS_CARD);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_8, Tokens.SPACE_16, Tokens.SPACE_8);
        LinearLayout row = Ui.row(ctx);
        row.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        LinearLayout text = Ui.column(ctx);
        TextView title = Ui.text(ctx, "已配对 " + earbuds.size() + " 副耳机", Tokens.SP_15,
                ctx.getColor(R.color.text), false);
        text.addView(title);
        List<String> others = otherEarbudNames();
        String subText = others.isEmpty() ? "切换或管理已配对耳机" : "其他：" + joinList(others, "、");
        TextView sub = Ui.text(ctx, subText, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(sub);
        row.addView(text, Ui.weight());
        TextView manage = Ui.text(ctx, "管理 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams mlp = Ui.wrap();
        mlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        row.addView(manage, mlp);
        Ui.clickable(row, () -> host.openRoute("devices"));
        card.addView(row);
        addSurfaceCard(card);
    }

    // ---- new information (≤3) ---------------------------------------------
    private String firmwareInfoText(Session.State st) {
        FirmwareTimeline.Pending pending = rt.firmwarePending();
        if (pending != null) {
            return "固件版本已变为 " + pending.to + " · 待确认（原 " + pending.from + "，不代表升级成功）";
        }
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            String fw = ts.firmware == null || ts.firmware.isEmpty() ? "未上报" : ts.firmware;
            return "当前固件：" + fw + " · 官方 App 升级指引";
        }
        Firmware.Result r = rt.xiaomiMode() ? rt.xiaomiFirmwareResult() : rt.appleFirmwareResult();
        String cur = r.current == null || r.current.isEmpty() ? "未上报" : r.current;
        switch (r.status) {
            case CURRENT:
                return "当前 " + cur + " · 已是最新版本";
            case UPDATE_AVAILABLE:
                return "当前 " + cur + (r.latest == null ? "" : " → 目录 " + r.latest) + " · 发现可用更新";
            case DIFFERENT:
                return "当前 " + cur + (r.latest == null ? "" : " · 目录 " + r.latest) + " · 版本与目录记录不同";
            default:
                return "当前 " + cur + " · 暂无固件目录数据";
        }
    }

    private View firmwareInfoRow(Session.State st) {
        LinearLayout row = Ui.row(ctx);
        row.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        LinearLayout text = Ui.column(ctx);
        LinearLayout head = Ui.row(ctx);
        head.addView(Ui.text(ctx, "固件", Tokens.SP_15, ctx.getColor(R.color.text), false));
        StatusBadge badge = StatusBadge.of(ctx, rt.family(), CapabilityMatrix.Capability.FIRMWARE);
        LinearLayout.LayoutParams blp = Ui.wrap();
        blp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        head.addView(badge, blp);
        text.addView(head);
        TextView sub = Ui.text(ctx, firmwareInfoText(st), Tokens.SP_12, ctx.getColor(R.color.text3), false);
        sub.setLineSpacing(0f, 1.15f);
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(sub, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        row.addView(text, Ui.weight());
        boolean pending = rt.firmwarePending() != null;
        boolean updatable = rt.xiaomiMode() && rt.xiaomiFirmwareResult().status == Firmware.Status.UPDATE_AVAILABLE;
        // 2.5.0: 小米已暂存固件时也显示「去更新」，让首页入口与「开始更新」流程对应。
        boolean stagedXiaomi = rt.xiaomiMode() && rt.xiaomiStagedFirmware();
        TextView action = Ui.text(ctx, pending ? "去确认 ›" : ((updatable || stagedXiaomi) ? "去更新 ›" : "查看 ›"),
                Tokens.SP_13, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams alp = Ui.wrap();
        alp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        row.addView(action, alp);
        Ui.clickable(row, () -> host.openRoute("control/info"));
        return row;
    }

    private View otherDevicesInfoRow(List<String> others) {
        LinearLayout row = Ui.row(ctx);
        row.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        LinearLayout text = Ui.column(ctx);
        text.addView(Ui.text(ctx, "其他 / 上次耳机", Tokens.SP_15, ctx.getColor(R.color.text), false));
        String subText = others.size() == 1 ? others.get(0) : others.get(0) + " 等 " + others.size() + " 副";
        TextView sub = Ui.text(ctx, subText, Tokens.SP_12, ctx.getColor(R.color.text3), false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(sub, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        row.addView(text, Ui.weight());
        TextView action = Ui.text(ctx, "管理 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
        LinearLayout.LayoutParams alp = Ui.wrap();
        alp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        row.addView(action, alp);
        Ui.clickable(row, () -> host.openRoute("devices"));
        return row;
    }

    private String chargeText(Session.State st) {
        if (!batteryReadoutAllowed()) return "";
        List<String> parts = new ArrayList<>();
        if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            if (xs.leftCharging) parts.add("左耳");
            if (xs.rightCharging) parts.add("右耳");
            if (xs.caseCharging) parts.add("充电盒");
        } else if (!rt.thirdPartyMode()) {
            if (st.batteryLeft != null && st.batteryLeft.status == 1) parts.add("左耳");
            if (st.batteryRight != null && st.batteryRight.status == 1) parts.add("右耳");
            if (st.batteryCase != null && st.batteryCase.status == 1) parts.add("充电盒");
            if (st.batterySingle != null && st.batterySingle.status == 1) parts.add("耳机");
        }
        return parts.isEmpty() ? "" : "充电中：" + joinList(parts, "、");
    }

    private View trendBlock(Session.State st, boolean showTrend, boolean showCharge) {
        LinearLayout block = Ui.column(ctx);
        String titleText = showTrend && showCharge ? "充电与近 6 小时趋势"
                : showTrend ? "近 6 小时电量趋势" : "充电状态";
        LinearLayout titleRow = Ui.row(ctx);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(ctx, titleText, Tokens.SP_15, ctx.getColor(R.color.text), false), Ui.weight());
        if (showTrend) {
            TextView week = Ui.text(ctx, "7 天 ›", Tokens.SP_13, Ui.accentColor(ctx), true);
            Ui.clickable(week, () -> BatteryDetailDialog.show(ctx));
            week.setContentDescription("查看 7 天电量趋势");
            titleRow.addView(week);
        }
        block.addView(titleRow);
        String charge = chargeText(st);
        infoCharge = Ui.text(ctx, charge, Tokens.SP_12, ctx.getColor(R.color.text3), false);
        infoCharge.setVisibility(charge.isEmpty() ? View.GONE : View.VISIBLE);
        block.addView(infoCharge, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
        if (showTrend) {
            sparkView = new SparkView(ctx);
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, SPARK_HEIGHT_LEGACY_DP));
            splp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            block.addView(sparkView, splp);
            historySub = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams hslp = Ui.matchWrap();
            hslp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            block.addView(historySub, hslp);
        }
        return block;
    }

    private void buildNewInfo(Session.State st) {
        CapabilityMatrix.Family fam = rt.family();
        boolean fwRow = CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.FIRMWARE);
        List<String> others = otherEarbudNames();
        boolean showTrend = batteryReadoutAllowed() && recentHistory().size() >= 2;
        boolean showCharge = batteryReadoutAllowed() && anyCharging(st);
        if (!fwRow && others.isEmpty() && !showTrend && !showCharge) return;
        LinearLayout col = Ui.column(ctx);
        int items = 0;
        if (fwRow && items < 3) {
            if (items > 0) col.addView(Ui.divider(ctx));
            col.addView(firmwareInfoRow(st));
            items++;
        }
        if (!others.isEmpty() && items < 3) {
            if (items > 0) col.addView(Ui.divider(ctx));
            col.addView(otherDevicesInfoRow(others));
            items++;
        }
        if ((showTrend || showCharge) && items < 3) {
            if (items > 0) col.addView(Ui.divider(ctx));
            col.addView(trendBlock(st, showTrend, showCharge));
            items++;
        }
        if (items == 0) return;
        addCard("新信息", col);
    }

    // ---- bind --------------------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        if (rt.homeClassic()) {
            legacy.bind(st, conn);
            return;
        }
        bindStrip(st, conn);
        if (conn != PodRuntime.Connection.CONNECTED) return;
        bindHero(st);
        bindReadings(st);
        bindTrend(st);
    }

    private void bindStrip(Session.State st, PodRuntime.Connection conn) {
        if (stripLevel == 0 || stripTitle == null) return;
        if (stripLevel == 4 || stripLevel == 5) {
            AppUpdater.State us = updater.state();
            syncText(stripTitle, updaterStripTitle(us));
            syncText(stripDetail, updaterStripDetail(us));
            syncText(stripBtn, updaterStripButton(us));
        } else if (stripLevel == 1) {
            syncText(stripDetail, corePermissionRequested
                    ? "连接与扫描耳机前需要授权；如已拒绝，请到系统权限页手动开启。"
                    : "连接与扫描耳机前需要授权；未授权时听澜无法发现或连接耳机。");
        } else if (stripLevel == 3) {
            syncText(stripDetail, errorText());
        } else if (stripLevel == 7) {
            String d = lowBatteryDetail(st);
            syncText(stripDetail, d == null ? "" : d);
        }
    }

    private void updateRingCaption(boolean showBattery, boolean charging) {
        if (heroUnderRing == null) return;
        float fontScale = ctx.getResources().getConfiguration().fontScale;
        if (!showBattery) {
            heroUnderRing.setText("未知");
            heroUnderRing.setVisibility(View.VISIBLE);
        } else if (fontScale > Tokens.RING_MAX_INLINE_FONT_SCALE) {
            heroUnderRing.setText(charging ? "充电中" : "当前电量");
            heroUnderRing.setVisibility(View.VISIBLE);
        } else {
            heroUnderRing.setText("");
            heroUnderRing.setVisibility(View.GONE);
        }
    }

    private void bindHero(Session.State st) {
        syncText(heroName, deviceName(st));
        String sub = deviceSubtitle(st);
        syncText(heroSub, sub);
        if (heroSub != null) heroSub.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        if (heroError != null) {
            String err = rt.thirdPartyMode() ? rt.thirdParty().error
                    : rt.xiaomiMode() ? rt.xiaomi().error : "";
            String text = err == null ? "" : err;
            syncText(heroError, text);
            heroError.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        }
        boolean showBattery = batteryReadoutAllowed();
        boolean charging = anyCharging(st);
        if (heroRing != null) heroRing.set(headlineBattery(st), showBattery && charging);
        updateRingCaption(showBattery, showBattery && charging);
        syncText(heroMicro, batteryFreshnessText() + " · 详情 ›");
        if (heroMicro != null) heroMicro.setContentDescription("电量详情：" + batteryFreshnessText());
        if (modeSeg != null) {
            if (rt.xiaomiMode()) {
                PodRuntime.XiaomiState xs = rt.xiaomi();
                if (xs.noiseMode >= 0 && xs.noiseMode <= 2) modeSeg.select(xs.noiseMode);
            } else {
                int mask = st.listeningModeSet();
                for (int i = 0; i < 4; i++) {
                    boolean allowed = mask == 0 || (mask & (1 << i)) != 0;
                    modeSeg.setSegmentEnabled(i, allowed);
                }
                int idx = selectedModeIndex(st);
                if (idx >= 0) modeSeg.select(idx);
            }
        }
        if (findAction != null) syncText(findAction, findButtonLabel());
        if (findActionBox != null) findActionBox.setContentDescription(findActionDescription());
        if (mediaInfo != null) {
            String np = rt.mediaNowPlaying();
            syncText(mediaInfo, np == null || np.isEmpty() ? "控制手机当前媒体播放" : np);
        }
    }

    private void setRead(int index, int level, String note) {
        if (index < 0 || index >= readVal.length || readVal[index] == null) return;
        syncText(readVal[index], level >= 0 ? level + "%" : "--");
        syncText(readNote[index], note == null ? "" : note);
    }

    private void bindReadings(Session.State st) {
        boolean show = batteryReadoutAllowed();
        String tag = PodRuntime.statusTag(rt.family(), CapabilityMatrix.Capability.BATTERY);
        if (readMode == READ_THIRDPARTY) {
            int b = show ? rt.thirdParty().battery : -1;
            setRead(0, b, tag);
        } else if (readMode == READ_XIAOMI) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            setRead(0, show ? xs.left : -1, tag);
            setRead(1, show ? xs.right : -1, tag);
            setRead(2, show ? xs.caseLevel : -1, tag);
        } else if (readMode == READ_AIRPODS_SINGLE) {
            int level = show && st.batterySingle != null ? st.batterySingle.level : -1;
            setRead(0, level, tag);
        } else {
            int left = show && st.batteryLeft != null ? st.batteryLeft.level : -1;
            int right = show && st.batteryRight != null ? st.batteryRight.level : -1;
            int caseLevel = show && st.batteryCase != null ? st.batteryCase.level : -1;
            setRead(0, left, tag);
            setRead(1, right, tag);
            setRead(2, caseLevel, tag);
        }
    }

    private void bindTrend(Session.State st) {
        if (infoCharge != null) {
            String charge = chargeText(st);
            syncText(infoCharge, charge);
            infoCharge.setVisibility(charge.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (sparkView == null) return;
        List<Float> recent = recentHistory();
        if (recent.size() < 2) return;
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

    // ---- capability panel --------------------------------------------------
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
                    host.toast("已打开" + Brands.officialAppName(brand));
                    return;
                }
            }
            host.toast("未安装「" + Brands.officialAppName(brand) + "」，请先在官方应用商店安装");
        } catch (Throwable t) {
            host.toast("无法打开官方 App");
        }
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
            Tokens.pad(row, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_8);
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
            row.addView(note, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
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
        String title = connected ? connectedDeviceName() + "在听澜能做什么" : "听澜能做什么";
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
                content.addView(header, topMargin(Tokens.space(ctx, Tokens.SPACE_16)));
                addCapabilityRows(content, fam, vendorForFamily(fam));
            }
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setFillViewport(true);
        sv.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
            }
        } catch (Throwable ignored) {
        }
    }

    // ---- ring halo ---------------------------------------------------------
    /** Soft accent halo behind the 112dp ring: radial gradient 18% (light) / 26% (dark) → 0. */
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
}
