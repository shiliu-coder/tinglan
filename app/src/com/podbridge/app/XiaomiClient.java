package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.podbridge.app.core.XiaomiAuth;
import com.podbridge.app.core.XiaomiOta;
import com.podbridge.app.core.XiaomiProtocol;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Xiaomi / Redmi / POCO earbuds control channel.
 *
 * Primary transport is RCSP over Bluetooth Classic RFCOMM (MIUI UUID FD2D,
 * XiaoAI UUID then plain SPP). BLE-only variants expose the same RCSP frames
 * over GATT service AF00 (write AF05, notify AF06); that path is used as a
 * fallback with MTU 512 negotiation and MTU-sized chunking.
 */
final class XiaomiClient {
    interface Listener {
        void onReady(XiaomiProtocol.TargetInfo info, Map<Integer, byte[]> config);

        /** Unsolicited NOTIFY_DEVICE_CONFIG (e.g. noise/EQ changed from the earbud's own controls). */
        void onConfigNotified(Map<Integer, byte[]> config);

        void onClosed(String reason);
    }

    interface OtaListener {
        void onProgress(int percent, String phase);
    }

    private static final String TAG = "TingLan";
    private static final UUID[] SERVICE_UUIDS = {
            UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("00001101-0000-1000-8000-008584d01810"),
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"),
    };
    private static final UUID GATT_SERVICE = UUID.fromString("0000af00-0000-1000-8000-00805f9b34fb");
    private static final UUID GATT_WRITE_CHAR = UUID.fromString("0000af05-0000-1000-8000-00805f9b34fb");
    private static final UUID GATT_NOTIFY_CHAR = UUID.fromString("0000af06-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int CONNECT_WATCHDOG_MS = 6000;
    private static final int GATT_SETUP_TIMEOUT_MS = 12000;
    private static final int GATT_PREFERRED_MTU = 512;
    private static final int AUTH_TIMEOUT_MS = 8000;
    private static final int REQUEST_TIMEOUT_MS = 5000;

    private final Object writeLock = new Object();
    private final LinkedBlockingQueue<XiaomiProtocol.Frame> inbox = new LinkedBlockingQueue<>();
    private final java.util.ArrayDeque<XiaomiProtocol.Frame> deferredCommands = new java.util.ArrayDeque<>();
    /** Per-open connection trace (transport fallbacks, RCSP phases) for diagnostics. */
    private final ArrayDeque<String> trace = new ArrayDeque<>();
    private final SecureRandom random = new SecureRandom();

    private volatile BluetoothSocket socket;
    private volatile BluetoothSocket connectingSocket;
    private volatile OutputStream output;
    private volatile GattLink gattLink;
    private volatile boolean closed = true;
    private volatile boolean ready = false;
    private volatile boolean announced = false;
    private volatile long openId = 0;
    private int nextSeq = 1;

    boolean isOpen() {
        return ready && !closed;
    }

    /**
     * Blocks the calling worker thread until a transport is connected,
     * authenticated and the initial target info + config snapshot were read.
     */
    void open(Context ctx, BluetoothAdapter adapter, String address, Listener listener) throws IOException {
        open(ctx, adapter, address, null, listener);
    }

    /**
     * Open with an optional scan-result BluetoothDevice hint. BLE-only devices found via
     * LE scan may carry a random address type that adapter.getRemoteDevice(address) would
     * lose; reusing the scanned device object preserves the correct address type for GATT.
     */
    void open(Context ctx, BluetoothAdapter adapter, String address, BluetoothDevice hintDevice,
              Listener listener) throws IOException {
        close();
        final long id = ++openId;
        closed = false;
        ready = false;
        announced = false;
        inbox.clear();
        deferredCommands.clear();
        synchronized (trace) {
            trace.clear();
        }
        IOException lastError = null;
        BluetoothDevice device;
        try {
            device = hintDevice != null ? hintDevice : adapter.getRemoteDevice(address);
        } catch (Throwable t) {
            throw new IOException("无效的蓝牙地址：" + address);
        }
        trace("device", hintDevice != null ? "扫描提示对象" : "适配器地址");
        try {
            int bond = device.getBondState();
            trace("bond", bond == BluetoothDevice.BOND_BONDED ? "已配对"
                    : bond == BluetoothDevice.BOND_BONDING ? "配对中"
                    : bond == BluetoothDevice.BOND_NONE ? "未配对" : String.valueOf(bond));
        } catch (Throwable t) {
            trace("bond", "未知");
        }

        // 1) Classic RFCOMM (preferred; works for dual-mode models).
        boolean usingGatt = false;
        final String[] rfLabels = {"rfcomm-fd2d", "rfcomm-xiaoai", "rfcomm-spp"};
        for (int i = 0; i < SERVICE_UUIDS.length; i++) {
            if (closed || openId != id) throw new IOException("连接已取消");
            try {
                BluetoothSocket s = device.createRfcommSocketToServiceRecord(SERVICE_UUIDS[i]);
                BluetoothSocket connected = connectSocketWithWatchdog(s, id);
                socket = connected;
                output = connected.getOutputStream();
                startReader(connected, id, listener);
                trace(rfLabels[i], "成功");
                break;
            } catch (IOException e) {
                trace(rfLabels[i], "失败：" + shortErr(e));
                lastError = e;
                if (closed || openId != id) throw new IOException("连接已取消");
            }
        }
        // 1b) Insecure SPP fallback for ROMs/devices where authenticated SDP is refused.
        if (socket == null) {
            try {
                BluetoothSocket s = device.createInsecureRfcommSocketToServiceRecord(SERVICE_UUIDS[2]);
                BluetoothSocket connected = connectSocketWithWatchdog(s, id);
                socket = connected;
                output = connected.getOutputStream();
                startReader(connected, id, listener);
                trace("rfcomm-insecure", "成功");
            } catch (IOException e) {
                trace("rfcomm-insecure", "失败：" + shortErr(e));
                lastError = e;
                if (closed || openId != id) throw new IOException("连接已取消");
            }
        }
        // 1c) Fixed RFCOMM channel 1 fallback (JieLi / Xiaomi buds often expose channel 1
        //     even when SDP records are missing or hidden behind a vendor UUID).
        if (socket == null) {
            try {
                HiddenApi.prepare();
                java.lang.reflect.Method m = BluetoothDevice.class.getMethod("createRfcommSocket", int.class);
                Object raw = m.invoke(device, 1);
                if (!(raw instanceof BluetoothSocket)) throw new IOException("createRfcommSocket 返回空");
                BluetoothSocket connected = connectSocketWithWatchdog((BluetoothSocket) raw, id);
                socket = connected;
                output = connected.getOutputStream();
                startReader(connected, id, listener);
                trace("rfcomm-ch1", "成功");
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                trace("rfcomm-ch1", "失败：" + shortErr(t));
                lastError = new IOException("RFCOMM 通道 1：" + msg);
                if (closed || openId != id) throw new IOException("连接已取消");
            }
        }

        // 2) BLE GATT fallback (service AF00, write AF05, notify AF06).
        if (socket == null) {
            try {
                openGatt(ctx, device, id, listener);
                usingGatt = true;
                trace("gatt-af00", "成功");
            } catch (IOException e) {
                trace("gatt-af00", "失败：" + shortErr(e));
                closeSocketOnly();
                String rf = lastError != null && lastError.getMessage() != null ? lastError.getMessage() : "无可用串口服务";
                throw new IOException("无法建立小米/Redmi 控制通道（已尝试 RFCOMM FD2D/XiaoAI/SPP/非加密 SPP/通道1 与 BLE GATT AF00；RFCOMM："
                        + rf + "；GATT：" + (e.getMessage() == null ? "未知错误" : e.getMessage()) + "）");
            }
        }
        trace("transport", usingGatt ? "BLE GATT" : "RFCOMM");

        // 3) Protocol setup. If an RFCOMM socket connected but stayed silent
        //    (e.g. a non-RCSP SPP channel), close it and try the BLE GATT path once.
        XiaomiProtocol.TargetInfo info;
        Map<Integer, byte[]> config;
        try {
            authenticate();
            trace("auth", "成功");
            info = getTargetInfo();
            trace("target-info", "成功");
            config = getInitialConfig();
            trace("config", "成功");
        } catch (IOException e) {
            trace("rcsp", "失败：" + shortErr(e));
            if (usingGatt) {
                closeSocketOnly();
                throw e;
            }
            closeSocketOnly();
            try {
                openGatt(ctx, device, id, listener);
                usingGatt = true;
                trace("gatt-retry", "成功");
                authenticate();
                trace("auth-gatt", "成功");
                info = getTargetInfo();
                trace("target-info-gatt", "成功");
                config = getInitialConfig();
                trace("config-gatt", "成功");
            } catch (IOException g) {
                trace("rcsp-gatt", "失败：" + shortErr(g));
                closeSocketOnly();
                throw new IOException("RCSP 会话建立失败（RFCOMM：" + e.getMessage()
                        + "；BLE GATT：" + g.getMessage() + "）");
            }
        }
        if (closed || openId != id) {
            closeSocketOnly();
            throw new IOException("连接已取消");
        }
        ready = true;
        announced = true;
        listener.onReady(info, config);
    }

    private BluetoothSocket connectSocketWithWatchdog(final BluetoothSocket s, final long id) throws IOException {
        final Object attemptLock = new Object();
        final boolean[] settled = {false};
        final boolean[] timedOut = {false};
        connectingSocket = s;
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(CONNECT_WATCHDOG_MS);
            } catch (InterruptedException e) {
                return;
            }
            synchronized (attemptLock) {
                // Only close while connect() is still in flight; never race a completed connect.
                if (!settled[0] && openId == id && socket == null && !closed) {
                    timedOut[0] = true;
                    closeQuietly(s);
                }
            }
        }, "xiaomi-connect-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            s.connect();
            synchronized (attemptLock) {
                settled[0] = true;
            }
            watchdog.interrupt();
            if (timedOut[0]) {
                connectingSocket = null;
                closeQuietly(s);
                throw new IOException("RFCOMM 连接超时");
            }
            connectingSocket = null;
            if (closed || openId != id) {
                closeQuietly(s);
                throw new IOException("连接已取消");
            }
            return s;
        } catch (IOException e) {
            synchronized (attemptLock) {
                settled[0] = true;
            }
            watchdog.interrupt();
            if (connectingSocket == s) connectingSocket = null;
            closeQuietly(s);
            if (closed || openId != id) throw new IOException("连接已取消");
            throw e;
        } catch (Throwable t) {
            synchronized (attemptLock) {
                settled[0] = true;
            }
            watchdog.interrupt();
            if (connectingSocket == s) connectingSocket = null;
            closeQuietly(s);
            if (closed || openId != id) throw new IOException("连接已取消");
            throw new IOException("RFCOMM 连接失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private Map<Integer, byte[]> getInitialConfig() throws IOException {
        return getAllConfig();
    }

    /**
     * Reads the full config snapshot (core + 0.9 extras). Some firmwares reject
     * a request that contains ids they do not know, so an empty/failed batch
     * retries the baseline ids only; the core flow never regresses because of
     * an unsupported optional item.
     */
    Map<Integer, byte[]> getAllConfig() throws IOException {
        Map<Integer, byte[]> cfg = null;
        IOException firstError = null;
        try {
            cfg = getConfig(XiaomiProtocol.ALL_CONFIG_IDS);
        } catch (IOException e) {
            firstError = e;
        }
        if (cfg == null || cfg.isEmpty()) {
            try {
                Map<Integer, byte[]> core = getConfig(XiaomiProtocol.CORE_CONFIG_IDS);
                if (!core.isEmpty() || firstError == null) return core;
            } catch (IOException e) {
                if (firstError == null) throw e;
            }
            if (firstError != null) throw firstError;
        }
        return cfg == null ? new LinkedHashMap<>() : cfg;
    }

    void close() {
        openId++;
        closed = true;
        ready = false;
        announced = false;
        closeSocketOnly();
    }

    private void closeSocketOnly() {
        BluetoothSocket c = connectingSocket;
        connectingSocket = null;
        BluetoothSocket s = socket;
        socket = null;
        output = null;
        GattLink g = gattLink;
        gattLink = null;
        if (c != null && c != s) closeQuietly(c);
        closeQuietly(s);
        if (g != null) g.closeQuietly();
        ready = false;
    }

    /** Records one connection step for the diagnostics trace; bounded to the last 32 entries. */
    private void trace(String step, String result) {
        synchronized (trace) {
            if (trace.size() >= 32) trace.removeFirst();
            trace.addLast(step + "=" + result);
        }
    }

    /** Joins the current trace into one displayable line (empty before/after a fresh open). */
    String traceText() {
        synchronized (trace) {
            StringBuilder sb = new StringBuilder();
            for (String t : trace) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t);
            }
            return sb.toString();
        }
    }

    private static String shortErr(Throwable t) {
        String m = t == null ? "?" : (t.getMessage() == null || t.getMessage().trim().isEmpty()
                ? t.getClass().getSimpleName() : t.getMessage());
        m = m.replace('\n', ' ').replace('\r', ' ').trim();
        return m.length() > 90 ? m.substring(0, 90) : m;
    }

    private void startReader(final BluetoothSocket s, final long id, final Listener listener) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[4096];
            XiaomiProtocol.Parser parser = new XiaomiProtocol.Parser();
            String reason = "设备关闭了连接";
            try {
                InputStream in = s.getInputStream();
                while (!closed && openId == id) {
                    int n = in.read(buf);
                    if (n <= 0) break;
                    for (XiaomiProtocol.Frame f : parser.feed(Arrays.copyOf(buf, n))) {
                        if (handleDeviceCommand(f, listener)) continue;
                        inbox.offer(f);
                    }
                }
            } catch (Throwable e) {
                if (!closed && openId == id) reason = "控制通道读取失败：" + e.getMessage();
            }
            if (!closed && openId == id && socket == s) {
                ready = false;
                if (announced) {
                    announced = false;
                    try {
                        listener.onClosed(reason);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "xiaomi-reader");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Handles unsolicited commands initiated by the earbuds; returns true when
     * consumed (caller must not queue it for request/response correlation).
     */
    private boolean handleDeviceCommand(XiaomiProtocol.Frame f, Listener listener) {
        if (f == null || !f.isCommand()) return false;
        if (f.opcode == XiaomiProtocol.OP_AUTH_CHECK && f.payload.length >= 18) {
            replyToDeviceChallenge(f);
            return true;
        }
        if (f.opcode == XiaomiProtocol.OP_NOTIFY_CONFIG) {
            Map<Integer, byte[]> changed = new LinkedHashMap<>();
            for (XiaomiProtocol.ConfigItem item : XiaomiProtocol.parseConfig(f.body())) {
                changed.put(item.id, item.value);
            }
            try {
                writeFrame(XiaomiProtocol.Frame.answer(f, null, XiaomiProtocol.STATUS_OK));
            } catch (Throwable e) {
                Log.w(TAG, "xiaomi notify-config ack failed: " + e);
            }
            if (!changed.isEmpty() && listener != null) {
                try {
                    listener.onConfigNotified(changed);
                } catch (Throwable ignored) {
                }
            }
            return true;
        }
        return false;
    }

    private void replyToDeviceChallenge(XiaomiProtocol.Frame f) {
        try {
            byte[] challenge = Arrays.copyOfRange(f.payload, 2, 18);
            byte[] resp = XiaomiAuth.respond(challenge);
            byte[] payload = new byte[3 + resp.length];
            payload[0] = 0x00;
            payload[1] = f.payload[0];
            payload[2] = 0x01;
            System.arraycopy(resp, 0, payload, 3, resp.length);
            writeFrame(new XiaomiProtocol.Frame(XiaomiProtocol.APP_AUTH, XiaomiProtocol.OP_AUTH_CHECK, payload));
            // A device-initiated AUTH_CHECK is followed by the 0x51 confirmation, as in the app's handshake.
            writeFrame(XiaomiProtocol.Frame.command(XiaomiProtocol.APP_AUTH, XiaomiProtocol.OP_AUTH_RESULT,
                    takeSeq(), new byte[]{0x01, 0x00}));
        } catch (Throwable e) {
            Log.w(TAG, "xiaomi device challenge reply failed: " + e);
        }
    }

    private void writeFrame(XiaomiProtocol.Frame frame) throws IOException {
        byte[] bytes = frame.encode();
        GattLink g = gattLink;
        if (g != null && socket == null) {
            g.write(bytes);
            return;
        }
        OutputStream out = output;
        if (out == null || closed) throw new IOException("控制通道未连接");
        try {
            synchronized (writeLock) {
                out.write(bytes);
                out.flush();
            }
        } catch (Throwable t) {
            throw new IOException("发送失败：" + t.getMessage());
        }
    }

    private int takeSeq() {
        int sn = nextSeq++ & 0xFF;
        if (sn == 0) sn = nextSeq++ & 0xFF;
        return sn;
    }

    private XiaomiProtocol.Frame request(int opcode, byte[] params, int app, int timeoutMs) throws IOException {
        if (closed || (socket == null && gattLink == null)) throw new IOException("控制通道未连接");
        inbox.clear();
        int sn = takeSeq();
        XiaomiProtocol.Frame cmd = XiaomiProtocol.Frame.command(app, opcode, sn, params);
        writeFrame(cmd);
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (true) {
            long remain = deadline - SystemClock.elapsedRealtime();
            if (remain <= 0) throw new IOException("等待设备响应超时（opcode 0x" + Integer.toHexString(opcode) + "）");
            XiaomiProtocol.Frame f;
            try {
                f = inbox.poll(remain, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("等待响应被中断");
            }
            if (f == null) continue;
            if (f.isCommand()) {
                // Preserve device-initiated commands for OTA transfer instead of dropping them.
                synchronized (deferredCommands) {
                    if (deferredCommands.size() < 64) deferredCommands.addLast(f);
                }
                continue;
            }
            if (f.sequence() == sn && f.opcode == opcode) return f;
        }
    }

    private void authenticate() throws IOException {
        byte[] challenge = new byte[16];
        random.nextBytes(challenge);
        byte[] expected = XiaomiAuth.respond(challenge);
        byte[] params = new byte[17];
        params[0] = 0x01;
        System.arraycopy(challenge, 0, params, 1, 16);
        XiaomiProtocol.Frame rsp = request(XiaomiProtocol.OP_AUTH_CHECK, params,
                XiaomiProtocol.APP_AUTH, AUTH_TIMEOUT_MS);
        if (rsp.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("小米耳机认证被拒绝：" + XiaomiProtocol.statusName(rsp.status()));
        }
        byte[] body = rsp.body();
        if (body.length < 17) throw new IOException("小米耳机认证响应过短");
        byte[] got = Arrays.copyOfRange(body, 1, 17);
        if (!MessageDigest.isEqual(got, expected)) {
            throw new IOException("小米耳机认证响应不匹配（协议版本或机型不兼容）");
        }
        XiaomiProtocol.Frame ok = request(XiaomiProtocol.OP_AUTH_RESULT, new byte[]{0x01, 0x00},
                XiaomiProtocol.APP_AUTH, AUTH_TIMEOUT_MS);
        if (ok.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("小米耳机认证确认失败：" + XiaomiProtocol.statusName(ok.status()));
        }
    }

    XiaomiProtocol.TargetInfo getTargetInfo() throws IOException {
        XiaomiProtocol.Frame rsp = request(XiaomiProtocol.OP_GET_TARGET_INFO,
                new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF},
                XiaomiProtocol.APP_SETTINGS, AUTH_TIMEOUT_MS);
        if (rsp.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("读取耳机信息失败：" + XiaomiProtocol.statusName(rsp.status()));
        }
        return XiaomiProtocol.parseTargetInfo(rsp.body());
    }

    Map<Integer, byte[]> getConfig(int... ids) throws IOException {
        Map<Integer, byte[]> out = new LinkedHashMap<>();
        XiaomiProtocol.Frame rsp = request(XiaomiProtocol.OP_GET_CONFIG, XiaomiProtocol.getConfigParams(ids),
                XiaomiProtocol.APP_SETTINGS, REQUEST_TIMEOUT_MS);
        if (rsp.status() != XiaomiProtocol.STATUS_OK) return out;
        for (XiaomiProtocol.ConfigItem item : XiaomiProtocol.parseConfig(rsp.body())) {
            out.put(item.id, item.value);
        }
        return out;
    }

    XiaomiProtocol.Frame setConfig(int id, byte[] value) throws IOException {
        List<XiaomiProtocol.ConfigItem> items = new ArrayList<>();
        items.add(new XiaomiProtocol.ConfigItem(id, value));
        return request(XiaomiProtocol.OP_SET_CONFIG, XiaomiProtocol.encodeConfigItems(items),
                XiaomiProtocol.APP_SETTINGS, REQUEST_TIMEOUT_MS);
    }

    XiaomiProtocol.Frame setNoiseMode(int mode) throws IOException {
        return request(XiaomiProtocol.OP_SET_TARGET_INFO, XiaomiProtocol.noiseSwitchParams(mode),
                XiaomiProtocol.APP_SETTINGS, REQUEST_TIMEOUT_MS);
    }

    /**
     * Best-effort exit from update mode (0xE4) after a failed OTA. Never throws.
     */
    void otaExitBestEffort() {
        try {
            if (closed || (socket == null && gattLink == null)) return;
            request(XiaomiOta.OP_EXIT_UPDATE_MODE, new byte[0], XiaomiProtocol.APP_SETTINGS, 2000);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Device-driven JieLi RCSP OTA: the device pulls firmware windows with 0xE5 after
     * 0xE3; the host only answers the requested windows and then verifies/reboots. Runs
     * synchronously on the caller's xiaomi worker thread. Experimental: requires a real
     * device to validate the Xiaomi OTA variant.
     */
    void otaUpdate(File file, OtaListener cb) throws IOException {
        if (!ready || closed) throw new IOException("控制通道未连接");
        if (file == null || !file.exists() || !file.isFile()) throw new IOException("固件文件不存在");
        final long size = file.length();
        if (size <= 0 || size > XiaomiOta.MAX_FIRMWARE_BYTES) {
            throw new IOException("固件文件大小无效（需小于 64 MB）");
        }
        final int app = XiaomiProtocol.APP_SETTINGS;
        otaProgress(cb, 1, "读取设备升级信息");
        XiaomiProtocol.Frame r1 = request(XiaomiOta.OP_GET_FILE_OFFSET, new byte[0], app, 8000);
        if (r1.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("设备不支持固件更新（" + XiaomiProtocol.statusName(r1.status()) + "）");
        }
        XiaomiOta.FileFlag flag = XiaomiOta.parseFileFlag(r1.body());
        if (flag == null) throw new IOException("设备返回的升级文件标识无效");
        if (flag.offset + flag.length > size) throw new IOException("升级文件标识超出固件文件范围");
        byte[] flagBytes;
        if (flag.offset == 0 && flag.length == 0) {
            flagBytes = new byte[]{0x00};
        } else {
            flagBytes = new byte[flag.length];
            try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                raf.seek(flag.offset);
                raf.readFully(flagBytes);
            }
        }
        otaProgress(cb, 3, "询问设备是否允许更新");
        XiaomiProtocol.Frame r2 = request(XiaomiOta.OP_INQUIRE_UPDATE, flagBytes, app, 10000);
        if (r2.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("设备不允许更新：" + XiaomiProtocol.statusName(r2.status()));
        }
        byte[] b2 = r2.body();
        int can = b2.length > 0 ? (b2[0] & 0xFF) : -1;
        if (can != 0) throw new IOException("设备不允许更新：" + XiaomiOta.canUpdateReason(can));
        otaProgress(cb, 5, "进入升级模式");
        XiaomiProtocol.Frame r3 = request(XiaomiOta.OP_ENTER_UPDATE_MODE, new byte[0], app, 10000);
        if (r3.status() != XiaomiProtocol.STATUS_OK) {
            throw new IOException("无法进入升级模式：" + XiaomiProtocol.statusName(r3.status()));
        }
        byte[] b3 = r3.body();
        int enter = b3.length > 0 ? (b3[0] & 0xFF) : 0;
        if (enter != 0) throw new IOException("设备拒绝进入升级模式：" + XiaomiOta.canUpdateReason(enter));

        long total = size;
        long sent = 0;
        int lastPct = 5;
        boolean complete = false;
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            while (!complete) {
                XiaomiProtocol.Frame cmd = nextOtaCommand(30000);
                if (cmd.opcode == XiaomiOta.OP_CONTENT_SIZE) {
                    long sz = XiaomiOta.parseContentSize(cmd.body());
                    if (sz > 0) total = sz;
                    writeFrame(XiaomiProtocol.Frame.answer(cmd, null, XiaomiProtocol.STATUS_OK));
                } else if (cmd.opcode == XiaomiOta.OP_SEND_BLOCK) {
                    XiaomiOta.BlockRequest req = XiaomiOta.parseBlockRequest(cmd.body());
                    if (req == null) {
                        try {
                            writeFrame(XiaomiProtocol.Frame.answer(cmd, null, XiaomiProtocol.STATUS_PARAM_ERROR));
                        } catch (Throwable ignored) {
                        }
                        throw new IOException("设备请求的固件块无效");
                    }
                    if (req.offset == 0 && req.length == 0) {
                        writeFrame(XiaomiProtocol.Frame.answer(cmd, null, XiaomiProtocol.STATUS_OK));
                        complete = true;
                        break;
                    }
                    if (req.offset + req.length > size) {
                        try {
                            writeFrame(XiaomiProtocol.Frame.answer(cmd, null, XiaomiProtocol.STATUS_PARAM_ERROR));
                        } catch (Throwable ignored) {
                        }
                        throw new IOException("设备请求的固件块越界");
                    }
                    byte[] data = new byte[req.length];
                    raf.seek(req.offset);
                    raf.readFully(data);
                    writeFrame(XiaomiProtocol.Frame.answer(cmd, data, XiaomiProtocol.STATUS_OK));
                    sent = Math.max(sent, req.offset + req.length);
                    int pct = 5 + (int) Math.min(90L, sent * 90L / Math.max(1L, total));
                    if (pct > lastPct) {
                        lastPct = pct;
                        otaProgress(cb, pct, "正在写入固件");
                    }
                } else {
                    try {
                        writeFrame(XiaomiProtocol.Frame.answer(cmd, null, XiaomiProtocol.STATUS_UNKNOWN_CMD));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        otaProgress(cb, 96, "设备正在校验固件");
        XiaomiProtocol.Frame r6 = request(XiaomiOta.OP_QUERY_STATUS, new byte[0], app, 45000);
        int q = r6.status() != XiaomiProtocol.STATUS_OK ? r6.status()
                : (r6.body().length > 0 ? (r6.body()[0] & 0xFF) : 0);
        if (q != 0) throw new IOException("固件校验失败：" + XiaomiOta.statusReason(q));
        otaProgress(cb, 99, "校验通过，重启耳机");
        try {
            request(XiaomiOta.OP_REBOOT, new byte[]{0x00}, app, 4000);
        } catch (Throwable ignored) {
            // The earbuds often disconnect before answering the reboot command.
        }
        otaProgress(cb, 100, "固件更新完成");
    }

    private static void otaProgress(OtaListener cb, int percent, String phase) {
        if (cb == null) return;
        try {
            cb.onProgress(Math.max(0, Math.min(100, percent)), phase);
        } catch (Throwable ignored) {
        }
    }

    private XiaomiProtocol.Frame nextOtaCommand(long timeoutMs) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (true) {
            if (!ready || closed) throw new IOException("控制通道已断开");
            XiaomiProtocol.Frame f;
            synchronized (deferredCommands) {
                f = deferredCommands.pollFirst();
            }
            if (f == null) {
                long rem = deadline - SystemClock.elapsedRealtime();
                if (rem <= 0) throw new IOException("等待设备升级指令超时");
                try {
                    f = inbox.poll(rem, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("等待升级指令被中断");
                }
            }
            if (f == null) continue;
            if (!f.isCommand()) continue;
            if (f.opcode == XiaomiProtocol.OP_AUTH_CHECK) continue;
            return f;
        }
    }

    private void openGatt(Context ctx, BluetoothDevice device, long id, Listener listener) throws IOException {
        GattLink link = new GattLink(ctx, device, id, listener);
        gattLink = link;
        try {
            link.connectBlocking();
        } catch (IOException e) {
            if (gattLink == link) gattLink = null;
            link.closeQuietly();
            throw e;
        }
        if (closed || openId != id) {
            if (gattLink == link) gattLink = null;
            link.closeQuietly();
            throw new IOException("连接已取消");
        }
    }

    // ---- BLE GATT transport ------------------------------------------------

    private final class GattLink extends BluetoothGattCallback {
        private final Context ctx;
        private final BluetoothDevice device;
        private final long id;
        private final Listener listener;
        private final Object lock = new Object();
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final XiaomiProtocol.Parser parser = new XiaomiProtocol.Parser();
        private final ArrayDeque<byte[]> writeQueue = new ArrayDeque<>();
        private BluetoothGatt gatt;
        private BluetoothGattCharacteristic writeChar;
        private BluetoothGattCharacteristic notifyChar;
        private volatile int mtu = 23;
        private volatile boolean linkClosed = false;
        private boolean setupDone = false;
        private boolean failed = false;
        private boolean notifyRequested = false;
        private boolean mtuFallback = false;
        private boolean writing = false;
        private boolean lastNoResponse = false;
        private String error;

        GattLink(Context ctx, BluetoothDevice device, long id, Listener listener) {
            this.ctx = ctx;
            this.device = device;
            this.id = id;
            this.listener = listener;
        }

        void connectBlocking() throws IOException {
            BluetoothGatt g;
            try {
                g = device.connectGatt(ctx, false, this, BluetoothDevice.TRANSPORT_LE);
            } catch (Throwable t) {
                throw new IOException("BLE GATT 连接失败：" + t.getMessage());
            }
            if (g == null) throw new IOException("BLE GATT 连接失败：connectGatt 返回空");
            synchronized (lock) {
                if (gatt == null) gatt = g;
            }
            final BluetoothGatt fg = g;
            handler.postDelayed(() -> {
                boolean doNotify = false;
                synchronized (lock) {
                    if (!setupDone && !failed && !linkClosed && !notifyRequested && !mtuFallback) {
                        // MTU callback did not arrive in time: keep 23-byte chunks and subscribe.
                        // If service discovery has not finished yet, enableNotification() returns
                        // without marking notifyRequested so onServicesDiscovered can retry.
                        mtu = 23;
                        mtuFallback = true;
                        doNotify = true;
                    }
                }
                if (doNotify) enableNotification(fg);
            }, 1600);
            String failure = null;
            long deadline = SystemClock.elapsedRealtime() + GATT_SETUP_TIMEOUT_MS;
            synchronized (lock) {
                while (!setupDone && !failed && !linkClosed) {
                    long rem = deadline - SystemClock.elapsedRealtime();
                    if (rem <= 0) break;
                    try {
                        lock.wait(rem);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (failed) failure = error != null ? error : "BLE GATT 连接失败";
                else if (linkClosed) failure = "连接已取消";
                else if (!setupDone) failure = "BLE GATT 初始化超时（未发现 AF00 服务或通知未开启）";
            }
            if (failure != null) throw new IOException(failure);
        }

        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            synchronized (lock) {
                gatt = g;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                try {
                    g.discoverServices();
                } catch (Throwable t) {
                    fail("BLE 服务发现调用失败：" + t.getMessage());
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                handleRemoteClose("BLE 连接已断开");
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("BLE 服务发现失败（状态 " + status + "）");
                return;
            }
            BluetoothGattService svc = g.getService(GATT_SERVICE);
            if (svc == null) {
                fail("设备未提供小米 BLE 服务 AF00");
                return;
            }
            BluetoothGattCharacteristic wc = svc.getCharacteristic(GATT_WRITE_CHAR);
            BluetoothGattCharacteristic nc = svc.getCharacteristic(GATT_NOTIFY_CHAR);
            if (wc == null || nc == null) {
                fail("AF00 服务缺少 AF05/AF06 特征");
                return;
            }
            boolean fallback;
            synchronized (lock) {
                writeChar = wc;
                notifyChar = nc;
                fallback = mtuFallback;
            }
            if (fallback) {
                enableNotification(g);
                return;
            }
            boolean requested = false;
            try {
                requested = g.requestMtu(GATT_PREFERRED_MTU);
            } catch (Throwable ignored) {
            }
            if (!requested) enableNotification(g);
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int status) {
            synchronized (lock) {
                mtu = status == BluetoothGatt.GATT_SUCCESS ? Math.max(23, newMtu) : 23;
            }
            enableNotification(g);
        }

        private void enableNotification(BluetoothGatt g) {
            BluetoothGattCharacteristic nc;
            synchronized (lock) {
                if (closed || failed || linkClosed || setupDone || notifyRequested) return;
                nc = notifyChar;
                if (nc == null) return; // discovery not finished yet; do not consume the one-shot request
                notifyRequested = true;
            }
            try {
                if (!g.setCharacteristicNotification(nc, true)) {
                    fail("无法开启 AF06 通知");
                    return;
                }
                BluetoothGattDescriptor d = nc.getDescriptor(CCCD);
                if (d == null) {
                    fail("AF06 缺少通知描述符");
                    return;
                }
                boolean indicateOnly = (nc.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        && (nc.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
                byte[] cccdValue = indicateOnly
                        ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                boolean written;
                if (Build.VERSION.SDK_INT >= 33) {
                    written = g.writeDescriptor(d, cccdValue) == 0;
                } else {
                    d.setValue(cccdValue);
                    written = g.writeDescriptor(d);
                }
                if (!written) {
                    fail("写入 AF06 通知描述符失败");
                }
            } catch (Throwable t) {
                fail("开启 AF06 通知异常：" + t.getMessage());
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("开启 AF06 通知被拒绝（状态 " + status + "）");
                return;
            }
            synchronized (lock) {
                setupDone = true;
                lock.notifyAll();
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            handleNotification(ch == null ? null : ch.getValue());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
            handleNotification(value);
        }

        private void handleNotification(byte[] data) {
            if (data == null || data.length == 0 || linkClosed) return;
            List<XiaomiProtocol.Frame> frames;
            synchronized (parser) {
                frames = parser.feed(data);
            }
            for (XiaomiProtocol.Frame f : frames) {
                if (handleDeviceCommand(f, listener)) continue;
                inbox.offer(f);
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
            if (lastNoResponse) return; // paced by timer instead of write responses
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("BLE 写入被拒绝（状态 " + status + "）");
                return;
            }
            synchronized (lock) {
                writing = false;
            }
            handler.post(this::writeNextChunk);
        }

        void write(byte[] bytes) throws IOException {
            synchronized (lock) {
                if (linkClosed || failed || !setupDone || closed) throw new IOException("BLE 通道未就绪");
                int max = Math.max(20, mtu - 3);
                for (int off = 0; off < bytes.length; off += max) {
                    int len = Math.min(max, bytes.length - off);
                    writeQueue.add(Arrays.copyOfRange(bytes, off, off + len));
                }
                if (!writing && !writeQueue.isEmpty()) {
                    writing = true;
                    handler.post(this::writeNextChunk);
                }
            }
        }

        private void writeNextChunk() {
            BluetoothGatt g;
            BluetoothGattCharacteristic ch;
            byte[] chunk;
            int writeType;
            synchronized (lock) {
                if (linkClosed || failed) {
                    writeQueue.clear();
                    writing = false;
                    return;
                }
                if (writeQueue.isEmpty()) {
                    writing = false;
                    return;
                }
                g = gatt;
                ch = writeChar;
                chunk = writeQueue.pollFirst();
                if (g == null || ch == null) {
                    writeQueue.clear();
                    writing = false;
                    return;
                }
                boolean noResponse = (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
                writeType = noResponse
                        ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                        : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
                lastNoResponse = noResponse;
                try {
                    ch.setWriteType(writeType);
                    ch.setValue(chunk);
                    if (!g.writeCharacteristic(ch)) {
                        writeQueue.clear();
                        writing = false;
                        fail("BLE 写入调用失败");
                        return;
                    }
                } catch (Throwable t) {
                    writeQueue.clear();
                    writing = false;
                    fail("BLE 写入异常：" + t.getMessage());
                    return;
                }
            }
            if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
                handler.postDelayed(this::writeNextChunk, 20);
            }
        }

        private void fail(String msg) {
            boolean notify = false;
            synchronized (lock) {
                if (linkClosed) return;
                failed = true;
                setupDone = false;
                error = msg;
                writeQueue.clear();
                writing = false;
                lock.notifyAll();
                notify = !closed && openId == id && announced;
                if (notify) {
                    announced = false;
                    ready = false;
                }
            }
            if (notify) {
                try {
                    listener.onClosed(msg);
                } catch (Throwable ignored) {
                }
            }
            handler.post(this::closeQuietly);
        }

        private void handleRemoteClose(String reason) {
            boolean notify = false;
            synchronized (lock) {
                if (linkClosed) return;
                linkClosed = true;
                failed = true;
                setupDone = false;
                error = reason;
                writeQueue.clear();
                writing = false;
                lock.notifyAll();
                notify = !closed && openId == id && announced;
                if (notify) {
                    announced = false;
                    ready = false;
                }
            }
            if (notify) {
                try {
                    listener.onClosed(reason);
                } catch (Throwable ignored) {
                }
            }
            closeQuietly();
        }

        void closeQuietly() {
            BluetoothGatt g;
            synchronized (lock) {
                linkClosed = true;
                writeQueue.clear();
                writing = false;
                setupDone = false;
                lock.notifyAll();
                g = gatt;
                gatt = null;
            }
            if (g != null) {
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
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }
}
