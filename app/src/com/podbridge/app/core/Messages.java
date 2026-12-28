package com.podbridge.app.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** AACP messages: a 16-bit type followed by a type-specific payload. */
public final class Messages {
    private Messages() {
    }

    // ---- message type codes ------------------------------------------------
    public static final int CAPABILITIES_REQUEST = 0x0001;
    public static final int CAPABILITIES = 0x0002;
    public static final int BATTERY_INFO_REQUEST = 0x0003;
    public static final int BATTERY_INFO = 0x0004;
    public static final int EAR_DETECTION_REQUEST = 0x0005;
    public static final int EAR_DETECTION = 0x0006;
    public static final int BUD_ROLE = 0x0008;
    public static final int CONTROL = 0x0009;
    public static final int MAC_ADDRESS = 0x000C;
    public static final int AUDIO_SOURCE_REQUEST = 0x000D;
    public static final int AUDIO_SOURCE = 0x000E;
    public static final int SET_NOTIFICATION_FILTER = 0x000F;
    public static final int SMART_ROUTING = 0x0010;
    public static final int SMART_ROUTING_RESPONSE = 0x0011;
    public static final int CONNECT_PRIORITY_LIST = 0x0014;
    public static final int HEAD_TRACKING = 0x0017;
    public static final int STEM_PRESS = 0x0019;
    public static final int RENAME = 0x001A;
    public static final int TIMESTAMP = 0x001B;
    public static final int INFORMATION = 0x001D;
    public static final int SELECTIVE_SPEECH_LISTENING = 0x0029;
    public static final int CONNECTED_DEVICES_REQUEST = 0x002D;
    public static final int CONNECTED_DEVICES = 0x002E;
    public static final int MAGIC_KEYS_REQUEST = 0x0030;
    public static final int MAGIC_KEYS = 0x0031;
    public static final int CONVERSATION_AWARENESS = 0x004B;
    public static final int SOURCE_FEATURE_CAPABILITIES = 0x004D;
    public static final int PME_CONFIG = 0x0053;
    public static final int EQ = 0x0063;

    public static String typeName(int t) {
        switch (t) {
            case CAPABILITIES_REQUEST: return "capabilitiesRequest";
            case CAPABILITIES: return "capabilities";
            case BATTERY_INFO_REQUEST: return "batteryInfoRequest";
            case BATTERY_INFO: return "batteryInfo";
            case EAR_DETECTION_REQUEST: return "earDetectionRequest";
            case EAR_DETECTION: return "earDetection";
            case BUD_ROLE: return "budRole";
            case CONTROL: return "control";
            case MAC_ADDRESS: return "macAddress";
            case AUDIO_SOURCE_REQUEST: return "audioSourceRequest";
            case AUDIO_SOURCE: return "audioSource";
            case SET_NOTIFICATION_FILTER: return "setNotificationFilter";
            case SMART_ROUTING: return "smartRouting";
            case SMART_ROUTING_RESPONSE: return "smartRoutingResponse";
            case CONNECT_PRIORITY_LIST: return "connectPriorityList";
            case HEAD_TRACKING: return "headTracking";
            case STEM_PRESS: return "stemPress";
            case RENAME: return "rename";
            case TIMESTAMP: return "timestamp";
            case INFORMATION: return "information";
            case SELECTIVE_SPEECH_LISTENING: return "selectiveSpeechListening";
            case CONNECTED_DEVICES_REQUEST: return "connectedDevicesRequest";
            case CONNECTED_DEVICES: return "connectedDevices";
            case MAGIC_KEYS_REQUEST: return "magicKeysRequest";
            case MAGIC_KEYS: return "magicKeys";
            case CONVERSATION_AWARENESS: return "conversationAwareness";
            case SOURCE_FEATURE_CAPABILITIES: return "sourceFeatureCapabilities";
            case PME_CONFIG: return "pmeConfig";
            case EQ: return "eq";
            default: return "unknown";
        }
    }

