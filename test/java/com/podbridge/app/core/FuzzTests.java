package com.podbridge.app.core;

import java.util.Arrays;
import java.util.Random;

/**
 * Pure-Java random-byte tester for the protocol parsers (2.6.1, see BUILD_RESEARCH.md).
 *
 * <p>Zero dependencies: feeds random, mutated and structured-junk bytes into every
 * pure parsing entry point and asserts the invariants each parser documents —
 * no uncaught exceptions, no dead ends (bounded inputs), and output ranges kept
 * (bpm 0..255, Fast Pair levels -1 or 0..100, hearing bands 0..120 with 2x8 shape,
 * OTA offsets within MAX_FIRMWARE_BYTES). The seed is fixed so a failure is
 * reproducible; on violation the offending input is printed as hex and the exit
 * code is 1.</p>
 *
 * <p>Run via {@code FUZZ=1 ./test.sh} (optionally {@code FUZZ_ROUNDS=N}); not part
 * of the default test run. HearingLog.decode additionally accepts
 * IllegalArgumentException (malformed JSON is expected input) and, because the
 * reference parser is recursive descent, StackOverflowError on pathologically
 * nested junk.</p>
 */
public final class FuzzTests {
    private static final long SEED = 0x5A2BED26L;
    private static int invocations;

    private FuzzTests() {
    }

    public static void main(String[] args) {
        int rounds = 2000;
        if (args.length > 0) {
            try {
                rounds = Math.max(1, Integer.parseInt(args[0]));
            } catch (NumberFormatException ignored) {
            }
        }
        Random rng = new Random(SEED);
        fuzzHeartRate(rng, rounds);
        fuzzFastPair(rng, rounds);
        fuzzThirdPartyInfo(rng, rounds);
        fuzzHearingLog(rng, rounds);
        fuzzXiaomiOta(rng, rounds);
        fuzzAutomation(rng, rounds);
        System.out.println("fuzz OK: " + rounds + " rounds per target, "
                + invocations + " invocations, seed 0x" + Long.toHexString(SEED));
    }

    // ---- targets -------------------------------------------------------------

    private static void fuzzHeartRate(Random rng, int rounds) {
        final String target = "HeartRate.Connection.process";
        byte[] prefix = {0x04, 0x00, 0x04, 0x00, 0x17, 0x00, 0x00, 0x00, 0x10, 0x00};
        byte[][] seeds = {
                rtBuddyFrame(rng, prefix, protoJunk(rng, 24)),
                rtBuddyFrame(rng, prefix, protoJunk(rng, 40)),
                HeartRate.connectServiceFrame(19),
                new byte[0],
        };
        for (int r = 0; r < rounds; r++) {
            HeartRate.Connection conn = new HeartRate.Connection();
            byte[] frame = rng.nextInt(4) == 0 ? mutate(rng, seeds[rng.nextInt(seeds.length)])
                    : rtBuddyFrame(rng, prefix, protoJunk(rng, rng.nextInt(48)));
            try {
                invocations++;
                HeartRate.DecodeResult res = conn.process(frame);
                check(res != null, target, frame, "null result");
                check(res.samples != null, target, frame, "null samples");
                check(res.samples.size() <= 1, target, frame, "more than one sample");
                for (HeartRate.Sample s : res.samples) {
                    check(s != null && s.bpm >= 0 && s.bpm <= 255, target, frame, "bpm out of range");
                }
                int svc = conn.serviceId();
                check(svc == -1 || svc >= 0, target, frame, "serviceId out of range");
                conn.discoveredFromMetadata();
                conn.reset();
                conn.serviceId();
                // frame helpers must never throw on arbitrary buffers
                if (frame.length >= 12) {
                    int plen = HeartRate.rtBuddyPayloadLength(frame, 0);
                    check(plen == -1 || (plen >= 0 && plen <= HeartRate.MAX_RTBUDDY_PAYLOAD),
                            target, frame, "payload length out of range");
                }
                HeartRate.rtBuddyPrefixMatch(frame, 0, frame.length);
                HeartRate.isRtBuddyFrame(frame);
                int sid = rng.nextInt(6000);
                byte[] start = conn.startFrame(sid);
                byte[] stop = conn.stopFrame(sid);
                if (sid < 1 || sid > 4096) {
                    check(start == null && stop == null, target, frame, "control frame for invalid service");
                } else {
                    check(start != null && start.length >= HeartRate.RTBUDDY_HEADER_LENGTH
                            && stop != null && stop.length >= HeartRate.RTBUDDY_HEADER_LENGTH,
                            target, frame, "short control frame");
                }
            } catch (Throwable t) {
                fail(target, frame, t);
            }
        }
    }

