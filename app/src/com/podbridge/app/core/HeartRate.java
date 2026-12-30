package com.podbridge.app.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * AirPods Pro 3 heart-rate transport over AACP / RTBuddy (message family 0x17).
 *
 * Heart-rate samples are not standard AACP messages: they are protobuf frames
 * that share the AACP frame header and the 0x0017 message id with head tracking.
 * A live session is enabled with four AACP 1.3 service frames, the HRM_STATE
 * control, and an RTBuddy stream-start frame carrying a 1 s sampling interval.
 * Incoming SensorDataWX reports are validated before being surfaced as BPM.
 */
public final class HeartRate {
    private HeartRate() {
    }

    public static final int LEGACY_SERVICE_ID = 19;
    public static final int HRM_STATE_CONTROL = Controls.HRM_STATE;
    public static final int MIN_BPM = 30;
    public static final int MAX_BPM = 220;
    public static final int DEFAULT_MAX_HR = 190;
    public static final int MIN_CONFIGURED_MAX_HR = 120;
    public static final int MAX_CONFIGURED_MAX_HR = 240;

    public static final int RTBUDDY_HEADER_LENGTH = 12;
    public static final int MAX_RTBUDDY_PAYLOAD = 16 * 1024;
    private static final int PREFIX_LENGTH = 10;
    private static final byte[] RTBUDDY_PREFIX = {
            0x04, 0x00, 0x04, 0x00, 0x17, 0x00,
            0x00, 0x00, 0x10, 0x00,
    };
    private static final byte[] HEART_RATE_MARKER = "HeartRateService".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HOST_HID_MARKER = "HostLibHID".getBytes(StandardCharsets.US_ASCII);

    private static final int FIELD_SEQUENCE = 1;
    private static final int FIELD_LOG_TYPE = 2;
    private static final int FIELD_SERVICE = 1;
    private static final int FIELD_SERVICE_METADATA = 2;
    private static final int FIELD_COMMAND_PAYLOAD = 3;
    private static final int[] COMMAND_FIELDS = {5, 7, 8, 9, 12};
    private static final int WIRE_VARINT = 0;
    private static final int WIRE_FIXED64 = 1;
    private static final int WIRE_LEN = 2;
    private static final int WIRE_FIXED32 = 5;
    private static final int MAX_FIELDS = 96;
    private static final int MAX_FIELD_NUMBER = 4096;
    private static final int MAX_DEPTH = 3;
    private static final int MAX_COMMANDS = 16;
    private static final int MAX_CANDIDATES = 12;
    private static final int PAYLOAD_LENGTH = 18;
    private static final int BPM_OFFSET = 1;
    private static final int TAIL_OFFSET = 15;
    private static final byte[][] STATUS_TAILS = {
            {0x10, 0x00, 0x00},
            {0x10, 0x00, (byte) 0x80},
            {0x20, 0x00, 0x00},
            {0x20, (byte) 0x80, 0x00},
            {0x20, 0x02, (byte) 0x80},
            {0x20, (byte) 0x82, (byte) 0x80},
    };

    public static final class Sample {
        public final int bpm;
        public final int sequence;
        public final long atMillis;

        public Sample(int bpm, int sequence, long atMillis) {
            this.bpm = bpm;
            this.sequence = sequence;
            this.atMillis = atMillis;
        }
    }

    public static final class DecodeResult {
        public final List<Sample> samples;
        public final boolean related;
        public final boolean metadataOnly;

        DecodeResult(List<Sample> samples, boolean related, boolean metadataOnly) {
            this.samples = samples;
            this.related = related;
            this.metadataOnly = metadataOnly;
        }

        static DecodeResult none() {
            return new DecodeResult(new ArrayList<>(), false, false);
        }
    }

    /** Per-connection heart-rate state: metadata service map, sequence counter. */
    public static final class Connection {
        private int discoveredService = -1;
        private final Set<Integer> nonHeartServices = new HashSet<>();
        private int nextSequence = 9059;

