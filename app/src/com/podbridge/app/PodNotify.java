package com.podbridge.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.podbridge.app.core.CapabilityMatrix;

import java.util.ArrayList;
import java.util.List;

/**
 * Ongoing status notification (capability-gated battery + mode, with quick actions)
 * and one-shot alerts. On Android 16+ it makes a best-effort request for a promoted
 * ongoing Live Update (Notification.ProgressStyle via reflection, since we compile
 * against API 35). Promotion depends on the ROM/oem policy and is not verified on
 * HyperOS 4; any failure falls back to a normal ongoing notification.
 *
 * <p>Body text and actions follow {@link CapabilityMatrix}: UNKNOWN / UNSUPPORTED
 * families get a neutral body without percentages and only a [断开] action; a mode
 * action appears only when the matrix and runtime both allow it, labelled with its
 * evidence tag (for example 切换模式（待验证）). Cold processes render from the widget
 * snapshot so a foreground-service restart never resurrects a stale action.</p>
 */
final class PodNotify {
    static final int ID = 0x0B01;
    private static final int ALERT_ID = 0x0B02;
    private static final String CHANNEL = "podbridge";
    private static final String ALERT_CHANNEL = "podbridge.alerts";

    /** Immutable notification payload shared by runtime and snapshot paths. */
    static final class Payload {
        final String title;
        final String text;
        final String bigText;
        final int level;
        final boolean allowCycle;
        final String cycleLabel;

        Payload(String title, String text, String bigText, int level, boolean allowCycle, String cycleLabel) {
            this.title = title == null ? "听澜" : title;
            this.text = text == null ? "" : text;
            this.bigText = bigText == null || bigText.isEmpty() ? this.text : bigText;
            this.level = level;
            this.allowCycle = allowCycle;
            this.cycleLabel = cycleLabel == null || cycleLabel.isEmpty() ? "切换模式" : cycleLabel;
        }

        static Payload message(String title, String text) {
            return new Payload(title, text, text, -1, false, "切换模式");
        }
    }

    private PodNotify() {
    }

    static void ensureChannel(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, ctx.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setDescription("听澜耳机连接状态、电量与模式");
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {
        }
    }

    static Notification build(Context ctx) {
        Payload p;
        PodRuntime rt = PodRuntime.peek();
        if (rt != null) {
            p = rt.notificationPayload();
            if (p == null) p = Payload.message("听澜", "未连接");
        } else {
            p = snapshotPayload(ctx);
        }
        Notification n = buildNotification(ctx, p);
        if (n == null) {
            try {
                n = new Notification.Builder(ctx, CHANNEL)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle("听澜")
                        .setContentText("未连接")
                        .setOngoing(true)
                        .build();
            } catch (Throwable ignored) {
            }
        }
        return n;
    }

    /** Recompute and post the ongoing notification; clears it when the runtime says so. */
    static void update(Context ctx, boolean clearWhenGone) {
        try {
            PodRuntime rt = PodRuntime.peek();
            Payload p = rt != null ? rt.notificationPayload() : snapshotPayload(ctx);
            if (p == null) {
                if (clearWhenGone) {
                    clear(ctx);
                    return;
                }
                p = Payload.message("听澜", "未连接");
            }
            show(ctx, p);
        } catch (Throwable ignored) {
        }
    }

