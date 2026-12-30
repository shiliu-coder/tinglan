package com.podbridge.app.core;

import java.util.Locale;

/**
 * Pure parsing helpers for the standard BLE characteristics used by
 * third-party earbuds. The optional 0x2BED Battery Level Status sits
 * alongside 0x180F; keeping the byte-level rules here makes them
 * unit-testable without Android.
 */
public final class ThirdPartyInfo {
    private ThirdPartyInfo() {
    }

    /** Parsed 0x2BED Battery Level Status value. */
    public static final class BatteryStatus {
        /** Battery level 0..100, or -1 when the device reports 255 / unknown. */
        public final int level;
        /** Octet 1 bit 0: device is charging. */
        public final boolean charging;
        /** Octet 1 bit 1: device is discharging. */
        public final boolean discharging;
        /** Octet 1 bit 2: status information is not available. */
        public final boolean unavailable;

        public BatteryStatus(int level, boolean charging, boolean discharging, boolean unavailable) {
            this.level = level;
            this.charging = charging;
            this.discharging = discharging;
            this.unavailable = unavailable;
        }
    }

    /**
     * Parses a 0x2BED value: octet 0 = battery level (255 = unknown),
     * octet 1 bit 0 = charging, bit 1 = discharging, bit 2 = not available.
     * Returns null when the payload is too short to be valid.
     */
    public static BatteryStatus parseBatteryLevelStatus(byte[] value) {
        if (value == null || value.length < 2) return null;
        int raw = value[0] & 0xFF;
        int level = raw > 100 ? -1 : raw;
        int flags = value[1] & 0xFF;
        return new BatteryStatus(level,
                (flags & 0x01) != 0,
                (flags & 0x02) != 0,
                (flags & 0x04) != 0);
    }

    /** Short Chinese description, e.g. "85% · 充电中". */
    public static String describe(BatteryStatus s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        if (s.unavailable) {
            sb.append("状态不可用");
        } else if (s.level >= 0) {
            sb.append(s.level).append('%');
            if (s.charging) sb.append(" · 充电中");
            else if (s.discharging) sb.append(" · 放电中");
        } else {
            sb.append("电量未知");
            if (s.charging) sb.append(" · 充电中");
            else if (s.discharging) sb.append(" · 放电中");
        }
        return sb.toString();
    }

    /** Uppercase hex readback, e.g. System ID / PnP ID. */
    public static String hex(byte[] b) {
        if (b == null || b.length == 0) return "";
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02X", x & 0xFF));
        return sb.toString();
    }

    /** Cleans a DIS string value: drops NUL padding and trims. */
    public static String cleanDis(String s) {
        return s == null ? "" : s.replace("\0", "").trim();
    }
}