    // ---- constants ---------------------------------------------------------
    public static final int MAGIC_KEY_IRK = 0x0001;
    public static final int MAGIC_KEY_ENC_KEY = 0x0004;

    public static final byte[] HEAD_TRACKING_START = {
            0x00, 0x00, 0x10, 0x00, 0x10, 0x00, 0x08, (byte) 0xA1, 0x02, 0x42, 0x0B, 0x08, 0x0E, 0x10, 0x02, 0x1A,
            0x05, 0x01, 0x40, (byte) 0x9C, 0x00, 0x00,
    };
    public static final byte[] HEAD_TRACKING_STOP = {
            0x00, 0x00, 0x10, 0x00, 0x11, 0x00, 0x08, 0x7E, 0x10, 0x02, 0x42, 0x0B, 0x08, 0x4E, 0x10, 0x02,
            0x1A, 0x05, 0x01, 0x00, 0x00, 0x00, 0x00,
    };
    public static final long DEFAULT_FEATURE_FLAGS = 0xD7;

    // ---- shared DTOs -------------------------------------------------------
    public static final class BatteryEntry {
        public int component;
        public int kind;
        public int level;
        public int status;
        public int extra;

        public BatteryEntry() {
        }

        public BatteryEntry(int component, int kind, int level, int status, int extra) {
            this.component = component;
            this.kind = kind;
            this.level = level;
            this.status = status;
            this.extra = extra;
        }

        public BatteryEntry copy() {
            return new BatteryEntry(component, kind, level, status, extra);
        }
    }

    public static final class MagicKey {
        public final int type;
        public final byte[] key;

        public MagicKey(int type, byte[] key) {
            this.type = type;
            this.key = key;
        }
    }

    public static final class Capability {
        public final int id;
        public final long value;

        public Capability(int id, long value) {
            this.id = id;
            this.value = value;
        }
    }

    public static final class ConnectedDevice {
        public final byte[] mac; // MSB first
        public final int info1;
        public final int info2;

        public ConnectedDevice(byte[] mac, int info1, int info2) {
            this.mac = mac;
            this.info1 = info1;
            this.info2 = info2;
        }
    }

    public static final class HeadSample {
        public final int[] orientation; // three signed orientation words
        public final int horizontal;
        public final int vertical;

        public HeadSample(int[] orientation, int horizontal, int vertical) {
            this.orientation = orientation;
            this.horizontal = horizontal;
            this.vertical = vertical;
        }
    }

    // ---- message base ------------------------------------------------------
    public abstract static class Message {
        public abstract int type();

        protected abstract byte[] payload();

        public byte[] encode() {
            byte[] p = payload();
            int t = type();
            byte[] out = new byte[2 + p.length];
            out[0] = (byte) t;
            out[1] = (byte) (t >>> 8);
            System.arraycopy(p, 0, out, 2, p.length);
            return out;
        }
    }

    public static final class CapabilitiesMsg extends Message {
        public final List<Capability> capabilities;

        public CapabilitiesMsg(List<Capability> capabilities) {
            this.capabilities = capabilities;
        }

        @Override public int type() { return CAPABILITIES; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u8(capabilities.size());
            for (Capability c : capabilities) {
                w.u8(c.id);
                if (isCapabilityU32(c.id)) w.u32le(c.value);
                else w.u8((int) c.value);
            }
            return w.toByteArray();
        }
    }

    public static final class BatteryInfoMsg extends Message {
        public final List<BatteryEntry> entries;

        public BatteryInfoMsg(List<BatteryEntry> entries) {
            this.entries = entries;
        }

        @Override public int type() { return BATTERY_INFO; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u8(entries.size());
            for (BatteryEntry e : entries) {
                w.u8(e.component).u8(e.kind).u8(e.level).u8(e.status).u8(e.extra);
            }
            return w.toByteArray();
        }
    }

