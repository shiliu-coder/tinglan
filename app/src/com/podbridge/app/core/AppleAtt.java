package com.podbridge.app.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * AirPods advanced audio attributes carried over Apple's raw ATT channel
 * (classic L2CAP PSM 31, available when the phone identifies itself as an
 * Apple device): Loud Sound Reduction, Transparency customization and
 * Hearing Aid fine-tuning. Protocol facts from LibrePods' public
 * reverse-engineering notes; implementation written independently.
 */
public final class AppleAtt {
    private AppleAtt() {
    }

    public static final int HANDLE_TRANSPARENCY = 0x18;
    public static final int HANDLE_LOUD_SOUND_REDUCTION = 0x1B;
    public static final int HANDLE_HEARING_AID = 0x2A;
    public static final int CCCD_TRANSPARENCY = 0x19;
    public static final int CCCD_HEARING_AID = 0x2B;

    public static final int OP_READ_REQUEST = 0x0A;
    public static final int OP_READ_RESPONSE = 0x0B;
    public static final int OP_WRITE_REQUEST = 0x12;
    public static final int OP_WRITE_RESPONSE = 0x13;
    public static final int OP_NOTIFICATION = 0x1B;

    public static byte[] readRequest(int handle) {
        return new byte[]{(byte) OP_READ_REQUEST, (byte) (handle & 0xFF), (byte) ((handle >>> 8) & 0xFF)};
    }

    public static byte[] writeRequest(int handle, byte[] value) {
        byte[] v = value == null ? new byte[0] : value;
        byte[] pdu = new byte[3 + v.length];
        pdu[0] = (byte) OP_WRITE_REQUEST;
        pdu[1] = (byte) (handle & 0xFF);
        pdu[2] = (byte) ((handle >>> 8) & 0xFF);
        System.arraycopy(v, 0, pdu, 3, v.length);
        return pdu;
    }

    public static final class Notification {
        public final int handle;
        public final byte[] value;

        Notification(int handle, byte[] value) {
            this.handle = handle;
            this.value = value;
        }
    }

    /** Parses an ATT Handle Value Notification: 1B | handle u16le | value... */
    public static Notification parseNotification(byte[] pdu) {
        if (pdu == null || pdu.length < 3) return null;
        if ((pdu[0] & 0xFF) != OP_NOTIFICATION) return null;
        int handle = (pdu[1] & 0xFF) | ((pdu[2] & 0xFF) << 8);
        byte[] value = new byte[pdu.length - 3];
        System.arraycopy(pdu, 3, value, 0, value.length);
        return new Notification(handle, value);
    }

    /** Value bytes of an ATT Read Response (0B | value...), or null for another opcode. */
    public static byte[] readResponseValue(byte[] pdu) {
        if (pdu == null || pdu.length < 1 || (pdu[0] & 0xFF) != OP_READ_RESPONSE) return null;
        byte[] value = new byte[pdu.length - 1];
        System.arraycopy(pdu, 1, value, 0, value.length);
        return value;
    }

    public static boolean isWriteResponse(byte[] pdu) {
        return pdu != null && pdu.length >= 1 && (pdu[0] & 0xFF) == OP_WRITE_RESPONSE;
    }

    public static boolean parseLoudSoundReduction(byte[] value) {
        return value != null && value.length >= 1 && (value[0] & 0xFF) != 0;
    }

    public static byte[] loudSoundReductionValue(boolean enabled) {
        return new byte[]{(byte) (enabled ? 1 : 0)};
    }

    private static boolean finite(float f) {
        return !Float.isNaN(f) && !Float.isInfinite(f);
    }

    private static float clamp1(float v) {
        if (!finite(v)) return 0f;
        return Math.max(-1f, Math.min(1f, v));
    }

    // ---- Transparency customization ----------------------------------------

    public static final class TransparencySettings {
        public boolean enabled;
        public final float[] leftEq = new float[8];
        public final float[] rightEq = new float[8];
        public float leftAmplification, rightAmplification;
        public float leftTone, rightTone;
        public boolean leftConversationBoost, rightConversationBoost;
        public float leftAmbientNoiseReduction, rightAmbientNoiseReduction;
        /** Null when the firmware uses the 100-byte payload without own-voice gain. */
        public Float ownVoiceAmplification;

        public float netAmplification() {
            return clamp1((leftAmplification + rightAmplification) / 2f);
        }

        public float balance() {
            return clamp1(rightAmplification - leftAmplification);
        }

