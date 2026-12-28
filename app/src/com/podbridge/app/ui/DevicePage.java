package com.podbridge.app.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Bytes;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Messages;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tab 1: connection status, battery, listening mode, toggles, info, history, find. */
public final class DevicePage extends Page {
    private static final Object[][] TOGGLE_DEFS = {
            {"对话感知", "检测到说话时自动降低音量", Controls.CONVERSATION_DETECT_CONFIG},
            {"入耳检测", "摘下耳机自动暂停", Controls.EAR_DETECTION},
            {"个性化音量", null, Controls.ADAPTIVE_VOLUME_CONFIG},
            {"单耳降噪", null, Controls.ONE_BUD_ANC_MODE},
            {"音量滑动", "在耳机柄上滑动调节音量", Controls.VOLUME_SWIPE_MODE},
            {"睡眠检测", null, Controls.SLEEP_DETECTION_CONFIG},
            {"入盒提示音", null, Controls.IN_CASE_TONE_CONFIG},
            {"助听增强", null, Controls.HEARING_ASSIST_CONFIG},
            {"高增益滑动", "在耳机柄上滑动调节增益", Controls.HPS_GAIN_SWIPE},
            {"听力保护", "防止突发大音量（AirPods Pro 3）", Controls.PPE_TOGGLE_CONFIG},
            {"心率监测", "耳机内置心率传感器（AirPods Pro 3）", Controls.HRM_STATE},
            {"Siri 多音调", "Siri 提示音使用多音调", Controls.SIRI_MULTITONE_CONFIG},
            {"动态结束充电", null, Controls.DYNAMIC_END_OF_CHARGE},
            {"语音唤醒", null, Controls.VOICE_TRIGGER},
    };

    private static final String[] INFO_LABELS = {"名称", "型号", "制造商", "序列号", "固件版本", "待更新固件", "硬件版本", "更新器", "左耳序列号", "右耳序列号", "版本"};

    // retained widgets (reassigned on rebuild)
    private TextView statusMsg, statusSub, statusBtn;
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
    private TextView findLabel;
    private SignalBarsView signalBars;
    private AppleSwitch earAutoSwitch;