    /** Cold-process payload derived from the persisted widget snapshot. */
    private static Payload snapshotPayload(Context ctx) {
        PodWidgets.Snap s = PodWidgets.load(ctx);
        if (!s.connected) {
            return Payload.message("听澜", s.connecting ? "正在连接…" : "未连接");
        }
        CapabilityMatrix.Family fam = s.family == null ? CapabilityMatrix.Family.UNKNOWN : s.family;
        boolean readout = CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY);
        boolean modeOk = CapabilityMatrix.modeAllowed(fam) && s.modeCapable;
        String cycleLabel = "切换模式" + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.NOISE);
        String title = PodWidgets.nameFor(s, 1);
        if (!readout) {
            return new Payload(title, "已连接 · 能力待确认", "已连接 · 能力待确认", -1, false, cycleLabel);
        }
        long now = System.currentTimeMillis();
        List<String> parts = new ArrayList<>();
        String bat = PodWidgets.batterySummary(s);
        String modeLabel = PodWidgets.modeLabel(s);
        boolean hasMode = modeOk && !modeLabel.isEmpty();
        if (!bat.isEmpty()) {
            if (!hasMode) bat = bat + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.BATTERY);
            parts.add(bat);
        }
        if (hasMode) parts.add(modeLabel + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.NOISE));
        if (parts.isEmpty()) parts.add("已连接");
        parts.add(PodWidgets.updateTimeText(s.batteryAt, now));
        String text = PodWidgets.joinParts(parts);
        int level = -1;
        if (s.single >= 0) {
            level = s.single;
        } else {
            if (s.left >= 0) level = s.left;
            if (s.right >= 0) level = level < 0 ? s.right : Math.min(level, s.right);
            if (level < 0) level = s.caseLevel;
        }
        if (level < 0 || level > 100) level = -1;
        return new Payload(title, text, text, level, modeOk, cycleLabel);
    }

    private static Notification.Builder baseBuilder(Context ctx, Payload p, PendingIntent content) {
        return new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(p.title)
                .setContentText(p.text)
                .setStyle(new Notification.BigTextStyle().bigText(p.bigText))
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS);
    }

    private static void addActions(Notification.Builder b, Payload p, Icon actionIcon,
                                   PendingIntent cycle, PendingIntent disconnect) {
        if (p.allowCycle) {
            b.addAction(new Notification.Action.Builder(actionIcon, p.cycleLabel, cycle).build());
        }
        b.addAction(new Notification.Action.Builder(actionIcon, "断开", disconnect).build());
    }

    private static Notification buildNotification(Context ctx, Payload p) {
        Intent open = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("route", "home");
        PendingIntent content = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cycle = PendingIntent.getService(ctx, 1,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_CYCLE), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(ctx, 2,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE);
        Icon actionIcon = Icon.createWithResource(ctx, R.drawable.ic_notification);
        Notification n = null;
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                Notification.Builder live = baseBuilder(ctx, p, content);
                addActions(live, p, actionIcon, cycle, disconnect);
                if (applyLiveUpdate(ctx, live, p.level)) {
                    Notification candidate = live.build();
                    if (candidate.extras != null) {
                        candidate.extras.putBoolean("android.requestPromotedOngoing", true);
                    }
                    n = candidate;
                }
            } catch (Throwable t) {
                n = null;
            }
        }
        if (n == null) {
            try {
                Notification.Builder plain = baseBuilder(ctx, p, content);
                addActions(plain, p, actionIcon, cycle, disconnect);
                n = plain.build();
            } catch (Throwable t) {
                try {
                    Notification.Builder minimal = new Notification.Builder(ctx, CHANNEL)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(p.title)
                            .setContentText(p.text)
                            .setOngoing(true)
                            .setOnlyAlertOnce(true);
                    n = minimal.build();
                } catch (Throwable ignored) {
                }
            }
        }
        return n;
    }

    /**
     * Attempts Android 16+ promoted ongoing (Live Updates) styling via reflection.
     * Returns true only when the ProgressStyle was actually installed; the caller
     * then builds from this builder and requests promotion. On any reflective or
     * OEM mismatch returns false so the caller uses the plain notification path.
     */
    private static boolean applyLiveUpdate(Context ctx, Notification.Builder b, int level) {
        try {
            Class<?> psClass = Class.forName("android.app.Notification$ProgressStyle");
            Object ps = psClass.getConstructor().newInstance();
            psClass.getMethod("setStyledByProgress", boolean.class).invoke(ps, false);
            int lvl = level >= 0 ? Math.max(0, Math.min(100, level)) : 0;
            psClass.getMethod("setProgress", int.class).invoke(ps, lvl);
            try {
                psClass.getMethod("setProgressTrackerIcon", Icon.class).invoke(ps,
                        Icon.createWithResource(ctx, R.drawable.ic_notification));
            } catch (Throwable ignored) {
            }
            Class<?> styleClass = Class.forName("android.app.Notification$Style");
            b.getClass().getMethod("setStyle", styleClass).invoke(b, ps);
            // Requesting promotion is optional; some ROMs expose the style without
            // the hidden builder method, in which case the promoted-ongoing extra is
            // still attached by build() only when styling succeeded above.
            try {
                b.getClass().getMethod("setRequestPromotedOngoing", boolean.class).invoke(b, true);
            } catch (Throwable ignored) {
            }
            try {
                b.getClass().getMethod("setColorized", boolean.class).invoke(b, false);
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static void show(Context ctx, Payload p) {
        if (ctx == null || p == null) return;
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            ensureChannel(ctx);
            Notification n = buildNotification(ctx, p);
            if (n != null) nm.notify(ID, n);
        } catch (Throwable ignored) {
        }
    }

    static void show(Context ctx, String title, String text) {
        show(ctx, title, text, -1);
    }

    static void show(Context ctx, String title, String text, int level) {
        show(ctx, title, text, level, false, "切换模式");
    }

    static void show(Context ctx, String title, String text, int level, boolean allowCycle, String cycleLabel) {
        show(ctx, new Payload(title, text, text, level, allowCycle, cycleLabel));
    }

    static void alert(Context ctx, String title, String text) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(ALERT_CHANNEL, ctx.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("低电量提醒");
            nm.createNotificationChannel(ch);
            Intent open = new Intent(ctx, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("route", "home");
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, ALERT_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title == null ? "听澜" : title)
                    .setContentText(text == null ? "" : text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .build();
            nm.notify(ALERT_ID, n);
        } catch (Throwable ignored) {
        }
    }

    static void clear(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) {
        }
    }
}
