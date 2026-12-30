package com.podbridge.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;

import com.podbridge.app.core.CapabilityMatrix;

/**
 * Shared receiver logic for the three TingLan widgets.
 *
 * <p>Cold taps never connect automatically: an unconnected / cold / unsupported tap
 * opens the app at a parameterized route (2.6.0: the cycle fallback lands on the
 * control page where the mode lives), while a connected hot runtime with matrix +
 * runtime mode support cycles the listening mode. The per-install token check stays
 * intact.</p>
 */
public abstract class BaseWidgetProvider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        PodWidgets.updateAll(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String action = intent == null ? null : intent.getAction();
            if (PodWidgets.ACTION_CYCLE.equals(action)) {
                if (!isTrustedWidgetAction(context, intent)) return;
                PodWidgets.Snap snap = PodWidgets.load(context);
                PodRuntime rt = PodRuntime.peek();
                boolean controllable = snap.connected
                        && CapabilityMatrix.modeAllowed(snap.family) && snap.modeCapable;
                if (rt != null && rt.connection() == PodRuntime.Connection.CONNECTED
                        && controllable && rt.modeControllable()) {
                    rt.cycleListeningMode();
                } else {
                    // 2.6.0: the cycle pill only exists on the device/status widgets, and the
                    // mode switch lives on the control page — deep-link there instead of home.
                    openRoute(context, "control");
                }
                PodWidgets.updateAll(context);
                return;
            }
            if (PodWidgets.ACTION_REFRESH.equals(action)) {
                if (!isTrustedWidgetAction(context, intent)) return;
                PodRuntime rt = PodRuntime.peek();
                if (rt != null) rt.refresh();
                PodWidgets.updateAll(context);
                return;
            }
            super.onReceive(context, intent);
        } catch (Throwable ignored) {
        }
    }

    /** 2.6.0: parameterized deep link; MainActivity.normalizeRoute validates unknown keys to home. */
    static void openRoute(Context context, String route) {
        try {
            Intent open = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("route", route)
                    .putExtra("noAutoConnect", true);
            context.startActivity(open);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isTrustedWidgetAction(Context context, Intent intent) {
        return intent != null && PodWidgets.validWidgetToken(context, intent.getStringExtra(PodWidgets.EXTRA_TOKEN));
    }
}
