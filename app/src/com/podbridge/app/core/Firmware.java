package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Firmware update identification across sources.
 *
 * Apple: the official "About firmware updates for AirPods" support page
 * (support.apple.com/en-us/106340, HTML) plus a bundled baseline snapshot.
 * Xiaomi/Redmi/POCO: the public MiBudsM8 firmware table (GitHub) plus a bundled
 * baseline snapshot keyed by VID:PID and model name. No vendor cloud login is
 * needed; network access only happens when the user explicitly checks.
 */
public final class Firmware {
    private Firmware() {
    }

    public static final String SOURCE_APPLE = "Apple 官方支持页";
    public static final String SOURCE_XIAOMI = "MiBudsM8 固件库";
    public static final String SOURCE_LOCAL = "内置基线";

    public enum Status {CURRENT, UPDATE_AVAILABLE, DIFFERENT, UNKNOWN}

    public static final class Result {
        public final Status status;
        public final String current;
        public final String latest;
        public final String source;
        public final String note;

        Result(Status status, String current, String latest, String source, String note) {
            this.status = status;
            this.current = current;
            this.latest = latest;
            this.source = source;
            this.note = note;
        }

        public static Result unknown(String current, String note) {
            return new Result(Status.UNKNOWN, current, null, null, note);
        }
    }

    public static final String XIAOMI_FW_BASE =
            "https://raw.githubusercontent.com/BurgerZ/MiBudsM8/master/firmwares/";
    public static final String APPLE_FW_PAGE = "https://support.apple.com/en-us/106340";

    public static final class XiaomiEntry {
        public final String model;
        public final int vendor;
        public final int product;
        public final String version;
        /** Resolved download URL for the firmware archive, or "" when the source has none. */
        public final String link;
        /** Region column from the MiBudsM8 table (e.g. CHINA / GLOBAL), or "". */
        public final String region;
        /** MD5 column from the MiBudsM8 table (lower-case 32 hex), or "". */
        public final String md5;

        public XiaomiEntry(String model, int vendor, int product, String version) {
            this(model, vendor, product, version, "", "", "");
        }

        public XiaomiEntry(String model, int vendor, int product, String version,
                           String link, String region, String md5) {
            this.model = model;
            this.vendor = vendor;
            this.product = product;
            this.version = version;
            this.link = link == null ? "" : link;
            this.region = region == null ? "" : region;
            this.md5 = md5 == null ? "" : md5;
        }
    }

    // ---- Apple -------------------------------------------------------------

    private static final String[][] APPLE_BASELINE = {
            {"AirPods 1", "6.8.8"},
            {"AirPods 2", "6F21"},
            {"AirPods 3", "6F21"},
            {"AirPods 4", "9B47"},
            {"AirPods 4 with Active Noise Cancellation", "9B47"},
            {"AirPods 5", "9B47"},
            {"AirPods 5 with Wireless Charging Case", "9B47"},
            {"AirPods Pro 1", "6F21"},
            {"AirPods Pro 2 with MagSafe Charging Case (Lightning)", "9B47"},
            {"AirPods Pro 2 with MagSafe Charging Case (USB-C)", "9B47"},
            {"AirPods Pro 3", "9B47"},
            {"AirPods Max 1 (Lightning)", "6F25"},
            {"AirPods Max 1 (USB-C)", "7E108"},
    };

