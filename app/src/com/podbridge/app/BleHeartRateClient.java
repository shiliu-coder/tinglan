package com.podbridge.app;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import com.podbridge.app.core.BleHeartRate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Standard Bluetooth SIG Heart Rate Profile client (service 0x180D,
 * measurement 0x2A37) for Powerbeats Pro 2's "Powerbeats HR" broadcast.
 * Scans for a Beats-named peripheral advertising 0x180D, subscribes to
 * notifications and forwards decoded samples.
 */
final class BleHeartRateClient {
    interface Listener {
        void onConnected();

        void onSample(BleHeartRate.Sample sample);

        void onClosed(String reason);
    }

    private static final String TAG = "PodBridge";
    private static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    private static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final long SCAN_TIMEOUT_MS = 15000;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.Set<String> rejected = new java.util.HashSet<>();
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private volatile BluetoothGatt gatt;
    private Listener listener;
    private volatile boolean running;
    private volatile long sessionId;
    private volatile String preferredAddress;
    private volatile boolean allowGeneric;
    private volatile String notFoundMessage;
    private volatile String lastRejection;

    static final class Candidate {
        final String name;
        final String address;
        final int rssi;

        Candidate(String name, String address, int rssi) {
            this.name = name;
            this.address = address;
            this.rssi = rssi;
        }

        public String displayName() { return name; }
        public String address() { return address; }
        public int rssi() { return rssi; }
    }

    interface ScanListener {
        void onFinished(List<Candidate> candidates);
        void onError(String message);
    }

