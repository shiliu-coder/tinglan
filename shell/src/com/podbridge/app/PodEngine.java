package com.podbridge.app;

import org.json.JSONObject;

/**
 * Decouples the UI WebView from components that must drive it while the
 * activity is merely backgrounded: the foreground service's notification
 * actions and the Quick Settings tile both dispatch through here.
 */
final class PodEngine {
    interface Host {
        void eval(String js);
    }

    private static volatile Host host;

    private PodEngine() {
    }

    static void attach(Host h) {
        host = h;
    }

    static void detach(Host h) {
        if (host == h) host = null;
    }

    /** True while a UI page is attached and able to run commands. */
    static boolean alive() {
        return host != null;
    }

    static void call(String script) {
        Host h = host;
        if (h != null) h.eval(script);
    }

    /** Invokes `window.__podNative.onNotificationAction(action)` in the page. */
    static void action(String action) {
        call("window.__podNative&&window.__podNative.onNotificationAction&&window.__podNative.onNotificationAction("
                + JSONObject.quote(action) + ")");
    }
}
