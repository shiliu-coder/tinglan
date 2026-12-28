package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.ParcelUuid;
import android.util.Log;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Classic-Bluetooth L2CAP channel to the accessory's AACP control port
 * (PSM 0x1001).
 *
 * Android's public createL2capChannel()/createInsecureL2capChannel() APIs only
 * create LE CoC sockets (TYPE_L2CAP_LE), which AirPods never accept for AAP.
 * AirPods need a BR/EDR L2CAP socket (TYPE_L2CAP = 3) that is authenticated and
 * encrypted, carrying Apple's AACP service UUID. Only hidden BluetoothSocket
 * constructors can build that; we therefore exempt the two Bluetooth classes
 * from hidden-API restrictions (LSPosed HiddenApiBypass, Apache-2.0), enumerate
 * the runtime constructors (their signatures differ between Android releases,
 * including new trailing parameters on Android 17) and construct a secure
 * socket with sensible fallbacks.
 *
 * connect() has no timeout of its own, so a watchdog closes the socket after
 * CONNECT_TIMEOUT_MS and the attempt fails with an explanatory message instead
 * of hanging in "connecting" forever.
 */
final class L2capClient {
    interface Listener {
        void onOpen();

        void onPacket(byte[] data);

        void onClosed(String reason);
    }

    static final int PSM = 0x1001;
    private static final String TAG = "PodBridge";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    /** BluetoothSocket.TYPE_L2CAP (classic BR/EDR connection-oriented channel). */
    private static final int TYPE_L2CAP = 3;
    /** Apple's AACP SDP service UUID carried by the secure L2CAP socket. */
    private static final UUID AACP_SERVICE = UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a");
    private static final ParcelUuid AACP_PARCEL_UUID = new ParcelUuid(AACP_SERVICE);

    private final int psm;
    private final UUID serviceUuid;
    private final ParcelUuid parcelUuid;
    private final boolean allowPublicFallback;

    L2capClient() {
        this(PSM, AACP_SERVICE, true);
    }

    /** Generic classic L2CAP channel (e.g. PSM 31 for Apple's ATT attribute channel). */
    L2capClient(int psm, UUID serviceUuid) {
        this(psm, serviceUuid, false);
    }

    private L2capClient(int psm, UUID serviceUuid, boolean allowPublicFallback) {
        this.psm = psm;
        this.serviceUuid = serviceUuid == null ? AACP_SERVICE : serviceUuid;
        this.parcelUuid = new ParcelUuid(this.serviceUuid);
        this.allowPublicFallback = allowPublicFallback;
    }

    private static boolean hiddenApiPrepared = false;
    private static boolean hiddenApiOk = false;

    private final Object writeLock = new Object();
    private volatile BluetoothSocket socket;
    private volatile BluetoothSocket connectingSocket;
    private volatile OutputStream output;
    private volatile boolean closed;
    private volatile boolean announced;
    private volatile long openId = 0;

