package com.podbridge.app.core;

/**
 * Snapshot of latest known Xiaomi / Redmi / POCO earbuds firmware versions keyed by
 * model name and Xiaomi VID:PID, parsed from the public MiBudsM8 firmware table
 * (github.com/BurgerZ/MiBudsM8, firmwares/README.md), retrieved 2026-12-28.
 * Used as an offline baseline when the optional online refresh is unavailable.
 */
final class XiaomiFirmwareData {
    private XiaomiFirmwareData() {
    }

    static final String[] ENTRIES = {
            "FlipBuds Pro|0001|0000|7.6.3.15",
            "FlipBuds Pro|0001|0001|8.6.2.0",
            "REDMI Buds 6 Pro|2717|509D|1.1.9.9",
            "REDMI Buds 6 Pro 电竞版|2717|50AF|1.2.9.9",
            "REDMI Buds 7S|2717|50B9|2.0.6.0",
            "REDMI Buds 8|2717|50F2|1.2.2.0",
            "REDMI Buds 8|2717|50F3|5.2.0.4",
            "REDMI Buds 8 Active|2717|50E2|3.0.6.5",
            "REDMI Buds 8 Lite|2717|50EF|1.1.0.7",
            "REDMI Buds 8 Pro|2717|50E3|1.2.3.7",
            "REDMI Buds 8 Pro|2717|50E5|3.2.2.6",
            "REDMI Buds 8 活力版|2717|50E1|1.0.7.3",
            "REDMI Buds 8 青春版|2717|50EE|2.1.1.6",
            "REDMI Buds 8S|2717|511C|1.0.9.0",
            "REDMI Clip Neo|2717|511E|1.1.5.5",
            "REDMI Headphones Neo|2717|50F0|3.0.2.9",
            "REDMI 头戴降噪耳机|2717|50FB|2.1.2.9",
            "Redmi AirDots 3 Pro|5A4D|EA03|1.1.1.1",
            "Redmi Buds 3|2717|5027|1.0.3.15",
            "Redmi Buds 3 Pro|5A4D|EA0A|1.1.1.1",
            "Redmi Buds 3 Pro|5A4D|EA0B|1.1.1.1",
            "Redmi Buds 4 Pro|5A4D|EA0E|1.1.1.6",
            "Redmi Buds 4 Pro|5A4D|EA0F|2.0.2.2",
            "Redmi Buds 5|2717|506A|1.0.3.8",
            "Redmi Buds 5|2717|5087|2.0.4.0",
            "Redmi Buds 5 AAPE|2717|506B|1.0.3.8",
            "Redmi Buds 5 Pro|2717|506C|4.1.9.1",
            "Redmi Buds 5 Pro|2717|506D|4.3.9.1",
            "Redmi Buds 5 Pro Gaming|2717|506F|4.2.9.1",
            "Redmi Buds 6|2717|509F|1.1.7.8",
            "Redmi Buds 6|2717|50A0|1.1.7.8",
            "Redmi Buds 6|2717|50A7|1.1.7.8",
            "Redmi Buds 6 Pro|2717|509E|1.3.9.9",
            "Redmi Buds 6S|2717|5095|1.0.2.2",
            "Xiaomi Air 5|2717|5113|1.1.1.7",
            "Xiaomi Buds 3|2717|5026|5.1.5.1",
            "Xiaomi Buds 3|2717|502B|5.3.3.9",
            "Xiaomi Buds 4|2717|5044|4.0.3.9",
            "Xiaomi Buds 4 Pro|2717|5035|2.5.7.4",
            "Xiaomi Buds 4 Pro|2717|503B|4.5.6.3",
            "Xiaomi Buds 5|2717|5081|1.3.6.4",
            "Xiaomi Buds 5|2717|5082|3.1.0.2",
            "Xiaomi Buds 5 Pro|2717|50AD|1.5.3.2",
            "Xiaomi Buds 5 Pro|2717|50B4|3.3.5.2",
            "Xiaomi Buds 5 Pro Wi-Fi|2717|50AB|2.3.9.2",
            "Xiaomi Buds 5 Pro Wi-Fi|2717|50AC|5.3.2.3",
            "Xiaomi Buds 6|2717|50EA|1.8.9.5",
            "Xiaomi Buds 6|2717|50EB|5.0.9.3",
            "Xiaomi OpenWear Stereo Pro|2717|50D7|3.1.0.5",
            "Xiaomi 开放式耳机|2717|507F|1.0.4.7",
            "Xiaomi 开放式耳机 Pro|2717|50B8|1.1.0.3",
            "Xiaomi 耳夹式耳机|2717|50DB|1.5.1.4",
            "Xiaomi 骨传导耳机2|2717|50B5|1.0.3.6",
    };
}
