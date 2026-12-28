package com.podbridge.app.core;

/** Control command identifiers, value encodings and enum vocabularies. */
public final class Controls {
    private Controls() {
    }

    // ---- control identifiers (first byte of a Control message) -------------
    public static final int MIC_MODE = 0x01;
    public static final int BUTTON_SEND_MODE = 0x05;
    public static final int OWNS_CONNECTION = 0x06;
    public static final int EAR_DETECTION = 0x0A;
    public static final int LISTENING_MODE = 0x0D;
    public static final int VOICE_TRIGGER = 0x12;
    public static final int SINGLE_CLICK_MODE = 0x14;
    public static final int DOUBLE_CLICK_MODE = 0x15;
    public static final int CLICK_HOLD_MODE = 0x16;
    public static final int DOUBLE_CLICK_INTERVAL = 0x17;
    public static final int CLICK_HOLD_INTERVAL = 0x18;
    public static final int LISTENING_MODE_CONFIGS = 0x1A;
    public static final int ONE_BUD_ANC_MODE = 0x1B;
    public static final int CROWN_ROTATION_DIRECTION = 0x1C;
    public static final int AUTO_ANSWER_MODE = 0x1E;
    public static final int CHIME_VOLUME = 0x1F;
    public static final int AUTOMATIC_CONNECTION = 0x20;
    public static final int VOLUME_SWIPE_INTERVAL = 0x23;
    public static final int CALL_MANAGEMENT_CONFIG = 0x24;
    public static final int VOLUME_SWIPE_MODE = 0x25;
    public static final int ADAPTIVE_VOLUME_CONFIG = 0x26;
    public static final int SOFTWARE_MUTE_CONFIG = 0x27;
    public static final int CONVERSATION_DETECT_CONFIG = 0x28;
    public static final int SSL = 0x29;
    public static final int HEARING_AID = 0x2C;
    public static final int AUTO_ANC_STRENGTH = 0x2E;
    public static final int HPS_GAIN_SWIPE = 0x2F;
    public static final int HRM_STATE = 0x30;
    public static final int IN_CASE_TONE_CONFIG = 0x31;
    public static final int SIRI_MULTITONE_CONFIG = 0x32;
    public static final int HEARING_ASSIST_CONFIG = 0x33;
    public static final int ALLOW_OFF_OPTION = 0x34;
    public static final int SLEEP_DETECTION_CONFIG = 0x35;
    public static final int ALLOW_AUTO_CONNECT = 0x36;
    public static final int PPE_TOGGLE_CONFIG = 0x37;
    public static final int PPE_CAP_LEVEL_CONFIG = 0x38;
    public static final int STEM_CONFIG = 0x39;
    public static final int TEMPORARY_PAIRING_CONFIG = 0x3A;
    public static final int DYNAMIC_END_OF_CHARGE = 0x3B;
    public static final int SYSTEM_SIRI_MESSAGE_CONFIG = 0x3C;
    public static final int HEARING_AID_GENERIC_CONFIG = 0x3D;
    public static final int UPLINK_EQ_BUD_CONFIG = 0x3E;
    public static final int UPLINK_EQ_SOURCE_CONFIG = 0x3F;
    public static final int IN_CASE_TONE_VOLUME = 0x40;
    public static final int DISABLE_BUTTON_INPUT = 0x41;

