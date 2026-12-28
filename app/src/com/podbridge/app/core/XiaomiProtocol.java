package com.podbridge.app.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Xiaomi / Redmi / POCO earbuds RCSP control protocol (JieLi RCSP variant).
 *
 * Frame: FE DC BA | flags | opcode | length u16be | payload | EF.
 * Flags: bit7 command, bit6 wants answer, low bits app id (1 auth, 4 settings).
 * Command payload = sn | params; response payload = status | sn | data.
 * Protocol facts from the published analysis of the Xiaomi Earbuds app
 * (creeperkafasi/redmi-buds-linux, MIT; Omega-Destroyer/PairFree notes).
 */
public final class XiaomiProtocol {
    private XiaomiProtocol() {
    }

    public static final int APP_AUTH = 1;
    public static final int APP_SETTINGS = 4;

    public static final int OP_GET_TARGET_INFO = 0x02;
    public static final int OP_REBOOT = 0x03;
    public static final int OP_SET_TARGET_INFO = 0x08;
    public static final int OP_GET_RUN_INFO = 0x09;
    public static final int OP_FIND_DEVICE = 0x42;
    public static final int OP_AUTH_CHECK = 0x50;
    public static final int OP_AUTH_RESULT = 0x51;
    public static final int OP_SET_CONFIG = 0xF2;
    public static final int OP_GET_CONFIG = 0xF3;
    public static final int OP_NOTIFY_CONFIG = 0xF4;

    public static final int STATUS_OK = 0;
    public static final int STATUS_FAIL = 1;
    public static final int STATUS_UNKNOWN_CMD = 2;
    public static final int STATUS_BUSY = 3;
    public static final int STATUS_PARAM_ERROR = 7;
    public static final int STATUS_NOT_SUPPORTED = 9;

    public static final int CONFIG_TOUCH_CONTROLS = 2;
    public static final int CONFIG_AUTO_ANSWER = 3;
    public static final int CONFIG_DUAL_CONNECTION = 4;
    public static final int CONFIG_EQ_PRESET = 7;
    public static final int CONFIG_FIND_DEVICE = 9;
    public static final int CONFIG_NOISE_CYCLE = 10;
    public static final int CONFIG_NOISE_STATE = 11;
    public static final int CONFIG_IN_EAR = 12;
    public static final int CONFIG_VIRTUAL_SURROUND = 36;
    public static final int CONFIG_AUTO_ANC = 37;
    public static final int CONFIG_SERIAL = 39;
    public static final int CONFIG_LOW_LATENCY = 47;
    public static final int CONFIG_CUSTOM_EQ = 55;
    public static final int CONFIG_ADAPTIVE_VOLUME = 72;
    public static final int CONFIG_AUTO_ANSWER_DELAY = 13;
    public static final int CONFIG_SPATIAL_AUDIO = 29;
    public static final int CONFIG_ADAPTIVE_SOUND = 41;
    public static final int CONFIG_SWIM_LENGTH = 84;
    public static final int CONFIG_PERSONAL_SPATIAL_READY = 85;
    public static final int CONFIG_PERSONAL_SPATIAL_ON = 87;
    public static final int CONFIG_SCENE_RENDERING = 54;
    public static final int CONFIG_PROMPT_SOUNDS = 58;
    public static final int CONFIG_PERSONALIZED_NOISE = 59;
    public static final int CONFIG_FIT_TEST = 60;
    public static final int CONFIG_FIT_RESULT = 61;
    public static final int CONFIG_FIT_SUPPORT = 62;
    public static final int CONFIG_AUDIBILITY_ADAPTATION = 89;
    public static final int CONFIG_SMART_NOISE = 102;
    public static final int CONFIG_COMMUTING_IMMERSION = 103;
    public static final int CONFIG_SPATIAL_AUDIO_MODE = 104;
    public static final int CONFIG_CASE_SOUND_SETTINGS = 115;
    public static final int CONFIG_CASE_SOUND_WRITE = 116;
    public static final int CONFIG_ASSISTANT_WAKE = 122;
    public static final int CONFIG_ASSISTANT_DIALOGUE = 123;
    public static final int CONFIG_PROMPT_VOLUME = 161;

