package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Dependency-free backup envelope for "data & network" (DATA-10).
 *
 * <p>Exports only safe scalar preferences, display-only headset profile names and battery
 * history without Bluetooth addresses. Pairing keys, ENC/IRK, the primary device address,
 * widget tokens and update state are never exported. Unknown/corrupt input is rejected
 * before any existing preference is changed by the UI.</p>
 */
public final class Backup {
    private Backup() {
    }

    public static final int SCHEMA = 1;
    private static final Pattern MAC = Pattern.compile("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}");
    private static final Pattern SECRET_KEY = Pattern.compile(
            "(?i)^(keys\\.|update\\.|widget\\.)|irk|enc|device\\.address|^devices$|\\.addr$|^firmware\\.(apple|xiaomi)$");

    public static final class Parsed {
        public final Map<String, Object> prefs;
        public final Map<String, String> types;
        public final List<String> profiles;
        public final List<Map<String, Object>> batteryHistory;

        Parsed(Map<String, Object> prefs, Map<String, String> types, List<String> profiles,
               List<Map<String, Object>> batteryHistory) {
            this.prefs = Collections.unmodifiableMap(prefs);
            this.types = Collections.unmodifiableMap(types);
            this.profiles = Collections.unmodifiableList(profiles);
            this.batteryHistory = Collections.unmodifiableList(batteryHistory);
        }

        public int batteryCount() {
            return batteryHistory.size();
        }
    }

    /** True when a preference key may be exported. */
    public static boolean exportableKey(String key) {
        if (key == null || key.isEmpty()) return false;
        if (key.equals("battery.history") || key.equals("devices")) return false;
        if (key.startsWith("firmware.apple") || key.startsWith("firmware.xiaomi")) return false;
        return !SECRET_KEY.matcher(key).find();
    }

    /** Export raw SharedPreferences (getAll) into a compact, sanitized JSON envelope. */
    public static String exportJson(Map<String, ?> raw, long now) {
        Map<String, Object> prefs = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        List<String> profiles = new ArrayList<>();
        List<Map<String, Object>> history = new ArrayList<>();
        if (raw != null) {
            List<String> keys = new ArrayList<>(raw.keySet());
            Collections.sort(keys);
            for (String key : keys) {
                Object v = raw.get(key);
                if (key == null || v == null) continue;
                if ("devices".equals(key)) {
                    profiles = profileNames(v);
                    continue;
                }
                if ("battery.history".equals(key)) {
                    history = sanitizedHistory(v);
                    continue;
                }
                if (!exportableKey(key)) continue;
                if (v instanceof Boolean) {
                    prefs.put(key, v);
                    types.put(key, "b");
                } else if (v instanceof Integer) {
                    prefs.put(key, v);
                    types.put(key, "i");
                } else if (v instanceof Long) {
                    prefs.put(key, v);
                    types.put(key, "l");
                } else if (v instanceof Float) {
                    prefs.put(key, v);
                    types.put(key, "f");
                } else if (v instanceof Number) {
                    prefs.put(key, v);
                    types.put(key, "l");
                } else if (v instanceof String) {
                    prefs.put(key, sanitizeString((String) v));
                    types.put(key, "s");
                }
            }
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", SCHEMA);
        root.put("exportedAt", Math.max(0L, now));
        root.put("profiles", profiles);
        root.put("batteryHistory", history);
        root.put("prefs", prefs);
        root.put("types", types);
        StringBuilder sb = new StringBuilder();
        writeJson(sb, root);
        return sb.toString();
    }

    /** Parse and validate a backup JSON string; corrupt input throws IllegalArgumentException. */
    public static Parsed parse(String json) {
        if (json == null || json.trim().isEmpty()) throw new IllegalArgumentException("空备份文件");
        Object rootObj = MiniJson.parse(json);
        if (!(rootObj instanceof Map)) throw new IllegalArgumentException("备份格式不是对象");
        Map<?, ?> root = (Map<?, ?>) rootObj;
        Object schema = root.get("schema");
        if (!(schema instanceof Number) || ((Number) schema).intValue() != SCHEMA) {
            throw new IllegalArgumentException("不支持的备份版本");
        }
        Map<String, Object> prefs = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        Object typesObj = root.get("types");
        if (!(typesObj instanceof Map)) throw new IllegalArgumentException("types 缺失");
        for (Map.Entry<?, ?> e : ((Map<?, ?>) typesObj).entrySet()) {
            Object tv = e.getValue();
            if (tv == null) continue;
            String t = String.valueOf(tv);
            if (!"b".equals(t) && !"i".equals(t) && !"l".equals(t) && !"f".equals(t) && !"s".equals(t)) {
                throw new IllegalArgumentException("prefs 类型无效");
            }
            types.put(String.valueOf(e.getKey()), t);
        }
        Object prefsObj = root.get("prefs");
        if (!(prefsObj instanceof Map)) throw new IllegalArgumentException("prefs 格式错误");
        for (Map.Entry<?, ?> e : ((Map<?, ?>) prefsObj).entrySet()) {
            String key = String.valueOf(e.getKey());
            if (!exportableKey(key)) continue; // never restore secret/address keys
            String type = types.get(key);
            if (type == null) throw new IllegalArgumentException("prefs 类型缺失");
            Object v = e.getValue();
            if ("b".equals(type)) {
                if (!(v instanceof Boolean)) throw new IllegalArgumentException("prefs 布尔类型不匹配");
                prefs.put(key, v);
            } else if ("s".equals(type)) {
                if (!(v instanceof String)) throw new IllegalArgumentException("prefs 字符串类型不匹配");
                prefs.put(key, sanitizeString((String) v));
            } else {
                if (!(v instanceof Number)) throw new IllegalArgumentException("prefs 数值类型不匹配");
                prefs.put(key, v);
            }
        }
        List<String> profiles = new ArrayList<>();
        Object profObj = root.get("profiles");
        if (profObj instanceof List) {
            for (Object o : (List<?>) profObj) {
                if (o != null) profiles.add(String.valueOf(o));
            }
        }
        List<Map<String, Object>> history = new ArrayList<>();
        Object histObj = root.get("batteryHistory");
        if (histObj instanceof List) {
            for (Object o : (List<?>) histObj) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                Map<String, Object> row = new LinkedHashMap<>();
                for (String k : new String[]{"t", "bt", "l", "r", "s", "c"}) {
                    Object v = m.get(k);
                    if (v instanceof Number) row.put(k, v);
                }
                if (row.containsKey("t")) history.add(row);
            }
        }
        return new Parsed(prefs, types, profiles, history);
    }