    public static String name(int id) {
        switch (id) {
            case MIC_MODE: return "micMode";
            case BUTTON_SEND_MODE: return "buttonSendMode";
            case OWNS_CONNECTION: return "ownsConnection";
            case EAR_DETECTION: return "earDetection";
            case LISTENING_MODE: return "listeningMode";
            case VOICE_TRIGGER: return "voiceTrigger";
            case SINGLE_CLICK_MODE: return "singleClickMode";
            case DOUBLE_CLICK_MODE: return "doubleClickMode";
            case CLICK_HOLD_MODE: return "clickHoldMode";
            case DOUBLE_CLICK_INTERVAL: return "doubleClickInterval";
            case CLICK_HOLD_INTERVAL: return "clickHoldInterval";
            case LISTENING_MODE_CONFIGS: return "listeningModeConfigs";
            case ONE_BUD_ANC_MODE: return "oneBudAncMode";
            case CROWN_ROTATION_DIRECTION: return "crownRotationDirection";
            case AUTO_ANSWER_MODE: return "autoAnswerMode";
            case CHIME_VOLUME: return "chimeVolume";
            case AUTOMATIC_CONNECTION: return "automaticConnection";
            case VOLUME_SWIPE_INTERVAL: return "volumeSwipeInterval";
            case CALL_MANAGEMENT_CONFIG: return "callManagementConfig";
            case VOLUME_SWIPE_MODE: return "volumeSwipeMode";
            case ADAPTIVE_VOLUME_CONFIG: return "adaptiveVolumeConfig";
            case SOFTWARE_MUTE_CONFIG: return "softwareMuteConfig";
            case CONVERSATION_DETECT_CONFIG: return "conversationDetectConfig";
            case SSL: return "ssl";
            case HEARING_AID: return "hearingAid";
            case AUTO_ANC_STRENGTH: return "autoAncStrength";
            case HPS_GAIN_SWIPE: return "hpsGainSwipe";
            case HRM_STATE: return "hrmState";
            case IN_CASE_TONE_CONFIG: return "inCaseToneConfig";
            case SIRI_MULTITONE_CONFIG: return "siriMultitoneConfig";
            case HEARING_ASSIST_CONFIG: return "hearingAssistConfig";
            case ALLOW_OFF_OPTION: return "allowOffOption";
            case SLEEP_DETECTION_CONFIG: return "sleepDetectionConfig";
            case ALLOW_AUTO_CONNECT: return "allowAutoConnect";
            case PPE_TOGGLE_CONFIG: return "ppeToggleConfig";
            case PPE_CAP_LEVEL_CONFIG: return "ppeCapLevelConfig";
            case STEM_CONFIG: return "stemConfig";
            case TEMPORARY_PAIRING_CONFIG: return "temporaryPairingConfig";
            case DYNAMIC_END_OF_CHARGE: return "dynamicEndOfCharge";
            case SYSTEM_SIRI_MESSAGE_CONFIG: return "systemSiriMessageConfig";
            case HEARING_AID_GENERIC_CONFIG: return "hearingAidGenericConfig";
            case UPLINK_EQ_BUD_CONFIG: return "uplinkEqBudConfig";
            case UPLINK_EQ_SOURCE_CONFIG: return "uplinkEqSourceConfig";
            case IN_CASE_TONE_VOLUME: return "inCaseToneVolume";
            case DISABLE_BUTTON_INPUT: return "disableButtonInput";
            default: return null;
        }
    }

    /** On/off convention: 0x01 = on, 0x02 = off (0x00 or anything else = unknown). */
    public static byte toggleValue(boolean on) {
        return (byte) (on ? 0x01 : 0x02);
    }

    public static Boolean parseToggle(byte[] raw) {
        if (raw == null || raw.length == 0) return null;
        int v = raw[0] & 0xFF;
        if (v == 1) return Boolean.TRUE;
        if (v == 2) return Boolean.FALSE;
        return null;
    }

    /** A five-byte control command: identifier + four value bytes. */
    public static final class Command {
        public final int id;
        public final byte[] raw;

        public Command(int id, int... value) {
            this.id = id & 0xFF;
            this.raw = new byte[4];
            for (int i = 0; i < 4 && i < value.length; i++) this.raw[i] = (byte) value[i];
        }

        public Command(int id, byte[] raw) {
            this.id = id & 0xFF;
            this.raw = new byte[4];
            System.arraycopy(raw, 0, this.raw, 0, Math.min(4, raw.length));
        }

        public int first() {
            return raw[0] & 0xFF;
        }

        public byte[] encode() {
            byte[] out = new byte[5];
            out[0] = (byte) id;
            System.arraycopy(raw, 0, out, 1, 4);
            return out;
        }

        /** Raw value without trailing zero padding; all-zero stays {0}. */
        public byte[] value() {
            int end = 4;
            while (end > 1 && raw[end - 1] == 0) end--;
            byte[] out = new byte[end];
            System.arraycopy(raw, 0, out, 0, end);
            return out;
        }
    }

    // ---- enums -------------------------------------------------------------

    public enum ListeningMode {
        OFF(1, "off", "关闭"),
        NOISE_CANCELLATION(2, "anc", "降噪"),
        TRANSPARENCY(3, "transparency", "通透"),
        ADAPTIVE(4, "adaptive", "自适应");

        public final int value;
        public final String key;
        public final String label;

        ListeningMode(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static ListeningMode fromByte(int v) {
            for (ListeningMode m : values()) if (m.value == v) return m;
            return null;
        }

        public static ListeningMode fromKey(String key) {
            for (ListeningMode m : values()) if (m.key.equals(key)) return m;
            return null;
        }
    }

    public static final int LISTENING_MODE_ALL = 0x0F;

