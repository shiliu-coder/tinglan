package com.podbridge.app.core;

/**
 * Allow-list of external automation actions (for Tasker / Termux / system shortcuts).
 *
 * <p>Example: {@code adb shell am broadcast -a com.podbridge.app.action.CONNECT_LAST}.
 * Only the actions listed here are accepted by {@code AutomationReceiver}; anything
 * else is ignored. Pure logic, no Android dependencies; unit-tested in CoreTests.</p>
 */
public final class Automation {
    private Automation() {
    }

    /** Action prefix for all supported automation broadcasts. */
    public static final String PREFIX = "com.podbridge.app.action.";

    /** Connect to the last device paired inside TingLan. */
    public static final String CONNECT_LAST = PREFIX + "CONNECT_LAST";
    /** Disconnect the current earbuds. */
    public static final String DISCONNECT = PREFIX + "DISCONNECT";
    /** Cycle the listening mode (ANC → transparency → off). */
    public static final String CYCLE_LISTENING_MODE = PREFIX + "CYCLE_LISTENING_MODE";

    /** True when the action is on the allow-list. */
    public static boolean isSupported(String action) {
        return CONNECT_LAST.equals(action) || DISCONNECT.equals(action) || CYCLE_LISTENING_MODE.equals(action);
    }

    /** Short Chinese description for diag logs and toasts; "" for unsupported actions. */
    public static String describe(String action) {
        if (CONNECT_LAST.equals(action)) return "连接上次设备";
        if (DISCONNECT.equals(action)) return "断开当前耳机";
        if (CYCLE_LISTENING_MODE.equals(action)) return "切换聆听模式";
        return "";
    }
}