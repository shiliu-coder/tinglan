package com.podbridge.app.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.CheckupCard;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.core.FastPair;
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
        final boolean fromLe;
        /** Fast Pair 0xFE2C broadcast battery label, sticky once seen, "" when absent. */
        final String fastPair;

        FoundDevice(BluetoothDevice device, String name, String address, int rssi, boolean airpods, boolean xiaomi,
                    boolean fromLe, String fastPair) {
            this.device = device;
            this.name = name;
            this.address = address;
            this.rssi = rssi;
            this.airpods = airpods;
            this.xiaomi = xiaomi;
            this.brand = Brands.detect(name);
            this.thirdParty = Brands.isThirdParty(brand);
            this.fromLe = fromLe;
            this.fastPair = fastPair == null ? "" : fastPair;
        }
    }

    private boolean showAllDevices;
    private boolean envExpanded;
    private final Map<String, Boolean> foldState = new LinkedHashMap<>();
    private Ui.Row permRow;
    private Ui.Row readinessRow;
    private View bluetoothRow;
    private View scanCard;
    private boolean scanOnNextShow;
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
    private BluetoothLeScanner leScanner;
    private ScanCallback leCallback;
    private boolean leScanning;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable scanTimeout = new Runnable() {
        @Override
        public void run() {
            try {
                if (!scanning) return;
                stopScanInternal(adapter());
                stopLeScanInternal();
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

    /**
     * Ask the page to start a scan (and scroll to the scan card) the next time it binds.
     * Used by the semantic route {@code devices/scan} and the onboarding scan button.
     */
    public void requestScanOnNextShow() {
        scanOnNextShow = true;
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
            stopLeScanInternal();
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
            name = cleanName(name);
            if (name.isEmpty()) {
                try { name = cleanName(intent.getStringExtra(BluetoothDevice.EXTRA_NAME)); } catch (Throwable ignored) {
                }
            }
            if (name.isEmpty()) {
                try { name = cleanName(d.getAlias()); } catch (Throwable ignored) {
                }
            }
            if (name.isEmpty()) name = "未知设备";
            int rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
            recordFound(d, name, addr, rssi, false, null);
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
                stopLeScanInternal();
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

    private void stopLeScanInternal() {
        BluetoothLeScanner sc = leScanner;
        ScanCallback cb = leCallback;
        leScanner = null;
        leCallback = null;
        leScanning = false;
        if (sc != null && cb != null) {
            try {
                sc.stopScan(cb);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String cleanName(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty() || "未知设备".equals(t) || "null".equalsIgnoreCase(t)) return "";
        return t;
    }

    private void recordFound(BluetoothDevice d, String rawName, String addr, int rssi, boolean fromLe,
                             String fastPair) {
        if (addr == null || addr.isEmpty()) return;
        String name = cleanName(rawName);
        FoundDevice prev = found.get(addr);
        if (name.isEmpty() && prev != null) name = prev.name;
        if (name.isEmpty()) name = "未知设备";
        boolean xiaomi = com.podbridge.app.core.XiaomiProtocol.isXiaomiName(name)
                || (prev != null && prev.xiaomi);
        Brands.Brand brand = Brands.detect(name);
        boolean thirdParty = Brands.isThirdParty(brand) || (prev != null && prev.thirdParty);
        // Fast Pair labels are sticky: a classic-discovery hit keeps the last LE-seen label.
        String fp = fastPair != null ? fastPair : (prev != null ? prev.fastPair : "");
        if (prev != null && prev.rssi == rssi && prev.name.equals(name) && prev.fromLe == fromLe
                && prev.fastPair.equals(fp)) return;
        FoundDevice fd = new FoundDevice(d, name, addr, rssi, PodRuntime.isAirpods(name), xiaomi, fromLe, fp);
        found.put(addr, fd);
        rt.rememberScanHint(addr, name, xiaomi, thirdParty, brand, d);
        pairRevision++;
        refresh();
    }

    /** Parse a Fast Pair 0xFE2C service-data payload (UUID bytes removed); null when none/malformed. */
    private static String fastPairLabel(byte[] serviceData) {
        try {
            FastPair.Battery b = FastPair.parse(serviceData);
            if (b == null) return null;
            String label = FastPair.describe(b);
            return label.isEmpty() ? null : label;
        } catch (Throwable t) {
            return null;
        }
    }

    private void startLeScan(BluetoothAdapter a) {
        stopLeScanInternal();
        try {
            final BluetoothLeScanner sc = a.getBluetoothLeScanner();
            if (sc == null) return;
            final ScanCallback cb = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    if (result == null || result.getDevice() == null) return;
                    final BluetoothDevice d = result.getDevice();
                    final String addr;
                    String name = null;
                    try {
                        addr = d.getAddress();
                    } catch (Throwable t) {
                        return;
                    }
                    String fastPair = null;
                    try {
                        if (result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
                        byte[] fpData = result.getScanRecord() == null ? null
                                : result.getScanRecord().getServiceData(
                                        android.os.ParcelUuid.fromString("0000fe2c-0000-1000-8000-00805f9b34fb"));
                        String label = fastPairLabel(fpData);
                        if (label != null) {
                            fastPair = label;
                            rt.rememberFastPair(addr, fpData);
                        }
                    } catch (Throwable ignored) {
                    }
                    final String fp = fastPair;
                    if (cleanName(name).isEmpty()) {
                        try { name = d.getName(); } catch (Throwable ignored) {
                        }
                    }
                    if (cleanName(name).isEmpty()) {
                        try { name = d.getAlias(); } catch (Throwable ignored) {
                        }
                    }
                    final String finalName = name;
                    final int rssi = result.getRssi();
                    main.post(() -> {
                        if (!scanning) return;
                        recordFound(d, finalName, addr, rssi, true, fp);
                    });
                }

                @Override
                public void onScanFailed(int errorCode) {
                    // Classic discovery can still find dual-mode earbuds; keep scanning state.
                }
            };
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build();
            leScanner = sc;
            leCallback = cb;
            leScanning = true;
            sc.startScan(null, settings, cb);
        } catch (Throwable t) {
            stopLeScanInternal();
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
        stopLeScanInternal();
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
                startLeScan(a);
            }
        } catch (Throwable t) {
            scanning = false;
            pairingError = "扫描失败：" + t;
            stopLeScanInternal();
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
            rt.rememberScanHint(fd.address, fd.name, fd.xiaomi, fd.thirdParty, fd.brand, fd.device);
            int bond = fd.device.getBondState();
            if (bond == BluetoothDevice.BOND_BONDED) {
                stopScanInternal(adapter());
                stopLeScanInternal();
                scanning = false;
                pairRevision++;
                rt.connectWithHint(fd.address, fd.name, fd.xiaomi, fd.thirdParty, fd.brand, fd.device);
                host.switchTab(1);
                return;
            }
            if (bond == BluetoothDevice.BOND_BONDING) return;
            ensureReceiver();
            stopScanInternal(adapter());
            stopLeScanInternal();
            scanning = false;
            boolean ok = fd.device.createBond();
            if (ok) {
                pairing = true;
                pairingAddress = fd.address;
                pairingName = fd.name;
                pairingError = null;
                main.removeCallbacks(pairingTimeout);
                main.postDelayed(pairingTimeout, 60000);
            } else if (fd.fromLe) {
                // BLE-only peripherals can be addressed directly via GATT even when the
                // system refuses a classic bond prompt; let the GATT fallback try.
                pairRevision++;
                rt.connectWithHint(fd.address, fd.name, fd.xiaomi, fd.thirdParty, fd.brand, fd.device);
                host.switchTab(1);
                return;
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
            stopLeScanInternal();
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
        return Readiness.isOk(ctx, Readiness.Item.BLUETOOTH_PERMISSION);
    }

    private void handleReadinessAction() {
        Readiness.Item first = Readiness.topPriority(ctx);
        if (first == null) {
            host.openRoute("settings/permissions");
            return;
        }
        switch (first) {
            case BLUETOOTH_PERMISSION:
                host.requestCorePermissions();
                break;
            case SYSTEM_BLUETOOTH:
                host.openPage("bluetooth", 0);
                break;
            default:
                host.openRoute("settings/permissions");
                break;
        }
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal()).append('|').append(permOk() ? 'p' : '-').append('|')
                .append(rt.isBluetoothEnabled() ? 'b' : '-').append('|').append(showAllDevices ? 'a' : '-')
                .append(envExpanded ? 'E' : '-');
        k.append('|').append(Readiness.fingerprint(ctx));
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
        readinessRow = null;
        bluetoothRow = null;
        scanCard = null;
        errorView = null;
        boolean ok = permOk();
        boolean bt = rt.isBluetoothEnabled();

        addLargeTitle("设备");
        addReadinessRow();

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
                bluetoothRow = row;
                if (pc.getChildCount() > 0) addSeparated(pc, row);
                else pc.addView(row);
            }
            if (connecting) {
                View row = Ui.item(ctx, "正在连接…", rt.address(), "取消", false, true, () -> rt.disconnect());
                if (pc.getChildCount() > 0) addSeparated(pc, row);
                else pc.addView(row);
            }
            errorView = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.danger), false);
            errorView.setLineSpacing(0f, 1.2f);
            errorView.setText(initialErr);
            errorView.setVisibility(initialErr.isEmpty() ? View.GONE : View.VISIBLE);
            LinearLayout.LayoutParams elp = Ui.matchWrap();
            elp.setMargins(0, Tokens.space(ctx, Tokens.SPACE_4), 0, Tokens.space(ctx, Tokens.SPACE_4));
            if (pc.getChildCount() > 0) pc.addView(errorView, elp);
            addCard("连接状态", pc);
        } else {
            LinearLayout line = Ui.row(ctx);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            Tokens.pad(line, Tokens.SPACE_16, Tokens.SPACE_4, Tokens.SPACE_16, Tokens.SPACE_8);
            View dot = new View(ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(ctx.getColor(R.color.green));
            gd.setShape(GradientDrawable.OVAL);
            dot.setBackground(gd);
            line.addView(dot, new LinearLayout.LayoutParams(
                    Tokens.space(ctx, Tokens.SPACE_8), Tokens.space(ctx, Tokens.SPACE_8)));
            TextView tv = Ui.text(ctx, "蓝牙已就绪，选择下方耳机连接或扫描新设备", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams tlp = Ui.wrap();
            tlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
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
        // Currently active device first; every other entry keeps its original order.
        String activeAddress = conn == PodRuntime.Connection.DISCONNECTED ? null : rt.address();
        List<PodRuntime.DeviceEntry> ordered = new ArrayList<>(shown);
        if (activeAddress != null) {
            for (int i = 1; i < ordered.size(); i++) {
                PodRuntime.DeviceEntry d = ordered.get(i);
                if (d.address != null && activeAddress.equalsIgnoreCase(d.address)) {
                    ordered.remove(i);
                    ordered.add(0, d);
                    break;
                }
            }
        }
        if (bt && ok) {
            LinearLayout pd = Ui.column(ctx);
            if (ordered.isEmpty()) {
                pd.addView(Ui.text(ctx, "还没有已配对的耳机。可以在下方直接扫描新设备，或先在系统蓝牙里配对。", Tokens.SP_13, ctx.getColor(R.color.sub), false));
                // pager-friendly empty cue
            } else {
                if (primary.isEmpty()) {
                    pd.addView(Ui.text(ctx, "没有名称匹配的耳机（可能被改过名），下面列出全部已配对设备供尝试。", Tokens.SP_13, ctx.getColor(R.color.sub), false));
                }
                boolean first = true;
                for (PodRuntime.DeviceEntry d : ordered) {
                    boolean connectingThis = conn == PodRuntime.Connection.CONNECTING
                            && activeAddress != null && activeAddress.equalsIgnoreCase(d.address);
                    boolean connectedThis = conn == PodRuntime.Connection.CONNECTED
                            && activeAddress != null && activeAddress.equalsIgnoreCase(d.address);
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
                        action = () -> rt.connectWithHint(d.address, d.name, d.xiaomi, d.thirdParty, d.brand, null);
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
            TextView wait = Ui.text(ctx, "等待配对" + waitName + "…请在系统弹窗点“配对”", Tokens.SP_13, Ui.accentColor(ctx), true);
            wait.setLineSpacing(0f, 1.2f);
            pc2.addView(wait);
        } else if (scanning) {
            LinearLayout scanRow = Ui.row(ctx);
            scanRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            scanRow.addView(Ui.text(ctx, "正在扫描附近设备…", Tokens.SP_13, Ui.accentColor(ctx), true), Ui.weight());
            TextView stop = Ui.button(ctx, "停止", false);
            Ui.clickable(stop, () -> {
                main.removeCallbacks(scanTimeout);
                stopScanInternal(adapter());
                stopLeScanInternal();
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
            TextView sub = Ui.text(ctx, "让耳机进入配对模式并靠近手机，点击扫描后选择设备。", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams hlp = Ui.matchWrap();
            hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            pc2.addView(sub, hlp);
        }
        if (pairingError != null && !pairingError.isEmpty()) {
            TextView perr = Ui.text(ctx, pairingError, Tokens.SP_13, ctx.getColor(R.color.danger), false);
            perr.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams plp = Ui.matchWrap();
            plp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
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
                TextView hint = Ui.text(ctx, "正在搜索，请保持耳机处于配对模式并靠近手机。", Tokens.SP_12, ctx.getColor(R.color.text3), false);
                LinearLayout.LayoutParams hlp = Ui.matchWrap();
                hlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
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
                        fd.fastPair.isEmpty() ? null : fd.fastPair,
                        bondState == BluetoothDevice.BOND_BONDED ? "已配对" : null);
                String label = isPairing ? "配对中…" : reserved ? "预留" : bondState == BluetoothDevice.BOND_BONDED ? "连接" : "配对";
                boolean enabled = !isPairing && !reserved;
                Runnable action = enabled ? () -> pairOrConnect(fd) : null;
                View row = deviceRow(badgeForName(fd.name, fd.brand, kind), fd.name, sub, label, true, enabled, false, action);
                if (!firstFound) pc2.addView(Ui.divider(ctx));
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                pc2.addView(row, rlp);
                firstFound = false;
            }
            TextView pairHint = Ui.text(ctx, "配对时系统会弹出一次确认框，点“配对”即可；成功后自动连接并进入控制页。", Tokens.SP_12, ctx.getColor(R.color.sub), false);
            pairHint.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams phlp = Ui.matchWrap();
            phlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            pc2.addView(pairHint, phlp);
        }
        addSeparated(pc2, Ui.item(ctx, "配对模式帮助", "AirPods / 小米 / OPPO / 华为 / vivo 如何进入配对模式", "查看", false, true, this::showPairingGuideDialog));
        scanCard = addCard("添加新耳机", pc2);
        buildEnvCard();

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
        ic.addView(Ui.text(ctx, note, Tokens.SP_12, ctx.getColor(R.color.sub), false));
        View refreshBtn = Ui.button(ctx, "刷新状态", false);
        Ui.clickable(refreshBtn, () -> {
            rt.onPermissionsChanged();
            refresh();
        });
        LinearLayout.LayoutParams rlp = Ui.wrap();
        rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
        ic.addView(refreshBtn, rlp);
        addCollapsibleCard("系统与协议", ic, "sys", false, foldState);
    }

    private void buildEnvCard() {
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card, Tokens.RADIUS_CARD);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_12, Tokens.SPACE_16, Tokens.SPACE_12);
        LinearLayout head = Ui.row(ctx);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout texts = Ui.column(ctx);
        texts.addView(Ui.text(ctx, "本机连接环境", Tokens.SP_15, ctx.getColor(R.color.text), false));
        String summary = safe(Build.MANUFACTURER) + " " + safe(Build.MODEL) + " · Android "
                + safe(Build.VERSION.RELEASE) + " (API " + Build.VERSION.SDK_INT + ")";
        TextView sub = Ui.text(ctx, summary, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(sub, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
        head.addView(texts, Ui.weight());
        TextView toggle = Ui.text(ctx, envExpanded ? "收起 ▴" : "展开 ▾", Tokens.SP_12,
                Ui.accentColor(ctx), true);
        Ui.clickable(toggle, () -> {
            envExpanded = !envExpanded;
            refresh();
        });
        LinearLayout.LayoutParams tlp = Ui.wrap();
        tlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
        head.addView(toggle, tlp);
        Ui.clickable(head, () -> {
            envExpanded = !envExpanded;
            refresh();
        });
        head.setContentDescription("本机连接环境，" + (envExpanded ? "已展开" : "已折叠"));
        card.addView(head);
        if (envExpanded) {
            addEnvLine(card, "原始 Build",
                    safe(Build.MANUFACTURER) + " / " + safe(Build.MODEL) + "\nAndroid "
                            + safe(Build.VERSION.RELEASE) + " (API " + Build.VERSION.SDK_INT + ")\n构建号 "
                            + truncate(Build.VERSION.INCREMENTAL, 32));
            addEnvLine(card, "连接通道",
                    "AirPods / Beats：AACP 经典 L2CAP（PSM 0x1001，需系统允许）\n"
                            + "小米 / Redmi：RCSP RFCOMM（GATT 回退）\n"
                            + "OPPO / 华为 / vivo：系统音频 + 标准 BLE 0x180F/0x180A\n"
                            + "原生接入判定：unknown（无公开 API；以真机验证为准）");
            List<String> missing = Readiness.pendingLabels(ctx);
            String readyText = missing.isEmpty() ? Readiness.summary(ctx)
                    : Readiness.summary(ctx) + "\n缺项：" + join("、", missing.toArray(new String[0]));
            LinearLayout readyBlock = Ui.column(ctx);
            TextView ready = Ui.text(ctx, readyText, Tokens.SP_13, ctx.getColor(R.color.sub), false);
            ready.setLineSpacing(0f, 1.25f);
            readyBlock.addView(ready);
            if (!missing.isEmpty()) {
                TextView go = Ui.button(ctx, "去处理：1 步跳转", false);
                Ui.clickable(go, this::handleReadinessAction);
                LinearLayout.LayoutParams glp = Ui.wrap();
                glp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                readyBlock.addView(go, glp);
            }
            addEnvBlock(card, "就绪（不含电话权限）", readyBlock);
            LinearLayout concl = Ui.column(ctx);
            TextView c = Ui.text(ctx,
                    "仅按原始 Build 与当前配置展示，不推断 ROM 版本；系统宣称支持 ≠ L2CAP/降噪可用；判定为启发式，可手动覆盖。待验证能力请以真机验证为准。",
                    Tokens.SP_12, ctx.getColor(R.color.text3), false);
            c.setLineSpacing(0f, 1.25f);
            concl.addView(c);
            LinearLayout actions = Ui.column(ctx);
            TextView matrixBtn = Ui.button(ctx, "查看能力矩阵", false);
            Ui.clickable(matrixBtn, this::showMatrixDialog);
            actions.addView(matrixBtn, Ui.wrap());
            TextView cardBtn = Ui.button(ctx, "生成验机卡", false);
            Ui.clickable(cardBtn, this::showCheckupCardDialog);
            LinearLayout.LayoutParams clp = Ui.wrap();
            clp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            actions.addView(cardBtn, clp);
            if (rt.connection() == PodRuntime.Connection.CONNECTED) {
                TextView manual = Ui.button(ctx, "记一次连接成功", false);
                Ui.clickable(manual, () -> {
                    rt.recordManualConnectSuccess();
                    host.toast("已记录一次连接成功");
                });
                LinearLayout.LayoutParams mlp = Ui.wrap();
                mlp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
                actions.addView(manual, mlp);
            }
            LinearLayout.LayoutParams alp = Ui.matchWrap();
            alp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            concl.addView(actions, alp);
            addEnvBlock(card, "结论", concl);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_8),
                Tokens.space(ctx, Tokens.SPACE_16), Tokens.space(ctx, Tokens.SPACE_4));
        container.addView(card, lp);
    }

    private void addEnvLine(LinearLayout card, String label, String value) {
        LinearLayout block = Ui.column(ctx);
        block.addView(Ui.text(ctx, label, Tokens.SP_13, ctx.getColor(R.color.text), true));
        TextView v = Ui.text(ctx, value, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        v.setLineSpacing(0f, 1.25f);
        block.addView(v, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
        addEnvBlock(card, null, block);
    }

    private void addEnvBlock(LinearLayout card, String label, View block) {
        View content = block;
        if (label != null) {
            LinearLayout wrap = Ui.column(ctx);
            wrap.addView(Ui.text(ctx, label, Tokens.SP_13, ctx.getColor(R.color.text), true));
            wrap.addView(block, topGap(Tokens.space(ctx, Tokens.SPACE_4)));
            content = wrap;
        }
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
        card.addView(content, lp);
    }

    private LinearLayout.LayoutParams topGap(int px) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = px;
        return lp;
    }

    private static String safe(String s) {
        return s == null || s.trim().isEmpty() ? "未知" : s.trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "未知";
        String t = s.trim();
        if (t.isEmpty()) return "未知";
        return t.length() <= max ? t : t.substring(0, Math.max(1, max - 1)) + "…";
    }

    private void showMatrixDialog() {
        LinearLayout col = Ui.column(ctx);
        Tokens.pad(col, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4, Tokens.SPACE_4);
        TextView intro = Ui.text(ctx,
                "能力矩阵是唯一事实源：真机验证 / 模拟器 / 待验证 / 未知 / 不支持 / 只读。未知与不支持不出可写控件和数字读数；固件支持版本对照与（小米）MD5 校验后的实验性更新。",
                Tokens.SP_12, ctx.getColor(R.color.sub), false);
        intro.setLineSpacing(0f, 1.25f);
        col.addView(intro);
        for (CapabilityMatrix.Family fam : CapabilityMatrix.Family.values()) {
            TextView fh = Ui.text(ctx, fam.label, Tokens.SP_15, ctx.getColor(R.color.text), true);
            LinearLayout.LayoutParams fhp = Ui.matchWrap();
            fhp.topMargin = Tokens.space(ctx, Tokens.SPACE_16);
            col.addView(fh, fhp);
            for (CapabilityMatrix.Capability cap : CapabilityMatrix.Capability.values()) {
                CapabilityMatrix.Cell cell = CapabilityMatrix.cell(fam, cap);
                LinearLayout row = Ui.row(ctx);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rlp = Ui.matchWrap();
                rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
                TextView name = Ui.text(ctx, cap.label, Tokens.SP_13, ctx.getColor(R.color.text), false);
                row.addView(name, Ui.weight());
                row.addView(StatusBadge.of(ctx, cell.status));
                col.addView(row, rlp);
                TextView note = Ui.text(ctx, cell.note, Tokens.SP_12, ctx.getColor(R.color.text3), false);
                note.setLineSpacing(0f, 1.15f);
                col.addView(note, Ui.matchWrap());
            }
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        int pad = Tokens.space(ctx, Tokens.SPACE_16);
        sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, 0);
        sv.addView(col, Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("听澜能力矩阵")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
    }

    private String checkupCardText() {
        String earphone = rt.connection() == PodRuntime.Connection.CONNECTED ? currentDeviceName() : "未连接";
        String channel;
        if (rt.connection() != PodRuntime.Connection.CONNECTED) channel = "未连接";
        else if (rt.thirdPartyMode()) channel = "标准 BLE + 系统音频";
        else if (rt.xiaomiMode()) channel = "RCSP RFCOMM";
        else channel = "AACP 经典 L2CAP PSM 0x1001";
        boolean readout = CapabilityMatrix.readout(rt.family(), CapabilityMatrix.Capability.BATTERY);
        String readback = readout ? (rt.batteryStamp().known() ? "电量已读回" : "电量未读回") : "未确认";
        return CheckupCard.build(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                Build.VERSION.INCREMENTAL, appVersion(), System.currentTimeMillis(), earphone, channel,
                rt.connectRingSuccesses(), rt.connectRingTotal(), readback, Readiness.summary(ctx));
    }

    private String currentDeviceName() {
        try {
            if (rt.thirdPartyMode()) return rt.thirdParty().displayName();
            if (rt.xiaomiMode()) return rt.xiaomi().displayName();
            return rt.state().name();
        } catch (Throwable t) {
            return "耳机";
        }
    }

    private void showCheckupCardDialog() {
        final String cardText = checkupCardText();
        TextView tv = Ui.text(ctx, cardText, Tokens.SP_13, ctx.getColor(R.color.text), false);
        tv.setLineSpacing(0f, 1.3f);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(ctx);
        int pad = Tokens.space(ctx, Tokens.SPACE_16);
        sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, 0);
        sv.addView(tv);
        AlertDialog.Builder b = new AlertDialog.Builder(ctx)
                .setTitle("验机卡预览")
                .setView(sv)
                .setPositiveButton("复制", (d, w) -> {
                    try {
                        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TingLan", cardText));
                        host.toast("验机卡已复制（不含地址/序列号/密钥）");
                    } catch (Throwable t) {
                        host.toast("复制失败");
                    }
                })
                .setNeutralButton("分享", (d, w) -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        i.putExtra(Intent.EXTRA_TEXT, cardText);
                        ctx.startActivity(Intent.createChooser(i, "分享验机卡"));
                    } catch (Throwable t) {
                        host.toast("无法分享");
                    }
                })
                .setNegativeButton("关闭", null);
        AlertDialog dialog = b.create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
        } catch (Throwable ignored) {
        }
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
        Tokens.pad(r, Tokens.SPACE_0, Tokens.SPACE_8, Tokens.SPACE_0, Tokens.SPACE_8);
        r.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        TextView badge = Ui.text(ctx, badgeText, Tokens.SP_15, connected ? Ui.onAccentColor(ctx) : Ui.accentColor(ctx), true);
        badge.setGravity(android.view.Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(connected ? Ui.accentColor(ctx) : Ui.accentSoftColor(ctx));
        bg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_12));
        badge.setBackground(bg);
        r.addView(badge, new LinearLayout.LayoutParams(
                Ui.dp(ctx, Tokens.HEIGHT_CHIP), Ui.dp(ctx, Tokens.HEIGHT_CHIP)));
        LinearLayout text = Ui.column(ctx);
        TextView titleView = Ui.text(ctx, title, Tokens.SP_15, ctx.getColor(R.color.text), connected);
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(titleView);
        TextView s = Ui.text(ctx, sub, Tokens.SP_12, ctx.getColor(R.color.sub), false);
        s.setLineSpacing(0f, 1.15f);
        s.setMaxLines(2);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(s);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
        r.addView(text, tlp);
        TextView btn = Ui.button(ctx, btnLabel, primary);
        Tokens.pad(btn, Tokens.SPACE_12, Tokens.SPACE_8, Tokens.SPACE_12, Tokens.SPACE_8);
        btn.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.SP_13);
        if (!enabled) {
            btn.setEnabled(false);
            btn.setAlpha(0.42f);
        } else if (action != null) {
            Ui.clickable(btn, action);
        }
        LinearLayout.LayoutParams lp = Ui.wrap();
        lp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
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
        TextView tv = Ui.text(ctx, body, Tokens.SP_13, ctx.getColor(R.color.text), false);
        tv.setLineSpacing(0f, 1.25f);
        ScrollView sv = new ScrollView(ctx);
        int pad = Tokens.space(ctx, Tokens.SPACE_16);
        sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, 0);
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
            return v == null ? "2.6.0" : v;
        } catch (Throwable e) {
            return "2.6.0";
        }
    }

    // ---- readiness checkup row ---------------------------------------------
    private void addReadinessRow() {
        boolean ready = Readiness.isReady(ctx);
        readinessRow = Ui.itemRow(ctx, "连接体检", Readiness.summary(ctx), ready ? "已就绪" : "去处理", false, null);
        Tokens.pad(readinessRow.view, Tokens.SPACE_16, Tokens.SPACE_4, Tokens.SPACE_16, Tokens.SPACE_4);
        if (readinessRow.button != null) {
            readinessRow.button.setEnabled(!ready);
            readinessRow.button.setAlpha(ready ? 0.4f : 1f);
            if (!ready) Ui.clickable(readinessRow.button, this::handleReadinessAction);
        }
        Ui.clickable(readinessRow.view, this::handleReadinessAction);
        container.addView(readinessRow.view, Ui.matchWrap());
    }

    private void scrollToScanCard() {
        try {
            final View target = scanCard;
            if (target == null) return;
            final android.view.ViewTreeObserver vto = scroll.getViewTreeObserver();
            vto.addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    try {
                        vto.removeOnGlobalLayoutListener(this);
                        View current = scanCard;
                        if (current == null) current = target;
                        int y = Math.max(0, current.getTop() - Ui.dp(ctx, Tokens.HEIGHT_TOP_BAR));
                        scroll.scrollTo(0, y);
                    } catch (Throwable ignored) {
                    }
                }
            });
            scroll.post(() -> {
                try {
                    View current = scanCard;
                    if (current != null && current.getTop() > 0) {
                        scroll.scrollTo(0, Math.max(0, current.getTop() - Ui.dp(ctx, Tokens.HEIGHT_TOP_BAR)));
                    }
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void highlightScanBlocker() {
        try {
            scroll.post(() -> {
                try {
                    scroll.scrollTo(0, 0);
                } catch (Throwable ignored) {
                }
            });
            if (permRow != null && permRow.button != null) pulse(permRow.button);
            else if (bluetoothRow != null) pulse(bluetoothRow);
        } catch (Throwable ignored) {
        }
    }

    private void pulse(View v) {
        try {
            v.animate().cancel();
            v.setScaleX(1f);
            v.setScaleY(1f);
            int duration = Motion.duration(ctx, Motion.DUR_QUICK);
            if (duration == Motion.DUR_NONE) return;
            v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(duration)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(duration).start())
                    .start();
        } catch (Throwable ignored) {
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
        if (readinessRow != null) {
            boolean ready = Readiness.isReady(ctx);
            syncText(readinessRow.sub, Readiness.summary(ctx));
            if (readinessRow.button != null) {
                Ui.styleButton(ctx, readinessRow.button, ready ? "已就绪" : "去处理", false);
                readinessRow.button.setEnabled(!ready);
                readinessRow.button.setAlpha(ready ? 0.4f : 1f);
            }
        }
        if (errorView != null) {
            String err = (conn == PodRuntime.Connection.DISCONNECTED && rt.error() != null) ? rt.error() : "";
            syncText(errorView, err);
            errorView.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (scanOnNextShow) {
            scanOnNextShow = false;
            scroll.post(() -> {
                try {
                    if (permOk() && rt.isBluetoothEnabled()) {
                        startScan();
                        scroll.post(this::scrollToScanCard);
                    } else {
                        highlightScanBlocker();
                    }
                } catch (Throwable t) {
                    android.util.Log.w("TingLan", "scanOnNextShow: " + t);
                }
            });
        }
    }
}
