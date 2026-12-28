package com.podbridge.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

/**
 * Ongoing status notification (battery + mode, with quick actions) and one-shot
 * alerts. On Android 16+ it makes a best-effort request for a promoted ongoing
 * Live Update (Notification.ProgressStyle via reflection, since we compile
 * against API 35). Promotion depends on the ROM/oem policy and is not verified
 * on HyperOS 4; any failure falls back to a normal ongoing notification.
 */
final class PodNotify {
    static final int ID = 0x0B01;
    private static final int ALERT_ID = 0x0B02;
    private static final String CHANNEL = "podbridge";
    private static final String ALERT_CHANNEL = "podbridge.alerts";

    private static volatile String lastTitle = "PodBridge";
    private static volatile String lastText = "未连接";
    private static volatile int lastLevel = -1;

    private PodNotify() {
    }

    static void ensureChannel(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, ctx.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setDescription("AirPods 连接状态、电量与降噪模式");
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {
        }
    }

    static Notification build(Context ctx) {
        Intent open = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("tab", 0);
        PendingIntent content = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cycle = PendingIntent.getService(ctx, 1,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_CYCLE), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(ctx, 2,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE);
        Icon actionIcon = Icon.createWithResource(ctx, R.drawable.ic_notification);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(lastTitle)
                .setContentText(lastText)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .addAction(new Notification.Action.Builder(actionIcon, "切换模式", cycle).build())
                .addAction(new Notification.Action.Builder(actionIcon, "断开", disconnect).build());
        Notification n = null;
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                if (applyLiveUpdate(ctx, b)) {
                    Notification candidate = b.build();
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
                Notification.Builder plain = new Notification.Builder(ctx, CHANNEL)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(lastTitle)
                        .setContentText(lastText)
                        .setContentIntent(content)
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .setShowWhen(false)
                        .setCategory(Notification.CATEGORY_STATUS)
                        .addAction(new Notification.Action.Builder(actionIcon, "切换模式", cycle).build())
                        .addAction(new Notification.Action.Builder(actionIcon, "断开", disconnect).build());
                n = plain.build();
            } catch (Throwable t) {
                Notification.Builder minimal = new Notification.Builder(ctx, CHANNEL)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(lastTitle)
                        .setContentText(lastText)
                        .setOngoing(true)
                        .setOnlyAlertOnce(true);
                n = minimal.build();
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
    private static boolean applyLiveUpdate(Context ctx, Notification.Builder b) {
        try {
            Class<?> psClass = Class.forName("android.app.Notification$ProgressStyle");
            Object ps = psClass.getConstructor().newInstance();
            psClass.getMethod("setStyledByProgress", boolean.class).invoke(ps, false);
            int lvl = lastLevel >= 0 ? Math.max(0, Math.min(100, lastLevel)) : 0;
            psClass.getMethod("setProgress", int.class).invoke(ps, lvl);
            try {
                psClass.getMethod("setProgressTrackerIcon", Icon.class).invoke(ps, Icon.createWithResource(ctx, R.drawable.ic_notification));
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

    static void show(Context ctx, String title, String text) {
        show(ctx, title, text, -1);
    }

    static void show(Context ctx, String title, String text, int level) {
        lastTitle = title == null ? "PodBridge" : title;
        lastText = text == null ? "" : text;
        lastLevel = level;
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            ensureChannel(ctx);
            nm.notify(ID, build(ctx));
        } catch (Throwable ignored) {
        }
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
                    .putExtra("tab", 0);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, ALERT_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title == null ? "PodBridge" : title)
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
