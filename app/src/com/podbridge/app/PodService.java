package com.podbridge.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * Foreground service that keeps the process alive while the runtime holds a
 * connection (or is reconnecting). It also carries the notification actions,
 * which talk to {@link PodRuntime} directly — no UI or WebView is involved.
 *
 * startForegroundService() has a hard contract: the service must call
 * startForeground() before it is stopped, otherwise the system kills the app
 * with ForegroundServiceDidNotStartInTimeException. A fast L2CAP failure can
 * request stop before onCreate() has even run, so stop requests are deferred
 * until the foreground notification is actually up.
 */
public final class PodService extends Service {
    static final String ACTION_START = "com.podbridge.app.action.START";
    static final String ACTION_CYCLE = "com.podbridge.app.action.CYCLE";
    static final String ACTION_DISCONNECT = "com.podbridge.app.action.DISCONNECT";
    static final String ACTION_STOP = "com.podbridge.app.action.STOP";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long START_WAIT_TIMEOUT_MS = 5000;

    private static volatile boolean running = false;
    private static volatile boolean foregroundActive = false;
    /** startForegroundService() was called and startForeground() has not completed yet. */
    private static volatile boolean starting = false;
    private static volatile boolean stopPending = false;
    private static volatile long startRequestedAt = 0;

    static boolean isRunning() {
        return running;
    }

    static void ensureRunning(Context context) {
        try {
            Context app = context.getApplicationContext();
            stopPending = false;
            if (!foregroundActive && !starting) {
                starting = true;
                startRequestedAt = SystemClock.uptimeMillis();
            }
            app.startForegroundService(new Intent(app, PodService.class).setAction(ACTION_START));
        } catch (Throwable e) {
            starting = false;
            Log.w("PodBridge", "ensureRunning: " + e);
        }
    }

    static void stop(Context context) {
        try {
            final Context app = context.getApplicationContext();
            if (!starting) {
                stopNow(app);
                return;
            }
            stopPending = true;
            pollStop(app);
        } catch (Throwable e) {
            Log.w("PodBridge", "stop: " + e);
        }
    }

    private static void pollStop(final Context app) {
        MAIN.postDelayed(() -> {
            try {
                if (!stopPending) return;
                if (!starting) {
                    stopPending = false;
                    stopNow(app);
                } else if (SystemClock.uptimeMillis() - startRequestedAt > START_WAIT_TIMEOUT_MS) {
                    stopPending = false;
                    starting = false;
                    stopNow(app);
                } else {
                    pollStop(app);
                }
            } catch (Throwable ignored) {
            }
        }, 50);
    }

    private static void stopNow(Context app) {
        try {
            app.stopService(new Intent(app, PodService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        try {
            PodNotify.ensureChannel(this);
        } catch (Throwable ignored) {
        }
        startForegroundCompat();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            return handleStart(intent, flags, startId);
        } catch (Throwable t) {
            Log.w("PodBridge", "service start failed", t);
            return START_NOT_STICKY;
        }
    }

    private int handleStart(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (stopPending || ACTION_STOP.equals(action)) {
            stopPending = false;
            running = false;
            try {
                stopForeground(true);
            } catch (Throwable ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null) {
            // System restarted the sticky service after the process died:
            // reconnect when a saved device + auto-connect are configured.
            PodRuntime rt = PodRuntime.get(this);
            if (rt.hasSavedDevice() && rt.autoConnect()) {
                rt.autoConnectIfEnabled();
                return START_STICKY;
            }
            running = false;
            try {
                stopForeground(true);
            } catch (Throwable ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        PodRuntime runtime = PodRuntime.peek();
        if (ACTION_CYCLE.equals(action)) {
            if (runtime != null) runtime.cycleListeningMode();
        } else if (ACTION_DISCONNECT.equals(action)) {
            if (runtime != null) runtime.disconnect();
        }
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(PodNotify.ID, PodNotify.build(this));
        } catch (Throwable ignored) {
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        foregroundActive = false;
        starting = false;
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startForegroundCompat() {
        try {
            Notification notification = PodNotify.build(this);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(PodNotify.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(PodNotify.ID, notification);
            }
            foregroundActive = true;
            starting = false;
        } catch (Throwable e) {
            Log.w("PodBridge", "startForeground refused: " + e);
            foregroundActive = false;
            starting = false;
            running = false;
            try {
                stopSelf();
            } catch (Throwable ignored) {
            }
        }
    }
}