    /** Next enabled listening-mode byte for the long-press cycle (bitmask: off/ANC/transparency/adaptive). */
    public static int nextListeningMode(int currentByte, int mask) {
        int active = mask & LISTENING_MODE_ALL;
        int cur = ListeningMode.fromByte(currentByte) != null ? currentByte : 1;
        int[] order = {1, 2, 3, 4};
        int start = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == cur) start = i;
        for (int step = 1; step <= order.length; step++) {
            int cand = order[(start + step) % order.length];
            if (active == 0 || (active & (1 << (cand - 1))) != 0) return cand;
        }
        return 1;
    }

    public enum ButtonAction {
        ASSISTANT(1, "assistant", "Siri"),
        PLAY_PAUSE(2, "playPause", "播放/暂停"),
        NEXT(3, "next", "下一首"),
        PREVIOUS(4, "previous", "上一首"),
        NOISE_CONTROL(5, "noiseControl", "降噪切换"),
        VOLUME_UP(6, "volumeUp", "音量+"),
        VOLUME_DOWN(7, "volumeDown", "音量-"),
        OFF(0x7F, "off", "关闭");

        public final int value;
        public final String key;
        public final String label;

        ButtonAction(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static ButtonAction fromByte(int v) {
            for (ButtonAction a : values()) if (a.value == v) return a;
            return null;
        }

        public static ButtonAction fromKey(String key) {
            for (ButtonAction a : values()) if (a.key.equals(key)) return a;
            return null;
        }
    }

    /** Order shown in the UI for single/double press choices. */
    public static final ButtonAction[] BUTTON_CHOICES = {
            ButtonAction.PLAY_PAUSE, ButtonAction.NEXT, ButtonAction.PREVIOUS,
            ButtonAction.NOISE_CONTROL, ButtonAction.ASSISTANT, ButtonAction.OFF
    };

    public enum PressHold {
        NOISE_CONTROL(1, "noiseControl", "降噪切换"),
        ASSISTANT(5, "assistant", "Siri");

        public final int value;
        public final String key;
        public final String label;

        PressHold(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static PressHold fromByte(int v) {
            for (PressHold p : values()) if (p.value == v) return p;
            return null;
        }

        public static PressHold fromKey(String key) {
            for (PressHold p : values()) if (p.key.equals(key)) return p;
            return null;
        }
    }

    public enum MicMode {
        AUTOMATIC(0, "auto", "自动"),
        ALWAYS_RIGHT(1, "right", "右耳"),
        ALWAYS_LEFT(2, "left", "左耳");

        public final int value;
        public final String key;
        public final String label;

        MicMode(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static MicMode fromByte(int v) {
            for (MicMode m : values()) if (m.value == v) return m;
            return null;
        }

        public static MicMode fromKey(String key) {
            for (MicMode m : values()) if (m.key.equals(key)) return m;
            return null;
        }
    }

    public enum PressSpeed {
        DEFAULT(0, "default", "默认"),
        SLOWER(1, "slower", "更慢"),
        SLOWEST(2, "slowest", "最慢");

        public final int value;
        public final String key;
        public final String label;

        PressSpeed(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static PressSpeed fromByte(int v) {
            for (PressSpeed s : values()) if (s.value == v) return s;
            return null;
        }

        public static PressSpeed fromKey(String key) {
            for (PressSpeed s : values()) if (s.key.equals(key)) return s;
            return null;
        }
    }

    public enum SwipeSpeed {
        DEFAULT(0, "default", "默认"),
        LONGER(1, "longer", "更长"),
        LONGEST(2, "longest", "最长");

        public final int value;
        public final String key;
        public final String label;

        SwipeSpeed(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static SwipeSpeed fromByte(int v) {
            for (SwipeSpeed s : values()) if (s.value == v) return s;
            return null;
        }

        public static SwipeSpeed fromKey(String key) {
            for (SwipeSpeed s : values()) if (s.key.equals(key)) return s;
            return null;
        }
    }

    public enum CrownDirection {
        FRONT_TO_BACK(1, "frontToBack", "前→后"),
        BACK_TO_FRONT(2, "backToFront", "后→前");

        public final int value;
        public final String key;
        public final String label;

        CrownDirection(int value, String key, String label) {
            this.value = value;
            this.key = key;
            this.label = label;
        }

        public static CrownDirection fromByte(int v) {
            for (CrownDirection d : values()) if (d.value == v) return d;
            return null;
        }

        public static CrownDirection fromKey(String key) {
            for (CrownDirection d : values()) if (d.key.equals(key)) return d;
            return null;
        }
    }
}
