package com.podbridge.app.core;

/**
 * Pure policy decisions shared by the runtime, settings and notifications.
 *
 * <p>PH-0 core: auto-connect, head-gesture permission gate, reconnect retry cap and
 * low-battery hit detection live here so PodRuntime, UI and tests use the same rules.
 * No Android dependencies.</p>
 */
public final class Policy {
    private Policy() {
    }

    /** Maximum automatic reconnect attempts after a previously successful connection drops. */
    public static final int MAX_RECONNECT_ATTEMPTS = 3;

    /**
     * Only auto-connect when the preference is enabled and the system is not already
     * connected (never steal an existing system connection).
     */
    public static boolean shouldAutoConnect(boolean pref, boolean systemConnected) {
        return pref && !systemConnected;
    }

    /** Head gestures are effective only when both the preference is on and permission is granted. */
    public static boolean headGesturesEffective(boolean pref, boolean granted) {
        return pref && granted;
    }

    /**
     * Whether to schedule another reconnect attempt after a drop.
     *
     * <p>Only retries when this session was connected (or was actively connecting after a
     * prior attempt), the user did not disconnect manually, the preference is enabled, and
     * the attempt counter is still below {@link #MAX_RECONNECT_ATTEMPTS}.</p>
     */
    public static boolean shouldRetryReconnect(boolean wasConnected, boolean wasConnecting,
                                               boolean userDisconnected, boolean autoReconnectPref,
                                               int attempt) {
        return (wasConnected || wasConnecting)
                && !userDisconnected
                && autoReconnectPref
                && (wasConnected || attempt > 0)
                && attempt < MAX_RECONNECT_ATTEMPTS;
    }

    /** Which component crossed the low-battery threshold. */
    public enum LowBatteryHit {NONE, LEFT, RIGHT, SINGLE, CASE}

    /** One battery level reading; level is -1 when unknown, charging suppresses alerts. */
    public static final class BatteryLevel {
        public final int level;
        public final boolean charging;

        public BatteryLevel(int level, boolean charging) {
            this.level = level;
            this.charging = charging;
        }

        public static BatteryLevel unknown() {
            return new BatteryLevel(-1, false);
        }

        @Override
        public String toString() {
            return level + (charging ? "% charging" : "%");
        }
    }

    /** Result of {@link #lowBatteryHit}: the first low component and its level (-1 when none). */
    public static final class LowBatteryResult {
        public final LowBatteryHit hit;
        public final int level;

        LowBatteryResult(LowBatteryHit hit, int level) {
            this.hit = hit;
            this.level = level;
        }

        public boolean isLow() {
            return hit != LowBatteryHit.NONE;
        }

        @Override
        public String toString() {
            return hit + (level >= 0 ? " " + level + "%" : "");
        }
    }

    public static BatteryLevel level(int level, boolean charging) {
        return new BatteryLevel(level, charging);
    }

    /**
     * Shared low-battery detection for AACP (left / right / single), Xiaomi
     * (left / right / case) and third-party single-battery devices.
     *
     * <p>Charging components and unknown (-1) levels never trigger. Priority is
     * LEFT, RIGHT, SINGLE, CASE so LEFT/RIGHT win over the paired single/case values.</p>
     */
    public static LowBatteryResult lowBatteryHit(int threshold, BatteryLevel left, BatteryLevel right,
                                                 BatteryLevel single, BatteryLevel caseLevel) {
        if (threshold <= 0) return new LowBatteryResult(LowBatteryHit.NONE, -1);
        if (isLow(left, threshold)) return new LowBatteryResult(LowBatteryHit.LEFT, left.level);
        if (isLow(right, threshold)) return new LowBatteryResult(LowBatteryHit.RIGHT, right.level);
        if (isLow(single, threshold)) return new LowBatteryResult(LowBatteryHit.SINGLE, single.level);
        if (isLow(caseLevel, threshold)) return new LowBatteryResult(LowBatteryHit.CASE, caseLevel.level);
        return new LowBatteryResult(LowBatteryHit.NONE, -1);
    }

    private static boolean isLow(BatteryLevel battery, int threshold) {
        return battery != null && battery.level >= 0 && !battery.charging && battery.level <= threshold;
    }
}
