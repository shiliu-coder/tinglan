package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.List;

/** AACP framing: a 16-bit frame kind, a 16-bit service id (0x0004) and a body. */
public final class Frames {
    private Frames() {
    }

    public static final int PSM = 0x1001;
    public static final int SERVICE = 0x0004;
    public static final int VERSION_MAJOR = 1;
    public static final int VERSION_MINOR = 2;

    public static final int KIND_CONNECT = 0;
    public static final int KIND_CONNECT_RESPONSE = 1;
    public static final int KIND_DISCONNECT = 2;
    public static final int KIND_DISCONNECT_RESPONSE = 3;
    public static final int KIND_MESSAGE = 4;

    public static String kindName(int kind) {
        switch (kind) {
            case KIND_CONNECT: return "connect";
            case KIND_CONNECT_RESPONSE: return "connectResponse";
            case KIND_DISCONNECT: return "disconnect";
            case KIND_DISCONNECT_RESPONSE: return "disconnectResponse";
            case KIND_MESSAGE: return "message";
            default: return "unknown";
        }
    }

    public static final class Frame {
        public final int kind;
        public int status;
        public int major;
        public int minor;
        public long features;
        public Messages.Message message;
        public int unknownKind;
        public int unknownService;
        public byte[] unknownBody;

        private Frame(int kind) {
            this.kind = kind;
        }

        public static Frame connect(int major, int minor, long features) {
            Frame f = new Frame(KIND_CONNECT);
            f.major = major;
            f.minor = minor;
            f.features = features;
            return f;
        }

        public static Frame connectResponse(int status, int major, int minor, long features) {
            Frame f = new Frame(KIND_CONNECT_RESPONSE);
            f.status = status;
            f.major = major;
            f.minor = minor;
            f.features = features;
            return f;
        }

        public static Frame disconnect(int status) {
            Frame f = new Frame(KIND_DISCONNECT);
            f.status = status;
            return f;
        }

        public static Frame disconnectResponse(int status) {
            Frame f = new Frame(KIND_DISCONNECT_RESPONSE);
            f.status = status;
            return f;
        }

        public static Frame message(Messages.Message message) {
            Frame f = new Frame(KIND_MESSAGE);
            f.message = message;
            return f;
        }

        public byte[] encode() {
            Bytes.Writer w = new Bytes.Writer();
            w.u16le(kind).u16le(kind == KIND_CONNECT || kind == KIND_CONNECT_RESPONSE || kind == KIND_DISCONNECT || kind == KIND_DISCONNECT_RESPONSE || kind == KIND_MESSAGE ? SERVICE : unknownService);
            switch (kind) {
                case KIND_CONNECT:
                    w.u16le(major).u16le(minor).u64le(features);
                    break;
                case KIND_CONNECT_RESPONSE:
                    w.u16le(status).u16le(major).u16le(minor).u64le(features);
                    break;
                case KIND_DISCONNECT:
                case KIND_DISCONNECT_RESPONSE:
                    w.u16le(status);
                    break;
                case KIND_MESSAGE:
                    w.bytes(message.encode());
                    break;
                default:
                    w.bytes(unknownBody);
                    break;
            }
            return w.toByteArray();
        }
    }

    public static Frame handshake() {
        return Frame.connect(VERSION_MAJOR, VERSION_MINOR, 0);
    }

    public static Frame message(Messages.Message message) {
        return Frame.message(message);
    }

    public static Frame decode(byte[] sdu) throws Bytes.DecodeException {
        Bytes.Reader r = new Bytes.Reader(sdu);
        int kind = r.u16le();
        int service = r.u16le();
        byte[] body = r.rest();
        switch (kind) {
            case KIND_CONNECT: {
                Bytes.Reader br = new Bytes.Reader(body);
                return Frame.connect(br.u16le(), br.u16le(), br.u64le());
            }
            case KIND_CONNECT_RESPONSE: {
                Bytes.Reader br = new Bytes.Reader(body);
                return Frame.connectResponse(br.u16le(), br.u16le(), br.u16le(), br.u64le());
            }
            case KIND_DISCONNECT:
                return Frame.disconnect(new Bytes.Reader(body).u16le());
            case KIND_DISCONNECT_RESPONSE:
                return Frame.disconnectResponse(new Bytes.Reader(body).u16le());
            case KIND_MESSAGE: {
                Messages.Message m = Messages.decodeBody(body);
                return Frame.message(m);
            }
            default: {
                Frame f = new Frame(kind);
                f.unknownKind = kind;
                f.unknownService = service;
                f.unknownBody = body;
                return f;
            }
        }
    }

