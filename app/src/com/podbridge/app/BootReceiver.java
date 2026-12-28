package com.podbridge.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Reconnects after boot / app update when the user enabled auto-connect.
 * HyperOS requires the "自启动" permission for this broadcast to arrive.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            try {
                PodRuntime.get(context).autoConnectIfEnabled();
            } catch (Throwable t) {
                android.util.Log.w("PodBridge", "boot receiver: " + t);
            }
        }
    }
}
