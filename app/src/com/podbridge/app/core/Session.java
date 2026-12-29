package com.podbridge.app.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Session state machine for one connection: turns inbound packets into typed
 * events, keeps the latest accessory state and builds outbound frames.
 */
public final class Session {
    public static final int MAX_LOG = 600;
    private static final int LOG_HEX_LIMIT = 96;
    public static final int MAX_NAME_BYTES = 128;

    // request ordinals (used by PodRuntime and the UI)
    public static final int REQ_BATTERY = 0;
    public static final int REQ_EAR_DETECTION = 1;
    public static final int REQ_MAGIC_KEYS = 2;
    public static final int REQ_CONNECTED_DEVICES = 3;
    public static final int REQ_AUDIO_SOURCE = 4;
    public static final int REQ_HEAD_TRACKING_START = 5;
    public static final int REQ_HEAD_TRACKING_STOP = 6;
    public static final int REQ_CLAIM_OWNERSHIP = 7;
    public static final int REQ_RELEASE_OWNERSHIP = 8;
    public static final int REQ_TONE_CONFIG_ENABLE = 9;
    public static final int REQ_CAPABILITIES = 10;
    public static final int REQ_NOTIFICATIONS = 11;
    public static final int REQ_FEATURE_FLAGS = 12;

    public static final int EAR_UNKNOWN = 0;
    public static final int EAR_BOTH_IN = 1;
    public static final int EAR_ONE_IN = 2;
    public static final int EAR_NONE_IN = 3;

    // ---- small value types -------------------------------------------------
    public static final class Step {
        public final long delayMs;
        public final byte[] frame;

        public Step(long delayMs, byte[] frame) {
            this.delayMs = delayMs;
            this.frame = frame;
        }
    }

    public static final class LogEntry {
        public final long at;
        public final boolean outgoing;
        public final int len;
        public final String hex;

        LogEntry(long at, boolean outgoing, int len, String hex) {
            this.at = at;
            this.outgoing = outgoing;
            this.len = len;
            this.hex = hex;
        }
    }

    // ---- events ------------------------------------------------------------
    public interface Event {
    }

    public static final class LinkEvent implements Event {
        public final String kind;
        public final int status, major, minor;
        public final long features;

        public LinkEvent(String kind, int status, int major, int minor, long features) {
            this.kind = kind;
            this.status = status;
            this.major = major;
            this.minor = minor;
            this.features = features;
        }
    }

    public static final class BatteryEvent implements Event {
    }

    public static final class EarEvent implements Event {
        public final int primary, secondary;
        public final String previous; // null for the first report
        public final String summary;  // bothIn / oneIn / noneIn
        public final String action;   // "play" / "pause" / null

        public EarEvent(int primary, int secondary, String previous, String summary, String action) {
            this.primary = primary;
            this.secondary = secondary;
            this.previous = previous;
            this.summary = summary;
            this.action = action;
        }
    }

    public static final class ListeningModeEvent implements Event {
        public final int mode;

        public ListeningModeEvent(int mode) {
            this.mode = mode;
        }
    }

    public static final class ConversationEvent implements Event {
        public final Integer level;
        public final Boolean speaking;

        public ConversationEvent(Integer level, Boolean speaking) {
            this.level = level;
            this.speaking = speaking;
        }
    }

    public static final class StemPressEvent implements Event {
        public final int kind, bud;

        public StemPressEvent(int kind, int bud) {
            this.kind = kind;
            this.bud = bud;
        }
    }

    public static final class InfoEvent implements Event {
    }

    public static final class MagicKeysEvent implements Event {
    }

    public static final class ConnectedDevicesEvent implements Event {
    }

    public static final class AudioSourceEvent implements Event {
        public final byte[] mac;
        public final int status;

        public AudioSourceEvent(byte[] mac, int status) {
            this.mac = mac;
            this.status = status;
        }
    }

    public static final class OwnershipEvent implements Event {
        public final boolean owns;

