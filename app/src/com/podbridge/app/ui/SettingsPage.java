package com.podbridge.app.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.AppleAtt;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Tab 2: HyperOS permission center, app preferences, headphone controls, EQ/tone, log. */
public final class SettingsPage extends Page {
    private static final Object[][] CONN_TOGGLES = {
            {"自动连接", "自动连接此设备", Controls.AUTOMATIC_CONNECTION},
            {"允许自动回连", "固件级的自动连接开关", Controls.ALLOW_AUTO_CONNECT},
            {"自动接听来电", "来电自动接听", Controls.AUTO_ANSWER_MODE},
            {"软件静音", "通话中的软件静音", Controls.SOFTWARE_MUTE_CONFIG},
    };

    private Ui.Row permOverlay, permNotification, permNotify, permBattery, permPhone;
    private AppleSwitch swAutoConnect, swPopup, swEarAuto, swStemKeys, swClaim, swAutoReconnect, swIsland;
    private Ui.Slider lowBatterySlider;
    private SegmentedControl appearanceSeg;
    private Ui.Choices accentChoice, bgChoice;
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

    public SettingsPage(Host host) {
        super(host);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal());
        if (conn != PodRuntime.Connection.CONNECTED || rt.xiaomiMode()) {
            return k.append('|').append(rt.xiaomiMode() ? 'x' : '-').toString();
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

    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        permOverlay = permNotification = permNotify = permBattery = permPhone = null;
        swAutoConnect = swPopup = swEarAuto = swStemKeys = swClaim = swAutoReconnect = swIsland = null;
        lowBatterySlider = null;
        appearanceSeg = null;
        accentChoice = null;
        bgChoice = null;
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

        addLargeTitle("设置");

        // HyperOS permission center
        LinearLayout pc = Ui.column(ctx);
        addPermissionRow(pc, "自启动", "允许开机后自动重连", "autostart", 1624);
        addPermissionRow(pc, "后台弹出界面", "开盖弹窗需要（HyperOS 默认拒绝）", "hyperos", 1625);
        addPermissionRow(pc, "蓝牙自主重新配对", "Android 17 / HyperOS 4 新增", "hyperos", 2297);
        permOverlay = addPermissionRow(pc, "显示在其他应用上层", "灵动岛悬浮胶囊（开盖弹窗另需后台弹出界面权限）", "overlay", 0);
        permNotification = addPermissionRow(pc, "通知使用权", "耳机柄媒体控制 / 入耳自动播放暂停（推荐开启）", "notification", 0);
        permNotify = addPermissionRow(pc, "通知权限", "常驻状态通知与低电量提醒", "appnotify", 0);
        permBattery = addPermissionRow(pc, "电池优化白名单", "避免后台被清理", "battery", 0);
        permPhone = Ui.itemRow(ctx, "电话状态与通话权限", "头部手势：来电时点头接听 / 摇头挂断", "授权", false, null);
        Ui.clickable(permPhone.button, host::requestCorePermissions);
        addSeparated(pc, permPhone.view);
        TextView hint = Ui.text(ctx, PodRuntime.isHyperOs()
                ? "检测到小米 / HyperOS 系统：以上权限未开启时，弹窗和后台保活会被系统拦截。"
                : "非 HyperOS 设备：以上入口在部分机型上会回退到应用详情页。", 12, ctx.getColor(R.color.sub), false);
        hint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Ui.dp(ctx, 8);
        pc.addView(hint, hlp);
        addCard("HyperOS 4 权限引导", pc);

        // appearance
        LinearLayout ac = Ui.column(ctx);
        String[] lookLabels = {"跟随系统", "浅色", "深色"};
        int look = Math.max(0, Math.min(2, rt.appearance()));
        appearanceSeg = new SegmentedControl(ctx, lookLabels, look, i -> rt.setAppearance(i));
        LinearLayout.LayoutParams alp = Ui.matchWrap();
        alp.topMargin = Ui.dp(ctx, 6);
        ac.addView(appearanceSeg, alp);
        ac.addView(Ui.divider(ctx));
        accentChoice = Ui.selectableChoices(ctx, "主题色",
                new String[]{"系统蓝", "青绿", "紫色", "橙色", "粉色", "绿色"},
                Math.max(0, Math.min(5, rt.accent())), i -> rt.setAccent(i));
        ac.addView(accentChoice.view);
        ac.addView(Ui.divider(ctx));
        bgChoice = Ui.selectableChoices(ctx, "背景",
                new String[]{"系统默认", "晨雾", "海洋", "暮色", "相册图片"},
                Math.max(0, Math.min(4, rt.backgroundStyle())), i -> {
                    if (i == 4) host.pickBackgroundImage();
                    else rt.setBackgroundStyle(i);
                });
        ac.addView(bgChoice.view);
        TextView bgHint = Ui.text(ctx, "选择“相册图片”会打开系统文件选择器，仅保存图片访问授权，不申请存储权限。自定义背景时卡片会自动变为半透明玻璃。", 12, ctx.getColor(R.color.sub), false);
        bgHint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams bhlp = Ui.matchWrap();
        bhlp.topMargin = Ui.dp(ctx, 4);
        ac.addView(bgHint, bhlp);
        addCard("外观", ac);

        // app behaviour
        LinearLayout ab = Ui.column(ctx);
        View r1 = Ui.switchItem(ctx, "自动重连", "打开应用时自动连接上次的设备", rt.autoConnect(), on -> { if (!binding) rt.setAutoConnect(on); });
        swAutoConnect = lastSwitch(r1);
        addSeparated(ab, r1);
        View r2 = Ui.switchItem(ctx, "开盖弹窗", "检测到充电盒靠近并开盖时弹出电量卡片", rt.popup(), on -> { if (!binding) rt.setPopup(on); });
        swPopup = lastSwitch(r2);
        addSeparated(ab, r2);
        View r3 = Ui.switchItem(ctx, "入耳自动播放", "取下任一耳自动暂停，放回恢复；双耳都取下后不自动续播", rt.earAuto(), on -> { if (!binding) rt.setEarAuto(on); });
        swEarAuto = lastSwitch(r3);
        addSeparated(ab, r3);
        View r4 = Ui.switchItem(ctx, "耳机柄按键控制媒体", "单击播放/暂停、双击下一首、三击上一首、长按切换模式", rt.stemKeys(), on -> { if (!binding) rt.setStemKeys(on); });
        swStemKeys = lastSwitch(r4);
        addSeparated(ab, r4);
        View r5 = Ui.switchItem(ctx, "连接时接管音频", "发送 OwnsConnection 请求，模仿苹果设备的行为", rt.claimOwnership(), on -> { if (!binding) rt.setClaimOwnership(on); });
        swClaim = lastSwitch(r5);
        addSeparated(ab, r5);
        View r6 = Ui.switchItem(ctx, "断线自动重连", "连接意外断开时自动重试（最多 5 次）", rt.autoReconnect(), on -> { if (!binding) rt.setAutoReconnect(on); });
        swAutoReconnect = lastSwitch(r6);
        addSeparated(ab, r6);
        View r7 = Ui.switchItem(ctx, "灵动岛悬浮胶囊", "屏幕顶部显示耳机电量与降噪切换（需悬浮窗权限）", rt.island(), on -> {
            if (binding) return;
            rt.setIsland(on);
            if (on && !Settings.canDrawOverlays(ctx)) host.openPage("overlay", 0);
        });
        swIsland = lastSwitch(r7);
        addSeparated(ab, r7);
        lowBatterySlider = Ui.slider(ctx, "低电量提醒阈值（0 为关闭）", 0, 50, rt.lowBatteryThreshold(), v -> {
            if (!binding) rt.setLowBatteryThreshold(v);
        });
        addSeparated(ab, lowBatterySlider.view);
        addSeparated(ab, Ui.item(ctx, "桌面小组件", "电量 / 设备卡 / 状态条，添加到桌面", "添加", false, true, host::requestPinWidget));
        addCard("本应用行为", ab);

        if (conn == PodRuntime.Connection.CONNECTED && !rt.xiaomiMode()) {
            buildConnectedSections(st);
        }

        LinearLayout about = Ui.column(ctx);
        about.addView(Ui.kv(ctx, "PodBridge", appVersion()));
        TextView desc = Ui.text(ctx, "Java 原生协议核心 + 原生界面；免 root 直连 AirPods 与小米/Redmi 耳机。耳机数据只保存在本机；仅在主动点击“检查固件更新”时联网读取 Apple 支持页与公开固件表，不上传任何数据。", 12, ctx.getColor(R.color.sub), false);
        desc.setLineSpacing(0f, 1.2f);
        about.addView(desc);
        addCard("关于", about);
    }

