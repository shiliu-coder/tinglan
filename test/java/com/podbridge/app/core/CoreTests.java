package com.podbridge.app.core;

import static com.podbridge.app.core.CapabilityMatrix.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Desktop test suite for the pure-Java protocol core (no Android classes needed). */
public final class CoreTests {
    static int passed = 0;

    interface Check {
        void run() throws Exception;
    }

    static void check(String name, Check c) {
        try {
            c.run();
            passed++;
            System.out.println("ok " + passed + " - " + name);
        } catch (Throwable t) {
            System.out.println("FAIL " + name + ": " + t);
            t.printStackTrace(System.out);
            System.exit(1);
        }
    }

    static void eq(Object actual, Object expected, String what) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError(what + ": expected <" + expected + "> got <" + actual + ">");
        }
    }

    static void ok(boolean cond, String what) {
        if (!cond) throw new AssertionError(what);
    }

    static byte[] hex(String s) {
        byte[] b = Bytes.parseHex(s);
        if (b == null) throw new IllegalArgumentException("bad hex: " + s);
        return b;
    }

    static void eqHex(byte[] actual, String expectedHex, String what) {
        eq(Bytes.hex(actual), expectedHex.replace(" ", "").toUpperCase(), what);
    }

    static String frameHex(byte[] frame) {
        return Bytes.hex(frame);
    }

    public static void main(String[] args) throws Exception {
        testBytes();
        testControls();
        testModels();
        testMessages();
        testFrames();
        testProximity();
        testSession();
        testGestures();
        testStreamAndFuzz();
        testHeartRate();
        testXiaomi();
        testFirmware();
        testMalformedXiaomiAndFirmware();
        testAppleAttAndBleHeartRate();
        testXiaomiAdvanced();
        testHearingTest();
        testBrandsAndUpdateFeed();
        testCapabilityMatrix();
        testBatteryStamp();
        testPolicy();
        testBatteryTrend();
        testCheckupCard();
        testBackup();
        testFirmwareTimeline();
        testHearingLog();
        testXiaomiOta();
        testXiaomiConnectGuide();
        testFastPair();
        testAutomation();
        testThirdPartyInfo();
        System.out.println("\n" + passed + " passed");
    }

    // ---- Bytes -------------------------------------------------------------
    static void testBytes() {
        check("hex round trip and mac helpers", () -> {
            eq(Bytes.hex(Bytes.parseHex("04 00:04-00")), "04000400", "hex");
            eq(Bytes.parseHex("0"), null, "odd hex rejected");
            eq(Bytes.parseHex("zz"), null, "non-hex rejected");
            byte[] mac = {1, 2, 3, 4, 5, 6};
            eq(Bytes.macToString(mac), "01:02:03:04:05:06", "mac to string");
            eq(Bytes.macToString(Bytes.macFromString("01:02:03:04:05:06")), "01:02:03:04:05:06", "mac from string");
            eq(Bytes.macToString(Bytes.macFromLsb(new byte[]{6, 5, 4, 3, 2, 1})), "01:02:03:04:05:06", "mac lsb");
            Bytes.Reader r = new Bytes.Reader(hex("01 0200 0300 04030201 0807060504030201"));
            eq(r.u8(), 1, "u8");
            eq(r.u16le(), 2, "u16le");
            eq((int) r.i16le(), 3, "i16le");
            eq(r.u32le(), 0x01020304L, "u32le");
            eq(r.u64le(), 0x0102030405060708L, "u64le");
            eq(r.remaining(), 0, "consumed");
        });
    }

    // ---- Controls ----------------------------------------------------------
    static void testControls() {
        check("control command encoding and trimming", () -> {
            Controls.Command c = new Controls.Command(0x0D, 2);
            eqHex(c.encode(), "0D02000000", "encode");
            eq(Bytes.hex(c.value()), "02", "value trims zeros");
            eq(Bytes.hex(new Controls.Command(6, new byte[]{0, 0, 0, 0}).value()), "00", "all-zero keeps one byte");
            eq(Bytes.hex(new Controls.Command(6, new byte[]{0, 0, 3, 0}).value()), "000003", "keeps interior zeros");
            eq(Controls.name(0x0D), "listeningMode", "name");
            eq(Controls.name(0x7F), null, "unknown name");
        });
        check("toggle convention", () -> {
            eq(Controls.toggleValue(true), (byte) 1, "on=1");
            eq(Controls.toggleValue(false), (byte) 2, "off=2");
            eq(Controls.parseToggle(new byte[]{1}), Boolean.TRUE, "parse on");
            eq(Controls.parseToggle(new byte[]{2}), Boolean.FALSE, "parse off");
            eq(Controls.parseToggle(new byte[]{0}), null, "unknown");
            eq(Controls.parseToggle(null), null, "null");
        });
        check("listening mode cycle skips disabled modes", () -> {
            eq(Controls.nextListeningMode(1, 0x0F), 2, "off→anc");
            eq(Controls.nextListeningMode(2, 0x0F), 3, "anc→transparency");
            eq(Controls.nextListeningMode(3, 0x0F), 4, "transparency→adaptive");
            eq(Controls.nextListeningMode(4, 0x0F), 1, "adaptive→off");
            eq(Controls.nextListeningMode(1, 0x0A), 2, "mask without off: off→anc");
            eq(Controls.nextListeningMode(2, 0x0A), 4, "mask {anc,adaptive}: anc→adaptive");
            eq(Controls.nextListeningMode(4, 0x0A), 2, "mask {anc,adaptive}: adaptive→anc");
            eq(Controls.nextListeningMode(1, 0x02), 2, "single enabled mode stays");
        });
        check("enum vocabularies", () -> {
            eq(Controls.ListeningMode.fromByte(3), Controls.ListeningMode.TRANSPARENCY, "mode byte");
            eq(Controls.ListeningMode.fromKey("adaptive").value, 4, "mode key");
            eq(Controls.ListeningMode.fromByte(9), null, "invalid mode");
            eq(Controls.ButtonAction.fromByte(0x7F), Controls.ButtonAction.OFF, "button off");
            eq(Controls.ButtonAction.fromKey("playPause").value, 2, "button key");
            eq(Controls.PressHold.fromByte(5), Controls.PressHold.ASSISTANT, "hold byte");
            eq(Controls.MicMode.fromByte(2), Controls.MicMode.ALWAYS_LEFT, "mic byte");
            eq(Controls.PressSpeed.fromKey("slowest").value, 2, "press speed");
            eq(Controls.SwipeSpeed.fromKey("longest").value, 2, "swipe speed");
            eq(Controls.CrownDirection.fromByte(1).key, "frontToBack", "crown direction");
        });
    }

    // ---- Models ------------------------------------------------------------
    static void testModels() {
        check("model database", () -> {
            Models.Model pro = Models.byModelNumber("A3048");
            ok(pro != null, "A3048 known");
            eq(pro.kind, "airpodspro2usbc", "pro2 usb-c");
            ok(pro.has(Models.CAP_HEARING_AID) && pro.has(Models.CAP_HEAD_GESTURES), "pro caps");
            ok(!pro.has(Models.CAP_HEART_RATE), "pro2 has no heart rate");
            eq(Models.byModelNumber(" a3048 ").kind, "airpodspro2usbc", "case-insensitive trim");
            ok(Models.byModelNumber("A1523").capabilities.length == 0, "airpods 1 has no caps");
            eq(Models.byBleModelId(0x1420).kind, "airpodspro2", "ble id");
            eq(Models.byBleModelId(0x0000), null, "unknown ble id");
            eq(Models.ALL.length, 13, "model count");
            ok(Models.byModelNumber("A3063").has(Models.CAP_HEART_RATE), "pro3 heart rate");
        });
    }

    // ---- Messages ----------------------------------------------------------
    static void testMessages() throws Exception {
        check("battery packet round trip", () -> {
            byte[] body = hex("040003020164020104016301010801110201");
            Messages.BatteryInfoMsg m = (Messages.BatteryInfoMsg) Messages.decodeBody(body);
            eq(m.entries.size(), 3, "entries");
            eq(m.entries.get(0).component, 2, "right component");
            eq(m.entries.get(0).level, 100, "right level");
            eq(m.entries.get(0).status, 2, "right status");
            eq(m.entries.get(1).component, 4, "left component");
            eq(m.entries.get(1).level, 99, "left level");
            eq(m.entries.get(2).component, 8, "case component");
            eq(m.entries.get(2).level, 17, "case level");
            eqHex(m.encode(), "040003020164020104016301010801110201", "re-encode");
        });
        check("ear detection and control decode", () -> {
            Messages.EarDetectionMsg ear = (Messages.EarDetectionMsg) Messages.decodeBody(hex("06000100"));
            eq(ear.primary, 1, "primary");
            eq(ear.secondary, 0, "secondary");
            eqHex(ear.encode(), "06000100", "ear encode");
            Messages.ControlMsg ctl = (Messages.ControlMsg) Messages.decodeBody(hex("09000D03000000"));
            eq(ctl.command.id, 0x0D, "control id");
            eq(ctl.command.first(), 3, "control first");
            eqHex(ctl.encode(), "09000D03000000", "control encode");
        });
        check("conversation awareness", () -> {
            Messages.ConversationAwarenessMsg m = (Messages.ConversationAwarenessMsg) Messages.decodeBody(hex("4B0002000101"));
            eq(m.subtype, 1, "subtype");
            eq(m.level, 1, "level");
            eqHex(m.encode(), "4B0002000101", "encode with level");
            Messages.ConversationAwarenessMsg n = (Messages.ConversationAwarenessMsg) Messages.decodeBody(hex("4B00010001"));
            eq(n.level, null, "no level");
            eqHex(n.encode(), "4B00010001", "encode without level");
        });
        check("notification filter, feature flags, rename", () -> {
            eqHex(Messages.notificationFilter(0xFFFFFFFFL).encode(), "0F00FFFFFFFF", "filter");
            eqHex(Messages.featureFlags(Messages.DEFAULT_FEATURE_FLAGS).encode(), "4D00D700000000000000", "flags");
            eqHex(Messages.rename("abc").encode(), "1A00010300616263", "rename encode");
            Messages.RenameMsg r = (Messages.RenameMsg) Messages.decodeBody(hex("1A00010300616263"));
            eq(r.name, "abc", "rename decode");
        });
        check("information decode and encode", () -> {
            List<String> fields = Arrays.asList("AirPods Pro", "A3048", "Apple Inc.", "TESTSERIAL01", "1.2.3.4", "1.2.3.4", "1.0.0");
            Messages.InformationMsg out = (Messages.InformationMsg) Messages.decodeBody(new Messages.InformationMsg(fields).encode());
            eq(out.fields, fields, "roundtrip");
            eq(out.name(), "AirPods Pro", "name");
            eq(out.modelNumber(), "A3048", "model");
            eq(out.manufacturer(), "Apple Inc.", "manufacturer");
            eq(out.serialNumber(), "TESTSERIAL01", "serial");
            eq(out.firmwareVersion(), "1.2.3.4", "firmware");
            eq(out.leftSerialNumber(), "", "missing left serial");
            // Decoding skips the 5-byte header and tolerates empty separators at both ends.
            byte[] body = new byte[7 + 3];
            body[0] = 0x1D;
            body[3] = 3; // length
            body[5] = 4; // version 4
            body[7] = 0;         // leading empty separator
            body[8] = 'B';
            body[9] = 0;
            Messages.InformationMsg one = (Messages.InformationMsg) Messages.decodeBody(body);
            eq(one.fields, Arrays.asList("B"), "single field");
        });
        check("magic keys, capabilities, connected devices", () -> {
            Messages.MagicKeysMsg keys = (Messages.MagicKeysMsg) Messages.decodeBody(hex("31000201000200AABB04000200CCDD"));
            eq(keys.keys.size(), 2, "key count");
            eq(Bytes.hex(Messages.findKeyBytes(keys.keys, Messages.MAGIC_KEY_IRK)), "AABB", "irk");
            eq(Bytes.hex(Messages.findKeyBytes(keys.keys, Messages.MAGIC_KEY_ENC_KEY)), "CCDD", "enc key");
            eqHex(keys.encode(), "31000201000200AABB04000200CCDD", "keys encode");

            List<Messages.Capability> caps = Arrays.asList(new Messages.Capability(0x07, 5), new Messages.Capability(0x03, 0x04030201L), new Messages.Capability(0x18, 1));
            Messages.CapabilitiesMsg cm = new Messages.CapabilitiesMsg(caps);
            Messages.CapabilitiesMsg back = (Messages.CapabilitiesMsg) Messages.decodeBody(cm.encode());
            eq(back.capabilities.size(), 3, "cap count");
            eq(back.capabilities.get(0).value, 5L, "cap 7");
            eq(back.capabilities.get(1).value, 0x04030201L, "cap 3 u32");
            eq(back.capabilities.get(2).value, 1L, "cap 0x18");

            byte[] cd = hex("2E0001000206050403020111220C0B0A0908073344");
            Messages.ConnectedDevicesMsg dev = (Messages.ConnectedDevicesMsg) Messages.decodeBody(cd);
            eq(dev.devices.size(), 2, "device count");
            eq(Bytes.macToString(dev.devices.get(0).mac), "01:02:03:04:05:06", "first mac");
            eq(Bytes.macToString(dev.devices.get(1).mac), "07:08:09:0A:0B:0C", "second mac");
            eq(dev.devices.get(1).info2, 0x44, "info2");
            eqHex(dev.encode(), "2E0000000206050403020111220C0B0A0908073344", "connected encode");
        });
        check("audio source, stem press, smart routing", () -> {
            Messages.AudioSourceMsg a = (Messages.AudioSourceMsg) Messages.decodeBody(hex("0E0006050403020102"));
            eq(Bytes.macToString(a.mac), "01:02:03:04:05:06", "audio mac");
            eq(a.status, 2, "audio status");
            eqHex(a.encode(), "0E0006050403020102", "audio encode");
            Messages.StemPressMsg s = (Messages.StemPressMsg) Messages.decodeBody(hex("19000602"));
            eq(s.kind, 6, "stem kind");
            eq(s.bud, 2, "stem bud");
            eqHex(s.encode(), "19000602", "stem encode");

            byte[] body = new byte[2 + 6 + 2 + 1 + 19];
            byte[] head = hex("1100060504030201140001");
            System.arraycopy(head, 0, body, 0, head.length);
            byte[] text = "SetOwnershipToFalse".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(text, 0, body, head.length, text.length);
            Messages.SmartRoutingMsg r = (Messages.SmartRoutingMsg) Messages.decodeBody(body);
            eq(Bytes.macToString(r.mac), "01:02:03:04:05:06", "routing mac");
            ok(r.text.contains("SetOwnershipToFalse"), "routing text");
        });
        check("eq, tone and head tracking", () -> {
            Messages.EqMsg eq = (Messages.EqMsg) Messages.decodeBody(hex("630005000101324650"));
            eq(eq.state, 1, "eq state");
            eq(eq.low, 50, "eq low");
            eq(eq.mid, 70, "eq mid");
            eq(eq.high, 80, "eq high");
            eqHex(eq.encode(), "630005000101324650", "eq encode");

            float[] gains = {0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f,3.5f};
            byte[] pme = new Messages.PmeConfigMsg(true, false, gains).encode();
            eq(pme.length, 136, "pme body length (2 type + 134 payload)");
            eqHex(Arrays.copyOfRange(pme, 0, 12), "530084000202010000000000", "pme prefix");
            Messages.PmeConfigMsg back = (Messages.PmeConfigMsg) Messages.decodeBody(pme);
            ok(back.phoneEnabled && !back.mediaEnabled, "pme switches");
            eq(back.eq[1], 0.5f, "pme gain");

            eqHex(Messages.headTrackingStart().encode(), "170000001000100008A102420B080E10021A0501409C0000", "ht start");
            eqHex(Messages.headTrackingStop().encode(), "1700000010001100087E1002420B084E10021A050100000000", "ht stop");
            byte[] body = new byte[2 + 49];
            body[0] = 0x17;
            byte[] payload = new byte[49];
            payload[37] = (byte) (19000 & 0xFF);
            payload[38] = (byte) ((19000 >> 8) & 0xFF);
            payload[39] = (byte) 0x06; // -250 = 0xFF06
            payload[40] = (byte) (0xFF);
            payload[41] = 7;
            payload[45] = (byte) 0xFD; // -3
            payload[46] = (byte) 0xFF;
            payload[47] = (byte) (300 & 0xFF);
            payload[48] = (byte) (300 >> 8);
            System.arraycopy(payload, 0, body, 2, 49);
            Messages.HeadTrackingMsg ht = (Messages.HeadTrackingMsg) Messages.decodeBody(body);
            ok(ht.sample != null, "sample decoded");
            eq(ht.sample.orientation[0], 19000, "o1");
            eq(ht.sample.orientation[1], -250, "o2");
            eq(ht.sample.orientation[2], 7, "o3");
            eq(ht.sample.horizontal, -3, "horizontal");
            eq(ht.sample.vertical, 300, "vertical");
        });
        check("unknown message preserved and payload lengths", () -> {
            Messages.UnknownMsg u = (Messages.UnknownMsg) Messages.decodeBody(hex("7A00DEADBEEF"));
            eq(u.messageType, 0x7A, "type");
            eqHex(u.body, "DEADBEEF", "body");
            eq(Messages.payloadLength(0x0009, new byte[]{0x0D, 2, 0, 0, 0}), 5, "control len");
            eq(Messages.payloadLength(0x0004, new byte[]{3}), 16, "battery len");
            eq(Messages.payloadLength(0x0004, new byte[0]), -1, "battery empty");
            eq(Messages.payloadLength(0x001D, new byte[]{0}), -1, "info indeterminate");
            eq(Messages.payloadLength(0x0031, hex("0101000200AABB")), 7, "magic keys len");
            eq(Messages.payloadLength(0x0031, hex("0101000200AA")), -1, "truncated magic keys");
            eq(Messages.payloadLength(0x0011, new byte[]{0, 0, 0, 0, 0, 0, 4, 0}), 12, "routing len");
            eq(Messages.payloadLength(0x0002, new byte[]{2, 0x03, 1, 2, 3, 4, 0x18, 1}), 8, "capabilities len");
            eq(Messages.typeName(0x0004), "batteryInfo", "type name");
            eq(Messages.typeName(0x9999), "unknown", "type name unknown");
        });
    }

    // ---- Frames ------------------------------------------------------------
    static void testFrames() throws Exception {
        check("handshake and connect response", () -> {
            byte[] hs = Frames.handshake().encode();
            eqHex(hs, "00000400010002000000000000000000", "handshake bytes");
            Frames.Frame f = Frames.decode(hs);
            eq(f.kind, Frames.KIND_CONNECT, "kind");
            eq(f.major, 1, "major");
            eq(f.minor, 2, "minor");
            Frames.Frame cr = Frames.Frame.connectResponse(0, 1, 2, 0xFF);
            eq(cr.encode().length, 18, "connect response length");
            Frames.Frame back = Frames.decode(cr.encode());
            eq(back.status, 0, "status");
            eq(back.features, 0xFFL, "features");
            Frames.Frame dis = Frames.Frame.disconnect(3);
            eq(dis.encode().length, 6, "disconnect length");
            eq(Frames.decode(dis.encode()).status, 3, "disconnect status");
        });
        check("documented battery and control frames", () -> {
            Frames.Frame f = Frames.decode(hex("0400040004000302016402010401630101010801110201"));
            ok(f.message instanceof Messages.BatteryInfoMsg, "battery message");
            eq(((Messages.BatteryInfoMsg) f.message).entries.size(), 3, "entries");
            Frames.Frame c = Frames.decode(hex("0400040009000D02000000"));
            ok(c.message instanceof Messages.ControlMsg, "control message");
            eq(((Messages.ControlMsg) c.message).command.first(), 2, "value");
            Frames.Frame e = Frames.decode(hex("0400040006000100"));
            ok(e.message instanceof Messages.EarDetectionMsg, "ear message");
        });
        check("concatenated frames split and trailing bytes recorded", () -> {
            byte[] stream = hex("040004000400010801550201" + "0400040009000D03000000" + "0400040006000000");
            Frames.Batch b = Frames.decodeAll(stream);
            eq(b.frames.size(), 3, "frame count");
            eq(b.used, stream.length, "all consumed");
            ok(b.frames.get(0).message instanceof Messages.BatteryInfoMsg, "first");
            ok(b.frames.get(1).message instanceof Messages.ControlMsg, "second");
            ok(b.frames.get(2).message instanceof Messages.EarDetectionMsg, "third");
            byte[] partial = hex("0400040006000000" + "040004000900");
            Frames.Batch p = Frames.decodeAll(partial);
            eq(p.frames.size(), 1, "partial gives one");
            eq(p.used, 8, "partial used");
            Frames.Batch unk = Frames.decodeAll(hex("040004007A00DEADBEEF"));
            eq(unk.frames.size(), 1, "unknown message parsed");
            ok(unk.frames.get(0).message instanceof Messages.UnknownMsg, "unknown");
            Frames.Batch uf = Frames.decodeAll(hex("0900040001"));
            eq(uf.frames.size(), 1, "unknown frame parsed");
            eq(uf.frames.get(0).kind, 9, "unknown frame kind");
        });
        check("truncated frames rejected", () -> {
            for (String bad : new String[]{"0000040001", "04000400040002", "040004", ""}) {
                boolean threw = false;
                try {
                    Frames.decode(hex(bad));
                } catch (Bytes.DecodeException e) {
                    threw = true;
                }
                ok(threw, "should reject " + bad);
            }
        });
    }

    // ---- Proximity ---------------------------------------------------------
    static byte[] encryptAes(byte[] key, byte[] block) throws Exception {
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/ECB/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "AES"));
        return c.doFinal(block);
    }

    static byte[] makeAd(int modelId, int status, int pods, int flagsCase, int lid, byte[] key, byte[] plain) throws Exception {
        byte[] data = new byte[27];
        data[0] = 0x07;
        data[1] = 0x19;
        data[2] = 1;
        data[3] = (byte) (modelId >> 8);
        data[4] = (byte) modelId;
        data[5] = (byte) status;
        data[6] = (byte) pods;
        data[7] = (byte) flagsCase;
        data[8] = (byte) lid;
        data[9] = 0x00;
        data[10] = 0x05;
        byte[] enc = encryptAes(key, plain);
        System.arraycopy(enc, 0, data, 11, 16);
        return data;
    }

    static void testProximity() throws Exception {
        check("proximity decryption and address verification", () -> {
            byte[] key = new byte[16];
            Arrays.fill(key, (byte) 0x42);
            byte[] plain = new byte[16];
            plain[1] = (byte) (0x80 | 78);
            plain[2] = 64;
            plain[3] = (byte) (0x80 | 41);
            byte[] adBytes = makeAd(0x2420, 0x20, 0x9A, 0x7A, 0x0F, key, plain);
            Proximity.Ad ad = Proximity.parse(adBytes, key);
            ok(ad.precise, "precise");
            ok(ad.paired, "paired");
            ok(!ad.lidOpen, "lid closed");
            eq(ad.modelId, 0x2420, "model id");
            eq(ad.model().kind, "airpodspro2usbc", "model lookup");
            eq(ad.left.level, 78, "left level");
            ok(ad.left.charging, "left charging");
            eq(ad.right.level, 64, "right level");
            eq(ad.caseLevel.level, 41, "case level");
            ok(!ad.rightInEar && !ad.leftInEar, "in-ear flags");

            // Flipped primary (bit 5 clear): left/right bytes and nibbles swap.
            byte[] flat = new byte[16];
            flat[1] = 55;
            flat[2] = 66;
            flat[3] = 100;
            byte[] ad2 = makeAd(0x1420, 0x02, 0x00, 0x00, 0x07, key, flat);
            Proximity.Ad f = Proximity.parse(ad2, key);
            eq(f.left.level, 66, "flipped left");
            eq(f.right.level, 55, "flipped right");
            eq(f.caseLevel.level, 100, "flipped case");
            ok(f.leftInEar && !f.rightInEar, "flipped in-ear");
            ok(f.lidOpen, "lid open (0x07)");

            // Unknown case placeholders.
            for (int raw : new int[]{0xFF, 0x80 | 127}) {
                byte[] p = new byte[16];
                p[3] = (byte) raw;
                Proximity.Ad c = Proximity.parse(makeAd(0x0E20, 0x00, 0x00, 0x00, 0x00, key, p), key);
                eq(c.caseLevel, null, "case placeholder " + raw);
            }
        });
        check("proximity coarse levels without key", () -> {
            byte[] key = new byte[16];
            Arrays.fill(key, (byte) 9);
            byte[] adBytes = makeAd(0x1320, 0x28, 0x9C, 0x4A, 0x00, key, new byte[16]);
            Proximity.Ad ad = Proximity.parse(adBytes, null);
            ok(!ad.precise, "coarse");
            ok(ad.lidOpen, "lid open");
            eq(ad.left.level, 100, "left nibble C → 100");
            ok(!ad.left.charging, "left not charging");
            eq(ad.right.level, 90, "right nibble 9 → 90");
            eq(ad.caseLevel.level, 100, "case nibble A → 100");
            ok(ad.caseLevel.charging, "case charging");
            ok(ad.leftInEar && !ad.rightInEar, "in-ear");
            byte[] unknown = makeAd(0x0F20, 0x00, 0xFF, 0xFF, 0x00, key, new byte[16]);
            Proximity.Ad none = Proximity.parse(Arrays.copyOf(unknown, 21), null);
            eq(none.left, null, "unknown left");
            eq(none.right, null, "unknown right");
            eq(none.caseLevel, null, "unknown case");
        });
        check("proximity rejects bad input", () -> {
            boolean threw = false;
            try {
                Proximity.parse(new byte[]{7, 0x19, 1, 0, 0}, null);
            } catch (Bytes.DecodeException e) {
                threw = e.getMessage().contains("too short");
            }
            ok(threw, "short rejected");
            threw = false;
            try {
                byte[] wrong = new byte[27];
                wrong[0] = 0x10;
                Proximity.parse(wrong, null);
            } catch (Bytes.DecodeException e) {
                threw = "not a proximity message".equals(e.getMessage());
            }
            ok(threw, "wrong type rejected");
            threw = false;
            try {
                byte[] probe = new byte[27];
                probe[0] = 0x07;
                probe[1] = 0x19;
                Proximity.parse(probe, new byte[10]);
            } catch (Bytes.DecodeException e) {
                threw = e.getMessage().contains("16, 24 or 32");
            }
            ok(threw, "bad key rejected");
        });
        check("rpa address verification", () -> {
            byte[] irk = {(byte) 0x7B, 0x01, 0x52, 0x33, 0x11, 0x44, (byte) 0x9C, (byte) 0xD8, (byte) 0xA3, 0x5F, 0x21, 0x6E, 0x0B, 0x77, 0x2A, (byte) 0x90};
            byte[] prandLe = {0x35, 0x12, 0x7A};
            byte[] hashLe = Proximity.ah(irk, prandLe);
            byte[] addr = {prandLe[2], prandLe[1], prandLe[0], hashLe[2], hashLe[1], hashLe[0]};
            ok(Proximity.verifyAddress(addr, irk), "resolves");
            ok(!Proximity.verifyAddress(addr, new byte[16]), "other irk fails");
            byte[] tampered = addr.clone();
            tampered[5] ^= 0x01;
            ok(!Proximity.verifyAddress(tampered, irk), "tampered fails");
        });
        check("proximity analysis document", () -> {
            byte[] key = new byte[16];
            Arrays.fill(key, (byte) 0x11);
            byte[] irk = new byte[16];
            for (int i = 0; i < 16; i++) irk[i] = (byte) i;
            byte[] plain = new byte[16];
            plain[1] = (byte) (0x80 | 78);
            byte[] adv = makeAd(0x2420, 0x20, 0x00, 0x00, 0x07, key, plain);
            byte[] prandLe = {0x35, 0x12, 0x7A};
            byte[] hashLe = Proximity.ah(irk, prandLe);
            byte[] rpa = {prandLe[2], prandLe[1], prandLe[0], hashLe[2], hashLe[1], hashLe[0]};

            Proximity.Result none = Proximity.analyze(adv, key, null, null);
            ok(none.ok, "ok without address");
            eq(none.verified, null, "unverified");
            ok(!none.ad.precise, "key not trusted without address");

            Proximity.Result good = Proximity.analyze(adv, key, irk, rpa);
            ok(good.ok && Boolean.TRUE.equals(good.verified), "verified");
            ok(good.ad.precise, "precise with verified key");
            eq(good.ad.left.level, 78, "level");

            byte[] foreign = {0x10, 0x11, 0x12, 0x13, 0x14, 0x15};
            Proximity.Result bad = Proximity.analyze(adv, key, irk, foreign);
            ok(bad.ok && Boolean.FALSE.equals(bad.verified), "foreign address");
            ok(!bad.ad.precise, "foreign → coarse only");

            Proximity.Result err = Proximity.analyze(null, null, null, null);
            ok(!err.ok && "advertisement is null".equals(err.error), "null ad");
        });
    }

    // ---- Session -----------------------------------------------------------
    static void testSession() throws Exception {
        check("startup sequence frames and timing", () -> {
            Session s = new Session();
            List<Session.Step> steps = s.startupSteps();
            eq(steps.size(), 13, "step count");
            eq(steps.get(0).delayMs, 0L, "first delay");
            eqHex(steps.get(0).frame, "00000400010002000000000000000000", "handshake");
            eqHex(steps.get(1).frame, "040004004D00D700000000000000", "flags");
            eqHex(steps.get(2).frame, "040004000F00FFFFFFFF", "notifications");
            eqHex(steps.get(3).frame, "0400040030000500", "magic keys");
            eqHex(steps.get(7).frame, "04000400290000FFFFFFFFFFFFFF", "ssl");
            eqHex(steps.get(9).frame, "0400040009000601000000", "ownership");
            eq(steps.get(10).delayMs, 3000L, "settle delay");
            s.claimOwnershipOnStart = false;
            List<Session.Step> fewer = s.startupSteps();
            eq(fewer.size(), 12, "no ownership step");
            boolean hasOwnership = false;
            for (Session.Step st : fewer) if (Bytes.hex(st.frame).contains("09000601")) hasOwnership = true;
            ok(!hasOwnership, "no ownership frame");
        });
        check("battery event and state", () -> {
            Session s = new Session();
            List<Session.Event> ev = s.ingest(hex("040004000400010401550201"));
            eq(ev.size(), 1, "one event");
            ok(ev.get(0) instanceof Session.BatteryEvent, "battery event");
            eq(s.state.batteryLeft.level, 85, "left level");
            eq(s.state.batteryLeft.status, 2, "left discharging");
            eq(s.state.headlineBattery(), 85, "headline");
            eq(s.state.earSummary(), "unknown", "ear unknown");
            eq(s.state.name(), "AirPods", "default name");
        });
        check("state copy carries battery stamp and disconnect resets it", () -> {
            Session.State fresh = new Session.State();
            eq(fresh.batteryAt, 0L, "default batteryAt");
            eq(fresh.batterySource, BatteryStamp.Source.UNKNOWN, "default batterySource");
            Session s = new Session();
            s.state.batteryAt = 1_700_000_000_000L;
            s.state.batterySource = BatteryStamp.Source.AACP;
            Session.State copy = s.state.copy();
            eq(copy.batteryAt, 1_700_000_000_000L, "copy batteryAt");
            eq(copy.batterySource, BatteryStamp.Source.AACP, "copy batterySource");
            copy.batteryAt = 42L;
            copy.batterySource = BatteryStamp.Source.BLE_STD;
            eq(s.state.batteryAt, 1_700_000_000_000L, "copy keeps original at");
            eq(s.state.batterySource, BatteryStamp.Source.AACP, "copy keeps original source");
            s.disconnected();
            eq(s.state.batteryAt, 0L, "disconnect resets batteryAt");
            eq(s.state.batterySource, BatteryStamp.Source.UNKNOWN, "disconnect resets batterySource");
        });
        check("ear detection transitions and media policy", () -> {
            Session s = new Session();
            Session.EarEvent e1 = (Session.EarEvent) s.ingest(hex("0400040006000000")).get(0);
            eq(e1.summary, "bothIn", "first summary");
            eq(e1.previous, null, "first previous");
            eq(e1.action, null, "first action");
            Session.EarEvent e2 = (Session.EarEvent) s.ingest(hex("0400040006000100")).get(0);
            eq(e2.summary, "oneIn", "one in");
            eq(e2.previous, "bothIn", "previous both");
            eq(e2.action, "pause", "removing either bud pauses");
            Session.EarEvent e3 = (Session.EarEvent) s.ingest(hex("0400040006000101")).get(0);
            eq(e3.summary, "noneIn", "none in");
            eq(e3.action, "pause", "removing the second bud also pauses");
            Session.EarEvent e4 = (Session.EarEvent) s.ingest(hex("0400040006000200")).get(0);
            eq(e4.summary, "oneIn", "one back");
            eq(e4.action, null, "after both out do not auto-resume with one bud");
            Session.EarEvent e5 = (Session.EarEvent) s.ingest(hex("0400040006000000")).get(0);
            eq(e5.summary, "bothIn", "both back");
            eq(e5.action, "play", "second bud back resumes");
            eq(Session.mediaAction("bothIn", "noneIn"), "pause", "both out pauses");
            eq(Session.mediaAction("noneIn", "bothIn", false), null, "earbuds both back after both out stays paused");
            eq(Session.mediaAction("noneIn", "bothIn", true), "play", "AirPods Max back on head resumes");
            eq(Session.mediaAction("oneIn", "bothIn", false), "play", "removed bud returns resumes");
        });
        check("control events update state", () -> {
            Session s = new Session();
            List<Session.Event> ev = s.ingest(hex("0400040009000D03000000"));
            eq(ev.size(), 2, "two events");
            ok(ev.get(0) instanceof Session.ListeningModeEvent, "mode event");
            eq(((Session.ListeningModeEvent) ev.get(0)).mode, 3, "mode byte");
            Session.ControlEvent ce = (Session.ControlEvent) ev.get(1);
            eq(ce.id, 0x0D, "control id");
            eq(ce.value.length, 1, "trimmed value");
            eq((int) ce.value[0], 3, "value byte");
            eq(s.state.listeningMode(), 3, "state mode");
            s.ingest(hex("0400040009002801000000"));
            eq(s.state.toggle(Controls.CONVERSATION_DETECT_CONFIG), Boolean.TRUE, "CA on");
            List<Session.Event> own = s.ingest(hex("0400040009000601000000"));
            eq(own.size(), 2, "ownership + control");
            eq(((Session.OwnershipEvent) own.get(0)).owns, true, "owns");
            eq(s.state.ownsConnection, Boolean.TRUE, "state owns");
            s.ingest(hex("0400040009001605010000"));
            eq(Bytes.hex(s.state.control(Controls.CLICK_HOLD_MODE)), "05010000", "hold raw");
            s.ingest(hex("0400040009001A0B000000"));
            eq(s.state.listeningModeSet(), 0x0B, "mode set");
            eq(Session.mediaAction(null, "play"), null, "null previous");
        });
        check("conversation awareness and stem press events", () -> {
            Session s = new Session();
            Session.ConversationEvent c1 = (Session.ConversationEvent) s.ingest(hex("040004004B0002000101")).get(0);
            eq(c1.level, 1, "level 1");
            eq(c1.speaking, Boolean.TRUE, "speaking");
            Session.ConversationEvent c2 = (Session.ConversationEvent) s.ingest(hex("040004004B0002000103")).get(0);
            eq(c2.speaking, null, "neutral level");
            Session.ConversationEvent c3 = (Session.ConversationEvent) s.ingest(hex("040004004B0002000109")).get(0);
            eq(c3.speaking, Boolean.FALSE, "done speaking");
            eq(s.state.conversationLevel, 9, "stored level");
            Session.StemPressEvent sp = (Session.StemPressEvent) s.ingest(hex("0400040019000602")).get(0);
            eq(sp.kind, 6, "double");
            eq(sp.bud, 2, "right bud");
        });
        check("information, magic keys and smart routing", () -> {
            Session s = new Session();
            List<String> fields = Arrays.asList("AirPods Pro", "A3048", "Apple Inc.", "TESTSERIAL01", "1.2.3.4", "1.2.3.4", "1.0.0", "com.apple.accessory.updater.app.test", "LEFTSERIAL01", "RIGHTSERIAL01", "7654321");
            byte[] frame = Frames.message(new Messages.InformationMsg(fields)).encode();
            List<Session.Event> ev = s.ingest(frame);
            ok(ev.get(0) instanceof Session.InfoEvent, "info event");
            eq(s.state.name(), "AirPods Pro", "name");
            eq(s.state.model().kind, "airpodspro2usbc", "model");
            ok(s.state.supports(Models.CAP_HEARING_AID), "hearing aid capability");
            eq(s.state.infoField(8), "LEFTSERIAL01", "left serial");

            List<Session.Event> kev = s.ingest(hex("0400040031000201000200AABB04000200CCDD"));
            ok(kev.get(0) instanceof Session.MagicKeysEvent, "keys event");
            eq(Bytes.hex(s.state.irk()), "AABB", "irk");
            eq(Bytes.hex(s.state.encKey()), "CCDD", "enc key");

            byte[] routing = new byte[4 + 2 + 6 + 2 + 1 + 19];
            byte[] p1 = hex("040004001100060504030201140001");
            System.arraycopy(p1, 0, routing, 0, p1.length);
            byte[] text = "SetOwnershipToFalse".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(text, 0, routing, p1.length, text.length);
            Session.SmartRoutingEvent sr = (Session.SmartRoutingEvent) s.ingest(routing).get(0);
            eq(Bytes.macToString(sr.target), "01:02:03:04:05:06", "target mac");
            ok(sr.releaseOwnership && !sr.showNearby && !sr.reversed, "routing flags");
        });
        check("head tracking, eq and tone events", () -> {
            Session s = new Session();
            byte[] frame = new byte[4 + 2 + 49];
            frame[0] = 4;
            frame[4] = 0x17;
            byte[] payload = new byte[49];
            payload[45] = 5;
            payload[47] = (byte) (1000 & 0xFF);
            payload[48] = (byte) (1000 >> 8);
            System.arraycopy(payload, 0, frame, 6, 49);
            Session.HeadTrackingEvent ht = (Session.HeadTrackingEvent) s.ingest(frame).get(0);
            eq(ht.sample.horizontal, 5, "horizontal");
            eq(ht.sample.vertical, 1000, "vertical");
            Session.EqEvent eqe = (Session.EqEvent) s.ingest(hex("04000400630005000102324650")).get(0);
            ok(eqe != null, "eq event");
            eq(s.state.eqState, 2, "eq state");
            eq(s.state.eqLow, 50, "eq low");
            eq(s.state.eqMid, 70, "eq mid");
            eq(s.state.eqHigh, 80, "eq high");
            byte[] toneFrame = Frames.message(new Messages.PmeConfigMsg(true, true, new float[8])).encode();
            ok(s.ingest(toneFrame).get(0) instanceof Session.ToneEvent, "tone event");
            ok(s.state.hasPme && s.state.pmePhone && s.state.pmeMedia, "tone state");
        });
        check("unknowns, garbage and glued frames", () -> {
            Session s = new Session();
            Session.UnknownEvent u = (Session.UnknownEvent) s.ingest(hex("040004007A00DEADBEEF")).get(0);
            eq(u.type, 0x7A, "unknown type");
            eq(u.bodyHex, "DEADBEEF", "unknown body");
            eq(s.state.unknownPackets, 1, "unknown counted");
            Session.UnknownFrameEvent uf = (Session.UnknownFrameEvent) s.ingest(hex("0900040001")).get(0);
            eq(uf.kind, 9, "frame kind");
            eq(uf.service, 4, "frame service");
            Session.UndecodableEvent bad = (Session.UndecodableEvent) s.ingest(hex("FFFF")).get(0);
            eq(bad.hex, "FFFF", "garbage hex");
            byte[] glued = hex("0400040006000000" + "0400040009000D02000000");
            List<Session.Event> ev = s.ingest(glued);
            eq(ev.size(), 3, "glued events");
            eq(s.state.listeningMode(), 2, "mode from glued");
            List<Session.Event> echo = s.ingest(hex("040004000F00FFFFFFFF"));
            eq(echo.size(), 0, "notification filter echo ignored");
        });
        check("outbound helpers", () -> {
            Session s = new Session();
            eqHex(s.apply(Controls.LISTENING_MODE, 4), "0400040009000D04000000", "apply mode");
            eq(s.state.listeningMode(), 4, "state updated optimistically");
            eqHex(s.toggle(Controls.EAR_DETECTION, true), "0400040009000A01000000", "toggle on");
            eqHex(s.request(Session.REQ_CLAIM_OWNERSHIP), "0400040009000601000000", "claim ownership");
            eq(s.state.ownsConnection, Boolean.TRUE, "owns state");
            eqHex(s.request(Session.REQ_RELEASE_OWNERSHIP), "0400040009000600000000", "release ownership");
            eqHex(s.request(Session.REQ_HEAD_TRACKING_STOP), "040004001700000010001100087E1002420B084E10021A050100000000", "ht stop");
            eq(s.request(Session.REQ_NOTIFICATIONS).length, 10, "notifications length");
            eq(s.request(99).length, 0, "invalid request empty");
            eqHex(s.setEq(true, 120, 50, 60), "0400040063000500010264323C", "eq clamped");
            eq(s.state.eqLow, 100, "low clamped to 100");
            eqHex(s.setEq(false, 10, 20, 30), "040004006300050001010A141E", "eq disabled");
            byte[] tone = s.setTone(true, false, new float[]{0, 1, 2, 3, 4, 5, 6, 7});
            eq(tone.length, 140, "tone frame length");
            eqHex(Arrays.copyOfRange(tone, 0, 12), "040004005300840002020100", "tone prefix");
            eq(s.state.pmeEq[7], 7f, "stored gain");
        });
        check("rename clamps and waits for the new name", () -> {
            Session s = new Session();
            String name = "我的耳机";
            byte[] frame = s.rename("  " + name + " ");
            eqHex(frame, "040004001A00010C00E68891E79A84E880B3E69CBA", "rename utf8");
            eq(s.state.renamedTo, name, "pending override");
            eq(s.state.name(), name, "display name");
            byte[] longName = s.rename(new String(new char[500]).replace('\0', 'x'));
            eq(longName.length, 6 + 3 + Session.MAX_NAME_BYTES, "clamped to 128 bytes");
            eqHex(s.rename("   "), "040004001A00010700416972506F6473", "blank → AirPods");

            byte[] infoOld = Frames.message(new Messages.InformationMsg(Arrays.asList("AirPods Pro", "A3048"))).encode();
            s.rename("Pods");
            s.ingest(infoOld);
            eq(s.state.name(), "Pods", "override survives old name");
            byte[] infoNew = Frames.message(new Messages.InformationMsg(Arrays.asList("Pods", "A3048"))).encode();
            s.ingest(infoNew);
            eq(s.state.renamedTo, null, "override dropped when new name arrives");
            eq(s.state.name(), "Pods", "reported name");
            byte[] multi = s.rename(new String(new char[100]).replace('\0', '耳'));
            eq(multi.length - 9, Session.MAX_NAME_BYTES - 2, "multibyte never split (3-byte chars → 126 bytes)");
        });
        check("disconnect keeps identity and drops volatile state", () -> {
            Session s = new Session();
            byte[] info = Frames.message(new Messages.InformationMsg(Arrays.asList("AirPods Pro", "A3048"))).encode();
            s.ingest(info);
            s.ingest(hex("040004000400010201640201"));
            s.ingest(hex("0400040009000D02000000"));
            s.ingest(hex("0400040031000101000200AABB"));
            ok(s.state.batteryRight != null, "battery before");
            s.disconnected();
            eq(s.state.hasBattery(), false, "battery cleared");
            eq(s.state.listeningMode(), 0, "mode cleared");
            eq(s.state.hasEar, false, "ear cleared");
            eq(s.state.name(), "AirPods Pro", "identity kept");
            eq(s.state.model().kind, "airpodspro2usbc", "model kept");
            eq(Bytes.hex(s.state.irk()), "AABB", "keys kept");
        });
        check("packet log is bounded and shortened", () -> {
            Session s = new Session();
            s.startupSteps();
            for (int i = 0; i < Session.MAX_LOG + 40; i++) s.ingest(hex("0400040006000000"));
            eq(s.packetLog(Session.MAX_LOG * 2).size(), Session.MAX_LOG, "bounded");
            Session.LogEntry last = s.packetLog(1).get(0);
            eq(last.outgoing, false, "incoming");
            eq(last.len, 8, "len");
            eq(last.hex, "0400040006000000", "hex");
            byte[] longPkt = new byte[200];
            longPkt[0] = 4;
            s.ingest(longPkt);
            ok(s.packetLog(1).get(0).hex.endsWith("…"), "long packet shortened");
            eq(s.packetLog(0).size(), 0, "max 0");
        });
    }

    // ---- Gestures ----------------------------------------------------------
    static void testGestures() {
        check("vertical oscillation is a nod, horizontal a shake", () -> {
            GestureDetector d = new GestureDetector();
            int[] vertical = {0, 800, -800, 800, -800};
            int result = GestureDetector.NONE;
            for (int v : vertical) result = d.feed(0, v);
            eq(result, GestureDetector.NOD, "nod");
            d.reset();
            int[] horizontal = {0, 900, -900, 900, -900};
            result = GestureDetector.NONE;
            for (int h : horizontal) result = d.feed(h, 0);
            eq(result, GestureDetector.SHAKE, "shake");
        });
        check("small movement and reset", () -> {
            GestureDetector d = new GestureDetector();
            int result = GestureDetector.NONE;
            for (int v : new int[]{0, 200, -200, 200, -200, 200, -200}) result = d.feed(0, v);
            eq(result, GestureDetector.NONE, "below amplitude threshold");
            d.reset();
            for (int v : new int[]{0, 800, -800, 800, -800}) result = d.feed(0, v);
            eq(result, GestureDetector.NOD, "works after reset");
        });
    }

    // ---- Stream decoding & malformed input hardening -----------------------
    static void testStreamAndFuzz() {
        check("stream decoder reassembles split frames and splits coalesced frames", () -> {
            byte[] handshake = Frames.handshake().encode();
            byte[] batteryReq = Frames.message(Messages.batteryRequest()).encode();
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            // split the handshake across three reads
            eq(d.feed(Arrays.copyOfRange(handshake, 0, 3)).size(), 0, "partial 1");
            eq(d.feed(Arrays.copyOfRange(handshake, 3, 9)).size(), 0, "partial 2");
            List<byte[]> got = d.feed(Arrays.copyOfRange(handshake, 9, handshake.length));
            eq(got.size(), 1, "frame completed");
            eqHex(got.get(0), Bytes.hex(handshake), "handshake bytes");
            // two frames in one read
            byte[] both = new byte[batteryReq.length * 2];
            System.arraycopy(batteryReq, 0, both, 0, batteryReq.length);
            System.arraycopy(batteryReq, 0, both, batteryReq.length, batteryReq.length);
            List<byte[]> two = d.feed(both);
            eq(two.size(), 2, "coalesced frames");
            eqHex(two.get(1), Bytes.hex(batteryReq), "second frame");
            // garbage prefix is skipped and the next frame still decoded
            byte[] messy = {0x7F, 0x7F, 0x01, 0x02, 0x03};
            List<byte[]> afterGarbage = d.feed(messy);
            eq(afterGarbage.size(), 0, "garbage only");
            List<byte[]> recovered = d.feed(batteryReq);
            eq(recovered.size(), 1, "resynced after garbage");
            eqHex(recovered.get(0), Bytes.hex(batteryReq), "recovered frame");
        });
        check("stream decoder buffers partial variable-length message frames", () -> {
            byte[] info = Frames.message(new Messages.InformationMsg(Arrays.asList(
                    "AirPods Pro", "A3048", "Apple Inc.", "SERIAL", "1.2.3"))).encode();
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            int half = info.length / 2;
            eq(d.feed(Arrays.copyOfRange(info, 0, 4)).size(), 0, "header only");
            eq(d.feed(Arrays.copyOfRange(info, 4, half)).size(), 0, "half payload");
            List<byte[]> done = d.feed(Arrays.copyOfRange(info, half, info.length));
            eq(done.size(), 1, "completed after split");
            eqHex(done.get(0), Bytes.hex(info), "full information frame");
            eq(d.pending(), 0, "no leftover");
        });
        check("stream resyncs around unknown/new-firmware messages and truncated magic keys", () -> {
            byte[] unknown = Frames.message(new Messages.UnknownMsg(0x0044, new byte[]{1, 2, 3, 4, 5, 6, 7})).encode();
            byte[] req = Frames.message(Messages.batteryRequest()).encode();
            byte[] both = new byte[unknown.length + req.length];
            System.arraycopy(unknown, 0, both, 0, unknown.length);
            System.arraycopy(req, 0, both, unknown.length, req.length);
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            List<byte[]> frames = d.feed(both);
            eq(frames.size(), 2, "unknown + known frames split");
            eqHex(frames.get(0), Bytes.hex(unknown), "unknown frame preserved");
            eqHex(frames.get(1), Bytes.hex(req), "known frame after unknown");
            // AirPods Pro 3 style MagicKeys answer: count says 2 but only one 16-byte key follows.
            byte[] magic = new byte[27];
            magic[0] = 4; magic[4] = 0x31;
            magic[6] = 2; // declared count
            magic[7] = 1; // key type = IRK
            magic[9] = 16; // key length
            for (int i = 0; i < 16; i++) magic[11 + i] = (byte) (0xA0 + i);
            byte[] combined = new byte[magic.length + req.length];
            System.arraycopy(magic, 0, combined, 0, magic.length);
            System.arraycopy(req, 0, combined, magic.length, req.length);
            Frames.StreamDecoder d2 = new Frames.StreamDecoder();
            List<byte[]> two = d2.feed(combined);
            eq(two.size(), 2, "truncated keys frame + next frame split");
            eqHex(two.get(1), Bytes.hex(req), "next frame after malformed keys");
            Session s = new Session();
            List<Session.Event> ev = s.ingest(two.get(0));
            ok(ev.size() == 1 && ev.get(0) instanceof Session.MagicKeysEvent, "magic keys event");
            eq(s.state.irk() != null ? s.state.irk()[0] & 0xFF : -1, 0xA0, "first key kept");
        });
        check("hearing protection toggle accepts Pro 3 plain bool", () -> {
            Session s = new Session();
            s.ingest(Frames.message(Messages.control(new Controls.Command(Controls.PPE_TOGGLE_CONFIG, 0))).encode());
            eq(s.state.toggle(Controls.PPE_TOGGLE_CONFIG), Boolean.FALSE, "0 means off");
            s.ingest(Frames.message(Messages.control(new Controls.Command(Controls.PPE_TOGGLE_CONFIG, 1))).encode());
            eq(s.state.toggle(Controls.PPE_TOGGLE_CONFIG), Boolean.TRUE, "1 means on");
        });
        check("malformed frames and adverts never throw", () -> {
            java.util.Random rnd = new java.util.Random(1234);
            for (int i = 0; i < 400; i++) {
                byte[] junk = new byte[rnd.nextInt(48)];
                rnd.nextBytes(junk);
                Frames.decodeAll(junk);
                Session sess = new Session();
                sess.ingest(junk);
                Proximity.analyze(junk, null, null, null);
                Proximity.analyze(junk, new byte[16], new byte[16], new byte[6]);
                Proximity.analyze(junk, new byte[3], new byte[16], new byte[6]);
                byte[] all = new byte[junk.length];
                Arrays.fill(all, (byte) 0xFF);
                new Session().ingest(all);
            }
            byte[] longFfs = new byte[64];
            Arrays.fill(longFfs, (byte) 0xFF);
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            d.feed(longFfs);
            d.feed(longFfs);
            ok(d.pending() <= 70000, "partial buffer bounded");
            Session s = new Session();
            s.ingest(longFfs);
            ok(s.packetLog(10).size() > 0, "packets logged even when undecodable");
        });
    }

    // ---- Heart rate (AirPods Pro 3 RTBuddy) --------------------------------
    static byte[] rtBuddyFrame(byte[] body) {
        byte[] frame = new byte[12 + body.length];
        byte[] prefix = hex("04 00 04 00 17 00 00 00 10 00");
        System.arraycopy(prefix, 0, frame, 0, 10);
        frame[10] = (byte) (body.length & 0xFF);
        frame[11] = (byte) ((body.length >>> 8) & 0xFF);
        System.arraycopy(body, 0, frame, 12, body.length);
        return frame;
    }

    static byte[] heartRateBody(int seq, int logType, int service, byte[] payload) {
        byte[] envelope = new byte[4 + payload.length];
        envelope[0] = 0x08;
        envelope[1] = (byte) service;
        envelope[2] = 0x1A;
        envelope[3] = (byte) payload.length;
        System.arraycopy(payload, 0, envelope, 4, payload.length);
        byte[] body = new byte[6 + envelope.length];
        int i = 0;
        body[i++] = 0x08;
        body[i++] = (byte) seq;
        body[i++] = 0x10;
        body[i++] = (byte) logType;
        body[i++] = 0x42;
        body[i++] = (byte) envelope.length;
        System.arraycopy(envelope, 0, body, i, envelope.length);
        return body;
    }

    static byte[] hrPayload(int bpm, int tail0, int tail1, int tail2) {
        byte[] p = new byte[18];
        p[0] = 0x01;
        p[1] = (byte) bpm;
        p[5] = 0x3C;
        p[6] = 0x2A;
        p[15] = (byte) tail0;
        p[16] = (byte) tail1;
        p[17] = (byte) tail2;
        return p;
    }

    static byte[] metadataBody(int service, String marker) {
        byte[] text = marker.getBytes(StandardCharsets.US_ASCII);
        byte[] meta = new byte[2 + text.length];
        meta[0] = 0x12;
        meta[1] = (byte) text.length;
        System.arraycopy(text, 0, meta, 2, text.length);
        byte[] sub = new byte[2 + meta.length];
        sub[0] = 0x08;
        sub[1] = (byte) service;
        System.arraycopy(meta, 0, sub, 2, meta.length);
        byte[] body = new byte[2 + sub.length];
        body[0] = 0x32;
        body[1] = (byte) sub.length;
        System.arraycopy(sub, 0, body, 2, sub.length);
        return body;
    }

    static void testHeartRate() {
        check("heart-rate AACP 1.3 service frames and control frame bytes", () -> {
            eqHex(HeartRate.connectServiceFrame(0), "00000000010003000000000000000000", "connect service 0");
            eqHex(HeartRate.connectServiceFrame(4), "00000400010003000000000000000000", "connect service 4");
            eqHex(HeartRate.capabilitiesServiceFrame(0), "04000000010000", "caps service 0");
            eqHex(HeartRate.capabilitiesServiceFrame(4), "04000400010000", "caps service 4");
            HeartRate.Connection c = new HeartRate.Connection();
            eq(c.serviceId(), 19, "legacy HR service fallback");
            eqHex(c.startFrame(19), "04000400170000001000100008E346420B081310021A050140420F00", "HR start frame");
            eqHex(c.stopFrame(19), "04000400170000001000100008E446420B081310021A050100000000", "HR stop frame");
            ok(HeartRate.isRtBuddyFrame(c.startFrame(19)), "control frame matches RTBuddy layout");
            ok(HeartRate.isRtBuddyFrame(hex("00000400010003000000000000000000")) == false, "service connect is not RTBuddy");
        });
        check("heart-rate live report decode and validation", () -> {
            HeartRate.Connection c = new HeartRate.Connection();
            byte[] report = rtBuddyFrame(heartRateBody(7, 1, 19, hrPayload(72, 0x10, 0x00, 0x80)));
            HeartRate.DecodeResult r = c.process(report);
            eq(r.samples.size(), 1, "one sample");
            eq(r.samples.get(0).bpm, 72, "bpm");
            eq(r.samples.get(0).sequence, 7, "sequence");
            ok(r.samples.get(0).atMillis > 0, "timestamp");

            // log type 3 is also live; type 2 is not.
            HeartRate.DecodeResult r3 = new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(8, 3, 19, hrPayload(88, 0x20, 0x02, 0x80))));
            eq(r3.samples.size(), 1, "log type 3 accepted");
            eq(r3.samples.get(0).bpm, 88, "log type 3 bpm");
            HeartRate.DecodeResult r2 = new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(9, 2, 19, hrPayload(88, 0x10, 0x00, 0x00))));
            eq(r2.samples.size(), 0, "non-live log type rejected");

            // bpm range and status tail checks.
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(10, 1, 19, hrPayload(29, 0x10, 0x00, 0x00)))).samples.size(), 0, "bpm too low");
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(11, 1, 19, hrPayload(221, 0x10, 0x00, 0x00)))).samples.size(), 0, "bpm too high");
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(12, 1, 19, hrPayload(70, 0x10, 0x02, 0x81)))).samples.size(), 0, "settling tail rejected");
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(13, 1, 19, hrPayload(70, 0x30, 0x00, 0x00)))).samples.size(), 0, "unknown tail rejected");
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(14, 1, 20, hrPayload(70, 0x10, 0x00, 0x00)))).samples.size(), 0, "wrong service rejected");
            byte[] shortPayload = Arrays.copyOf(hrPayload(70, 0x10, 0x00, 0x00), 17);
            eq(new HeartRate.Connection().process(rtBuddyFrame(heartRateBody(15, 1, 19, shortPayload))).samples.size(), 0, "short payload rejected");
        });
        check("heart-rate metadata service discovery and HostLibHID exclusion", () -> {
            HeartRate.Connection c = new HeartRate.Connection();
            HeartRate.DecodeResult meta = c.process(rtBuddyFrame(metadataBody(83, "HeartRateService")));
            ok(meta.metadataOnly, "metadata frame recognized");
            ok(c.discoveredFromMetadata(), "service discovered");
            eq(c.serviceId(), 83, "discovered service id");
            eq(c.process(rtBuddyFrame(heartRateBody(1, 1, 83, hrPayload(81, 0x10, 0x00, 0x00)))).samples.size(), 1, "discovered service data accepted");
            eq(c.process(rtBuddyFrame(heartRateBody(2, 1, 19, hrPayload(81, 0x10, 0x00, 0x00)))).samples.size(), 0, "legacy service ignored after discovery");

            c.process(rtBuddyFrame(metadataBody(83, "HostLibHID")));
            ok(!c.discoveredFromMetadata(), "HostLibHID clears discovered HR service");
            eq(c.process(rtBuddyFrame(heartRateBody(3, 1, 83, hrPayload(81, 0x10, 0x00, 0x00)))).samples.size(), 0, "HostLibHID service rejected");
            eq(c.serviceId(), 19, "legacy fallback allowed after other service excluded");

            c.process(rtBuddyFrame(metadataBody(19, "HostLibHID")));
            eq(c.serviceId(), -1, "legacy blocked when proved HostLibHID");
            eq(c.process(rtBuddyFrame(heartRateBody(4, 1, 19, hrPayload(81, 0x10, 0x00, 0x00)))).samples.size(), 0, "blocked legacy rejected");
        });
        check("heart-rate zones and distribution", () -> {
            eq(HeartRate.zoneIndex(94, 190), 0, "below target");
            eq(HeartRate.zoneIndex(100, 190), 1, "recovery");
            eq(HeartRate.zoneIndex(120, 190), 2, "endurance");
            eq(HeartRate.zoneIndex(140, 190), 3, "tempo");
            eq(HeartRate.zoneIndex(160, 190), 4, "threshold");
            eq(HeartRate.zoneIndex(180, 190), 5, "peak");
            eq(HeartRate.zoneIndex(240, 999), 5, "max HR clamped to 240");
            eq(HeartRate.zoneIndex(100, 50), 4, "max HR clamped to 120 (83% = threshold)");
            List<HeartRate.Sample> list = Arrays.asList(
                    new HeartRate.Sample(94, 1, 1), new HeartRate.Sample(100, 2, 2),
                    new HeartRate.Sample(120, 3, 3), new HeartRate.Sample(140, 4, 4),
                    new HeartRate.Sample(160, 5, 5), new HeartRate.Sample(180, 6, 6),
                    new HeartRate.Sample(185, 7, 7));
            int[] dist = HeartRate.zoneDistribution(list, 190);
            eq(Arrays.toString(dist), "[1, 1, 1, 1, 1, 2]", "zone distribution");
            List<HeartRate.Sample> sum = Arrays.asList(
                    new HeartRate.Sample(100, 1, 1), new HeartRate.Sample(120, 2, 2),
                    new HeartRate.Sample(140, 3, 3), new HeartRate.Sample(160, 4, 4));
            eq(HeartRate.zoneSummary(sum, 190), "恢复 25% · 耐力 25% · 节奏 25% · 阈值 25%", "zone summary");
            eq(HeartRate.zoneSummary(null, 190), "", "null zone summary");
            eq(HeartRate.zoneSummary(new ArrayList<HeartRate.Sample>(), 190), "", "empty zone summary");
        });
        check("StreamDecoder splits and coalesces RTBuddy heart-rate frames", () -> {
            byte[] hr1 = rtBuddyFrame(heartRateBody(1, 1, 19, hrPayload(75, 0x10, 0x00, 0x00)));
            byte[] hr2 = rtBuddyFrame(heartRateBody(2, 1, 19, hrPayload(78, 0x20, 0x00, 0x00)));
            byte[] req = Frames.message(Messages.batteryRequest()).encode();
            byte[] all = new byte[hr1.length + hr2.length + req.length];
            System.arraycopy(hr1, 0, all, 0, hr1.length);
            System.arraycopy(hr2, 0, all, hr1.length, hr2.length);
            System.arraycopy(req, 0, all, hr1.length + hr2.length, req.length);
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            List<byte[]> out = new ArrayList<>();
            for (int i = 0; i < all.length; i++) {
                // feed byte by byte: worst-case split including inside the RTBuddy header
                out.addAll(d.feed(new byte[]{all[i]}));
            }
            eq(out.size(), 3, "three frames out");
            eqHex(out.get(0), Bytes.hex(hr1), "first HR frame intact");
            eqHex(out.get(1), Bytes.hex(hr2), "second HR frame intact");
            eqHex(out.get(2), Bytes.hex(req), "standard frame intact");
            eq(d.pending(), 0, "no leftover bytes");
            HeartRate.Connection c = new HeartRate.Connection();
            eq(c.process(out.get(0)).samples.get(0).bpm, 75, "decoded first");
            eq(c.process(out.get(1)).samples.get(0).bpm, 78, "decoded second");
            Session s = new Session();
            List<Session.Event> ev = s.ingest(out.get(2));
            ok(ev.size() == 1 && ev.get(0) instanceof Session.UnknownEvent, "standard request frame still decoded by Session");

            // A normal 49-byte head-tracking notification (payload not starting with the RTBuddy header) still works.
            byte[] htPayload = new byte[49];
            htPayload[0] = 0x11;
            byte[] ht = new byte[6 + 49];
            ht[0] = 4; ht[2] = 4; ht[4] = 0x17;
            System.arraycopy(htPayload, 0, ht, 6, 49);
            Frames.StreamDecoder d2 = new Frames.StreamDecoder();
            List<byte[]> htOut = d2.feed(ht);
            eq(htOut.size(), 1, "standard head tracking frame emitted");
            eqHex(htOut.get(0), Bytes.hex(ht), "standard head tracking intact");
            List<Session.Event> htEv = new Session().ingest(htOut.get(0));
            eq(htEv.size(), 1, "head tracking event");
            ok(htEv.get(0) instanceof Session.HeadTrackingEvent, "head tracking typed event");

            // Unknown-length frame followed by an RTBuddy frame resynchronises on the RTBuddy boundary.
            byte[] unknown = hex("04 00 04 00 FF 00 01 02 03");
            byte[] combo = new byte[unknown.length + hr1.length];
            System.arraycopy(unknown, 0, combo, 0, unknown.length);
            System.arraycopy(hr1, 0, combo, unknown.length, hr1.length);
            Frames.StreamDecoder d3 = new Frames.StreamDecoder();
            List<byte[]> comboOut = d3.feed(combo);
            eq(comboOut.size(), 2, "unknown + HR frame split");
            eqHex(comboOut.get(1), Bytes.hex(hr1), "HR frame after unknown");
        });
        check("malformed RTBuddy frames never throw", () -> {
            java.util.Random rnd = new java.util.Random(99);
            HeartRate.Connection c = new HeartRate.Connection();
            for (int i = 0; i < 300; i++) {
                byte[] body = new byte[rnd.nextInt(64)];
                rnd.nextBytes(body);
                byte[] f = rtBuddyFrame(body);
                HeartRate.DecodeResult r = c.process(f);
                ok(r != null, "result");
            }
            // truncated and oversized frames are ignored safely
            HeartRate.DecodeResult none = c.process(hex("04000400170000001000"));
            eq(none.samples.size(), 0, "ignored short frame");
            ok(!HeartRate.isRtBuddyFrame(hex("04000400170000001000FFFF")), "oversized length rejected");
            // truncated RTBuddy frame stays buffered in StreamDecoder
            Frames.StreamDecoder d = new Frames.StreamDecoder();
            byte[] report = rtBuddyFrame(heartRateBody(1, 1, 19, hrPayload(72, 0x10, 0x00, 0x80)));
            List<byte[]> first = d.feed(Arrays.copyOf(report, 9));
            eq(first.size(), 0, "partial header waits");
            List<byte[]> rest = d.feed(Arrays.copyOfRange(report, 9, report.length));
            eq(rest.size(), 1, "rest completes frame");
            eqHex(rest.get(0), Bytes.hex(report), "split HR frame intact");
        });
    }

    // ---- Xiaomi / Redmi RCSP -----------------------------------------------
    static void testXiaomi() {
        check("Xiaomi/Redmi auth transform matches captured hardware vectors", () -> {
            String[][] vectors = {
                    {"385c2aecb03bfb32af3c54ec18db5c02", "99a16782b8e05df000099bc2cb3417bf"},
                    {"1afe43fbfaaa3afb29d1e6053c7c9475", "f011ccd271c9d429d14bd4887d825611"},
                    {"acbb8a57b2d58c8aa24d2fb232cbddb7", "e696a4c36f460b55ca6f5b8fb0a4c7f8"},
            };
            for (String[] v : vectors) {
                eqHex(XiaomiAuth.respond(hex(v[0])), v[1], "auth " + v[0]);
            }
        });
        check("Xiaomi RCSP frame encode/decode and fields", () -> {
            XiaomiProtocol.Frame cmd = XiaomiProtocol.Frame.command(XiaomiProtocol.APP_SETTINGS,
                    XiaomiProtocol.OP_GET_CONFIG, 0x2A, new byte[]{0x00, 0x07, 0x00, 0x0B});
            eqHex(cmd.encode(), "FEDCBA" + "C4" + "F3" + "0005" + "2A0007000B" + "EF", "command frame");
            ok(cmd.isCommand(), "is command");
            ok(cmd.wantsAnswer(), "wants answer");
            eq(cmd.app(), 4, "app id");
            eq(cmd.sequence(), 0x2A, "sequence");
            eq(cmd.status(), -1, "command status");
            eqHex(cmd.body(), "0007000B", "command body");
            XiaomiProtocol.Frame rsp = new XiaomiProtocol.Frame(0x07, XiaomiProtocol.OP_GET_CONFIG,
                    hex("00 2A 03 00 07 05"));
            ok(!rsp.isCommand(), "response");
            eq(rsp.status(), 0, "status ok");
            eq(rsp.sequence(), 0x2A, "response sequence");
            eqHex(rsp.body(), "03000705", "response body");
            XiaomiProtocol.Frame answer = XiaomiProtocol.Frame.answer(cmd, new byte[]{0x01, 0x02}, 0);
            eq(answer.isCommand(), false, "answer is response");
            eq(answer.status(), 0, "answer status");
            eq(answer.sequence(), 0x2A, "answer sequence");
            eqHex(answer.body(), "0102", "answer body");
        });
        check("Xiaomi RCSP Parser splits, coalesces and resyncs", () -> {
            byte[] f1 = XiaomiProtocol.Frame.command(1, XiaomiProtocol.OP_AUTH_CHECK, 1,
                    new byte[]{0x01, 0x02, 0x03}).encode();
            byte[] f2 = new XiaomiProtocol.Frame(0x01, XiaomiProtocol.OP_AUTH_CHECK,
                    hex("00 01 01 09 08 07")).encode();
            byte[] both = new byte[3 + f1.length + f2.length];
            both[0] = 0x11; both[1] = 0x22; both[2] = 0x33; // junk before first head
            System.arraycopy(f1, 0, both, 3, f1.length);
            System.arraycopy(f2, 0, both, 3 + f1.length, f2.length);
            XiaomiProtocol.Parser p = new XiaomiProtocol.Parser();
            List<XiaomiProtocol.Frame> out = new ArrayList<>();
            for (int i = 0; i < both.length; i++) {
                out.addAll(p.feed(new byte[]{both[i]})); // worst-case split at every byte
            }
            eq(out.size(), 2, "two frames from byte-by-byte feed");
            eq(out.get(0).opcode, 0x50, "first opcode");
            eq(out.get(0).sequence(), 1, "first sequence");
            eqHex(out.get(0).body(), "010203", "first body");
            eq(out.get(1).status(), 0, "second status");
            eqHex(out.get(1).body(), "01090807", "second body");
            eq(p.pendingBytes(), 0, "parser drained");
            // bad trailer: parser skips the false head and finds the real frame after it
            byte[] bad = hex("FEDCBA 04 02 0001 00 EE"); // wrong trailer
            byte[] good = XiaomiProtocol.Frame.command(4, 0x02, 5, new byte[]{(byte) 0xFF}).encode();
            byte[] combo = new byte[bad.length + good.length];
            System.arraycopy(bad, 0, combo, 0, bad.length);
            System.arraycopy(good, 0, combo, bad.length, good.length);
            XiaomiProtocol.Parser p2 = new XiaomiProtocol.Parser();
            List<XiaomiProtocol.Frame> out2 = p2.feed(combo);
            eq(out2.size(), 1, "false trailer rejected, next frame parsed");
            eq(out2.get(0).opcode, 0x02, "real frame opcode");
            eq(out2.get(0).sequence(), 5, "real frame sequence");
        });
        check("Xiaomi GET_TARGET_INFO parsing (name/version/VID:PID/battery)", () -> {
            byte[] name = "Redmi Buds 6 Play".getBytes(StandardCharsets.UTF_8);
            byte[] body = new byte[0];
            body = concatBytes(body, tlv8(0, name));
            body = concatBytes(body, tlv8(1, hex("20 22 20 22")));
            body = concatBytes(body, tlv8(3, hex("27 17 50 9b")));
            body = concatBytes(body, tlv8(5, new byte[]{0}));
            body = concatBytes(body, tlv8(7, hex("e4 e4 32")));
            XiaomiProtocol.TargetInfo info = XiaomiProtocol.parseTargetInfo(body);
            eq(info.name, "Redmi Buds 6 Play", "name");
            eq(info.version, "2.0.2.2.2.0.2.2", "version nibbles");
            eq(info.vendor, 0x2717, "vendor id");
            eq(info.product, 0x509B, "product id");
            eq(info.left.level, 100, "left level");
            eq(info.left.charging, true, "left charging");
            eq(info.right.level, 100, "right level");
            eq(info.right.charging, true, "right charging");
            eq(info.caseBattery.level, 50, "case level");
            eq(info.caseBattery.charging, false, "case not charging");
            // undocked example: 61 63 ff
            XiaomiProtocol.TargetInfo docked = XiaomiProtocol.parseTargetInfo(tlv8(7, hex("e1 e3 ff")));
            eq(docked.left.level, 97, "left 97");
            eq(docked.right.level, 99, "right 99");
            eq(docked.caseBattery.level, -1, "case unknown");
            // quantity fallback when no multi-battery
            XiaomiProtocol.TargetInfo single = XiaomiProtocol.parseTargetInfo(tlv8(2, new byte[]{42}));
            eq(single.left.level, 42, "quantity fallback");
            // malformed TLVs never throw
            XiaomiProtocol.parseTargetInfo(hex("FF FF 00 05 01 02"));
        });
        check("Xiaomi device config TLV and command params", () -> {
            XiaomiProtocol.ConfigItem eqItem = new XiaomiProtocol.ConfigItem(7, new byte[]{5});
            eqHex(eqItem.encode(), "03 00 07 05", "config item encode");
            List<XiaomiProtocol.ConfigItem> items = XiaomiProtocol.parseConfig(hex("03 00 07 05 02 00 0B 04 00 0C 08 00"));
            eq(items.size(), 2, "empty value item skipped");
            eq(items.get(0).id, 7, "eq id");
            eqHex(items.get(0).value, "05", "eq value");
            eq(items.get(1).id, 12, "in-ear id");
            eqHex(items.get(1).value, "0800", "in-ear value");
            eqHex(XiaomiProtocol.getConfigParams(7, 11), "0007 000B", "get config params");
            eqHex(XiaomiProtocol.noiseSwitchParams(2), "02 04 02", "noise switch transparency");
            eqHex(XiaomiProtocol.findDeviceValue(true, 3), "01 03", "find device ring both");
            eq(XiaomiProtocol.parseInEar(0x0C).label(), "双耳佩戴", "both worn");
            eq(XiaomiProtocol.parseInEar(0x00).label(), "未佩戴", "nothing");
            eq(XiaomiProtocol.parseInEar(0x02).label(), "左耳在盒", "left in case");
            eq(XiaomiProtocol.parseInEar(0x04).label(), "右耳佩戴", "right worn");
            eq(XiaomiProtocol.eqPresetName(5), "低音增强", "eq name");
            eq(XiaomiProtocol.noiseName(1), "降噪", "noise name");
            ok(XiaomiProtocol.isXiaomiName("Redmi Buds 6 Play"), "redmi name");
            ok(XiaomiProtocol.isXiaomiName("Xiaomi Buds 5 Pro"), "xiaomi name");
            ok(XiaomiProtocol.isXiaomiName("POCO Buds Pro"), "poco name");
            ok(!XiaomiProtocol.isXiaomiName("AirPods Pro"), "airpods not xiaomi");
            ok(!XiaomiProtocol.isXiaomiName("Mi Band"), "mi band not earbuds");
        });
    }

    static void testMalformedXiaomiAndFirmware() {
        check("malformed Xiaomi/Firmware inputs never throw", () -> {
            java.util.Random rnd = new java.util.Random(20261228);
            for (int i = 0; i < 250; i++) {
                byte[] junk = new byte[rnd.nextInt(96)];
                rnd.nextBytes(junk);
                XiaomiProtocol.Parser parser = new XiaomiProtocol.Parser();
                parser.feed(junk);
                parser.feed(junk);
                XiaomiProtocol.parseTargetInfo(junk);
                XiaomiProtocol.parseConfig(junk);
                XiaomiProtocol.formatVersion(junk);
                if (junk.length > 0) XiaomiProtocol.parseInEar(junk[0]);
                String text = new String(junk, StandardCharsets.ISO_8859_1);
                Firmware.parseAppleSupport(text);
                Firmware.parseXiaomiReadme(text);
                Firmware.compareVersions(text, "1.0");
            }
            XiaomiProtocol.Parser p = new XiaomiProtocol.Parser();
            eq(p.feed(hex("FEDCBA C4 F3 FFFF")).size(), 0, "oversized length yields no frame");
            ok(p.pendingBytes() <= 2, "parser keeps at most a prefix tail");
            eq(Firmware.parseAppleSupport(null).size(), 0, "null Apple html");
            eq(Firmware.parseXiaomiReadme(null).size(), 0, "null Xiaomi markdown");
            eq(Firmware.checkApple(null, null, null).status, Firmware.Status.UNKNOWN, "null Apple lookup");
            eq(Firmware.checkXiaomi("Unknown", -1, -1, "", null).status, Firmware.Status.UNKNOWN, "empty Xiaomi lookup");
            try {
                XiaomiAuth.respond(new byte[5]);
                throw new AssertionError("expected IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
            }
        });
    }


    static void testAppleAttAndBleHeartRate() {
        check("Apple ATT PDU and transparency/hearing-aid/loud-sound codecs", () -> {
            eqHex(AppleAtt.readRequest(0x18), "0A1800", "read request");
            eqHex(AppleAtt.writeRequest(0x1B, new byte[]{1}), "121B0001", "write request");
            AppleAtt.Notification n = AppleAtt.parseNotification(hex("1B 18 00 01 02 03"));
            ok(n != null, "notification parsed");
            eq(n.handle, 0x18, "notification handle");
            eqHex(n.value, "010203", "notification value");
            eq(AppleAtt.parseNotification(hex("0B 01")), null, "non-notification rejected");
            eqHex(AppleAtt.readResponseValue(hex("0B 11 22")), "1122", "read response value");
            ok(AppleAtt.isWriteResponse(hex("13")), "write response");
            ok(!AppleAtt.isWriteResponse(hex("12")), "write request not response");
            ok(AppleAtt.parseLoudSoundReduction(new byte[]{1}), "loud on");
            ok(!AppleAtt.parseLoudSoundReduction(new byte[]{0}), "loud off");
            eqHex(AppleAtt.loudSoundReductionValue(true), "01", "loud value on");

            AppleAtt.TransparencySettings t = new AppleAtt.TransparencySettings();
            t.enabled = true;
            t.leftEq[0] = 0.25f; t.rightEq[7] = -0.5f;
            t.leftAmplification = 0.2f; t.rightAmplification = 0.6f;
            t.leftTone = -0.2f; t.rightTone = -0.2f;
            t.leftConversationBoost = true; t.rightConversationBoost = false;
            t.leftAmbientNoiseReduction = 0.4f; t.rightAmbientNoiseReduction = 0.4f;
            eq(Math.round(t.netAmplification() * 100), 40, "net amplification");
            eq(Math.round(t.balance() * 100), 40, "balance");
            byte[] t100 = AppleAtt.encodeTransparency(t);
            eq(t100.length, 100, "transparency 100");
            AppleAtt.TransparencySettings t2 = AppleAtt.parseTransparency(t100);
            ok(t2 != null && t2.enabled, "transparency parsed");
            eq(Math.round(t2.leftAmplification * 100), 20, "left amp");
            eq(Math.round(t2.rightAmplification * 100), 60, "right amp");
            eq(t2.leftConversationBoost, true, "left conv");
            eq(t2.rightConversationBoost, false, "right conv");
            eq(t2.ownVoiceAmplification, null, "no own voice in 100-byte payload");
            t2.setNetAmplification(-0.5f);
            eq(Math.round(t2.leftAmplification * 100), -70, "net set keeps balance - left");
            eq(Math.round(t2.rightAmplification * 100), -30, "net set keeps balance - right");
            t2.ownVoiceAmplification = 0.3f;
            byte[] t104 = AppleAtt.encodeTransparency(t2);
            eq(t104.length, 104, "transparency 104");
            eq(AppleAtt.parseTransparency(t104).ownVoiceAmplification, 0.3f, "own voice round trip");
            eq(AppleAtt.parseTransparency(new byte[99]), null, "short transparency rejected");
            byte[] badFloat = t100.clone();
            badFloat[4] = (byte) 0xFF; badFloat[5] = (byte) 0xFF; badFloat[6] = (byte) 0xFF; badFloat[7] = (byte) 0x7F;
            eq(AppleAtt.parseTransparency(badFloat), null, "NaN float rejected");

            byte[] raw = new byte[104];
            raw[0] = 0x02; raw[1] = 0x02; raw[2] = 0x60; raw[3] = 0x00;
            AppleAtt.HearingAidSettings h = AppleAtt.parseHearingAid(raw);
            ok(h != null, "hearing aid parsed");
            eq(h.netAmplification(), 0f, "default gain");
            h.setNetAmplification(0.5f);
            h.setBalance(-0.2f);
            h.setNetTone(0.1f);
            h.setConversationBoost(true);
            h.setNetAmbientNoiseReduction(0.25f);
            h.ownVoiceAmplification = 0.4f;
            byte[] patched = AppleAtt.patchHearingAid(raw, h);
            ok(patched != null, "hearing aid patched");
            eq((int) (patched[2] & 0xFF), 0x64, "magic byte updated");
            AppleAtt.HearingAidSettings h2 = AppleAtt.parseHearingAid(patched);
            eq(Math.round(h2.leftAmplification * 100), 60, "hearing left amp");
            eq(Math.round(h2.rightAmplification * 100), 40, "hearing right amp");
            eq(Math.round(h2.leftTone * 100), 10, "hearing tone");
            eq(h2.leftConversationBoost, true, "hearing conv");
            eq(Math.round(h2.leftAmbientNoiseReduction * 100), 25, "hearing ambient");
            eq(Math.round(h2.ownVoiceAmplification * 100), 40, "hearing own voice");
            eq(AppleAtt.parseHearingAid(new byte[103]), null, "short hearing rejected");
        });
        check("standard BLE Heart Rate Measurement decoding (Powerbeats Pro 2)", () -> {
            BleHeartRate.Sample s8 = BleHeartRate.parse(hex("06 48"), 1000);
            ok(s8 != null, "8-bit parsed");
            eq(s8.bpm, 72, "8-bit bpm");
            eq(s8.contactSupported, true, "contact supported");
            eq(s8.contactDetected, true, "contact detected");
            eq(s8.atMillis, 1000L, "timestamp");
            BleHeartRate.Sample s0 = BleHeartRate.parse(hex("00 3C"), 1);
            eq(s0.bpm, 60, "no-contact flags bpm");
            eq(s0.contactSupported, false, "contact unsupported");
            BleHeartRate.Sample s16 = BleHeartRate.parse(hex("07 8C 00"), 1);
            eq(s16.bpm, 140, "16-bit bpm");
            BleHeartRate.Sample full = BleHeartRate.parse(hex("1E 46 64 00 00 04 00 03"), 5);
            ok(full != null, "energy+rr parsed");
            eq(full.bpm, 70, "full bpm");
            eq(full.energyExpended, 100, "energy");
            eq(full.rrIntervals.length, 2, "two rr");
            eq(full.rrIntervals[0], 1024, "rr1");
            eq(full.rrIntervals[1], 768, "rr2");
            eq(BleHeartRate.parse(hex("06 0A"), 1), null, "bpm too low rejected");
            eq(BleHeartRate.parse(hex("07 2C 01"), 1), null, "bpm too high rejected");
            eq(BleHeartRate.parse(hex("06"), 1), null, "truncated rejected");
            ok(BleHeartRate.isPowerbeatsIdentity("Powerbeats Pro 2", null), "powerbeats name");
            ok(BleHeartRate.isPowerbeatsIdentity("My Gym Buds", "A3157"), "renamed powerbeats by model number");
            ok(BleHeartRate.isPowerbeatsIdentity(null, "a3157"), "model number case-insensitive");
            ok(BleHeartRate.isPowerbeatsIdentity(null, "a3158"), "powerbeats sibling model number");
            ok(!BleHeartRate.isPowerbeatsIdentity("AirPods Pro", "A3063"), "airpods not powerbeats");
            ok(!BleHeartRate.isPowerbeatsIdentity("Beats Studio Buds", null), "other beats not powerbeats");
            BleHeartRate.Sample contactNot = BleHeartRate.parse(hex("04 4B"), 1);
            eq(contactNot.contactSupported, true, "contact supported only");
            eq(contactNot.contactDetected, false, "contact not detected");
        });
    }

    static void testXiaomiAdvanced() {
        check("Xiaomi touch/noise-level advanced config encoding", () -> {
            byte[] touch = hex("04 01 03 01 01 03 02 08 08 03 08 08");
            int[] single = XiaomiProtocol.touchForSlot(touch, XiaomiProtocol.TOUCH_SLOT_SINGLE);
            ok(single != null, "single slot");
            eq(single[0], 1, "single left");
            eq(single[1], 3, "single right");
            int[] dbl = XiaomiProtocol.touchForSlot(touch, XiaomiProtocol.TOUCH_SLOT_DOUBLE);
            eq(dbl[0], 1, "double left");
            eq(XiaomiProtocol.touchForSlot(touch, XiaomiProtocol.TOUCH_SLOT_SLIDE), null, "missing slide");
            eq(XiaomiProtocol.touchForSlot(hex("00 01 03"), XiaomiProtocol.TOUCH_SLOT_SINGLE)[0], 1, "slot 0 alias single");
            eqHex(XiaomiProtocol.encodeTouchSlot(1, 1, 0xFF), "0101FF", "touch write triple");
            eqHex(XiaomiProtocol.noiseLevelValue(2, 2), "0202", "noise level value");
            eq(XiaomiProtocol.touchActionName(6), "降噪切换", "touch action name");
            eq(XiaomiProtocol.touchActionShort(1), "播放/暂停", "touch action short");
            eq(XiaomiProtocol.touchSlotName(3), "长按", "touch slot name");
            eq(XiaomiProtocol.touchSlotName(4), "单击", "touch slot name single");
        });
        check("Xiaomi extended config codecs (scene/spatial/immersion/answer/volume/fit)", () -> {
            eq(XiaomiProtocol.parseSceneRendering(new byte[]{0}), 0, "scene off");
            eq(XiaomiProtocol.parseSceneRendering(new byte[]{1, 3}), 3, "scene video");
            eq(XiaomiProtocol.parseSceneRendering(new byte[]{1, 9}), -1, "scene invalid mode");
            eq(XiaomiProtocol.parseSceneRendering(new byte[0]), -1, "scene empty");
            eqHex(XiaomiProtocol.sceneRenderingValue(0), "00", "scene off value");
            eqHex(XiaomiProtocol.sceneRenderingValue(5), "0105", "scene audiobook value");
            eq(XiaomiProtocol.sceneRenderingValue(6), null, "scene out of range");
            eq(XiaomiProtocol.sceneName(4), "游戏", "scene name");

            eq(XiaomiProtocol.parseCommutingImmersion(new byte[]{2}), 2, "immersion subway");
            eq(XiaomiProtocol.parseCommutingImmersion(new byte[]{3, 9}), 3, "immersion ignores cause byte");
            eq(XiaomiProtocol.parseCommutingImmersion(new byte[]{4}), -1, "immersion invalid");
            eqHex(XiaomiProtocol.commutingImmersionValue(1), "01", "immersion value");
            eq(XiaomiProtocol.commutingImmersionValue(-1), null, "immersion negative");
            eq(XiaomiProtocol.commutingImmersionName(3), "高铁", "immersion name");

            eq(XiaomiProtocol.parseSpatialAudioMode(new byte[]{1}), 1, "spatial dolby");
            eq(XiaomiProtocol.parseSpatialAudioMode(new byte[]{2}), -1, "spatial invalid");
            eqHex(XiaomiProtocol.spatialAudioModeValue(0), "00", "spatial value");
            eq(XiaomiProtocol.spatialAudioModeValue(2), null, "spatial out of range");

            eq(XiaomiProtocol.parseAutoAnswerDelay(new byte[]{0, 9}), 0, "answer off ignores seconds");
            eq(XiaomiProtocol.parseAutoAnswerDelay(new byte[]{1, 10}), 10, "answer 10s");
            eq(XiaomiProtocol.parseAutoAnswerDelay(new byte[]{1, (byte) 255}), 255, "answer always");
            eq(XiaomiProtocol.parseAutoAnswerDelay(new byte[]{1, 7}), -1, "answer invalid seconds");
            eqHex(XiaomiProtocol.autoAnswerDelayValue(0), "0000", "answer off value");
            eqHex(XiaomiProtocol.autoAnswerDelayValue(15), "010F", "answer 15s value");
            eq(XiaomiProtocol.autoAnswerDelayValue(20), null, "answer invalid code");
            eq(XiaomiProtocol.autoAnswerDelayName(10), "10 秒", "answer name");

            XiaomiProtocol.PromptVolume pv = XiaomiProtocol.parsePromptVolume(new byte[]{60, 70, 100, 0});
            ok(pv != null && pv.hasRange, "prompt volume range");
            eq(pv.current, 60, "prompt current");
            eq(pv.maximum, 100, "prompt max");
            eq(pv.minimum, 0, "prompt min");
            XiaomiProtocol.PromptVolume pv1 = XiaomiProtocol.parsePromptVolume(new byte[]{50});
            ok(pv1 != null && !pv1.hasRange && pv1.current == 50, "prompt single byte");
            eq(XiaomiProtocol.parsePromptVolume(new byte[]{60, 70, 10, 20}), null, "prompt max<min invalid");
            eq(XiaomiProtocol.parsePromptVolume(new byte[0]), null, "prompt empty");
            eqHex(XiaomiProtocol.promptVolumeValue(100), "64", "prompt volume value");
            eq(XiaomiProtocol.promptVolumeValue(300), null, "prompt volume out of range");

            eq(XiaomiProtocol.parseSpatialAudioRaw(new byte[]{0x1D}), 0x1D, "spatial raw");
            eq(XiaomiProtocol.parseSpatialAudioRaw(new byte[0]), -1, "spatial empty");
            ok(XiaomiProtocol.spatialAudioEnabled(0x01), "spatial bit0");
            ok(XiaomiProtocol.spatialHeadTracking(0x08), "head tracking bit3");
            eq(XiaomiProtocol.spatialAudioPreference(0x06), 3, "spatial preference bits1-2");
            ok(XiaomiProtocol.spatialVirtualSurround(0x10), "virtual surround bit4");
            eqHex(XiaomiProtocol.encodeSpatialAudio(0x10, true, true, 1), "1B", "spatial encode preserves bit4");
            eqHex(XiaomiProtocol.encodeSpatialAudio(0x00, false, false, 0), "00", "spatial encode off");
            eq(XiaomiProtocol.encodeSpatialAudio(-1, true, false, 0), null, "spatial invalid raw");
            eq(XiaomiProtocol.parsePersonalSpatialFlag(new byte[]{5}), 1, "personal flag nonzero");
            eq(XiaomiProtocol.parsePersonalSpatialFlag(new byte[]{0}), 0, "personal flag zero");
            eq(XiaomiProtocol.parsePersonalSpatialFlag(new byte[0]), -1, "personal flag empty");
            eq(XiaomiProtocol.parseSwimLength(new byte[]{1}), 1, "swim 25m");
            eq(XiaomiProtocol.parseSwimLength(new byte[]{2}), 2, "swim 50m");
            eq(XiaomiProtocol.parseSwimLength(new byte[]{(byte) 255}), 255, "swim custom");
            eq(XiaomiProtocol.parseSwimLength(new byte[]{3}), -1, "swim invalid");
            eqHex(XiaomiProtocol.swimLengthValue(1), "01", "swim value 25");
            eqHex(XiaomiProtocol.swimLengthValue(2), "02", "swim value 50");
            eq(XiaomiProtocol.swimLengthValue(255), null, "swim custom not writable");
            eq(XiaomiProtocol.swimLengthName(2), "50 米", "swim name");

            eq(XiaomiProtocol.noiseLevelValues(XiaomiProtocol.NOISE_ANC)[3], 4, "ANC wind resistance level code");
            eq(XiaomiProtocol.noiseLevelValues(XiaomiProtocol.NOISE_TRANSPARENCY)[3], 3, "transparency voice+ level code");
            eq(XiaomiProtocol.noiseLevelNames(XiaomiProtocol.NOISE_ANC)[3], "抗风噪", "ANC wind name");
            eq(XiaomiProtocol.noiseLevelNames(XiaomiProtocol.NOISE_TRANSPARENCY)[3], "增强人声+", "transparency voice+ name");
            eq(XiaomiProtocol.noiseLevelIndex(XiaomiProtocol.NOISE_ANC, 4), 3, "ANC wind index");
            eq(XiaomiProtocol.noiseLevelIndex(XiaomiProtocol.NOISE_ANC, 3), -1, "ANC voice+ not supported");
            ok(XiaomiProtocol.isNoiseLevelSupported(XiaomiProtocol.NOISE_TRANSPARENCY, 3), "transparency level 3 supported");
            ok(!XiaomiProtocol.isNoiseLevelSupported(XiaomiProtocol.NOISE_OFF, 0), "off has no levels");
            ok(!XiaomiProtocol.isNoiseLevelSupported(XiaomiProtocol.NOISE_ANC, 9), "unknown level rejected");
            XiaomiProtocol.CaseSoundSetting[] cs = XiaomiProtocol.parseCaseSoundSettings(
                    hex("00 03 02 05 01 04 04 06 02 02 00 03"));
            ok(cs != null && cs.length == 3, "case sound settings parsed");
            eq(cs[0].kind, 0, "case kind open");
            eq(cs[0].sound, 3, "case sound id");
            eq(cs[0].volume, 2, "case volume");
            eq(cs[0].steps, 5, "case steps");
            eq(cs[2].kind, 2, "case kind charging");
            eq(XiaomiProtocol.parseCaseSoundSettings(hex("00 03 05 05")), null, "case volume>=steps rejected");
            eq(XiaomiProtocol.parseCaseSoundSettings(hex("03 03 02 05")), null, "case invalid kind rejected");
            eq(XiaomiProtocol.parseCaseSoundSettings(hex("00 03 02 00")), null, "case zero steps rejected");
            eq(XiaomiProtocol.parseCaseSoundSettings(hex("00 03 02")), null, "case truncated rejected");
            eqHex(XiaomiProtocol.caseSoundVolumeValue(1, 4), "010104", "case volume write value");
            eq(XiaomiProtocol.caseSoundVolumeValue(3, 1), null, "case write invalid kind");
            eq(XiaomiProtocol.caseSoundVolumeValue(0, 256), null, "case write invalid volume");
            eq(XiaomiProtocol.caseSoundKindName(2), "充电", "case kind name");
            eqHex(XiaomiProtocol.dialogueDurationValue(0), "00", "dialogue 10s value");
            eqHex(XiaomiProtocol.dialogueDurationValue(2), "02", "dialogue 30s value");
            eq(XiaomiProtocol.dialogueDurationValue(3), null, "dialogue invalid index");
            eq(XiaomiProtocol.dialogueDurationName(1), "20 秒", "dialogue name");
            java.util.Set<Integer> ids2 = new java.util.HashSet<>();
            for (int id : XiaomiProtocol.ALL_CONFIG_IDS) ok(ids2.add(id), "duplicate id " + id);
            ok(ids2.contains(XiaomiProtocol.CONFIG_ASSISTANT_WAKE), "assistant wake id included");
            ok(ids2.contains(XiaomiProtocol.CONFIG_ASSISTANT_DIALOGUE), "assistant dialogue id included");
            XiaomiProtocol.CustomEq ceq = XiaomiProtocol.parseCustomEq(
                    hex("01 0A 0A 00 01 02 45 51 03 64 00 00 E8 03 02 A0 0F 83"));
            ok(ceq != null, "custom eq parsed");
            eq(ceq.mode, 10, "custom eq mode");
            eq(ceq.maxDb, 10, "custom eq maxDb");
            eq(ceq.name, "EQ", "custom eq name");
            eq(ceq.bandCount, 3, "custom eq band count");
            eq(ceq.freqHz[0], 100, "custom eq freq 100");
            eq(ceq.freqHz[1], 1000, "custom eq freq 1000");
            eq(ceq.freqHz[2], 4000, "custom eq freq 4000");
            eq(ceq.gains[0], 0, "custom eq gain 0");
            eq(ceq.gains[1], 2, "custom eq positive gain");
            eq(ceq.gains[2], -3, "custom eq negative gain");
            eqHex(XiaomiProtocol.customEqWriteValue(ceq, new int[]{0, 2, -3}),
                    "010A0101010003 640000 E80302 A00F83", "custom eq write round trip");
            eqHex(XiaomiProtocol.customEqWriteValue(ceq, new int[]{1, -2, 50}),
                    "010A0101010003 640001 E80382 A00F0A", "custom eq write clamps and encodes");
            eq(XiaomiProtocol.customEqWriteValue(ceq, new int[]{1, 2}), null, "custom eq wrong band count rejected");
            eq(XiaomiProtocol.customEqWriteValue(null, new int[]{1}), null, "custom eq null rejected");
            eqHex(XiaomiProtocol.customEqResetValue(), "04010101", "custom eq reset value");
            eq(XiaomiProtocol.customEqFreqLabel(1000), "1 kHz", "custom eq freq label khz");
            eq(XiaomiProtocol.customEqFreqLabel(1500), "1500 Hz", "custom eq freq label hz");
            XiaomiProtocol.CustomEq zeroMax = XiaomiProtocol.parseCustomEq(
                    hex("01 0A 00 00 01 00 01 64 00 05"));
            ok(zeroMax != null && zeroMax.maxDb == 10 && zeroMax.gains[0] == 5, "custom eq zero maxDb defaults 10");
            eq(XiaomiProtocol.parseCustomEq(hex("02 0A 0A 00 01 00 01 64 00 00")), null, "custom eq wrong report kind");
            eq(XiaomiProtocol.parseCustomEq(hex("01 0A 0A 00 01 00 20 64 00 00")), null, "custom eq huge band count rejected");
            eq(XiaomiProtocol.parseCustomEq(new byte[0]), null, "custom eq empty rejected");

            int[] cyc = XiaomiProtocol.parseNoiseCycle(new byte[]{7, 5});
            eq(cyc[0], 7, "cycle left mask");
            eq(cyc[1], 5, "cycle right mask");
            eq(XiaomiProtocol.parseNoiseCycle(new byte[]{0, 7}), null, "cycle zero mask rejected");
            eq(XiaomiProtocol.parseNoiseCycle(new byte[]{8, 7}), null, "cycle out-of-range mask rejected");
            eq(XiaomiProtocol.parseNoiseCycle(new byte[]{7}), null, "cycle truncated");
            eqHex(XiaomiProtocol.noiseCycleValue(0, 3), "03FF", "cycle left write leaves right");
            eqHex(XiaomiProtocol.noiseCycleValue(1, 6), "FF06", "cycle right write leaves left");
            eq(XiaomiProtocol.noiseCycleValue(0, 0), null, "cycle empty mask rejected");
            eq(XiaomiProtocol.noiseCycleValue(2, 1), null, "cycle invalid side");

            int[] fit = XiaomiProtocol.parseFitResult(new byte[]{1, 2});
            eq(fit[0], 1, "fit left ok");
            eq(fit[1], 2, "fit right bad");
            int[] partial = XiaomiProtocol.parseFitResult(new byte[]{0, 2});
            eq(partial[0], -1, "fit left unknown");
            eq(partial[1], 2, "fit right bad partial");
            eq(XiaomiProtocol.parseFitResult(new byte[]{0, 0}), null, "fit no valid side");
            eq(XiaomiProtocol.parseFitResult(new byte[]{1}), null, "fit truncated");
            eq(XiaomiProtocol.fitResultName(1), "贴合良好", "fit name ok");
            eq(XiaomiProtocol.fitResultName(2), "贴合不佳", "fit name bad");

            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (int id : XiaomiProtocol.ALL_CONFIG_IDS) ok(ids.add(id), "duplicate config id " + id);
            ok(ids.contains(XiaomiProtocol.CONFIG_SCENE_RENDERING), "scene id included");
            ok(ids.contains(XiaomiProtocol.CONFIG_FIT_SUPPORT), "fit support id included");
            ok(ids.contains(XiaomiProtocol.CONFIG_PROMPT_VOLUME), "prompt volume id included");
        });
    }
    static void testHearingTest() {
        check("hearing screening state machine and audiogram interpolation", () -> {
            HearingTest t = new HearingTest();
            eq(t.ear(), 0, "starts with left ear");
            eq(t.freqHz(), 500, "starts at 500 Hz");
            eq(t.level(), 40, "starts at 40 dB HL");
            eq(t.completedSteps(), 0, "no completed steps");
            int[][] targets = {{20, 35, 50, 65, 80}, {10, 25, 40, 55, 70}};
            int guard = 0;
            while (!t.isDone() && guard++ < 500) {
                boolean heard = t.level() >= targets[t.ear()][t.testIndex()];
                t.respond(heard);
            }
            ok(t.isDone(), "test completes");
            eq(t.completedSteps(), 10, "all ten steps completed");
            int[][] measured = t.measured();
            eq(measured[0][0], 20, "left 500");
            eq(measured[0][1], 35, "left 1000");
            eq(measured[0][2], 50, "left 2000");
            eq(measured[0][3], 65, "left 4000");
            eq(measured[0][4], 80, "left 8000");
            eq(measured[1][0], 10, "right 500");
            eq(measured[1][1], 25, "right 1000");
            eq(measured[1][2], 40, "right 2000");
            eq(measured[1][3], 55, "right 4000");
            eq(measured[1][4], 70, "right 8000");
            int[][] bands = t.bands();
            eq(bands[0][0], 20, "left 250 interpolated from 500");
            eq(bands[0][4], 58, "left 3000 average rounded");
            eq(bands[0][6], 73, "left 6000 average rounded");
            eq(bands[1][4], 48, "right 3000 average rounded");
            eq(bands[1][6], 63, "right 6000 average rounded");
            HearingTest.Step again = t.respond(true);
            ok(again.allDone, "responses after done ignored");
            eq(t.measured()[0][0], 20, "post-done response does not change data");

            HearingTest allHeard = new HearingTest();
            while (!allHeard.isDone()) allHeard.respond(true);
            for (int e = 0; e < 2; e++) {
                for (int i = 0; i < 5; i++) eq(allHeard.measured()[e][i], 0, "all-heard threshold 0");
                for (int i = 0; i < 8; i++) eq(allHeard.bands()[e][i], 0, "all-heard band 0");
            }
            HearingTest allMissed = new HearingTest();
            int guard2 = 0;
            while (!allMissed.isDone() && guard2++ < 500) allMissed.respond(false);
            ok(allMissed.isDone(), "all-missed completes at max level");
            for (int i = 0; i < 5; i++) eq(allMissed.measured()[0][i], 100, "all-missed threshold 100");
            ok(guard2 < 200, "all-missed stays bounded");
        });
    }

    static byte[] tlv8(int type, byte[] value) {
        byte[] out = new byte[2 + value.length];
        out[0] = (byte) (value.length + 1);
        out[1] = (byte) type;
        System.arraycopy(value, 0, out, 2, value.length);
        return out;
    }

    static byte[] concatBytes(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    // ---- Firmware catalog --------------------------------------------------
    static void testFirmware() {
        check("firmware Apple support HTML parsing and lookup", () -> {
            String html = "<html><body><h2>Latest AirPods firmware versions</h2><ul>"
                    + "<li class=\"gb-list_item\"><p class=\"gb-paragraph\">AirPods Pro 3: 9B47</p></li>"
                    + "<li><p>AirPods 4 with Active Noise Cancellation: 9C01</p></li>"
                    + "<li><p>AirPods Max 1 (USB-C):&nbsp;7E108</p></li>"
                    + "<li><p>Not a firmware line</p></li></ul></body></html>";
            Map<String, String> parsed = Firmware.parseAppleSupport(html);
            eq(parsed.get("AirPods Pro 3"), "9B47", "Pro 3 version");
            eq(parsed.get("AirPods 4 with Active Noise Cancellation"), "9C01", "ANC version");
            eq(parsed.get("AirPods Max 1 (USB-C)"), "7E108", "Max version");
            eq(parsed.size(), 3, "only firmware lines");
            Map<String, String> base = Firmware.appleBaseline();
            eq(base.get("AirPods Pro 3"), "9B47", "baseline Pro 3");
            Firmware.Result cur = Firmware.checkApple("airpodspro3", "9B47", null);
            eq(cur.status, Firmware.Status.CURRENT, "current");
            eq(cur.source, Firmware.SOURCE_LOCAL, "baseline source");
            Firmware.Result baseCur2 = Firmware.checkApple("airpodspro3", "9B47", base);
            eq(baseCur2.status, Firmware.Status.CURRENT, "explicit catalog current");
            eq(baseCur2.source, Firmware.SOURCE_APPLE, "explicit catalog source");
            Firmware.Result old = Firmware.checkApple("airpodspro3", "9A348", base);
            eq(old.status, Firmware.Status.UPDATE_AVAILABLE, "update available");
            eq(old.latest, "9B47", "latest");
            Firmware.Result remote = Firmware.checkApple("airpods4anc", "9B47", parsed);
            eq(remote.status, Firmware.Status.UPDATE_AVAILABLE, "remote shows newer 9C01");
            eq(remote.latest, "9C01", "remote latest");
            eq(remote.source, Firmware.SOURCE_APPLE, "remote source");
            eq(Firmware.checkApple("airpodspro3", "", base).status, Firmware.Status.UNKNOWN, "empty current");
            eq(Firmware.appleLabelForKind("airpodspro2usbc"), "AirPods Pro 2 with MagSafe Charging Case (USB-C)", "label usb-c");
        });
        check("firmware Xiaomi table parsing, baseline and version compare", () -> {
            String md = "# Redmi Buds 6 Play\n"
                    + "| VID | PID | Version | Link | Region | MD5 |\n|-|-|-|-|-|-|\n"
                    + "| 2717 | 509b | 1.1.2.6 | a | CHINA | x |\n"
                    + "| 2717 | 509b | 1.1.3.10 | b | GLOBAL | x |\n"
                    + "| 2717 | 509B | 1.1.3.2 | c | CHINA | x |\n"
                    + "# Redmi Buds 6 Lite\n"
                    + "| 2717 | 509c | 1.0.9.9 | d | CHINA | x |\n";
            List<Firmware.XiaomiEntry> parsed = Firmware.parseXiaomiReadme(md);
            eq(parsed.size(), 2, "two vid:pid entries");
            Firmware.Result play = Firmware.checkXiaomi("Redmi Buds 6 Play", 0x2717, 0x509B, "1.1.2.6", parsed);
            eq(play.status, Firmware.Status.UPDATE_AVAILABLE, "1.1.2.6 < 1.1.3.10");
            eq(play.latest, "1.1.3.10", "kept highest version");
            eq(play.source, Firmware.SOURCE_XIAOMI, "xiaomi source");
            Firmware.Result current = Firmware.checkXiaomi("Redmi Buds 6 Play", 0x2717, 0x509B, "1.1.3.10", parsed);
            eq(current.status, Firmware.Status.CURRENT, "current");
            Firmware.Result newer = Firmware.checkXiaomi("Redmi Buds 6 Play", 0x2717, 0x509B, "1.2.0.0", parsed);
            eq(newer.status, Firmware.Status.DIFFERENT, "higher than catalog");
            Firmware.Result byName = Firmware.checkXiaomi("redmi buds 6 lite", -1, -1, "1.0.9.9", parsed);
            eq(byName.status, Firmware.Status.CURRENT, "name fallback");
            Firmware.Result unknown = Firmware.checkXiaomi("Unknown Buds", 1, 2, "1.0.0.1", parsed);
            eq(unknown.status, Firmware.Status.UNKNOWN, "unknown model");
            List<Firmware.XiaomiEntry> base = Firmware.xiaomiBaseline();
            ok(base.size() >= 50, "bundled baseline entries");
            Firmware.Result baseCur = Firmware.checkXiaomi("Redmi Buds 6", 0x2717, 0x509F, "1.1.7.8", null);
            eq(baseCur.status, Firmware.Status.CURRENT, "baseline Redmi Buds 6 current");
            eq(baseCur.source, Firmware.SOURCE_LOCAL, "baseline source");
            Firmware.Result baseExplicit = Firmware.checkXiaomi("Redmi Buds 6", 0x2717, 0x509F, "1.1.7.8", base);
            eq(baseExplicit.source, Firmware.SOURCE_XIAOMI, "explicit catalog source");
            ok(Firmware.compareVersions("1.1.3.10", "1.1.3.2") > 0, "numeric segment compare");
            ok(Firmware.compareVersions("2.0", "2.0.0.0") == 0, "missing segments are zero");
            ok(Firmware.compareVersions("1.0.9", "1.0.10") < 0, "10 > 9 numerically");
        });
        check("firmware Xiaomi table keeps link, region, MD5 and resolves relative URLs", () -> {
            String md5 = "A7410000000000000000000000000000";
            String md = "# Redmi Buds 6\n"
                    + "| VID | PID | Version | Link | Region | MD5 |\n|---|---|---|---|---|---|\n"
                    + "| 2717 | 509f | 1.1.7.8 | [1.1.7.8](./china/o77cn/o77cn_1.1.7.8.bin) | CHINA | " + md5 + " |\n"
                    + "| 2717 | 509f | 1.1.8.0 | https://example.com/fw.bin | GLOBAL | not-an-md5 |\n";
            List<Firmware.XiaomiEntry> parsed = Firmware.parseXiaomiReadme(md);
            eq(parsed.size(), 1, "one entry per vid:pid");
            Firmware.XiaomiEntry e = parsed.get(0);
            eq(e.version, "1.1.8.0", "highest version kept");
            eq(e.link, "https://example.com/fw.bin", "absolute link kept");
            eq(e.region, "GLOBAL", "region kept");
            eq(e.md5, "", "invalid md5 dropped");
            String md2 = "# Redmi Buds 6\n| 2717 | 509f | 1.1.7.8 | [1.1.7.8](./china/o77cn/o77cn_1.1.7.8.bin) | CHINA | " + md5 + " |\n";
            Firmware.XiaomiEntry rel = Firmware.parseXiaomiReadme(md2).get(0);
            eq(rel.link, Firmware.XIAOMI_FW_BASE + "china/o77cn/o77cn_1.1.7.8.bin", "relative link resolved");
            eq(rel.region, "CHINA", "region");
            eq(rel.md5, md5.toLowerCase(), "md5 lowered");
            eq(Firmware.matchingXiaomi("Redmi Buds 6", 0x2717, 0x509F, parsed).size(), 1, "matching entries");
            eq(Firmware.matchingXiaomi("Other", 0x2717, 0x509F, parsed).size(), 1, "vid:pid priority");
            String evil = "# X\n| 2717 | 509F | 1.0.0.1 | ../../etc/passwd | R | - |\n";
            eq(Firmware.parseXiaomiReadme(evil).get(0).link, "", "parent traversal link rejected");
        });
    }

    // ---- Brands / JSON / update feed ---------------------------------------
    static void testBrandsAndUpdateFeed() {
        check("brand detection for Apple, Xiaomi, OPPO, HUAWEI, vivo", () -> {
            eq(Brands.detect("AirPods Pro 3"), Brands.Brand.APPLE, "airpods");
            eq(Brands.detect("Powerbeats Pro 2"), Brands.Brand.APPLE, "beats");
            eq(Brands.detect("Redmi Buds 6"), Brands.Brand.XIAOMI, "redmi");
            eq(Brands.detect("小米 Buds 5 Pro"), Brands.Brand.XIAOMI, "xiaomi cn");
            eq(Brands.detect("OPPO Enco X3"), Brands.Brand.OPPO, "oppo");
            eq(Brands.detect("OnePlus Buds Pro 3"), Brands.Brand.OPPO, "oneplus");
            eq(Brands.detect("realme Buds Air 7"), Brands.Brand.OPPO, "realme");
            eq(Brands.detect("HUAWEI FreeBuds Pro 4"), Brands.Brand.HUAWEI, "huawei");
            eq(Brands.detect("荣耀亲选耳机"), Brands.Brand.HUAWEI, "honor cn");
            eq(Brands.detect("vivo TWS 4"), Brands.Brand.VIVO, "vivo");
            eq(Brands.detect("iQOO TWS 2"), Brands.Brand.VIVO, "iqoo");
            eq(Brands.detect("Generic Speaker"), Brands.Brand.OTHER, "other");
            ok(Brands.isThirdParty(Brands.Brand.OPPO), "oppo third party");
            ok(Brands.isThirdParty(Brands.Brand.HUAWEI), "huawei third party");
            ok(Brands.isThirdParty(Brands.Brand.VIVO), "vivo third party");
            ok(!Brands.isThirdParty(Brands.Brand.APPLE), "apple dedicated");
            ok(!Brands.isThirdParty(Brands.Brand.XIAOMI), "xiaomi dedicated");
            for (Brands.Brand b : Brands.Brand.values()) {
                eq(Brands.fromKey(Brands.key(b)), b, "brand key round trip " + b);
                ok(!Brands.label(b).isEmpty(), "label " + b);
                ok(!Brands.firmwareGuide(b).isEmpty(), "guide " + b);
            }
            eq(Brands.fromKey("OnePlus"), Brands.Brand.OPPO, "fromKey oneplus");
            eq(Brands.fromKey("honor"), Brands.Brand.HUAWEI, "fromKey honor");
            eq(Brands.fromKey("iqoo"), Brands.Brand.VIVO, "fromKey iqoo");
            eq(Brands.fromKey("nope"), Brands.Brand.OTHER, "fromKey unknown");
        });
        check("device profiles classify earbuds and isolate watch/band placeholders", () -> {
            eq(DeviceProfiles.kindOf("AirPods Pro 3"), DeviceProfiles.Kind.AIRPODS, "airpods kind");
            eq(DeviceProfiles.kindOf("Powerbeats Pro 2"), DeviceProfiles.Kind.AIRPODS, "beats kind");
            eq(DeviceProfiles.kindOf("Redmi Buds 6"), DeviceProfiles.Kind.XIAOMI_BUDS, "xiaomi buds");
            eq(DeviceProfiles.kindOf("OPPO Enco X3"), DeviceProfiles.Kind.THIRD_PARTY_BUDS, "oppo buds");
            eq(DeviceProfiles.kindOf("HUAWEI FreeBuds Pro 4"), DeviceProfiles.Kind.THIRD_PARTY_BUDS, "huawei buds");
            eq(DeviceProfiles.kindOf("vivo TWS 4"), DeviceProfiles.Kind.THIRD_PARTY_BUDS, "vivo buds");
            eq(DeviceProfiles.kindOf("Xiaomi Watch S3"), DeviceProfiles.Kind.WATCH, "xiaomi watch");
            eq(DeviceProfiles.kindOf("HUAWEI WATCH GT 5"), DeviceProfiles.Kind.WATCH, "huawei watch");
            eq(DeviceProfiles.kindOf("Mi Band 8"), DeviceProfiles.Kind.WATCH, "mi band");
            eq(DeviceProfiles.kindOf("小米手环 8"), DeviceProfiles.Kind.WATCH, "mi band cn");
            eq(DeviceProfiles.kindOf("Smart Band 9"), DeviceProfiles.Kind.WATCH, "smart band");
            eq(DeviceProfiles.kindOf("Generic Speaker"), DeviceProfiles.Kind.OTHER, "other");
            ok(DeviceProfiles.isWatchLike("Redmi Watch 5"), "redmi watch");
            ok(!DeviceProfiles.isWatchLike("Redmi Buds 6"), "buds not watch");
            ok(DeviceProfiles.isEarbudKind(DeviceProfiles.Kind.AIRPODS), "earbud kind");
            ok(!DeviceProfiles.isEarbudKind(DeviceProfiles.Kind.WATCH), "watch not earbud kind");
            ok(DeviceProfiles.isPreparedFutureKind(DeviceProfiles.Kind.WATCH), "watch future");
            ok(DeviceProfiles.isPreparedFutureKind(DeviceProfiles.Kind.OWN_DEVICE), "own future");
            ok(DeviceProfiles.connectHint(DeviceProfiles.Kind.WATCH, Brands.Brand.XIAOMI).contains("预留"), "watch hint");
            ok(DeviceProfiles.connectHint(DeviceProfiles.Kind.AIRPODS, Brands.Brand.APPLE).isEmpty(), "airpods hint empty");
            eq(DeviceProfiles.transport(DeviceProfiles.Kind.AIRPODS), DeviceProfiles.Transport.CLASSIC_L2CAP, "l2cap transport");
            eq(DeviceProfiles.transport(DeviceProfiles.Kind.XIAOMI_BUDS), DeviceProfiles.Transport.RCSP_RFCOMM, "rcsp transport");
            eq(DeviceProfiles.transport(DeviceProfiles.Kind.WATCH), DeviceProfiles.Transport.WATCH_BRIDGE, "watch transport");
            for (DeviceProfiles.Kind k : DeviceProfiles.Kind.values()) {
                ok(!DeviceProfiles.label(k).isEmpty(), "label " + k);
                ok(!DeviceProfiles.transportLabel(k).isEmpty(), "transport label " + k);
                ok(!DeviceProfiles.futureNote(k).isEmpty(), "future note " + k);
            }
        });
        check("MiniJson parses releases, escapes and rejects malformed input", () -> {
            Object parsed = MiniJson.parse("{\"a\":1,\"b\":[true,false,null,\"x\\n\\u4e2d\"],\"c\":1.5}");
            ok(parsed instanceof Map, "object");
            Map<?, ?> m = (Map<?, ?>) parsed;
            eq(m.get("a"), 1L, "int as long");
            eq(m.get("c"), 1.5, "double");
            List<?> b = (List<?>) m.get("b");
            eq(b.get(0), Boolean.TRUE, "bool");
            eq(b.get(2), null, "null");
            eq(b.get(3), "x\n中", "escapes");
            for (String bad : new String[]{"", "{", "{\"a\":}", "[1,]", "{\"a\":1} trailing", "\"unterminated", "{\"a\":01x}"}) {
                try {
                    MiniJson.parse(bad);
                    throw new AssertionError("should reject: " + bad);
                } catch (IllegalArgumentException expected) {
                }
            }
        });
        check("UpdateFeed parses GitHub release and compares versions", () -> {
            String json = "{\"tag_name\":\"v1.0.0\",\"name\":\"听澜 1.0.0\","
                    + "\"body\":\"notes\",\"html_url\":\"https://github.com/x/y/releases/tag/v1.0.0\","
                    + "\"published_at\":\"2026-12-28T10:00:00Z\",\"assets\":["
                    + "{\"name\":\"TingLan-v1.0.0.apk\",\"browser_download_url\":\"https://example.com/TingLan-v1.0.0.apk\","
                    + "\"size\":123,\"digest\":\"sha256:ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789\",\"content_type\":\"application/vnd.android.package-archive\"},"
                    + "{\"name\":\"TingLan-v1.0.0-debug.apk\",\"browser_download_url\":\"https://example.com/d.apk\",\"size\":1,\"digest\":\"\"},"
                    + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.com/n.txt\",\"size\":1,\"digest\":\"\"}]}";
            UpdateFeed.Release r = UpdateFeed.parseRelease(json);
            ok(r != null, "release parsed");
            eq(r.tag, "v1.0.0", "tag");
            eq(r.version(), "1.0.0", "normalized version");
            eq(r.assets.size(), 3, "assets");
            UpdateFeed.Asset apk = UpdateFeed.pickApk(r);
            ok(apk != null, "apk picked");
            eq(apk.name, "TingLan-v1.0.0.apk", "non-debug apk");
            eq(apk.size, 123L, "size");
            eq(apk.sha256(), "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789", "sha256");
            ok(UpdateFeed.isNewer("0.9.14", r), "newer than 0.9.14");
            ok(!UpdateFeed.isNewer("1.0.0", r), "same version not newer");
            ok(!UpdateFeed.isNewer("1.0.1", r), "older version not newer");
            ok(UpdateFeed.compareVersions("1.0.10", "1.0.9") > 0, "numeric compare");
            ok(UpdateFeed.compareVersions("v1.2", "1.2.0") == 0, "missing segments zero");
            eq(UpdateFeed.normalizeTag("V2.0.0-beta+1"), "2.0.0", "normalizeTag");
            eq(UpdateFeed.sha256FromDigest("sha256:abc"), null, "short digest rejected");
            ok(UpdateFeed.parseRelease("{}") == null, "missing tag");
            ok(UpdateFeed.parseRelease(null) == null, "null release");
            eq(UpdateFeed.pickApk(null), null, "null apk");
            UpdateFeed.Release pre = UpdateFeed.parseRelease("{\"tag_name\":\"v0.9.0-rc1\",\"assets\":[]}");
            ok(pre != null && !pre.version().contains("rc"), "prerelease stripped");
        });
    }

    // ---- Capability matrix / family inference (WI-02) ----------------------
    static void testCapabilityMatrix() {
        check("family inference covers AirPods, Beats, Xiaomi, third party, watch and unknown", () -> {
            eq(Family.infer("AirPods Pro 3", null, "A3063", false, false, false),
                    Family.AIRPODS_PRO3, "pro 3 by model number");
            eq(Family.infer("Custom Name", "airpodspro3", "", false, false, false),
                    Family.AIRPODS_PRO3, "pro 3 by modelKind");
            eq(Family.infer("AirPods", null, " a3064 ", false, false, false),
                    Family.AIRPODS_PRO3, "pro 3 A3064 trim/lowercase");
            eq(Family.infer("AirPods", null, "A3065", false, false, false),
                    Family.AIRPODS_PRO3, "pro 3 A3065");
            eq(Family.infer("Powerbeats Pro 2", null, "A3157", false, false, false),
                    Family.BEATS_POWERBEATS_PRO2, "Powerbeats Pro 2");
            eq(Family.infer("powerbeats pro 2", null, null, false, false, false),
                    Family.BEATS_POWERBEATS_PRO2, "Powerbeats Pro 2 lowercase");
            eq(Family.infer("Powerbeats", null, "A3157", false, false, false),
                    Family.BEATS_POWERBEATS_PRO2, "powerbeats A3157");
            eq(Family.infer("Beats Studio Pro", null, null, false, false, false),
                    Family.BEATS_OTHER, "Beats Studio Pro");
            eq(Family.infer("Powerbeats Pro", null, null, false, false, false),
                    Family.BEATS_OTHER, "Powerbeats Pro 1 is other Beats");
            eq(Family.infer("AirPods 4", null, "A3053", false, false, false),
                    Family.AIRPODS_OTHER, "AirPods 4");
            eq(Family.infer("Redmi Buds 6", null, "A3048", true, false, false),
                    Family.XIAOMI, "xiaomi mode wins");
            eq(Family.infer("OPPO Enco X3", "airpodspro3", "A3063", false, true, false),
                    Family.THIRD_PARTY, "third-party mode wins");
            eq(Family.infer("Redmi Watch 5", null, null, false, false, true),
                    Family.WATCH, "watchLike wins");
            eq(Family.infer("Unknown AACP", null, null, false, false, false),
                    Family.UNKNOWN, "unknown device");
            eq(Family.infer(null, null, null, false, false, false),
                    Family.UNKNOWN, "null name");
        });

        check("capability matrix is complete 8x17 and honors conditional invariant", () -> {
            eq(Family.values().length, 8, "family count");
            eq(Capability.values().length, 17, "capability count");
            eq(Requirement.values().length, 9, "requirement count");
            eq(Status.values().length, 6, "status count");
            for (Family f : Family.values()) {
                for (Capability c : Capability.values()) {
                    Cell cell = cell(f, c);
                    ok(cell != null, "cell present " + f + "/" + c);
                    ok(cell.status != null, "status non-null " + f + "/" + c);
                    ok(cell.requirement != null, "requirement non-null " + f + "/" + c);
                    ok(cell.note != null && !cell.note.trim().isEmpty(), "note non-empty " + f + "/" + c);
                    if (cell.requirement != Requirement.NONE
                            && cell.requirement != Requirement.XIAOMI_OTA
                            && cell.requirement != Requirement.OFFICIAL_UPGRADE
                            && (cell.status == Status.VERIFIED || cell.status == Status.SIMULATOR
                            || cell.status == Status.PENDING)) {
                        ok(!display(f, c, false), "conditional hidden without runtime " + f + "/" + c);
                        ok(display(f, c, true), "conditional shown with runtime " + f + "/" + c);
                    }
                }
            }
        });

        check("only AirPods Pro 3 connection channel is device-verified", () -> {
            int verifiedCount = 0;
            for (Family f : Family.values()) {
                for (Capability c : Capability.values()) {
                    if (cell(f, c).status == Status.VERIFIED) {
                        verifiedCount++;
                        eq(f, Family.AIRPODS_PRO3, "verified family");
                        eq(c, Capability.CONNECTION, "verified capability");
                    }
                }
            }
            eq(verifiedCount, 1, "exactly one VERIFIED cell");
            Cell conn = cell(Family.AIRPODS_PRO3, Capability.CONNECTION);
            eq(conn.requirement, Requirement.NONE, "connection channel requirement");
            ok(conn.note.contains("README.md:883"), "connection note cites README.md:883");
            ok(display(Family.AIRPODS_PRO3, Capability.CONNECTION, false), "connection channel always shown");
        });

        check("AirPods Pro 3 row keeps simulator, read-only and conditional cells", () -> {
            eq(cell(Family.AIRPODS_PRO3, Capability.BATTERY).status, Status.PENDING, "battery");
            eq(cell(Family.AIRPODS_PRO3, Capability.NOISE).status, Status.PENDING, "noise");
            eq(cell(Family.AIRPODS_PRO3, Capability.MEDIA).status, Status.SIMULATOR, "media");
            eq(cell(Family.AIRPODS_PRO3, Capability.FIND).status, Status.PENDING, "find");
            eq(cell(Family.AIRPODS_PRO3, Capability.POPUP).status, Status.PENDING, "popup");
            Cell hr = cell(Family.AIRPODS_PRO3, Capability.HEART_RATE);
            eq(hr.status, Status.PENDING, "heart rate");
            eq(hr.requirement, Requirement.NEEDS_RT_BUDDY_HR, "heart rate requirement");
            ok(!display(Family.AIRPODS_PRO3, Capability.HEART_RATE, false), "hr hidden without service");
            ok(display(Family.AIRPODS_PRO3, Capability.HEART_RATE, true), "hr shown with service");
            eq(cell(Family.AIRPODS_PRO3, Capability.HEARING_TEST).status, Status.SIMULATOR, "hearing test");
            Cell att = cell(Family.AIRPODS_PRO3, Capability.ATT);
            eq(att.status, Status.PENDING, "ATT");
            eq(att.requirement, Requirement.NEEDS_ATT_DID, "ATT requirement");
            ok(!display(Family.AIRPODS_PRO3, Capability.ATT, false), "ATT hidden without DID");
            ok(display(Family.AIRPODS_PRO3, Capability.ATT, true), "ATT shown with DID");
            eq(cell(Family.AIRPODS_PRO3, Capability.HEARING_PROTECTION).status, Status.PENDING, "hearing protection");
            eq(cell(Family.AIRPODS_PRO3, Capability.CONVERSATION).status, Status.PENDING, "conversation");
            eq(cell(Family.AIRPODS_PRO3, Capability.EQ).status, Status.PENDING, "eq");
            eq(cell(Family.AIRPODS_PRO3, Capability.RENAME_INFO).status, Status.PENDING, "rename");
            eq(cell(Family.AIRPODS_PRO3, Capability.FIRMWARE).status, Status.PENDING, "firmware");
            for (Capability c : new Capability[]{Capability.TOUCH, Capability.FIT, Capability.RING}) {
                eq(cell(Family.AIRPODS_PRO3, c).status, Status.UNSUPPORTED, "unsupported " + c);
            }
        });

        check("AirPods other keeps advanced capabilities unknown and ANC conditional", () -> {
            for (Capability c : new Capability[]{Capability.HEART_RATE, Capability.HEARING_TEST,
                    Capability.ATT, Capability.HEARING_PROTECTION, Capability.CONVERSATION}) {
                Cell matrixCell = cell(Family.AIRPODS_OTHER, c);
                eq(matrixCell.status, Status.UNKNOWN, "advanced unknown " + c);
                eq(matrixCell.requirement, Requirement.SPECIFIC_MODEL, "specific model " + c);
                ok(!display(Family.AIRPODS_OTHER, c, false), "unknown hidden without runtime " + c);
                ok(!display(Family.AIRPODS_OTHER, c, true), "unknown hidden with runtime " + c);
                ok(!readout(Family.AIRPODS_OTHER, c), "unknown no readout " + c);
            }
            Cell noise = cell(Family.AIRPODS_OTHER, Capability.NOISE);
            eq(noise.status, Status.PENDING, "noise pending");
            eq(noise.requirement, Requirement.NEEDS_ANC, "noise needs ANC");
            ok(!display(Family.AIRPODS_OTHER, Capability.NOISE, false), "noise hidden without ANC");
            ok(display(Family.AIRPODS_OTHER, Capability.NOISE, true), "noise shown with ANC");
            eq(cell(Family.AIRPODS_OTHER, Capability.CONNECTION).status, Status.PENDING, "connection");
            eq(cell(Family.AIRPODS_OTHER, Capability.BATTERY).status, Status.PENDING, "battery");
            eq(cell(Family.AIRPODS_OTHER, Capability.POPUP).status, Status.PENDING, "popup");
            eq(cell(Family.AIRPODS_OTHER, Capability.FIND).status, Status.PENDING, "find");
            eq(cell(Family.AIRPODS_OTHER, Capability.MEDIA).status, Status.SIMULATOR, "media");
            eq(cell(Family.AIRPODS_OTHER, Capability.EQ).status, Status.PENDING, "eq");
            eq(cell(Family.AIRPODS_OTHER, Capability.RENAME_INFO).status, Status.PENDING, "rename");
            eq(cell(Family.AIRPODS_OTHER, Capability.FIRMWARE).status, Status.PENDING, "firmware");
            for (Capability c : new Capability[]{Capability.TOUCH, Capability.FIT, Capability.RING}) {
                eq(cell(Family.AIRPODS_OTHER, c).status, Status.UNSUPPORTED, "unsupported " + c);
            }
        });

        check("Beats families stay unknown except Powerbeats Pro 2 heart rate pending", () -> {
            for (Family f : new Family[]{Family.BEATS_POWERBEATS_PRO2, Family.BEATS_OTHER}) {
                for (Capability c : new Capability[]{Capability.CONNECTION, Capability.BATTERY,
                        Capability.NOISE, Capability.FIND, Capability.POPUP}) {
                    eq(cell(f, c).status, Status.UNKNOWN, f + " " + c);
                }
                eq(cell(f, Capability.MEDIA).status, Status.SIMULATOR, f + " media");
                for (Capability c : new Capability[]{Capability.EQ, Capability.TOUCH,
                        Capability.FIT, Capability.RING}) {
                    eq(cell(f, c).status, Status.UNSUPPORTED, f + " " + c);
                }
                eq(cell(f, Capability.FIRMWARE).status, Status.UNKNOWN, f + " firmware");
                ok(!shownAsReadOnly(f, Capability.FIRMWARE), f + " firmware not read-only");
                ok(!readout(f, Capability.FIRMWARE), f + " firmware no readout");
            }
            Cell pb2Hr = cell(Family.BEATS_POWERBEATS_PRO2, Capability.HEART_RATE);
            eq(pb2Hr.status, Status.PENDING, "PB2 heart rate pending");
            eq(pb2Hr.requirement, Requirement.PB2_BLE_HR_0x180D, "PB2 heart rate requirement");
            ok(!display(Family.BEATS_POWERBEATS_PRO2, Capability.HEART_RATE, false), "PB2 hr hidden without BLE HR");
            ok(display(Family.BEATS_POWERBEATS_PRO2, Capability.HEART_RATE, true), "PB2 hr shown with BLE HR");
            Cell otherHr = cell(Family.BEATS_OTHER, Capability.HEART_RATE);
            eq(otherHr.status, Status.UNKNOWN, "other Beats heart rate unknown");
            eq(otherHr.requirement, Requirement.PB2_BLE_HR_0x180D, "other Beats hr note requirement");
            ok(!display(Family.BEATS_OTHER, Capability.HEART_RATE, true), "other Beats hr never shown");
        });

        check("Xiaomi, third-party, watch and unknown rows match blueprint", () -> {
            for (Capability c : new Capability[]{Capability.CONNECTION, Capability.BATTERY,
                    Capability.NOISE, Capability.FIND, Capability.EQ, Capability.TOUCH,
                    Capability.RING, Capability.RENAME_INFO}) {
                eq(cell(Family.XIAOMI, c).status, Status.PENDING, "xiaomi pending " + c);
            }
            eq(cell(Family.XIAOMI, Capability.MEDIA).status, Status.SIMULATOR, "xiaomi media");
            eq(cell(Family.XIAOMI, Capability.POPUP).status, Status.UNSUPPORTED, "xiaomi popup");
            eq(cell(Family.XIAOMI, Capability.FIRMWARE).status, Status.PENDING, "xiaomi firmware");
            eq(cell(Family.XIAOMI, Capability.RING).status, Status.PENDING, "xiaomi ring=find");
            for (Capability c : new Capability[]{Capability.HEART_RATE, Capability.HEARING_TEST,
                    Capability.ATT, Capability.HEARING_PROTECTION, Capability.CONVERSATION}) {
                eq(cell(Family.XIAOMI, c).status, Status.UNSUPPORTED, "xiaomi unsupported " + c);
            }

            for (Capability c : new Capability[]{Capability.CONNECTION, Capability.BATTERY,
                    Capability.RENAME_INFO, Capability.MEDIA}) {
                eq(cell(Family.THIRD_PARTY, c).status, Status.PENDING, "third-party pending " + c);
            }
            eq(cell(Family.THIRD_PARTY, Capability.FIRMWARE).status, Status.PENDING, "third-party firmware");
            for (Capability c : Capability.values()) {
                if (c == Capability.CONNECTION || c == Capability.BATTERY || c == Capability.RENAME_INFO
                        || c == Capability.MEDIA || c == Capability.FIRMWARE) continue;
                eq(cell(Family.THIRD_PARTY, c).status, Status.UNSUPPORTED, "third-party unsupported " + c);
            }

            for (Capability c : Capability.values()) {
                eq(cell(Family.WATCH, c).status, Status.UNSUPPORTED, "watch unsupported " + c);
                eq(cell(Family.WATCH, c).requirement, Requirement.DEVICE_PROFILE_WATCH, "watch requirement " + c);
                Cell unknownCell = cell(Family.UNKNOWN, c);
                eq(unknownCell.status, Status.UNKNOWN, "unknown family " + c);
                eq(unknownCell.requirement, Requirement.NONE, "unknown family requirement " + c);
                ok(!readout(Family.UNKNOWN, c), "unknown family no readout " + c);
                ok(!display(Family.UNKNOWN, c, true), "unknown family no control " + c);
            }
        });

        check("firmware is pending (official upgrade or Xiaomi OTA) and fit is only Xiaomi pending", () -> {
            for (Family f : new Family[]{Family.AIRPODS_PRO3, Family.AIRPODS_OTHER,
                    Family.THIRD_PARTY}) {
                eq(cell(f, Capability.FIRMWARE).status, Status.PENDING, f + " firmware");
                eq(cell(f, Capability.FIRMWARE).requirement, Requirement.OFFICIAL_UPGRADE, f + " firmware req");
                ok(display(f, Capability.FIRMWARE, false), f + " firmware display");
                ok(display(f, Capability.FIRMWARE, true), f + " firmware display with runtime");
                ok(!shownAsReadOnly(f, Capability.FIRMWARE), f + " firmware no longer read-only");
                ok(readout(f, Capability.FIRMWARE), f + " firmware readout");
            }
            eq(cell(Family.XIAOMI, Capability.FIRMWARE).status, Status.PENDING, "xiaomi firmware");
            eq(cell(Family.XIAOMI, Capability.FIRMWARE).requirement, Requirement.XIAOMI_OTA, "xiaomi firmware req");
            ok(display(Family.XIAOMI, Capability.FIRMWARE, false), "xiaomi firmware display");
            ok(display(Family.XIAOMI, Capability.FIRMWARE, true), "xiaomi firmware display with runtime");
            ok(!shownAsReadOnly(Family.XIAOMI, Capability.FIRMWARE), "xiaomi firmware no longer read-only");
            ok(readout(Family.XIAOMI, Capability.FIRMWARE), "xiaomi firmware readout");
            eq(cell(Family.BEATS_POWERBEATS_PRO2, Capability.FIRMWARE).status, Status.UNKNOWN, "beats firmware unknown");
            ok(!shownAsReadOnly(Family.BEATS_POWERBEATS_PRO2, Capability.FIRMWARE), "beats firmware not read-only");
            ok(!readout(Family.BEATS_POWERBEATS_PRO2, Capability.FIRMWARE), "beats firmware no readout");
            for (Family f : Family.values()) {
                Cell matrixCell = cell(f, Capability.FIT);
                if (f == Family.XIAOMI) {
                    eq(matrixCell.status, Status.PENDING, "xiaomi fit pending");
                    ok(display(f, Capability.FIT, false), "xiaomi fit display");
                } else if (f == Family.UNKNOWN) {
                    eq(matrixCell.status, Status.UNKNOWN, "unknown family fit unknown");
                } else {
                    eq(matrixCell.status, Status.UNSUPPORTED, f + " fit unsupported");
                }
            }
        });

        check("readout, popupAllowed and modeAllowed follow matrix gates", () -> {
            for (Family f : Family.values()) {
                for (Capability c : Capability.values()) {
                    Status s = cell(f, c).status;
                    boolean expectedReadout = s == Status.VERIFIED || s == Status.SIMULATOR || s == Status.PENDING;
                    eq(readout(f, c), expectedReadout, "readout " + f + "/" + c);
                    if (s == Status.UNKNOWN || s == Status.UNSUPPORTED || s == Status.READ_ONLY) {
                        ok(!readout(f, c), "no readout " + f + "/" + c);
                        ok(!display(f, c, true), "no control " + f + "/" + c);
                        ok(!display(f, c, false), "no control without runtime " + f + "/" + c);
                    }
                }
            }
            for (Family f : Family.values()) {
                boolean popup = f == Family.AIRPODS_PRO3 || f == Family.AIRPODS_OTHER;
                eq(popupAllowed(f), popup, "popupAllowed " + f);
            }
            eq(modeAllowed(Family.AIRPODS_PRO3), true, "pro 3 mode");
            eq(modeAllowed(Family.AIRPODS_OTHER), true, "airpods other mode");
            eq(modeAllowed(Family.XIAOMI), true, "xiaomi mode");
            eq(modeAllowed(Family.BEATS_POWERBEATS_PRO2), false, "PB2 mode");
            eq(modeAllowed(Family.BEATS_OTHER), false, "beats other mode");
            eq(modeAllowed(Family.THIRD_PARTY), false, "third party mode");
            eq(modeAllowed(Family.WATCH), false, "watch mode");
            eq(modeAllowed(Family.UNKNOWN), false, "unknown mode");
            ok(DEVICE_VERIFIED.isEmpty(), "verified popup override list stays empty (resolution B)");
            ok(popupDefaultEnabled("HyperOS"), "popup defaults on for HyperOS");
            ok(popupDefaultEnabled("AOSP"), "popup defaults on for unknown ROM");
            ok(popupDefaultEnabled(null), "popup defaults on with null ROM");
            ok(!autoDisablePopup("HyperOS"), "no auto-disable before verified evidence");
            ok(!autoDisablePopup("AirPods Pro 3"), "verified list empty, no auto-disable");
        });

        check("sectionsFor and routeSection cover all eight families", () -> {
            eq(sectionsFor(Family.AIRPODS_PRO3), Arrays.asList("common", "health", "info"), "pro 3 sections");
            eq(sectionsFor(Family.AIRPODS_OTHER), Arrays.asList("common", "info"), "airpods other sections");
            eq(sectionsFor(Family.XIAOMI), Arrays.asList("common", "audio", "advanced", "info"), "xiaomi sections");
            eq(sectionsFor(Family.THIRD_PARTY), Arrays.asList("common", "info"), "third party sections");
            eq(sectionsFor(Family.BEATS_POWERBEATS_PRO2), Arrays.asList("common", "health"), "PB2 sections");
            eq(sectionsFor(Family.BEATS_OTHER), Arrays.asList("common"), "beats other sections");
            eq(sectionsFor(Family.WATCH), Arrays.asList("common"), "watch sections");
            eq(sectionsFor(Family.UNKNOWN), Arrays.asList("common"), "unknown sections");
            ok(!sectionsFor(Family.AIRPODS_OTHER).contains("health"), "airpods other has no health");
            for (Family f : Family.values()) {
                List<String> list = sectionsFor(f);
                ok(list.contains("common"), "every family has common");
                eq(list.get(0), "common", "common first " + f);
                for (String id : new String[]{"health", "audio", "advanced", "info"}) {
                    String expected = list.contains(id) ? id : "common";
                    eq(routeSection(f, id), expected, "route " + id + " for " + f);
                    eq(routeSection(list, f, id), expected, "list route " + id + " for " + f);
                }
                eq(routeSection(f, "nope"), "common", "fallback unknown section " + f);
                eq(routeSection(f, null), "common", "fallback null section " + f);
                eq(routeSection(f, "  "), "common", "fallback blank section " + f);
            }
            eq(routeSection(Family.AIRPODS_OTHER, "health"), "common", "no health for airpods other");
            eq(routeSection(Family.XIAOMI, "audio"), "audio", "xiaomi audio");
            eq(routeSection(Arrays.asList("common"), Family.XIAOMI, "audio"), "common", "list excludes audio");
        });

        check("Xiaomi extra groups registry covers all RCSP card keys", () -> {
            String[] noiseKeys = {"cycleNoise", "personalizedNoise", "audibilityAdapt", "smartNoise", "adaptiveNoise"};
            String[] assistantKeys = {"autoAnswer", "callAnswer", "dialogueDuration", "assistantWake"};
            String[] promptKeys = {"promptSounds", "casePrompt", "promptVolume"};
            String[] sportKeys = {"swimLength"};
            String[] commonKeys = {"dualConnection", "lowLatency", "adaptiveVolume"};
            for (String key : noiseKeys) {
                ExtraGroup g = xiaomiExtra(key);
                ok(g != null, "registered " + key);
                eq(g.owningCell, Capability.NOISE, "noise owning cell " + key);
                eq(g.group, XIAOMI_GROUP_NOISE, "noise group " + key);
                ok(!g.isExceptionGroup(), "noise is not exception group " + key);
            }
            for (String key : assistantKeys) {
                ExtraGroup g = xiaomiExtra(key);
                ok(g != null, "registered " + key);
                eq(g.owningCell, null, "assistant exception owner " + key);
                eq(g.group, XIAOMI_GROUP_ASSISTANT, "assistant group " + key);
                ok(g.isExceptionGroup(), "assistant is exception group " + key);
            }
            for (String key : promptKeys) {
                ExtraGroup g = xiaomiExtra(key);
                ok(g != null, "registered " + key);
                eq(g.owningCell, null, "prompt exception owner " + key);
                eq(g.group, XIAOMI_GROUP_PROMPT, "prompt group " + key);
                ok(g.isExceptionGroup(), "prompt is exception group " + key);
            }
            for (String key : sportKeys) {
                ExtraGroup g = xiaomiExtra(key);
                ok(g != null, "registered " + key);
                eq(g.owningCell, null, "sport exception owner " + key);
                eq(g.group, XIAOMI_GROUP_SPORT, "sport group " + key);
                ok(g.isExceptionGroup(), "sport is exception group " + key);
            }
            for (String key : commonKeys) {
                ExtraGroup g = xiaomiExtra(key);
                ok(g != null, "registered " + key);
                eq(g.owningCell, null, "common exception owner " + key);
                eq(g.group, XIAOMI_GROUP_COMMON, "common group " + key);
                ok(g.isExceptionGroup(), "common is exception group " + key);
            }
            ExtraGroup callAnswer = xiaomiExtra("callAnswer");
            ok(callAnswer != null, "callAnswer registered");
            eq(callAnswer.owningCell, null, "callAnswer exception owner");
            eq(callAnswer.group, XIAOMI_GROUP_ASSISTANT, "callAnswer group");
            ok(callAnswer.isExceptionGroup(), "callAnswer is exception group");
            eq(callAnswer.status, Status.PENDING, "callAnswer pending");
            eq(callAnswer.requirement, Requirement.SPECIFIC_MODEL, "callAnswer specific model");
            eq(callAnswer.runtimeField, "xs.adv.callAnswer", "callAnswer runtime field");
            int total = noiseKeys.length + assistantKeys.length + promptKeys.length
                    + sportKeys.length + commonKeys.length;
            eq(XIAOMI_EXTRA_GROUPS.size(), total, "registry size");
            for (ExtraGroup g : XIAOMI_EXTRA_GROUPS.values()) {
                eq(g.status, Status.PENDING, "extra pending " + g.key);
                eq(g.requirement, Requirement.SPECIFIC_MODEL, "extra specific model " + g.key);
                ok(g.runtimeField != null && !g.runtimeField.trim().isEmpty(), "runtime field " + g.key);
                ok(g.note != null && !g.note.trim().isEmpty(), "note " + g.key);
                ok(g.owningCell != null || (g.group != null && !g.group.isEmpty()), "owner clear " + g.key);
                ok(!xiaomiExtraVisible(g.key, -1), "hidden when runtime value unknown " + g.key);
                ok(xiaomiExtraVisible(g.key, 0), "shown when runtime value known " + g.key);
            }
            ok(!xiaomiExtraVisible("missing", 0), "missing key hidden");
            ok(!xiaomiExtraVisible(null, 0), "null key hidden");
            ok(xiaomiExtra("missing") == null, "missing extra null");
        });

        check("renderMarkdown golden matches the capability matrix", () -> {
            String expected = """
                    # 听澜能力矩阵

                    状态：真机验证(VERIFIED) / 模拟器验证(SIMULATOR) / 待验证(PENDING) / 未知(UNKNOWN) / 不支持(UNSUPPORTED) / 只读(READ_ONLY)

                    | 能力 | AirPods Pro 3 | 其他 AirPods | Beats Powerbeats Pro 2 | 其他 Beats | 小米 / Redmi / POCO | 第三方耳机 | 手表 / 手环（预留） | 未识别设备 |
                    |---|---|---|---|---|---|---|---|---|
                    | 连接通道 | VERIFIED | PENDING | UNKNOWN | UNKNOWN | PENDING | PENDING | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 电量 | PENDING | PENDING | UNKNOWN | UNKNOWN | PENDING | PENDING | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 降噪/通透 | PENDING | PENDING (NEEDS_ANC) | UNKNOWN | UNKNOWN | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 媒体 | SIMULATOR | SIMULATOR | SIMULATOR | SIMULATOR | SIMULATOR | PENDING | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 查找 | PENDING | PENDING | UNKNOWN | UNKNOWN | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 开盖弹窗 | PENDING | PENDING | UNKNOWN | UNKNOWN | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 心率 | PENDING (NEEDS_RT_BUDDY_HR) | UNKNOWN (SPECIFIC_MODEL) | PENDING (PB2_BLE_HR_0x180D) | UNKNOWN (PB2_BLE_HR_0x180D) | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 听力筛查 | SIMULATOR | UNKNOWN (SPECIFIC_MODEL) | UNKNOWN | UNKNOWN | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | ATT | PENDING (NEEDS_ATT_DID) | UNKNOWN (SPECIFIC_MODEL) | UNKNOWN | UNKNOWN | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 听力保护 | PENDING | UNKNOWN (SPECIFIC_MODEL) | UNKNOWN | UNKNOWN | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 对话感知 | PENDING | UNKNOWN (SPECIFIC_MODEL) | UNKNOWN | UNKNOWN | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | EQ/空间音频 | PENDING | PENDING | UNSUPPORTED | UNSUPPORTED | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 触控（小米 RCSP） | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 贴合度 | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 响铃 | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED | PENDING | UNSUPPORTED | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 固件 | PENDING (OFFICIAL_UPGRADE) | PENDING (OFFICIAL_UPGRADE) | UNKNOWN | UNKNOWN | PENDING (XIAOMI_OTA) | PENDING (OFFICIAL_UPGRADE) | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    | 重命名/设备信息 | PENDING | PENDING | UNKNOWN | UNKNOWN | PENDING | PENDING | UNSUPPORTED (DEVICE_PROFILE_WATCH) | UNKNOWN |
                    """;
            eq(renderMarkdown(), expected, "renderMarkdown golden");
        });
    }

    // ---- Battery stamp (WI-02) ---------------------------------------------
    static void testBatteryStamp() {
        check("battery stamp readback only advances on real battery data", () -> {
            BatteryStamp unk = BatteryStamp.UNKNOWN;
            ok(!unk.known(), "unknown not known");
            eq(unk.at, 0L, "unknown at");
            eq(unk.source, BatteryStamp.Source.UNKNOWN, "unknown source");
            ok(unk.age(1000L) < 0, "unknown age");
            ok(!unk.isFresh(1000L, 600_000L), "unknown never fresh");
            eq(unk.displaySource(), "未知", "unknown display source");
            eq(BatteryStamp.readback(null, 1000L, BatteryStamp.Source.AACP, false), unk, "null prev with no data");

            BatteryStamp first = BatteryStamp.readback(unk, 1000L, BatteryStamp.Source.AACP, true);
            ok(first.known(), "first known");
            eq(first.at, 1000L, "first at");
            eq(first.source, BatteryStamp.Source.AACP, "first source");
            eq(first.displaySource(), "AACP", "AACP label");
            eq(unk.at, 0L, "previous stamp unchanged");
            ok(!unk.known(), "previous stamp stays unknown");

            eq(BatteryStamp.readback(first, 2000L, BatteryStamp.Source.AACP, false),
                    first, "no battery keeps old stamp");
            eq(BatteryStamp.readback(first, 0L, BatteryStamp.Source.AACP, true),
                    first, "zero now keeps old stamp");
            eq(BatteryStamp.readback(first, -5L, BatteryStamp.Source.AACP, true),
                    first, "negative now keeps old stamp");
            eq(BatteryStamp.readback(first, 3000L, BatteryStamp.Source.UNKNOWN, true),
                    first, "unknown source keeps old stamp");
            eq(BatteryStamp.readback(first, 3000L, null, true),
                    first, "null source keeps old stamp");

            BatteryStamp xiaomi = BatteryStamp.readback(first, 3000L, BatteryStamp.Source.XIAOMI_READBACK, true);
            eq(xiaomi.at, 3000L, "xiaomi readback advances at");
            eq(xiaomi.source, BatteryStamp.Source.XIAOMI_READBACK, "xiaomi readback source");
            eq(xiaomi.displaySource(), "小米读回", "xiaomi label");
            BatteryStamp ble = BatteryStamp.readback(first, 3500L, BatteryStamp.Source.BLE_STD, true);
            eq(ble.at, 3500L, "BLE std advances at");
            eq(ble.displaySource(), "标准 BLE 0x180F", "BLE std label");

            eq(BatteryStamp.of(-1L, BatteryStamp.Source.AACP), BatteryStamp.UNKNOWN, "of invalid at");
            eq(BatteryStamp.of(50L, BatteryStamp.Source.UNKNOWN), BatteryStamp.UNKNOWN, "of unknown source");
            eq(BatteryStamp.of(50L, BatteryStamp.Source.AACP).at, 50L, "of restores stamp");
            eq(BatteryStamp.Source.AACP.key, "aacp", "AACP key");
            eq(BatteryStamp.Source.fromKey("xiaomi_readback"), BatteryStamp.Source.XIAOMI_READBACK, "source key");
            eq(BatteryStamp.Source.fromKey("ble_std"), BatteryStamp.Source.BLE_STD, "ble key");
            eq(BatteryStamp.Source.fromKey("nope"), BatteryStamp.Source.UNKNOWN, "source key fallback");
        });

        check("battery stamp age and freshness boundaries", () -> {
            BatteryStamp stamp = BatteryStamp.readback(BatteryStamp.UNKNOWN, 1_000_000L,
                    BatteryStamp.Source.AACP, true);
            long stale = 600_000L; // 10 minutes
            eq(stamp.age(1_000_000L), 0L, "age 0");
            ok(stamp.isFresh(1_000_000L, stale), "fresh at 0");
            eq(stamp.age(1_599_999L), 599_999L, "age under 10 minutes");
            ok(stamp.isFresh(1_599_999L, stale), "fresh under 10 minutes");
            eq(stamp.age(1_600_000L), 600_000L, "age exactly 10 minutes");
            ok(!stamp.isFresh(1_600_000L, stale), "stale at exactly 10 minutes");
            ok(!stamp.isFresh(1_600_001L, stale), "stale after 10 minutes");
            ok(!stamp.isFresh(1_000_000L, 0L), "zero stale window never fresh");
            ok(!stamp.isFresh(1_000_000L, -1L), "negative stale window never fresh");
            eq(stamp.age(999_000L), 0L, "clock skew clamped to 0");
            ok(stamp.isFresh(999_000L, stale), "clock skew still fresh");
            eq(stamp.age(0L), -1L, "zero now age unknown");
            ok(!stamp.isFresh(0L, stale), "zero now never fresh");
        });
    }

    // ---- Policy (WI-02) ----------------------------------------------------
    static void testPolicy() {
        check("auto-connect and head-gesture policies", () -> {
            eq(Policy.shouldAutoConnect(true, false), true, "auto connect pref on, system free");
            eq(Policy.shouldAutoConnect(true, true), false, "system already connected");
            eq(Policy.shouldAutoConnect(false, false), false, "pref off");
            eq(Policy.shouldAutoConnect(false, true), false, "both off");
            eq(Policy.headGesturesEffective(true, true), true, "gesture pref on and granted");
            eq(Policy.headGesturesEffective(true, false), false, "gesture pref on without permission");
            eq(Policy.headGesturesEffective(false, true), false, "gesture pref off with permission");
            eq(Policy.headGesturesEffective(false, false), false, "gesture both off");
        });

        check("reconnect retry policy caps at three attempts", () -> {
            eq(Policy.MAX_RECONNECT_ATTEMPTS, 3, "max attempts");
            ok(Policy.shouldRetryReconnect(true, false, false, true, 0), "first retry after connected drop");
            ok(Policy.shouldRetryReconnect(true, false, false, true, 2), "third retry");
            ok(!Policy.shouldRetryReconnect(true, false, false, true, 3), "no fourth retry");
            ok(!Policy.shouldRetryReconnect(false, true, false, true, 0), "never connected attempt 0");
            ok(Policy.shouldRetryReconnect(false, true, false, true, 1), "connecting retry after first attempt");
            ok(!Policy.shouldRetryReconnect(true, false, true, true, 0), "user disconnected stops retry");
            ok(!Policy.shouldRetryReconnect(true, false, false, false, 0), "autoReconnect pref off");
            ok(!Policy.shouldRetryReconnect(false, false, false, true, 1), "not connected or connecting");
            ok(!Policy.shouldRetryReconnect(false, false, false, true, 0), "nothing to retry");
            for (boolean wasConnected : new boolean[]{false, true}) {
                for (boolean wasConnecting : new boolean[]{false, true}) {
                    for (boolean userDisconnected : new boolean[]{false, true}) {
                        for (boolean pref : new boolean[]{false, true}) {
                            for (int attempt = 0; attempt <= 4; attempt++) {
                                boolean expected = (wasConnected || wasConnecting) && !userDisconnected && pref
                                        && (wasConnected || attempt > 0) && attempt < 3;
                                eq(Policy.shouldRetryReconnect(wasConnected, wasConnecting, userDisconnected,
                                                pref, attempt), expected,
                                        "retry table " + wasConnected + "/" + wasConnecting + "/"
                                                + userDisconnected + "/" + pref + "/" + attempt);
                            }
                        }
                    }
                }
            }
        });

        check("low battery hit covers AirPods, Xiaomi and single-battery modes", () -> {
            eq(Policy.lowBatteryHit(0, Policy.level(1, false), null, null, null).hit,
                    Policy.LowBatteryHit.NONE, "threshold off");
            eq(Policy.lowBatteryHit(-5, Policy.level(1, false), null, null, null).hit,
                    Policy.LowBatteryHit.NONE, "negative threshold off");
            Policy.LowBatteryResult left = Policy.lowBatteryHit(20,
                    Policy.level(20, false), Policy.level(10, false), null, null);
            eq(left.hit, Policy.LowBatteryHit.LEFT, "left wins at boundary");
            eq(left.level, 20, "left level");
            ok(left.isLow(), "is low");

            Policy.LowBatteryResult right = Policy.lowBatteryHit(20,
                    Policy.level(15, true), Policy.level(10, false), null, null);
            eq(right.hit, Policy.LowBatteryHit.RIGHT, "charging left skipped");
            eq(right.level, 10, "right level");

            Policy.LowBatteryResult single = Policy.lowBatteryHit(20,
                    Policy.level(15, true), Policy.level(21, false), Policy.level(5, false), null);
            eq(single.hit, Policy.LowBatteryHit.SINGLE, "single low");
            eq(single.level, 5, "single level");

            Policy.LowBatteryResult caseHit = Policy.lowBatteryHit(20,
                    null, null, null, Policy.level(12, false));
            eq(caseHit.hit, Policy.LowBatteryHit.CASE, "case hit");
            eq(caseHit.level, 12, "case level");

            eq(Policy.lowBatteryHit(20, Policy.level(15, true), Policy.level(15, true),
                            Policy.level(15, true), Policy.level(15, true)).hit,
                    Policy.LowBatteryHit.NONE, "all charging ignored");
            eq(Policy.lowBatteryHit(20, Policy.level(-1, false), Policy.level(-1, false),
                            Policy.level(21, false), Policy.BatteryLevel.unknown()).hit,
                    Policy.LowBatteryHit.NONE, "unknown and above threshold");
            eq(Policy.lowBatteryHit(20, Policy.level(15, false), null, null,
                            Policy.level(5, false)).hit,
                    Policy.LowBatteryHit.LEFT, "left before case");
            eq(Policy.lowBatteryHit(20, Policy.level(10, true), Policy.level(10, true),
                            null, Policy.level(10, true)).hit,
                    Policy.LowBatteryHit.NONE, "xiaomi charging all ignored");

            Policy.LowBatteryResult none = Policy.lowBatteryHit(20, Policy.level(50, false), null, null, null);
            eq(none.hit, Policy.LowBatteryHit.NONE, "none hit");
            eq(none.level, -1, "none level");
            ok(!none.isLow(), "not low");
        });
    }

    // ---- PH-7 BATT-09 / CHECK-08 / DATA-10 / FW-11 / HEAR-12 ---------------
    static void testBatteryTrend() {
        check("battery trend: head-level only, 6h sorted, 7d hourly <=48 and evicts old", () -> {
            long now = 1_000_000_000_000L;
            List<BatteryTrend.Sample> s = new ArrayList<>();
            s.add(new BatteryTrend.Sample(now - 1000, 80, 60, -1));
            s.add(new BatteryTrend.Sample(now - 500, -1, 70, -1));
            s.add(new BatteryTrend.Sample(now - 200, -1, -1, 55));
            s.add(new BatteryTrend.Sample(now - 100, -1, -1, -1)); // case-only ignored
            s.add(new BatteryTrend.Sample(now - BatteryTrend.SEVEN_DAYS_MS - 1000, 10, 10, -1));
            List<BatteryTrend.Point> six = BatteryTrend.sixHours(s, now);
            eq(six.size(), 3, "six hour usable points");
            eq(six.get(0).value, 60f, "left/right lower wins");
            eq(six.get(1).value, 70f, "single bud fallback");
            eq(six.get(2).value, 55f, "single value");
            ok(six.get(0).t < six.get(1).t && six.get(1).t < six.get(2).t, "sorted by time");

            List<BatteryTrend.Sample> many = new ArrayList<>();
            for (int h = 0; h < 100; h++) {
                many.add(new BatteryTrend.Sample(now - (99 - h) * 3600_000L, 50 + (h % 5), 40, -1));
            }
            many.add(new BatteryTrend.Sample(now - BatteryTrend.SEVEN_DAYS_MS - 10_000L, 99, 99, -1));
            List<BatteryTrend.Point> seven = BatteryTrend.sevenDays(many, now);
            ok(seven.size() > 0 && seven.size() <= BatteryTrend.MAX_SEVEN_DAY_POINTS, "7d points capped at 48");
            for (BatteryTrend.Point pt : seven) ok(pt.value >= 0f && pt.value <= 100f, "value range");
            ok(BatteryTrend.headLevel(-1, -1, -1) == -1, "unknown head level");
            ok(BatteryTrend.headLevel(70, 65, 90) == 65, "dual lower");
            eq(BatteryTrend.sevenDays(null, now).size(), 0, "null samples");
        });
    }

    static void testCheckupCard() {
        check("checkup card: sanitized, bounded 400 chars, fixed boundary and 0/3", () -> {
            String card = CheckupCard.build("AA:BB:CC:DD:EE:FF Corp", "Model-Phone-With-A-Very-Long-Name-1234567890",
                    "14", 34, "INCREMENTAL-12345678901234567890", "2.2.0", 1_700_000_000_000L,
                    "AirPods Pro 3 AA:BB:CC:DD:EE:FF", "AACP L2CAP PSM 0x1001", 0, 0,
                    "电量未读回 irk=abc enc=def", "待开启：蓝牙与附近设备 等 2 项");
            ok(card.length() <= CheckupCard.MAX_LENGTH, "<=400 chars");
            ok(CheckupCard.isSanitized(card), "sanitized");
            ok(!card.contains("AA:BB"), "no MAC");
            ok(!card.toLowerCase().contains("irk"), "no irk");
            ok(!card.toLowerCase().contains("enc"), "no enc");
            ok(card.contains("0/3"), "unfilled ring shows 0/3");
            ok(card.contains("系统宣称支持 ≠ L2CAP/降噪可用"), "boundary phrase 1");
            ok(card.contains("启发式，可手动覆盖"), "boundary phrase 2");
            String full = CheckupCard.build("m", "model", "14", 34, "inc", "2.2.0", 1L,
                    "earbuds", "BLE", 2, 3, "已读回", "就绪");
            ok(full.contains("2/3"), "filled ring");
            ok(full.length() <= CheckupCard.MAX_LENGTH, "short card bounded");
        });
    }

    static void testBackup() {
        check("backup export excludes secrets/addresses and round-trips safely", () -> {
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("set.autoConnect", Boolean.TRUE);
            raw.put("set.accent", 2L);
            raw.put("device.name", "My AirPods");
            raw.put("keys.irk", "AABBCCDDEEFF00112233445566778899");
            raw.put("keys.enc", "1122334455667788");
            raw.put("device.address", "AA:BB:CC:DD:EE:FF");
            raw.put("devices", "{\"AA:BB:CC:DD:EE:FF\":{\"name\":\"AirPods Pro\",\"irk\":\"x\",\"enc\":\"y\"}}");
            raw.put("battery.history", "[{\"t\":1000,\"a\":\"AA:BB:CC:DD:EE:FF\",\"l\":80,\"r\":70,\"bt\":1001}]");
            raw.put("widget.snapshot", "{\"name\":\"AirPods\"}");
            raw.put("update.autoCheck", Boolean.TRUE);
            raw.put("hr.ble.addr", "AA:BB:CC:DD:EE:FF");
            raw.put("hearing.records", "{\"records\":[]}");
            String json = Backup.exportJson(raw, 2_000L);
            String low = json.toLowerCase();
            ok(!low.contains("irk"), "no irk");
            ok(!low.contains("enc"), "no enc");
            ok(!json.contains("AA:BB"), "no full MAC");
            ok(!json.contains("device.address"), "no device address key");
            ok(!json.contains("widget.snapshot") && !json.contains("widget.token"), "no widget keys");
            ok(!json.contains("update."), "no update keys");
            Backup.Parsed p = Backup.parse(json);
            eq(p.prefs.get("set.autoConnect"), Boolean.TRUE, "pref bool restored");
            eq(((Number) p.prefs.get("set.accent")).longValue(), 2L, "pref number restored");
            ok(p.profiles.contains("AirPods Pro"), "profile display name kept");
            eq(p.batteryCount(), 1, "battery sample kept without address");
            ok(!Backup.historyJson(p.batteryHistory).contains("AA:BB"), "history address removed");
            boolean corrupt = false;
            try { Backup.parse("{bad json"); } catch (IllegalArgumentException e) { corrupt = true; }
            ok(corrupt, "corrupt backup rejected");
            boolean badSchema = false;
            try { Backup.parse("{\"schema\":99,\"prefs\":{}}"); } catch (IllegalArgumentException e) { badSchema = true; }
            ok(badSchema, "bad schema rejected");
            boolean missingTypes = false;
            try { Backup.parse("{\"schema\":1,\"prefs\":{\"set.autoConnect\":true}}"); } catch (IllegalArgumentException e) { missingTypes = true; }
            ok(missingTypes, "missing type map rejected");
            boolean badType = false;
            try { Backup.parse("{\"schema\":1,\"prefs\":{\"set.autoConnect\":\"yes\"},\"types\":{\"set.autoConnect\":\"b\"}}"); } catch (IllegalArgumentException e) { badType = true; }
            ok(badType, "mismatched type rejected");
            List<Map<String, Object>> a = new ArrayList<>();
            Map<String, Object> r1 = new LinkedHashMap<>(); r1.put("t", 100L); r1.put("l", 80L); a.add(r1);
            List<Map<String, Object>> b = new ArrayList<>();
            Map<String, Object> r2 = new LinkedHashMap<>(); r2.put("t", 200L); r2.put("l", 70L); b.add(r2);
            eq(Backup.mergeHistory(a, b).size(), 2, "merge unique timestamps");
            eq(Backup.mergeHistory(a, a).size(), 1, "merge dedupes");
        });
    }

    static void testFirmwareTimeline() {
        check("firmware timeline: hashed device key, seen/log roundtrip, evict at 10, no raw MAC", () -> {
            String key = FirmwareTimeline.deviceKey("AA:BB:CC:DD:EE:FF");
            eq(key.length(), 12, "short device hash");
            ok(!key.contains(":"), "hash is not address");
            FirmwareTimeline.Seen seen = new FirmwareTimeline.Seen("1.0.0", 100L);
            ok(FirmwareTimeline.detect(seen, "1.0.0", 200L) == null, "same version no change");
            FirmwareTimeline.Pending p = FirmwareTimeline.detect(seen, "1.0.1", 200L);
            ok(p != null && "1.0.0".equals(p.from) && "1.0.1".equals(p.to), "change detected");
            List<FirmwareTimeline.Entry> log = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                log = FirmwareTimeline.append(log, new FirmwareTimeline.Entry(i + 1, key, "1.0." + i, "1.0." + (i + 1)));
            }
            eq(log.size(), FirmwareTimeline.MAX_LOG, "log capped at 10");
            eq(log.get(0).t, 3L, "oldest evicted");
            String logJson = FirmwareTimeline.encodeLog(log);
            ok(!logJson.contains("AA:BB"), "log has no MAC");
            eq(FirmwareTimeline.decodeLog(logJson).size(), 10, "log roundtrip");
            Map<String, FirmwareTimeline.Seen> sm = new LinkedHashMap<>();
            sm.put(key, seen);
            String seenJson = FirmwareTimeline.encodeSeen(sm);
            ok(!seenJson.contains("AA:BB"), "seen has no MAC");
            eq(FirmwareTimeline.decodeSeen(seenJson).get(key).version, "1.0.0", "seen roundtrip");
        });
    }

    static void testHearingLog() {
        check("hearing log: max 10 records, JSON roundtrip, CSV rows and corruption", () -> {
            int[][] bands = new int[2][8];
            for (int e = 0; e < 2; e++) for (int b = 0; b < 8; b++) bands[e][b] = 20 + e * 10 + b;
            List<HearingLog.Record> list = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                list = HearingLog.add(list, new HearingLog.Record(1000L + i, "AirPods, Pro", bands));
            }
            eq(list.size(), HearingLog.MAX_RECORDS, "max 10");
            eq(list.get(0).at, 1002L, "oldest evicted");
            String json = HearingLog.encode(list);
            List<HearingLog.Record> back = HearingLog.decode(json);
            eq(back.size(), 10, "roundtrip count");
            eq(back.get(9).bands[1][7], bands[1][7], "bands roundtrip");
            eq(back.get(9).device, "AirPods, Pro", "device roundtrip");
            String csv = HearingLog.csv(back);
            String[] rows = csv.split("\n");
            eq(rows.length, 1 + 2 * 10, "csv header + 2 rows per record");
            ok(rows[0].startsWith("date,device,ear,250,500,1000,2000,3000,4000,6000,8000"), "csv header");
            ok(csv.contains("\"AirPods, Pro\""), "csv escaped device");
            boolean corrupt = false;
            try { HearingLog.decode("{\"records\":\"bad\"}"); } catch (IllegalArgumentException e) { corrupt = true; }
            ok(corrupt, "corrupt hearing json rejected");
            int[][] d = HearingLog.delta(bands, new int[][]{{30,30,30,30,30,30,30,30},{40,40,40,40,40,40,40,40}});
            eq(d[0][0], 10, "delta signed");
        });
        check("hearing log removes single record and ignores invalid index", () -> {
            int[][] bands = new int[2][8];
            List<HearingLog.Record> list = new ArrayList<>();
            for (int i = 0; i < 3; i++) list.add(new HearingLog.Record(100 + i, "D" + i, bands));
            List<HearingLog.Record> out = HearingLog.removeAt(list, 1);
            eq(out.size(), 2, "size after remove");
            eq(out.get(0).at, 100L, "first kept");
            eq(out.get(1).at, 102L, "last kept");
            eq(HearingLog.removeAt(list, -1).size(), 3, "negative index no-op");
            eq(HearingLog.removeAt(list, 9).size(), 3, "out of range no-op");
            eq(HearingLog.removeAt(null, 0).size(), 0, "null safe");
        });
    }

    static void testXiaomiOta() {
        check("Xiaomi OTA helpers: file flag, block request, content size, reasons, md5", () -> {
            XiaomiOta.FileFlag f = XiaomiOta.parseFileFlag(hex("00020000 0010"));
            ok(f != null, "flag parsed");
            eq(f.offset, 0x20000L, "flag offset");
            eq(f.length, 16, "flag length");
            ok(XiaomiOta.parseFileFlag(hex("0000")) == null, "short flag rejected");
            ok(XiaomiOta.parseFileFlag(hex("FFFFFFFF FFFF")) == null, "overflow flag rejected");
            ok(XiaomiOta.parseFileFlag(hex("00000000 4001")) == null, "oversized flag rejected");

            XiaomiOta.BlockRequest b = XiaomiOta.parseBlockRequest(hex("00000100 0020"));
            ok(b != null, "block parsed");
            eq(b.offset, 256L, "block offset");
            eq(b.length, 32, "block length");
            XiaomiOta.BlockRequest done = XiaomiOta.parseBlockRequest(hex("00000000 0000"));
            ok(done != null && done.offset == 0 && done.length == 0, "completion marker valid");
            ok(XiaomiOta.parseBlockRequest(hex("00000000 4001")) == null, "oversized block rejected");
            ok(XiaomiOta.parseBlockRequest(hex("FFFFFFFFFF 0010")) == null, "block offset overflow rejected");

            eq(XiaomiOta.parseContentSize(hex("00100000")), 1048576L, "content size");
            eq(XiaomiOta.parseContentSize(hex("00000000")), -1L, "zero content size rejected");
            eq(XiaomiOta.parseContentSize(hex("00")), -1L, "short content size rejected");
            eq(XiaomiOta.md5Hex("abc"), "900150983cd24fb0d6963f7d28e17f72", "md5 hex");
            ok(XiaomiOta.canUpdateReason(1).contains("电量"), "low battery reason");
            ok(XiaomiOta.canUpdateReason(3).contains("相同"), "same version reason");
            ok(XiaomiOta.canUpdateReason(99).contains("99"), "unknown reason code");
            ok(XiaomiOta.statusReason(3).contains("密钥"), "key mismatch reason");
            ok(XiaomiOta.statusReason(99).contains("99"), "unknown status code");
        });
    }

    static void testXiaomiConnectGuide() {
        check("Xiaomi connect guide: unbonded, all-transports, held-by-other-phone, timeout, none", () -> {
            eq(XiaomiConnectGuide.suggest(null, null), "", "empty inputs no hint");
            ok(XiaomiConnectGuide.suggest("device=适配器地址 · bond=未配对 · rfcomm-fd2d=失败：x", "err")
                    .contains("配对"), "unbonded hint");
            ok(XiaomiConnectGuide.suggest("bond=配对中", "err").contains("配对完成"), "bonding hint");
            String allFail = "device=适配器地址 · bond=已配对 · rfcomm-fd2d=失败：a · rfcomm-xiaoai=失败：b"
                    + " · rfcomm-spp=失败：c · rfcomm-insecure=失败：d · rfcomm-ch1=失败：e · gatt-af00=失败：f";
            ok(XiaomiConnectGuide.suggest(allFail, "无法建立小米/Redmi 控制通道（…）")
                    .contains("充电盒"), "all-transports hint");
            ok(XiaomiConnectGuide.suggest(allFail, "其他错误").contains("充电盒"),
                    "all-transports detected from trace alone");
            ok(!XiaomiConnectGuide.suggest("rfcomm-fd2d=成功 · auth=成功", "无法建立小米/Redmi 控制通道（…）")
                    .contains("充电盒"), "success in trace suppresses all-fail hint");
            ok(XiaomiConnectGuide.suggest("rfcomm-spp=成功 · rcsp=失败：x", "RCSP 会话建立失败（…）")
                    .contains("另一台手机"), "held-by-other-phone hint");
            ok(XiaomiConnectGuide.suggest("", "连接超时：无响应").contains("开机"), "timeout hint");
            eq(XiaomiConnectGuide.suggest("bond=已配对 · transport=RFCOMM", "地址无效"), "", "no rule matches");
        });
    }

    // ---- Fast Pair -----------------------------------------------------------
    static void testFastPair() {
        check("Fast Pair: real capture decodes left/right/case levels", () -> {
            // Real advertisement: version 0, account-key field, salt, battery show field.
            FastPair.Battery b = FastPair.parse(
                    hex("00 40 00 08 69 80 21 ce 7a 33 ff 55 5a"));
            ok(b != null, "capture parses");
            ok(b.shown, "T=3 shows UI");
            eq(b.levels.length, 3, "three positions");
            eq(b.levels[0], -1, "0x7F reports unknown");
            eq(b.levels[1], 85, "right 85");
            eq(b.levels[2], 90, "case 90");
            ok(b.hasKnownLevel(), "known level present");
            eq(FastPair.describe(b), "左耳 未知 · 右耳 85% · 充电盒 90%", "label");
        });
        check("Fast Pair: charging flag and charging label", () -> {
            FastPair.Battery b = FastPair.parse(hex("00 33 d5 55 5a"));
            ok(b != null, "parses");
            eq(b.levels[0], 85, "level 85");
            ok(b.charging[0], "charging bit set");
            ok(!b.charging[1], "not charging");
            eq(FastPair.describe(b), "左耳 85% 充电中 · 右耳 85% · 充电盒 90%", "charging label");
        });
        check("Fast Pair: pairing-mode model id and malformed payloads rejected", () -> {
            eq(FastPair.parse(hex("7a 33 ff")), null, "3-byte model id");
            eq(FastPair.parse(null), null, "null");
            eq(FastPair.parse(new byte[0]), null, "empty");
            eq(FastPair.parse(hex("f0 30 85 55 5a")), null, "unknown version");
            eq(FastPair.parse(hex("00 40 00 08 69")), null, "truncated field");
            eq(FastPair.parse(hex("00 20 aa bb")), null, "no battery field");
        });
        check("Fast Pair: hide-UI field type parses but never shows a label", () -> {
            FastPair.Battery b = FastPair.parse(hex("00 34 ff 55 5a"));
            ok(b != null, "T=4 parses");
            ok(!b.shown, "T=4 hides UI");
            eq(FastPair.describe(b), "", "no label when hidden");
        });
        check("Fast Pair: two-position device labels left/right", () -> {
            FastPair.Battery b = FastPair.parse(hex("00 23 64 64"));
            ok(b != null, "parses");
            eq(FastPair.describe(b), "左耳 100% · 右耳 100%", "two-position label");
        });
    }

    // ---- Automation ----------------------------------------------------------
    static void testAutomation() {
        check("Automation: allow-list accepts only the three broadcast actions", () -> {
            eq(Automation.PREFIX, "com.podbridge.app.action.", "prefix");
            ok(Automation.isSupported(Automation.CONNECT_LAST), "connect last");
            ok(Automation.isSupported(Automation.DISCONNECT), "disconnect");
            ok(Automation.isSupported(Automation.CYCLE_LISTENING_MODE), "cycle mode");
            ok(!Automation.isSupported(null), "null rejected");
            ok(!Automation.isSupported(""), "empty rejected");
            ok(!Automation.isSupported(Automation.PREFIX), "bare prefix rejected");
            ok(!Automation.isSupported("com.podbridge.app.action.FORMAT"), "unknown action rejected");
            ok(!Automation.isSupported("android.intent.action.BOOT_COMPLETED"), "foreign action rejected");
            eq(Automation.describe(Automation.CONNECT_LAST), "连接上次设备", "describe connect");
            eq(Automation.describe(Automation.DISCONNECT), "断开当前耳机", "describe disconnect");
            eq(Automation.describe(Automation.CYCLE_LISTENING_MODE), "切换聆听模式", "describe cycle");
            eq(Automation.describe("nope"), "", "describe unknown");
        });
    }

    // ---- ThirdPartyInfo (0x2BED + DIS helpers) --------------------------------
    static void testThirdPartyInfo() {
        check("0x2BED: level + discharging flag", () -> {
            ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(hex("55 02"));
            ok(s != null, "parses");
            eq(s.level, 85, "level");
            ok(!s.charging, "not charging");
            ok(s.discharging, "discharging");
            ok(!s.unavailable, "available");
            eq(ThirdPartyInfo.describe(s), "85% · 放电中", "describe discharging");
        });
        check("0x2BED: charging flag wins over discharging", () -> {
            ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(hex("2A 03"));
            ok(s != null, "parses");
            eq(s.level, 42, "level");
            ok(s.charging, "charging");
            ok(s.discharging, "discharging bit also set");
            eq(ThirdPartyInfo.describe(s), "42% · 充电中", "describe charging");
        });
        check("0x2BED: 255 means unknown level", () -> {
            ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(hex("FF 01"));
            ok(s != null, "parses");
            eq(s.level, -1, "unknown level");
            eq(ThirdPartyInfo.describe(s), "电量未知 · 充电中", "describe unknown level");
        });
        check("0x2BED: unavailable flag suppresses level", () -> {
            ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(hex("FF 04"));
            ok(s != null, "parses");
            ok(s.unavailable, "unavailable");
            eq(ThirdPartyInfo.describe(s), "状态不可用", "describe unavailable");
        });
        check("0x2BED: no flags and boundary levels", () -> {
            ThirdPartyInfo.BatteryStatus s = ThirdPartyInfo.parseBatteryLevelStatus(hex("0A 00"));
            ok(s != null, "parses");
            eq(ThirdPartyInfo.describe(s), "10%", "no flags");
            eq(ThirdPartyInfo.describe(ThirdPartyInfo.parseBatteryLevelStatus(hex("64 00"))), "100%", "full");
            eq(ThirdPartyInfo.parseBatteryLevelStatus(hex("65 00")).level, -1, "101 rejected as unknown");
        });
        check("0x2BED: short / null payloads rejected", () -> {
            eq(ThirdPartyInfo.parseBatteryLevelStatus(null), null, "null");
            eq(ThirdPartyInfo.parseBatteryLevelStatus(new byte[0]), null, "empty");
            eq(ThirdPartyInfo.parseBatteryLevelStatus(hex("55")), null, "single octet");
        });
        check("ThirdPartyInfo: hex and cleanDis helpers", () -> {
            eq(ThirdPartyInfo.hex(hex("4C B1 6C")), "4CB16C", "hex");
            eq(ThirdPartyInfo.hex(null), "", "hex null");
            eq(ThirdPartyInfo.hex(new byte[0]), "", "hex empty");
            eq(ThirdPartyInfo.cleanDis("OPPO\0\0  "), "OPPO", "clean dis");
            eq(ThirdPartyInfo.cleanDis(null), "", "clean null");
        });
    }

}
