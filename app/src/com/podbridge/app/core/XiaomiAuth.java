package com.podbridge.app.core;

/**
 * Xiaomi/Redmi earbuds RCSP handshake transform (JieLi / SAFER+ E21 variant).
 *
 * Both sides apply the same transform to a 16-byte challenge using fixed
 * constants (the placeholder address 11 22 33 33 22 11, not the device MAC)
 * and the challenge itself as the key schedule seed; no per-device secret is
 * involved. Reimplemented in Java from the published protocol analysis of the
 * Xiaomi Earbuds app (creeperkafasi/redmi-buds-linux, MIT; PairFree notes).
 */
public final class XiaomiAuth {
    private XiaomiAuth() {
    }

    private static final byte[] ADDR6 = hex("112233332211");
    private static final int XOR_MASK = 0x9999;

    private static final byte[] TAB_EXPAND = hex(
            "64ac285ac9b337c50a10b7a3bab197463d05dc666ef69af80d589567c6aaabec"
          + "a0689b96d4ebbf434936e96a89d8c38a946399bc7bbec122bb5c71d51f92575d"
          + "8f44411d51e64017fbfd193234b8612aca236fda39f7a2017fd631e7de8004dd"
          + "2c5982afa8e00fcda1123e30d11cd03a33722e4f9002130675ce87c2efb2ad7d"
          + "3815e1529f7a6c2f27c4e281a9cf8dc0d7dfff6076148c5e5509e408c74220fc"
          + "d25091d94c629ee8b9a6f91a00210bfa359c4e4b6948cb0ec8a45bea8407b418"
          + "f4ae6bdba7cc3f8b4a0c3c25e5544d4583ed11f0b05393f27426b59d6d7cf32d"
          + "f156247e471b86bd708e1e3b731603b6ac285ac9b337c50a10b7a3bab1974688");

    private static final byte[] TAB_A = hex(
            "012de293be4515ae780387a4b838cf3f08670994eb26a86bbd18341bbbbf72f7"
          + "4035489c512f3b55e3c09fd8d3f38db1ffa73edc8677d7a611fbf4ba92916483"
          + "f133efda2cb5b22b88d199cb8c841d14819771ca5fa38b573c82c4525c1ce8a0"
          + "04b4854af61354b6df0c1a8edee039fc209b244ea9989eabf260d06ceafac7d9"
          + "00d41f6e43bcec5389fe7a5d49c932c2f99af86d16db599644e9cde646428f0a"
          + "c1ccb965b0d2c6ac1e4162292e0e7450025ac3257b8a2a5bf0060d476f709d7e"
          + "10ce1227d54c4fd679306836757de4ed806a9037a25e76aac57f3dafa5e51961"
          + "fd4d7cb70beead4b22f5e7732321c805e166ddb3586963560fa1319517073a28");

    private static final byte[] TAB_B = hex(
            "8000b00960efb9fd10129fe469baadf8c038c2654f0694fc19de6a1b5d4ea882"
          + "70ede8ec72b315c3ffabb6474401ac25c9fa8e411a21cbd30d6efe2658da320f"
          + "20a99d8498059cbb228c63e7c5e173c6af245b876627f757f496b1b75c8bd554"
          + "79dfaaf63ea3f111caf5d1177b9383bcbd521eebaeccd63508c88ab4e2cdbfd9"
          + "d050593f4d62340a4888b5564c2e6b9ed23d3c0313fb9751754a917123be762a"
          + "5ff9d4550bdc37311674d777a7e607dba42f46f3614567e30ca23b1c8518041d"
          + "29a08fb25ad8a67eee8d534ba19ac10e7a49a52c81c4c7362b7f439533f26c68"
          + "6df00228cedd9bea5e997c1486cfe542b840782d3ae9641f92907d396fe08930");

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** The 16-byte response for a 16-byte challenge (fixed placeholder address). */
    public static byte[] respond(byte[] challenge) {
        return transform(ADDR6, challenge);
    }

    public static byte[] transform(byte[] addr6, byte[] challenge) {
        if (addr6 == null || addr6.length != 6) throw new IllegalArgumentException("addr6 must be 6 bytes");
        if (challenge == null || challenge.length != 16) throw new IllegalArgumentException("challenge must be 16 bytes");
        byte[] out = new byte[16];
        System.arraycopy(addr6, 0, out, 0, 6);
        System.arraycopy(addr6, 0, out, 6, 6);
        System.arraycopy(addr6, 0, out, 12, 4);
        byte[] tmp = challenge.clone();
        tmp[15] ^= 0x06;
        byte[] sched = expandKey(tmp);
        return mix(out, sched, 1);
    }

    private static int rol8(int b, int n) {
        b &= 0xFF;
        return ((b << n) | (b >>> (8 - n))) & 0xFF;
    }

    private static byte[] expandKey(byte[] key) {
        byte[] buf = new byte[272];
        System.arraycopy(key, 0, buf, 0, 16);
        int checksum = 0;
        for (int i = 0; i < 8; i++) checksum ^= (key[i] & 0xFF) ^ (key[i + 8] & 0xFF);
        int[] state = new int[16];
        for (int i = 0; i < 16; i++) state[i] = key[i] & 0xFF;
        int[] window = new int[17];
        for (int r = 0; r < 16; r++) {
            for (int i = 0; i < 16; i++) state[i] = rol8(state[i], 3);
            checksum = rol8(checksum, 3);
            System.arraycopy(state, 0, window, 0, 16);
            window[16] = checksum & 0xFF;
            int tableBase = r * 16;
            int outBase = 16 + r * 16;
            for (int j = 0; j < 16; j++) {
                buf[outBase + j] = (byte) (((TAB_EXPAND[tableBase + 15 - j] & 0xFF)
                        + window[(r + 1 + j) % 17]) & 0xFF);
            }
        }
        return buf;
    }

