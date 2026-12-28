package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The L2CAP channel to the accessory's control port.
 *
 * Android 16 QPR3 / Android 17 (HyperOS 4) opened PSM 0x1001 to third-party
 * apps through the public createInsecureL2capChannel API; older releases
 * refuse it and the failure message is passed back to the UI.
 *
 * `BluetoothSocket.connect()` has no timeout of its own, so a watchdog closes
 * the socket after {@link #CONNECT_TIMEOUT_MS} and the attempt fails with an
 * explanatory message instead of hanging the UI in "connecting" forever.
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
                s = device.createInsecureL2capChannel(PSM);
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
                                ? "连接超时（设备 8 秒无响应）：请确认它是 AirPods / Beats 且系统蓝牙已连上"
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
        } catch (IOException e) {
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

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }

    private static String describe(Throwable e) {
        if (e instanceof SecurityException) {
            return "系统拒绝了 L2CAP 连接（需要 Android 16 QPR3 / Android 17 / HyperOS 4 或更高版本）";
        }
        String msg = e.getMessage();
        return msg == null || msg.isEmpty() ? e.getClass().getSimpleName() : msg;
    }
}