        public void reset() {
            discoveredService = -1;
            nonHeartServices.clear();
            nextSequence = 9059;
        }

        public boolean discoveredFromMetadata() {
            return discoveredService >= 0;
        }

        /** Service id to control, or -1 when metadata proved no heart-rate service exists. */
        public int serviceId() {
            if (discoveredService >= 0) return discoveredService;
            if (nonHeartServices.contains(LEGACY_SERVICE_ID)) return -1;
            return LEGACY_SERVICE_ID;
        }

        public DecodeResult process(byte[] frame) {
            List<Sample> out = new ArrayList<>();
            if (!isRtBuddyFrame(frame)) return DecodeResult.none();
            ProtoMessage top = parse(frame, RTBUDDY_HEADER_LENGTH, frame.length);
            if (top == null) return new DecodeResult(out, false, false);

            List<int[]> metadata = updateMetadata(frame, top);
            int logType = top.firstVarint(FIELD_LOG_TYPE);
            int sequence = top.firstVarint(FIELD_SEQUENCE);

            List<List<byte[]>> commands = new ArrayList<>();
            for (ProtoField f : top.fields) {
                if (f.wire != WIRE_LEN || !isCommandField(f.number) || inRanges(metadata, f)) continue;
                collectCommands(frame, f.valueStart, f.valueEnd, 0, commands);
                if (commands.size() >= MAX_COMMANDS) break;
            }
            if (commands.isEmpty()) {
                boolean metadataOnly = !metadata.isEmpty();
                return new DecodeResult(out, metadataOnly, metadataOnly);
            }
            if (logType != 1 && logType != 3) {
                return new DecodeResult(out, true, false);
            }
            for (List<byte[]> candidates : commands) {
                for (byte[] payload : candidates) {
                    if (!validPayload(payload)) continue;
                    out.add(new Sample(payload[BPM_OFFSET] & 0xFF, sequence, System.currentTimeMillis()));
                    return new DecodeResult(out, true, false);
                }
            }
            return new DecodeResult(out, true, false);
        }

        public byte[] startFrame(int serviceId) {
            return controlFrame(serviceId, 1_000_000);
        }

        public byte[] stopFrame(int serviceId) {
            return controlFrame(serviceId, 0);
        }

        private byte[] controlFrame(int serviceId, int intervalMicros) {
            if (serviceId < 1 || serviceId > 4096) return null;
            int seq = nextSequence;
            nextSequence = seq == Integer.MAX_VALUE ? 0 : seq + 1;
            byte[] setting = {
                    0x01,
                    (byte) (intervalMicros & 0xFF),
                    (byte) ((intervalMicros >>> 8) & 0xFF),
                    (byte) ((intervalMicros >>> 16) & 0xFF),
                    (byte) ((intervalMicros >>> 24) & 0xFF),
            };
            byte[] command = concat(
                    varintField(1, serviceId),
                    varintField(2, 2),
                    bytesField(3, setting));
            byte[] body = concat(
                    varintField(1, seq),
                    bytesField(8, command));
            Bytes.Writer w = new Bytes.Writer();
            w.bytes(RTBUDDY_PREFIX).u16le(body.length).bytes(body);
            return w.toByteArray();
        }

