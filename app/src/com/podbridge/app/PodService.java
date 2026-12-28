package com.podbridge.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * Foreground service that keeps the process alive while the runtime holds a
 * connection (or is reconnecting). It also carries the notification actions,
 * which talk to {@link PodRuntime} directly — no UI or WebView is involved.
 */
public final class PodService extends Service {
    static final String ACTION_START = "com.podbridge.app.action.START";
    static final String ACTION_CYCLE = "com.podbridge.app.action.CYCLE";
    static final String ACTION_DISCONNECT = "com.podbridge.app.action.DISCONNECT";
    static final String ACTION_STOP = "com.podbridge.app.action.STOP";

    private static volatile boolean running = false;

    static boolean isRunning() {
        return running;
    }

    static void ensureRunning(Context context) {
        try {
            context.startForegroundService(new Intent(context.getApplicationContext(), PodService.class).setAction(ACTION_START));
        } catch (Exception e) {
            Log.w("PodBridge", "ensureRunning: " + e);
        }
    }

    static void stop(Context context) {
        try {
            context.stopService(new Intent(context.getApplicationContext(), PodService.class));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        PodNotify.ensureChannel(this);
        startForegroundCompat();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            running = false;
            stopForeground(true);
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
            stopForeground(true);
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
        } catch (Exception ignored) {
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            stopForeground(true);
        } catch (Exception ignored) {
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
        } catch (Exception e) {
            Log.w("PodBridge", "startForeground refused: " + e);
            running = false;
            stopSelf();
        }
    }
}
