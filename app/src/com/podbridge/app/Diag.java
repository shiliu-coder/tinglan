package com.podbridge.app;

import android.content.Context;

import com.podbridge.app.core.Session;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Builds a shareable diagnostic report without secrets (IRK/ENC keys are never included). */
public final class Diag {
    private Diag() {
    }

    public static void collect(Context ctx, PodRuntime rt, Consumer<String> cb) {
        final StringBuilder sb = new StringBuilder(8192);
        sb.append("=== 听澜 TingLan 诊断报告 ===\n");
        try {
            sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT)
                    .format(new Date())).append('\n');
        } catch (Throwable ignored) {
        }
        try {
            sb.append(rt.diagReport()).append('\n');
        } catch (Throwable t) {
            sb.append("diagReport failed: ").append(t).append('\n');
        }
        sb.append("\n--- 最近事件 ---\n");
        try {
            List<String> events = rt.diagEvents();
            if (events.isEmpty()) sb.append("（无）\n");
            else for (String e : events) sb.append(e).append('\n');
        } catch (Throwable t) {
            sb.append("events failed: ").append(t).append('\n');
        }
        sb.append("\n--- 崩溃记录 ---\n");
        try {
            String crash = PodApp.readCrash(ctx);
            if (crash == null || crash.trim().isEmpty()) {
                sb.append("（无）\n");
            } else {
                String trimmed = crash.trim();
                if (trimmed.length() > 8000) trimmed = trimmed.substring(trimmed.length() - 8000);
                sb.append(trimmed).append('\n');
            }
        } catch (Throwable t) {
            sb.append("crash read failed: ").append(t).append('\n');
        }
        final String prefix = sb.toString();
        try {
            rt.packetLog(300, entries -> {
                StringBuilder all = new StringBuilder(prefix);
                all.append("\n--- 数据包日志（").append(entries == null ? 0 : entries.size()).append(" 条） ---\n");
                if (entries != null) {
                    for (Session.LogEntry e : entries) {
                        all.append(e.outgoing ? "→ " : "← ").append(e.hex).append('\n');
                    }
                }
                try {
                    cb.accept(all.toString());
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable t) {
            cb.accept(prefix + "\npacketLog failed: " + t + "\n");
        }
    }

    /** Masks the middle octets of a Bluetooth address for sharing. */
    public static String maskAddress(String addr) {
        if (addr == null) return "";
        String s = addr.trim();
        if (s.length() < 6) return "***";
        if (s.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) {
            String[] p = s.split(":");
            return p[0] + ":" + p[1] + ":**:**:**:" + p[5];
        }
        return s.length() <= 4 ? "***" : s.substring(0, 2) + "***" + s.substring(s.length() - 2);
    }

    public static String maskSerial(String serial) {
        if (serial == null) return "";
        String s = serial.trim();
        if (s.isEmpty()) return "";
        if (s.length() <= 4) return "***";
        return s.substring(0, 2) + "***" + s.substring(s.length() - 2);
    }
}