    private static boolean sel(int i) {
        return ((1 << i) & XOR_MASK) != 0;
    }

    private static byte[] mix(byte[] state, byte[] sched, int flag) {
        int[] out = new int[16];
        int[] orig = new int[16];
        for (int i = 0; i < 16; i++) {
            out[i] = state[i] & 0xFF;
            orig[i] = out[i];
        }
        for (int rnd = 0; rnd < 8; rnd++) {
            int base = rnd * 32;
            if (flag != 0 && rnd == 2) {
                for (int i = 0; i < 16; i++) {
                    out[i] = sel(i) ? (out[i] ^ orig[i]) : (out[i] + orig[i]);
                }
            }
            for (int i = 0; i < 16; i++) {
                int v = sched[base + i] & 0xFF;
                out[i] = sel(i) ? (out[i] ^ v) : (out[i] + v);
            }
            for (int i = 0; i < 16; i++) {
                out[i] = (sel(i) ? TAB_A : TAB_B)[out[i] & 0xFF] & 0xFF;
            }
            for (int i = 0; i < 16; i++) {
                int v = sched[base + 16 + i] & 0xFF;
                out[i] = sel(i) ? (out[i] + v) : (out[i] ^ v);
            }
            out = round16(out);
        }
        for (int i = 0; i < 16; i++) {
            int v = sched[0x100 + i] & 0xFF;
            out[i] = sel(i) ? (out[i] ^ v) : (out[i] + v);
        }
        byte[] result = new byte[16];
        for (int i = 0; i < 16; i++) result[i] = (byte) (out[i] & 0xFF);
        return result;
    }

    private static int[] round16(int[] b) {
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF, b2 = b[2] & 0xFF, b3 = b[3] & 0xFF;
        int b4 = b[4] & 0xFF, b5 = b[5] & 0xFF, b6 = b[6] & 0xFF, b7 = b[7] & 0xFF;
        int b8 = b[8] & 0xFF, b9 = b[9] & 0xFF, b10 = b[10] & 0xFF, b11 = b[11] & 0xFF;
        int b12 = b[12] & 0xFF, b13 = b[13] & 0xFF, b14 = b[14] & 0xFF, b15 = b[15] & 0xFF;

        int w7 = b1 + 2 * b0, w16 = b1 + b0;
        int w20 = b3 + 2 * b2, w3 = b3 + b2;
        int w22 = b5 + 2 * b4, w5 = b5 + b4;
        int w24 = b7 + 2 * b6, w17 = b7 + b6;
        int w26 = b9 + 2 * b8, w4 = b9 + b8;
        int w28 = b11 + 2 * b10, w6 = b11 + b10;
        int w23 = b13 + 2 * b12, w19 = b13 + b12;
        int w25 = b15 + 2 * b14, w21 = b15 + b14;

        int w27 = w6 + 2 * w26; w6 = w6 + w26;
        w26 = w21 + 2 * w23; w21 = w21 + w23;
        w23 = w16 + 2 * w20; w16 = w20 + w16;
        w20 = w5 + 2 * w24; w5 = w24 + w5;
        w24 = w4 + 2 * w28; w4 = w28 + w4;
        w28 = w19 + 2 * w25; w19 = w25 + w19;
        w25 = w17 + 2 * w7; w17 = w17 + w7;
        w7 = w3 + 2 * w22; w3 = w22 + w3;
        w22 = w19 + 2 * w24; w19 = w19 + w24;
        w24 = w3 + 2 * w25; w3 = w25 + w3;
        w25 = w16 + 2 * w20; w16 = w20 + w16;
        w20 = w4 + 2 * w28; w4 = w28 + w4;
        w28 = w17 + 2 * w7; w17 = w17 + w7;
        int w30 = w20 + w17; w17 = w17 + 2 * w20;
        w7 = w5 + 2 * w27; w5 = w27 + w5;
        w27 = w21 + 2 * w23; w21 = w21 + w23;

        int[] o = new int[16];
        o[0] = w17;
        w17 = w19 + w24;
        w23 = w26 + w6;
        w19 = w19 + 2 * w24;
        w20 = w21 + w7;
        w7 = w21 + 2 * w7;
        o[5] = w17;
        w17 = w23 + 2 * w25;
        o[4] = w19;
        w19 = w4 + w28;
        w4 = w4 + 2 * w28;
        o[2] = w7;
        o[6] = w17;
        w17 = w27 + w5;
        w7 = w23 + w25;
        w5 = w5 + 2 * w27;
        o[8] = w4;
        w4 = w22 + w16;
        w16 = w16 + 2 * w22;
        o[11] = w17;
        w17 = w6 + 2 * w26;
        o[1] = w30;
        o[13] = w4;
        w4 = w17 + w3;
        o[12] = w16;
        w16 = w3 + 2 * w17;
        o[3] = w20;
        o[7] = w7;
        o[9] = w19;
        o[10] = w5;
        o[15] = w4;
        o[14] = w16;
        for (int i = 0; i < 16; i++) o[i] &= 0xFF;
        return o;
    }
}
