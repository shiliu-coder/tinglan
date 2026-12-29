package com.podbridge.app.core;

/**
 * Passive parser for Google Fast Pair (service UUID 0xFE2C) BLE advertisement payloads.
 *
 * <p>Outside pairing mode the service data is "Fast Pair account data" that earbuds may
 * extend with a battery notification (typically while the case is open):</p>
 * <pre>
 *   [0]      version and flags — 0x00 (other versions are ignored)
 *   then     fields, each introduced by one byte 0bLLLLTTTT
 *            (L = length of the payload that follows, T = type):
 *     T 0 / 2  account key filter (show / hide UI)
 *     T 1      salt
 *     T 3 / 4  battery values (show / hide UI): left bud, right bud, case,
 *              each 0bSVVVVVVV — S = charging, V = 0..100 %, 0x7F = not known
 *     T 7 / 8  model id and capability map (pairing mode; no battery there)
 * </pre>
 *
 * <p>A bare three-byte payload is the pairing-mode model id and carries no battery.
 * Byte layout per Google's Fast Pair specification ("Advertising: When not discoverable"
 * and "Battery Notification", CC BY 4.0), cross-checked against an independent open-source
 * decoder. Pure logic, no Android dependencies; unit-tested in CoreTests. Only public
 * advertisement bytes are parsed — no pairing, no account keys are stored or transmitted.</p>
 */
public final class FastPair {
    private FastPair() {
    }

    /** Fast Pair BLE service UUID. */
    public static final int SERVICE_UUID = 0xFE2C;

    /** One parsed battery advertisement: up to three values in left / right / case order. */
    public static final class Battery {
        /** Level per position (0..100), -1 when the earbuds report it as not known. */
        public final int[] levels;
        /** Charging flag per position. */
        public final boolean[] charging;
        /** false when the advertisement used the "hide UI" field type (T=4). */
        public final boolean shown;

        Battery(int[] levels, boolean[] charging, boolean shown) {
            this.levels = levels;
            this.charging = charging;
            this.shown = shown;
        }

        /** True when at least one position reports a known level. */
        public boolean hasKnownLevel() {
            for (int l : levels) if (l >= 0) return true;
            return false;
        }
    }

    /**
     * Parse one Fast Pair service data payload with the UUID bytes already removed
     * (as delivered by {@code ScanRecord.getServiceData}).
     *
     * @return the battery notification, or null when the payload has none / is malformed
     */
    public static Battery parse(byte[] data) {
        if (data == null || data.length <= 3) return null; // pairing-mode model id
        if ((data[0] & 0xF0) != 0) return null; // unknown version
        int i = 1;
        int[] levels = null;
        boolean[] charging = null;
        boolean shown = false;
        while (i < data.length) {
            int header = data[i] & 0xFF;
            int length = header >> 4;
            int type = header & 0x0F;
            int end = i + 1 + length;
            if (end > data.length) return null; // truncated: trust nothing in it
            if (type == 3 || type == 4) {
                levels = new int[length];
                charging = new boolean[length];
                shown = type == 3;
                for (int k = 0; k < length; k++) {
                    int b = data[i + 1 + k] & 0xFF;
                    int level = b & 0x7F;
                    levels[k] = level > 100 ? -1 : level; // 0x7F = not known
                    charging[k] = level <= 100 && (b & 0x80) != 0;
                }
            }
            i = end;
        }
        if (levels == null) return null;
        return new Battery(levels, charging, shown);
    }

    /**
     * Chinese display label, e.g. "左耳 85% · 右耳 85% · 充电盒 90%"（充电中 marks charged
     * positions, 未知 marks unknown levels）. Returns "" for the hide-UI field type or
     * when nothing is known.
     */
    public static String describe(Battery b) {
        if (b == null || !b.shown || !b.hasKnownLevel()) return "";
        String[] names = b.levels.length >= 3 ? new String[]{"左耳", "右耳", "充电盒"}
                : b.levels.length == 2 ? new String[]{"左耳", "右耳"}
                : new String[]{"耳机"};
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < b.levels.length && k < names.length; k++) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(names[k]).append(' ').append(b.levels[k] < 0 ? "未知" : b.levels[k] + "%");
            if (b.charging[k]) sb.append(" 充电中");
        }
        return sb.toString();
    }
}