        public OwnershipEvent(boolean owns) {
            this.owns = owns;
        }
    }

    public static final class HeadTrackingEvent implements Event {
        public final Messages.HeadSample sample;

        public HeadTrackingEvent(Messages.HeadSample sample) {
            this.sample = sample;
        }
    }

    public static final class ToneEvent implements Event {
    }

    public static final class EqEvent implements Event {
    }

    public static final class CapabilitiesEvent implements Event {
    }

    public static final class SmartRoutingEvent implements Event {
        public final byte[] target;
        public final String text;
        public final boolean releaseOwnership;
        public final boolean showNearby;
        public final boolean reversed;

        public SmartRoutingEvent(byte[] target, String text) {
            this.target = target;
            this.text = text;
            this.releaseOwnership = text.contains("SetOwnershipToFalse");
            this.showNearby = text.contains("ShowNearbyUI");
            this.reversed = text.contains("ReverseBannerTapped");
        }
    }

    public static final class ControlEvent implements Event {
        public final int id;
        public final byte[] value;

        public ControlEvent(int id, byte[] value) {
            this.id = id;
            this.value = value;
        }
    }

    public static final class UnknownEvent implements Event {
        public final int type;
        public final String bodyHex;

        public UnknownEvent(int type, String bodyHex) {
            this.type = type;
            this.bodyHex = bodyHex;
        }
    }

    public static final class UnknownFrameEvent implements Event {
        public final int kind, service;

        public UnknownFrameEvent(int kind, int service) {
            this.kind = kind;
            this.service = service;
        }
    }

    public static final class UndecodableEvent implements Event {
        public final String hex;

        public UndecodableEvent(String hex) {
            this.hex = hex;
        }
    }

    // ---- device state ------------------------------------------------------
    public static final class State {
        public Messages.BatteryEntry batterySingle, batteryLeft, batteryRight, batteryCase;
        public boolean hasEar;
        public int earPrimary, earSecondary;
        public final Map<Integer, byte[]> controls = new LinkedHashMap<>();
        public List<String> infoFields; // null until Information arrives
        public Integer conversationLevel;
        public final List<Messages.MagicKey> keys = new ArrayList<>();
        public final List<Messages.ConnectedDevice> connectedDevices = new ArrayList<>();
        public byte[] audioSourceMac;
        public int audioSourceStatus = -1;
        public Boolean ownsConnection;
        public boolean hasPme;
        public boolean pmePhone, pmeMedia;
        public float[] pmeEq = new float[8];
        public boolean hasEq;
        public int eqState, eqLow, eqMid, eqHigh;
        public final List<Messages.Capability> capabilities = new ArrayList<>();
        public String renamedTo;
        public int unknownPackets;
        /** Epoch ms of the last real AACP battery readback; 0 when unknown. */
        public long batteryAt;
        /** Source of the last real AACP battery readback; UNKNOWN when none. */
        public BatteryStamp.Source batterySource = BatteryStamp.Source.UNKNOWN;

        public State copy() {
            State s = new State();
            s.batterySingle = batterySingle == null ? null : batterySingle.copy();
            s.batteryLeft = batteryLeft == null ? null : batteryLeft.copy();
            s.batteryRight = batteryRight == null ? null : batteryRight.copy();
            s.batteryCase = batteryCase == null ? null : batteryCase.copy();
            s.hasEar = hasEar;
            s.earPrimary = earPrimary;
            s.earSecondary = earSecondary;
            for (Map.Entry<Integer, byte[]> e : controls.entrySet()) s.controls.put(e.getKey(), e.getValue().clone());
            s.infoFields = infoFields == null ? null : new ArrayList<>(infoFields);
            s.conversationLevel = conversationLevel;
            for (Messages.MagicKey k : keys) s.keys.add(new Messages.MagicKey(k.type, k.key.clone()));
            for (Messages.ConnectedDevice d : connectedDevices) {
                s.connectedDevices.add(new Messages.ConnectedDevice(d.mac.clone(), d.info1, d.info2));
            }
            s.audioSourceMac = audioSourceMac == null ? null : audioSourceMac.clone();
            s.audioSourceStatus = audioSourceStatus;
            s.ownsConnection = ownsConnection;
            s.hasPme = hasPme;
            s.pmePhone = pmePhone;
            s.pmeMedia = pmeMedia;
            s.pmeEq = pmeEq.clone();
            s.hasEq = hasEq;
            s.eqState = eqState;
            s.eqLow = eqLow;
            s.eqMid = eqMid;
            s.eqHigh = eqHigh;
            for (Messages.Capability c : capabilities) s.capabilities.add(new Messages.Capability(c.id, c.value));
            s.renamedTo = renamedTo;
            s.unknownPackets = unknownPackets;
            s.batteryAt = batteryAt;
            s.batterySource = batterySource;
            return s;
        }

