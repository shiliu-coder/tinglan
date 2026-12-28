package com.podbridge.app.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tab 2 (设备): permissions, paired devices, in-app pairing and connection control. */
public final class ConnectPage extends Page {
    private static final class FoundDevice {
        final BluetoothDevice device;
        final String name;
        final String address;
        final int rssi;
        final boolean airpods;
        final boolean xiaomi;
        final boolean thirdParty;
        final Brands.Brand brand;

        FoundDevice(BluetoothDevice device, String name, String address, int rssi, boolean airpods, boolean xiaomi) {
            this.device = device;
            this.name = name;
            this.address = address;
            this.rssi = rssi;
            this.airpods = airpods;
            this.xiaomi = xiaomi;
            this.brand = Brands.detect(name);
            this.thirdParty = Brands.isThirdParty(brand);
        }
    }

    private boolean showAllDevices;
    private final Map<String, Boolean> foldState = new LinkedHashMap<>();
    private Ui.Row permRow;
    private TextView errorView;
    // in-app discovery / pairing state
    private final Map<String, FoundDevice> found = new LinkedHashMap<>();
    private boolean scanning;
    private boolean scanAfterPermission;
    private boolean pairing;
    private String pairingAddress;
    private String pairingName;
    private String pairingError;
    private int pairRevision;
    private BroadcastReceiver btReceiver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable scanTimeout = new Runnable() {
        @Override
        public void run() {
            try {
                if (!scanning) return;
                stopScanInternal(adapter());
                scanning = false;
                pairRevision++;
                refresh();
            } catch (Throwable ignored) {
            }
        }
    };
    private final Runnable pairingTimeout = new Runnable() {
        @Override
        public void run() {
            try {
                if (!pairing) return;
                pairing = false;
                pairingAddress = null;
                pairingName = null;
                pairingError = "配对等待超时：请确认已在系统弹窗点“配对”，或让耳机重新进入配对模式后重试";
                pairRevision++;
                refresh();
            } catch (Throwable ignored) {
            }
        }
    };

    public ConnectPage(Host host) {
        super(host);
    }

