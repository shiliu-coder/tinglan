package com.podbridge.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;

/** Ongoing status notification (battery + mode) and one-shot alerts. */
final class PodNotify {
    static final int ID = 0x0B01;
    private static final int ALERT_ID = 0x0B02;
    private static final String CHANNEL = "podbridge";
    private static final String ALERT_CHANNEL = "podbridge.alerts";

    private static volatile String lastTitle = "PodBridge";
    private static volatile String lastText = "未连接";

    private PodNotify() {
    }

    static void ensureChannel(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, ctx.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {
        }
    }

    /** Builds the ongoing notification with its two quick actions. */
    static Notification build(Context ctx) {
        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cycle = PendingIntent.getService(ctx, 1,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_CYCLE), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(ctx, 2,
                new Intent(ctx, PodService.class).setAction(PodService.ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE);
        Icon actionIcon = Icon.createWithResource(ctx, R.drawable.ic_notification);
        return new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(lastTitle)
                .setContentText(lastText)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(actionIcon, "切换模式", cycle).build())
                .addAction(new Notification.Action.Builder(actionIcon, "断开", disconnect).build())
                .build();
    }

    static void show(Context ctx, String title, String text) {
        lastTitle = title == null ? "PodBridge" : title;
        lastText = text == null ? "" : text;
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            ensureChannel(ctx);
            nm.notify(ID, build(ctx));
        } catch (Exception ignored) {
        }
    }

    /** One-shot alert (e.g. low battery) on a default-importance channel. */
    static void alert(Context ctx, String title, String text) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(ALERT_CHANNEL, ctx.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
            Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, ALERT_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title == null ? "PodBridge" : title)
                    .setContentText(text == null ? "" : text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(ALERT_ID, n);
        } catch (Exception ignored) {
        }
    }

    static void clear(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ID);
        } catch (Exception ignored) {
        }
    }
}