        public byte[] control(int id) {
            byte[] v = controls.get(id);
            return v == null ? null : v.clone();
        }

        public Boolean toggle(int id) {
            byte[] raw = controls.get(id);
            if (raw == null || raw.length == 0) return null;
            if (id == Controls.PPE_TOGGLE_CONFIG) {
                // AirPods Pro 3 encodes Hearing Protection as a plain bool (1=on, 0=off).
                return (raw[0] & 0xFF) == 1;
            }
            return Controls.parseToggle(raw);
        }

        public Integer byteValue(int id) {
            byte[] v = controls.get(id);
            return v == null ? null : (v[0] & 0xFF);
        }

        public Integer intValue(int id) {
            return byteValue(id);
        }

        /** Listening-mode byte, or 0 when the accessory has not reported one. */
        public int listeningMode() {
            Integer v = byteValue(Controls.LISTENING_MODE);
            return v == null ? 0 : v;
        }

        /** Enabled modes bitmask for the long-press cycle; all modes until reported. */
        public int listeningModeSet() {
            Integer v = byteValue(Controls.LISTENING_MODE_CONFIGS);
            return v == null ? Controls.LISTENING_MODE_ALL : (v & 0x0F);
        }

        public String infoField(int idx) {
            if (infoFields == null || idx < 0 || idx >= infoFields.size()) return null;
            return infoFields.get(idx);
        }

        public String name() {
            if (renamedTo != null) return renamedTo;
            String n = infoField(0);
            return n == null || n.isEmpty() ? "AirPods" : n;
        }

        public String modelNumber() {
            return infoField(1);
        }

        public Models.Model model() {
            return Models.byModelNumber(modelNumber());
        }

        public boolean supports(String capability) {
            Models.Model m = model();
            return m != null && m.has(capability);
        }

        public String serialNumber() {
            return infoField(3);
        }

        public String firmwareVersion() {
            return infoField(4);
        }

        public byte[] irk() {
            return Messages.findKeyBytes(keys, Messages.MAGIC_KEY_IRK);
        }

        public byte[] encKey() {
            return Messages.findKeyBytes(keys, Messages.MAGIC_KEY_ENC_KEY);
        }

        public boolean hasBattery() {
            return batterySingle != null || batteryLeft != null || batteryRight != null || batteryCase != null;
        }

        /** Lower of the two buds, or the over-ear reading; -1 when unknown. */
        public int headlineBattery() {
            if (batteryLeft != null && batteryRight != null) return Math.min(batteryLeft.level, batteryRight.level);
            if (batteryLeft != null) return batteryLeft.level;
            if (batteryRight != null) return batteryRight.level;
            if (batterySingle != null) return batterySingle.level;
            return -1;
        }

        public String earSummary() {
            return Session.earSummary(hasEar, earPrimary, earSecondary);
        }
    }

    // ---- session -----------------------------------------------------------
    public State state = new State();
    public boolean claimOwnershipOnStart = true;
    private final Deque<LogEntry> log = new ArrayDeque<>();