    BleHeartRateClient(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    void start(final Listener l) {
        start(l, null, false, null);
    }

    /**
     * @param preferredAddress optional explicit device address; when set only that
     *                         peripheral is accepted (generic BLE HR sensor selection)
     * @param allowGeneric     accept any peripheral advertising standard Heart Rate
     *                         Service 0x180D in addition to Beats/Powerbeats names
     * @param notFoundMessage  custom timeout message, or null for the Powerbeats hint
     */
    void start(final Listener l, String preferredAddress, boolean allowGeneric, String notFoundMessage) {
        running = false;
        this.preferredAddress = preferredAddress == null || preferredAddress.isEmpty() ? null : preferredAddress;
        this.allowGeneric = allowGeneric;
        this.notFoundMessage = notFoundMessage;
        main.post(() -> {
            stopInternal(true);
            rejected.clear();
            lastRejection = null;
            BleHeartRateClient.this.listener = l;
            running = true;
            final long id = ++sessionId;
            main.postDelayed(() -> {
                if (id == sessionId && running && BleHeartRateClient.this.listener != null) {
                    Listener cur = BleHeartRateClient.this.listener;
                    stopInternal(false);
                    if (cur != null) {
                        try {
                            String msg = notFoundMessage;
                            if (msg == null || msg.isEmpty()) {
                                msg = "未发现 Powerbeats HR 广播：请佩戴双耳并在 Beats / 耳机上开启心率共享（双击并长按 b 键直到提示音）";
                            }
                            String rejection = lastRejection;
                            if (rejection != null && !rejection.isEmpty()) {
                                msg = rejection + "；" + msg;
                            }
                            cur.onClosed(msg);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, SCAN_TIMEOUT_MS);
            startScan(id);
        });
    }

    void stop() {
        running = false;
        sessionId++;
        main.post(() -> stopInternal(false));
    }

    @SuppressLint("MissingPermission")
    private void startScan(final long id) {
        if (!running || id != sessionId) return;
        try {
            BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                failAndClose(id, "蓝牙未开启");
                return;
            }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                failAndClose(id, "BLE 扫描器不可用");
                return;
            }
            // Unfiltered low-latency scan: some HR broadcasts omit the 0x180D UUID from the
            // advertisement and only expose it after connecting, so match by name in the callback.
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .setReportDelay(0)
                    .build();
            ScanCallback cb = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    if (!running || id != sessionId || result == null || result.getDevice() == null) return;
                    BluetoothDevice d = result.getDevice();
                    String name = null;
                    try {
                        if (result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
                        if (name == null) name = d.getName();
                    } catch (Throwable ignored) {
                    }
                    String addr;
                    try {
                        addr = d.getAddress();
                    } catch (Throwable t) {
                        return;
                    }
                    if (addr == null || rejected.contains(addr)) return;
                    boolean match;
                    String want = preferredAddress;
                    if (want != null) {
                        match = want.equalsIgnoreCase(addr);
                    } else {
                        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
                        match = lower.contains("powerbeats") || lower.contains("beats")
                                || (allowGeneric && advertisesHrService(result));
                    }
                    if (!match) return;
                    stopScanOnly();
                    connectGatt(d, id);
                }

                @Override
                public void onScanFailed(int errorCode) {
                    failAndClose(id, "BLE 扫描失败（错误 " + errorCode + "）");
                }
            };
            scanCallback = cb;
            scanner.startScan(null, settings, cb);
        } catch (Throwable t) {
            failAndClose(id, "BLE 扫描启动失败：" + t.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    private void connectGatt(BluetoothDevice device, final long id) {
        if (!running || id != sessionId) return;
        try {
            BluetoothGattCallback cb = new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                    BluetoothGatt current = gatt;
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        // connectGatt() may not have stored the handle yet when the first callback lands.
                        if (current != null && current != g) {
                            closeGattQuietly(g);
                            return;
                        }
                        if (gatt == null) gatt = g;
                        try {
                            g.discoverServices();
                        } catch (Throwable t) {
                            failAndClose(id, "服务发现调用失败：" + t.getMessage());
                        }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        // Ignore the teardown callback of a GATT we already rejected/closed (e.g. the
                        // audio-mode Beats interface without 0x180D) so it cannot abort the rescan.
                        if (current != g) {
                            closeGattQuietly(g);
                            return;
                        }
                        if (running && id == sessionId) {
                            failAndClose(id, "Powerbeats HR BLE 连接已断开");
                        } else {
                            closeGattQuietly(g);
                        }
                    }
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt g, int status) {
                    if (gatt != g) return;
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        failAndClose(id, "BLE 服务发现失败（状态 " + status + "）");
                        return;
                    }
                    BluetoothGattService svc = g.getService(HR_SERVICE);
                    BluetoothGattCharacteristic ch = svc == null ? null : svc.getCharacteristic(HR_MEASUREMENT);
                    if (ch == null) {
                        // Audio-mode Beats BLE interface has no heart-rate service; ignore it and keep scanning for "Powerbeats HR".
                        lastRejection = "设备未提供标准心率服务 0x180D/0x2A37";
                        String addr = null;
                        try {
                            addr = g.getDevice() == null ? null : g.getDevice().getAddress();
                        } catch (Throwable ignored) {
                        }
                        final String rejectedAddr = addr;
                        try {
                            if (gatt == g) gatt = null;
                            closeGattQuietly(g);
                        } catch (Throwable ignored) {
                        }
                        main.post(() -> {
                            if (rejectedAddr != null) rejected.add(rejectedAddr);
                            if (running && id == sessionId) startScan(id);
                        });
                        return;
                    }
                    try {
                        if (!g.setCharacteristicNotification(ch, true)) {
                            failAndClose(id, "无法开启心率通知");
                            return;
                        }
                        BluetoothGattDescriptor d = ch.getDescriptor(CCCD);
                        if (d == null) {
                            failAndClose(id, "心率特征缺少通知描述符");
                            return;
                        }
                        d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        if (!g.writeDescriptor(d)) {
                            failAndClose(id, "写入心率通知描述符失败");
                        }
                    } catch (Throwable t) {
                        failAndClose(id, "开启心率通知异常：" + t.getMessage());
                    }
                }

                @Override
                public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
                    if (gatt != g) return;
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        failAndClose(id, "心率通知订阅被拒绝（状态 " + status + "）");
                        return;
                    }
                    if (running && id == sessionId) {
                        Listener l = listener;
                        if (l != null) {
                            try {
                                l.onConnected();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }

                @Override
                public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
                    if (gatt != g) return;
                    handleValue(ch == null ? null : ch.getValue());
                }

                @Override
                public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
                    if (gatt != g) return;
                    handleValue(value);
                }

                private void handleValue(byte[] value) {
                    if (!running || id != sessionId) return;
                    BleHeartRate.Sample sample = BleHeartRate.parse(value, System.currentTimeMillis());
                    if (sample == null) return;
                    Listener l = listener;
                    if (l != null) {
                        try {
                            l.onSample(sample);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            };
            BluetoothGatt g = device.connectGatt(app, false, cb, BluetoothDevice.TRANSPORT_LE);
            if (g == null) {
                failAndClose(id, "BLE 连接失败（connectGatt 返回空）");
            } else if (gatt == null) {
                gatt = g;
            }
        } catch (Throwable t) {
            failAndClose(id, "BLE 连接失败：" + t.getMessage());
        }
    }

    private void failAndClose(final long id, final String reason) {
        if (id != sessionId) return;
        final Listener l = listener;
        main.post(() -> {
            if (id != sessionId) return;
            stopInternal(false);
            if (l != null) {
                try {
                    l.onClosed(reason);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void stopInternal() {
        stopInternal(true);
    }

    private void stopInternal(boolean cancelSession) {
        running = false;
        if (cancelSession) sessionId++;
        stopScanOnly();
        BluetoothGatt g = gatt;
        gatt = null;
        closeGattQuietly(g);
    }

    @SuppressLint("MissingPermission")
    private void stopScanOnly() {
        ScanCallback cb = scanCallback;
        scanCallback = null;
        BluetoothLeScanner sc = scanner;
        scanner = null;
        if (sc != null && cb != null) {
            try {
                sc.stopScan(cb);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean advertisesHrService(ScanResult result) {
        try {
            ScanRecord rec = result == null ? null : result.getScanRecord();
            List<ParcelUuid> uuids = rec == null ? null : rec.getServiceUuids();
            if (uuids == null) return false;
            for (ParcelUuid u : uuids) {
                if (u != null && HR_SERVICE.equals(u.getUuid())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * One-shot candidate scan for the device picker: collects peripherals that
     * advertise standard Heart Rate Service 0x180D or have Beats/Powerbeats names.
     */
    @SuppressLint("MissingPermission")
    static void scanCandidates(final Context ctx, final long durationMs, final ScanListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        final Context appCtx = ctx.getApplicationContext();
        main.post(() -> {
            BluetoothLeScanner sc = null;
            try {
                BluetoothManager bm = (BluetoothManager) appCtx.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
                if (adapter == null || !adapter.isEnabled()) {
                    listener.onError("蓝牙未开启");
                    return;
                }
                sc = adapter.getBluetoothLeScanner();
            } catch (Throwable t) {
                listener.onError("BLE 扫描启动失败：" + t.getMessage());
                return;
            }
            if (sc == null) {
                listener.onError("BLE 扫描器不可用");
                return;
            }
            final BluetoothLeScanner fsc = sc;
            final Map<String, Candidate> found = new LinkedHashMap<>();
            final boolean[] finished = {false};
            final ScanCallback cb = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    if (finished[0] || result == null || result.getDevice() == null) return;
                    BluetoothDevice d = result.getDevice();
                    String addr, name = null;
                    try {
                        addr = d.getAddress();
                        if (result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
                        if (name == null) name = d.getName();
                    } catch (Throwable t) {
                        return;
                    }
                    if (addr == null || addr.isEmpty() || found.containsKey(addr)) return;
                    String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
                    boolean beats = lower.contains("powerbeats") || lower.contains("beats");
                    if (!beats && !advertisesHrService(result)) return;
                    found.put(addr, new Candidate(name == null || name.isEmpty() ? addr : name, addr, result.getRssi()));
                }

                @Override
                public void onScanFailed(int errorCode) {
                    if (finished[0]) return;
                    finished[0] = true;
                    try {
                        fsc.stopScan(this);
                    } catch (Throwable ignored) {
                    }
                    listener.onError("BLE 扫描失败（错误 " + errorCode + "）");
                }
            };
            try {
                ScanSettings settings = new ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                        .setReportDelay(0)
                        .build();
                fsc.startScan(null, settings, cb);
            } catch (Throwable t) {
                if (!finished[0]) {
                    finished[0] = true;
                    listener.onError("BLE 扫描启动失败：" + t.getMessage());
                }
                return;
            }
            main.postDelayed(() -> {
                if (finished[0]) return;
                finished[0] = true;
                try {
                    fsc.stopScan(cb);
                } catch (Throwable ignored) {
                }
                List<Candidate> list = new ArrayList<>(found.values());
                Collections.sort(list, (a, b) -> {
                    boolean ab = a.name.toLowerCase(java.util.Locale.ROOT).contains("beats");
                    boolean bb = b.name.toLowerCase(java.util.Locale.ROOT).contains("beats");
                    if (ab != bb) return ab ? -1 : 1;
                    if (a.rssi != b.rssi) return b.rssi - a.rssi;
                    return a.name.compareToIgnoreCase(b.name);
                });
                listener.onFinished(list);
            }, Math.max(1000, durationMs));
        });
    }

    private static void closeGattQuietly(BluetoothGatt g) {
        if (g == null) return;
        try {
            g.disconnect();
        } catch (Throwable ignored) {
        }
        try {
            g.close();
        } catch (Throwable ignored) {
        }
    }
}