        private List<int[]> updateMetadata(byte[] frame, ProtoMessage top) {
            List<int[]> records = new ArrayList<>();
            for (ProtoField field : top.fields) {
                if (field.wire != WIRE_LEN) continue;
                ProtoMessage serviceRecord = parse(frame, field.valueStart, field.valueEnd);
                if (serviceRecord == null) continue;
                int serviceId = serviceRecord.firstVarint(FIELD_SERVICE);
                if (serviceId < 0) continue;
                List<ProtoField> metadata = new ArrayList<>();
                for (ProtoField sf : serviceRecord.fields) {
                    if (sf.number == FIELD_SERVICE_METADATA && sf.wire == WIRE_LEN) metadata.add(sf);
                }
                if (metadata.isEmpty()) continue;
                boolean heart = false;
                boolean hostHid = false;
                for (ProtoField m : metadata) {
                    if (contains(frame, m.valueStart, m.valueEnd, HEART_RATE_MARKER)) heart = true;
                    if (contains(frame, m.valueStart, m.valueEnd, HOST_HID_MARKER)) hostHid = true;
                }
                if (!heart && !hostHid) continue;
                records.add(new int[]{field.valueStart, field.valueEnd});
                if (hostHid) {
                    nonHeartServices.add(serviceId);
                    if (discoveredService == serviceId) discoveredService = -1;
                } else if (!nonHeartServices.contains(serviceId)) {
                    discoveredService = serviceId;
                }
            }
            return records;
        }

        private boolean isHeartRateService(int serviceId) {
            if (discoveredService >= 0) return serviceId == discoveredService;
            if (nonHeartServices.contains(serviceId)) return false;
            return serviceId == LEGACY_SERVICE_ID;
        }

        private void collectCommands(byte[] data, int start, int end, int depth, List<List<byte[]>> out) {
            if (depth > MAX_DEPTH || out.size() >= MAX_COMMANDS) return;
            ProtoMessage message = parse(data, start, end);
            if (message == null) return;
            Integer service = message.firstVarintOrNull(FIELD_SERVICE);
            if (service != null && isHeartRateService(service)) {
                List<byte[]> payloads = new ArrayList<>();
                for (ProtoField f : message.fields) {
                    if (f.number == FIELD_COMMAND_PAYLOAD && f.wire == WIRE_LEN && payloads.size() < MAX_CANDIDATES) {
                        collectCandidates(data, f.valueStart, f.valueEnd, 0, payloads);
                    }
                }
                out.add(payloads);
            }
            if (depth == MAX_DEPTH) return;
            for (ProtoField f : message.fields) {
                if (f.wire == WIRE_LEN && out.size() < MAX_COMMANDS) {
                    collectCommands(data, f.valueStart, f.valueEnd, depth + 1, out);
                }
            }
        }

        private void collectCandidates(byte[] data, int start, int end, int depth, List<byte[]> out) {
            if (out.size() >= MAX_CANDIDATES) return;
            if (start < 0 || end < start || end > data.length) return;
            byte[] direct = Arrays.copyOfRange(data, start, end);
            boolean duplicate = false;
            for (byte[] existing : out) {
                if (Arrays.equals(existing, direct)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) out.add(direct);
            if (depth >= MAX_DEPTH || out.size() >= MAX_CANDIDATES) return;
            ProtoMessage wrapper = parse(data, start, end);
            if (wrapper == null) return;
            for (ProtoField f : wrapper.fields) {
                if (f.wire == WIRE_LEN && out.size() < MAX_CANDIDATES) {
                    collectCandidates(data, f.valueStart, f.valueEnd, depth + 1, out);
                }
            }
        }
    }

    // ---- frame helpers shared with Frames.StreamDecoder ---------------------

    /** AACP 1.3 service connect frame: kind=0, given service, version 1.3. */
    public static byte[] connectServiceFrame(int serviceId) {
        Bytes.Writer w = new Bytes.Writer();
        w.u16le(Frames.KIND_CONNECT).u16le(serviceId & 0xFFFF).u16le(1).u16le(3).u64le(0);
        return w.toByteArray();
    }

    /** AACP capabilities request addressed to a specific service (0 or 4). */
    public static byte[] capabilitiesServiceFrame(int serviceId) {
        return new byte[]{0x04, 0x00, (byte) serviceId, 0x00, 0x01, 0x00, 0x00};
    }

    /** How many leading bytes of the RTBuddy zero-length-header prefix match at {@code start}. */
    public static int rtBuddyPrefixMatch(byte[] buf, int start, int end) {
        int available = Math.min(end - start, PREFIX_LENGTH);
        if (available <= 0) return 0;
        int i = 0;
        while (i < available && buf[start + i] == RTBUDDY_PREFIX[i]) i++;
        return i;
    }

