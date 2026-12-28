package com.podbridge.app.core;

import java.util.Locale;

/**
 * Headphone / phone brand recognition shared by the runtime and UI.
 *
 * Apple and Xiaomi keep their dedicated protocol paths (AACP / RCSP). OPPO
 * (ColorOS / HeyMelody), HUAWEI (HarmonyOS / AI Life) and vivo (OriginOS)
 * accessories use the generic system-audio + standard BLE GATT path.
 */
public final class Brands {
    private Brands() {
    }

    public enum Brand {APPLE, XIAOMI, OPPO, HUAWEI, VIVO, OTHER}

    public static Brand detect(String name) {
        if (name == null || name.trim().isEmpty()) return Brand.OTHER;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("airpods") || n.contains("beats") || n.contains("powerbeats")) return Brand.APPLE;
        if (XiaomiProtocol.isXiaomiName(name)) return Brand.XIAOMI;
        if (n.contains("oppo") || n.contains("enco") || n.contains("oneplus") || n.contains("realme")
                || name.contains("一加") || name.contains("真我") || name.contains("欧珀")) return Brand.OPPO;
        if (n.contains("huawei") || n.contains("honor") || n.contains("freebuds") || n.contains("freelace")
                || name.contains("华为") || name.contains("荣耀")) return Brand.HUAWEI;
        if (n.contains("vivo") || n.contains("iqoo")) return Brand.VIVO;
        return Brand.OTHER;
    }

    public static boolean isThirdParty(Brand b) {
        return b == Brand.OPPO || b == Brand.HUAWEI || b == Brand.VIVO;
    }

    public static String key(Brand b) {
        switch (b) {
            case APPLE: return "apple";
            case XIAOMI: return "xiaomi";
            case OPPO: return "oppo";
            case HUAWEI: return "huawei";
            case VIVO: return "vivo";
            default: return "other";
        }
    }

    public static Brand fromKey(String key) {
        if (key == null) return Brand.OTHER;
        switch (key.toLowerCase(Locale.ROOT)) {
            case "apple":
            case "airpods":
                return Brand.APPLE;
            case "xiaomi":
            case "redmi":
            case "poco":
                return Brand.XIAOMI;
            case "oppo":
            case "oneplus":
            case "realme":
                return Brand.OPPO;
            case "huawei":
            case "honor":
                return Brand.HUAWEI;
            case "vivo":
            case "iqoo":
                return Brand.VIVO;
            default: return Brand.OTHER;
        }
    }

    public static String label(Brand b) {
        switch (b) {
            case APPLE: return "AirPods / Beats";
            case XIAOMI: return "小米 / Redmi / POCO";
            case OPPO: return "OPPO / OnePlus / realme";
            case HUAWEI: return "华为 / 荣耀";
            case VIVO: return "vivo / iQOO";
            default: return "其他耳机";
        }
    }

    public static String shortLabel(Brand b) {
        switch (b) {
            case APPLE: return "AirPods";
            case XIAOMI: return "小米 / Redmi";
            case OPPO: return "OPPO / OnePlus / realme";
            case HUAWEI: return "华为 / 荣耀";
            case VIVO: return "vivo / iQOO";
            default: return "其他";
        }
    }

    /** Candidate package names of the vendor's official earbud management app. */
    public static String[] officialAppPackages(Brand b) {
        switch (b) {
            case XIAOMI:
                return new String[]{"com.mi.earphone"};
            case OPPO:
                return new String[]{"com.heytap.headset", "com.oplus.melody"};
            case HUAWEI:
                return new String[]{"com.huawei.smartaudio", "com.huawei.smarthome"};
            case VIVO:
                return new String[]{"com.vivo.vivotws"};
            default:
                return new String[0];
        }
    }

    public static String officialAppName(Brand b) {
        switch (b) {
            case XIAOMI: return "小米耳机";
            case OPPO: return "欢律 HeyMelody";
            case HUAWEI: return "华为音频连接 / 智慧生活";
            case VIVO: return "vivo 耳机";
            case APPLE: return "iPhone / iPad / Mac 系统更新（安卓无官方固件工具）";
            default: return "耳机厂商官方 App";
        }
    }

    /**
     * Firmware upgrade guidance for brands without a public OTA protocol. We do
     * not write vendor firmware from this app; these are the safe official paths.
     */
    public static String firmwareGuide(Brand b) {
        switch (b) {
            case APPLE:
                return "AirPods 固件由 iOS / 系统自动推送，本应用只提示官方最新版本，不提供刷写。";
            case XIAOMI:
                return "小米/Redmi 耳机固件请在「小米耳机」官方 App 内升级；本应用只做版本比对与升级指引，不下载、不刷写固件。";
            case OPPO:
                return "OPPO / OnePlus / realme 耳机固件请使用「欢律 HeyMelody」或 ColorOS 系统蓝牙更新；本应用只做版本比对与升级指引，不下载、不刷写固件。";
            case HUAWEI:
                return "华为 / 荣耀耳机固件请在「华为音频连接 / 智慧生活（AI Life）」或 HarmonyOS 系统蓝牙中更新；本应用只做版本比对与升级指引，不下载、不刷写固件。";
            case VIVO:
                return "vivo / iQOO 耳机固件请在「vivo 耳机」App 或 OriginOS 系统蓝牙中更新；本应用只做版本比对与升级指引，不下载、不刷写固件。";
            default:
                return "请使用耳机厂商官方 App 更新固件；本应用不刷写未知品牌固件。";
        }
    }
}
