package com.podbridge.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;

/** Shared receiver logic for the three TingLan widgets. */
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
                PodRuntime rt = PodRuntime.get(context);
                if (rt.connection() == PodRuntime.Connection.CONNECTED) rt.cycleListeningMode();
                else rt.autoConnectIfEnabled();
                PodWidgets.updateAll(context);
                return;
            }
            if (PodWidgets.ACTION_REFRESH.equals(action)) {
                if (!isTrustedWidgetAction(context, intent)) return;
                PodRuntime rt = PodRuntime.get(context);
                rt.refresh();
                rt.autoConnectIfEnabled();
                PodWidgets.updateAll(context);
                return;
            }
            super.onReceive(context, intent);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isTrustedWidgetAction(Context context, Intent intent) {
        return intent != null && PodWidgets.validWidgetToken(context, intent.getStringExtra(PodWidgets.EXTRA_TOKEN));
    }
}