    public static final class EarDetectionMsg extends Message {
        public final int primary;
        public final int secondary;

        public EarDetectionMsg(int primary, int secondary) {
            this.primary = primary;
            this.secondary = secondary;
        }

        @Override public int type() { return EAR_DETECTION; }

        @Override protected byte[] payload() {
            return new byte[]{(byte) primary, (byte) secondary};
        }
    }

    public static final class ControlMsg extends Message {
        public final Controls.Command command;

        public ControlMsg(Controls.Command command) {
            this.command = command;
        }

        @Override public int type() { return CONTROL; }

        @Override protected byte[] payload() {
            return command.encode();
        }
    }

    public static final class InformationMsg extends Message {
        public final List<String> fields;

        public InformationMsg(List<String> fields) {
            this.fields = fields;
        }

        @Override public int type() { return INFORMATION; }

        public String field(int i) {
            return i >= 0 && i < fields.size() ? fields.get(i) : null;
        }

        public String name() { return nonNull(field(0)); }
        public String modelNumber() { return nonNull(field(1)); }
        public String manufacturer() { return nonNull(field(2)); }
        public String serialNumber() { return nonNull(field(3)); }
        public String firmwareVersion() { return nonNull(field(4)); }
        public String firmwareVersionPending() { return nonNull(field(5)); }
        public String leftSerialNumber() { return nonNull(field(8)); }
        public String rightSerialNumber() { return nonNull(field(9)); }

        private static String nonNull(String s) {
            return s == null ? "" : s;
        }

        @Override protected byte[] payload() {
            Bytes.Writer strings = new Bytes.Writer();
            for (String f : fields) {
                strings.bytes(f.getBytes(StandardCharsets.UTF_8));
                strings.u8(0);
            }
            byte[] s = strings.toByteArray();
            Bytes.Writer w = new Bytes.Writer();
            w.u8(0x00).u16le(s.length).u16le(0x0004).bytes(s);
            return w.toByteArray();
        }
    }

    public static final class MagicKeysMsg extends Message {
        public final List<MagicKey> keys;

        public MagicKeysMsg(List<MagicKey> keys) {
            this.keys = keys;
        }

        @Override public int type() { return MAGIC_KEYS; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u8(keys.size());
            for (MagicKey k : keys) {
                w.u16le(k.type).u16le(k.key.length).bytes(k.key);
            }
            return w.toByteArray();
        }
    }

    public static final class ConnectedDevicesMsg extends Message {
        public final List<ConnectedDevice> devices;

        public ConnectedDevicesMsg(List<ConnectedDevice> devices) {
            this.devices = devices;
        }

        @Override public int type() { return CONNECTED_DEVICES; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u8(0).u8(0).u8(devices.size());
            for (ConnectedDevice d : devices) {
                w.bytes(Bytes.macFromLsb(d.mac)).u8(d.info1).u8(d.info2);
            }
            return w.toByteArray();
        }
    }

    public static final class AudioSourceMsg extends Message {
        public final byte[] mac;
        public final int status;

        public AudioSourceMsg(byte[] mac, int status) {
            this.mac = mac;
            this.status = status;
        }

        @Override public int type() { return AUDIO_SOURCE; }

        @Override protected byte[] payload() {
            return new Bytes.Writer().bytes(Bytes.macFromLsb(mac)).u8(status).toByteArray();
        }
    }

    public static final class StemPressMsg extends Message {
        public final int kind;
        public final int bud;

        public StemPressMsg(int kind, int bud) {
            this.kind = kind;
            this.bud = bud;
        }

        @Override public int type() { return STEM_PRESS; }

        @Override protected byte[] payload() {
            return new byte[]{(byte) kind, (byte) bud};
        }
    }

    public static final class ConversationAwarenessMsg extends Message {
        public final int subtype;
        public final Integer level;

        public ConversationAwarenessMsg(int subtype, Integer level) {
            this.subtype = subtype;
            this.level = level;
        }

