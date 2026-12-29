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
 * opens the app at route=home, while a connected hot runtime with matrix + runtime
 * mode support cycles the listening mode. The per-install token check stays intact.</p>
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
                    openHome(context);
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

    private static void openHome(Context context) {
        try {
            Intent open = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("route", "home")
                    .putExtra("noAutoConnect", true);
            context.startActivity(open);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isTrustedWidgetAction(Context context, Intent intent) {
        return intent != null && PodWidgets.validWidgetToken(context, intent.getStringExtra(PodWidgets.EXTRA_TOKEN));
    }
}
