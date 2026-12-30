package com.podbridge.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;

import com.podbridge.app.core.BatteryStamp;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiProtocol;
import com.podbridge.app.ui.Ui;

import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Home-screen widgets: 2x2 battery, 4x2 device card, 4x1 status strip (standard AppWidget).
 *
 * <p>Widgets and the Quick Settings tile render purely from the persisted snapshot
 * ({@link PodRuntime#KEY_WIDGET}) using the shared {@link CapabilityMatrix} gates, so a
 * cold process never fabricates a percentage, a mode button or a hard-coded device default.</p>
 */
public final class PodWidgets {
    public static final String ACTION_CYCLE = "com.podbridge.app.action.WIDGET_CYCLE";
    public static final String ACTION_REFRESH = "com.podbridge.app.action.WIDGET_REFRESH";
    static final String EXTRA_TOKEN = "com.podbridge.app.extra.WIDGET_TOKEN";
    private static final Object TOKEN_LOCK = new Object();
    /** Battery snapshot older than this is shown as possibly stale. */
    static final long STALE_MS = 10L * 60_000L;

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

    /** Snapshot contract shared by widgets, the QS tile and cold-start notifications. */
    static final class Snap {
        String name = "";
        boolean connected;
        boolean connecting;
        int left = -1, right = -1, caseLevel = -1, single = -1;
        boolean leftChg, rightChg, caseChg;
        int mode;
        String ear = "unknown";
        long at;
        CapabilityMatrix.Family family = CapabilityMatrix.Family.UNKNOWN;
        String brandKey = "";
        String modelId = "";
        boolean modeCapable;
        long batteryAt;
        BatteryStamp.Source batterySource = BatteryStamp.Source.UNKNOWN;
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
                String name = o.optString("name", "");
                if (!name.isEmpty()) s.name = name;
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
                String fam = o.optString("family", "");
                s.family = CapabilityMatrix.Family.UNKNOWN;
                if (!fam.isEmpty()) {
                    try {
                        s.family = CapabilityMatrix.Family.valueOf(fam.trim());
                    } catch (Throwable ignored) {
                        s.family = CapabilityMatrix.Family.UNKNOWN;
                    }
                }
                s.brandKey = o.optString("brandKey", "");
                s.modelId = o.optString("modelId", "");
                s.modeCapable = o.optBoolean("modeCapable", false);
                s.batteryAt = o.optLong("batteryAt", 0L);
                s.batterySource = BatteryStamp.Source.fromKey(o.optString("batterySource", ""));
            }
        } catch (Throwable ignored) {
        }
        if (s.name == null) s.name = "";
        return s;
    }

    /** Debug preview: renders a widget RemoteViews from the current runtime/demo state. */
    public static RemoteViews preview(Context ctx, int kind) {
        Snap s = liveSnap(ctx);
        int layout = kind == 0 ? R.layout.widget_battery : kind == 1 ? R.layout.widget_device : R.layout.widget_status;
        Class<?> provider = kind == 0 ? WidgetBatteryProvider.class : kind == 1 ? WidgetDeviceProvider.class : WidgetStatusProvider.class;
        return build(ctx, s, kind, layout, provider);
    }

    /** Live snapshot covering AACP, Xiaomi RCSP and third-party BLE GATT modes. */
    private static Snap liveSnap(Context ctx) {
        PodRuntime rt = PodRuntime.peek();
        // A cold process (e.g. `--es preview widgets` on a fresh MainActivity) has a runtime
        // that is still DISCONNECTED; the persisted snapshot is the truthful widget source,
        // exactly what home-screen widgets/tile render after force-stop.
        if (rt == null || rt.connection() == PodRuntime.Connection.DISCONNECTED) return load(ctx);
        Snap s = new Snap();
        s.connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        s.connecting = rt.connection() == PodRuntime.Connection.CONNECTING;
        s.family = rt.family();
        BatteryStamp stamp = rt.batteryStamp();
        if (stamp != null) {
            s.batteryAt = stamp.at;
            s.batterySource = stamp.source;
        }
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            s.name = ts == null ? "耳机" : ts.displayName();
            s.brandKey = ts == null ? "" : ts.brandKey;
            s.modelId = "";
            s.mode = 0;
            s.ear = "unknown";
            if (ts != null && ts.battery >= 0) s.single = ts.battery;
            s.modeCapable = false;
        } else if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            s.name = xs == null ? "耳机" : xs.displayName();
            s.brandKey = "xiaomi";
            s.modelId = "";
            if (xs != null) {
                s.mode = xs.noiseMode == XiaomiProtocol.NOISE_OFF ? 1
                        : xs.noiseMode == XiaomiProtocol.NOISE_ANC ? 2
                        : xs.noiseMode == XiaomiProtocol.NOISE_TRANSPARENCY ? 3 : 0;
                String ear = "unknown";
                if (xs.inEarRaw >= 0) {
                    XiaomiProtocol.InEarState ie = XiaomiProtocol.parseInEar(xs.inEarRaw);
                    if (ie.leftWorn && ie.rightWorn) ear = "bothIn";
                    else if (ie.leftWorn || ie.rightWorn) ear = "oneIn";
                    else if (ie.leftInCase || ie.rightInCase) ear = "noneIn";
                }
                s.ear = ear;
                if (xs.left >= 0) { s.left = xs.left; s.leftChg = xs.leftCharging; }
                if (xs.right >= 0) { s.right = xs.right; s.rightChg = xs.rightCharging; }
                if (xs.caseLevel >= 0) { s.caseLevel = xs.caseLevel; s.caseChg = xs.caseCharging; }
                s.modeCapable = CapabilityMatrix.modeAllowed(s.family) && xs.noiseMode >= 0;
            }
        } else {
            Session.State st = rt.state();
            s.name = appleName(st);
            s.brandKey = "airpods";
            s.modelId = modelKindOf(st);
            if (st != null) {
                s.mode = st.listeningMode();
                s.ear = st.earSummary();
                if (st.batteryLeft != null) { s.left = st.batteryLeft.level; s.leftChg = st.batteryLeft.status == 1; }
                if (st.batteryRight != null) { s.right = st.batteryRight.level; s.rightChg = st.batteryRight.status == 1; }
                if (st.batteryCase != null) { s.caseLevel = st.batteryCase.level; s.caseChg = st.batteryCase.status == 1; }
                if (st.batterySingle != null) s.single = st.batterySingle.level;
                boolean runtimeMode = st.supports(Models.CAP_LISTENING_MODE) || st.listeningMode() != 0;
                s.modeCapable = CapabilityMatrix.modeAllowed(s.family) && runtimeMode;
            } else {
                s.modeCapable = false;
            }
        }
        if (s.name == null) s.name = "";
        return s;
    }

    /**
     * Explicit device name only; an unnamed device returns "" so {@link #nameFor} can
     * apply the per-widget neutral default ("听澜" battery / "耳机" device+status).
     */
    private static String appleName(Session.State st) {
        if (st == null) return "";
        if (st.renamedTo == null && st.infoFields == null) return "";
        String n = st.name();
        if (n == null || n.isEmpty()) return "";
        if (st.renamedTo == null && st.infoFields != null) {
            String info = st.infoFields.isEmpty() ? null : st.infoFields.get(0);
            if (info == null || info.isEmpty()) return "";
        }
        return n;
    }

    private static String modelKindOf(Session.State st) {
        try {
            Models.Model m = st == null ? null : st.model();
            return m == null || m.kind == null ? "" : m.kind;
        } catch (Throwable t) {
            return "";
        }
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
        long now = System.currentTimeMillis();
        CapabilityMatrix.Family fam = snap.family == null ? CapabilityMatrix.Family.UNKNOWN : snap.family;
        boolean readout = CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY);
        boolean showNumbers = snap.connected && readout;
        boolean modeOk = snap.connected && CapabilityMatrix.modeAllowed(fam) && snap.modeCapable;
        String displayName = nameFor(snap, kind);
        rv.setTextViewText(R.id.w_name, displayName);

        // Shared-prefs accent (never PodRuntime.peek so cold process works). RemoteViews
        // safety verified against the android-35 jar + api-versions.xml: setColorStateList
        // exists since API 31 (minSdk 31) and View.setBackgroundTintList /
        // ImageView.setColorFilter(int) are @RemotableViewMethod. If a platform ever rejects
        // the tint action, the XML @color/accent resources remain as the static fallback.
        int accent = Ui.accentColorForIndex(ctx, accentIndex(ctx));
        try {
            rv.setInt(R.id.w_icon, "setColorFilter", accent);
        } catch (Throwable ignored) {
            // static android:tint="@color/accent" in the widget XML stays in effect
        }

        int left = showNumbers ? snap.left : -1;
        int right = showNumbers ? snap.right : -1;
        int caseLevel = showNumbers ? snap.caseLevel : -1;
        int single = showNumbers ? snap.single : -1;

        if (layout != R.layout.widget_status) {
            String status = snap.connected ? "已连接" : snap.connecting ? "连接中…" : "未连接";
            rv.setTextViewText(R.id.w_status, status);
            rv.setTextColor(R.id.w_status, ctx.getColor(snap.connected ? R.color.green : snap.connecting ? R.color.warn : R.color.sub));

            rv.setTextViewText(R.id.w_label_left, "左耳");
            rv.setViewVisibility(R.id.w_col_right, View.VISIBLE);
            rv.setViewVisibility(R.id.w_col_case, View.VISIBLE);
            if (single >= 0) {
                left = single;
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
            if (!(single >= 0) && !(right < 0 && caseLevel < 0)) {
                setBattery(rv, R.id.w_right, R.id.w_right_bar, right);
                setBattery(rv, R.id.w_case, R.id.w_case_bar, caseLevel);
            }
        }

        rv.setTextViewText(R.id.w_sub, widgetSub(snap, kind, now));

        if (layout != R.layout.widget_battery) {
            rv.setViewVisibility(R.id.w_cycle, modeOk ? View.VISIBLE : View.GONE);
            Intent cycle = new Intent(ctx, provider).setAction(ACTION_CYCLE);
            cycle.putExtra(EXTRA_TOKEN, widgetToken(ctx));
            rv.setOnClickPendingIntent(R.id.w_cycle, PendingIntent.getBroadcast(ctx, 10 + kind, cycle,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            rv.setContentDescription(R.id.w_cycle, modeOk ? "切换模式" : "切换模式（当前不可用）");
            if (modeOk) {
                // Primary pill: solid accent + onAccent label. Soft pill: tint the translucent
                // accentSoft background and label with the same shared-prefs accent.
                try {
                    rv.setColorStateList(R.id.w_cycle, "setBackgroundTintList", ColorStateList.valueOf(accent));
                } catch (Throwable ignored) {
                    // static @color/accent background stays as fallback
                }
                rv.setTextColor(R.id.w_cycle, kind == 1 ? ctx.getColor(R.color.onAccent) : accent);
            }
        }

        Intent open = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("route", widgetRootRoute(kind))
                .putExtra("noAutoConnect", true);
        rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 20 + kind, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        rv.setContentDescription(R.id.w_root, fullDescription(snap, kind, now));
        return rv;
    }

    /**
     * 2.6.0 deep-link parameterization: where a widget root tap lands. The battery and
     * device-card widgets open the control page (battery detail + listening mode live
     * there); the status strip keeps opening home. MainActivity.normalizeRoute validates
     * the key, so an unknown value can never strand the user.
     */
    static String widgetRootRoute(int kind) {
        return kind == 2 ? "home" : "control";
    }

    private static int accentIndex(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE);
            int idx = sp.getInt(PodRuntime.KEY_ACCENT, 0);
            return Math.max(0, Math.min(5, idx));
        } catch (Throwable t) {
            return 0;
        }
    }

    static String nameFor(Snap s, int kind) {
        if (s != null && s.name != null && !s.name.isEmpty()) return s.name;
        return kind == 0 ? "听澜" : "耳机";
    }

    static String statusTag(CapabilityMatrix.Family family, CapabilityMatrix.Capability cap) {
        if (family == null) family = CapabilityMatrix.Family.UNKNOWN;
        switch (CapabilityMatrix.cell(family, cap).status) {
            case VERIFIED: return "真机验证";
            case SIMULATOR: return "模拟器";
            case PENDING: return "待验证";
            case READ_ONLY: return "只读";
            case UNSUPPORTED: return "不支持";
            default: return "未知";
        }
    }

    static String parenTag(CapabilityMatrix.Family family, CapabilityMatrix.Capability cap) {
        String tag = statusTag(family, cap);
        return tag.isEmpty() ? "" : "（" + tag + "）";
    }

    static String modeLabel(Snap s) {
        if (s == null) return "";
        Controls.ListeningMode lm = Controls.ListeningMode.fromByte(s.mode);
        return lm == null ? "" : lm.label;
    }

    static String batterySummary(Snap s) {
        if (s == null) return "";
        if (s.single >= 0) return "电量 " + s.single + "%";
        List<String> parts = new ArrayList<>();
        if (s.left >= 0) parts.add("左 " + s.left + "%");
        if (s.right >= 0) parts.add("右 " + s.right + "%");
        if (s.caseLevel >= 0) parts.add("盒 " + s.caseLevel + "%");
        return joinParts(parts);
    }

    /** Fresh / stale / unknown battery readback time; stale threshold is 10 minutes. */
    static String updateTimeText(long batteryAt, long now) {
        if (batteryAt <= 0L) return "更新时间未知";
        if (now <= 0L) now = System.currentTimeMillis();
        long age = Math.max(0L, now - batteryAt);
        long mins = age / 60_000L;
        if (age >= STALE_MS) return "可能已过期 · 已 " + mins + " 分钟未更新";
        return "更新于 " + mins + " 分钟前";
    }

    static String widgetSub(Snap s, int kind, long now) {
        if (s == null) return "";
        if (!s.connected) return s.connecting ? "正在连接…" : "打开应用连接";
        CapabilityMatrix.Family fam = s.family == null ? CapabilityMatrix.Family.UNKNOWN : s.family;
        if (!CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY)) {
            return fam == CapabilityMatrix.Family.UNKNOWN ? "已连接 · 能力未知" : "已连接 · 能力待确认";
        }
        List<String> parts = new ArrayList<>();
        String bat = batterySummary(s);
        boolean modeOk = CapabilityMatrix.modeAllowed(fam) && s.modeCapable;
        String modeLabel = modeLabel(s);
        String modePart = modeOk && !modeLabel.isEmpty()
                ? modeLabel + parenTag(fam, CapabilityMatrix.Capability.NOISE) : "";
        if (kind == 2) {
            if (!bat.isEmpty()) {
                if (modePart.isEmpty()) bat = bat + parenTag(fam, CapabilityMatrix.Capability.BATTERY);
                parts.add(bat);
            }
            if (!modePart.isEmpty()) parts.add(modePart);
            if (parts.isEmpty()) parts.add("仅电量" + parenTag(fam, CapabilityMatrix.Capability.BATTERY));
        } else {
            if (!modePart.isEmpty()) parts.add(modePart);
            else parts.add("仅电量" + parenTag(fam, CapabilityMatrix.Capability.BATTERY));
        }
        parts.add(updateTimeText(s.batteryAt, now));
        return joinParts(parts);
    }

    /** Short visible subtitle for the Quick Settings tile. */
    static String tileSubtitle(Snap s, long now) {
        if (s == null) return "未连接";
        if (!s.connected) return s.connecting ? "连接中…" : "未连接";
        CapabilityMatrix.Family fam = s.family == null ? CapabilityMatrix.Family.UNKNOWN : s.family;
        if (fam == CapabilityMatrix.Family.BEATS_POWERBEATS_PRO2
                || fam == CapabilityMatrix.Family.BEATS_OTHER) {
            return "Beats 未确认";
        }
        if (fam == CapabilityMatrix.Family.UNKNOWN) return "能力未知";
        if (!CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY)) return "能力待确认";
        boolean modeOk = CapabilityMatrix.modeAllowed(fam) && s.modeCapable;
        String modeLabel = modeLabel(s);
        if (modeOk && !modeLabel.isEmpty()) {
            return modeLabel + " · " + statusTag(fam, CapabilityMatrix.Capability.NOISE);
        }
        return "仅电量 · " + statusTag(fam, CapabilityMatrix.Capability.BATTERY);
    }

    /** Full accessibility description for the tile; also used as the widget root description. */
    static String fullDescription(Snap s, int kind, long now) {
        String name = nameFor(s, kind);
        if (s == null || !s.connected) {
            return name + (s != null && s.connecting ? " · 正在连接…" : " · 未连接");
        }
        CapabilityMatrix.Family fam = s.family == null ? CapabilityMatrix.Family.UNKNOWN : s.family;
        if (!CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY)) {
            return name + " · 已连接 · " + (fam == CapabilityMatrix.Family.UNKNOWN ? "能力未知" : "能力待确认");
        }
        List<String> parts = new ArrayList<>();
        parts.add(name);
        parts.add("已连接");
        String bat = batterySummary(s);
        boolean modeOk = CapabilityMatrix.modeAllowed(fam) && s.modeCapable;
        String modeLabel = modeLabel(s);
        String modePart = modeOk && !modeLabel.isEmpty()
                ? modeLabel + parenTag(fam, CapabilityMatrix.Capability.NOISE) : "";
        if (!bat.isEmpty()) {
            if (modePart.isEmpty()) bat = bat + parenTag(fam, CapabilityMatrix.Capability.BATTERY);
            parts.add(bat);
        }
        if (!modePart.isEmpty()) parts.add(modePart);
        parts.add(updateTimeText(s.batteryAt, now));
        return joinParts(parts);
    }

    static String tileStateDescription(Snap s, long now) {
        return fullDescription(s, 1, now);
    }

    private static void setBattery(RemoteViews rv, int textId, int barId, int level) {
        rv.setTextViewText(textId, level >= 0 ? level + "%" : "--");
        rv.setProgressBar(barId, 100, Math.max(0, Math.min(100, level)), false);
    }

    static String joinParts(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(p);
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
