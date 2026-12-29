package com.podbridge.app.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure local-only firmware read-only timeline helpers: device short hash, seen versions,
 * change detection and a bounded log (max 10). No firmware download/flash logic lives here.
 */
public final class FirmwareTimeline {
    private FirmwareTimeline() {
    }

    public static final int MAX_LOG = 10;

    public static final class Seen {
        public final String version;
        public final long at;

        public Seen(String version, long at) {
            this.version = cleanVersion(version);
            this.at = Math.max(0L, at);
        }
    }

    public static final class Entry {
        public final long t;
        public final String dev;
        public final String from;
        public final String to;

        public Entry(long t, String dev, String from, String to) {
            this.t = Math.max(0L, t);
            this.dev = dev == null ? "unknown" : dev;
            this.from = cleanVersion(from);
            this.to = cleanVersion(to);
        }
    }

    public static final class Pending {
        public final String from;
        public final String to;
        public final long at;

        public Pending(String from, String to, long at) {
            this.from = cleanVersion(from);
            this.to = cleanVersion(to);
            this.at = Math.max(0L, at);
        }
    }

    /** Short SHA-256 hash of a device address; never stores the raw address. */
    public static String deviceKey(String address) {
        if (address == null || address.trim().isEmpty()) return "unknown";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(address.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6 && i < d.length; i++) sb.append(String.format(Locale.ROOT, "%02x", d[i] & 0xFF));
            return sb.toString();
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** Change is detected only when a previous seen version exists and differs; never claims success. */
    public static Pending detect(Seen seen, String current, long now) {
        String cur = cleanVersion(current);
        if (cur.isEmpty() || seen == null || seen.version.isEmpty()) return null;
        if (cur.equals(seen.version)) return null;
        return new Pending(seen.version, cur, now);
    }

    public static List<Entry> append(List<Entry> existing, Entry entry) {
        List<Entry> out = new ArrayList<>();
        if (existing != null) out.addAll(existing);
        if (entry != null) out.add(entry);
        while (out.size() > MAX_LOG) out.remove(0);
        return out;
    }

    public static String encodeSeen(Map<String, Seen> seen) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        if (seen != null) {
            for (Map.Entry<String, Seen> e : seen.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escape(e.getKey())).append("\":{\"v\":\"")
                        .append(escape(e.getValue().version)).append("\",\"at\":")
                        .append(e.getValue().at).append('}');
            }
        }
        return sb.append('}').toString();
    }

    public static Map<String, Seen> decodeSeen(String json) {
        Map<String, Seen> out = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            Object root = MiniJson.parse(json);
            if (!(root instanceof Map)) return out;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) root).entrySet()) {
                if (!(e.getValue() instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) e.getValue();
                Object v = m.get("v");
                if (v == null) continue;
                out.put(String.valueOf(e.getKey()), new Seen(String.valueOf(v), asLong(m.get("at"))));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static String encodeLog(List<Entry> log) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        if (log != null) {
            for (Entry e : log) {
                if (e == null) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"t\":").append(e.t)
                        .append(",\"dev\":\"").append(escape(e.dev))
                        .append("\",\"from\":\"").append(escape(e.from))
                        .append("\",\"to\":\"").append(escape(e.to)).append("\"}");
            }
        }
        return sb.append(']').toString();
    }

    public static List<Entry> decodeLog(String json) {
        List<Entry> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            Object root = MiniJson.parse(json);
            if (!(root instanceof List)) return out;
            for (Object item : (List<?>) root) {
                if (!(item instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) item;
                out.add(new Entry(asLong(m.get("t")), str(m.get("dev")), str(m.get("from")), str(m.get("to"))));
            }
        } catch (Throwable ignored) {
        }
        while (out.size() > MAX_LOG) out.remove(0);
        return out;
    }

    private static String cleanVersion(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        String t = s.trim();
        for (int i = 0; i < t.length() && sb.length() < 32; i++) {
            char c = t.charAt(i);
            if (c >= 0x20) sb.append(c);
        }
        return sb.toString();
    }

    private static long asLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Throwable ignored) {
            }
        }
        return 0L;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default:
                    if (c >= 0x20) sb.append(c);
            }
        }
        return sb.toString();
    }
}
