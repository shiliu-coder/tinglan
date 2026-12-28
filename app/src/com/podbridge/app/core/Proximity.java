package com.podbridge.app.core;

import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * BLE proximity advertisement ("Nearby" message broadcast while the case is
 * around): lid state, coarse and (with the proximity key) exact battery,
 * plus RPA address verification with the IRK.
 */
public final class Proximity {
    private Proximity() {
    }

    public static final int APPLE_COMPANY_ID = 0x004C;
    public static final int MESSAGE_TYPE = 0x07;
    public static final int MIN_LEN = 21;
    public static final int FULL_LEN = 27;

    public static final class BatteryLevel {
        public final int level;
        public final boolean charging;

        public BatteryLevel(int level, boolean charging) {
            this.level = level;
            this.charging = charging;
        }
    }

    public static final class Ad {
        public boolean paired;
        public int modelId;
        public boolean lidOpen;
        public int color;
        public int connectionState;
        public boolean leftInEar;
        public boolean rightInEar;
        public BatteryLevel left;
        public BatteryLevel right;
        public BatteryLevel caseLevel;
        public boolean precise;

        public Models.Model model() {
            return Models.byBleModelId(modelId);
        }

        public static String colorName(int color) {
            switch (color) {
                case 0x00: return "white";
                case 0x01: return "black";
                case 0x02: return "red";
                case 0x03: return "blue";
                case 0x04: return "pink";
                case 0x05: return "gray";
                case 0x06: return "silver";
                case 0x07: return "gold";
                case 0x08: return "roseGold";
                case 0x09: return "spaceGray";
                case 0x0A: return "darkBlue";
                case 0x0B: return "lightBlue";
                case 0x0C: return "yellow";
                default: return "unknown";
            }
        }

        public static String connectionStateName(int state) {
            switch (state) {
                case 0x00: return "disconnected";
                case 0x04: return "idle";
                case 0x05: return "music";
                case 0x06: return "call";
                case 0x07: return "ringing";
                case 0x09: return "hangingUp";
                default: return "unknown";
            }
        }
    }

    public static final class Result {
        public final boolean ok;
        public final Boolean verified; // null when there was no IRK/RPA to check
        public final Ad ad;
        public final String error;

        private Result(boolean ok, Boolean verified, Ad ad, String error) {
            this.ok = ok;
            this.verified = verified;
            this.ad = ad;
            this.error = error;
        }
    }

    private static BatteryLevel nibbleToLevel(int n, boolean charging) {
        if (n >= 0 && n <= 9) return new BatteryLevel(n * 10, charging);
        if (n >= 0xA && n <= 0xE) return new BatteryLevel(100, charging);
        return null;
    }

    private static BatteryLevel byteToLevel(int b) {
        return new BatteryLevel(b & 0x7F, (b & 0x80) != 0);
    }