    private BluetoothAdapter adapter() {
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            return bm == null ? null : bm.getAdapter();
        } catch (Throwable t) {
            return null;
        }
    }

    private void ensureReceiver() {
        if (btReceiver != null) return;
        btReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                try {
                    handleBtBroadcast(intent);
                } catch (Throwable t) {
                    android.util.Log.w("TingLan", "pairing receiver: " + t);
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(btReceiver, f, Context.RECEIVER_EXPORTED);
            else ctx.registerReceiver(btReceiver, f);
        } catch (Throwable t) {
            btReceiver = null;
        }
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice deviceExtra(Intent intent) {
        if (intent == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 33) return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        } catch (Throwable ignored) {
        }
        try {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        } catch (Throwable t) {
            return null;
        }
    }

    private void handleBtBroadcast(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (BluetoothAdapter.ACTION_DISCOVERY_STARTED.equals(action)) {
            scanning = true;
            pairRevision++;
            refresh();
        } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
            main.removeCallbacks(scanTimeout);
            scanning = false;
            pairRevision++;
            refresh();
        } else if (BluetoothDevice.ACTION_FOUND.equals(action)) {
            BluetoothDevice d = deviceExtra(intent);
            if (d == null) return;
            String addr;
            String name;
            try {
                addr = d.getAddress();
                name = d.getName();
            } catch (Throwable t) {
                return;
            }
            if (addr == null || addr.isEmpty()) return;
            if (name == null || name.trim().isEmpty()) name = "未知设备";
            int rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
            found.put(addr, new FoundDevice(d, name, addr, rssi, PodRuntime.isAirpods(name), com.podbridge.app.core.XiaomiProtocol.isXiaomiName(name)));
            pairRevision++;
            refresh();
        } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
            BluetoothDevice d = deviceExtra(intent);
            if (d == null) return;
            int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
            String addr;
            try {
                addr = d.getAddress();
            } catch (Throwable t) {
                return;
            }
            if (pairingAddress != null && pairingAddress.equalsIgnoreCase(addr)) {
                if (state == BluetoothDevice.BOND_BONDED) {
                    main.removeCallbacks(pairingTimeout);
                    pairing = false;
                    pairingError = null;
                    String bondedAddr = pairingAddress;
                    pairingAddress = null;
                    pairingName = null;
                    rt.connectAfterBond(bondedAddr, d);
                    host.switchTab(1);
                } else if (state == BluetoothDevice.BOND_NONE) {
                    main.removeCallbacks(pairingTimeout);
                    pairing = false;
                    pairingAddress = null;
                    pairingName = null;
                    pairingError = "配对未完成：请在系统弹窗点“配对”，或让耳机重新进入配对模式后重试";
                }
            }
            pairRevision++;
            refresh();
        } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
            int st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (st != BluetoothAdapter.STATE_ON) {
                main.removeCallbacks(pairingTimeout);
                main.removeCallbacks(scanTimeout);
                scanning = false;
                pairing = false;
                pairingAddress = null;
                pairingName = null;
                stopScanInternal(adapter());
            }
            pairRevision++;
            refresh();
        }
    }

    private void stopScanInternal(BluetoothAdapter a) {
        try {
            if (a != null && a.isDiscovering()) a.cancelDiscovery();
        } catch (Throwable ignored) {
        }
    }

    private void startScan() {
        if (!rt.isBluetoothEnabled()) {
            host.openPage("bluetooth", 0);
            return;
        }
        if (!granted(Manifest.permission.BLUETOOTH_SCAN) || !granted(Manifest.permission.BLUETOOTH_CONNECT)
                || !granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            scanAfterPermission = true;
            host.requestCorePermissions();
            return;
        }
        scanAfterPermission = false;
        BluetoothAdapter a = adapter();
        if (a == null) {
            pairingError = "此设备不支持蓝牙";
            refresh();
            return;
        }
        ensureReceiver();
        main.removeCallbacks(scanTimeout);
        stopScanInternal(a);
        found.clear();
        pairingError = null;
        scanning = true;
        pairRevision++;
        try {
            boolean started = a.startDiscovery();
            if (!started) {
                scanning = false;
                pairingError = "无法开始扫描，请稍后重试或确认系统蓝牙已开启";
            } else {
                main.removeCallbacks(scanTimeout);
                main.postDelayed(scanTimeout, 25000);
            }
        } catch (Throwable t) {
            scanning = false;
            pairingError = "扫描失败：" + t;
        }
        refresh();
    }

    private void pairOrConnect(FoundDevice fd) {
        if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            host.requestCorePermissions();
            return;
        }
        if (!rt.isBluetoothEnabled()) {
            host.openPage("bluetooth", 0);
            return;
        }
        try {
            int bond = fd.device.getBondState();
            if (bond == BluetoothDevice.BOND_BONDED) {
                stopScanInternal(adapter());
                scanning = false;
                pairRevision++;
                rt.connect(fd.address);
                host.switchTab(1);
                return;
            }
            if (bond == BluetoothDevice.BOND_BONDING) return;
            ensureReceiver();
            stopScanInternal(adapter());
            scanning = false;
            boolean ok = fd.device.createBond();
            if (ok) {
                pairing = true;
                pairingAddress = fd.address;
                pairingName = fd.name;
                pairingError = null;
                main.removeCallbacks(pairingTimeout);
                main.postDelayed(pairingTimeout, 60000);
            } else {
                pairing = false;
                pairingError = "无法发起配对，请确认耳机处于配对模式并靠近手机";
            }
        } catch (Throwable t) {
            pairing = false;
            pairingError = "配对失败：" + t;
        }
        pairRevision++;
        refresh();
    }

    @Override
    public void onPermissionResult() {
        if (!scanAfterPermission) return;
        scanAfterPermission = false;
        if (permOk() && rt.isBluetoothEnabled()) startScan();
    }

    @Override
    public void onDestroy() {
        try {
            main.removeCallbacks(pairingTimeout);
            main.removeCallbacks(scanTimeout);
            stopScanInternal(adapter());
        } catch (Throwable ignored) {
        }
        if (btReceiver != null) {
            try {
                ctx.unregisterReceiver(btReceiver);
            } catch (Throwable ignored) {
            }
            btReceiver = null;
        }
        super.onDestroy();
    }

    private boolean granted(String permission) {
        return ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean permOk() {
        return granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN)
                && granted(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal()).append('|').append(permOk() ? 'p' : '-').append('|')
                .append(rt.isBluetoothEnabled() ? 'b' : '-').append('|').append(showAllDevices ? 'a' : '-');
        if (conn != PodRuntime.Connection.DISCONNECTED) k.append('|').append(rt.address() == null ? "" : rt.address());
        k.append('|');
        k.append(rt.thirdPartyMode() ? 'T' : rt.xiaomiMode() ? 'X' : 'A');
        for (PodRuntime.DeviceEntry d : rt.bondedDevices()) {
            k.append(d.name).append('\u0001').append(d.address).append(d.airpods ? "1" : "0")
                    .append(d.xiaomi ? "2" : "0").append(d.thirdParty ? "3" : "0")
                    .append(d.brand == null ? "" : d.brand.name())
                    .append(d.systemConnected == null ? "?" : d.systemConnected ? "1" : "0").append('\u0002');
        }
        k.append('|').append(scanning ? 'S' : '-').append(pairing ? 'P' : '-').append(pairRevision)
                .append('|').append(pairingAddress == null ? "" : pairingAddress)
                .append('|').append(pairingError == null ? "" : pairingError)
                .append('|').append(rt.error() == null ? "" : rt.error());
        for (FoundDevice fd : found.values()) {
            k.append('|').append(fd.address).append(':').append(fd.name).append(':').append(fd.rssi);
        }
        return k.toString();
    }

    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        permRow = null;
        errorView = null;
        boolean ok = permOk();
        boolean bt = rt.isBluetoothEnabled();

        addLargeTitle("设备");

        // Status card only appears when the user needs to act or is connecting.
        String initialErr = (conn == PodRuntime.Connection.DISCONNECTED && rt.error() != null) ? rt.error() : "";
        boolean connecting = conn == PodRuntime.Connection.CONNECTING;
        boolean needsCard = !ok || !bt || connecting || !initialErr.isEmpty();
        if (needsCard) {
            LinearLayout pc = Ui.column(ctx);
            if (!ok) {
                permRow = Ui.itemRow(ctx, "蓝牙权限", "需要蓝牙连接、扫描（与定位）权限", "授权", true, host::requestCorePermissions);
                Ui.clickable(permRow.view, host::requestCorePermissions);
                pc.addView(permRow.view);
            }
            if (!bt) {
                View row = Ui.item(ctx, "系统蓝牙", "蓝牙未开启，连接与扫描前请先打开", "去开启", true, true,
                        () -> host.openPage("bluetooth", 0));
                if (pc.getChildCount() > 0) addSeparated(pc, row);
                else pc.addView(row);
            }
            if (connecting) {
                View row = Ui.item(ctx, "正在连接…", rt.address(), "取消", false, true, () -> rt.disconnect());
                if (pc.getChildCount() > 0) addSeparated(pc, row);
                else pc.addView(row);
            }
            errorView = Ui.text(ctx, "", 13, ctx.getColor(R.color.danger), false);
            errorView.setLineSpacing(0f, 1.2f);
            errorView.setText(initialErr);
            errorView.setVisibility(initialErr.isEmpty() ? View.GONE : View.VISIBLE);
            LinearLayout.LayoutParams elp = Ui.matchWrap();
            elp.setMargins(0, Ui.dp(ctx, 2), 0, Ui.dp(ctx, 2));
            if (pc.getChildCount() > 0) pc.addView(errorView, elp);
            addCard("连接状态", pc);
        } else {
            LinearLayout line = Ui.row(ctx);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 2), Ui.dp(ctx, 20), Ui.dp(ctx, 8));
            View dot = new View(ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(ctx.getColor(R.color.green));
            gd.setShape(GradientDrawable.OVAL);
            dot.setBackground(gd);
            line.addView(dot, new LinearLayout.LayoutParams(Ui.dp(ctx, 8), Ui.dp(ctx, 8)));
            TextView tv = Ui.text(ctx, "蓝牙已就绪，选择下方耳机连接或扫描新设备", 12.5f, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams tlp = Ui.wrap();
            tlp.setMarginStart(Ui.dp(ctx, 7));
            line.addView(tv, tlp);
            container.addView(line);
        }

        // 2) paired devices
        List<PodRuntime.DeviceEntry> all = new ArrayList<>();
        if (bt && ok) {
            try {
                all = rt.bondedDevices();
            } catch (Throwable ignored) {
            }
        }
        List<PodRuntime.DeviceEntry> primary = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : all) {
            if ((d.airpods || d.xiaomi || d.thirdParty) && DeviceProfiles.isEarbudKind(d.kind)) primary.add(d);
        }
        boolean fallbackAll = !primary.isEmpty() ? showAllDevices : !all.isEmpty();
        List<PodRuntime.DeviceEntry> shown = fallbackAll ? all : primary;
        if (bt && ok) {
            LinearLayout pd = Ui.column(ctx);
            if (shown.isEmpty()) {
                pd.addView(Ui.text(ctx, "还没有已配对的耳机。可以在下方直接扫描新设备，或先在系统蓝牙里配对。", 13, ctx.getColor(R.color.sub), false));
                // pager-friendly empty cue
            } else {
                if (primary.isEmpty()) {
                    pd.addView(Ui.text(ctx, "没有名称匹配的耳机（可能被改过名），下面列出全部已配对设备供尝试。", 12.5f, ctx.getColor(R.color.sub), false));
                }
                boolean first = true;
                for (PodRuntime.DeviceEntry d : shown) {
                    boolean connectingThis = conn == PodRuntime.Connection.CONNECTING && d.address.equals(rt.address());
                    boolean connectedThis = conn == PodRuntime.Connection.CONNECTED && d.address.equals(rt.address());
                    String title = d.name;
                    String savedName = rt.profileName(d.address);
                    if (savedName != null && !savedName.isEmpty()) title = savedName;
                    boolean reserved = DeviceProfiles.isPreparedFutureKind(d.kind);
                    String kindHint = DeviceProfiles.connectHint(d.kind, d.brand);
                    if (kindHint != null && kindHint.startsWith(" · ")) kindHint = kindHint.substring(3);
                    String sys = d.systemConnected == null ? null : d.systemConnected ? "系统已连接" : "系统未连接";
                    String sub = reserved ? "已识别，设备中枢将在后续版本支持" : join(" · ", kindHint, sys);
                    String label;
                    boolean enabled = true;
                    boolean primaryBtn = false;
                    Runnable action;
                    if (reserved) {
                        label = "预留";
                        enabled = false;
                        action = null;
                    } else if (connectingThis) {
                        label = "取消";
                        action = () -> rt.disconnect();
                    } else if (connectedThis) {
                        label = "断开";
                        action = () -> rt.disconnect();
                    } else {
                        label = "连接";
                        primaryBtn = true;
                        action = () -> rt.connect(d.address);
                        enabled = conn != PodRuntime.Connection.CONNECTING && bt;
                    }
                    View row = deviceRow(badgeFor(d), title, sub, label, primaryBtn, enabled, connectedThis, action);
                    if (!first) pd.addView(Ui.divider(ctx));
                    pd.addView(row);
                    first = false;
                }
            }
            if (!primary.isEmpty()) {
                final int allCount = all.size();
                final int primaryCount = primary.size();
                String toggleLabel = showAllDevices ? "只看耳机" : "显示其他设备";
                String toggleSub = showAllDevices ? "当前显示全部已配对设备（" + allCount + " 个）" : "只显示耳机（" + primaryCount + " 个）";
                addSeparated(pd, Ui.item(ctx, null, toggleSub, toggleLabel, false, true, () -> {
                    showAllDevices = !showAllDevices;
                    refresh();
                }));
            }
            addCard("已配对耳机", pd);
        }

        // 3) scan & pair
        LinearLayout pc2 = Ui.column(ctx);
        if (pairing) {
            String waitName = pairingName == null ? "" : "“" + pairingName + "”";
            TextView wait = Ui.text(ctx, "等待配对" + waitName + "…请在系统弹窗点“配对”", 13.5f, Ui.accentColor(ctx), true);
            wait.setLineSpacing(0f, 1.2f);
            pc2.addView(wait);
        } else if (scanning) {
            LinearLayout scanRow = Ui.row(ctx);
            scanRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            scanRow.addView(Ui.text(ctx, "正在扫描附近设备…", 13.5f, Ui.accentColor(ctx), true), Ui.weight());
            TextView stop = Ui.button(ctx, "停止", false);
            Ui.clickable(stop, () -> {
                main.removeCallbacks(scanTimeout);
                stopScanInternal(adapter());
                scanning = false;
                pairRevision++;
                refresh();
            });
            scanRow.addView(stop);
            pc2.addView(scanRow, Ui.matchWrap());
        } else {
            boolean ready = permOk() && bt;
            TextView scanBtn = Ui.button(ctx, ready ? "扫描附近耳机" : (bt ? "授权并扫描" : "打开蓝牙"), true);
            Ui.clickable(scanBtn, this::startScan);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            pc2.addView(scanBtn, slp);
            TextView sub = Ui.text(ctx, "让耳机进入配对模式并靠近手机，点击扫描后选择设备。", 12.5f, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Ui.dp(ctx, 8);
            pc2.addView(sub, hlp);
        }
        if (pairingError != null && !pairingError.isEmpty()) {
            TextView perr = Ui.text(ctx, pairingError, 13, ctx.getColor(R.color.danger), false);
            perr.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams plp = Ui.matchWrap();
            plp.topMargin = Ui.dp(ctx, 8);
            pc2.addView(perr, plp);
        }
        List<FoundDevice> foundList = new ArrayList<>(found.values());
        Collections.sort(foundList, (a, b) -> {
            int ra = a.airpods ? 3 : a.xiaomi ? 2 : a.thirdParty ? 1 : 0;
            int rb = b.airpods ? 3 : b.xiaomi ? 2 : b.thirdParty ? 1 : 0;
            if (ra != rb) return rb - ra;
            return Integer.compare(b.rssi, a.rssi);
        });
        if (foundList.isEmpty()) {
            if (scanning) {
                TextView hint = Ui.text(ctx, "正在搜索，请保持耳机处于配对模式并靠近手机。", 12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Ui.dp(ctx, 6);
                pc2.addView(hint, hlp);
            }
        } else {
            boolean firstFound = true;
            for (FoundDevice fd : foundList) {
                int bondState;
                try {
                    bondState = fd.device.getBondState();
                } catch (Throwable t) {
                    bondState = BluetoothDevice.BOND_NONE;
                }
                boolean isPairing = (pairing && fd.address.equalsIgnoreCase(pairingAddress)) || bondState == BluetoothDevice.BOND_BONDING;
                DeviceProfiles.Kind kind = DeviceProfiles.kindOf(fd.name);
                boolean reserved = DeviceProfiles.isPreparedFutureKind(kind);
                String brandLabel = fd.airpods ? "AirPods / Beats" : fd.xiaomi ? "小米 / Redmi"
                        : fd.thirdParty ? Brands.shortLabel(fd.brand) : "";
                String sub = join(" · ", brandLabel, signalText(fd.rssi),
                        bondState == BluetoothDevice.BOND_BONDED ? "已配对" : null);
                String label = isPairing ? "配对中…" : reserved ? "预留" : bondState == BluetoothDevice.BOND_BONDED ? "连接" : "配对";
                boolean enabled = !isPairing && !reserved;
                Runnable action = enabled ? () -> pairOrConnect(fd) : null;
                View row = deviceRow(badgeForName(fd.name, fd.brand, kind), fd.name, sub, label, true, enabled, false, action);
                if (!firstFound) pc2.addView(Ui.divider(ctx));
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Ui.dp(ctx, 4);
                pc2.addView(row, rlp);
                firstFound = false;
            }
            TextView pairHint = Ui.text(ctx, "配对时系统会弹出一次确认框，点“配对”即可；成功后自动连接并进入控制页。", 12, ctx.getColor(R.color.sub), false);
            pairHint.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams phlp = Ui.matchWrap();
            phlp.topMargin = Ui.dp(ctx, 8);
            pc2.addView(pairHint, phlp);
        }
        addSeparated(pc2, Ui.item(ctx, "配对模式帮助", "AirPods / 小米 / OPPO / 华为 / vivo 如何进入配对模式", "查看", false, true, this::showPairingGuideDialog));
        addCard("添加新耳机", pc2);

        // 4) system & protocol details at the bottom
        LinearLayout ic = Ui.column(ctx);
        addSeparated(ic, Ui.kv(ctx, "应用版本", appVersion()));
        addSeparated(ic, Ui.kv(ctx, "控制通道", "AirPods: L2CAP PSM 0x1001 · 小米: RCSP RFCOMM · OPPO/华为/vivo: 系统音频+标准 BLE GATT"));
        addSeparated(ic, Ui.kv(ctx, "系统", "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）"));
        String note = Build.VERSION.SDK_INT >= 37
                ? "✓ 当前为 Android 17+：AACP 使用经典蓝牙安全 L2CAP（PSM 0x1001）"
                : "ℹ 已验证环境为 Android 17 / HyperOS 4；较低版本是否允许经典 L2CAP / hidden API 取决于厂商 ROM，连接失败会显示具体原因。";
        if (rt.isDemo()) note = note + "\n当前为演示数据模式（仅 debug 构建可用）";
        note = note + "\n设备中枢预留：手表/手环等 BLE 设备已识别并隔离，不会误走耳机协议；后续版本接入 Watch/自有硬件 Profile。";
        ic.addView(Ui.text(ctx, note, 12, ctx.getColor(R.color.sub), false));
        View refreshBtn = Ui.button(ctx, "刷新状态", false);
        Ui.clickable(refreshBtn, () -> {
            rt.onPermissionsChanged();
            refresh();
        });
        LinearLayout.LayoutParams rlp = Ui.wrap();
        rlp.topMargin = Ui.dp(ctx, 6);
        ic.addView(refreshBtn, rlp);
        addCollapsibleCard("系统与协议", ic, "sys", false, foldState);
    }

    private String signalText(int rssi) {
        if (rssi == Short.MIN_VALUE) return "信号未知";
        if (rssi >= -60) return "信号很强";
        if (rssi >= -72) return "信号良好";
        if (rssi >= -85) return "信号一般";
        return "信号较弱";
    }

    private String badgeFor(PodRuntime.DeviceEntry d) {
        DeviceProfiles.Kind kind = d.kind == null ? DeviceProfiles.kindOf(d.name) : d.kind;
        return badgeForName(d.name, d.brand, kind);
    }

    private String badgeForName(String name, Brands.Brand brand, DeviceProfiles.Kind kind) {
        if (kind == DeviceProfiles.Kind.WATCH) return "表";
        Brands.Brand b = brand != null ? brand : Brands.detect(name);
        switch (b) {
            case APPLE: return "A";
            case XIAOMI: return "米";
            case OPPO: return "O";
            case HUAWEI: return "华";
            case VIVO: return "V";
            default: return "♪";
        }
    }

    private View deviceRow(String badgeText, String title, String sub, String btnLabel,
                           boolean primary, boolean enabled, boolean connected, Runnable action) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10));
        r.setMinimumHeight(Ui.dp(ctx, 48));
        TextView badge = Ui.text(ctx, badgeText, 15, connected ? Ui.onAccentColor(ctx) : Ui.accentColor(ctx), true);
        badge.setGravity(android.view.Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(connected ? Ui.accentColor(ctx) : Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, 13));
        badge.setBackground(bg);
        r.addView(badge, new LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)));
        LinearLayout text = Ui.column(ctx);
        TextView titleView = Ui.text(ctx, title, 15.5f, ctx.getColor(R.color.text), connected);
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(titleView);
        TextView s = Ui.text(ctx, sub, 12, ctx.getColor(R.color.sub), false);
        s.setLineSpacing(0f, 1.15f);
        s.setMaxLines(2);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(s);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Ui.dp(ctx, 11));
        r.addView(text, tlp);
        TextView btn = Ui.button(ctx, btnLabel, primary);
        btn.setPadding(Ui.dp(ctx, 13), Ui.dp(ctx, 6), Ui.dp(ctx, 13), Ui.dp(ctx, 6));
        btn.setMinHeight(Ui.dp(ctx, 36));
        btn.setTextSize(13.5f);
        if (!enabled) {
            btn.setEnabled(false);
            btn.setAlpha(0.42f);
        } else if (action != null) {
            Ui.clickable(btn, action);
        }
        LinearLayout.LayoutParams lp = Ui.wrap();
        lp.setMarginStart(Ui.dp(ctx, 8));
        r.addView(btn, lp);
        return r;
    }

    private void showPairingGuideDialog() {
        String body = "AirPods 1/2/3、Pro 1/2：开盖，长按盒背配对按钮直到白灯闪烁。\n"
                + "AirPods 4 / 4 ANC / Pro 3 / AirPods 5：开盖，双击盒正面指示灯下方直到白灯闪烁（Pro 3 无盒背按钮）。\n"
                + "AirPods Max：取下耳罩，长按噪声控制按钮约 5 秒直到白灯闪烁。\n\n"
                + "Redmi / Xiaomi / POCO：放入充电盒开盖，按型号长按盒身配对键或双击触控区直到指示灯闪烁。\n"
                + "OPPO / 一加 / realme、华为 / 荣耀、vivo / iQOO：放入充电盒开盖，长按盒身配对键直到指示灯闪烁（以说明书为准）。\n"
                + "Beats：长按耳机 / 充电盒上的电源或配对按钮直到指示灯闪烁。";
        TextView tv = Ui.text(ctx, body, 13, ctx.getColor(R.color.text), false);
        tv.setLineSpacing(0f, 1.25f);
        ScrollView sv = new ScrollView(ctx);
        int pad = Ui.dp(ctx, 18);
        sv.setPadding(pad, pad / 2, pad, 0);
        sv.addView(tv);
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("配对模式参考")
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
    }

    private String appVersion() {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "2.0.2" : v;
        } catch (Throwable e) {
            return "2.0.2";
        }
    }

    // ---- bind (in place) ---------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        boolean ok = permOk();
        if (permRow != null) {
            syncText(permRow.sub, ok ? "已授权" : "需要蓝牙连接、扫描（与定位）权限");
            Ui.styleButton(ctx, permRow.button, ok ? "已开启" : "授权", !ok);
            permRow.button.setEnabled(!ok);
            permRow.button.setAlpha(ok ? 0.4f : 1f);
            permRow.view.setEnabled(!ok);
        }
        if (errorView != null) {
            String err = (conn == PodRuntime.Connection.DISCONNECTED && rt.error() != null) ? rt.error() : "";
            syncText(errorView, err);
            errorView.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }
}