    private static void fuzzFastPair(Random rng, int rounds) {
        final String target = "FastPair.parse";
        byte[] capture = {0x00, 0x40, 0x00, 0x08, 0x69, (byte) 0x80, 0x21,
                (byte) 0xce, 0x7a, 0x33, (byte) 0xff, 0x55, 0x5a};
        for (int r = 0; r < rounds; r++) {
            byte[] data = rng.nextInt(3) == 0 ? mutate(rng, capture) : randomBytes(rng, 24);
            try {
                invocations++;
                FastPair.Battery b = FastPair.parse(data);
                if (b != null) {
                    check(b.levels != null && b.charging != null
                            && b.levels.length == b.charging.length, target, data, "shape mismatch");
                    for (int level : b.levels) {
                        check(level == -1 || (level >= 0 && level <= 100), target, data, "level out of range");
                    }
                    String label = FastPair.describe(b);
                    check(label != null, target, data, "null describe");
                }
            } catch (Throwable t) {
                fail(target, data, t);
            }
        }
    }

    private static void fuzzThirdPartyInfo(Random rng, int rounds) {
        final String target = "ThirdPartyInfo";
        for (int r = 0; r < rounds; r++) {
            byte[] value = randomBytes(rng, 8);
            try {
                invocations++;
                ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(value);
                if (s != null) {
                    check(s.level == -1 || (s.level >= 0 && s.level <= 100), target, value, "level out of range");
                    String label = ThirdPartyInfo.describe(s);
                    check(label != null, target, value, "null describe");
                }
                String hex = ThirdPartyInfo.hex(value);
                check(hex != null && hex.length() == value.length * 2, target, value, "hex length");
                ThirdPartyInfo.cleanDis(randomString(rng, 16, true));
            } catch (Throwable t) {
                fail(target, value, t);
            }
        }
    }

    private static void fuzzHearingLog(Random rng, int rounds) {
        final String target = "HearingLog.decode";
        for (int r = 0; r < rounds; r++) {
            String json;
            int pick = rng.nextInt(3);
            if (pick == 0) {
                json = randomString(rng, 64, false); // pure random chars
            } else if (pick == 1) {
                json = structuredHearingJson(rng);
                if (rng.nextInt(2) == 0) json = json.substring(0, rng.nextInt(json.length() + 1));
            } else {
                json = randomString(rng, 48, false);
            }
            try {
                invocations++;
                java.util.List<HearingLog.Record> records = null;
                try {
                    records = HearingLog.decode(json);
                } catch (IllegalArgumentException expected) {
                    // malformed JSON is expected input, not a bug
                } catch (StackOverflowError expected) {
                    // recursive-descent reference parser on pathological nesting
                }
                if (records != null) {
                    check(records.size() <= HearingLog.MAX_RECORDS, target, json, "too many records");
                    for (HearingLog.Record rec : records) {
                        check(rec != null && rec.at >= 0 && rec.device != null, target, json, "record shape");
                        check(rec.bands != null && rec.bands.length == 2
                                && rec.bands[0].length == HearingLog.BANDS
                                && rec.bands[1].length == HearingLog.BANDS, target, json, "bands shape");
                        for (int[] ear : rec.bands) {
                            for (int v : ear) {
                                check(v >= 0 && v <= 120, target, json, "band out of range");
                            }
                        }
                    }
                }
                // round trip: generated records survive encode -> decode unchanged
                HearingLog.Record made = randomRecord(rng);
                java.util.List<HearingLog.Record> back =
                        HearingLog.decode(HearingLog.encode(Arrays.asList(made)));
                check(back.size() == 1, target, "roundtrip", "round trip size");
                HearingLog.Record got = back.get(0);
                check(got.at == made.at && got.device.equals(made.device)
                        && Arrays.deepEquals(got.bands, made.bands), target, "roundtrip", "round trip mismatch");
            } catch (Throwable t) {
                fail(target, json, t);
            }
        }
    }

