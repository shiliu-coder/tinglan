package com.podbridge.app.core;

/** Static catalogue of AirPods models and the features each generation supports. */
public final class Models {
    private Models() {
    }

    public static final String CAP_LISTENING_MODE = "listeningMode";
    public static final String CAP_CONVERSATION_AWARENESS = "conversationAwareness";
    public static final String CAP_STEM_CONFIG = "stemConfig";
    public static final String CAP_HEAD_GESTURES = "headGestures";
    public static final String CAP_LOUD_SOUND_REDUCTION = "loudSoundReduction";
    public static final String CAP_HEARING_PROTECTION = "hearingProtection";
    public static final String CAP_SLEEP_DETECTION = "sleepDetection";
    public static final String CAP_HEARING_AID = "hearingAid";
    public static final String CAP_ADAPTIVE_AUDIO = "adaptiveAudio";
    public static final String CAP_PERSONALIZED_VOLUME = "adaptiveVolume";
    public static final String CAP_SWIPE_FOR_VOLUME = "swipeForVolume";
    public static final String CAP_HEART_RATE = "heartRate";

    private static final String[] PRO_2_CAPS = {
            CAP_LISTENING_MODE, CAP_CONVERSATION_AWARENESS, CAP_STEM_CONFIG, CAP_HEAD_GESTURES,
            CAP_LOUD_SOUND_REDUCTION, CAP_SLEEP_DETECTION, CAP_HEARING_AID, CAP_ADAPTIVE_AUDIO,
            CAP_PERSONALIZED_VOLUME, CAP_SWIPE_FOR_VOLUME,
    };
    private static final String[] PRO_3_CAPS = {
            CAP_LISTENING_MODE, CAP_CONVERSATION_AWARENESS, CAP_STEM_CONFIG, CAP_HEAD_GESTURES,
            CAP_LOUD_SOUND_REDUCTION, CAP_HEARING_PROTECTION, CAP_SLEEP_DETECTION, CAP_HEARING_AID,
            CAP_ADAPTIVE_AUDIO, CAP_PERSONALIZED_VOLUME, CAP_SWIPE_FOR_VOLUME, CAP_HEART_RATE,
    };
    private static final String[] AIRPODS_4_ANC_CAPS = {
            CAP_LISTENING_MODE, CAP_CONVERSATION_AWARENESS, CAP_STEM_CONFIG, CAP_HEAD_GESTURES,
            CAP_ADAPTIVE_AUDIO, CAP_SLEEP_DETECTION, CAP_PERSONALIZED_VOLUME,
    };
    private static final String[] AIRPODS_5_CAPS = {
            CAP_LISTENING_MODE, CAP_CONVERSATION_AWARENESS, CAP_STEM_CONFIG, CAP_HEAD_GESTURES,
            CAP_SLEEP_DETECTION, CAP_ADAPTIVE_AUDIO, CAP_PERSONALIZED_VOLUME,
    };
    private static final String[] AIRPODS_5_WCC_CAPS = {
            CAP_LISTENING_MODE, CAP_CONVERSATION_AWARENESS, CAP_STEM_CONFIG, CAP_HEAD_GESTURES,
            CAP_ADAPTIVE_AUDIO, CAP_SLEEP_DETECTION, CAP_PERSONALIZED_VOLUME, CAP_SWIPE_FOR_VOLUME,
    };

    public static final class Model {
        public final String kind;
        public final String name;
        public final String shortName;
        public final String[] modelNumbers;
        public final int bleModelId; // -1 when unknown
        public final String[] capabilities;

        Model(String kind, String name, String shortName, String[] modelNumbers, int bleModelId, String[] capabilities) {
            this.kind = kind;
            this.name = name;
            this.shortName = shortName;
            this.modelNumbers = modelNumbers;
            this.bleModelId = bleModelId;
            this.capabilities = capabilities;
        }

        public boolean has(String capability) {
            for (String c : capabilities) if (c.equals(capability)) return true;
            return false;
        }
    }

    public static final Model[] ALL = {
            new Model("airpods1", "AirPods (1st generation)", "AirPods", new String[]{"A1523", "A1722"}, 0x0220, new String[]{}),
            new Model("airpods2", "AirPods (2nd generation)", "AirPods", new String[]{"A2032", "A2031"}, 0x0F20, new String[]{}),
            new Model("airpods3", "AirPods (3rd generation)", "AirPods", new String[]{"A2565", "A2564"}, 0x1320, new String[]{CAP_HEAD_GESTURES}),
            new Model("airpods4", "AirPods (4th generation)", "AirPods", new String[]{"A3053", "A3050", "A3054"}, 0x1920,
                    new String[]{CAP_HEAD_GESTURES, CAP_SLEEP_DETECTION, CAP_PERSONALIZED_VOLUME}),
            new Model("airpods4anc", "AirPods (4th generation) with Active Noise Cancellation", "AirPods 4",
                    new String[]{"A3056", "A3055", "A3057"}, 0x1B20, AIRPODS_4_ANC_CAPS),
            new Model("airpods5", "AirPods (5th generation)", "AirPods 5", new String[]{"A3531", "A3532", "A3533"}, -1, AIRPODS_5_CAPS),
            new Model("airpods5wcc", "AirPods (5th generation) with Wireless Charging Case", "AirPods 5",
                    new String[]{"A3439", "A3440", "A3441"}, -1, AIRPODS_5_WCC_CAPS),
            new Model("airpodspro1", "AirPods Pro (1st generation)", "AirPods Pro", new String[]{"A2084", "A2083"}, 0x0E20,
                    new String[]{CAP_LISTENING_MODE}),
            new Model("airpodspro2", "AirPods Pro (2nd generation) with MagSafe Charging Case (Lightning)", "AirPods Pro",
                    new String[]{"A2931", "A2699", "A2698"}, 0x1420, PRO_2_CAPS),
            new Model("airpodspro2usbc", "AirPods Pro (2nd generation) with MagSafe Charging Case (USB-C)", "AirPods Pro",
                    new String[]{"A3047", "A3048", "A3049"}, 0x2420, PRO_2_CAPS),
            new Model("airpodspro3", "AirPods Pro (3rd generation)", "AirPods Pro", new String[]{"A3063", "A3064", "A3065"}, -1, PRO_3_CAPS),
            new Model("airpodsmax", "AirPods Max", "AirPods Max", new String[]{"A2096"}, 0x0A20,
                    new String[]{CAP_LISTENING_MODE, CAP_HEAD_GESTURES}),
            new Model("airpodsmaxusbc", "AirPods Max (USB-C)", "AirPods Max", new String[]{"A3185"}, 0x1F20,
                    new String[]{CAP_LISTENING_MODE, CAP_HEAD_GESTURES}),
    };

    public static Model byModelNumber(String modelNumber) {
        if (modelNumber == null) return null;
        String wanted = modelNumber.trim();
        if (wanted.isEmpty()) return null;
        for (Model m : ALL) {
            for (String n : m.modelNumbers) {
                if (n.equalsIgnoreCase(wanted)) return m;
            }
        }
        return null;
    }

    public static Model byBleModelId(int id) {
        for (Model m : ALL) {
            if (m.bleModelId == id) return m;
        }
        return null;
    }
}
