package com.podbridge.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;

import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Session;

import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;

/** Home-screen widgets: 2x2 battery, 4x2 device card, 4x1 status strip (standard AppWidget). */
public final class PodWidgets {
    public static final String ACTION_CYCLE = "com.podbridge.app.action.WIDGET_CYCLE";
    public static final String ACTION_REFRESH = "com.podbridge.app.action.WIDGET_REFRESH";
    static final String EXTRA_TOKEN = "com.podbridge.app.extra.WIDGET_TOKEN";
    private static final Object TOKEN_LOCK = new Object();

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Context pendingCtx;
    private static final Runnable FLUSH = () -> {
        Context c = pendingCtx;
        if (c != null) flush(c);
    };

    private PodWidgets() {
    }

    /**
     * Per-install random token embedded in widget PendingIntents. Because widget
     * providers must be exported for AppWidgetManager, this prevents other apps
     * from forging WIDGET_CYCLE / WIDGET_REFRESH broadcasts.
     */
    static String widgetToken(Context ctx) {
        synchronized (TOKEN_LOCK) {
            SharedPreferences sp = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
            String t = sp.getString("widget.token", null);
            if (t != null && t.length() >= 32) return t;
            byte[] rnd = new byte[16];
            new SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder(32);
            for (byte b : rnd) sb.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xFF));
            t = sb.toString();
            sp.edit().putString("widget.token", t).apply();
            return t;
        }
    }

    static boolean validWidgetToken(Context ctx, String token) {
        if (token == null || token.isEmpty()) return false;
        String expected = widgetToken(ctx);
        return MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static final class Snap {
        String name = "AirPods";
        boolean connected;
        boolean connecting;
        int left = -1, right = -1, caseLevel = -1, single = -1;
        boolean leftChg, rightChg, caseChg;
        int mode;
        String ear = "unknown";
        long at;
    }

    static Snap load(Context ctx) {
        Snap s = new Snap();
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
            String saved = prefs.getString(PodRuntime.KEY_NAME, null);
            if (saved != null && !saved.isEmpty()) s.name = saved;
            String raw = prefs.getString(PodRuntime.KEY_WIDGET, null);
            if (raw != null && !raw.isEmpty()) {
                JSONObject o = new JSONObject(raw);
                s.name = o.optString("name", s.name);
                s.connected = o.optBoolean("connected", false);
                s.connecting = o.optBoolean("connecting", false);
                s.left = o.optInt("left", -1);
                s.right = o.optInt("right", -1);
                s.caseLevel = o.optInt("case", -1);
                s.single = o.optInt("single", -1);
                s.leftChg = o.optBoolean("leftChg", false);
                s.rightChg = o.optBoolean("rightChg", false);
                s.caseChg = o.optBoolean("caseChg", false);
                s.mode = o.optInt("mode", 0);
                s.ear = o.optString("ear", "unknown");
                s.at = o.optLong("at", 0);
            }
        } catch (Throwable ignored) {
        }
        return s;
    }

    /** Debug preview: renders a widget RemoteViews from the current (demo) state. */
    public static RemoteViews preview(Context ctx, int kind) {
        Snap s = liveSnap(ctx);
        int layout = kind == 0 ? R.layout.widget_battery : kind == 1 ? R.layout.widget_device : R.layout.widget_status;
        Class<?> provider = kind == 0 ? WidgetBatteryProvider.class : kind == 1 ? WidgetDeviceProvider.class : WidgetStatusProvider.class;
        return build(ctx, s, kind, layout, provider);
    }

    private static Snap liveSnap(Context ctx) {
        PodRuntime rt = PodRuntime.peek();
        if (rt == null) return load(ctx);
        Snap s = new Snap();
        s.name = rt.state().name();
        s.connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        s.connecting = rt.connection() == PodRuntime.Connection.CONNECTING;
        Session.State st = rt.state();
        s.mode = st.listeningMode();
        s.ear = st.earSummary();
        if (st.batteryLeft != null) { s.left = st.batteryLeft.level; s.leftChg = st.batteryLeft.status == 1; }
        if (st.batteryRight != null) { s.right = st.batteryRight.level; s.rightChg = st.batteryRight.status == 1; }
        if (st.batteryCase != null) { s.caseLevel = st.batteryCase.level; s.caseChg = st.batteryCase.status == 1; }
        if (st.batterySingle != null) s.single = st.batterySingle.level;
        return s;
    }

    static void updateAll(Context ctx) {
        pendingCtx = ctx.getApplicationContext();
        MAIN.removeCallbacks(FLUSH);
        MAIN.postDelayed(FLUSH, 250);
    }

    public static void updateNow(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) flush(app);
        else MAIN.post(() -> flush(app));
    }

    private static void flush(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            Snap snap = load(ctx);
            updateProvider(ctx, mgr, snap, WidgetBatteryProvider.class, 0, R.layout.widget_battery);
            updateProvider(ctx, mgr, snap, WidgetDeviceProvider.class, 1, R.layout.widget_device);
            updateProvider(ctx, mgr, snap, WidgetStatusProvider.class, 2, R.layout.widget_status);
        } catch (Throwable ignored) {
        }
    }

    private static void updateProvider(Context ctx, AppWidgetManager mgr, Snap snap, Class<?> provider, int kind, int layout) {
        ComponentName cn = new ComponentName(ctx, provider);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            try {
                mgr.updateAppWidget(id, build(ctx, snap, kind, layout, provider));
            } catch (Throwable ignored) {
            }
        }
    }

    private static RemoteViews build(Context ctx, Snap snap, int kind, int layout, Class<?> provider) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), layout);
        rv.setTextViewText(R.id.w_name, snap.name);
        boolean hasBatteries = layout != R.layout.widget_status;
        int left = snap.left, right = snap.right, caseLevel = snap.caseLevel;
        if (layout != R.layout.widget_status) {
            String status = snap.connected ? "已连接" : snap.connecting ? "连接中…" : "未连接";
            rv.setTextViewText(R.id.w_status, status);
            rv.setTextColor(R.id.w_status, ctx.getColor(snap.connected ? R.color.green : snap.connecting ? R.color.warn : R.color.sub));
        }
        if (hasBatteries) {
            if (snap.single >= 0) {
                left = snap.single;
                right = -1;
                caseLevel = -1;
                rv.setTextViewText(R.id.w_label_left, "电量");
                rv.setViewVisibility(R.id.w_col_right, View.GONE);
                rv.setViewVisibility(R.id.w_col_case, View.GONE);
            } else if (right < 0 && caseLevel < 0) {
                rv.setViewVisibility(R.id.w_col_right, View.GONE);
                rv.setViewVisibility(R.id.w_col_case, View.GONE);
            }
            setBattery(rv, R.id.w_left, R.id.w_left_bar, left);
            if (!(snap.single >= 0) && !(right < 0 && caseLevel < 0)) {
                setBattery(rv, R.id.w_right, R.id.w_right_bar, right);
                setBattery(rv, R.id.w_case, R.id.w_case_bar, caseLevel);
            }
        }

        Controls.ListeningMode lm = Controls.ListeningMode.fromByte(snap.mode);
        String modeLabel = lm == null ? "" : lm.label;
        String earLabel = "bothIn".equals(snap.ear) ? "双耳入耳" : "oneIn".equals(snap.ear) ? "单耳入耳" : "noneIn".equals(snap.ear) ? "未入耳" : "";
        String sub;
        if (!snap.connected) {
            sub = snap.connecting ? "正在连接…" : "打开应用连接";
        } else if (kind == 2) {
            StringBuilder sb = new StringBuilder();
            if (left >= 0) sb.append("L ").append(left).append('%');
            if (right >= 0) sb.append(sb.length() > 0 ? " · " : "").append("R ").append(right).append('%');
            if (caseLevel >= 0) sb.append(sb.length() > 0 ? " · " : "").append("盒 ").append(caseLevel).append('%');
            if (snap.single >= 0) sb.append("电量 ").append(snap.single).append('%');
            if (!modeLabel.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(modeLabel);
            sub = sb.length() == 0 ? "已连接" : sb.toString();
        } else {
            sub = join(" · ", modeLabel, earLabel);
            if (sub.isEmpty()) sub = "已连接";
        }
        rv.setTextViewText(R.id.w_sub, sub);

        if (rv.getLayoutId() != R.layout.widget_battery) {
            rv.setViewVisibility(R.id.w_cycle, (!snap.connected && !snap.connecting) ? View.GONE : View.VISIBLE);
            Intent cycle = new Intent(ctx, provider).setAction(ACTION_CYCLE);
            cycle.putExtra(EXTRA_TOKEN, widgetToken(ctx));
            rv.setOnClickPendingIntent(R.id.w_cycle, PendingIntent.getBroadcast(ctx, 10 + kind, cycle,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }

        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra("tab", 0);
        rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 20 + kind, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return rv;
    }

    private static void setBattery(RemoteViews rv, int textId, int barId, int level) {
        rv.setTextViewText(textId, level >= 0 ? level + "%" : "--");
        rv.setProgressBar(barId, 100, Math.max(0, Math.min(100, level)), false);
    }

    private static String join(String sep, String a, String b) {
        StringBuilder sb = new StringBuilder();
        if (a != null && !a.isEmpty()) sb.append(a);
        if (b != null && !b.isEmpty()) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(b);
        }
        return sb.toString();
    }

    public static boolean requestPin(Activity a) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(a);
            if (!mgr.isRequestPinAppWidgetSupported()) return false;
            return mgr.requestPinAppWidget(new ComponentName(a, WidgetDeviceProvider.class), null, null);
        } catch (Throwable e) {
            return false;
        }
    }
}