        @Override public int type() { return CONVERSATION_AWARENESS; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u16le(level != null ? 2 : 1).u8(subtype);
            if (level != null) w.u8(level);
            return w.toByteArray();
        }
    }

    public static final class SmartRoutingMsg extends Message {
        public final byte[] mac;
        public final String text;

        public SmartRoutingMsg(byte[] mac, String text) {
            this.mac = mac;
            this.text = text;
        }

        @Override public int type() { return SMART_ROUTING_RESPONSE; }

        @Override protected byte[] payload() {
            return new Bytes.Writer().bytes(Bytes.macFromLsb(mac)).u8(0).u8(0).toByteArray();
        }
    }

    public static final class HeadTrackingMsg extends Message {
        public final byte[] payload;
        public final HeadSample sample;

        public HeadTrackingMsg(byte[] payload, HeadSample sample) {
            this.payload = payload;
            this.sample = sample;
        }

        @Override public int type() { return HEAD_TRACKING; }

        @Override protected byte[] payload() {
            return payload;
        }
    }

    public static final class PmeConfigMsg extends Message {
        public final boolean phoneEnabled;
        public final boolean mediaEnabled;
        public final float[] eq; // 8 bands

        public PmeConfigMsg(boolean phoneEnabled, boolean mediaEnabled, float[] eq) {
            this.phoneEnabled = phoneEnabled;
            this.mediaEnabled = mediaEnabled;
            this.eq = eq;
        }

        @Override public int type() { return PME_CONFIG; }

        @Override protected byte[] payload() {
            Bytes.Writer w = new Bytes.Writer();
            w.u16le(132).u8(0x02).u8(0x02).u8(phoneEnabled ? 1 : 0).u8(mediaEnabled ? 1 : 0);
            for (int round = 0; round < 4; round++) {
                for (float g : eq) w.f32le(g);
            }
            return w.toByteArray();
        }
    }

    public static final class EqMsg extends Message {
        public final int state;
        public final int low;
        public final int mid;
        public final int high;

        public EqMsg(int state, int low, int mid, int high) {
            this.state = state;
            this.low = low;
            this.mid = mid;
            this.high = high;
        }

        @Override public int type() { return EQ; }

        @Override protected byte[] payload() {
            return new byte[]{0x05, 0x00, 0x01, (byte) state, (byte) low, (byte) mid, (byte) high};
        }
    }

    public static final class RenameMsg extends Message {
        public final String name;

        public RenameMsg(String name) {
            this.name = name;
        }

        @Override public int type() { return RENAME; }

        @Override protected byte[] payload() {
            byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
            Bytes.Writer w = new Bytes.Writer();
            w.u8(0x01).u16le(bytes.length).bytes(bytes);
            return w.toByteArray();
        }
    }

    public static final class SetNotificationFilterMsg extends Message {
        public final long mask;

        public SetNotificationFilterMsg(long mask) {
            this.mask = mask;
        }

        @Override public int type() { return SET_NOTIFICATION_FILTER; }

        @Override protected byte[] payload() {
            return new Bytes.Writer().u32le(mask & 0xFFFFFFFFL).toByteArray();
        }
    }

    public static final class SourceFeatureCapabilitiesMsg extends Message {
        public final long flags;

        public SourceFeatureCapabilitiesMsg(long flags) {
            this.flags = flags;
        }

        @Override public int type() { return SOURCE_FEATURE_CAPABILITIES; }

        @Override protected byte[] payload() {
            return new Bytes.Writer().u64le(flags).toByteArray();
        }
    }

    public static final class RequestMsg extends Message {
        public final int requestType;
        public final byte[] payload;

        public RequestMsg(int requestType, byte[] payload) {
            this.requestType = requestType;
            this.payload = payload;
        }

        @Override public int type() { return requestType; }

        @Override protected byte[] payload() { return payload; }
    }

    public static final class UnknownMsg extends Message {
        public final int messageType;
        public final byte[] body;