    /** Frames to send after the channel opens. */
    public List<Step> startupSteps() {
        final long ALL = 0xFFFFFFFFL;
        byte[] handshake = Frames.handshake().encode();
        byte[] flags = Frames.message(Messages.featureFlags(Messages.DEFAULT_FEATURE_FLAGS)).encode();
        byte[] notifications = Frames.message(Messages.notificationFilter(ALL)).encode();
        byte[] keys = Frames.message(Messages.magicKeysRequest(Messages.MAGIC_KEY_IRK | Messages.MAGIC_KEY_ENC_KEY)).encode();
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(0, handshake.clone()));
        steps.add(new Step(60, flags));
        steps.add(new Step(60, notifications.clone()));
        steps.add(new Step(60, keys.clone()));
        steps.add(new Step(240, handshake.clone()));
        steps.add(new Step(200, flags));
        steps.add(new Step(200, notifications.clone()));
        steps.add(new Step(200, Frames.message(Messages.selectiveSpeechListeningEnable()).encode()));
        steps.add(new Step(200, keys));
        if (claimOwnershipOnStart) steps.add(new Step(200, ownershipFrame(true)));
        steps.add(new Step(3000, handshake));
        steps.add(new Step(200, flags));
        steps.add(new Step(200, notifications));
        for (Step step : steps) logPacket(true, step.frame);
        return steps;
    }

    public List<Event> ingest(byte[] sdu) {
        List<Event> events = new ArrayList<>();
        logPacket(false, sdu);
        Frames.Batch batch;
        try {
            batch = Frames.decodeAll(sdu);
        } catch (Throwable t) {
            events.add(new UndecodableEvent(Bytes.hex(sdu)));
            return events;
        }
        for (Frames.Frame frame : batch.frames) {
            try {
                handleFrame(frame, events);
            } catch (Throwable t) {
                events.add(new UndecodableEvent("frame:" + t.getClass().getSimpleName()));
            }
        }
        if (batch.frames.isEmpty() || batch.used < sdu.length) {
            events.add(new UndecodableEvent(Bytes.hex(Arrays.copyOfRange(sdu, batch.used, sdu.length))));
        }
        return events;
    }

    private void handleFrame(Frames.Frame frame, List<Event> events) {
        switch (frame.kind) {
            case Frames.KIND_MESSAGE:
                handleMessage(frame.message, events);
                break;
            case Frames.KIND_CONNECT:
                events.add(new LinkEvent("connect", 0, frame.major, frame.minor, frame.features));
                break;
            case Frames.KIND_CONNECT_RESPONSE:
                events.add(new LinkEvent("connectResponse", frame.status, frame.major, frame.minor, frame.features));
                break;
            case Frames.KIND_DISCONNECT:
                events.add(new LinkEvent("disconnect", frame.status, 0, 0, 0));
                break;
            case Frames.KIND_DISCONNECT_RESPONSE:
                events.add(new LinkEvent("disconnectResponse", frame.status, 0, 0, 0));
                break;
            default: {
                Frames.Frame f = frame;
                events.add(new UnknownFrameEvent(f.unknownKind != 0 ? f.unknownKind : f.kind, f.unknownService));
                break;
            }
        }
    }

    private void handleMessage(Messages.Message msg, List<Event> events) {
        if (msg instanceof Messages.CapabilitiesMsg) {
            state.capabilities.clear();
            state.capabilities.addAll(((Messages.CapabilitiesMsg) msg).capabilities);
            events.add(new CapabilitiesEvent());
        } else if (msg instanceof Messages.BatteryInfoMsg) {
            for (Messages.BatteryEntry e : ((Messages.BatteryInfoMsg) msg).entries) {
                switch (e.component) {
                    case 0x04: state.batteryLeft = e; break;
                    case 0x02: state.batteryRight = e; break;
                    case 0x08: state.batteryCase = e; break;
                    case 0x01: state.batterySingle = e; break;
                    default: break;
                }
            }
            events.add(new BatteryEvent());
        } else if (msg instanceof Messages.EarDetectionMsg) {
            Messages.EarDetectionMsg m = (Messages.EarDetectionMsg) msg;
            String previous = state.hasEar ? state.earSummary() : null;
            state.hasEar = true;
            state.earPrimary = m.primary;
            state.earSecondary = m.secondary;
            String summary = state.earSummary();
            Models.Model model = state.model();
            boolean overEar = model != null && ("airpodsmax".equals(model.kind) || "airpodsmaxusbc".equals(model.kind));
            events.add(new EarEvent(m.primary, m.secondary, previous, summary,
                    mediaAction(previous, summary, overEar)));
        } else if (msg instanceof Messages.ControlMsg) {
            Controls.Command cmd = ((Messages.ControlMsg) msg).command;
            state.controls.put(cmd.id, cmd.raw.clone());
            if (cmd.id == Controls.LISTENING_MODE && Controls.ListeningMode.fromByte(cmd.first()) != null) {
                events.add(new ListeningModeEvent(cmd.first()));
            }
            if (cmd.id == Controls.OWNS_CONNECTION) {
                boolean owns = cmd.first() == 1;
                state.ownsConnection = owns;
                events.add(new OwnershipEvent(owns));
            }
            events.add(new ControlEvent(cmd.id, trimValue(cmd.raw)));
        } else if (msg instanceof Messages.ConversationAwarenessMsg) {
            Messages.ConversationAwarenessMsg m = (Messages.ConversationAwarenessMsg) msg;
            state.conversationLevel = m.level;
            Boolean speaking = null;
            if (m.level != null) {
                int v = m.level;
                if (v == 1 || v == 2) speaking = Boolean.TRUE;
                else if (v == 6 || v == 8 || v == 9) speaking = Boolean.FALSE;
            }
            events.add(new ConversationEvent(m.level, speaking));
        } else if (msg instanceof Messages.StemPressMsg) {
            Messages.StemPressMsg m = (Messages.StemPressMsg) msg;
            events.add(new StemPressEvent(m.kind, m.bud));
        } else if (msg instanceof Messages.InformationMsg) {
            Messages.InformationMsg m = (Messages.InformationMsg) msg;
            if (state.renamedTo != null && state.renamedTo.equals(m.name())) {
                state.renamedTo = null; // the new name has arrived
            }
            state.infoFields = new ArrayList<>(m.fields);
            events.add(new InfoEvent());
        } else if (msg instanceof Messages.MagicKeysMsg) {
            state.keys.clear();
            state.keys.addAll(((Messages.MagicKeysMsg) msg).keys);
            events.add(new MagicKeysEvent());
        } else if (msg instanceof Messages.ConnectedDevicesMsg) {
            state.connectedDevices.clear();
            state.connectedDevices.addAll(((Messages.ConnectedDevicesMsg) msg).devices);
            events.add(new ConnectedDevicesEvent());
        } else if (msg instanceof Messages.AudioSourceMsg) {
            Messages.AudioSourceMsg m = (Messages.AudioSourceMsg) msg;
            state.audioSourceMac = m.mac.clone();
            state.audioSourceStatus = m.status;
            events.add(new AudioSourceEvent(m.mac, m.status));
        } else if (msg instanceof Messages.SmartRoutingMsg) {
            Messages.SmartRoutingMsg m = (Messages.SmartRoutingMsg) msg;
            events.add(new SmartRoutingEvent(m.mac, m.text));
        } else if (msg instanceof Messages.HeadTrackingMsg) {
            Messages.HeadTrackingMsg m = (Messages.HeadTrackingMsg) msg;
            if (m.sample != null) events.add(new HeadTrackingEvent(m.sample));
        } else if (msg instanceof Messages.PmeConfigMsg) {
            Messages.PmeConfigMsg m = (Messages.PmeConfigMsg) msg;
            state.hasPme = true;
            state.pmePhone = m.phoneEnabled;
            state.pmeMedia = m.mediaEnabled;
            state.pmeEq = m.eq.clone();
            events.add(new ToneEvent());
        } else if (msg instanceof Messages.EqMsg) {
            Messages.EqMsg m = (Messages.EqMsg) msg;
            state.hasEq = true;
            state.eqState = m.state;
            state.eqLow = m.low;
            state.eqMid = m.mid;
            state.eqHigh = m.high;
            events.add(new EqEvent());
        } else if (msg instanceof Messages.SetNotificationFilterMsg
                || msg instanceof Messages.SourceFeatureCapabilitiesMsg
                || msg instanceof Messages.RenameMsg) {
            // echoes of our own frames carry no news
        } else if (msg instanceof Messages.RequestMsg) {
            Messages.RequestMsg m = (Messages.RequestMsg) msg;
            state.unknownPackets++;
            events.add(new UnknownEvent(m.requestType, Bytes.hex(m.payload)));
        } else if (msg instanceof Messages.UnknownMsg) {
            Messages.UnknownMsg m = (Messages.UnknownMsg) msg;
            state.unknownPackets++;
            events.add(new UnknownEvent(m.messageType, Bytes.hex(m.body)));
        }
    }

    // ---- outbound commands -------------------------------------------------
    public byte[] send(Messages.Message message) {
        byte[] bytes = Frames.message(message).encode();
        logPacket(true, bytes);
        return bytes;
    }

    /** Sends a control command and mirrors it in the local state. */
    public byte[] apply(int id, int... value) {
        Controls.Command cmd = new Controls.Command(id, value);
        state.controls.put(cmd.id, cmd.raw.clone());
        return send(Messages.control(cmd));
    }

    public byte[] toggle(int id, boolean on) {
        return apply(id, on ? 1 : 2);
    }

    public byte[] request(int request) {
        switch (request) {
            case REQ_BATTERY: return send(Messages.batteryRequest());
            case REQ_EAR_DETECTION: return send(Messages.earDetectionRequest());
            case REQ_MAGIC_KEYS: return send(Messages.magicKeysRequest(Messages.MAGIC_KEY_IRK | Messages.MAGIC_KEY_ENC_KEY));
            case REQ_CONNECTED_DEVICES: return send(Messages.connectedDevicesRequest());
            case REQ_AUDIO_SOURCE: return send(Messages.audioSourceRequest());
            case REQ_HEAD_TRACKING_START: return send(Messages.headTrackingStart());
            case REQ_HEAD_TRACKING_STOP: return send(Messages.headTrackingStop());
            case REQ_CLAIM_OWNERSHIP: return setOwnership(true);
            case REQ_RELEASE_OWNERSHIP: return setOwnership(false);
            case REQ_TONE_CONFIG_ENABLE: return send(Messages.selectiveSpeechListeningEnable());
            case REQ_CAPABILITIES: return send(Messages.capabilitiesRequest());
            case REQ_NOTIFICATIONS: return send(Messages.notificationFilter(0xFFFFFFFFL));
            case REQ_FEATURE_FLAGS: return send(Messages.featureFlags(Messages.DEFAULT_FEATURE_FLAGS));
            default: return new byte[0];
        }
    }

    private byte[] setOwnership(boolean owns) {
        state.ownsConnection = owns;
        byte[] bytes = ownershipFrame(owns);
        logPacket(true, bytes);
        return bytes;
    }

    private static byte[] ownershipFrame(boolean owns) {
        return Frames.message(Messages.control(new Controls.Command(Controls.OWNS_CONNECTION, owns ? 1 : 0))).encode();
    }

    /** Renames the accessory; blank names fall back to "AirPods". */
    public byte[] rename(String name) {
        String trimmed = name == null ? "" : name.trim();
        StringBuilder sb = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < trimmed.length(); ) {
            int cp = trimmed.codePointAt(i);
            int charBytes = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + charBytes > MAX_NAME_BYTES) break;
            sb.appendCodePoint(cp);
            bytes += charBytes;
            i += Character.charCount(cp);
        }
        String finalName = sb.length() == 0 ? "AirPods" : sb.toString();
        state.renamedTo = finalName;
        return send(Messages.rename(finalName));
    }

    /** Headphone accommodation (tone): phone/media switches plus eight band gains. */
    public byte[] setTone(boolean phone, boolean media, float[] eq) {
        float[] copy = eq.length == 8 ? eq.clone() : Arrays.copyOf(eq, 8);
        state.hasPme = true;
        state.pmePhone = phone;
        state.pmeMedia = media;
        state.pmeEq = copy.clone();
        return send(Messages.pmeConfig(phone, media, copy));
    }

    /** Three-band custom equalizer; enabled switches the custom bands in. */
    public byte[] setEq(boolean enabled, int low, int mid, int high) {
        int l = Math.max(0, Math.min(100, low));
        int m = Math.max(0, Math.min(100, mid));
        int h = Math.max(0, Math.min(100, high));
        state.hasEq = true;
        state.eqState = enabled ? 2 : 1;
        state.eqLow = l;
        state.eqMid = m;
        state.eqHigh = h;
        return send(Messages.eq(state.eqState, l, m, h));
    }

    /** Drops per-connection state but keeps device identity (info, keys, pending rename). */
    public void disconnected() {
        List<String> info = state.infoFields;
        List<Messages.MagicKey> keys = new ArrayList<>(state.keys);
        String renamed = state.renamedTo;
        state = new State();
        state.infoFields = info;
        state.keys.addAll(keys);
        state.renamedTo = renamed;
    }

    /** Whether a rename is waiting for the accessory to echo the new name. */
    public String renamedTo() {
        return state.renamedTo;
    }

    // ---- packet log --------------------------------------------------------
    public List<LogEntry> packetLog(int max) {
        List<LogEntry> all = new ArrayList<>(log);
        int from = Math.max(0, all.size() - Math.max(0, max));
        return new ArrayList<>(all.subList(from, all.size()));
    }

    private void logPacket(boolean outgoing, byte[] bytes) {
        int shown = Math.min(bytes.length, LOG_HEX_LIMIT);
        String hex = Bytes.hex(Arrays.copyOf(bytes, shown));
        if (shown < bytes.length) hex += "…";
        log.addLast(new LogEntry(System.currentTimeMillis(), outgoing, bytes.length, hex));
        while (log.size() > MAX_LOG) log.removeFirst();
    }

    // ---- small helpers -----------------------------------------------------
    /** Ear summary key for a state: bothIn / oneIn / noneIn / unknown. */
    public static String earSummary(boolean hasEar, int primary, int secondary) {
        if (!hasEar) return "unknown";
        boolean p = primary == 0;
        boolean s = secondary == 0;
        if (p && s) return "bothIn";
        if (p || s) return "oneIn";
        return "noneIn";
    }

    /**
     * "play"/"pause" for an ear transition, or null when nothing should happen.
     * Matches Apple's automatic ear detection: removing either earbud pauses,
     * putting the removed bud back resumes, but removing both stops playback
     * until the user starts it again (AirPods Max resumes when put back on).
     */
    public static String mediaAction(String previous, String now) {
        return mediaAction(previous, now, false);
    }

    public static String mediaAction(String previous, String now, boolean overEar) {
        int prev = inEarCount(previous);
        int curr = inEarCount(now);
        if (prev < 0 || curr < 0) return null;
        if (prev > curr) return "pause";
        if (curr > prev) {
            // 1 -> 2: the removed bud is back. 0 -> 2 on AirPods Max: back on the head.
            if (prev == 1) return "play";
            if (overEar && prev == 0) return "play";
        }
        return null;
    }

    private static int inEarCount(String summary) {
        if ("bothIn".equals(summary)) return 2;
        if ("oneIn".equals(summary)) return 1;
        if ("noneIn".equals(summary)) return 0;
        return -1;
    }

    private static byte[] trimValue(byte[] raw) {
        int end = raw.length;
        while (end > 1 && raw[end - 1] == 0) end--;
        return Arrays.copyOf(raw, end);
    }
}
