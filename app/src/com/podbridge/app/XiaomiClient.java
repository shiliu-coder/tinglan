package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import android.util.Log;

import com.podbridge.app.core.XiaomiAuth;
import com.podbridge.app.core.XiaomiProtocol;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Xiaomi / Redmi / POCO earbuds control channel: RCSP over Bluetooth Classic
 * RFCOMM (Xiaomi MIUI UUID, XiaoAI UUID and plain SPP fallback), challenge-response
 * authentication, request/response correlation and unsolicited challenge replies.
 */
final class XiaomiClient {
    interface Listener {
        /** Called on the worker thread once the channel is authenticated and initial data was read. */
        void onReady(XiaomiProtocol.TargetInfo info, Map<Integer, byte[]> config);

        /** Called from the reader thread when an established channel closes unexpectedly. */
        void onClosed(String reason);
    }

    private static final String TAG = "PodBridge";
    private static final UUID[] SERVICE_UUIDS = {
            UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("00001101-0000-1000-8000-008584d01810"),
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"),
    };
    private static final int CONNECT_WATCHDOG_MS = 6000;
    private static final int AUTH_TIMEOUT_MS = 8000;
    private static final int REQUEST_TIMEOUT_MS = 5000;

    private final Object writeLock = new Object();
    private final LinkedBlockingQueue<XiaomiProtocol.Frame> inbox = new LinkedBlockingQueue<>();
    private final SecureRandom random = new SecureRandom();

    private volatile BluetoothSocket socket;
    private volatile BluetoothSocket connectingSocket;
    private volatile OutputStream output;
    private volatile boolean closed = true;
    private volatile boolean ready = false;
    private volatile boolean announced = false;
    private volatile long openId = 0;
    private int nextSeq = 1;

    boolean isOpen() {
        return ready && !closed;
    }

    /**
     * Blocks the calling worker thread until connected, authenticated and the initial
     * target info + config snapshot have been read. Throws on failure; on success
     * {@link Listener#onReady} is invoked before returning.
     */
    void open(BluetoothAdapter adapter, String address, Listener listener) throws IOException {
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
        for (UUID uuid : SERVICE_UUIDS) {
            if (closed || openId != id) throw new IOException("连接已取消");
            BluetoothSocket s = null;
            Thread watchdog = null;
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
                    if (openId == id && !ready && !closed) {
                        closeQuietly(connecting);
                    }
                }, "xiaomi-connect-watchdog");
                watchdog.setDaemon(true);
                watchdog.start();
                s.connect();
                watchdog.interrupt();
                connectingSocket = null;
                if (closed || openId != id) {
                    closeQuietly(s);
                    throw new IOException("连接已取消");
                }
                socket = s;
                output = s.getOutputStream();
                startReader(s, id, listener);
                try {
                    authenticate();
                    XiaomiProtocol.TargetInfo info = getTargetInfo();
                    Map<Integer, byte[]> config = getConfig(
                            XiaomiProtocol.CONFIG_EQ_PRESET,
                            XiaomiProtocol.CONFIG_NOISE_STATE,
                            XiaomiProtocol.CONFIG_IN_EAR,
                            XiaomiProtocol.CONFIG_SERIAL);
                    if (closed || openId != id) throw new IOException("连接已取消");
                    ready = true;
                    announced = true;
                    listener.onReady(info, config);
                    return;
                } catch (IOException e) {
                    // Setup failed after the socket opened: close quietly (do not announce onClosed).
                    closeSocketOnly();
                    throw e;
                }
            } catch (IOException e) {
                lastError = e;
                if (watchdog != null) watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                closeQuietly(s);
                if (closed || openId != id) throw new IOException("连接已取消");
            } catch (Throwable t) {
                lastError = new IOException("RFCOMM 连接失败：" + t.getMessage());
                if (watchdog != null) watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                closeQuietly(s);
                if (closed || openId != id) throw new IOException("连接已取消");
            }
        }
        closeSocketOnly();
        String detail = lastError != null && lastError.getMessage() != null ? lastError.getMessage() : "设备未提供 RCSP 串口服务";
        throw new IOException("无法建立小米/Redmi 控制通道（已尝试 FD2D / XiaoAI / SPP 串口）：" + detail);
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
        if (c != null && c != s) closeQuietly(c);
        closeQuietly(s);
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
                        if (f.isCommand() && f.opcode == XiaomiProtocol.OP_AUTH_CHECK && f.payload.length >= 18) {
                            // Earbuds initiated their own challenge: answer with the same transform.
                            byte[] challenge = Arrays.copyOfRange(f.payload, 2, 18);
                            byte[] resp = XiaomiAuth.respond(challenge);
                            byte[] payload = new byte[3 + resp.length];
                            payload[0] = 0x00;          // status ok
                            payload[1] = f.payload[0];  // echo sequence
                            payload[2] = 0x01;          // protocol version
                            System.arraycopy(resp, 0, payload, 3, resp.length);
                            try {
                                writeFrame(new XiaomiProtocol.Frame(XiaomiProtocol.APP_AUTH, XiaomiProtocol.OP_AUTH_CHECK, payload));
                            } catch (Throwable e) {
                                Log.w(TAG, "xiaomi device challenge reply failed: " + e);
                            }
                            continue;
                        }
                        inbox.offer(f);
                    }
                }
            } catch (Throwable e) {
                if (!closed && openId == id) reason = "控制通道读取失败：" + e.getMessage();
            }
            // Only the reader owning the current socket may report closure. A failed
            // setup attempt (e.g. silent SPP channel) exits after closeSocketOnly()
            // while a later UUID attempt may already be connected; without this guard
            // it could mark the new connection unready or emit a spurious onClosed.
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

    private void writeFrame(XiaomiProtocol.Frame frame) throws IOException {
        OutputStream out = output;
        if (out == null || closed) throw new IOException("控制通道未连接");
        byte[] bytes = frame.encode();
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
        if (socket == null || closed) throw new IOException("控制通道未连接");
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

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }
}
