package com.podbridge.app.core;

import java.util.Locale;

/**
 * Device-kind foundation for the future multi-device hub.
 *
 * 1.0.x focuses on Bluetooth earbuds; watches/bands and owned hardware are
 * recognised and kept out of the earbud protocol paths so they never get
 * misrouted as AirPods/Xiaomi earbuds. The same profile table is the hook for
 * later Vela QuickApp / standard-BLE watch and custom-hardware support.
 */
public final class DeviceProfiles {
    private DeviceProfiles() {
    }

    public enum Kind {AIRPODS, XIAOMI_BUDS, THIRD_PARTY_BUDS, WATCH, OWN_DEVICE, OTHER}

    public enum Transport {CLASSIC_L2CAP, RCSP_RFCOMM, STANDARD_BLE_GATT, WATCH_BRIDGE, UNKNOWN}

    public static boolean isWatchLike(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("watch") || n.contains("smart band") || n.contains("smartband")
                || n.contains("miband") || n.contains("mi band") || n.contains("redmi band")
                || name.contains("手表") || name.contains("手环");
    }

    /** Classifies a Bluetooth name; watches/bands win over brand-based earbud matches. */
    public static Kind kindOf(String name) {
        if (name == null || name.trim().isEmpty()) return Kind.OTHER;
        if (isWatchLike(name)) return Kind.WATCH;
        Brands.Brand b = Brands.detect(name);
        switch (b) {
            case APPLE: return Kind.AIRPODS;
            case XIAOMI: return Kind.XIAOMI_BUDS;
            case OPPO:
            case HUAWEI:
            case VIVO: return Kind.THIRD_PARTY_BUDS;
            default: return Kind.OTHER;
        }
    }

    public static boolean isEarbudKind(Kind k) {
        return k == Kind.AIRPODS || k == Kind.XIAOMI_BUDS || k == Kind.THIRD_PARTY_BUDS;
    }

    public static boolean isPreparedFutureKind(Kind k) {
        return k == Kind.WATCH || k == Kind.OWN_DEVICE;
    }

    public static String label(Kind k) {
        switch (k) {
            case AIRPODS: return "AirPods / Beats";
            case XIAOMI_BUDS: return "小米 / Redmi 耳机";
            case THIRD_PARTY_BUDS: return "第三方耳机";
            case WATCH: return "手表 / 手环（设备中枢预留）";
            case OWN_DEVICE: return "自有硬件（设备中枢预留）";
            default: return "其他蓝牙设备";
        }
    }

    public static Transport transport(Kind k) {
        switch (k) {
            case AIRPODS: return Transport.CLASSIC_L2CAP;
            case XIAOMI_BUDS: return Transport.RCSP_RFCOMM;
            case THIRD_PARTY_BUDS: return Transport.STANDARD_BLE_GATT;
            case WATCH:
            case OWN_DEVICE: return Transport.WATCH_BRIDGE;
            default: return Transport.UNKNOWN;
        }
    }

    public static String transportLabel(Kind k) {
        switch (transport(k)) {
            case CLASSIC_L2CAP: return "AACP / Classic L2CAP";
            case RCSP_RFCOMM: return "RCSP / RFCOMM + BLE GATT";
            case STANDARD_BLE_GATT: return "系统音频 + 标准 BLE GATT";
            case WATCH_BRIDGE: return "BLE GATT / Vela QuickApp 互联（规划）";
            default: return "未识别";
        }
    }

    /** Hint shown on the Connect page for a bonded device of this kind. */
    public static String connectHint(Kind k, Brands.Brand brand) {
        switch (k) {
            case AIRPODS: return "";
            case XIAOMI_BUDS: return " · 小米/Redmi（RCSP 控制）";
            case THIRD_PARTY_BUDS:
                return " · " + (brand == null ? "第三方耳机" : Brands.shortLabel(brand)) + "（标准 BLE 电量/设备信息）";
            case WATCH:
                return " · 手表/手环（设备中枢预留，耳机模块暂不接管）";
            case OWN_DEVICE:
                return " · 自有硬件（设备中枢预留）";
            default: return " · 非已知品牌，可能连不上";
        }
    }

    /** Short note for the future device-hub roadmap (used by docs/about pages). */
    public static String futureNote(Kind k) {
        switch (k) {
            case WATCH:
                return "手表/手环：已预留设备分类与过滤；后续通过 Vela QuickApp 互联或标准 BLE GATT 接入电量、心率与提醒。";
            case OWN_DEVICE:
                return "自有硬件：预留统一设备 Profile；后续接入自研 BLE GATT 协议、配对加密与 OTA 校验。";
            case AIRPODS:
            case XIAOMI_BUDS:
            case THIRD_PARTY_BUDS:
                return "耳机模块：当前版本的核心管理对象。";
            default:
                return "其他设备：仅做基础 BLE 扫描/信息展示，不误走耳机协议。";
        }
    }

    /** True when a device with this name should be handled as a watch/band, not an earbud. */
    public static boolean isWatchDevice(String name) {
        return kindOf(name) == Kind.WATCH;
    }
}