    private static void fuzzXiaomiOta(Random rng, int rounds) {
        final String target = "XiaomiOta";
        for (int r = 0; r < rounds; r++) {
            byte[] body = randomBytes(rng, 12);
            try {
                invocations++;
                XiaomiOta.FileFlag flag = XiaomiOta.parseFileFlag(body);
                if (flag != null) {
                    check(flag.offset >= 0 && flag.length >= 0
                            && flag.offset + flag.length <= XiaomiOta.MAX_FIRMWARE_BYTES
                            && flag.length <= XiaomiOta.MAX_BLOCK_BYTES, target, body, "file flag range");
                }
                XiaomiOta.BlockRequest req = XiaomiOta.parseBlockRequest(body);
                if (req != null) {
                    check(req.offset >= 0 && req.length >= 0
                            && req.offset + req.length <= XiaomiOta.MAX_FIRMWARE_BYTES
                            && req.length <= XiaomiOta.MAX_BLOCK_BYTES, target, body, "block request range");
                }
                long total = XiaomiOta.parseContentSize(body);
                check(total == -1 || (total > 0 && total <= XiaomiOta.MAX_FIRMWARE_BYTES),
                        target, body, "content size range");
                XiaomiOta.canUpdateReason(rng.nextInt());
                XiaomiOta.statusReason(rng.nextInt());
                int off = rng.nextInt(16) - 4;
                XiaomiOta.u32be(body, off);
                XiaomiOta.u16be(body, off);
            } catch (Throwable t) {
                fail(target, body, t);
            }
        }
    }

    private static void fuzzAutomation(Random rng, int rounds) {
        final String target = "Automation";
        String[] seeds = {Automation.CONNECT_LAST, Automation.DISCONNECT, Automation.CYCLE_LISTENING_MODE};
        for (int r = 0; r < rounds; r++) {
            String action = rng.nextInt(3) == 0 ? mutateString(rng, seeds[rng.nextInt(seeds.length)])
                    : randomString(rng, 40, true);
            try {
                invocations++;
                Automation.isSupported(action);
                String label = Automation.describe(action);
                check(label != null, target, action, "null describe");
                check(Automation.isSupported(action) == !label.isEmpty(), target, action,
                        "allow-list disagrees with describe");
            } catch (Throwable t) {
                fail(target, action, t);
            }
        }
    }

    // ---- generators ----------------------------------------------------------

    /** RTBuddy frame: 10-byte prefix + u16le payload length + payload (keeps isRtBuddyFrame true). */
    private static byte[] rtBuddyFrame(Random rng, byte[] prefix, byte[] payload) {
        byte[] frame = new byte[HeartRate.RTBUDDY_HEADER_LENGTH + payload.length];
        System.arraycopy(prefix, 0, frame, 0, prefix.length);
        frame[10] = (byte) (payload.length & 0xFF);
        frame[11] = (byte) ((payload.length >>> 8) & 0xFF);
        System.arraycopy(payload, 0, frame, HeartRate.RTBUDDY_HEADER_LENGTH, payload.length);
        return frame;
    }

    /** Proto-ish junk: random bytes plus the metadata markers and LEN-tagged chunks. */
    private static byte[] protoJunk(Random rng, int len) {
        byte[] out = new byte[len];
        rng.nextBytes(out);
        if (rng.nextBoolean()) {
            byte[] marker = rng.nextBoolean() ? "HeartRateService".getBytes() : "HostLibHID".getBytes();
            if (marker.length <= len) { // "HeartRateService" is 16 bytes
                int span = len - marker.length;
                int at = span > 0 ? rng.nextInt(span + 1) : 0;
                System.arraycopy(marker, 0, out, at, marker.length);
            }
        }
        if (len >= 20 && rng.nextBoolean()) {
            // LEN-tagged field (0x0A/0x1A/0x22) followed by an 18-byte command-shaped chunk
            int at = rng.nextInt(len - 19);
            out[at] = new byte[]{0x0A, 0x1A, 0x22}[rng.nextInt(3)];
            out[at + 1] = 18;
            for (int i = 0; i < 18; i++) out[at + 2 + i] = (byte) rng.nextInt(256);
        }
        return out;
    }