    public static Map<String, String> appleBaseline() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String[] row : APPLE_BASELINE) out.put(row[0], row[1]);
        return out;
    }

    /** Maps our Models.Model.kind to the label used on Apple's firmware page. */
    public static String appleLabelForKind(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "airpods1": return "AirPods 1";
            case "airpods2": return "AirPods 2";
            case "airpods3": return "AirPods 3";
            case "airpods4": return "AirPods 4";
            case "airpods4anc": return "AirPods 4 with Active Noise Cancellation";
            case "airpods5": return "AirPods 5";
            case "airpods5wcc": return "AirPods 5 with Wireless Charging Case";
            case "airpodspro1": return "AirPods Pro 1";
            case "airpodspro2": return "AirPods Pro 2 with MagSafe Charging Case (Lightning)";
            case "airpodspro2usbc": return "AirPods Pro 2 with MagSafe Charging Case (USB-C)";
            case "airpodspro3": return "AirPods Pro 3";
            case "airpodsmax": return "AirPods Max 1 (Lightning)";
            case "airpodsmaxusbc": return "AirPods Max 1 (USB-C)";
            default: return null;
        }
    }

    private static final Pattern LI = Pattern.compile("<li[^>]*>(.*?)</li>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern FIRMWARE_LINE = Pattern.compile("^(.+?):\\s*([0-9A-Za-z.]+)$");

    /** Extracts "AirPods ...: firmware" entries from Apple's support HTML page. */
    public static Map<String, String> parseAppleSupport(String html) {
        Map<String, String> out = new LinkedHashMap<>();
        if (html == null) return out;
        Matcher m = LI.matcher(html);
        while (m.find()) {
            String text = decodeEntities(m.group(1).replaceAll("<[^>]+>", " "));
            text = text.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
            if (!text.contains("AirPods")) continue;
            Matcher fm = FIRMWARE_LINE.matcher(text);
            if (!fm.matches()) continue;
            String name = fm.group(1).trim();
            String version = fm.group(2).trim();
            if (name.startsWith("AirPods") && version.matches("[0-9A-Za-z.]+")) out.put(name, version);
        }
        return out;
    }

    private static String decodeEntities(String s) {
        return s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&#39;", "'")
                .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&mdash;", "-").replace("&ndash;", "-");
    }

    public static Result checkApple(String kind, String currentVersion, Map<String, String> catalog) {
        String current = currentVersion == null ? "" : currentVersion.trim();
        if (current.isEmpty()) return Result.unknown(null, "设备尚未上报固件版本");
        String label = appleLabelForKind(kind);
        boolean localOnly = catalog == null || catalog.isEmpty();
        Map<String, String> cat = localOnly ? appleBaseline() : catalog;
        String latest = label == null ? null : cat.get(label);
        if (latest == null) return Result.unknown(current, "机型固件目录暂无对应条目");
        String source = localOnly ? SOURCE_LOCAL : SOURCE_APPLE;
        if (current.equalsIgnoreCase(latest)) {
            return new Result(Status.CURRENT, current, latest, source, "已是最新版本");
        }
        return new Result(Status.UPDATE_AVAILABLE, current, latest, source, "官方最新版本为 " + latest);
    }

    // ---- Xiaomi ------------------------------------------------------------

    public static List<XiaomiEntry> xiaomiBaseline() {
        List<XiaomiEntry> out = new ArrayList<>();
        for (String line : XiaomiFirmwareData.ENTRIES) {
            String[] p = line.split("\\|");
            if (p.length != 4) continue;
            try {
                out.add(new XiaomiEntry(p[0], Integer.parseInt(p[1], 16), Integer.parseInt(p[2], 16), p[3]));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static final Pattern MD5_HEX = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern MD_LINK = Pattern.compile("\\((\\S+?)\\)");

    private static String resolveFirmwareLink(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        Matcher lm = MD_LINK.matcher(s);
        if (lm.find()) s = lm.group(1);
        s = s.replace("<", "").replace(">", "").trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        while (s.startsWith("./")) s = s.substring(2);
        if (s.startsWith("/")) s = s.substring(1);
        if (s.contains("..")) return "";
        return XIAOMI_FW_BASE + s;
    }

    /**
     * Parses the MiBudsM8 firmware README markdown
     * (# Model headings + | VID | PID | Version | Link | Region | MD5 | tables).
     * Keeps the highest version per model+VID:PID together with its link, region and MD5.
     */
    public static List<XiaomiEntry> parseXiaomiReadme(String markdown) {
        List<XiaomiEntry> out = new ArrayList<>();
        if (markdown == null) return out;
        String model = null;
        Map<String, XiaomiEntry> best = new LinkedHashMap<>();
        for (String raw : markdown.split("\\R")) {
            String line = raw.trim();
            if (line.startsWith("# ")) {
                model = line.substring(2).trim();
                continue;
            }
            if (model == null || !line.startsWith("|")) continue;
            String body = line;
            if (body.startsWith("|")) body = body.substring(1);
            if (body.endsWith("|")) body = body.substring(0, body.length() - 1);
            String[] cols = body.split("\\|", -1);
            if (cols.length < 3) continue;
            String vidHex = cols[0].trim();
            String pidHex = cols[1].trim();
            String version = cols[2].trim();
            if (!vidHex.matches("[0-9A-Fa-f]{4}") || !pidHex.matches("[0-9A-Fa-f]{4}")
                    || !version.matches("[0-9]+(?:\\.[0-9]+)+")) continue;
            try {
                int vid = Integer.parseInt(vidHex, 16);
                int pid = Integer.parseInt(pidHex, 16);
                String link = cols.length > 3 ? resolveFirmwareLink(cols[3]) : "";
                String region = cols.length > 4 ? cols[4].trim() : "";
                if (region.matches("-+")) region = "";
                String md5 = cols.length > 5 ? cols[5].trim().toLowerCase(Locale.ROOT) : "";
                if (!MD5_HEX.matcher(md5).matches()) md5 = "";
                String key = model + "|" + vid + "|" + pid;
                XiaomiEntry existing = best.get(key);
                if (existing == null || compareVersions(version, existing.version) > 0) {
                    best.put(key, new XiaomiEntry(model, vid, pid, version, link, region, md5));
                }
            } catch (Throwable ignored) {
            }
        }
        out.addAll(best.values());
        return out;
    }

    /** All catalog rows matching the device's VID:PID (fallback: normalized model name). */
    public static List<XiaomiEntry> matchingXiaomi(String modelName, int vendor, int product,
                                                   List<XiaomiEntry> catalog) {
        List<XiaomiEntry> cat = catalog == null || catalog.isEmpty() ? xiaomiBaseline() : catalog;
        List<XiaomiEntry> matches = new ArrayList<>();
        if (vendor >= 0 && product >= 0) {
            for (XiaomiEntry e : cat) {
                if (e.vendor == vendor && e.product == product) matches.add(e);
            }
        }
        if (matches.isEmpty() && modelName != null && !modelName.trim().isEmpty()) {
            String wanted = normalizeModel(modelName);
            for (XiaomiEntry e : cat) {
                if (normalizeModel(e.model).equals(wanted)) matches.add(e);
            }
        }
        return matches;
    }

    public static Result checkXiaomi(String modelName, int vendor, int product, String currentVersion,
                                     List<XiaomiEntry> catalog) {
        String current = currentVersion == null ? "" : currentVersion.trim();
        if (current.isEmpty()) return Result.unknown(null, "设备尚未上报固件版本");
        List<XiaomiEntry> cat = catalog == null || catalog.isEmpty() ? xiaomiBaseline() : catalog;
        boolean localOnly = cat == null || catalog == null || catalog.isEmpty();
        List<XiaomiEntry> matches = matchingXiaomi(modelName, vendor, product, cat);
        if (matches.isEmpty()) return Result.unknown(current, "固件目录暂无该型号条目");
        XiaomiEntry pick = matches.get(0);
        for (XiaomiEntry e : matches) {
            if (compareVersions(e.version, pick.version) > 0) pick = e;
        }
        String source = localOnly ? SOURCE_LOCAL : SOURCE_XIAOMI;
        int cmp = compareVersions(current, pick.version);
        if (cmp == 0) return new Result(Status.CURRENT, current, pick.version, source, "已是最新已知版本");
        if (cmp < 0) return new Result(Status.UPDATE_AVAILABLE, current, pick.version, source,
                "固件库记录最新版本为 " + pick.version + "（" + pick.model + "）");
        return new Result(Status.DIFFERENT, current, pick.version, source,
                "当前版本高于固件库记录 " + pick.version + "（可能为更新区域版本）");
    }

    private static String normalizeModel(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "");
    }

    /** Compares dotted numeric versions; non-numeric tokens compare as 0. */
    public static int compareVersions(String a, String b) {
        String[] pa = normalizeVersion(a).split("\\.");
        String[] pb = normalizeVersion(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long va = i < pa.length ? parsePart(pa[i]) : 0;
            long vb = i < pb.length ? parsePart(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    private static String normalizeVersion(String v) {
        if (v == null) return "0";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s.isEmpty() ? "0" : s;
    }

    private static long parsePart(String s) {
        int n = 0;
        while (n < s.length() && Character.isDigit(s.charAt(n))) n++;
        if (n == 0) return 0;
        try {
            return Long.parseLong(s.substring(0, n));
        } catch (Throwable t) {
            return 0;
        }
    }
}
