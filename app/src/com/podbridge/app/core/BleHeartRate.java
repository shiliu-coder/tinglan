package com.podbridge.app.core;

/**
 * Standard Bluetooth SIG Heart Rate Measurement characteristic (0x2A37)
 * decoder, used by Powerbeats Pro 2 ("Powerbeats HR") and generic BLE heart
 * rate sensors.
 */
public final class BleHeartRate {
    private BleHeartRate() {
    }

    /**
     * True when the accessory identity belongs to Powerbeats Pro 2, whose heart
     * rate is exposed as the standard BLE "Powerbeats HR" broadcast rather than
     * over the AirPods AACP/RTBuddy channel. Checks the model number too so a
     * user-renamed device still takes the BLE path.
     */
    public static boolean isPowerbeatsIdentity(String name, String modelNumber) {
        if (modelNumber != null) {
            String m = modelNumber.trim().toUpperCase(java.util.Locale.ROOT);
            if (m.equals("A3157") || m.startsWith("A315")) return true;
        }
        if (name != null) {
            String n = name.toLowerCase(java.util.Locale.ROOT);
            return n.contains("powerbeats");
        }
        return false;
    }

    public static final class Sample {
        public final int bpm;
        public final boolean contactSupported;
        public final boolean contactDetected;
        public final Integer energyExpended;
        public final int[] rrIntervals;
        public final long atMillis;

        Sample(int bpm, boolean contactSupported, boolean contactDetected, Integer energyExpended,
               int[] rrIntervals, long atMillis) {
            this.bpm = bpm;
            this.contactSupported = contactSupported;
            this.contactDetected = contactDetected;
            this.energyExpended = energyExpended;
            this.rrIntervals = rrIntervals;
            this.atMillis = atMillis;
        }
    }

    public static Sample parse(byte[] value, long atMillis) {
        if (value == null || value.length < 2) return null;
        try {
            Bytes.Reader r = new Bytes.Reader(value);
            int flags = r.u8();
            int bpm;
            if ((flags & 0x01) != 0) {
                bpm = r.u16le();
            } else {
                bpm = r.u8();
            }
            if (bpm < 20 || bpm > 250) return null;
            int contactBits = (flags >>> 1) & 0x03;
            boolean contactSupported = contactBits >= 2;
            boolean contactDetected = contactBits == 3;
            Integer energy = null;
            if ((flags & 0x08) != 0) {
                if (r.remaining() >= 2) energy = r.u16le();
            }
            int[] rr = new int[0];
            if ((flags & 0x10) != 0) {
                int pairs = r.remaining() / 2;
                if (pairs > 0 && pairs <= 16) {
                    rr = new int[pairs];
                    for (int i = 0; i < pairs; i++) rr[i] = r.u16le();
                }
            }
            return new Sample(bpm, contactSupported, contactDetected, energy, rr, atMillis);
        } catch (Throwable t) {
            return null;
        }
    }
}