    /** Payload length declared at offset 10, or -1 when implausible. Caller checked 12 bytes. */
    public static int rtBuddyPayloadLength(byte[] buf, int start) {
        int len = (buf[start + 10] & 0xFF) | ((buf[start + 11] & 0xFF) << 8);
        return len <= MAX_RTBUDDY_PAYLOAD ? len : -1;
    }

    public static boolean isRtBuddyFrame(byte[] frame) {
        if (frame == null || frame.length < RTBUDDY_HEADER_LENGTH) return false;
        if (rtBuddyPrefixMatch(frame, 0, frame.length) != PREFIX_LENGTH) return false;
        int len = rtBuddyPayloadLength(frame, 0);
        return len >= 0 && frame.length == RTBUDDY_HEADER_LENGTH + len;
    }

    // ---- zone model ---------------------------------------------------------

    /** UI names for zone indexes 0..5 (kept in sync with DevicePage.HR_ZONE_SHORT). */
    public static final String[] ZONE_NAMES = {"低于目标", "恢复", "耐力", "节奏", "阈值", "峰值"};

    /** 0 below target, 1 recovery, 2 endurance, 3 tempo, 4 threshold, 5 peak. */
    public static int zoneIndex(int bpm, int maxHeartRate) {
        int max = Math.max(MIN_CONFIGURED_MAX_HR, Math.min(MAX_CONFIGURED_MAX_HR, maxHeartRate));
        long percent = (long) bpm * 100L / (long) max;
        if (percent < 50) return 0;
        if (percent < 60) return 1;
        if (percent < 70) return 2;
        if (percent < 80) return 3;
        if (percent < 90) return 4;
        return 5;
    }

    public static int[] zoneDistribution(List<Sample> samples, int maxHeartRate) {
        int[] counts = new int[6];
        if (samples != null) {
            for (Sample s : samples) {
                if (s != null) counts[zoneIndex(s.bpm, maxHeartRate)]++;
            }
        }
        return counts;
    }

