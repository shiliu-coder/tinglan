package com.podbridge.app;

import com.podbridge.app.core.ThirdPartyInfo;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;

/**
 * Standard BLE GATT reader for OPPO / HUAWEI / vivo and other third-party
 * earbuds: Battery Service 0x180F (0x2A19) and Device Information 0x180A
 * (manufacturer 0x2A29, model 0x2A24, firmware 0x2A26, serial 0x2A25).
 * Vendor-proprietary ANC/EQ channels are intentionally not guessed.
 */
final class ThirdPartyClient {
    interface Listener {
        void onBattery(int percent);

        /** Optional 0x2BED Battery Level Status readback (charging state). */
        void onBatteryStatus(int level, boolean charging, boolean discharging, boolean unavailable);

        void onInfo(String manufacturer, String model, String firmware, String serial);

        void onExtendedInfo(String softwareRevision, String systemId, String pnpId);

        void onGattState(boolean connected);

        void onUnavailable(String reason);

        void onClosed(String reason);
    }

    private static final String TAG = "TingLan";
    private static final UUID SVC_BATTERY = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_BATTERY = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_BATTERY_STATUS = UUID.fromString("00002bed-0000-1000-8000-00805f9b34fb");
    private static final UUID SVC_DEVICE_INFO = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_MANUFACTURER = UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_MODEL = UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_FIRMWARE = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_SERIAL = UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_SOFTWARE = UUID.fromString("00002a28-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_SYSTEM_ID = UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb");
    private static final UUID CH_PNP_ID = UUID.fromString("00002a50-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final long SETUP_TIMEOUT_MS = 12000;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<BluetoothGattCharacteristic> reads = new ArrayDeque<>();
    private volatile BluetoothGatt gatt;
    private Listener listener;
    private volatile boolean closed = true;
    private volatile long openId;
    private volatile boolean gattConnected;
    private boolean descriptorDone;
    private volatile boolean reading;
    private BluetoothGattCharacteristic batteryChar;
    private BluetoothGattCharacteristic batteryStatusChar;
    private String manufacturer = "", model = "", firmware = "", serial = "";
    private String softwareRevision = "", systemId = "", pnpId = "";
    private int battery = -1;
    private Runnable timeout;

    ThirdPartyClient(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    boolean isConnected() {
        return gattConnected && !closed;
    }

    int battery() {
        return battery;
    }

    @SuppressLint("MissingPermission")
    void open(BluetoothAdapter adapter, String address, Listener l) {
        open(adapter, address, null, l);
    }

    @SuppressLint("MissingPermission")
    void open(BluetoothAdapter adapter, String address, BluetoothDevice hintDevice, Listener l) {
        close();
        final long id = ++openId;
        closed = false;
        gattConnected = false;
        descriptorDone = false;
        reading = false;
        batteryChar = null;
        batteryStatusChar = null;
        reads.clear();
        manufacturer = model = firmware = serial = "";
        softwareRevision = systemId = pnpId = "";
        battery = -1;
        listener = l;
        try {
            BluetoothDevice device = hintDevice != null ? hintDevice : adapter.getRemoteDevice(address);
            BluetoothGattCallback cb = new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                    if (id != openId) {
                        closeQuietly(g);
                        return;
                    }
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt = g;
                        gattConnected = true;
                        safeState(true);
                        try {
                            g.discoverServices();
                        } catch (Throwable t) {
                            unavailable("BLE 服务发现调用失败：" + t.getMessage());
                        }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        gattConnected = false;
                        safeState(false);
                        if (!closed && id == openId) {
                            Listener cur = listener;
                            if (cur != null) {
                                try {
                                    cur.onClosed("BLE 数据通道已断开");
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    }
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt g, int status) {
                    if (id != openId) return;
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        unavailable("BLE 服务发现失败（状态 " + status + "）");
                        return;
                    }
                    BluetoothGattService batterySvc = g.getService(SVC_BATTERY);
                    BluetoothGattService infoSvc = g.getService(SVC_DEVICE_INFO);
                    batteryChar = batterySvc == null ? null : batterySvc.getCharacteristic(CH_BATTERY);
                    batteryStatusChar = batterySvc == null ? null : batterySvc.getCharacteristic(CH_BATTERY_STATUS);
                    BluetoothGattCharacteristic mfr = infoSvc == null ? null : infoSvc.getCharacteristic(CH_MANUFACTURER);
                    BluetoothGattCharacteristic mdl = infoSvc == null ? null : infoSvc.getCharacteristic(CH_MODEL);
                    BluetoothGattCharacteristic fw = infoSvc == null ? null : infoSvc.getCharacteristic(CH_FIRMWARE);
                    BluetoothGattCharacteristic ser = infoSvc == null ? null : infoSvc.getCharacteristic(CH_SERIAL);
                    BluetoothGattCharacteristic sw = infoSvc == null ? null : infoSvc.getCharacteristic(CH_SOFTWARE);
                    BluetoothGattCharacteristic sysId = infoSvc == null ? null : infoSvc.getCharacteristic(CH_SYSTEM_ID);
                    BluetoothGattCharacteristic pnp = infoSvc == null ? null : infoSvc.getCharacteristic(CH_PNP_ID);
                    if (batteryChar == null && batteryStatusChar == null
                            && mfr == null && mdl == null && fw == null && ser == null
                            && sw == null && sysId == null && pnp == null) {
                        unavailable("未发现标准 BLE 电池/设备信息服务（0x180F/0x180A）");
                        return;
                    }
                    boolean cccdWriteStarted = false;
                    if (batteryChar != null) {
                        try {
                            g.setCharacteristicNotification(batteryChar, true);
                            BluetoothGattDescriptor d = batteryChar.getDescriptor(CCCD);
                            if (d != null) {
                                byte[] val = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                                if (Build.VERSION.SDK_INT >= 33) {
                                    cccdWriteStarted = g.writeDescriptor(d, val) == 0;
                                } else {
                                    d.setValue(val);
                                    cccdWriteStarted = g.writeDescriptor(d);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    scheduleTimeout(id);
                    if (batteryChar != null && cccdWriteStarted) {
                        // Start reads after CCCD write (or after 700ms if the stack never calls back).
                        new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            if (id == openId && !descriptorDone) {
                                descriptorDone = true;
                                queueAndRead(batteryChar, batteryStatusChar, mfr, mdl, fw, ser, sw, sysId, pnp);
                            }
                        }, 700);
                    } else {
                        descriptorDone = true;
                        queueAndRead(batteryChar, batteryStatusChar, mfr, mdl, fw, ser, sw, sysId, pnp);
                    }
                }

                @Override
                public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
                    if (id != openId || descriptorDone) return;
                    descriptorDone = true;
                    queueAndRead(batteryChar, batteryStatusChar,
                            infoSvcChar(g, CH_MANUFACTURER), infoSvcChar(g, CH_MODEL),
                            infoSvcChar(g, CH_FIRMWARE), infoSvcChar(g, CH_SERIAL),
                            infoSvcChar(g, CH_SOFTWARE), infoSvcChar(g, CH_SYSTEM_ID), infoSvcChar(g, CH_PNP_ID));
                }

                @Override
                public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
                    if (id != openId) return;
                    handleRead(ch == null ? null : ch.getUuid(), status, ch == null ? null : ch.getValue());
                }

                @Override
                public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value, int status) {
                    if (id != openId) return;
                    handleRead(ch == null ? null : ch.getUuid(), status, value);
                }

                @Override
                public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
                    if (id != openId) return;
                    handleChanged(ch == null ? null : ch.getUuid(), ch == null ? null : ch.getValue());
                }

                @Override
                public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
                    if (id != openId) return;
                    handleChanged(ch == null ? null : ch.getUuid(), value);
                }
            };
            BluetoothGatt g = device.connectGatt(app, false, cb, BluetoothDevice.TRANSPORT_LE);
            if (g == null) {
                unavailable("BLE 连接失败（connectGatt 返回空）");
            } else {
                gatt = g;
                scheduleTimeout(id);
            }
        } catch (Throwable t) {
            unavailable("BLE 连接失败：" + t.getMessage());
        }
    }

    private static BluetoothGattCharacteristic infoSvcChar(BluetoothGatt g, UUID uuid) {
        BluetoothGattService info = g.getService(SVC_DEVICE_INFO);
        return info == null ? null : info.getCharacteristic(uuid);
    }

    private void queueAndRead(BluetoothGattCharacteristic... chars) {
        reads.clear();
        for (BluetoothGattCharacteristic c : chars) {
            if (c != null) reads.add(c);
        }
        reading = false;
        readNext();
    }

    private void readNext() {
        BluetoothGatt g = gatt;
        if (closed || g == null || reading) return;
        BluetoothGattCharacteristic ch = reads.pollFirst();
        if (ch == null) {
            maybeReportInfo();
            return;
        }
        reading = true;
        try {
            if (!g.readCharacteristic(ch)) {
                reading = false;
                readNext();
            }
        } catch (Throwable t) {
            reading = false;
        }
    }

    private void handleRead(UUID uuid, int status, byte[] value) {
        reading = false;
        if (status == BluetoothGatt.GATT_SUCCESS && uuid != null && value != null) {
            if (CH_BATTERY.equals(uuid)) {
                if (value.length > 0) setBattery(value[0] & 0xFF);
            } else if (CH_BATTERY_STATUS.equals(uuid)) {
                ThirdPartyInfo.BatteryStatus st = ThirdPartyInfo.parseBatteryLevelStatus(value);
                if (st != null) reportBatteryStatus(st);
            } else if (CH_SYSTEM_ID.equals(uuid) || CH_PNP_ID.equals(uuid)) {
                String hex = ThirdPartyInfo.hex(value);
                if (CH_SYSTEM_ID.equals(uuid)) systemId = hex;
                else pnpId = hex;
                maybeReportInfo();
                maybeReportExtended();
            } else {
                String s = ThirdPartyInfo.cleanDis(new String(value, StandardCharsets.UTF_8));
                if (CH_MANUFACTURER.equals(uuid)) manufacturer = s;
                else if (CH_MODEL.equals(uuid)) model = s;
                else if (CH_FIRMWARE.equals(uuid)) firmware = s;
                else if (CH_SERIAL.equals(uuid)) serial = s;
                else if (CH_SOFTWARE.equals(uuid)) softwareRevision = s;
                maybeReportInfo();
                if (CH_SOFTWARE.equals(uuid)) maybeReportExtended();
            }
        }
        readNext();
    }

    private void handleChanged(UUID uuid, byte[] value) {
        if (value == null) return;
        if (CH_BATTERY.equals(uuid) && value.length > 0) {
            setBattery(value[0] & 0xFF);
        } else if (CH_BATTERY_STATUS.equals(uuid)) {
            // Some devices notify on 0x2BED as well; parse defensively.
            ThirdPartyInfo.BatteryStatus st = ThirdPartyInfo.parseBatteryLevelStatus(value);
            if (st != null) reportBatteryStatus(st);
        }
    }

    private void setBattery(int pct) {
        if (pct < 0 || pct > 100) return;
        battery = pct;
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onBattery(pct);
            } catch (Throwable ignored) {
            }
        }
    }

    private void reportBatteryStatus(ThirdPartyInfo.BatteryStatus st) {
        // 0x2BED carries a level too; only fill the battery when 0x180F never reported one.
        if (st.level >= 0 && battery < 0) setBattery(st.level);
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onBatteryStatus(st.level, st.charging, st.discharging, st.unavailable);
            } catch (Throwable ignored) {
            }
        }
    }

    private void maybeReportInfo() {
        if (manufacturer.isEmpty() && model.isEmpty() && firmware.isEmpty() && serial.isEmpty()) return;
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onInfo(manufacturer, model, firmware, serial);
            } catch (Throwable ignored) {
            }
        }
    }

    private void maybeReportExtended() {
        if (softwareRevision.isEmpty() && systemId.isEmpty() && pnpId.isEmpty()) return;
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onExtendedInfo(softwareRevision, systemId, pnpId);
            } catch (Throwable ignored) {
            }
        }
    }

    private void scheduleTimeout(final long id) {
        main.postDelayed(() -> {
            if (id == openId && !closed && !descriptorDone) {
                unavailable("标准 BLE 服务读取超时（设备可能未开放 0x180F/0x180A）");
            }
        }, SETUP_TIMEOUT_MS);
    }

    private void unavailable(String reason) {
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onUnavailable(reason);
            } catch (Throwable ignored) {
            }
        }
    }

    private void safeState(boolean connected) {
        Listener cur = listener;
        if (cur != null) {
            try {
                cur.onGattState(connected);
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    void refreshBattery() {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic ch = batteryChar;
        if (closed || g == null || ch == null || reading) return;
        try {
            reading = true;
            if (!g.readCharacteristic(ch)) reading = false;
        } catch (Throwable t) {
            reading = false;
        }
    }

    @SuppressLint("MissingPermission")
    void close() {
        openId++;
        closed = true;
        gattConnected = false;
        Listener cur = listener;
        listener = null;
        BluetoothGatt g = gatt;
        gatt = null;
        if (g != null) {
            try {
                g.disconnect();
            } catch (Throwable ignored) {
            }
            closeQuietly(g);
        }
    }

    private static void closeQuietly(BluetoothGatt g) {
        if (g == null) return;
        try {
            g.close();
        } catch (Throwable ignored) {
        }
    }
}
