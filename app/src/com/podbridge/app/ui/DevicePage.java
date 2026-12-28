package com.podbridge.app.ui;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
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

    private static final String INFO_LABELS[] = {"名称", "型号", "制造商", "序列号", "固件版本", "待更新固件", "硬件版本", "更新器", "左耳序列号", "右耳序列号", "版本"};

    // retained widgets (reassigned on rebuild)
    private TextView statusMsg, statusBtn;
    private TextView nameView, subView, earView;
    private final TextView[] batteryVal = new TextView[3];
    private final TextView[] batteryHint = new TextView[3];
    private Ui.Choices modeChoices;
    private Ui.Slider strengthSlider;
    private Switch allowOffSwitch;
    private final Map<Integer, Switch> toggleSwitches = new LinkedHashMap<>();
    private Ui.Slider hpLevelSlider;
    private Switch headGestureSwitch;
    private TextView headGestureStatus;
    private SparkView sparkView;
    private TextView historySub;
    private float[] historyValues;
    private boolean findActive;
    private TextView findLabel;
    private SignalBarsView signalBars;
    private Switch earAutoSwitch;

    public DevicePage(Host host) {
        super(host);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal());
        if (conn != PodRuntime.Connection.CONNECTED) return k.toString();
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
        k.append('|').append(st.supports(Models.CAP_HEAD_GESTURES) ? 'g' : '-');
        k.append('|');
        if (st.infoFields != null && st.infoFields.size() > 2) k.append(String.join("\u0001", st.infoFields));
        k.append('|').append(recentHistoryValues().size() >= 2 ? 'h' : '-');
        k.append('|').append(rt.isFinding() ? 'f' : '-');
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
        statusBtn = null;
        nameView = null;
        subView = null;
        earView = null;
        for (int i = 0; i < 3; i++) {
            batteryVal[i] = null;
            batteryHint[i] = null;
        }
        modeChoices = null;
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

        if (conn != PodRuntime.Connection.CONNECTED) {
            LinearLayout col = Ui.column(ctx);
            statusMsg = Ui.text(ctx, "未连接", 15, ctx.getColor(R.color.text), false);
            col.addView(statusMsg);
            col.addView(Ui.text(ctx, "请在“连接”页选择已配对的 AirPods；首次使用需先在系统蓝牙里配对。", 12, ctx.getColor(R.color.sub), false));
            statusBtn = Ui.button(ctx, "去连接页", true);
            Ui.clickable(statusBtn, () -> {
                if (rt.connection() == PodRuntime.Connection.CONNECTING) rt.disconnect();
                else host.switchTab(2);
            });
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Ui.dp(ctx, 8);
            col.addView(statusBtn, lp);
            addCard("状态", col);
        }

        // device card
        LinearLayout dev = Ui.column(ctx);
        LinearLayout nameRow = Ui.row(ctx);
        LinearLayout nameCol = Ui.column(ctx);
        nameView = Ui.text(ctx, st.name(), 16, ctx.getColor(R.color.text), true);
        nameCol.addView(nameView);
        String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null,
                st.serialNumber() != null && !st.serialNumber().isEmpty() ? "序列号 " + st.serialNumber() : null);
        subView = Ui.text(ctx, subline, 12, ctx.getColor(R.color.sub), false);
        if (subline.isEmpty()) subView.setVisibility(View.GONE);
        nameCol.addView(subView);
        nameRow.addView(nameCol, Ui.weight());
        if (conn == PodRuntime.Connection.CONNECTED) {
            TextView rename = Ui.button(ctx, "重命名", false);
            Ui.clickable(rename, () -> host.showRenameDialog(rt.state().name()));
            nameRow.addView(rename);
        }
        dev.addView(nameRow);
        dev.addView(Ui.divider(ctx));
        if (st.batterySingle != null) {
            LinearLayout batRow = Ui.row(ctx);
            batRow.addView(batteryCol(0, "电量"));
            batRow.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
            dev.addView(batRow);
        } else if (st.hasBattery()) {
            LinearLayout batRow = Ui.row(ctx);
            batRow.addView(batteryCol(0, "左耳"));
            batRow.addView(batteryCol(1, "右耳"));
            batRow.addView(batteryCol(2, "充电盒"));
            batRow.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
            dev.addView(batRow);
        } else {
            dev.addView(Ui.text(ctx, "暂无电量数据", 13, ctx.getColor(R.color.sub), false));
        }
        if (st.hasEar) {
            dev.addView(Ui.divider(ctx));
            earView = Ui.text(ctx, "", 14, ctx.getColor(R.color.text), false);
            dev.addView(earView);
        }
        addCard("设备", dev);

        if (hasListeningMode(st)) {
            LinearLayout mc = Ui.column(ctx);
            Controls.ListeningMode[] modes = Controls.ListeningMode.values();
            String[] labels = new String[modes.length];
            for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
            modeChoices = Ui.selectableChoices(ctx, null, labels, selectedModeIndex(st), i -> rt.setListeningMode(modes[i].value));
            mc.addView(modeChoices.view);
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

        if (conn == PodRuntime.Connection.CONNECTED && st.supports(Models.CAP_HEAD_GESTURES)) {
            LinearLayout gc = Ui.column(ctx);
            View row = Ui.switchItem(ctx, "点头 / 摇头控制来电", "来电时点头两下接听，摇头两下挂断（需通话权限）", rt.headGestures(), on -> {
                if (!binding) rt.setHeadGestures(on);
            });
            headGestureSwitch = lastSwitch(row);
            gc.addView(row);
            headGestureStatus = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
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

        List<Float> recent = recentHistoryValues();
        if (recent.size() >= 2) {
            LinearLayout hc = Ui.column(ctx);
            sparkView = new SparkView(ctx);
            hc.addView(sparkView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 52)));
            historySub = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
            hc.addView(historySub);
            addCard("电量历史（近 6 小时）", hc);
        }

        LinearLayout fc = Ui.column(ctx);
        if (rt.isFinding()) {
            findActive = true;
            LinearLayout sr = Ui.row(ctx);
            LinearLayout left = Ui.column(ctx);
            left.addView(Ui.text(ctx, "信号强度", 15, ctx.getColor(R.color.text), false));
            findLabel = Ui.text(ctx, "", 12, ctx.getColor(R.color.sub), false);
            left.addView(findLabel);
            sr.addView(left, Ui.weight());
            signalBars = new SignalBarsView(ctx);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 26));
            blp.setMarginEnd(Ui.dp(ctx, 10));
            sr.addView(signalBars, blp);
            TextView stop = Ui.button(ctx, "停止", false);
            Ui.clickable(stop, () -> rt.setFinding(false));
            sr.addView(stop);
            fc.addView(sr);
        } else {
            addFindIdleRow(fc);
        }
        addCard("查找耳机", fc);

        LinearLayout ab = Ui.column(ctx);
        View earRow = Ui.switchItem(ctx, "摘下自动暂停", "由本应用暂停 / 恢复其他应用的播放", rt.earAuto(), on -> {
            if (!binding) rt.setEarAuto(on);
        });
        earAutoSwitch = lastSwitch(earRow);
        ab.addView(earRow);
        ab.addView(Ui.divider(ctx));
        ab.addView(Ui.item(ctx, "刷新状态", "重新请求电量与入耳状态", "刷新", false, true, () -> rt.refresh()));
        addCard("本应用行为", ab);
    }

    private void addFindIdleRow(LinearLayout fc) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8));
        LinearLayout left = Ui.column(ctx);
        left.addView(Ui.text(ctx, "信号探测", 15, ctx.getColor(R.color.text), false));
        TextView sub = Ui.text(ctx, "用 BLE 信号强弱判断耳机远近（开盖或取出时更容易发现）", 12, ctx.getColor(R.color.sub), false);
        sub.setLineSpacing(0f, 1.15f);
        left.addView(sub);
        r.addView(left, Ui.weight());
        TextView start = Ui.button(ctx, "开始", false);
        Ui.clickable(start, () -> rt.setFinding(true));
        LinearLayout.LayoutParams lp = Ui.wrap();
        lp.setMarginStart(Ui.dp(ctx, 10));
        r.addView(start, lp);
        fc.addView(r);
    }

    private LinearLayout batteryCol(int index, String label) {
        LinearLayout col = Ui.column(ctx);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(ctx, label, 12, ctx.getColor(R.color.sub), false));
        batteryVal[index] = Ui.text(ctx, "--", 22, ctx.getColor(R.color.text), true);
        col.addView(batteryVal[index]);
        batteryHint[index] = Ui.text(ctx, "", 10, ctx.getColor(R.color.accent), false);
        col.addView(batteryHint[index]);
        return col;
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
        if (earView != null) syncText(earView, "入耳状态：" + earLabel(st.earSummary()));

        if (modeChoices != null) {
            int mask = st.listeningModeSet();
            for (int i = 0; i < modeChoices.chips.length; i++) {
                int bit = 1 << i;
                boolean allowed = mask == 0 || (mask & bit) != 0;
                modeChoices.chips[i].setEnabled(allowed);
                modeChoices.chips[i].setAlpha(allowed ? 1f : 0.35f);
            }
            modeChoices.setSelected(selectedModeIndex(st));
        }
        if (strengthSlider != null) strengthSlider.bind(st.byteValue(Controls.AUTO_ANC_STRENGTH));
        if (allowOffSwitch != null) syncSwitch(allowOffSwitch, Boolean.TRUE.equals(st.toggle(Controls.ALLOW_OFF_OPTION)));
        for (Map.Entry<Integer, Switch> e : toggleSwitches.entrySet()) {
            Boolean v = st.toggle(e.getKey());
            if (v != null) syncSwitch(e.getValue(), v);
        }
        if (hpLevelSlider != null) hpLevelSlider.bind(st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG));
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
            if (historyValues == null || java.util.Arrays.equals(historyValues, values) == false) {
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