    /** JSON array suitable for writing back to SharedPreferences KEY_HISTORY (addresses removed). */
    public static String historyJson(List<Map<String, Object>> history) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        if (history != null) {
            for (Map<String, Object> row : history) {
                if (row == null) continue;
                if (!first) sb.append(',');
                first = false;
                writeJson(sb, row);
            }
        }
        return sb.append(']').toString();
    }

    /** Merge two sanitized history lists by timestamp (newest kept, bounded to 500). */
    public static List<Map<String, Object>> mergeHistory(List<Map<String, Object>> a,
                                                         List<Map<String, Object>> b) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<Long, Map<String, Object>> byT = new LinkedHashMap<>();
        for (List<Map<String, Object>> src : Arrays2.of(a, b)) {
            if (src == null) continue;
            for (Map<String, Object> row : src) {
                if (row == null) continue;
                Object t = row.get("t");
                if (!(t instanceof Number)) continue;
                byT.put(((Number) t).longValue(), row);
            }
        }
        List<Long> keys = new ArrayList<>(byT.keySet());
        Collections.sort(keys);
        if (keys.size() > 500) keys = keys.subList(keys.size() - 500, keys.size());
        for (Long k : keys) out.add(byT.get(k));
        return out;
    }

    private static final class Arrays2 {
        @SafeVarargs
        static <T> List<T> of(T... values) {
            List<T> out = new ArrayList<>();
            Collections.addAll(out, values);
            return out;
        }
    }

    private static List<String> profileNames(Object devicesRaw) {
        List<String> out = new ArrayList<>();
        try {
            String s = String.valueOf(devicesRaw);
            Object root = MiniJson.parse(s);
            if (!(root instanceof Map)) return out;
            for (Object v : ((Map<?, ?>) root).values()) {
                if (!(v instanceof Map)) continue;
                Object name = ((Map<?, ?>) v).get("name");
                if (name != null && !String.valueOf(name).trim().isEmpty()) {
                    out.add(sanitizeString(String.valueOf(name).trim()));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static List<Map<String, Object>> sanitizedHistory(Object historyRaw) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            Object root = MiniJson.parse(String.valueOf(historyRaw));
            if (!(root instanceof List)) return out;
            for (Object item : (List<?>) root) {
                if (!(item instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) item;
                Map<String, Object> row = new LinkedHashMap<>();
                for (String k : new String[]{"t", "bt", "l", "r", "s", "c"}) {
                    Object v = m.get(k);
                    if (v instanceof Number) row.put(k, v);
                }
                if (row.containsKey("t")) out.add(row);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String sanitizeString(String s) {
        if (s == null) return "";
        String out = MAC.matcher(s).replaceAll("[已脱敏]");
        if (out.toLowerCase(Locale.ROOT).contains("irk") || out.toLowerCase(Locale.ROOT).contains("enc_key")) {
            out = out.replaceAll("(?i)irk|enc_key", "[已移除]");
        }
        return out;
    }

    private static void writeJson(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Boolean) {
            sb.append(v.toString());
        } else if (v instanceof Number) {
            sb.append(v.toString());
        } else if (v instanceof String) {
            sb.append('"').append(escape((String) v)).append('"');
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escape(String.valueOf(e.getKey()))).append("\":");
                writeJson(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                if (!first) sb.append(',');
                first = false;
                writeJson(sb, o);
            }
            sb.append(']');
        } else {
            sb.append('"').append(escape(String.valueOf(v))).append('"');
        }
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
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(' ');
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}