        public UnknownMsg(int messageType, byte[] body) {
            this.messageType = messageType;
            this.body = body;
        }

        @Override public int type() { return messageType; }

        @Override protected byte[] payload() { return body; }
    }

    // ---- request constructors ----------------------------------------------
    public static RequestMsg batteryRequest() {
        return new RequestMsg(BATTERY_INFO_REQUEST, new byte[]{0x00});
    }

    public static RequestMsg earDetectionRequest() {
        return new RequestMsg(EAR_DETECTION_REQUEST, new byte[]{0x00});
    }

    public static RequestMsg capabilitiesRequest() {
        return new RequestMsg(CAPABILITIES_REQUEST, new byte[]{0x00});
    }

    public static RequestMsg magicKeysRequest(int mask) {
        return new RequestMsg(MAGIC_KEYS_REQUEST, new byte[]{(byte) mask, (byte) (mask >>> 8)});
    }

    public static RequestMsg connectedDevicesRequest() {
        return new RequestMsg(CONNECTED_DEVICES_REQUEST, new byte[0]);
    }

    public static RequestMsg audioSourceRequest() {
        return new RequestMsg(AUDIO_SOURCE_REQUEST, new byte[0]);
    }

    public static RequestMsg headTrackingStart() {
        return new RequestMsg(HEAD_TRACKING, HEAD_TRACKING_START.clone());
    }

    public static RequestMsg headTrackingStop() {
        return new RequestMsg(HEAD_TRACKING, HEAD_TRACKING_STOP.clone());
    }