    public DevicePage(Host host) {
        super(host);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal());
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
        for (Object[] t : TOGGLE_DEFS) {
            int id = (Integer) t[2];
            if (st.toggle(id) != null) k.append(id).append(',');
        }
        k.append('|').append(st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) != null ? 'p' : '-');
        k.append('|').append(hasHeadGestures(st) ? 'g' : '-');
        k.append('|');
        if (st.infoFields != null && st.infoFields.size() > 2) k.append(String.join("\u0001", st.infoFields));
        k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
        k.append('|').append(rt.isFinding() ? 'f' : '-');
        k.append('|');
        for (Messages.ConnectedDevice d : st.connectedDevices) k.append(Bytes.hex(d.mac)).append(',');
        k.append('|').append(st.audioSourceMac != null ? Bytes.hex(st.audioSourceMac) : "-").append(':').append(st.audioSourceStatus);
        return k.toString();
    }

    private List<Float> recentHistoryValues() {
        List<PodRuntime.BatterySample> hist = rt.batteryHistory();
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
        findLabel = null;
        signalBars = null;
        earAutoSwitch = null;

        addLargeTitle("设备");

        if (conn != PodRuntime.Connection.CONNECTED) {
            LinearLayout col = Ui.column(ctx);
            statusMsg = Ui.text(ctx, "未连接", 20, ctx.getColor(R.color.text), true);
            col.addView(statusMsg);
            statusSub = Ui.text(ctx, "请在“连接”页选择已配对的 AirPods；首次使用需先在系统蓝牙里配对。", 14, ctx.getColor(R.color.sub), false);
            statusSub.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(statusSub, slp);
            statusBtn = Ui.button(ctx, "去连接页", true);
            Ui.clickable(statusBtn, () -> {
                if (rt.connection() == PodRuntime.Connection.CONNECTING) rt.disconnect();
                else host.switchTab(2);
            });
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 12);
            col.addView(statusBtn, lp);
            addCard(null, col);
        }

        // hero device card
        LinearLayout dev = Ui.column(ctx);
        LinearLayout nameRow = Ui.row(ctx);
        LinearLayout nameCol = Ui.column(ctx);
        nameView = Ui.text(ctx, st.name(), 22, ctx.getColor(R.color.text), true);
        nameCol.addView(nameView);
        String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null,
                st.serialNumber() != null && !st.serialNumber().isEmpty() ? "序列号 " + st.serialNumber() : null);
        subView = Ui.text(ctx, subline, 13, ctx.getColor(R.color.sub), false);
        subView.setLineSpacing(0f, 1.15f);
        if (subline.isEmpty()) subView.setVisibility(View.GONE);
        nameCol.addView(subView);
        nameRow.addView(nameCol, Ui.weight());
        if (conn == PodRuntime.Connection.CONNECTED) {
            TextView rename = Ui.button(ctx, "重命名", false);
            Ui.clickable(rename, () -> host.showRenameDialog(rt.state().name()));
            LinearLayout.LayoutParams rlp = Ui.wrap();
            rlp.setMarginStart(Ui.dp(ctx, 10));
            nameRow.addView(rename, rlp);
        }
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

        LinearLayout toggleCol = Ui.column(ctx);
        for (Object[] t : TOGGLE_DEFS) {
            final int id = (Integer) t[2];
            Boolean val = st.toggle(id);
            if (val == null) continue;
            View row = Ui.switchItem(ctx, (String) t[0], (String) t[1], val, on -> {
                if (!binding) rt.toggle(id, on);
            });
            toggleSwitches.put(id, lastSwitch(row));
            addSeparated(toggleCol, row);
        }
        if (toggleCol.getChildCount() > 0) addCard("功能开关", toggleCol);

        if (st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG) != null) {
            hpLevelSlider = Ui.slider(ctx, "保护等级上限", 0, 100, st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG), v -> rt.apply(Controls.PPE_CAP_LEVEL_CONFIG, v));
            addCard("听力保护", hpLevelSlider.view);
        }

        if (conn == PodRuntime.Connection.CONNECTED && hasHeadGestures(st)) {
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

        if (conn == PodRuntime.Connection.CONNECTED && (!st.connectedDevices.isEmpty() || st.audioSourceMac != null)) {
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

        List<Float> recent = recentHistoryValues();
        if (recent.size() >= 2) {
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
            Ui.clickable(idle.button, () -> {
                if (ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
                        || ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    host.requestCorePermissions();
                } else {
                    rt.setFinding(true);
                }
            });
            fc.addView(idle.view);
        }
        addCard("查找耳机", fc);

        LinearLayout ab = Ui.column(ctx);
        View earRow = Ui.switchItem(ctx, "摘下自动暂停", "由本应用暂停 / 恢复其他应用的播放（需通知使用权）", rt.earAuto(), on -> {
            if (!binding) rt.setEarAuto(on);
        });
        earAutoSwitch = lastSwitch(earRow);
        ab.addView(earRow);
        ab.addView(Ui.divider(ctx));
        ab.addView(Ui.item(ctx, "刷新状态", "重新请求电量与入耳状态", "刷新", false, true, () -> rt.refresh()));
        addCard("本应用行为", ab);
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
            String msg = conn == PodRuntime.Connection.CONNECTING ? "正在连接…"
                    : (rt.error() != null && !rt.error().isEmpty() ? rt.error() : "未连接");
            syncText(statusMsg, msg);
            boolean primary = conn != PodRuntime.Connection.CONNECTING;
            Ui.styleButton(ctx, statusBtn, conn == PodRuntime.Connection.CONNECTING ? "取消连接" : "去连接页", primary);
            return;
        }
        syncText(nameView, st.name());
        if (subView != null) {
            String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                    st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null,
                    st.serialNumber() != null && !st.serialNumber().isEmpty() ? "序列号 " + st.serialNumber() : null);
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
        List<Float> recent = recentHistoryValues();
        if (sparkView != null && recent.size() >= 2) {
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
        if (findActive && findLabel != null && signalBars != null) {
            syncText(findLabel, signalLabel(rt.scanRssi(), rt.scanRssiAt()));
            signalBars.setBars(signalBars(rt.scanRssi(), rt.scanRssiAt()));
        }
        if (earAutoSwitch != null) syncSwitch(earAutoSwitch, rt.earAuto());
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