        public void setNetAmplification(float v) {
            float n = clamp1(v);
            float bal = balance();
            leftAmplification = clamp1(n - bal / 2f);
            rightAmplification = clamp1(n + bal / 2f);
        }

        public void setBalance(float v) {
            float bal = clamp1(v);
            float n = netAmplification();
            leftAmplification = clamp1(n - bal / 2f);
            rightAmplification = clamp1(n + bal / 2f);
        }

        public float netTone() {
            return clamp1((leftTone + rightTone) / 2f);
        }

        public void setNetTone(float v) {
            float t = clamp1(v);
            leftTone = t;
            rightTone = t;
        }

        public float netAmbientNoiseReduction() {
            return clamp1((leftAmbientNoiseReduction + rightAmbientNoiseReduction) / 2f);
        }

        public void setNetAmbientNoiseReduction(float v) {
            float a = clamp1(v);
            leftAmbientNoiseReduction = a;
            rightAmbientNoiseReduction = a;
        }

        public void setConversationBoost(boolean on) {
            leftConversationBoost = on;
            rightConversationBoost = on;
        }

        public TransparencySettings copy() {
            TransparencySettings c = new TransparencySettings();
            c.enabled = enabled;
            System.arraycopy(leftEq, 0, c.leftEq, 0, 8);
            System.arraycopy(rightEq, 0, c.rightEq, 0, 8);
            c.leftAmplification = leftAmplification;
            c.rightAmplification = rightAmplification;
            c.leftTone = leftTone;
            c.rightTone = rightTone;
            c.leftConversationBoost = leftConversationBoost;
            c.rightConversationBoost = rightConversationBoost;
            c.leftAmbientNoiseReduction = leftAmbientNoiseReduction;
            c.rightAmbientNoiseReduction = rightAmbientNoiseReduction;
            c.ownVoiceAmplification = ownVoiceAmplification;
            return c;
        }
    }

