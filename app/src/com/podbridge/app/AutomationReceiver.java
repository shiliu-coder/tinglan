package com.podbridge.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.podbridge.app.core.Automation;

/**
 * External automation entry for Tasker / Termux / system shortcuts, e.g.
 * {@code adb shell am broadcast -a com.podbridge.app.action.CONNECT_LAST}.
 * Only actions on the {@link Automation} allow-list are handled; results are
 * shown as a toast and written to the diag event log.
 */
public final class AutomationReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (!Automation.isSupported(action)) return;
        PodRuntime rt = PodRuntime.peek();
        if (rt == null) rt = PodRuntime.get(context);
        final PodRuntime runtime = rt;
        String result;
        try {
            if (Automation.CONNECT_LAST.equals(action)) {
                result = runtime.automationConnectLast();
            } else if (Automation.DISCONNECT.equals(action)) {
                result = runtime.automationDisconnect();
            } else {
                result = runtime.automationCycleMode();
            }
        } catch (Throwable t) {
            PodApp.report(context, "automation " + action, t);
            return;
        }
        runtime.diag("automation: " + Automation.describe(action));
        Toast.makeText(context, "听澜 · " + result, Toast.LENGTH_SHORT).show();
    }
}