    /** Decoded frames plus how many bytes of the buffer they consumed. */
    public static final class Batch {
        public final List<Frame> frames;
        public final int used;

        Batch(List<Frame> frames, int used) {
            this.frames = frames;
            this.used = used;
        }
    }

    /** Splits a read buffer into as many whole frames as it holds. */
    public static Batch decodeAll(byte[] buf) {
        List<Frame> frames = new ArrayList<>();
        int pos = 0;
        while (buf.length - pos >= 4) {
            int total = encodedLength(buf, pos);
            if (total < 0 || buf.length - pos < total) {
                if (total < 0) total = buf.length - pos; // length-indeterminate: take the rest
                else break;
            }
            byte[] slice = new byte[total];
            System.arraycopy(buf, pos, slice, 0, total);
            try {
                frames.add(decode(slice));
            } catch (Bytes.DecodeException e) {
                break;
            }
            pos += total;
        }
        return new Batch(frames, pos);
    }

    /**
     * Reassembles whole frames from an L2CAP byte stream. BluetoothSocket reads
     * are not frame-aligned: one read may hold several frames or half of a frame,
     * so complete frames are emitted as soon as they arrive and partial tails are
     * kept for the next read. Garbage bytes are skipped by resynchronising.
     */
    public static final class StreamDecoder {
        private static final int MAX_PARTIAL = 70000;
        private byte[] buf = new byte[0];

        public void reset() {
            buf = new byte[0];
        }

        public int pending() {
            return buf.length;
        }

        public List<byte[]> feed(byte[] chunk) {
            List<byte[]> out = new ArrayList<>();
            if (chunk != null && chunk.length > 0) {
                byte[] next = new byte[buf.length + chunk.length];
                System.arraycopy(buf, 0, next, 0, buf.length);
                System.arraycopy(chunk, 0, next, buf.length, chunk.length);
                buf = next;
            }
            int pos = 0;
            while (buf.length - pos >= 4) {
                int rtLen = rtBuddyLengthAt(buf, pos);
                if (rtLen == -2) break; // incomplete RTBuddy header/body; wait for more bytes
                if (rtLen > 0) {
                    byte[] frame = new byte[rtLen];
                    System.arraycopy(buf, pos, frame, 0, rtLen);
                    out.add(frame);
                    pos += rtLen;
                    continue;
                }
                int kind = (buf[pos] & 0xFF) | ((buf[pos + 1] & 0xFF) << 8);
                int total;
                if (kind == KIND_CONNECT) {
                    total = 16;
                } else if (kind == KIND_CONNECT_RESPONSE) {
                    total = 18;
                } else if (kind == KIND_DISCONNECT || kind == KIND_DISCONNECT_RESPONSE) {
                    total = 6;
                } else if (kind == KIND_MESSAGE) {
                    if (buf.length - pos < 6) break;
                    int t = (buf[pos + 4] & 0xFF) | ((buf[pos + 5] & 0xFF) << 8);
                    byte[] payload = new byte[buf.length - pos - 6];
                    System.arraycopy(buf, pos + 6, payload, 0, payload.length);
                    int plen;
                    try {
                        plen = Messages.payloadLength(t, payload);
                    } catch (Throwable e) {
                        plen = -1;
                    }
                    if (plen < 0) {
                        // Unknown or malformed-length message: look for the start of the
                        // next complete, valid frame inside the buffered bytes. If found,
                        // the current message ends right before it; otherwise wait for more
                        // data so coalesced or split frames are not swallowed.
                        int next = findNextFrameStart(buf, pos + 6);
                        if (next > pos) {
                            total = next - pos;
                        } else if (buf.length - pos > MAX_PARTIAL) {
                            pos++;
                            continue;
                        } else {
                            break;
                        }
                    } else {
                        total = 4 + 2 + plen;
                    }
                } else {
                    pos++; // not a frame header: resync
                    continue;
                }
                if (total <= 0 || total > MAX_PARTIAL) {
                    pos++;
                    continue;
                }
                if (buf.length - pos < total) break; // wait for the rest of the frame
                byte[] frame = new byte[total];
                System.arraycopy(buf, pos, frame, 0, total);
                boolean valid;
                try {
                    decode(frame);
                    valid = true;
                } catch (Throwable e) {
                    valid = false;
                }
                if (!valid) {
                    pos++;
                    continue;
                }
                out.add(frame);
                pos += total;
            }
            if (pos > 0) {
                byte[] rest = new byte[buf.length - pos];
                System.arraycopy(buf, pos, rest, 0, rest.length);
                buf = rest;
            }
            return out;
        }