    public static RequestMsg selectiveSpeechListeningEnable() {
        return new RequestMsg(SELECTIVE_SPEECH_LISTENING, new byte[]{0x00, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
    }

    public static SourceFeatureCapabilitiesMsg featureFlags(long flags) {
        return new SourceFeatureCapabilitiesMsg(flags);
    }

    public static SetNotificationFilterMsg notificationFilter(long mask) {
        return new SetNotificationFilterMsg(mask);
    }

    public static ControlMsg control(Controls.Command command) {
        return new ControlMsg(command);
    }

    public static RenameMsg rename(String name) {
        return new RenameMsg(name);
    }

    public static PmeConfigMsg pmeConfig(boolean phone, boolean media, float[] eq) {
        return new PmeConfigMsg(phone, media, eq);
    }

    public static EqMsg eq(int state, int low, int mid, int high) {
        return new EqMsg(state, low, mid, high);
    }

    // ---- decoding ----------------------------------------------------------
    public static Message decodeBody(byte[] body) throws Bytes.DecodeException {
        Bytes.Reader r = new Bytes.Reader(body);
        int t = r.u16le();
        return decodePayload(t, r.rest());
    }

    public static Message decodePayload(int t, byte[] payload) throws Bytes.DecodeException {
        Bytes.Reader r = new Bytes.Reader(payload);
        switch (t) {
            case CAPABILITIES: {
                int count = r.u8();
                List<Capability> caps = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    int id = r.u8();
                    long value = isCapabilityU32(id) ? r.u32le() : r.u8();
                    caps.add(new Capability(id, value));
                }
                return new CapabilitiesMsg(caps);
            }
            case BATTERY_INFO: {
                int count = r.u8();
                List<BatteryEntry> entries = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    entries.add(new BatteryEntry(r.u8(), r.u8(), r.u8(), r.u8(), r.u8()));
                }
                return new BatteryInfoMsg(entries);
            }
            case EAR_DETECTION:
                return new EarDetectionMsg(r.u8(), r.u8());
            case CONTROL: {
                byte[] b = r.take(5);
                return new ControlMsg(new Controls.Command(b[0] & 0xFF, new byte[]{b[1], b[2], b[3], b[4]}));
            }
            case AUDIO_SOURCE: {
                byte[] mac = Bytes.macFromLsb(r.take(6));
                return new AudioSourceMsg(mac, r.u8());
            }
            case STEM_PRESS:
                return new StemPressMsg(r.u8(), r.u8());
            case INFORMATION: {
                r.u8();      // flags
                r.u16le();   // length
                r.u16le();   // version
                List<String> fields = splitNul(r.rest());
                if (!fields.isEmpty() && fields.get(fields.size() - 1).isEmpty()) fields.remove(fields.size() - 1);
                if (!fields.isEmpty() && fields.get(0).isEmpty()) fields.remove(0);
                return new InformationMsg(fields);
            }
            case CONNECTED_DEVICES: {
                r.u8();
                r.u8();
                int count = r.u8();
                List<ConnectedDevice> list = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    byte[] mac = Bytes.macFromLsb(r.take(6));
                    list.add(new ConnectedDevice(mac, r.u8(), r.u8()));
                }
                return new ConnectedDevicesMsg(list);
            }
            case MAGIC_KEYS: {
                int count = r.u8();
                List<MagicKey> keys = new ArrayList<>(Math.min(count, 8));
                for (int i = 0; i < count; i++) {
                    try {
                        int type = r.u16le();
                        int len = r.u16le();
                        if (len < 0 || len > r.remaining()) break;
                        keys.add(new MagicKey(type, r.take(len)));
                    } catch (Bytes.DecodeException e) {
                        // Some firmware (e.g. AirPods Pro 3) answers with fewer entries
                        // than the declared count; keep the keys that did arrive.
                        break;
                    }
                }
                return new MagicKeysMsg(keys);
            }
            case CONVERSATION_AWARENESS: {
                r.u16le(); // length
                int subtype = r.u8();
                int peek = r.peekU8();
                Integer level = peek >= 0 ? Integer.valueOf(peek) : null;
                return new ConversationAwarenessMsg(subtype, level);
            }
            case SMART_ROUTING:
            case SMART_ROUTING_RESPONSE: {
                byte[] mac = Bytes.macFromLsb(r.take(6));
                return new SmartRoutingMsg(mac, new String(payload, StandardCharsets.UTF_8));
            }
            case HEAD_TRACKING:
                return new HeadTrackingMsg(payload.clone(), decodeHeadSample(payload));
            case PME_CONFIG: {
                r.u16le(); // length
                r.u8();
                r.u8();
                boolean phone = r.u8() == 0x01;
                boolean media = r.u8() == 0x01;
                float[] all = new float[32];
                for (int i = 0; i < 32; i++) all[i] = r.f32le();
                float[] eq = new float[8];
                System.arraycopy(all, 0, eq, 0, 8);
                return new PmeConfigMsg(phone, media, eq);
            }
            case EQ: {
                r.u16le(); // length
                r.u8();    // version
                return new EqMsg(r.u8(), r.u8(), r.u8(), r.u8());
            }
            case SET_NOTIFICATION_FILTER:
                return new SetNotificationFilterMsg(r.u32le());
            case SOURCE_FEATURE_CAPABILITIES:
                return new SourceFeatureCapabilitiesMsg(r.u64le());
            case RENAME: {
                r.u8();
                int len = r.u16le();
                return new RenameMsg(new String(r.take(len), StandardCharsets.UTF_8));
            }
            default:
                return new UnknownMsg(t, payload.clone());
        }
    }

    /** Payload length when it can be derived from the leading bytes; -1 otherwise. */
    public static int payloadLength(int t, byte[] p) {
        switch (t) {
            case CAPABILITIES_REQUEST:
            case BATTERY_INFO_REQUEST:
                return 1;
            case CAPABILITIES: {
                int count = byteAt(p, 0);
                if (count < 0) return -1;
                int off = 1;
                for (int i = 0; i < count; i++) {
                    int cap = byteAt(p, off);
                    if (cap < 0) return -1;
                    off += 1 + (isCapabilityU32(cap) ? 4 : 1);
                }
                return off;
            }
            case BATTERY_INFO: {
                int count = byteAt(p, 0);
                return count < 0 ? -1 : 1 + 5 * count;
            }
            case EAR_DETECTION:
            case STEM_PRESS:
                return 2;
            case BUD_ROLE:
                return 4;
            case CONTROL:
                return 5;
            case MAC_ADDRESS:
                return 8;
            case AUDIO_SOURCE:
                return 7;
            case SET_NOTIFICATION_FILTER:
                return 4;
            case SMART_ROUTING:
            case SMART_ROUTING_RESPONSE: {
                int len = u16leAt(p, 6);
                return len < 0 ? -1 : 6 + 2 + len;
            }
            case CONNECT_PRIORITY_LIST: {
                int count = byteAt(p, 0);
                return count < 0 ? -1 : 1 + 6 * count;
            }
            case RENAME: {
                int len = u16leAt(p, 1);
                return len < 0 ? -1 : 1 + 2 + len;
            }
            case TIMESTAMP: {
                int len = u16leAt(p, 8);
                return len < 0 ? -1 : 8 + 2 + len;
            }
            case SELECTIVE_SPEECH_LISTENING:
                return 8;
            case CONNECTED_DEVICES: {
                int count = byteAt(p, 2);
                return count < 0 ? -1 : 3 + 8 * count;
            }
            case MAGIC_KEYS_REQUEST:
                return 2;
            case MAGIC_KEYS: {
                int count = byteAt(p, 0);
                if (count < 0) return -1;
                int off = 1;
                for (int i = 0; i < count; i++) {
                    int len = u16leAt(p, off + 2);
                    if (len < 0) return -1;
                    off += 4 + len;
                    if (off > p.length) return -1;
                }
                return off;
            }
            case CONVERSATION_AWARENESS:
            case PME_CONFIG:
            case EQ: {
                int len = u16leAt(p, 0);
                return len < 0 ? -1 : 2 + len;
            }
            case INFORMATION: {
                // flags(1) + strings length(2) + version(2) + strings
                int len = u16leAt(p, 1);
                return len < 0 ? -1 : 5 + len;
            }
            case HEAD_TRACKING:
                // Inbound sensor sample notifications have a fixed 49-byte payload.
                return 49;
            case SOURCE_FEATURE_CAPABILITIES:
                return 8;
            default:
                return -1;
        }
    }

    public static byte[] findKeyBytes(List<MagicKey> keys, int keyType) {
        for (MagicKey k : keys) {
            if (k.type == keyType) return k.key;
        }
        return null;
    }

    private static boolean isCapabilityU32(int id) {
        return id == 0x03 || id == 0x04 || id == 0x06 || id == 0x07 || id == 0x30;
    }

    private static int byteAt(byte[] p, int i) {
        return i >= 0 && i < p.length ? p[i] & 0xFF : -1;
    }

    private static int u16leAt(byte[] p, int i) {
        if (i < 0 || i + 1 >= p.length) return -1;
        return (p[i] & 0xFF) | ((p[i + 1] & 0xFF) << 8);
    }

    private static List<String> splitNul(byte[] data) {
        List<String> fields = new ArrayList<>();
        int start = 0;
        for (int i = 0; i <= data.length; i++) {
            if (i == data.length || data[i] == 0) {
                fields.add(new String(data, start, i - start, StandardCharsets.UTF_8));
                start = i + 1;
            }
        }
        return fields;
    }

    private static HeadSample decodeHeadSample(byte[] payload) {
        try {
            Bytes.Reader r = new Bytes.Reader(payload);
            r.take(37);
            int o1 = r.i16le();
            int o2 = r.i16le();
            int o3 = r.i16le();
            r.take(2);
            int h = r.i16le();
            int v = r.i16le();
            return new HeadSample(new int[]{o1, o2, o3}, h, v);
        } catch (Bytes.DecodeException e) {
            return null;
        }
    }
}