    private static String structuredHearingJson(Random rng) {
        StringBuilder sb = new StringBuilder("{\"records\":[");
        int n = rng.nextInt(3);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"at\":").append(rng.nextLong() & 0xFFFFFFFFFFL)
                    .append(",\"device\":\"dev").append(rng.nextInt(100))
                    .append("\",\"left\":[");
            for (int b = 0; b < HearingLog.BANDS; b++) {
                if (b > 0) sb.append(',');
                sb.append(rng.nextInt(140) - 10);
            }
            sb.append("],\"right\":[");
            for (int b = 0; b < HearingLog.BANDS; b++) {
                if (b > 0) sb.append(',');
                sb.append(rng.nextInt(140) - 10);
            }
            sb.append("]}");
        }
        return sb.append("]}").toString();
    }

    private static HearingLog.Record randomRecord(Random rng) {
        int[][] bands = new int[2][HearingLog.BANDS];
        for (int[] ear : bands) Arrays.fill(ear, rng.nextInt(140) - 10);
        // device alphabet: printable ASCII without quote/backslash so escape/parse round-trips
        StringBuilder dev = new StringBuilder();
        int len = rng.nextInt(12);
        for (int i = 0; i < len; i++) {
            char c;
            do {
                c = (char) (0x20 + rng.nextInt(0x5F));
            } while (c == '"' || c == '\\');
            dev.append(c);
        }
        return new HearingLog.Record(rng.nextLong() & 0xFFFFFFFFFFL, dev.toString(), bands);
    }

    private static byte[] randomBytes(Random rng, int maxLen) {
        byte[] out = new byte[rng.nextInt(maxLen + 1)];
        rng.nextBytes(out);
        return out;
    }

    /** 1–3 random mutations: flip bytes, truncate, insert or drop bytes. */
    private static byte[] mutate(Random rng, byte[] src) {
        byte[] out = src.clone();
        int ops = 1 + rng.nextInt(3);
        for (int i = 0; i < ops && out.length > 0; i++) {
            int op = rng.nextInt(4);
            if (op == 0) {
                out[rng.nextInt(out.length)] = (byte) rng.nextInt(256);
            } else if (op == 1) {
                out = Arrays.copyOf(out, rng.nextInt(out.length));
            } else if (op == 2) {
                byte[] grown = new byte[out.length + 1 + rng.nextInt(8)];
                System.arraycopy(out, 0, grown, 0, out.length);
                rng.nextBytes(grown);
                out = grown;
            } else {
                int at = rng.nextInt(out.length);
                byte[] shrunk = new byte[out.length - 1];
                System.arraycopy(out, 0, shrunk, 0, at);
                System.arraycopy(out, at + 1, shrunk, at, out.length - at - 1);
                out = shrunk;
            }
        }
        return out;
    }

    private static String randomString(Random rng, int maxLen, boolean printable) {
        StringBuilder sb = new StringBuilder();
        int len = rng.nextInt(maxLen + 1);
        for (int i = 0; i < len; i++) {
            if (printable) sb.append((char) (0x20 + rng.nextInt(0x5F)));
            else sb.append((char) rng.nextInt(0x100));
        }
        return sb.toString();
    }

    private static String mutateString(Random rng, String src) {
        char[] chars = src.toCharArray();
        int ops = 1 + rng.nextInt(3);
        for (int i = 0; i < ops && chars.length > 0; i++) {
            int op = rng.nextInt(3);
            if (op == 0) chars[rng.nextInt(chars.length)] = (char) (0x20 + rng.nextInt(0x5F));
            else if (op == 1) chars = Arrays.copyOf(chars, rng.nextInt(chars.length));
            else {
                char[] grown = new char[chars.length + 1];
                System.arraycopy(chars, 0, grown, 0, chars.length);
                grown[chars.length] = (char) (0x20 + rng.nextInt(0x5F));
                chars = grown;
            }
        }
        return new String(chars);
    }

    // ---- reporting -----------------------------------------------------------

    private static void check(boolean condition, String target, Object input, String problem) {
        if (!condition) fail(target, input, new IllegalStateException(problem));
    }

    private static void fail(String target, Object input, Throwable t) {
        System.err.println("FUZZ FAILURE in " + target);
        System.err.println("input: " + (input instanceof byte[] ? hex((byte[]) input) : String.valueOf(input)));
        t.printStackTrace();
        System.exit(1);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
        return sb.toString();
    }
}