    public static TransparencySettings parseTransparency(byte[] data) {
        if (data == null || data.length < 100) return null;
        try {
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            TransparencySettings s = new TransparencySettings();
            float en = b.getFloat();
            if (!finite(en)) return null;
            s.enabled = en > 0.5f;
            for (int i = 0; i < 8; i++) {
                float f = b.getFloat();
                if (!finite(f)) return null;
                s.leftEq[i] = f;
            }
            s.leftAmplification = b.getFloat();
            s.leftTone = b.getFloat();
            float lc = b.getFloat();
            s.leftConversationBoost = lc > 0.5f;
            s.leftAmbientNoiseReduction = b.getFloat();
            for (int i = 0; i < 8; i++) {
                float f = b.getFloat();
                if (!finite(f)) return null;
                s.rightEq[i] = f;
            }
            s.rightAmplification = b.getFloat();
            s.rightTone = b.getFloat();
            float rc = b.getFloat();
            s.rightConversationBoost = rc > 0.5f;
            s.rightAmbientNoiseReduction = b.getFloat();
            if (!finite(s.leftAmplification) || !finite(s.leftTone) || !finite(s.leftAmbientNoiseReduction)
                    || !finite(s.rightAmplification) || !finite(s.rightTone) || !finite(s.rightAmbientNoiseReduction)) {
                return null;
            }
            if (b.remaining() >= 4) {
                float ov = b.getFloat();
                s.ownVoiceAmplification = finite(ov) ? ov : 0f;
            }
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    public static byte[] encodeTransparency(TransparencySettings s) {
        if (s == null) return null;
        int len = s.ownVoiceAmplification != null ? 104 : 100;
        ByteBuffer b = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN);
        b.putFloat(s.enabled ? 1f : 0f);
        for (float f : s.leftEq) b.putFloat(f);
        b.putFloat(s.leftAmplification);
        b.putFloat(s.leftTone);
        b.putFloat(s.leftConversationBoost ? 1f : 0f);
        b.putFloat(s.leftAmbientNoiseReduction);
        for (float f : s.rightEq) b.putFloat(f);
        b.putFloat(s.rightAmplification);
        b.putFloat(s.rightTone);
        b.putFloat(s.rightConversationBoost ? 1f : 0f);
        b.putFloat(s.rightAmbientNoiseReduction);
        if (s.ownVoiceAmplification != null) b.putFloat(s.ownVoiceAmplification);
        return b.array();
    }

    // ---- Hearing Aid fine-tuning -------------------------------------------

    public static final class HearingAidSettings {
        public final float[] leftEq = new float[8];
        public final float[] rightEq = new float[8];
        public float leftAmplification, rightAmplification;
        public float leftTone, rightTone;
        public boolean leftConversationBoost, rightConversationBoost;
        public float leftAmbientNoiseReduction, rightAmbientNoiseReduction;
        public float ownVoiceAmplification;

        public float netAmplification() {
            return clamp1((leftAmplification + rightAmplification) / 2f);
        }

        public float balance() {
            return clamp1(rightAmplification - leftAmplification);
        }

        public void setNetAmplification(float v) {
            float n = clamp1(v);
            float bal = balance();
            leftAmplification = clamp1(n - bal / 2f);
            rightAmplification = clamp1(n + bal / 2f);
        }

        public void setBalance(float v) {
            float bal = clamp1(v);
            float n = netAmplification();
            leftAmplification = clamp1(n - bal / 2f);
            rightAmplification = clamp1(n + bal / 2f);
        }

        public float netTone() {
            return clamp1((leftTone + rightTone) / 2f);
        }

        public void setNetTone(float v) {
            float t = clamp1(v);
            leftTone = t;
            rightTone = t;
        }

        public float netAmbientNoiseReduction() {
            return clamp1((leftAmbientNoiseReduction + rightAmbientNoiseReduction) / 2f);
        }

        public void setNetAmbientNoiseReduction(float v) {
            float a = clamp1(v);
            leftAmbientNoiseReduction = a;
            rightAmbientNoiseReduction = a;
        }

        public void setConversationBoost(boolean on) {
            leftConversationBoost = on;
            rightConversationBoost = on;
        }

        public HearingAidSettings copy() {
            HearingAidSettings c = new HearingAidSettings();
            System.arraycopy(leftEq, 0, c.leftEq, 0, 8);
            System.arraycopy(rightEq, 0, c.rightEq, 0, 8);
            c.leftAmplification = leftAmplification;
            c.rightAmplification = rightAmplification;
            c.leftTone = leftTone;
            c.rightTone = rightTone;
            c.leftConversationBoost = leftConversationBoost;
            c.rightConversationBoost = rightConversationBoost;
            c.leftAmbientNoiseReduction = leftAmbientNoiseReduction;
            c.rightAmbientNoiseReduction = rightAmbientNoiseReduction;
            c.ownVoiceAmplification = ownVoiceAmplification;
            return c;
        }
    }

    public static HearingAidSettings parseHearingAid(byte[] data) {
        if (data == null || data.length < 104) return null;
        try {
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            b.get();
            b.get();
            b.getShort();
            HearingAidSettings s = new HearingAidSettings();
            for (int i = 0; i < 8; i++) {
                float f = b.getFloat();
                if (!finite(f)) return null;
                s.leftEq[i] = f;
            }
            s.leftAmplification = b.getFloat();
            s.leftTone = b.getFloat();
            s.leftConversationBoost = b.getFloat() > 0.5f;
            s.leftAmbientNoiseReduction = b.getFloat();
            for (int i = 0; i < 8; i++) {
                float f = b.getFloat();
                if (!finite(f)) return null;
                s.rightEq[i] = f;
            }
            s.rightAmplification = b.getFloat();
            s.rightTone = b.getFloat();
            s.rightConversationBoost = b.getFloat() > 0.5f;
            s.rightAmbientNoiseReduction = b.getFloat();
            s.ownVoiceAmplification = b.getFloat();
            if (!finite(s.leftAmplification) || !finite(s.leftTone) || !finite(s.leftAmbientNoiseReduction)
                    || !finite(s.rightAmplification) || !finite(s.rightTone) || !finite(s.rightAmbientNoiseReduction)
                    || !finite(s.ownVoiceAmplification)) {
                return null;
            }
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Returns a copy of the device's 104-byte hearing-aid payload with the adjusted fields applied. */
    public static byte[] patchHearingAid(byte[] original, HearingAidSettings s) {
        if (original == null || original.length < 104 || s == null) return null;
        byte[] out = original.clone();
        ByteBuffer b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        out[2] = 0x64;
        b.position(4);
        for (float f : s.leftEq) b.putFloat(f);
        b.putFloat(s.leftAmplification);
        b.putFloat(s.leftTone);
        b.putFloat(s.leftConversationBoost ? 1f : 0f);
        b.putFloat(s.leftAmbientNoiseReduction);
        for (float f : s.rightEq) b.putFloat(f);
        b.putFloat(s.rightAmplification);
        b.putFloat(s.rightTone);
        b.putFloat(s.rightConversationBoost ? 1f : 0f);
        b.putFloat(s.rightAmbientNoiseReduction);
        b.putFloat(s.ownVoiceAmplification);
        return out;
    }
}
