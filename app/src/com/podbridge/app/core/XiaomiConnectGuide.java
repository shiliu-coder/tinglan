package com.podbridge.app.core;

/**
 * Maps a failed Xiaomi / Redmi / POCO connection attempt (link trace + error text,
 * both produced by {@code XiaomiClient}) to one short, actionable Chinese hint.
 *
 * <p>The hints target the failure causes actually reported by users without any
 * protocol change: earbuds not paired, earbuds asleep / out of pairing range,
 * earbuds held by another phone, or a non-Xiaomi target. Pure logic, no Android
 * dependencies, unit-tested in CoreTests.</p>
 */
public final class XiaomiConnectGuide {
    private XiaomiConnectGuide() {
    }

    /**
     * @param trace link trace text from {@code XiaomiClient.traceText()} (may be empty)
     * @param error user-facing failure reason (may be null)
     * @return a short hint sentence, or "" when no rule matches
     */
    public static String suggest(String trace, String error) {
        String t = trace == null ? "" : trace;
        String e = error == null ? "" : error;
        if (t.isEmpty() && e.isEmpty()) return "";

        // 1) Not paired at all — pairing is a prerequisite for the RCSP channel.
        if (t.contains("bond=未配对")) {
            return "耳机尚未与手机配对：请先在系统蓝牙设置中搜索并配对耳机，再回到听澜连接。";
        }
        if (t.contains("bond=配对中")) {
            return "耳机正在配对中：请等待系统蓝牙配对完成后重试。";
        }

        // 2) All transports failed — usually sleeping buds, out of range, or not
        //    in discoverable/pairing state. Skipped when the trace shows any
        //    transport actually connected (then the failure happened later).
        if ((e.contains("无法建立小米/Redmi 控制通道") || allTransportsFailed(t)) && !anyTransportSucceeded(t)) {
            return "所有控制通道均未连通：请把耳机放回充电盒、合盖再打开，取出后靠近手机重试；"
                    + "仍失败可在系统蓝牙中「忽略此设备」后重新配对。";
        }

        // 3) Transport connected but the RCSP session never came up — the buds are
        //    most often held by another phone (dual-link models refuse a second host).
        if (e.contains("RCSP 会话建立失败")) {
            return "通道已连上但耳机未响应：请确认耳机没有被另一台手机占用（关闭那台手机的蓝牙或把耳机放回盒中重置），再重试。";
        }

        // 4) Timeout-flavoured failure — buds likely asleep.
        if (e.contains("超时") || e.toLowerCase().contains("timeout")) {
            return "连接超时：请确认耳机已取出并处于开机状态（开盖/入耳即唤醒），再重试。";
        }
        return "";
    }

    /** True when the trace shows every RFCOMM and GATT attempt failed. */
    private static boolean allTransportsFailed(String trace) {
        return trace.contains("gatt-af00=失败") && !anyTransportSucceeded(trace);
    }

    /** True when any transport attempt in the trace succeeded. */
    private static boolean anyTransportSucceeded(String trace) {
        return trace.contains("rfcomm-fd2d=成功")
                || trace.contains("rfcomm-xiaoai=成功")
                || trace.contains("rfcomm-spp=成功")
                || trace.contains("rfcomm-insecure=成功")
                || trace.contains("rfcomm-ch1=成功")
                || trace.contains("gatt-af00=成功")
                || trace.contains("gatt-retry=成功");
    }
}