    void open(final BluetoothAdapter adapter, final String address, final Listener listener) {
        closed = false;
        announced = false;
        final long id = ++openId;
        new Thread(() -> {
            BluetoothSocket s = null;
            Thread watchdog = null;
            final boolean[] timedOut = {false};
            try {
                BluetoothDevice device = adapter.getRemoteDevice(address);
                s = createSecureSocket(adapter, device);
                if (openId != id || closed) {
                    closeQuietly(s);
                    return;
                }
                connectingSocket = s;
                final BluetoothSocket connecting = s;
                watchdog = new Thread(() -> {
                    try {
                        Thread.sleep(CONNECT_TIMEOUT_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (openId == id && !announced && !closed) {
                        timedOut[0] = true;
                        closeQuietly(connecting);
                    }
                }, "aacp-connect-watchdog");
                watchdog.setDaemon(true);
                watchdog.start();
                s.connect();
                watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                if (openId != id || closed) {
                    closeQuietly(s);
                    return;
                }
                socket = s;
                output = s.getOutputStream();
                announced = true;
                listener.onOpen();

                InputStream in = s.getInputStream();
                byte[] buffer = new byte[1024];
                while (!closed && openId == id) {
                    int n = in.read(buffer);
                    if (n <= 0) break;
                    byte[] packet = new byte[n];
                    System.arraycopy(buffer, 0, packet, 0, n);
                    listener.onPacket(packet);
                }
                if (!closed && openId == id) {
                    announced = false;
                    listener.onClosed("设备关闭了连接");
                }
            } catch (Throwable e) {
                Log.w(TAG, "l2cap failed: " + e);
                if (watchdog != null) watchdog.interrupt();
                if (connectingSocket == s) connectingSocket = null;
                closeQuietly(s);
                if (openId == id && !closed) {
                    announced = false;
                    try {
                        listener.onClosed(timedOut[0]
                                ? "连接超时（8 秒无响应）：请先在系统蓝牙里连接 AirPods（开盖或佩戴），再试一次"
                                : describe(e));
                    } catch (Throwable t) {
                        Log.w(TAG, "onClosed failed: " + t);
                    }
                }
            }
        }, "aacp-connect").start();
    }

    boolean send(byte[] data) {
        OutputStream out = output;
        if (out == null || closed || data == null || data.length == 0) return false;
        try {
            synchronized (writeLock) {
                out.write(data);
                out.flush();
            }
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "l2cap write failed: " + e);
            return false;
        }
    }

    /** Closes the channel; any in-flight connect attempt is cancelled silently. */
    void close() {
        openId++;
        closed = true;
        announced = false;
        BluetoothSocket c = connectingSocket;
        connectingSocket = null;
        BluetoothSocket s = socket;
        socket = null;
        output = null;
        closeQuietly(c);
        closeQuietly(s);
    }

    boolean isOpen() {
        return announced && !closed;
    }

    // ---- secure BR/EDR socket creation -------------------------------------

    private static synchronized void prepareHiddenApi() {
        if (hiddenApiPrepared) return;
        hiddenApiPrepared = true;
        hiddenApiOk = HiddenApi.prepare();
    }

    private BluetoothSocket createSecureSocket(BluetoothAdapter adapter, BluetoothDevice device) throws IOException {
        prepareHiddenApi();
        List<String> errors = new ArrayList<>();
        List<Candidate> candidates = findConstructors(adapter, device);
        if (candidates.isEmpty()) errors.add("未找到可用的 BluetoothSocket 安全构造器");
        for (Candidate c : candidates) {
            try {
                Object obj = HiddenApiBypass.newInstance(BluetoothSocket.class, c.args);
                if (obj instanceof BluetoothSocket) {
                    Log.i(TAG, "l2cap: secure socket via HiddenApiBypass.newInstance(" + c.label + ")");
                    return (BluetoothSocket) obj;
                }
            } catch (Throwable t) {
                errors.add("构造 " + c.label + " 失败: " + t);
                Log.w(TAG, "l2cap ctor " + c.label + " failed: " + t);
                // Ordinary reflection can succeed once the exemption is active.
                try {
                    Constructor<?> ctor = HiddenApiBypass.getDeclaredConstructor(BluetoothSocket.class, c.paramTypes);
                    ctor.setAccessible(true);
                    Object obj = ctor.newInstance(c.args);
                    if (obj instanceof BluetoothSocket) {
                        Log.i(TAG, "l2cap: secure socket via reflection(" + c.label + ")");
                        return (BluetoothSocket) obj;
                    }
                } catch (Throwable t2) {
                    Log.w(TAG, "l2cap reflection ctor " + c.label + " failed: " + t2);
                }
            }
        }
        // Hidden convenience method present on several Android releases.
        try {
            Object obj = HiddenApiBypass.invoke(BluetoothDevice.class, device, "createL2capSocket", psm);
            if (obj instanceof BluetoothSocket) {
                Log.i(TAG, "l2cap: secure socket via hidden createL2capSocket");
                return (BluetoothSocket) obj;
            }
        } catch (Throwable t) {
            errors.add("createL2capSocket: " + t);
            Log.w(TAG, "l2cap createL2capSocket failed: " + t);
        }
        // Last resort for AACP only: public API (LE-only; kept only so an exotic stack can still try).
        if (allowPublicFallback) {
            try {
                BluetoothSocket s = device.createInsecureL2capChannel(psm);
                Log.w(TAG, "l2cap: WARNING fell back to public LE createInsecureL2capChannel");
                return s;
            } catch (Throwable t) {
                errors.add("public: " + t);
            }
        }
        String detail = errors.isEmpty() ? "unknown" : join(errors);
        Log.w(TAG, "l2cap: secure socket creation failed psm=" + psm + ": " + detail);
        throw new IOException("无法建立安全 L2CAP 通道（PSM " + psm + "，Android " + android.os.Build.VERSION.RELEASE
                + " / API " + android.os.Build.VERSION.SDK_INT + "）：" + detail);
    }

    private static final class Candidate {
        final String label;
        final Class<?>[] paramTypes;
        final Object[] args;
        final int score;

        Candidate(String label, Class<?>[] paramTypes, Object[] args, int score) {
            this.label = label;
            this.paramTypes = paramTypes;
            this.args = args;
            this.score = score;
        }
    }

    private List<Candidate> findConstructors(BluetoothAdapter adapter, BluetoothDevice device) {
        List<Candidate> out = new ArrayList<>();
        List<Executable> executables = new ArrayList<>();
        try {
            for (Constructor<?> c : BluetoothSocket.class.getDeclaredConstructors()) executables.add(c);
        } catch (Throwable ignored) {
        }
        if (executables.isEmpty()) {
            try {
                executables.addAll(HiddenApiBypass.getDeclaredMethods(BluetoothSocket.class));
            } catch (Throwable ignored) {
            }
        }
        for (Executable e : executables) {
            if (!(e instanceof Constructor)) continue;
            Class<?>[] p;
            try {
                p = e.getParameterTypes();
            } catch (Throwable t) {
                continue;
            }
            Candidate c = matchTemplate(p, adapter, device);
            if (c != null) out.add(c);
        }
        Collections.sort(out, Comparator.comparingInt(c -> c.score));
        return out;
    }

    private Candidate matchTemplate(Class<?>[] p, BluetoothAdapter adapter, BluetoothDevice device) {
        final int n = p.length;
        // Android 17+: (BluetoothAdapter, BluetoothDevice, int type, boolean auth, boolean encrypt, int psm, ParcelUuid[, extras...])
        if (n >= 7 && p[0] == BluetoothAdapter.class && p[1] == BluetoothDevice.class && p[2] == int.class
                && p[3] == boolean.class && p[4] == boolean.class && p[5] == int.class && isUuidType(p[6])) {
            Object[] a = new Object[n];
            a[0] = adapter;
            a[1] = device;
            a[2] = TYPE_L2CAP;
            a[3] = Boolean.TRUE;
            a[4] = Boolean.TRUE;
            a[5] = psm;
            a[6] = uuidValue(p[6]);
            fillExtras(a, p, 7);
            return new Candidate(label(p), p, a, 1);
        }
        // (BluetoothAdapter, BluetoothDevice, int type, int fd, boolean auth, boolean encrypt, int psm, ParcelUuid...)
        if (n >= 8 && p[0] == BluetoothAdapter.class && p[1] == BluetoothDevice.class && p[2] == int.class
                && p[3] == int.class && p[4] == boolean.class && p[5] == boolean.class && p[6] == int.class
                && isUuidType(p[7])) {
            Object[] a = new Object[n];
            a[0] = adapter;
            a[1] = device;
            a[2] = TYPE_L2CAP;
            a[3] = -1;
            a[4] = Boolean.TRUE;
            a[5] = Boolean.TRUE;
            a[6] = psm;
            a[7] = uuidValue(p[7]);
            fillExtras(a, p, 8);
            return new Candidate(label(p), p, a, 2);
        }
        // (BluetoothDevice, int type, boolean auth, boolean encrypt, int psm, ParcelUuid[, extras...])
        if (n >= 6 && p[0] == BluetoothDevice.class && p[1] == int.class && p[2] == boolean.class
                && p[3] == boolean.class && p[4] == int.class && isUuidType(p[5])) {
            Object[] a = new Object[n];
            a[0] = device;
            a[1] = TYPE_L2CAP;
            a[2] = Boolean.TRUE;
            a[3] = Boolean.TRUE;
            a[4] = psm;
            a[5] = uuidValue(p[5]);
            fillExtras(a, p, 6);
            return new Candidate(label(p), p, a, 3);
        }
        // (BluetoothDevice, int type, int fd, boolean auth, boolean encrypt, int psm, ParcelUuid[, extras...])
        if (n >= 7 && p[0] == BluetoothDevice.class && p[1] == int.class && p[2] == int.class
                && p[3] == boolean.class && p[4] == boolean.class && p[5] == int.class && isUuidType(p[6])) {
            Object[] a = new Object[n];
            a[0] = device;
            a[1] = TYPE_L2CAP;
            a[2] = -1;
            a[3] = Boolean.TRUE;
            a[4] = Boolean.TRUE;
            a[5] = psm;
            a[6] = uuidValue(p[6]);
            fillExtras(a, p, 7);
            return new Candidate(label(p), p, a, 4);
        }
        // (int type, int fd, boolean auth, boolean encrypt, BluetoothDevice, int psm, ParcelUuid[, extras...])
        if (n >= 7 && p[0] == int.class && p[1] == int.class && p[2] == boolean.class && p[3] == boolean.class
                && p[4] == BluetoothDevice.class && p[5] == int.class && isUuidType(p[6])) {
            Object[] a = new Object[n];
            a[0] = TYPE_L2CAP;
            a[1] = -1;
            a[2] = Boolean.TRUE;
            a[3] = Boolean.TRUE;
            a[4] = device;
            a[5] = psm;
            a[6] = uuidValue(p[6]);
            fillExtras(a, p, 7);
            return new Candidate(label(p), p, a, 5);
        }
        // (int type, boolean auth, boolean encrypt, BluetoothDevice, int psm, ParcelUuid[, extras...])
        if (n >= 6 && p[0] == int.class && p[1] == boolean.class && p[2] == boolean.class
                && p[3] == BluetoothDevice.class && p[4] == int.class && isUuidType(p[5])) {
            Object[] a = new Object[n];
            a[0] = TYPE_L2CAP;
            a[1] = Boolean.TRUE;
            a[2] = Boolean.TRUE;
            a[3] = device;
            a[4] = psm;
            a[5] = uuidValue(p[5]);
            fillExtras(a, p, 6);
            return new Candidate(label(p), p, a, 6);
        }
        // (int type, boolean auth, boolean encrypt, int psm, ParcelUuid[, extras...])
        if (n >= 5 && p[0] == int.class && p[1] == boolean.class && p[2] == boolean.class
                && p[3] == int.class && isUuidType(p[4])) {
            Object[] a = new Object[n];
            a[0] = TYPE_L2CAP;
            a[1] = Boolean.TRUE;
            a[2] = Boolean.TRUE;
            a[3] = psm;
            a[4] = uuidValue(p[4]);
            fillExtras(a, p, 5);
            return new Candidate(label(p), p, a, 7);
        }
        return null;
    }

    private static boolean isUuidType(Class<?> c) {
        return c == ParcelUuid.class || c == UUID.class;
    }

    private Object uuidValue(Class<?> c) {
        return c == UUID.class ? serviceUuid : parcelUuid;
    }

    private static void fillExtras(Object[] a, Class<?>[] p, int from) {
        for (int i = from; i < p.length; i++) {
            Class<?> t = p[i];
            if (!t.isPrimitive()) {
                a[i] = null;
            } else if (t == boolean.class) {
                a[i] = Boolean.FALSE;
            } else if (t == int.class) {
                a[i] = 0;
            } else if (t == long.class) {
                a[i] = 0L;
            } else if (t == byte.class) {
                a[i] = (byte) 0;
            } else if (t == short.class) {
                a[i] = (short) 0;
            } else if (t == char.class) {
                a[i] = '\0';
            } else if (t == float.class) {
                a[i] = 0f;
            } else {
                a[i] = 0d;
            }
        }
    }

    private static String label(Class<?>[] p) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(p[i].getSimpleName());
        }
        return sb.toString();
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            if (sb.length() > 0) sb.append("；");
            sb.append(s);
        }
        return sb.toString();
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }

    private static String describe(Throwable e) {
        if (e instanceof SecurityException) {
            return "系统拒绝了 L2CAP 连接：请确认已授予“附近的设备”权限，并先在系统蓝牙中连接耳机；部分 ROM 仅在 Android 16 QPR3 / Android 17（HyperOS 4）放宽经典 L2CAP";
        }
        if (e instanceof NoSuchMethodException || e instanceof NoClassDefFoundError || e instanceof IllegalAccessException) {
            return "系统隐藏了经典蓝牙 L2CAP 接口（Android " + android.os.Build.VERSION.RELEASE + "）：" + e.getMessage();
        }
        String msg = e.getMessage();
        if (msg == null) msg = e.getClass().getSimpleName();
        if (msg.contains("ACL") || msg.contains("connection failed") || msg.contains("read failed")
                || msg.contains("socket might closed") || msg.contains("Broken pipe") || msg.contains("Connection refused")) {
            return "蓝牙连接失败（" + msg + "）：请先在系统“蓝牙”里连接 AirPods（开盖或佩戴）并靠近手机，再点“连接”重试";
        }
        return msg;
    }
}