    /** Config ids fetched on connect/poll: the 0.7 baseline plus the 0.9 extension batch. */
    public static final int[] CORE_CONFIG_IDS = {
            CONFIG_TOUCH_CONTROLS, CONFIG_AUTO_ANSWER, CONFIG_DUAL_CONNECTION, CONFIG_EQ_PRESET,
            CONFIG_NOISE_STATE, CONFIG_IN_EAR, CONFIG_VIRTUAL_SURROUND, CONFIG_AUTO_ANC,
            CONFIG_SERIAL, CONFIG_LOW_LATENCY, CONFIG_ADAPTIVE_VOLUME,
    };
    public static final int[] ALL_CONFIG_IDS = {
            CONFIG_TOUCH_CONTROLS, CONFIG_AUTO_ANSWER, CONFIG_DUAL_CONNECTION, CONFIG_EQ_PRESET,
            CONFIG_NOISE_CYCLE, CONFIG_NOISE_STATE, CONFIG_IN_EAR, CONFIG_AUTO_ANSWER_DELAY,
            CONFIG_SPATIAL_AUDIO, CONFIG_VIRTUAL_SURROUND, CONFIG_AUTO_ANC, CONFIG_SERIAL,
            CONFIG_ADAPTIVE_SOUND, CONFIG_LOW_LATENCY, CONFIG_SCENE_RENDERING, CONFIG_CUSTOM_EQ, CONFIG_PROMPT_SOUNDS,
            CONFIG_PERSONALIZED_NOISE, CONFIG_FIT_RESULT, CONFIG_FIT_SUPPORT, CONFIG_ADAPTIVE_VOLUME,
            CONFIG_SWIM_LENGTH, CONFIG_PERSONAL_SPATIAL_READY, CONFIG_PERSONAL_SPATIAL_ON,
            CONFIG_AUDIBILITY_ADAPTATION, CONFIG_SMART_NOISE, CONFIG_COMMUTING_IMMERSION,
            CONFIG_SPATIAL_AUDIO_MODE, CONFIG_CASE_SOUND_SETTINGS, CONFIG_ASSISTANT_WAKE,
            CONFIG_ASSISTANT_DIALOGUE, CONFIG_PROMPT_VOLUME,
    };