    public static Ad parse(byte[] data, byte[] encKey) throws Bytes.DecodeException {
        if (data == null || data.length < MIN_LEN) {
            throw new Bytes.DecodeException("advertisement too short: needed " + MIN_LEN + " bytes, only " + (data == null ? 0 : data.length) + " available");
        }
        if ((data[0] & 0xFF) != MESSAGE_TYPE) throw new Bytes.DecodeException("not a proximity message");

        Ad ad = new Ad();
        ad.paired = data[2] == 1;
        ad.modelId = ((data[3] & 0xFF) << 8) | (data[4] & 0xFF);
        int status = data[5] & 0xFF;
        int pods = data[6] & 0xFF;
        int flagsCase = data[7] & 0xFF;
        int lid = data[8] & 0xFF;
        ad.lidOpen = ((lid >> 3) & 1) == 0;
        ad.color = data[9] & 0xFF;
        ad.connectionState = data[10] & 0xFF;

        boolean primaryLeft = (status & 0x20) != 0;
        boolean inCase = (status & 0x40) != 0;
        boolean flipped = !primaryLeft;
        int leftBit = (primaryLeft ^ inCase) ? 0x08 : 0x02;
        ad.leftInEar = (status & leftBit) != 0;
        ad.rightInEar = (status & (0x0A ^ leftBit)) != 0;

        int flags = flagsCase >>> 4;
        boolean leftCharging = (flags & (flipped ? 0x02 : 0x01)) != 0;
        boolean rightCharging = (flags & (flipped ? 0x01 : 0x02)) != 0;
        boolean caseCharging = (flags & 0x04) != 0;

        int leftNibble = flipped ? (pods >>> 4) : (pods & 0x0F);
        int rightNibble = flipped ? (pods & 0x0F) : (pods >>> 4);
        ad.left = nibbleToLevel(leftNibble, leftCharging);
        ad.right = nibbleToLevel(rightNibble, rightCharging);
        ad.caseLevel = nibbleToLevel(flagsCase & 0x0F, caseCharging);

        if (encKey != null && encKey.length > 0) {
            if (encKey.length != 16 && encKey.length != 24 && encKey.length != 32) {
                throw new Bytes.DecodeException("proximity key must be 16, 24 or 32 bytes");
            }
            if (data.length >= 16) {
                byte[] block = Arrays.copyOfRange(data, data.length - 16, data.length);
                byte[] plain = aesEcb(encKey, block, false);
                int leftByte = flipped ? 2 : 1;
                int rightByte = flipped ? 1 : 2;
                ad.left = byteToLevel(plain[leftByte] & 0xFF);
                ad.right = byteToLevel(plain[rightByte] & 0xFF);
                BatteryLevel c = byteToLevel(plain[3] & 0xFF);
                ad.caseLevel = ((plain[3] & 0xFF) == 0xFF || (c.charging && c.level == 127)) ? null : c;
                ad.precise = true;
            }
        }
        return ad;
    }

    /** Decodes an advertisement, verifying the advertiser address first when possible. */
    public static Result analyze(byte[] adv, byte[] encKey, byte[] irk, byte[] rpa) {
        if (adv == null) return new Result(false, null, null, "advertisement is null");
        Boolean verified = null;
        try {
            if (irk != null && rpa != null && irk.length == 16 && rpa.length == 6) {
                verified = verifyAddress(rpa, irk);
            }
            byte[] key = verified != null && verified ? encKey : null;
            return new Result(true, verified, parse(adv, key), null);
        } catch (Bytes.DecodeException e) {
            return new Result(false, verified, null, e.getMessage());
        } catch (Throwable t) {
            return new Result(false, verified, null, String.valueOf(t));
        }
    }

    /** Bluetooth RPA check: address bytes are most-significant first. */
    public static boolean verifyAddress(byte[] addr, byte[] irk) {
        byte[] hashLe = {addr[5], addr[4], addr[3]};
        byte[] prandLe = {addr[2], addr[1], addr[0]};
        return Arrays.equals(ah(irk, prandLe), hashLe);
    }

    /** Bluetooth ah(): reverse key and padded prand, AES-128-ECB, reverse, first three bytes. */
    static byte[] ah(byte[] irk, byte[] prandLe) {
        byte[] key = irk.clone();
        reverse(key);
        byte[] block = new byte[16];
        System.arraycopy(prandLe, 0, block, 0, Math.min(3, prandLe.length));
        reverse(block);
        byte[] out = aesEcb(key, block, true);
        reverse(out);
        return new byte[]{out[0], out[1], out[2]};
    }

    private static byte[] aesEcb(byte[] key, byte[] block, boolean encrypt) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
            return cipher.doFinal(block);
        } catch (Exception e) {
            throw new IllegalStateException("AES unavailable: " + e.getMessage());
        }
    }

    private static void reverse(byte[] a) {
        for (int i = 0, j = a.length - 1; i < j; i++, j--) {
            byte t = a[i];
            a[i] = a[j];
            a[j] = t;
        }
    }
}
