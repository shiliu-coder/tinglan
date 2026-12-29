package com.podbridge.app.ui;

import android.Manifest;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import com.podbridge.app.PodNotificationListener;
import com.podbridge.app.PodRuntime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Single source of truth for "is this phone configured to connect and stay connected".
 *
 * <p>Checks configuration only: bluetooth / nearby-devices runtime permission, system
 * bluetooth, notification permission, notification-listener access, battery-optimization
 * whitelist, and overlay permission only while the floating island is enabled. Phone/call
 * permissions are intentionally excluded (they are requested separately for head gestures
 * and the core flow works without them). This is <b>not</b> a liveness check: it says
 * nothing about whether the background process is alive or whether a headset is
 * connected.</p>
 *
 * <p>Consumers (home exception strip, device-page checkup row, settings checkup card and
 * page fingerprints) must read from here instead of re-deriving permission state so the
 * same scene always yields the same priority order and wording.</p>
 */
public final class Readiness {
    private Readiness() {
    }

    /**
     * One configuration check, declared in priority order (lower priority value first).
     * Priority 1/2 drive the home exception strip; the rest expand in later phases.
     */
    public enum Item {
        BLUETOOTH_PERMISSION(1, "bluetoothPermission", "蓝牙与附近设备",
                "用于连接、扫描与查找附近的耳机"),
        SYSTEM_BLUETOOTH(2, "systemBluetooth", "系统蓝牙",
                "连接与扫描前请先打开系统蓝牙"),
        NOTIFICATION_ACCESS(3, "notificationAccess", "通知使用权",
                "媒体控制与入耳自动播放"),
        NOTIFICATION_PERMISSION(4, "notificationPermission", "通知权限",
                "常驻状态通知与低电量提醒"),
        BATTERY_OPTIMIZATION(5, "batteryOptimization", "电池优化白名单",
                "避免后台被系统清理"),
        OVERLAY(6, "overlay", "悬浮窗",
                "灵动岛悬浮胶囊（开启灵动岛后才需要）");

        /** 1 = highest priority. */
        public final int priority;
        /** Stable key used in fingerprints (never localize). */
        public final String key;
        /** Short user-facing name shared by every consumer. */
        public final String label;
        /** One-line reason shown on checkup cards/rows. */
        public final String description;

        Item(int priority, String key, String label, String description) {
            this.priority = priority;
            this.key = key;
            this.label = label;
            this.description = description;
        }
    }

    /** Whether the given item currently passes. OVERLAY passes when the island is off. */
    public static boolean isOk(Context ctx, Item item) {
        if (ctx == null || item == null) return true;
        switch (item) {
            case BLUETOOTH_PERMISSION:
                return hasBluetoothPermission(ctx);
            case SYSTEM_BLUETOOTH:
                return isBluetoothOn(ctx);
            case NOTIFICATION_ACCESS:
                return hasNotificationAccess(ctx);
            case NOTIFICATION_PERMISSION:
                return notificationsEnabled(ctx);
            case BATTERY_OPTIMIZATION:
                return batteryIgnored(ctx);
            case OVERLAY:
                return !isOverlayRequired(ctx) || isOverlayGranted(ctx);
            default:
                return true;
        }
    }

    /** Missing items in priority order (empty = ready). */
    public static List<Item> pending(Context ctx) {
        List<Item> missing = new ArrayList<>();
        for (Item item : Item.values()) {
            if (!isOk(ctx, item)) missing.add(item);
        }
        return Collections.unmodifiableList(missing);
    }

    /** Missing item labels in priority order. */
    public static List<String> pendingLabels(Context ctx) {
        List<String> labels = new ArrayList<>();
        for (Item item : pending(ctx)) labels.add(item.label);
        return labels;
    }

    /** Highest-priority missing item, or null when ready. */
    public static Item topPriority(Context ctx) {
        List<Item> missing = pending(ctx);
        return missing.isEmpty() ? null : missing.get(0);
    }

    /** True when every applicable check passes. */
    public static boolean isReady(Context ctx) {
        return pending(ctx).isEmpty();
    }

    /**
     * Short summary shared by the home exception strip and settings hub:
     * "权限与保活已就绪" / "待开启：X" / "待开启：X 等 N 项".
     */
    public static String summary(Context ctx) {
        List<Item> missing = pending(ctx);
        if (missing.isEmpty()) return "权限与保活已就绪";
        if (missing.size() == 1) return "待开启：" + missing.get(0).label;
        return "待开启：" + missing.get(0).label + " 等 " + missing.size() + " 项";
    }

    /**
     * Settings-hub summary: "{readyPrefix} · 权限已就绪" when all checks pass, otherwise
     * "待开启：A、B、C" listing every missing item in priority order.
     */
    public static String hubSummary(Context ctx, String readyPrefix) {
        List<Item> missing = pending(ctx);
        if (missing.isEmpty()) {
            String prefix = readyPrefix == null ? "" : readyPrefix.trim();
            return prefix.isEmpty() ? "权限已就绪" : prefix + " · 权限已就绪";
        }
        StringBuilder sb = new StringBuilder("待开启：");
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) sb.append('、');
            sb.append(missing.get(i).label);
        }
        return sb.toString();
    }

    /**
     * Stable structural fingerprint of every readiness input plus the island preference.
     * Pages append this to their structure key so returning from a settings/system screen
     * after toggling a permission forces a rebuild.
     */
    public static String fingerprint(Context ctx) {
        StringBuilder sb = new StringBuilder("R1");
        for (Item item : Item.values()) {
            sb.append('|').append(item.key).append('=').append(isOk(ctx, item) ? '1' : '0');
        }
        sb.append("|island=").append(isOverlayRequired(ctx) ? '1' : '0');
        return sb.toString();
    }

    /**
     * Core runtime permissions still missing (bluetooth connect/scan + fine location, and
     * POST_NOTIFICATIONS on Android 13+). Phone/call permissions are never included.
     */
    public static String[] missingCorePermissions(Context ctx) {
        List<String> need = new ArrayList<>();
        if (ctx == null) return new String[0];
        if (!granted(ctx, Manifest.permission.BLUETOOTH_CONNECT)) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!granted(ctx, Manifest.permission.BLUETOOTH_SCAN)) need.add(Manifest.permission.BLUETOOTH_SCAN);
        if (!granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return need.toArray(new String[0]);
    }

    /** True when the floating-island preference is enabled (default off). */
    public static boolean isOverlayRequired(Context ctx) {
        try {
            return ctx.getSharedPreferences(PodRuntime.PREFS, Context.MODE_PRIVATE)
                    .getBoolean(PodRuntime.KEY_ISLAND, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Raw overlay (draw over other apps) grant, regardless of the island preference. */
    public static boolean isOverlayGranted(Context ctx) {
        try {
            return Settings.canDrawOverlays(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean granted(Context ctx, String permission) {
        try {
            return ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasBluetoothPermission(Context ctx) {
        return granted(ctx, Manifest.permission.BLUETOOTH_CONNECT)
                && granted(ctx, Manifest.permission.BLUETOOTH_SCAN)
                && granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private static boolean isBluetoothOn(Context ctx) {
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasNotificationAccess(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) {
                return nm.isNotificationListenerAccessGranted(
                        new ComponentName(ctx, PodNotificationListener.class));
            }
        } catch (Throwable ignored) {
        }
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(ctx.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean notificationsEnabled(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean batteryIgnored(Context ctx) {
        try {
            PowerManager pm = ctx.getSystemService(PowerManager.class);
            return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }
}
