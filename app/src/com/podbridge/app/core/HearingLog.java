package com.podbridge.app.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Local-only hearing screening history (max 10 records). Records contain a timestamp,
 * a display device name and two 8-band audiograms (250..8000 Hz, dB HL). No medical
 * judgement is stored or derived here.
 */
public final class HearingLog {
    private HearingLog() {
    }

    public static final int MAX_RECORDS = 10;
    public static final int BANDS = 8;
    public static final int[] FREQS = {250, 500, 1000, 2000, 3000, 4000, 6000, 8000};

    public static final class Record {
        public final long at;
        public final String device;
        /** [0] = left, [1] = right; both length 8, values clamped to 0..120. */
        public final int[][] bands;

        public Record(long at, String device, int[][] bands) {
            this.at = Math.max(0L, at);
            this.device = device == null ? "" : device;
            this.bands = normalize(bands);
        }
    }

    private static int[][] normalize(int[][] in) {
        int[][] out = new int[2][BANDS];
        for (int ear = 0; ear < 2; ear++) {
            for (int b = 0; b < BANDS; b++) {
                int v = in != null && ear < in.length && in[ear] != null && b < in[ear].length
                        ? in[ear][b] : 0;
                out[ear][b] = Math.max(0, Math.min(120, v));
            }
        }
        return out;
    }

    /** Append a record and keep only the newest 10 (oldest evicted first). */
    public static List<Record> add(List<Record> existing, Record rec) {
        List<Record> out = new ArrayList<>();
        if (existing != null) out.addAll(existing);
        if (rec != null) out.add(rec);
        while (out.size() > MAX_RECORDS) out.remove(0);
        return out;
    }

    public static String encode(List<Record> records) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"records\":[");
        boolean first = true;
        if (records != null) {
            for (Record r : records) {
                if (r == null) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"at\":").append(r.at)
                        .append(",\"device\":\"").append(escape(r.device)).append("\",\"left\":[");
                for (int i = 0; i < BANDS; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(r.bands[0][i]);
                }
                sb.append("],\"right\":[");
                for (int i = 0; i < BANDS; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(r.bands[1][i]);
                }
                sb.append("]}");
            }
        }
        return sb.append("]}").toString();
    }

    public static List<Record> decode(String json) {
        if (json == null || json.trim().isEmpty()) return new ArrayList<>();
        Object root = MiniJson.parse(json);
        if (!(root instanceof Map)) throw new IllegalArgumentException("hearing root not object");
        Object recordsObj = ((Map<?, ?>) root).get("records");
        if (!(recordsObj instanceof List)) throw new IllegalArgumentException("records missing");
        List<Record> out = new ArrayList<>();
        for (Object item : (List<?>) recordsObj) {
            if (!(item instanceof Map)) throw new IllegalArgumentException("record not object");
            Map<?, ?> m = (Map<?, ?>) item;
            long at = asLong(m.get("at"), 0L);
            String device = m.get("device") == null ? "" : String.valueOf(m.get("device"));
            int[][] bands = new int[2][BANDS];
            readBands(m.get("left"), bands[0]);
            readBands(m.get("right"), bands[1]);
            out.add(new Record(at, device, bands));
        }
        while (out.size() > MAX_RECORDS) out.remove(0);
        return out;
    }

    /** Copy of the list with one record removed; invalid indices return an unchanged copy. */
    public static List<Record> removeAt(List<Record> records, int index) {
        List<Record> out = new ArrayList<>();
        if (records == null) return out;
        for (int i = 0; i < records.size(); i++) {
            if (i != index) out.add(records.get(i));
        }
        return out;
    }

    /** Signed change (current - previous) for UI neutral comparison; null when lengths invalid. */
    public static int[][] delta(int[][] previous, int[][] current) {
        if (previous == null || current == null || previous.length < 2 || current.length < 2) return null;
        int[][] d = new int[2][BANDS];
        for (int ear = 0; ear < 2; ear++) {
            for (int b = 0; b < BANDS; b++) {
                int p = ear < previous.length && b < previous[ear].length ? previous[ear][b] : 0;
                int c = ear < current.length && b < current[ear].length ? current[ear][b] : 0;
                d[ear][b] = c - p;
            }
        }
        return d;
    }

    /** CSV header + two rows per record (left/right). */
    public static String csv(List<Record> records) {
        StringBuilder sb = new StringBuilder();
        sb.append("date,device,ear");
        for (int f : FREQS) sb.append(',').append(f);
        sb.append('\n');
        if (records != null) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
            for (Record r : records) {
                if (r == null) continue;
                String date = fmt.format(new Date(r.at));
                String dev = csvEscape(r.device);
                for (int ear = 0; ear < 2; ear++) {
                    sb.append(date).append(',').append(dev).append(',')
                            .append(ear == 0 ? "left" : "right");
                    for (int b = 0; b < BANDS; b++) sb.append(',').append(r.bands[ear][b]);
                    sb.append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static void readBands(Object obj, int[] out) {
        if (!(obj instanceof List)) return;
        List<?> list = (List<?>) obj;
        for (int i = 0; i < BANDS && i < list.size(); i++) {
            out[i] = Math.max(0, Math.min(120, (int) asLong(list.get(i), 0L)));
        }
    }

    private static long asLong(Object v, long def) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Throwable ignored) {
            }
        }
        return def;
    }

    private static String csvEscape(String s) {
        if (s == null) return "";
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0) return s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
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
