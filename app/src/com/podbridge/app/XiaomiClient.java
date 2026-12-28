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
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.podbridge.app.core.XiaomiAuth;
import com.podbridge.app.core.XiaomiProtocol;

import java.io.IOException;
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

    private static final String TAG = "PodBridge";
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
        close();
        final long id = ++openId;
        closed = false;
        ready = false;
        announced = false;
        inbox.clear();
        IOException lastError = null;
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(address);
        } catch (Throwable t) {
            throw new IOException("无效的蓝牙地址：" + address);
        }

        // 1) Classic RFCOMM (preferred; works for dual-mode models).
        boolean usingGatt = false;
        for (UUID uuid : SERVICE_UUIDS) {
            if (closed || openId != id) throw new IOException("连接已取消");
            BluetoothSocket s = null;
            Thread watchdog = null;
            final Object attemptLock = new Object();
            final boolean[] settled = {false};
            final boolean[] timedOut = {false};
            try {
                s = device.createRfcommSocketToServiceRecord(uuid);
                connectingSocket = s;
                final BluetoothSocket connecting = s;
                watchdog = new Thread(() -> {
                    try {
                        Thread.sleep(CONNECT_WATCHDOG_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    synchronized (attemptLock) {
                        // Only close while connect() is still in flight; never race a completed connect.
                        if (!settled[0] && openId == id && socket == null && !closed) {
                            timedOut[0] = true;
                            closeQuietly(connecting);
                        }
                    }
                }, "xiaomi-connect-watchdog");
                watchdog.setDaemon(true);
                watchdog.start();
                s.connect();
                synchronized (attemptLock) {
                    settled[0] = true;
                }
                watchdog.interrupt();
                if (timedOut[0]) {
                    lastError = new IOException("RFCOMM 连接超时");
                    connectingSocket = null;
                    closeQuietly(s);
                    if (closed || openId != id) throw new IOException("连接已取消");
                    continue;
                }
                connectingSocket = null;
                if (closed || openId != id) {
                    closeQuietly(s);
                    throw new IOException("连接已取消");
                }
                socket = s;
                output = s.getOutputStream();
                startReader(s, id, listener);
                break;
            } catch (IOException e) {
                lastError = e;
                synchronized (attemptLock) {
                    settled[0] = true;
                }
                if (watchdog != null) watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                closeQuietly(s);
                if (closed || openId != id) throw new IOException("连接已取消");
            } catch (Throwable t) {
                lastError = new IOException("RFCOMM 连接失败：" + t.getMessage());
                synchronized (attemptLock) {
                    settled[0] = true;
                }
                if (watchdog != null) watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                closeQuietly(s);
                if (closed || openId != id) throw new IOException("连接已取消");
            }
        }

        // 2) BLE GATT fallback (service AF00, write AF05, notify AF06).
        if (socket == null) {
            try {
                openGatt(ctx, device, id, listener);
                usingGatt = true;
            } catch (IOException e) {
                closeSocketOnly();
                String rf = lastError != null && lastError.getMessage() != null ? lastError.getMessage() : "无可用串口服务";
                throw new IOException("无法建立小米/Redmi 控制通道（已尝试 RFCOMM FD2D/XiaoAI/SPP 与 BLE GATT AF00；RFCOMM："
                        + rf + "；GATT：" + (e.getMessage() == null ? "未知错误" : e.getMessage()) + "）");
            }
        }

        // 3) Protocol setup. If an RFCOMM socket connected but stayed silent
        //    (e.g. a non-RCSP SPP channel), close it and try the BLE GATT path once.
        XiaomiProtocol.TargetInfo info;
        Map<Integer, byte[]> config;
        try {
            authenticate();
            info = getTargetInfo();
            config = getInitialConfig();
        } catch (IOException e) {
            if (usingGatt) {
                closeSocketOnly();
                throw e;
            }
            closeSocketOnly();
            try {
                openGatt(ctx, device, id, listener);
                usingGatt = true;
                authenticate();
                info = getTargetInfo();
                config = getInitialConfig();
            } catch (IOException g) {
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
            if (f.isCommand()) continue;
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
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                if (!g.writeDescriptor(d)) {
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
