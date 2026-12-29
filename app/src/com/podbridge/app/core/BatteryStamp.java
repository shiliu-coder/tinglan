package com.podbridge.app.core;

import java.util.Locale;

/**
 * Timestamp + source of the last real battery readback.
 *
 * <p>Semantics (pure core, shared by Session.State, XiaomiState, ThirdPartyState,
 * widget snapshots and UI):</p>
 * <ul>
 *   <li>{@link #readback} advances {@code at} <b>only</b> when real battery data arrived:
 *       hasBattery=true, now &gt; 0 and a concrete source (AACP BatteryEvent, Xiaomi
 *       applyXiaomiLocked with non-null info, or a successful standard BLE 0x180F read).
 *       Non-battery events, control writes (e.g. Xiaomi noise/EQ publishing without a new
 *       readback), stale polling publishes, disconnects and reconnects must pass
 *       hasBattery=false or keep the previous stamp.</li>
 *   <li>When no battery data is present the previous stamp is preserved unchanged; it is
 *       never cleared or refreshed implicitly.</li>
 *   <li>{@code at == 0} / {@link #UNKNOWN} means the update time is unknown; callers must
 *       show "更新时间未知" instead of "刚才/过期" and never fall back to other timestamps.</li>
 * </ul>
 */
public final class BatteryStamp {
    /** Where the battery reading came from. */
    public enum Source {
        UNKNOWN("unknown", "未知"),
        AACP("aacp", "AACP"),
        XIAOMI_READBACK("xiaomi_readback", "小米读回"),
        BLE_STD("ble_std", "标准 BLE 0x180F");

        public final String key;
        public final String label;

        Source(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public static Source fromKey(String key) {
            if (key == null) return UNKNOWN;
            switch (key.trim().toLowerCase(Locale.ROOT)) {
                case "aacp":
                    return AACP;
                case "xiaomi_readback":
                case "xiaomi":
                    return XIAOMI_READBACK;
                case "ble_std":
                case "ble":
                    return BLE_STD;
                default:
                    return UNKNOWN;
            }
        }
    }

    /** Unknown stamp: never read back, used as the neutral/default value. */
    public static final BatteryStamp UNKNOWN = new BatteryStamp(0L, Source.UNKNOWN);

    /** Epoch milliseconds of the last real battery readback; 0 when unknown. */
    public final long at;
    public final Source source;

    private BatteryStamp(long at, Source source) {
        this.at = at;
        this.source = source == null ? Source.UNKNOWN : source;
    }

    /** Restore a persisted stamp; invalid input collapses to {@link #UNKNOWN}. */
    public static BatteryStamp of(long at, Source source) {
        if (at <= 0 || source == null || source == Source.UNKNOWN) return UNKNOWN;
        return new BatteryStamp(at, source);
    }

    /**
     * Produce the next stamp after an observation.
     *
     * @param prev       previous stamp (null treated as {@link #UNKNOWN})
     * @param now        observation time in epoch ms
     * @param source     readback source; UNKNOWN/null never advances
     * @param hasBattery whether the observation actually contained battery data
     * @return a new stamp only when real battery data arrived; otherwise {@code prev}
     */
    public static BatteryStamp readback(BatteryStamp prev, long now, Source source, boolean hasBattery) {
        if (prev == null) prev = UNKNOWN;
        if (!hasBattery || now <= 0 || source == null || source == Source.UNKNOWN) return prev;
        return new BatteryStamp(now, source);
    }

    /** True when a real readback time and source are present. */
    public boolean known() {
        return at > 0 && source != Source.UNKNOWN;
    }

    /**
     * Milliseconds since the last readback, clamped to 0 on clock skew; -1 when unknown
     * or {@code now <= 0}. Old timestamps are never treated as "just now".
     */
    public long age(long now) {
        if (!known() || now <= 0) return -1L;
        return now <= at ? 0L : now - at;
    }

    /**
     * Fresh means a known readback with {@code 0 <= age < staleMs}. Exactly staleMs is
     * stale; unknown, non-positive now and non-positive staleMs are never fresh.
     */
    public boolean isFresh(long now, long staleMs) {
        if (!known() || now <= 0 || staleMs <= 0) return false;
        return age(now) < staleMs;
    }

    /** Display label for the source: AACP / 小米读回 / 标准 BLE 0x180F / 未知. */
    public String displaySource() {
        return source.label;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BatteryStamp)) return false;
        BatteryStamp other = (BatteryStamp) o;
        return at == other.at && source == other.source;
    }

    @Override
    public int hashCode() {
        return (int) (at ^ (at >>> 32)) * 31 + source.hashCode();
    }

    @Override
    public String toString() {
        return known() ? "BatteryStamp{" + at + ", " + source + "}" : "BatteryStamp{UNKNOWN}";
    }
}