    private void buildConnectedSections(Session.State st) {
        // headphone stem controls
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

        // long-press cycle modes (LISTENING_MODE_CONFIGS bitmask)
        LinearLayout cyc = Ui.column(ctx);
        Controls.ListeningMode[] lm = Controls.ListeningMode.values();
        cycleChips = new TextView[lm.length];
        LinearLayout cr = Ui.row(ctx);
        cr.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 4));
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
            clp.setMarginEnd(Ui.dp(ctx, 7));
            cr.addView(chip, clp);
            cycleChips[i] = chip;
        }
        cyc.addView(cr);
        cyc.addView(Ui.text(ctx, "选择长按耳机柄时可在哪些模式之间循环（至少保留一个）。", 12, ctx.getColor(R.color.sub), false));
        addCard("长按循环模式", cyc);

        // connection & call toggles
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
        if (cc.getChildCount() > 0) addCard("连接与通话", cc);

        Integer crown = st.byteValue(Controls.CROWN_ROTATION_DIRECTION);
        if (crown != null) {
            String[] crownLabels = {Controls.CrownDirection.FRONT_TO_BACK.label, Controls.CrownDirection.BACK_TO_FRONT.label};
            crownChoice = Ui.selectableChoices(ctx, null, crownLabels, crown == 1 ? 0 : crown == 2 ? 1 : -1,
                    i -> rt.apply(Controls.CROWN_ROTATION_DIRECTION, i + 1));
            addCard("数码旋钮方向", crownChoice.view);
        }

        // microphone & volume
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
        addCard("麦克风与音量", mv);

        byte[] aid = st.control(Controls.HEARING_AID);
        if (aid != null) {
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
            addCard("助听与听力", hc);
        }

        buildAppleAttSection(st);

        // Custom EQ is only exposed when the accessory reports 0x63 EQ state;
        // most AirPods firmwares never advertise it, so we must not show a dead control.
        if (st.hasEq) {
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
                if (eqPresetChoice != null) eqPresetChoice.setSelected(eqPresetIndex(eqVals));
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
            applyRow.setGravity(android.view.Gravity.END);
            applyRow.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 2));
            applyRow.addView(Ui.item(ctx, null, null, "应用", true, true, () -> rt.setEq(eqOn[0], eqVals[0], eqVals[1], eqVals[2])));
            eqc.addView(applyRow);
            addCard("均衡器", eqc);
        }

        if (st.hasPme) {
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
            addCard("音调增强", tc);
        }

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
            if (uc.getChildCount() > 0) addCard("高级控制（设备上报）", uc);
        }

        LinearLayout lc = Ui.column(ctx);
        lc.addView(Ui.item(ctx, "数据包日志", "查看最近收发的十六进制帧", "查看日志", false, true, host::showLogDialog));
        addCard("调试", lc);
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
        if (!PodRuntime.appleAttSupported(st)) return;
        attTransDraft = rt.attTransparency();
        attHearDraft = rt.attHearingAid();
        LinearLayout col = Ui.column(ctx);
        TextView intro = Ui.text(ctx, "通过 AirPods 的 Apple ATT 通道（L2CAP PSM 31）读写响度保护、通透自定义与助听器微调；需要系统将手机识别为 Apple 设备（Android 17 / HyperOS 4 适配），否则会被系统拒绝。", 12, ctx.getColor(R.color.text3), false);
        intro.setLineSpacing(0f, 1.2f);
        col.addView(intro);
        if (rt.attChecking()) {
            attStatus = Ui.text(ctx, "正在检测 AirPods ATT 高级音频通道…", 13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(ctx, 8);
            col.addView(attStatus, lp);
            addCard("AirPods 高级音频（ATT）", col);
            return;
        }
        if (!rt.attAvailable()) {
            String err = rt.attError();
            attStatus = Ui.text(ctx, err != null && !err.isEmpty() ? err : "尚未检测到 ATT 高级音频通道", 13, ctx.getColor(err != null && !err.isEmpty() ? R.color.danger : R.color.sub), false);
            attStatus.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(ctx, 8);
            col.addView(attStatus, lp);
            attRetryBtn = Ui.button(ctx, "重试检测", false);
            Ui.clickable(attRetryBtn, () -> rt.attRetry());
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Ui.dp(ctx, 8);
            col.addView(attRetryBtn, blp);
            addCard("AirPods 高级音频（ATT）", col);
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
            slp.topMargin = Ui.dp(ctx, 8);
            col.addView(Ui.text(ctx, "通透模式自定义（ATT 0x18）", 14, ctx.getColor(R.color.text), true), slp);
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
            atlp.topMargin = Ui.dp(ctx, 8);
            col.addView(applyTrans, atlp);
        }

        if (rt.attHasHearing() && attHearDraft != null) {
            final AppleAtt.HearingAidSettings hs = attHearDraft;
            col.addView(Ui.divider(ctx));
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 8);
            col.addView(Ui.text(ctx, "助听器微调（ATT 0x2A）", 14, ctx.getColor(R.color.text), true), hlp);
            TextView hint = Ui.text(ctx, "需先在“助听与听力”中开启助听器模式；微调会保留设备原始 EQ 与曲线。", 12, ctx.getColor(R.color.text3), false);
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
            aglp.topMargin = Ui.dp(ctx, 8);
            col.addView(Ui.text(ctx, "听力图 / 听阈（8 段 250–8000 Hz，dB HL）", 14, ctx.getColor(R.color.text), true), aglp);
            TextView agHint = Ui.text(ctx, "对应 0x2A 载荷中左右耳各 8 个频段值（125/750 Hz 按苹果格式忽略）。本应用不执行苹果引导式听力测试，可手动填入或按已验证的听力图结果调整后应用。",
                    12, ctx.getColor(R.color.text3), false);
            agHint.setLineSpacing(0f, 1.2f);
            col.addView(agHint);
            for (int band = 0; band < 8; band++) {
                LinearLayout row = Ui.row(ctx);
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Ui.dp(ctx, 2);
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
                    if (ear == 0) slp.setMarginEnd(Ui.dp(ctx, 6));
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
                });
            });
            LinearLayout.LayoutParams stlp = Ui.wrap();
            stlp.topMargin = Ui.dp(ctx, 8);
            col.addView(selfTestBtn, stlp);
            TextView applyHear = Ui.button(ctx, "应用助听器微调与听力图", true);
            Ui.clickable(applyHear, () -> {
                if (attHearDraft != null) rt.attSetHearingAid(attHearDraft);
            });
            LinearLayout.LayoutParams ahlp = Ui.wrap();
            ahlp.topMargin = Ui.dp(ctx, 8);
            col.addView(applyHear, ahlp);
        }

        attErrorView = Ui.text(ctx, "", 13, ctx.getColor(R.color.danger), false);
        attErrorView.setLineSpacing(0f, 1.2f);
        attErrorView.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(ctx, 8);
        col.addView(attErrorView, elp);
        lastAttValSig = attValueSignature(rt.attTransparency(), rt.attHearingAid());
        addCard("AirPods 高级音频（ATT）", col);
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

    private Ui.Row addPermissionRow(LinearLayout col, String title, String sub, String what, int pid) {
        Ui.Row row = Ui.itemRow(ctx, title, sub, "去设置", false, null);
        Ui.clickable(row.button, () -> host.openPage(what, pid));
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
            return v == null ? "0.9.13" : v;
        } catch (Throwable e) {
            return "0.9.13";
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
    }

    // ---- bind (in place) ---------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        boolean overlay = Settings.canDrawOverlays(ctx);
        bindPermRow(permOverlay, overlay, "去设置");
        bindPermRow(permNotification, hasNotificationAccess(), "去设置");
        bindPermRow(permNotify, notificationsEnabled(), "去设置");
        bindPermRow(permBattery, batteryIgnored(), "去设置");
        boolean phoneOk = ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED;
        bindPermRow(permPhone, phoneOk, "授权");

        syncSwitch(swAutoConnect, rt.autoConnect());
        syncSwitch(swPopup, rt.popup());
        syncSwitch(swEarAuto, rt.earAuto());
        syncSwitch(swStemKeys, rt.stemKeys());
        syncSwitch(swClaim, rt.claimOwnership());
        syncSwitch(swAutoReconnect, rt.autoReconnect());
        syncSwitch(swIsland, rt.island());
        if (appearanceSeg != null) appearanceSeg.select(Math.max(0, Math.min(2, rt.appearance())));
        if (accentChoice != null) accentChoice.setSelected(Math.max(0, Math.min(5, rt.accent())));
        if (bgChoice != null) bgChoice.setSelected(Math.max(0, Math.min(4, rt.backgroundStyle())));
        if (lowBatterySlider != null) lowBatterySlider.bind(rt.lowBatteryThreshold());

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
