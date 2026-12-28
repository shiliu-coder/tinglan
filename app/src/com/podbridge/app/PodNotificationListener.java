package com.podbridge.app;

import android.service.notification.NotificationListenerService;

/**
 * Minimal notification listener. Its only purpose is to grant PodBridge the
 * MediaSessionManager trusted-controller capability (without the signature
 * MEDIA_CONTENT_CONTROL permission): that is how ear detection and stem presses
 * play / pause / skip the currently active media app on modern Android.
 */
public final class PodNotificationListener extends NotificationListenerService {
    @Override
    public void onListenerConnected() {
        try {
            super.onListenerConnected();
            PodRuntime rt = PodRuntime.peek();
            if (rt != null) rt.onNotificationAccessChanged();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onListenerDisconnected() {
        try {
            super.onListenerDisconnected();
            PodRuntime rt = PodRuntime.peek();
            if (rt != null) rt.onNotificationAccessChanged();
        } catch (Throwable ignored) {
        }
    }
}
