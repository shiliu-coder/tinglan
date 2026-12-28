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
 */
final class L2capClient {
    interface Listener {
        void onOpen();

        void onPacket(byte[] data);

        void onClosed(String reason);
    }

    static final int PSM = 0x1001;
    private static final String TAG = "PodBridge";

    private final Object writeLock = new Object();
    private volatile BluetoothSocket socket;
    private volatile OutputStream output;
    private volatile boolean closed;
    private volatile boolean announced;

    void open(final BluetoothAdapter adapter, final String address, final Listener listener) {
        new Thread(() -> {
            BluetoothSocket s = null;
            try {
                BluetoothDevice device = adapter.getRemoteDevice(address);
                s = device.createInsecureL2capChannel(PSM);
                s.connect();
                socket = s;
                output = s.getOutputStream();
                closed = false;
                announced = true;
                listener.onOpen();

                InputStream in = s.getInputStream();
                byte[] buffer = new byte[1024];
                while (!closed) {
                    int n = in.read(buffer);
                    if (n <= 0) break;
                    byte[] packet = new byte[n];
                    System.arraycopy(buffer, 0, packet, 0, n);
                    listener.onPacket(packet);
                }
                if (!closed) {
                    announced = false;
                    listener.onClosed("设备关闭了连接");
                }
            } catch (Exception e) {
                Log.w(TAG, "l2cap failed: " + e);
                closeQuietly(s);
                if (!closed) {
                    announced = false;
                    listener.onClosed(describe(e));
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

    /** Closes the channel; the reader loop stops without a callback. */
    void close() {
        closed = true;
        announced = false;
        BluetoothSocket s = socket;
        socket = null;
        output = null;
        closeQuietly(s);
    }

    boolean isOpen() {
        return announced && !closed;
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }

    private static String describe(Exception e) {
        if (e instanceof SecurityException) {
            return "系统拒绝了 L2CAP 连接（需要 Android 16 QPR3 / Android 17 / HyperOS 4 或更高版本）";
        }
        String msg = e.getMessage();
        return msg == null || msg.isEmpty() ? e.getClass().getSimpleName() : msg;
    }
}
