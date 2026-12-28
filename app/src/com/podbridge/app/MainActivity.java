package com.podbridge.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.ui.SignalBarsView;
import com.podbridge.app.ui.SparkView;
import com.podbridge.app.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/** Native three-tab UI: device status, settings, connect. */
public final class MainActivity extends Activity implements PodRuntime.Listener {
    private static final int REQ_PERMISSIONS = 41;
    private static final String[] REQUEST_PERMISSIONS = {
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
    };

    private PodRuntime rt;
    private int tab = 0;
    private boolean showAllDevices = false;
    private LinearLayout content;
    private LinearLayout rootView;
    private LinearLayout topBar;
    private LinearLayout navBar;
    private View navLine;
    private TextView statusPill;
    private TextView[] navItems;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rt = PodRuntime.get(this);
        setContentView(buildRoot());
        applySystemBars();
        rt.addListener(this);
        if (savedInstanceState == null) rt.autoConnectIfEnabled();
        rt.onPermissionsChanged();
        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        rt.addListener(this);
        rt.onPermissionsChanged();
        rebuild();
    }

    @Override
    protected void onPause() {
        rt.removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        rt.removeListener(this);
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySystemBars();
        rebuild();
    }

    @Override
    public void onBackPressed() {
        if (tab != 0) {
            tab = 0;
            rebuild();
            return;
        }
        if (PodService.isRunning()) {
            moveTaskToBack(true);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            rt.onPermissionsChanged();
            rebuild();
        }
    }

    @Override
    public void onStateChanged() {
        runOnUiThread(this::rebuild);
    }

    // ---- window & root layout ---------------------------------------------
    private void applySystemBars() {
        Window w = getWindow();
        try {
            w.setStatusBarColor(getColor(R.color.bg));
            w.setNavigationBarColor(getColor(R.color.bg));
            boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(night ? 0 : mask, mask);
            }
        } catch (Exception ignored) {
            // decor not installed yet: the next rebuild/onResume applies it
        }
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);
        rootView = root;

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        top.addView(Ui.text(this, "PodBridge", 18, getColor(R.color.text), true), Ui.weight());
        statusPill = Ui.text(this, "未连接", 12, getColor(R.color.sub), true);
        Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line), 12);
        top.addView(statusPill);
        root.addView(top);
        topBar = top;

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
        navLine = line;

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(getColor(R.color.bg));
        navBar = nav;
        navItems = new TextView[3];
        String[] labels = {"设备", "设置", "连接"};
        for (int i = 0; i < 3; i++) {
            final int index = i;
            TextView t = Ui.text(this, labels[i], 12, getColor(R.color.sub), true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
            t.setOnClickListener(v -> {
                tab = index;
                if (tab == 2) rt.onPermissionsChanged();
                rebuild();
            });
            nav.addView(t, Ui.weight());
            navItems[i] = t;
        }
        root.addView(nav);
        return root;
    }

    private void rebuild() {
        if (content == null) return;
        // Colors can change when the system switches between light and dark.
        int bg = getColor(R.color.bg);
        rootView.setBackgroundColor(bg);
        topBar.setBackgroundColor(bg);
        navBar.setBackgroundColor(bg);
        navLine.setBackgroundColor(getColor(R.color.line));
        PodRuntime.Connection c = rt.connection();
        String label = c == PodRuntime.Connection.CONNECTED ? "已连接"
                : c == PodRuntime.Connection.CONNECTING ? "连接中…" : "未连接";
        statusPill.setText(label);
        if (c == PodRuntime.Connection.CONNECTED) {
            Ui.stylePill(statusPill, getColor(R.color.accent), getColor(R.color.accentSoft), 12);
        } else if (c == PodRuntime.Connection.CONNECTING) {
            Ui.stylePill(statusPill, getColor(R.color.warn), getColor(R.color.warnSoft), 12);
        } else {
            Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line), 12);
        }
        for (int i = 0; i < navItems.length; i++) {
            navItems[i].setTextColor(getColor(i == tab ? R.color.accent : R.color.sub));
        }
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        View page = tab == 0 ? buildDevicePage() : tab == 1 ? buildSettingsPage() : buildConnectPage();
        sv.addView(page);
        content.removeAllViews();
        content.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---- helpers -----------------------------------------------------------
    private String appVersion() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "0.1.0" : v;
        } catch (Exception e) {
            return "0.1.0";
        }
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestCorePermissions() {
        List<String> missing = new ArrayList<>();
        for (String p : REQUEST_PERMISSIONS) {
            if (!granted(p)) missing.add(p);
        }
        if (missing.isEmpty()) {
            rt.onPermissionsChanged();
            rebuild();
        } else {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private boolean tryStart(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openDetails() {
        tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private Intent permissionEditor(int pid) {
        Intent intent = new Intent("miui.intent.action.APP_PERM_EDITOR");
        intent.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
        intent.putExtra("extra_pkgname", getPackageName());
        if (pid > 0) intent.putExtra("extra_pid", pid);
        return intent;
    }

    private void openPage(String what, int pid) {
        String w = what == null ? "" : what;
        if ("autostart".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            Intent auto = new Intent("miui.intent.action.OP_AUTO_START");
            auto.setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
            if (tryStart(auto)) return;
            openDetails();
            return;
        }
        if ("hyperos".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            if (tryStart(permissionEditor(0))) return;
            openDetails();
            return;
        }
        if ("overlay".equals(w)) {
            if (!tryStart(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", getPackageName(), null)))) openDetails();
            return;
        }
        if ("notification".equals(w)) {
            if (!tryStart(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))) {
                tryStart(new Intent(Settings.ACTION_SETTINGS));
            }
            return;
        }
        if ("battery".equals(w)) {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", getPackageName(), null));
            if (!tryStart(i)) tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        }
        if ("bluetooth".equals(w)) {
            if (tryStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) return;
        }
        openDetails();
    }

    private boolean hasNotificationAccess() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean batteryIgnored() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private LinearLayout page() {
        LinearLayout page = Ui.column(this);
        page.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 28));
        return page;
    }

    private void addCard(LinearLayout page, String title, View contentView) {
        View card = Ui.card(this, title, contentView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 6));
        page.addView(card, lp);
    }

    private void addSeparated(LinearLayout col, View item) {
        if (col.getChildCount() > 0) col.addView(Ui.divider(this));
        col.addView(item);
    }

    private void addPermissionRow(LinearLayout col, String title, String sub, String what, int pid) {
        addSeparated(col, Ui.item(this, title, sub, "去设置", false, true, () -> openPage(what, pid)));
    }

    private static String join(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    private static String earLabel(String summary) {
        if ("bothIn".equals(summary)) return "双耳入耳";
        if ("oneIn".equals(summary)) return "单耳入耳";
        if ("noneIn".equals(summary)) return "未入耳";
        return "未知";
    }

    private View batteryCol(String label, int level, boolean charging) {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(this, label, 12, getColor(R.color.sub), false));
        col.addView(Ui.text(this, level >= 0 ? level + "%" : "--", 22, getColor(R.color.text), true));
        col.addView(Ui.text(this, charging ? "充电中" : "", 10, getColor(R.color.accent), false));
        return col;
    }

    // ---- device page -------------------------------------------------------
    private View buildDevicePage() {
        PodRuntime.Connection c = rt.connection();
        Session.State st = rt.state();
        LinearLayout page = page();

        if (c != PodRuntime.Connection.CONNECTED) {
            String msg = c == PodRuntime.Connection.CONNECTING ? "正在连接…"
                    : (rt.error() != null && !rt.error().isEmpty() ? rt.error() : "未连接");
            LinearLayout col = Ui.column(this);
            col.addView(Ui.text(this, msg, 15, c == PodRuntime.Connection.CONNECTING ? getColor(R.color.sub) : getColor(R.color.text), false));
            col.addView(Ui.text(this, "请在“连接”页选择已配对的 AirPods；首次使用需先在系统蓝牙里配对。", 12, getColor(R.color.sub), false));
            TextView btn = Ui.button(this, c == PodRuntime.Connection.CONNECTING ? "取消连接" : "去连接页", c != PodRuntime.Connection.CONNECTING);
            btn.setOnClickListener(v -> {
                if (rt.connection() == PodRuntime.Connection.CONNECTING) rt.disconnect();
                else {
                    tab = 2;
                    rebuild();
                }
            });
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.topMargin = Ui.dp(this, 8);
            col.addView(btn, blp);
            addCard(page, "状态", col);
        }

        // device card
        LinearLayout dev = Ui.column(this);
        LinearLayout nameRow = Ui.row(this);
        LinearLayout nameCol = Ui.column(this);
        nameCol.addView(Ui.text(this, st.name(), 16, getColor(R.color.text), true));
        String subline = join(" · ", st.model() != null ? st.model().name : st.modelNumber(),
                st.firmwareVersion() != null && !st.firmwareVersion().isEmpty() ? "固件 " + st.firmwareVersion() : null,
                st.serialNumber() != null && !st.serialNumber().isEmpty() ? "序列号 " + st.serialNumber() : null);
        if (!subline.isEmpty()) nameCol.addView(Ui.text(this, subline, 12, getColor(R.color.sub), false));
        nameRow.addView(nameCol, Ui.weight());
        if (c == PodRuntime.Connection.CONNECTED) {
            TextView rename = Ui.button(this, "重命名", false);
            rename.setOnClickListener(v -> showRenameDialog(st.name()));
            nameRow.addView(rename);
        }
        dev.addView(nameRow);
        dev.addView(Ui.divider(this));
        if (st.hasBattery()) {
            LinearLayout batRow = Ui.row(this);
            if (st.batterySingle != null) {
                batRow.addView(batteryCol("电量", st.batterySingle.level, st.batterySingle.status == 1));
            } else {
                batRow.addView(batteryCol("左耳", st.batteryLeft != null ? st.batteryLeft.level : -1, st.batteryLeft != null && st.batteryLeft.status == 1));
                batRow.addView(batteryCol("右耳", st.batteryRight != null ? st.batteryRight.level : -1, st.batteryRight != null && st.batteryRight.status == 1));
                batRow.addView(batteryCol("充电盒", st.batteryCase != null ? st.batteryCase.level : -1, st.batteryCase != null && st.batteryCase.status == 1));
            }
            batRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            dev.addView(batRow);
        } else {
            dev.addView(Ui.text(this, "暂无电量数据", 13, getColor(R.color.sub), false));
        }
        if (st.hasEar) {
            dev.addView(Ui.divider(this));
            dev.addView(Ui.text(this, "入耳状态：" + earLabel(st.earSummary()), 14, getColor(R.color.text), false));
        }
        addCard(page, "设备", dev);

        String[] caps = st.model() != null ? st.model().capabilities : new String[0];
        boolean hasCap = false;
        for (String cap : caps) if (Models.CAP_LISTENING_MODE.equals(cap)) hasCap = true;
        if (hasCap || st.listeningMode() != 0) {
            LinearLayout mc = Ui.column(this);
            int mask = st.listeningModeSet();
            Controls.ListeningMode[] modes = Controls.ListeningMode.values();
            LinearLayout seg = Ui.row(this);
            for (Controls.ListeningMode mode : modes) {
                boolean allowed = mask == 0 || (mask & (1 << (mode.value - 1))) != 0;
                TextView chip = Ui.chip(this, mode.label, st.listeningMode() == mode.value);
                chip.setEnabled(allowed);
                chip.setAlpha(allowed ? 1f : 0.35f);
                chip.setOnClickListener(v -> rt.setListeningMode(mode.value));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMarginEnd(Ui.dp(this, 6));
                seg.addView(chip, lp);
            }
            mc.addView(seg);
            Integer strength = st.byteValue(Controls.AUTO_ANC_STRENGTH);
            if (strength != null) {
                mc.addView(Ui.sliderItem(this, "自适应强度", 0, 100, strength, val -> rt.apply(Controls.AUTO_ANC_STRENGTH, val)));
            }
            Boolean allowOff = st.toggle(Controls.ALLOW_OFF_OPTION);
            if (allowOff != null) {
                mc.addView(Ui.divider(this));
                mc.addView(Ui.switchItem(this, "允许完全关闭", "长按切换时可选择“关闭”", allowOff, on -> rt.toggle(Controls.ALLOW_OFF_OPTION, on)));
            }
            addCard(page, "降噪模式", mc);
        }

        Object[][] toggles = {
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
        LinearLayout toggleCol = Ui.column(this);
        for (Object[] t : toggles) {
            final int id = (Integer) t[2];
            Boolean val = st.toggle(id);
            if (val == null) continue;
            addSeparated(toggleCol, Ui.switchItem(this, (String) t[0], (String) t[1], val, on -> rt.toggle(id, on)));
        }
        if (toggleCol.getChildCount() > 0) addCard(page, "功能开关", toggleCol);

        Integer hpLevel = st.byteValue(Controls.PPE_CAP_LEVEL_CONFIG);
        if (hpLevel != null) {
            addCard(page, "听力保护", Ui.sliderItem(this, "保护等级上限", 0, 100, hpLevel, val -> rt.apply(Controls.PPE_CAP_LEVEL_CONFIG, val)));
        }

        if (c == PodRuntime.Connection.CONNECTED && st.supports(Models.CAP_HEAD_GESTURES)) {
            LinearLayout gc = Ui.column(this);
            gc.addView(Ui.switchItem(this, "点头 / 摇头控制来电", "来电时点头两下接听，摇头两下挂断（需通话权限）", rt.headGestures(), on -> rt.setHeadGestures(on)));
            String status = rt.gestureStatus();
            if (status == null || status.isEmpty()) status = rt.callState() == 1 ? "检测到来电，等待手势…" : "";
            if (!status.isEmpty()) gc.addView(Ui.text(this, status, 12, getColor(R.color.sub), false));
            addCard(page, "头部手势", gc);
        }

        if (st.infoFields != null && st.infoFields.size() > 2) {
            String[] labels = {"名称", "型号", "制造商", "序列号", "固件版本", "待更新固件", "硬件版本", "更新器", "左耳序列号", "右耳序列号", "版本"};
            LinearLayout ic = Ui.column(this);
            boolean any = false;
            for (int i = 0; i < labels.length && i < st.infoFields.size(); i++) {
                String v = st.infoFields.get(i);
                if (v == null || v.isEmpty()) continue;
                addSeparated(ic, Ui.kv(this, labels[i], v));
                any = true;
            }
            if (any) addCard(page, "设备信息", ic);
        }

        List<PodRuntime.BatterySample> hist = rt.batteryHistory();
        long cutoff = System.currentTimeMillis() - 6L * 3600 * 1000;
        List<Float> recent = new ArrayList<>();
        for (PodRuntime.BatterySample s : hist) {
            if (s.t < cutoff) continue;
            int head = -1;
            if (s.left >= 0 && s.right >= 0) head = Math.min(s.left, s.right);
            else if (s.left >= 0) head = s.left;
            else if (s.right >= 0) head = s.right;
            else if (s.single >= 0) head = s.single;
            if (head >= 0) recent.add((float) head);
        }
        if (recent.size() >= 2) {
            float[] values = new float[recent.size()];
            float min = 100, max = 0;
            for (int i = 0; i < values.length; i++) {
                values[i] = recent.get(i);
                min = Math.min(min, values[i]);
                max = Math.max(max, values[i]);
            }
            LinearLayout hc = Ui.column(this);
            SparkView spark = new SparkView(this);
            spark.setValues(values);
            hc.addView(spark, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
            hc.addView(Ui.text(this, "最低 " + (int) min + "% · 最高 " + (int) max + "% · 采样 " + values.length + " 次", 12, getColor(R.color.sub), false));
            addCard(page, "电量历史（近 6 小时）", hc);
        }

        LinearLayout fc = Ui.column(this);
        if (rt.isFinding()) {
            LinearLayout sr = Ui.row(this);
            LinearLayout left = Ui.column(this);
            left.addView(Ui.text(this, "信号强度", 15, getColor(R.color.text), false));
            left.addView(Ui.text(this, signalLabel(rt.scanRssi(), rt.scanRssiAt()), 12, getColor(R.color.sub), false));
            sr.addView(left, Ui.weight());
            SignalBarsView bars = new SignalBarsView(this);
            bars.setBars(signalBars(rt.scanRssi(), rt.scanRssiAt()));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 26));
            blp.setMarginEnd(Ui.dp(this, 10));
            sr.addView(bars, blp);
            TextView stop = Ui.button(this, "停止", false);
            stop.setOnClickListener(v -> rt.setFinding(false));
            sr.addView(stop);
            fc.addView(sr);
        } else {
            fc.addView(Ui.item(this, "信号探测", "用 BLE 信号强弱判断耳机远近（开盖或取出时更容易发现）", "开始", false, true, () -> rt.setFinding(true)));
        }
        addCard(page, "查找耳机", fc);

        LinearLayout ab = Ui.column(this);
        ab.addView(Ui.switchItem(this, "摘下自动暂停", "由本应用暂停 / 恢复其他应用的播放", rt.earAuto(), on -> rt.setEarAuto(on)));
        ab.addView(Ui.divider(this));
        ab.addView(Ui.item(this, "刷新状态", "重新请求电量与入耳状态", "刷新", false, true, () -> rt.refresh()));
        addCard(page, "本应用行为", ab);
        return page;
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
        if (at == 0 || System.currentTimeMillis() - at > 10000) return "搜索中…";
        if (rssi == 0) return "搜索中…";
        String word;
        if (rssi >= -55) word = "非常近";
        else if (rssi >= -65) word = "很近";
        else if (rssi >= -75) word = "较近";
        else if (rssi >= -85) word = "有点远";
        else word = "很远";
        return word + "（" + rssi + " dBm）";
    }

    // ---- settings page -----------------------------------------------------
    private View buildSettingsPage() {
        Session.State st = rt.state();
        LinearLayout page = page();

        LinearLayout pc = Ui.column(this);
        pc.addView(Ui.text(this, PodRuntime.isHyperOs()
                ? "检测到小米 / HyperOS 系统，以下权限需要手动开启，否则弹窗和后台运行会被拦截。"
                : "非 HyperOS 设备：以下入口在部分机型上会回退到应用详情页。", 12, getColor(R.color.sub), false));
        addPermissionRow(pc, "自启动", "允许开机后自动重连", "autostart", 1624);
        addPermissionRow(pc, "后台弹出界面", "开盖弹窗需要（HyperOS 默认拒绝）", "hyperos", 1625);
        addPermissionRow(pc, "蓝牙自主重新配对", "Android 17 / HyperOS 4 新增", "hyperos", 2297);
        addPermissionRow(pc, "显示在其他应用上层", Settings.canDrawOverlays(this) ? "已开启" : "未开启", "overlay", 0);
        addPermissionRow(pc, "通知使用权", hasNotificationAccess() ? "已开启" : "未开启", "notification", 0);
        addPermissionRow(pc, "电池优化白名单", batteryIgnored() ? "已忽略电池优化" : "未设置", "battery", 0);
        addCard(page, "HyperOS 4 权限引导", pc);

        LinearLayout ab = Ui.column(this);
        addSeparated(ab, Ui.switchItem(this, "自动重连", "打开应用时自动连接上次的设备", rt.autoConnect(), on -> rt.setAutoConnect(on)));
        addSeparated(ab, Ui.switchItem(this, "开盖弹窗", "检测到充电盒靠近并开盖时弹出电量卡片", rt.popup(), on -> rt.setPopup(on)));
        addSeparated(ab, Ui.switchItem(this, "入耳自动播放", "所有耳机入耳恢复播放，全部取出暂停", rt.earAuto(), on -> rt.setEarAuto(on)));
        addSeparated(ab, Ui.switchItem(this, "耳机柄按键控制媒体", "单击播放/暂停、双击下一首、三击上一首、长按切换模式", rt.stemKeys(), on -> rt.setStemKeys(on)));
        addSeparated(ab, Ui.switchItem(this, "连接时接管音频", "发送 OwnsConnection 请求，模仿苹果设备的行为", rt.claimOwnership(), on -> rt.setClaimOwnership(on)));
        addSeparated(ab, Ui.switchItem(this, "断线自动重连", "连接意外断开时自动重试（最多 5 次）", rt.autoReconnect(), on -> rt.setAutoReconnect(on)));
        addSeparated(ab, Ui.sliderItem(this, "低电量提醒阈值（0 为关闭）", 0, 50, rt.lowBatteryThreshold(), rt::setLowBatteryThreshold));
        addCard(page, "本应用行为", ab);

        if (rt.connection() == PodRuntime.Connection.CONNECTED) {
            // headphone controls: single/double/hold
            LinearLayout ec = Ui.column(this);
            String[] buttonLabels = new String[Controls.BUTTON_CHOICES.length];
            for (int i = 0; i < buttonLabels.length; i++) buttonLabels[i] = Controls.BUTTON_CHOICES[i].label;
            Integer singleVal = st.byteValue(Controls.SINGLE_CLICK_MODE);
            int singleIdx = -1;
            for (int i = 0; i < Controls.BUTTON_CHOICES.length; i++) if (singleVal != null && Controls.BUTTON_CHOICES[i].value == singleVal) singleIdx = i;
            ec.addView(Ui.choiceItem(this, "单击", buttonLabels, singleIdx, i -> rt.apply(Controls.SINGLE_CLICK_MODE, Controls.BUTTON_CHOICES[i].value)));
            ec.addView(Ui.divider(this));
            Integer doubleVal = st.byteValue(Controls.DOUBLE_CLICK_MODE);
            int doubleIdx = -1;
            for (int i = 0; i < Controls.BUTTON_CHOICES.length; i++) if (doubleVal != null && Controls.BUTTON_CHOICES[i].value == doubleVal) doubleIdx = i;
            ec.addView(Ui.choiceItem(this, "双击", buttonLabels, doubleIdx, i -> rt.apply(Controls.DOUBLE_CLICK_MODE, Controls.BUTTON_CHOICES[i].value)));
            ec.addView(Ui.divider(this));
            Controls.PressHold[] holds = Controls.PressHold.values();
            String[] holdLabels = new String[holds.length];
            for (int i = 0; i < holds.length; i++) holdLabels[i] = holds[i].label;
            byte[] holdRaw = st.control(Controls.CLICK_HOLD_MODE);
            int rightVal = holdRaw != null ? (holdRaw[0] & 0xFF) : -1;
            int leftVal = holdRaw != null ? (holdRaw[1] & 0xFF) : -1;
            int rightIdx = -1;
            int leftIdx = -1;
            for (int i = 0; i < holds.length; i++) {
                if (holds[i].value == rightVal) rightIdx = i;
                if (holds[i].value == leftVal) leftIdx = i;
            }
            final int keepLeft = leftVal >= 0 ? leftVal : Controls.PressHold.ASSISTANT.value;
            final int keepRight = rightVal >= 0 ? rightVal : Controls.PressHold.ASSISTANT.value;
            ec.addView(Ui.choiceItem(this, "长按右耳", holdLabels, rightIdx, i -> rt.apply(Controls.CLICK_HOLD_MODE, holds[i].value, keepLeft)));
            ec.addView(Ui.divider(this));
            ec.addView(Ui.choiceItem(this, "长按左耳", holdLabels, leftIdx, i -> rt.apply(Controls.CLICK_HOLD_MODE, keepRight, holds[i].value)));
            addCard(page, "耳机控制", ec);

            // connection & call toggles
            Object[][] connToggles = {
                    {"自动连接", "自动连接此设备", Controls.AUTOMATIC_CONNECTION},
                    {"允许自动回连", "固件级的自动连接开关", Controls.ALLOW_AUTO_CONNECT},
                    {"自动接听来电", "来电自动接听", Controls.AUTO_ANSWER_MODE},
                    {"软件静音", "通话中的软件静音", Controls.SOFTWARE_MUTE_CONFIG},
            };
            LinearLayout cc = Ui.column(this);
            for (Object[] t : connToggles) {
                final int id = (Integer) t[2];
                Boolean val = st.toggle(id);
                if (val == null) continue;
                addSeparated(cc, Ui.switchItem(this, (String) t[0], (String) t[1], val, on -> rt.toggle(id, on)));
            }
            if (cc.getChildCount() > 0) addCard(page, "连接与通话", cc);

            Integer crown = st.byteValue(Controls.CROWN_ROTATION_DIRECTION);
            if (crown != null) {
                String[] crownLabels = {Controls.CrownDirection.FRONT_TO_BACK.label, Controls.CrownDirection.BACK_TO_FRONT.label};
                int crownIdx = crown == 1 ? 0 : crown == 2 ? 1 : -1;
                addCard(page, "数码旋钮方向", Ui.choiceItem(this, null, crownLabels, crownIdx, i -> rt.apply(Controls.CROWN_ROTATION_DIRECTION, i + 1)));
            }

            // microphone & volume
            LinearLayout mv = Ui.column(this);
            Controls.MicMode[] mics = Controls.MicMode.values();
            String[] micLabels = new String[mics.length];
            for (int i = 0; i < mics.length; i++) micLabels[i] = mics[i].label;
            Integer micVal = st.byteValue(Controls.MIC_MODE);
            int micIdx = -1;
            for (int i = 0; i < mics.length; i++) if (micVal != null && mics[i].value == micVal) micIdx = i;
            mv.addView(Ui.choiceItem(this, "通话麦克风", micLabels, micIdx, i -> rt.apply(Controls.MIC_MODE, mics[i].value)));
            mv.addView(Ui.divider(this));
            Controls.SwipeSpeed[] swipes = Controls.SwipeSpeed.values();
            String[] swipeLabels = new String[swipes.length];
            for (int i = 0; i < swipes.length; i++) swipeLabels[i] = swipes[i].label;
            Integer swipeVal = st.byteValue(Controls.VOLUME_SWIPE_INTERVAL);
            int swipeIdx = -1;
            for (int i = 0; i < swipes.length; i++) if (swipeVal != null && swipes[i].value == swipeVal) swipeIdx = i;
            mv.addView(Ui.choiceItem(this, "音量滑动速度", swipeLabels, swipeIdx, i -> rt.apply(Controls.VOLUME_SWIPE_INTERVAL, swipes[i].value)));
            mv.addView(Ui.divider(this));
            Controls.PressSpeed[] speeds = Controls.PressSpeed.values();
            String[] speedLabels = new String[speeds.length];
            for (int i = 0; i < speeds.length; i++) speedLabels[i] = speeds[i].label;
            Integer dblSpeed = st.byteValue(Controls.DOUBLE_CLICK_INTERVAL);
            int dblIdx = -1;
            for (int i = 0; i < speeds.length; i++) if (dblSpeed != null && speeds[i].value == dblSpeed) dblIdx = i;
            mv.addView(Ui.choiceItem(this, "双击间隔", speedLabels, dblIdx, i -> rt.apply(Controls.DOUBLE_CLICK_INTERVAL, speeds[i].value)));
            mv.addView(Ui.divider(this));
            Integer holdSpeed = st.byteValue(Controls.CLICK_HOLD_INTERVAL);
            int holdIdx = -1;
            for (int i = 0; i < speeds.length; i++) if (holdSpeed != null && speeds[i].value == holdSpeed) holdIdx = i;
            mv.addView(Ui.choiceItem(this, "长按持续时间", speedLabels, holdIdx, i -> rt.apply(Controls.CLICK_HOLD_INTERVAL, speeds[i].value)));
            Integer chime = st.byteValue(Controls.CHIME_VOLUME);
            if (chime != null) {
                mv.addView(Ui.divider(this));
                mv.addView(Ui.sliderItem(this, "提示音音量", 0, 100, chime, val -> rt.apply(Controls.CHIME_VOLUME, val)));
            }
            Integer toneVol = st.byteValue(Controls.IN_CASE_TONE_VOLUME);
            if (toneVol != null) {
                mv.addView(Ui.divider(this));
                mv.addView(Ui.sliderItem(this, "入盒提示音音量", 0, 100, toneVol, val -> rt.apply(Controls.IN_CASE_TONE_VOLUME, val)));
            }
            addCard(page, "麦克风与音量", mv);

            byte[] aid = st.control(Controls.HEARING_AID);
            if (aid != null) {
                LinearLayout hc = Ui.column(this);
                hc.addView(Ui.switchItem(this, "已录入听力图", "使用听力测试结果进行补偿", (aid[0] & 0xFF) == 1, on -> {
                    byte[] cur = rt.state().control(Controls.HEARING_AID);
                    boolean enabled = cur != null && (cur[1] & 0xFF) == 1;
                    rt.apply(Controls.HEARING_AID, on ? 1 : 2, enabled ? 1 : 2);
                }));
                hc.addView(Ui.divider(this));
                hc.addView(Ui.switchItem(this, "助听器模式", "把耳机当作助听器使用", (aid[1] & 0xFF) == 1, on -> {
                    byte[] cur = rt.state().control(Controls.HEARING_AID);
                    boolean enrolled = cur != null && (cur[0] & 0xFF) == 1;
                    rt.apply(Controls.HEARING_AID, enrolled ? 1 : 2, on ? 1 : 2);
                }));
                addCard(page, "助听与听力", hc);
            }

            // equalizer: slider callbacks mutate holders; "应用" sends the values
            LinearLayout eqc = Ui.column(this);
            final boolean[] eqOn = {st.hasEq && st.eqState == 2};
            final int[] eqVals = {st.hasEq ? st.eqLow : 50, st.hasEq ? st.eqMid : 50, st.hasEq ? st.eqHigh : 50};
            eqc.addView(Ui.switchItem(this, "自定义均衡器", null, eqOn[0], on -> eqOn[0] = on));
            eqc.addView(Ui.sliderItem(this, "低频", 0, 100, eqVals[0], val -> eqVals[0] = val));
            eqc.addView(Ui.sliderItem(this, "中频", 0, 100, eqVals[1], val -> eqVals[1] = val));
            eqc.addView(Ui.sliderItem(this, "高频", 0, 100, eqVals[2], val -> eqVals[2] = val));
            eqc.addView(Ui.item(this, null, null, "应用", true, true, () -> rt.setEq(eqOn[0], eqVals[0], eqVals[1], eqVals[2])));
            addCard(page, "均衡器", eqc);

            if (st.hasPme) {
                LinearLayout tc = Ui.column(this);
                tc.addView(Ui.switchItem(this, "通话增强", "电话音频均衡", st.pmePhone, on -> {
                    Session.State cur = rt.state();
                    rt.setTone(on, cur.pmeMedia, cur.pmeEq);
                }));
                tc.addView(Ui.divider(this));
                tc.addView(Ui.switchItem(this, "媒体增强", "媒体音频均衡", st.pmeMedia, on -> {
                    Session.State cur = rt.state();
                    rt.setTone(cur.pmePhone, on, cur.pmeEq);
                }));
                addCard(page, "音调增强", tc);
            }

            LinearLayout lc = Ui.column(this);
            lc.addView(Ui.item(this, "数据包日志", "查看最近收发的十六进制帧", "查看日志", false, true, this::showLogDialog));
            addCard(page, "调试", lc);
        }

        LinearLayout about = Ui.column(this);
        about.addView(Ui.kv(this, "PodBridge", appVersion()));
        about.addView(Ui.text(this, "Rust 约定的 AACP 协议 + Java 原生实现；免 root 直连 AirPods。数据只保存在本机，不联网。", 12, getColor(R.color.sub), false));
        addCard(page, "关于", about);
        return page;
    }

    // ---- connect page ------------------------------------------------------
    private View buildConnectPage() {
        PodRuntime.Connection conn = rt.connection();
        LinearLayout page = page();
        boolean permOk = granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN);

        LinearLayout pc = Ui.column(this);
        if (permOk) {
            pc.addView(Ui.item(this, "蓝牙权限", "已授权", "重新授权", false, true, this::requestCorePermissions));
        } else {
            pc.addView(Ui.item(this, "蓝牙权限", "需要蓝牙连接、扫描（与定位）权限", "授权", true, true, this::requestCorePermissions));
        }
        if (!rt.isBluetoothEnabled()) {
            addSeparated(pc, Ui.item(this, "蓝牙", "未开启", "去开启", true, true, () -> openPage("bluetooth", 0)));
        }
        if (conn == PodRuntime.Connection.CONNECTING) {
            addSeparated(pc, Ui.item(this, "正在连接…", rt.address(), "取消", false, true, () -> rt.disconnect()));
        }

        List<PodRuntime.DeviceEntry> all = rt.bondedDevices();
        List<PodRuntime.DeviceEntry> apple = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : all) if (d.airpods) apple.add(d);
        List<PodRuntime.DeviceEntry> shown = showAllDevices ? all : apple;
        if (!rt.isBluetoothEnabled()) {
            addSeparated(pc, Ui.text(this, "蓝牙未开启，请先打开系统蓝牙。", 13, getColor(R.color.sub), false));
        } else if (shown.isEmpty()) {
            addSeparated(pc, Ui.text(this, "未发现 AirPods / Beats 设备。请先在系统“蓝牙”里配对耳机；如果耳机改过名，可以点下方“显示其他设备”。", 13, getColor(R.color.sub), false));
        } else {
            for (PodRuntime.DeviceEntry d : shown) {
                boolean connectingThis = conn == PodRuntime.Connection.CONNECTING && d.address.equals(rt.address());
                boolean connectedThis = conn == PodRuntime.Connection.CONNECTED && d.address.equals(rt.address());
                String sub = d.address + (d.airpods ? "" : " · 非 AirPods，可能连不上");
                View item;
                if (connectingThis) {
                    item = Ui.item(this, d.name, sub, "取消", false, true, () -> rt.disconnect());
                } else if (connectedThis) {
                    item = Ui.item(this, d.name, sub, "断开", false, true, () -> rt.disconnect());
                } else {
                    item = Ui.item(this, d.name, sub, "连接", true, conn != PodRuntime.Connection.CONNECTING, () -> rt.connect(d.address));
                }
                addSeparated(pc, item);
            }
        }
        String toggleLabel = showAllDevices ? "只看 AirPods" : "显示其他设备";
        String toggleSub = showAllDevices ? "显示全部已配对设备（" + all.size() + " 个）" : "只显示 AirPods / Beats（" + apple.size() + " 个）";
        addSeparated(pc, Ui.item(this, null, toggleSub, toggleLabel, false, true, () -> {
            showAllDevices = !showAllDevices;
            rebuild();
        }));
        addCard(page, "耳机与连接", pc);

        LinearLayout ic = Ui.column(this);
        addSeparated(ic, Ui.kv(this, "协议核心版本", appVersion()));
        addSeparated(ic, Ui.kv(this, "控制通道", "L2CAP PSM 0x1001"));
        addSeparated(ic, Ui.kv(this, "系统", "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）"));
        ic.addView(Ui.text(this, Build.VERSION.SDK_INT >= 37
                ? "✓ 系统版本满足免 root 直连要求（Android 17 / HyperOS 4）"
                : "⚠ 低于 Android 17：L2CAP 0x1001 需要 Android 16 QPR3 或特定厂商 ROM，否则连接会被系统拒绝。", 12, getColor(R.color.sub), false));
        TextView refresh = Ui.button(this, "刷新状态", false);
        refresh.setOnClickListener(v -> {
            rt.onPermissionsChanged();
            rebuild();
        });
        LinearLayout.LayoutParams rlp = Ui.wrap();
        rlp.topMargin = Ui.dp(this, 6);
        ic.addView(refresh, rlp);
        addCard(page, "系统与协议", ic);
        return page;
    }

    // ---- dialogs -----------------------------------------------------------
    private void showRenameDialog(String current) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setText(current == null ? "" : current);
        input.setSelection(input.getText().length());
        int pad = Ui.dp(this, 16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("重命名耳机")
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> rt.rename(input.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    private void showLogDialog() {
        rt.packetLog(200, entries -> {
            StringBuilder sb = new StringBuilder();
            for (Session.LogEntry e : entries) {
                sb.append(e.outgoing ? "→ " : "← ").append(e.hex).append('\n');
            }
            TextView tv = Ui.text(this, sb.length() == 0 ? "暂无日志" : sb.toString(), 11, getColor(R.color.sub), false);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            int pad = Ui.dp(this, 16);
            ScrollView sv = new ScrollView(this);
            sv.setPadding(pad, pad / 2, pad, 0);
            sv.addView(tv);
            try {
                new AlertDialog.Builder(this)
                        .setTitle("数据包日志")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .show();
            } catch (Exception ignored) {
                // activity went away before the log arrived
            }
        });
    }
}
