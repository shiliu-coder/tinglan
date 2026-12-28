package com.podbridge.app.core;

/** Byte / hex / MAC helpers and a little-endian reader. */
public final class Bytes {
    private Bytes() {
    }

    /** A protocol decoding error (truncated or implausible input). */
    public static final class DecodeException extends Exception {
        public DecodeException(String message) {
            super(message);
        }
    }

    public static String hex(byte[] data) {
        if (data == null) return "";
        char[] out = new char[data.length * 2];
        final char[] digits = "0123456789ABCDEF".toCharArray();
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            out[i * 2] = digits[v >>> 4];
            out[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(out);
    }

    /** Parses hex, ignoring spaces, colons and dashes. Returns null on bad input. */
    public static byte[] parseHex(String text) {
        if (text == null) return null;
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == ':' || c == '-' || c == '\n' || c == '\t') continue;
            clean.append(c);
        }
        if ((clean.length() & 1) != 0) return null;
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    public static String macToString(byte[] mac) {
        if (mac == null || mac.length != 6) return "";
        StringBuilder sb = new StringBuilder(17);
        for (int i = 0; i < 6; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02X", mac[i] & 0xFF));
        }
        return sb.toString();
    }

    public static byte[] macFromString(String text) {
        if (text == null) return null;
        String[] parts = text.split(":");
        if (parts.length != 6) return null;
        byte[] out = new byte[6];
        for (int i = 0; i < 6; i++) {
            try {
                int v = Integer.parseInt(parts[i].trim(), 16);
                if (v < 0 || v > 0xFF) return null;
                out[i] = (byte) v;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    /** Reverses six bytes: the wire uses LSB-first, the UI MSB-first. */
    public static byte[] macFromLsb(byte[] lsb) {
        byte[] out = new byte[lsb.length];
        for (int i = 0; i < lsb.length; i++) out[i] = lsb[lsb.length - 1 - i];
        return out;
    }

    /** Cursor over a byte array with bounds-checked readers. */
    public static final class Reader {
        private final byte[] data;
        private int pos;

        public Reader(byte[] data) {
            this.data = data;
        }

        public int remaining() {
            return data.length - pos;
        }

        private void need(int n) throws DecodeException {
            if (remaining() < n) {
                throw new DecodeException("truncated: needed " + n + " bytes, only " + remaining() + " left");
            }
        }

        public int u8() throws DecodeException {
            need(1);
            return data[pos++] & 0xFF;
        }

        /** Next byte without consuming it, or -1 at the end. */
        public int peekU8() {
            return pos < data.length ? data[pos] & 0xFF : -1;
        }

        public int u16le() throws DecodeException {
            need(2);
            int v = (data[pos] & 0xFF) | ((data[pos + 1] & 0xFF) << 8);
            pos += 2;
            return v;
        }

        public int u16be() throws DecodeException {
            need(2);
            int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        public short i16le() throws DecodeException {
            return (short) u16le();
        }

        public long u32le() throws DecodeException {
            need(4);
            long v = (data[pos] & 0xFFL) | ((data[pos + 1] & 0xFFL) << 8) | ((data[pos + 2] & 0xFFL) << 16) | ((data[pos + 3] & 0xFFL) << 24);
            pos += 4;
            return v;
        }

        public long u64le() throws DecodeException {
            long lo = u32le();
            long hi = u32le();
            return lo | (hi << 32);
        }

        public float f32le() throws DecodeException {
            return Float.intBitsToFloat((int) u32le());
        }

        public byte[] take(int n) throws DecodeException {
            if (n < 0) throw new DecodeException("negative length");
            need(n);
            byte[] out = new byte[n];
            System.arraycopy(data, pos, out, 0, n);
            pos += n;
            return out;
        }

        public byte[] rest() {
            byte[] out = new byte[data.length - pos];
            System.arraycopy(data, pos, out, 0, out.length);
            pos = data.length;
            return out;
        }
    }

    /** Growable little-endian writer. */
    public static final class Writer {
        private byte[] buf = new byte[32];
        private int len;

        private void ensure(int n) {
            if (len + n <= buf.length) return;
            byte[] next = new byte[Math.max(buf.length * 2, len + n)];
            System.arraycopy(buf, 0, next, 0, len);
            buf = next;
        }

        public Writer u8(int v) {
            ensure(1);
            buf[len++] = (byte) v;
            return this;
        }

        public Writer u16le(int v) {
            ensure(2);
            buf[len++] = (byte) v;
            buf[len++] = (byte) (v >>> 8);
            return this;
        }

        public Writer i16le(int v) {
            return u16le(v);
        }

        public Writer u32le(long v) {
            ensure(4);
            buf[len++] = (byte) v;
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 24);
            return this;
        }

        public Writer u64le(long v) {
            u32le(v & 0xFFFFFFFFL);
            u32le(v >>> 32);
            return this;
        }

        public Writer f32le(float v) {
            return u32le(Float.floatToIntBits(v) & 0xFFFFFFFFL);
        }

        public Writer bytes(byte[] b) {
            ensure(b.length);
            System.arraycopy(b, 0, buf, len, b.length);
            len += b.length;
            return this;
        }

        public byte[] toByteArray() {
            byte[] out = new byte[len];
            System.arraycopy(buf, 0, out, 0, len);
            return out;
        }

        public int size() {
            return len;
        }
    }
}