        /**
         * Length of an RTBuddy 0x17 frame at {@code pos}: >0 complete frame, -2 valid
         * prefix but more bytes needed, -1 not an RTBuddy frame.
         */
        private static int rtBuddyLengthAt(byte[] buf, int pos) {
            if (buf.length - pos < 6) return -1;
            int match = HeartRate.rtBuddyPrefixMatch(buf, pos, buf.length);
            if (match == 10) {
                if (buf.length - pos < 12) return -2;
                int payload = HeartRate.rtBuddyPayloadLength(buf, pos);
                if (payload < 0) return -1;
                int total = HeartRate.RTBUDDY_HEADER_LENGTH + payload;
                return buf.length - pos < total ? -2 : total;
            }
            if (match >= 6 && match == buf.length - pos && match < 10) return -2;
            return -1;
        }

        /** Index of the next complete valid frame starting at or after {@code from}, or -1. */
        private static int findNextFrameStart(byte[] buf, int from) {
            for (int k = from; k <= buf.length - 4; k++) {
                int kind = (buf[k] & 0xFF) | ((buf[k + 1] & 0xFF) << 8);
                if (kind < KIND_CONNECT || kind > KIND_MESSAGE) continue;
                int service = (buf[k + 2] & 0xFF) | ((buf[k + 3] & 0xFF) << 8);
                if (service != SERVICE) continue;
                int rtMatch = HeartRate.rtBuddyPrefixMatch(buf, k, buf.length);
                if (rtMatch == 10) {
                    if (buf.length - k < 12) continue;
                    int payload = HeartRate.rtBuddyPayloadLength(buf, k);
                    if (payload < 0) continue;
                    int total = HeartRate.RTBUDDY_HEADER_LENGTH + payload;
                    if (total > 0 && total <= MAX_PARTIAL && buf.length - k >= total) return k;
                    continue;
                }
                int total;
                if (kind == KIND_CONNECT) {
                    total = 16;
                } else if (kind == KIND_CONNECT_RESPONSE) {
                    total = 18;
                } else if (kind == KIND_DISCONNECT || kind == KIND_DISCONNECT_RESPONSE) {
                    total = 6;
                } else {
                    if (buf.length - k < 6) continue;
                    int t = (buf[k + 4] & 0xFF) | ((buf[k + 5] & 0xFF) << 8);
                    byte[] payload = new byte[buf.length - k - 6];
                    System.arraycopy(buf, k + 6, payload, 0, payload.length);
                    int plen;
                    try {
                        plen = Messages.payloadLength(t, payload);
                    } catch (Throwable e) {
                        plen = -1;
                    }
                    if (plen < 0) continue;
                    total = 6 + plen;
                }
                if (total <= 0 || total > MAX_PARTIAL) continue;
                if (buf.length - k < total) continue;
                byte[] slice = new byte[total];
                System.arraycopy(buf, k, slice, 0, total);
                try {
                    decode(slice);
                    return k;
                } catch (Throwable ignored) {
                }
            }
            return -1;
        }
    }

    /** Total length of the frame starting at buf[pos], or -1 when indeterminate. */
    private static int encodedLength(byte[] buf, int pos) {
        int kind = (buf[pos] & 0xFF) | ((buf[pos + 1] & 0xFF) << 8);
        switch (kind) {
            case KIND_CONNECT:
                return 16;
            case KIND_CONNECT_RESPONSE:
                return 18;
            case KIND_DISCONNECT:
            case KIND_DISCONNECT_RESPONSE:
                return 6;
            case KIND_MESSAGE: {
                if (buf.length - pos < 6) return -1;
                int t = (buf[pos + 4] & 0xFF) | ((buf[pos + 5] & 0xFF) << 8);
                byte[] payload = new byte[buf.length - pos - 6];
                System.arraycopy(buf, pos + 6, payload, 0, payload.length);
                int plen = Messages.payloadLength(t, payload);
                if (plen < 0) return -1;
                return 4 + 2 + plen;
            }
            default:
                return -1;
        }
    }
}