    public static final int TOUCH_SLOT_DOUBLE = 1;
    public static final int TOUCH_SLOT_TRIPLE = 2;
    public static final int TOUCH_SLOT_LONG = 3;
    public static final int TOUCH_SLOT_SINGLE = 4;
    public static final int TOUCH_SLOT_SLIDE = 5;
    public static final int TOUCH_UNCHANGED = 0xFF;
    public static final int[] TOUCH_SLOTS = {TOUCH_SLOT_SINGLE, TOUCH_SLOT_DOUBLE, TOUCH_SLOT_TRIPLE, TOUCH_SLOT_LONG};
    public static final int[] TOUCH_ACTIONS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13};

    public static final int NOISE_OFF = 0;
    public static final int NOISE_ANC = 1;
    public static final int NOISE_TRANSPARENCY = 2;

    public static final int[] COMMON_EQ_PRESETS = {0, 1, 5, 6, 7, 10};

    private static final int MAX_PAYLOAD = 16 * 1024;

    public static String eqPresetName(int id) {
        switch (id) {
            case 0: return "均衡";
            case 1: return "人声增强";
            case 5: return "低音增强";
            case 6: return "高音增强";
            case 7: return "音量增强";
            case 10: return "个性化";
            case 11: return "经典";
            case 12: return "发烧";
            case 13: return "减少低音";
            case 14: return "Harman AudioEFX";
            case 15: return "Harman Master";
            case 16: return "标准";
            case 17: return "户外";
            case 18: return "水下";
            default: return "模式 " + id;
        }
    }

    public static String noiseName(int mode) {
        switch (mode) {
            case NOISE_OFF: return "关闭";
            case NOISE_ANC: return "降噪";
            case NOISE_TRANSPARENCY: return "通透";
            default: return "未知";
        }
    }

    public static String statusName(int status) {
        switch (status) {
            case STATUS_OK: return "成功";
            case STATUS_FAIL: return "失败";
            case STATUS_UNKNOWN_CMD: return "未知命令";
            case STATUS_BUSY: return "忙";
            case 4: return "无资源";
            case 5: return "校验错误";
            case STATUS_PARAM_ERROR: return "参数错误";
            case STATUS_NOT_SUPPORTED: return "不支持";
            default: return "状态 " + status;
        }
    }

    // ---- frames ------------------------------------------------------------

    public static final class Frame {
        public final int flags;
        public final int opcode;
        public final byte[] payload;

        public Frame(int flags, int opcode, byte[] payload) {
            this.flags = flags & 0xFF;
            this.opcode = opcode & 0xFF;
            this.payload = payload == null ? new byte[0] : payload;
        }

        public boolean isCommand() {
            return (flags & 0x80) != 0;
        }

        public boolean wantsAnswer() {
            return (flags & 0x40) != 0;
        }

        public int app() {
            return flags & 0x0F;
        }

        /** Command sequence number, or response's answered sequence number. */
        public int sequence() {
            if (isCommand()) return payload.length > 0 ? payload[0] & 0xFF : -1;
            return payload.length > 1 ? payload[1] & 0xFF : -1;
        }

        /** Response status (-1 for commands). */
        public int status() {
            return isCommand() ? -1 : (payload.length > 0 ? payload[0] & 0xFF : -1);
        }

        /** Params after the sequence/status header. */
        public byte[] body() {
            int skip = isCommand() ? 1 : 2;
            if (payload.length <= skip) return new byte[0];
            byte[] out = new byte[payload.length - skip];
            System.arraycopy(payload, skip, out, 0, out.length);
            return out;
        }

        public byte[] encode() {
            ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 8);
            out.write(0xFE);
            out.write(0xDC);
            out.write(0xBA);
            out.write(flags);
            out.write(opcode);
            out.write((payload.length >>> 8) & 0xFF);
            out.write(payload.length & 0xFF);
            out.write(payload, 0, payload.length);
            out.write(0xEF);
            return out.toByteArray();
        }

        public static Frame command(int app, int opcode, int seq, byte[] params) {
            byte[] p = params == null ? new byte[0] : params;
            byte[] payload = new byte[1 + p.length];
            payload[0] = (byte) seq;
            System.arraycopy(p, 0, payload, 1, p.length);
            return new Frame(0xC0 | (app & 0x0F), opcode, payload);
        }

        public static Frame answer(Frame to, byte[] params, int status) {
            byte[] p = params == null ? new byte[0] : params;
            byte[] payload = new byte[2 + p.length];
            payload[0] = (byte) status;
            payload[1] = (byte) to.sequence();
            System.arraycopy(p, 0, payload, 2, p.length);
            return new Frame(to.app(), to.opcode, payload);
        }
    }

    /** Splits an RFCOMM byte stream into RCSP frames (handles split/coalesced reads). */
    public static final class Parser {
        private byte[] pending = new byte[0];

        public void reset() {
            pending = new byte[0];
        }

        public int pendingBytes() {
            return pending.length;
        }

        public List<Frame> feed(byte[] chunk) {
            List<Frame> frames = new ArrayList<>();
            if (chunk == null || chunk.length == 0) return frames;
            byte[] next = new byte[pending.length + chunk.length];
            System.arraycopy(pending, 0, next, 0, pending.length);
            System.arraycopy(chunk, 0, next, pending.length, chunk.length);
            pending = next;
            int pos = 0;
            while (true) {
                int start = findHead(pending, pos);
                if (start < 0) {
                    int keep = Math.max(pos, pending.length - 2);
                    pending = copyRange(pending, keep, pending.length);
                    break;
                }
                if (start + 7 > pending.length) {
                    pending = copyRange(pending, start, pending.length);
                    break;
                }
                int len = ((pending[start + 5] & 0xFF) << 8) | (pending[start + 6] & 0xFF);
                if (len > MAX_PAYLOAD) {
                    pos = start + 1;
                    continue;
                }
                int total = 7 + len + 1;
                if (start + total > pending.length) {
                    pending = copyRange(pending, start, pending.length);
                    break;
                }
                if ((pending[start + total - 1] & 0xFF) != 0xEF) {
                    pos = start + 1;
                    continue;
                }
                byte[] payload = new byte[len];
                System.arraycopy(pending, start + 7, payload, 0, len);
                frames.add(new Frame(pending[start + 3] & 0xFF, pending[start + 4] & 0xFF, payload));
                pos = start + total;
                if (pos >= pending.length) {
                    pending = new byte[0];
                    break;
                }
            }
            return frames;
        }

        private static int findHead(byte[] data, int from) {
            for (int i = Math.max(0, from); i <= data.length - 3; i++) {
                if ((data[i] & 0xFF) == 0xFE && (data[i + 1] & 0xFF) == 0xDC && (data[i + 2] & 0xFF) == 0xBA) return i;
            }
            return -1;
        }

        private static byte[] copyRange(byte[] data, int from, int to) {
            byte[] out = new byte[to - from];
            System.arraycopy(data, from, out, 0, out.length);
            return out;
        }
    }

    // ---- GET_TARGET_INFO ---------------------------------------------------

    public static final class Battery {
        public final int level; // 0..100 or -1 unknown
        public final boolean charging;

        public Battery(int level, boolean charging) {
            this.level = level;
            this.charging = charging;
        }
    }

    public static final class TargetInfo {
        public String name;
        public String version;
        public int vendor = -1;
        public int product = -1;
        public int quantity = -1;
        public Battery left = new Battery(-1, false);
        public Battery right = new Battery(-1, false);
        public Battery caseBattery = new Battery(-1, false);
        public boolean mandatoryUpgrade;
        public final Map<Integer, byte[]> raw = new LinkedHashMap<>();

        public boolean hasMultiBattery() {
            return left.level >= 0 || right.level >= 0 || caseBattery.level >= 0;
        }

        public String modelLabel() {
            if (name != null && !name.isEmpty()) return name;
            if (vendor >= 0 && product >= 0) {
                return String.format(java.util.Locale.ROOT, "Xiaomi %04X:%04X", vendor, product);
            }
            return "Xiaomi 耳机";
        }
    }

    public static TargetInfo parseTargetInfo(byte[] body) {
        TargetInfo info = new TargetInfo();
        if (body == null) return info;
        int i = 0;
        while (i + 2 <= body.length) {
            int len = body[i] & 0xFF;
            if (len < 1 || i + 1 + len > body.length) break;
            int type = body[i + 1] & 0xFF;
            byte[] value = new byte[len - 1];
            System.arraycopy(body, i + 2, value, 0, value.length);
            info.raw.put(type, value);
            switch (type) {
                case 0:
                    info.name = trimNuls(new String(value, StandardCharsets.UTF_8));
                    break;
                case 1:
                    info.version = formatVersion(value);
                    break;
                case 2:
                    info.quantity = value.length > 0 ? value[0] & 0xFF : -1;
                    break;
                case 3:
                    if (value.length >= 4) {
                        info.vendor = ((value[0] & 0xFF) << 8) | (value[1] & 0xFF);
                        info.product = ((value[2] & 0xFF) << 8) | (value[3] & 0xFF);
                    }
                    break;
                case 5:
                    info.mandatoryUpgrade = value.length > 0 && (value[0] & 0xFF) != 0;
                    break;
                case 7:
                    if (value.length > 0) info.left = battery(value[0]);
                    if (value.length > 1) info.right = battery(value[1]);
                    if (value.length > 2) info.caseBattery = battery(value[2]);
                    break;
                default:
                    break;
            }
            i += 1 + len;
        }
        if (!info.hasMultiBattery() && info.quantity >= 0) {
            info.left = new Battery(info.quantity, false);
        }
        return info;
    }

    private static Battery battery(byte raw) {
        int v = raw & 0xFF;
        if (v == 0xFF) return new Battery(-1, false);
        int level = v & 0x7F;
        if (level > 100) return new Battery(-1, false);
        return new Battery(level, (v & 0x80) != 0);
    }

    /** Target-info version bytes are decimal digits, one per nibble ("20 22 20 22" → 2.0.2.2.2.0.2.2). */
    public static String formatVersion(byte[] value) {
        if (value == null || value.length == 0) return null;
        StringBuilder sb = new StringBuilder();
        for (byte b : value) {
            if (sb.length() > 0) sb.append('.');
            int v = b & 0xFF;
            sb.append(v >>> 4).append('.').append(v & 0x0F);
        }
        return sb.toString();
    }

    private static String trimNuls(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '\0') end--;
        return s.substring(0, end).trim();
    }

    // ---- device config (0xF2 / 0xF3 / 0xF4) --------------------------------

    public static final class ConfigItem {
        public final int id;
        public final byte[] value;

        public ConfigItem(int id, byte[] value) {
            this.id = id & 0xFFFF;
            this.value = value == null ? new byte[0] : value;
        }

        public byte[] encode() {
            byte[] out = new byte[3 + value.length];
            out[0] = (byte) (value.length + 2);
            out[1] = (byte) ((id >>> 8) & 0xFF);
            out[2] = (byte) (id & 0xFF);
            System.arraycopy(value, 0, out, 3, value.length);
            return out;
        }
    }

    /** Config answer TLVs: len(u8) | id(u16be) | value(len-2). Empty items are skipped. */
    public static List<ConfigItem> parseConfig(byte[] body) {
        List<ConfigItem> out = new ArrayList<>();
        if (body == null) return out;
        int at = 0;
        while (at + 3 <= body.length) {
            int len = body[at] & 0xFF;
            if (len < 2 || at + 1 + len > body.length) break;
            int id = ((body[at + 1] & 0xFF) << 8) | (body[at + 2] & 0xFF);
            if (len > 2) {
                byte[] value = new byte[len - 2];
                System.arraycopy(body, at + 3, value, 0, value.length);
                out.add(new ConfigItem(id, value));
            }
            at += 1 + len;
        }
        return out;
    }

    public static byte[] encodeConfigItems(List<ConfigItem> items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (ConfigItem item : items) {
            byte[] b = item.encode();
            out.write(b, 0, b.length);
        }
        return out.toByteArray();
    }

    public static byte[] getConfigParams(int... ids) {
        byte[] out = new byte[ids.length * 2];
        for (int i = 0; i < ids.length; i++) {
            out[i * 2] = (byte) ((ids[i] >>> 8) & 0xFF);
            out[i * 2 + 1] = (byte) (ids[i] & 0xFF);
        }
        return out;
    }

    /** SET_TARGET_INFO vendor TLV that actually switches noise mode (0 off, 1 ANC, 2 transparency). */
    public static byte[] noiseSwitchParams(int mode) {
        return new byte[]{0x02, 0x04, (byte) mode};
    }

    /** Config id 9 find-device value: state 1 ring / 0 stop, side 1 left, 2 right, 3 both. */
    public static byte[] findDeviceValue(boolean ring, int side) {
        return new byte[]{(byte) (ring ? 1 : 0), (byte) side};
    }

    /** Config id 12 in-ear/case bits: bit0 right in case, bit1 left in case, bit2 right worn, bit3 left worn. */
    public static final class InEarState {
        public final boolean rightInCase, leftInCase, rightWorn, leftWorn;

        InEarState(boolean rightInCase, boolean leftInCase, boolean rightWorn, boolean leftWorn) {
            this.rightInCase = rightInCase;
            this.leftInCase = leftInCase;
            this.rightWorn = rightWorn;
            this.leftWorn = leftWorn;
        }

        public String label() {
            if (leftWorn && rightWorn) return "双耳佩戴";
            if (leftWorn || rightWorn) return (leftWorn ? "左耳" : "右耳") + "佩戴";
            if (leftInCase && rightInCase) return "双耳在盒";
            if (leftInCase || rightInCase) return (leftInCase ? "左耳" : "右耳") + "在盒";
            return "未佩戴";
        }
    }

    public static InEarState parseInEar(int value) {
        int v = value & 0xFF;
        return new InEarState((v & 0x01) != 0, (v & 0x02) != 0, (v & 0x04) != 0, (v & 0x08) != 0);
    }

    public static String touchSlotName(int slot) {
        switch (slot) {
            case TOUCH_SLOT_SINGLE: return "单击";
            case TOUCH_SLOT_DOUBLE: return "双击";
            case TOUCH_SLOT_TRIPLE: return "三击";
            case TOUCH_SLOT_LONG: return "长按";
            case TOUCH_SLOT_SLIDE: return "滑动";
            default: return "槽位 " + slot;
        }
    }

    public static String touchActionName(int action) {
        switch (action) {
            case 0: return "语音助手";
            case 1: return "播放/暂停";
            case 2: return "上一首";
            case 3: return "下一首";
            case 4: return "音量+";
            case 5: return "音量-";
            case 6: return "降噪切换";
            case 7: return "游戏模式";
            case 8: return "无";
            case 9: return "拍照";
            case 10: return "录音";
            case 11: return "调节音量";
            case 12: return "AI 字幕";
            case 13: return "切歌";
            default: return "动作 " + action;
        }
    }

    public static String touchActionShort(int action) {
        switch (action) {
            case 0: return "语音";
            case 1: return "播放/暂停";
            case 2: return "上一首";
            case 3: return "下一首";
            case 4: return "音量+";
            case 5: return "音量-";
            case 6: return "降噪";
            case 7: return "游戏";
            case 8: return "无";
            case 9: return "拍照";
            case 10: return "录音";
            case 11: return "调音量";
            case 12: return "字幕";
            case 13: return "切歌";
            default: return "动作" + action;
        }
    }

    /** Touch config (id 2) is repeated triples [slot, leftAction, rightAction]. Returns null if absent. */
    public static int[] touchForSlot(byte[] value, int slot) {
        if (value == null || value.length < 3) return null;
        for (int i = 0; i + 2 < value.length; i += 3) {
            int s = value[i] & 0xFF;
            if (s == slot) return new int[]{value[i + 1] & 0xFF, value[i + 2] & 0xFF};
            // Some firmwares treat slot 0 as an alias for single tap.
            if (slot == TOUCH_SLOT_SINGLE && s == 0) return new int[]{value[i + 1] & 0xFF, value[i + 2] & 0xFF};
        }
        return null;
    }

    /** Config id 2 write: one triple; 0xFF leaves the other side untouched. */
    public static byte[] encodeTouchSlot(int slot, int leftAction, int rightAction) {
        return new byte[]{(byte) slot, (byte) leftAction, (byte) rightAction};
    }

    /** Documented noise-level codes per mode: ANC 0/1/2/4, transparency 0/1/2/3. */
    public static final int[] NOISE_LEVELS_ANC = {0, 1, 2, 4};
    public static final int[] NOISE_LEVELS_TRANSPARENCY = {0, 1, 2, 3};

    public static int[] noiseLevelValues(int mode) {
        return mode == NOISE_TRANSPARENCY ? NOISE_LEVELS_TRANSPARENCY : NOISE_LEVELS_ANC;
    }

    public static String[] noiseLevelNames(int mode) {
        if (mode == NOISE_TRANSPARENCY) {
            return new String[]{"标准", "增强人声", "增强环境音", "增强人声+"};
        }
        return new String[]{"均衡", "轻度", "深度", "抗风噪"};
    }

    public static int noiseLevelIndex(int mode, int level) {
        int[] values = noiseLevelValues(mode);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == level) return i;
        }
        return -1;
    }

    public static boolean isNoiseLevelSupported(int mode, int level) {
        if (mode != NOISE_ANC && mode != NOISE_TRANSPARENCY) return false;
        return noiseLevelIndex(mode, level) >= 0;
    }

    /** Config id 11 value: [noiseMode, level]. Mode is switched via SET_TARGET_INFO, level via this write. */
    public static byte[] noiseLevelValue(int mode, int level) {
        return new byte[]{(byte) mode, (byte) Math.max(0, Math.min(255, level))};
    }

    // ---- extended config codecs (0.9.0) ------------------------------------

    /** Config 54: {0} off, or {1, mode} with mode 1 standard, 2 music, 3 video, 4 game, 5 audio book. */
    public static int parseSceneRendering(byte[] value) {
        if (value == null || value.length < 1) return -1;
        int first = value[0] & 0xFF;
        if (first == 0) return 0;
        if (first == 1 && value.length >= 2) {
            int mode = value[1] & 0xFF;
            if (mode >= 1 && mode <= 5) return mode;
        }
        return -1;
    }

    public static byte[] sceneRenderingValue(int mode) {
        if (mode == 0) return new byte[]{0};
        if (mode >= 1 && mode <= 5) return new byte[]{1, (byte) mode};
        return null;
    }

    public static String sceneName(int mode) {
        switch (mode) {
            case 0: return "关闭";
            case 1: return "标准";
            case 2: return "音乐";
            case 3: return "视频";
            case 4: return "游戏";
            case 5: return "有声书";
            default: return "未知";
        }
    }

    /** Config 103: status byte 0 off, 1 flight, 2 subway, 3 high-speed rail; optional cause byte follows. */
    public static int parseCommutingImmersion(byte[] value) {
        if (value == null || value.length < 1) return -1;
        int v = value[0] & 0xFF;
        return v <= 3 ? v : -1;
    }

    public static byte[] commutingImmersionValue(int mode) {
        if (mode < 0 || mode > 3) return null;
        return new byte[]{(byte) mode};
    }

    public static String commutingImmersionName(int mode) {
        switch (mode) {
            case 0: return "关闭";
            case 1: return "飞机";
            case 2: return "地铁";
            case 3: return "高铁";
            default: return "未知";
        }
    }

    /** Config 104: 0 Xiaomi spatial audio, 1 Dolby. */
    public static int parseSpatialAudioMode(byte[] value) {
        if (value == null || value.length < 1) return -1;
        int v = value[0] & 0xFF;
        return v <= 1 ? v : -1;
    }

    public static byte[] spatialAudioModeValue(int mode) {
        if (mode < 0 || mode > 1) return null;
        return new byte[]{(byte) mode};
    }

    public static String spatialAudioModeName(int mode) {
        switch (mode) {
            case 0: return "小米空间音频";
            case 1: return "Dolby";
            default: return "未知";
        }
    }

    /** Config 13: {on, seconds}; off, 5, 10, 15 seconds or 255 = keep on. */
    public static int parseAutoAnswerDelay(byte[] value) {
        if (value == null || value.length < 2) return -1;
        int on = value[0] & 0xFF;
        if (on == 0) return 0;
        int sec = value[1] & 0xFF;
        if (sec == 5 || sec == 10 || sec == 15 || sec == 255) return sec;
        return -1;
    }

    public static byte[] autoAnswerDelayValue(int code) {
        if (code == 0) return new byte[]{0, 0};
        if (code == 5 || code == 10 || code == 15 || code == 255) return new byte[]{1, (byte) code};
        return null;
    }

    public static String autoAnswerDelayName(int code) {
        switch (code) {
            case 0: return "关闭";
            case 5: return "5 秒";
            case 10: return "10 秒";
            case 15: return "15 秒";
            case 255: return "始终自动接听";
            default: return "未知";
        }
    }

    /** Config 161: {current} or {current, recommended, maximum, minimum}. */
    public static final class PromptVolume {
        public final int current, recommended, maximum, minimum;
        public final boolean hasRange;

        PromptVolume(int current, int recommended, int maximum, int minimum, boolean hasRange) {
            this.current = current;
            this.recommended = recommended;
            this.maximum = maximum;
            this.minimum = minimum;
            this.hasRange = hasRange;
        }
    }

    public static PromptVolume parsePromptVolume(byte[] value) {
        if (value == null || value.length < 1) return null;
        int cur = value[0] & 0xFF;
        if (value.length >= 4) {
            int rec = value[1] & 0xFF;
            int max = value[2] & 0xFF;
            int min = value[3] & 0xFF;
            if (max < min) return null;
            return new PromptVolume(cur, rec, max, min, true);
        }
        return new PromptVolume(cur, -1, -1, -1, false);
    }

    public static byte[] promptVolumeValue(int v) {
        if (v < 0 || v > 255) return null;
        return new byte[]{(byte) v};
    }

    /** Config 61: {left, right}; 1 fits, 2 does not fit. Returns null unless at least one value is valid. */
    public static int[] parseFitResult(byte[] value) {
        if (value == null || value.length < 2) return null;
        int l = value[0] & 0xFF;
        int r = value[1] & 0xFF;
        if (l != 1 && l != 2) l = -1;
        if (r != 1 && r != 2) r = -1;
        if (l < 0 && r < 0) return null;
        return new int[]{l, r};
    }

    public static String fitResultName(int v) {
        switch (v) {
            case 1: return "贴合良好";
            case 2: return "贴合不佳";
            default: return "未测试";
        }
    }

    /** Config 10: {leftMask, rightMask}; bits 1 off, 2 ANC, 4 transparency (at least one bit per side). */
    public static int[] parseNoiseCycle(byte[] value) {
        if (value == null || value.length < 2) return null;
        int l = value[0] & 0xFF;
        int r = value[1] & 0xFF;
        if (l < 1 || l > 7 || r < 1 || r > 7) return null;
        return new int[]{l, r};
    }

    /** One-side write: 0xFF leaves the other side untouched. */
    public static byte[] noiseCycleValue(int side, int mask) {
        if ((side != 0 && side != 1) || mask < 1 || mask > 7) return null;
        return side == 0 ? new byte[]{(byte) mask, (byte) 0xFF} : new byte[]{(byte) 0xFF, (byte) mask};
    }

    /**
     * Config 29 bitfield: bit 0 spatial audio, bits 1-2 preference (0 high quality,
     * 1 low latency), bit 3 head tracking, bit 4 virtual surround. Writes preserve
     * bits the caller does not own.
     */
    public static int parseSpatialAudioRaw(byte[] value) {
        if (value == null || value.length < 1) return -1;
        return value[0] & 0xFF;
    }

    public static boolean spatialAudioEnabled(int raw) {
        return (raw & 0x01) != 0;
    }

    public static boolean spatialHeadTracking(int raw) {
        return (raw & 0x08) != 0;
    }

    public static int spatialAudioPreference(int raw) {
        return (raw >> 1) & 0x03;
    }

    public static boolean spatialVirtualSurround(int raw) {
        return (raw & 0x10) != 0;
    }

    /** Updates only the owned bits; virtual surround bit 4 and higher bits are kept. */
    public static byte[] encodeSpatialAudio(int raw, boolean spatialOn, boolean headTracking, int preference) {
        if (raw < 0 || raw > 255) return null;
        int pref = preference & 0x03;
        int out = (raw & 0xF0) | (spatialOn ? 0x01 : 0) | (pref << 1) | (headTracking ? 0x08 : 0);
        return new byte[]{(byte) out};
    }

    /** Configs 85/87: 0 or 1 (85 = a personal HRTF profile exists, 87 = it is in use). */
    public static int parsePersonalSpatialFlag(byte[] value) {
        if (value == null || value.length < 1) return -1;
        return (value[0] & 0xFF) != 0 ? 1 : 0;
    }

    /** Config 84: 1 = 25 m, 2 = 50 m, 255 = custom length. */
    public static int parseSwimLength(byte[] value) {
        if (value == null || value.length < 1) return -1;
        int v = value[0] & 0xFF;
        if (v == 1 || v == 2 || v == 255) return v;
        return -1;
    }

    public static byte[] swimLengthValue(int code) {
        if (code == 1) return new byte[]{1};
        if (code == 2) return new byte[]{2};
        return null;
    }

    public static String swimLengthName(int code) {
        switch (code) {
            case 1: return "25 米";
            case 2: return "50 米";
            case 255: return "自定义";
            default: return "未知";
        }
    }

    // ---- custom equalizer (config 55) --------------------------------------

    /**
     * Parsed config-55 report: [1, mode, maxDb (0 means 10), min, id, nameLen, name,
     * bandCount] followed by per band: frequency (2 bytes) + gain (1 byte; 0..127
     * positive, 128+n = -n). Frequency byte order is detected from plausibility
     * and the raw bytes are preserved when writing back.
     */
    public static final class CustomEq {
        public final int mode, maxDb, minDb, id;
        public final String name;
        public final int bandCount;
        public final byte[] freqRaw;
        public final int[] freqHz;
        public final int[] gains;

        public CustomEq(int mode, int maxDb, int minDb, int id, String name,
                        byte[] freqRaw, int[] freqHz, int[] gains) {
            this.mode = mode;
            this.maxDb = maxDb;
            this.minDb = minDb;
            this.id = id;
            this.name = name == null ? "" : name;
            this.bandCount = gains == null ? 0 : gains.length;
            this.freqRaw = freqRaw == null ? new byte[0] : freqRaw.clone();
            this.freqHz = freqHz == null ? new int[0] : freqHz.clone();
            this.gains = gains == null ? new int[0] : gains.clone();
        }

        public CustomEq withGains(int[] newGains) {
            return new CustomEq(mode, maxDb, minDb, id, name, freqRaw, freqHz, newGains);
        }

        public int clampGain(int g) {
            int lim = maxDb > 0 ? maxDb : 10;
            return Math.max(-lim, Math.min(lim, g));
        }
    }

    public static CustomEq parseCustomEq(byte[] data) {
        if (data == null || data.length < 8) return null;
        if ((data[0] & 0xFF) != 1) return null;
        int mode = data[1] & 0xFF;
        int maxRaw = data[2] & 0xFF;
        int maxDb = maxRaw == 0 ? 10 : maxRaw;
        if (maxDb > 60) return null;
        int minDb = data[3] & 0xFF;
        int id = data[4] & 0xFF;
        int nameLen = data[5] & 0xFF;
        int pos = 6;
        if (nameLen > 64 || pos + nameLen >= data.length) return null;
        String name = new String(data, pos, nameLen, StandardCharsets.UTF_8);
        pos += nameLen;
        int count = data[pos] & 0xFF;
        pos++;
        if (count < 1 || count > 24 || pos + count * 3 > data.length) return null;
        byte[] freqRaw = new byte[count * 2];
        int[] freqHz = new int[count];
        int[] gains = new int[count];
        for (int i = 0; i < count; i++) {
            int lo = data[pos] & 0xFF;
            int hi = data[pos + 1] & 0xFF;
            int gb = data[pos + 2] & 0xFF;
            pos += 3;
            freqRaw[i * 2] = (byte) lo;
            freqRaw[i * 2 + 1] = (byte) hi;
            int le = lo | (hi << 8);
            int be = (lo << 8) | hi;
            freqHz[i] = (le >= 16 && le <= 24000) ? le : (be >= 16 && be <= 24000 ? be : le);
            gains[i] = gb < 128 ? gb : -(gb - 128);
        }
        return new CustomEq(mode, maxDb, minDb, id, name, freqRaw, freqHz, gains);
    }

    /** Write payload: [1, 10, 1, 1, 1, 0, count] + (raw frequency 2 bytes + encoded gain) per band. */
    public static byte[] customEqWriteValue(CustomEq eq, int[] gains) {
        if (eq == null || gains == null || gains.length != eq.bandCount || eq.freqRaw.length < eq.bandCount * 2) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(7 + eq.bandCount * 3);
        out.write(1);   // report kind
        out.write(10);  // custom mode
        out.write(1);
        out.write(1);
        out.write(1);
        out.write(0);
        out.write(eq.bandCount);
        for (int i = 0; i < eq.bandCount; i++) {
            out.write(eq.freqRaw[i * 2] & 0xFF);
            out.write(eq.freqRaw[i * 2 + 1] & 0xFF);
            int g = eq.clampGain(gains[i]);
            out.write(g >= 0 ? g : 128 + (-g));
        }
        return out.toByteArray();
    }

    /** Reset payload for config 55. */
    public static byte[] customEqResetValue() {
        return new byte[]{4, 1, 1, 1};
    }

    public static String customEqFreqLabel(int hz) {
        if (hz >= 1000 && hz % 1000 == 0) return (hz / 1000) + " kHz";
        return hz + " Hz";
    }

    /** Config 115 report entries: quadruples [kind, sound, volume, steps]; kind 0 open, 1 close, 2 charging. */
    public static final class CaseSoundSetting {
        public final int kind, sound, volume, steps;

        CaseSoundSetting(int kind, int sound, int volume, int steps) {
            this.kind = kind;
            this.sound = sound;
            this.volume = volume;
            this.steps = steps;
        }
    }

    public static CaseSoundSetting[] parseCaseSoundSettings(byte[] value) {
        if (value == null || value.length < 4) return null;
        int count = Math.min(3, value.length / 4);
        CaseSoundSetting[] out = new CaseSoundSetting[count];
        boolean[] seen = new boolean[3];
        for (int i = 0; i < count; i++) {
            int kind = value[i * 4] & 0xFF;
            int sound = value[i * 4 + 1] & 0xFF;
            int volume = value[i * 4 + 2] & 0xFF;
            int steps = value[i * 4 + 3] & 0xFF;
            if (kind > 2 || steps < 1 || volume >= steps || seen[kind]) return null;
            seen[kind] = true;
            out[i] = new CaseSoundSetting(kind, sound, volume, steps);
        }
        return out;
    }

    /** Config 116 write: [1, kind, volume] sets prompt volume; volume is 0..steps-1 from config 115. */
    public static byte[] caseSoundVolumeValue(int kind, int volume) {
        if (kind < 0 || kind > 2 || volume < 0 || volume > 255) return null;
        return new byte[]{1, (byte) kind, (byte) volume};
    }

    public static String caseSoundKindName(int kind) {
        switch (kind) {
            case 0: return "开盖";
            case 1: return "合盖";
            case 2: return "充电";
            default: return "类型 " + kind;
        }
    }

    /** Config 123: index into the assistant's continuous-dialogue durations 10/20/30 seconds. */
    public static byte[] dialogueDurationValue(int index) {
        if (index < 0 || index > 2) return null;
        return new byte[]{(byte) index};
    }

    public static String dialogueDurationName(int index) {
        switch (index) {
            case 0: return "10 秒";
            case 1: return "20 秒";
            case 2: return "30 秒";
            default: return "未知";
        }
    }

    public static boolean isXiaomiName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("redmi") || n.contains("xiaomi") || n.contains("poco")
                || n.contains("airdots") || n.contains("flipbuds") || n.contains("mibuds")
                || n.contains("mi buds") || n.contains("openwear")
                || name.contains("小米") || name.contains("红米");
    }
}