    /** One-line zone distribution, e.g. "恢复 25% · 耐力 25% · 节奏 25% · 阈值 25%"; "" when no samples. */
    public static String zoneSummary(List<Sample> samples, int maxHeartRate) {
        int[] counts = zoneDistribution(samples, maxHeartRate);
        int total = 0;
        for (int c : counts) total += c;
        if (total == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int z = 0; z < ZONE_NAMES.length; z++) {
            if (counts[z] == 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(ZONE_NAMES[z]).append(' ').append(Math.round(counts[z] * 100f / total)).append('%');
        }
        return sb.toString();
    }

    // ---- protobuf mini-parser ----------------------------------------------

    private static final class ProtoField {
        final int number;
        final int wire;
        final long varint;
        final int valueStart;
        final int valueEnd;

        ProtoField(int number, int wire, long varint, int valueStart, int valueEnd) {
            this.number = number;
            this.wire = wire;
            this.varint = varint;
            this.valueStart = valueStart;
            this.valueEnd = valueEnd;
        }
    }

    private static final class ProtoMessage {
        final List<ProtoField> fields = new ArrayList<>();

        /** First varint value of the given field, or -1. */
        int firstVarint(int number) {
            for (ProtoField f : fields) {
                if (f.number == number && f.wire == WIRE_VARINT) return (int) f.varint;
            }
            return -1;
        }

        Integer firstVarintOrNull(int number) {
            for (ProtoField f : fields) {
                if (f.number == number && f.wire == WIRE_VARINT) return (int) f.varint;
            }
            return null;
        }
    }

    private static ProtoMessage parse(byte[] data, int start, int end) {
        if (data == null || start < 0 || end < start || end > data.length) return null;
        ProtoMessage msg = new ProtoMessage();
        int i = start;
        while (i < end) {
            if (msg.fields.size() >= MAX_FIELDS) return null;
            Varint key = varint(data, i, end);
            if (key == null) return null;
            i = key.next;
            long fn = key.value >>> 3;
            if (fn <= 0 || fn > MAX_FIELD_NUMBER) return null;
            int fieldNumber = (int) fn;
            int wire = (int) (key.value & 0x07);
            switch (wire) {
                case WIRE_VARINT: {
                    Varint v = varint(data, i, end);
                    if (v == null) return null;
                    msg.fields.add(new ProtoField(fieldNumber, wire, v.value, i, v.next));
                    i = v.next;
                    break;
                }
                case WIRE_FIXED64: {
                    if (end - i < 8) return null;
                    msg.fields.add(new ProtoField(fieldNumber, wire, 0, i, i + 8));
                    i += 8;
                    break;
                }
                case WIRE_LEN: {
                    Varint len = varint(data, i, end);
                    if (len == null || len.value < 0 || len.value > end - len.next) return null;
                    int valueEnd = len.next + (int) len.value;
                    msg.fields.add(new ProtoField(fieldNumber, wire, 0, len.next, valueEnd));
                    i = valueEnd;
                    break;
                }
                case WIRE_FIXED32: {
                    if (end - i < 4) return null;
                    msg.fields.add(new ProtoField(fieldNumber, wire, 0, i, i + 4));
                    i += 4;
                    break;
                }
                default:
                    return null;
            }
        }
        return msg;
    }

    private static final class Varint {
        final long value;
        final int next;

        Varint(long value, int next) {
            this.value = value;
            this.next = next;
        }
    }

    private static Varint varint(byte[] data, int start, int end) {
        long value = 0;
        int shift = 0;
        int i = start;
        while (i < end && shift < 64) {
            int b = data[i++] & 0xFF;
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return new Varint(value, i);
            shift += 7;
        }
        return null;
    }

    private static boolean isCommandField(int number) {
        for (int f : COMMAND_FIELDS) if (f == number) return true;
        return false;
    }

    private static boolean inRanges(List<int[]> ranges, ProtoField field) {
        for (int[] r : ranges) {
            if (field.valueStart >= r[0] && field.valueEnd <= r[1]) return true;
        }
        return false;
    }

    private static boolean validPayload(byte[] payload) {
        if (payload == null || payload.length != PAYLOAD_LENGTH) return false;
        int bpm = payload[BPM_OFFSET] & 0xFF;
        if (bpm < MIN_BPM || bpm > MAX_BPM) return false;
        for (byte[] tail : STATUS_TAILS) {
            boolean match = true;
            for (int i = 0; i < tail.length; i++) {
                if (payload[TAIL_OFFSET + i] != tail[i]) {
                    match = false;
                    break;
                }
            }
            if (match) return true;
        }
        return false;
    }

    private static boolean contains(byte[] haystack, int start, int end, byte[] needle) {
        if (needle.length == 0) return true;
        if (start < 0 || end > haystack.length || start > end || end - start < needle.length) return false;
        outer:
        for (int i = start; i <= end - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    // ---- protobuf encoding helpers -----------------------------------------

    private static byte[] varintField(int fieldNumber, long value) {
        Bytes.Writer w = new Bytes.Writer();
        w.bytes(encodeVarint(((long) fieldNumber << 3)));
        w.bytes(encodeVarint(value));
        return w.toByteArray();
    }

    private static byte[] bytesField(int fieldNumber, byte[] value) {
        Bytes.Writer w = new Bytes.Writer();
        w.bytes(encodeVarint(((long) fieldNumber << 3) | 2));
        w.bytes(encodeVarint(value.length));
        w.bytes(value);
        return w.toByteArray();
    }

    private static byte[] encodeVarint(long value) {
        byte[] tmp = new byte[10];
        int n = 0;
        long remaining = value;
        do {
            int b = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (remaining != 0) b |= 0x80;
            tmp[n++] = (byte) b;
        } while (remaining != 0);
        return Arrays.copyOf(tmp, n);
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }
}
