package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.util.Log;

import com.podbridge.app.core.AppleAtt;

import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Raw ATT-over-classic-L2CAP client for Apple's PSM 31 attribute channel on
 * AirPods. The channel is only usable when the system identifies the phone as
 * an Apple device; on a stock non-Apple environment the connection is refused
 * and callers fall back to an explanatory message.
 */
final class AttClient {
    interface Listener {
        void onClosed(String reason);

        void onNotification(int handle, byte[] value);
    }

    private static final String TAG = "PodBridge";
    private static final int OPEN_TIMEOUT_MS = 10000;
    private static final int REQUEST_TIMEOUT_MS = 2500;
    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    private final L2capClient l2cap = new L2capClient(31, ZERO_UUID);
    private final Object lock = new Object();
    private final LinkedBlockingQueue<byte[]> responses = new LinkedBlockingQueue<>();
    private volatile boolean ready;
    private volatile boolean announced;
    private volatile boolean failed;
    private volatile String failReason;
    private volatile long openId;
    private Listener listener;

    boolean isOpen() {
        return ready;
    }

    void open(BluetoothAdapter adapter, String address, Listener listener) throws IOException {
        close();
        final long id = ++openId;
        this.listener = listener;
        ready = false;
        announced = false;
        failed = false;
        failReason = null;
        responses.clear();
        l2cap.open(adapter, address, new L2capClient.Listener() {
            @Override
            public void onOpen() {
                synchronized (lock) {
                    if (id != openId) {
                        l2cap.close();
                        return;
                    }
                    ready = true;
                    lock.notifyAll();
                }
            }

            @Override
            public void onPacket(byte[] data) {
                if (data == null || data.length == 0) return;
                int op = data[0] & 0xFF;
                if (op == AppleAtt.OP_NOTIFICATION) {
                    AppleAtt.Notification n = AppleAtt.parseNotification(data);
                    if (n != null) {
                        Listener l = AttClient.this.listener;
                        if (l != null) {
                            try {
                                l.onNotification(n.handle, n.value);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                } else {
                    responses.offer(data);
                }
            }

            @Override
            public void onClosed(String reason) {
                boolean notify = false;
                synchronized (lock) {
                    if (id != openId) return;
                    ready = false;
                    notify = announced;
                    if (!notify) {
                        failed = true;
                        failReason = reason;
                        lock.notifyAll();
                    }
                }
                if (notify) {
                    Listener l = AttClient.this.listener;
                    if (l != null) {
                        try {
                            l.onClosed(reason);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        });
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(OPEN_TIMEOUT_MS);
        synchronized (lock) {
            while (!ready && !failed && id == openId) {
                long remain = deadline - System.nanoTime();
                if (remain <= 0) break;
                try {
                    TimeUnit.NANOSECONDS.timedWait(lock, remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!ready || id != openId) {
                l2cap.close();
                String detail = failReason != null && !failReason.isEmpty() ? "（" + failReason + "）" : "";
                throw new IOException("AirPods ATT 通道（L2CAP PSM 31）不可用" + detail
                        + "：需要系统把手机识别为 Apple 设备（Android 17 / HyperOS 4 适配）");
            }
            announced = true;
        }
    }

    void close() {
        openId++;
        ready = false;
        announced = false;
        l2cap.close();
        responses.clear();
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    byte[] readHandle(int handle, int timeoutMs) {
        if (!ready) return null;
        responses.clear();
        try {
            send(AppleAtt.readRequest(handle));
        } catch (Throwable t) {
            return null;
        }
        long deadline = System.currentTimeMillis() + Math.max(100, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            try {
                byte[] pdu = responses.poll(Math.max(10, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (pdu == null) break;
                byte[] value = AppleAtt.readResponseValue(pdu);
                if (value != null) return value;
                if ((pdu[0] & 0xFF) == 0x01) return null; // ATT error response
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    boolean writeHandle(int handle, byte[] value, int timeoutMs) {
        if (!ready) return false;
        responses.clear();
        try {
            send(AppleAtt.writeRequest(handle, value));
        } catch (Throwable t) {
            return false;
        }
        long deadline = System.currentTimeMillis() + Math.max(100, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            try {
                byte[] pdu = responses.poll(Math.max(10, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (pdu == null) break;
                if (AppleAtt.isWriteResponse(pdu)) return true;
                if ((pdu[0] & 0xFF) == 0x01) return false; // ATT error response
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    int readTimeout() {
        return REQUEST_TIMEOUT_MS;
    }

    private void send(byte[] pdu) {
        if (!l2cap.send(pdu)) throw new IllegalStateException("ATT write failed");
    }

    static {
        // keep log tag referenced in release builds too
        Log.isLoggable(TAG, Log.DEBUG);
    }
}
