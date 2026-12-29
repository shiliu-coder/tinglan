package com.podbridge.app.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Builds a short, sanitized "device checkup card" that a user can paste into an issue or
 * PR. It never includes a Bluetooth address, serial number, IRK/ENC key or raw token.
 */
public final class CheckupCard {
    private CheckupCard() {
    }

    public static final int MAX_LENGTH = 400;
    public static final String BOUNDARY = "系统宣称支持 ≠ L2CAP/降噪可用；判定为启发式，可手动覆盖。";
    private static final Pattern MAC = Pattern.compile("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}");
    private static final Pattern SECRET = Pattern.compile("(?i)\\b(irk|enc|enc_key|token)\\b");

    /**
     * Build the card text. Unknown/blank values collapse to safe placeholders; the output is
     * always at most {@link #MAX_LENGTH} characters and ends with the fixed boundary line.
     */
    public static String build(String manufacturer, String model, String release, int api,
                               String incremental, String appVersion, long timeMs,
                               String earphone, String channel, int ringOk, int ringTotal,
                               String readback, String readiness) {
        String date;
        try {
            date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(Math.max(0L, timeMs)));
        } catch (Throwable t) {
            date = "unknown";
        }
        int total = Math.max(0, Math.min(3, ringTotal));
        int ok = Math.max(0, Math.min(total, ringOk));
        String ring = total <= 0 ? "0/3" : (ok + "/" + total);
        StringBuilder full = new StringBuilder();
        full.append("型号：").append(safe(model, 24, "未知"))
                .append("｜厂商：").append(safe(manufacturer, 20, "未知")).append('\n');
        full.append("Android ").append(safe(release, 10, "?"))
                .append(" (API ").append(api > 0 ? String.valueOf(api) : "?").append(")")
                .append("｜构建号 ").append(safe(incremental, 20, "未知")).append('\n');
        full.append("听澜 ").append(safe(appVersion, 12, "?"))
                .append("｜").append(date).append('\n');
        full.append("耳机：").append(safe(earphone, 28, "未连接"))
                .append("｜通道：").append(safe(channel, 28, "未知")).append('\n');
        full.append("连通：").append(ring)
                .append("（最近 3 次）｜读回：").append(safe(readback, 24, "未确认")).append('\n');
        full.append("就绪：").append(safe(readiness, 40, "未知")).append('\n');
        full.append("边界：").append(BOUNDARY);
        String out = clean(full.toString());
        if (out.length() <= MAX_LENGTH) return out;
        // Preserve the boundary sentence when trimming verbose runtime strings.
        int keep = Math.max(0, MAX_LENGTH - BOUNDARY.length() - 5);
        String head = out.substring(0, Math.max(0, keep));
        int nl = head.lastIndexOf('\n');
        if (nl > 40) head = head.substring(0, nl);
        return clean(head + "\n边界：" + BOUNDARY);
    }

    private static String safe(String raw, int max, String fallback) {
        if (raw == null) return fallback;
        String s = clean(raw.trim());
        if (s.isEmpty()) return fallback;
        if (s.length() > max) s = s.substring(0, Math.max(1, max - 1)) + "…";
        return s;
    }

    private static String clean(String s) {
        if (s == null) return "";
        String out = MAC.matcher(s).replaceAll("[已脱敏]");
        out = SECRET.matcher(out).replaceAll("[已移除]");
        return out.replace('\r', ' ');
    }

    /** True when the text is safe to share (used by tests and the preview button). */
    public static boolean isSanitized(String card) {
        if (card == null) return false;
        if (card.length() > MAX_LENGTH) return false;
        if (MAC.matcher(card).find()) return false;
        return !SECRET.matcher(card).find();
    }
}
