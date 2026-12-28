package com.podbridge.app.core;

/**
 * Pure-Java hearing screening state machine (not a medical-grade or Apple
 * guided hearing test). Tests five frequencies per ear with a simplified
 * ascending/descending bracketing procedure, then interpolates the measured
 * thresholds to the eight bands used by the AirPods 0x2A audiogram payload
 * (250/500/1000/2000/3000/4000/6000/8000 Hz).
 */
public final class HearingTest {
    public static final int[] TEST_FREQS = {500, 1000, 2000, 4000, 8000};
    public static final int[] BANDS = {250, 500, 1000, 2000, 3000, 4000, 6000, 8000};
    public static final int TOTAL_STEPS = 10;
    public static final int START_LEVEL = 40;
    public static final int MIN_LEVEL = 0;
    public static final int MAX_LEVEL = 100;
    private static final int STEP_DOWN = 10;
    private static final int STEP_UP = 5;
    private static final int MAX_PRESENTATIONS = 16;

    public static final class Step {
        public final boolean frequencyDone;
        public final boolean allDone;
        public final int threshold;

        Step(boolean frequencyDone, boolean allDone, int threshold) {
            this.frequencyDone = frequencyDone;
            this.allDone = allDone;
            this.threshold = threshold;
        }
    }

    private final int[][] measured = new int[2][TEST_FREQS.length]; // -1 until measured
    private final int[][] bands = new int[2][BANDS.length];
    private int ear;
    private int freqIndex;
    private int level = START_LEVEL;
    private int presentations;
    private int lastHeard = -1;
    private boolean lastWasNotHeard;
    private boolean done;

    public HearingTest() {
        for (int[] row : measured) java.util.Arrays.fill(row, -1);
    }

    public int ear() {
        return done ? 1 : ear;
    }

    public int testIndex() {
        return freqIndex;
    }

    public int freqHz() {
        return TEST_FREQS[freqIndex];
    }

    public int level() {
        return level;
    }

    public int presentations() {
        return presentations;
    }

    /** Number of finished ear/frequency steps (0..10). */
    public int completedSteps() {
        return done ? TOTAL_STEPS : ear * TEST_FREQS.length + freqIndex;
    }

    public boolean isDone() {
        return done;
    }

    /** Feeds the user's answer for the tone presented at the current level. */
    public Step respond(boolean heard) {
        if (done) return new Step(false, true, 0);
        Step result;
        if (heard) {
            lastHeard = level;
            if (lastWasNotHeard || level <= MIN_LEVEL) {
                result = finishFrequency(level);
            } else {
                lastWasNotHeard = false;
                level = Math.max(MIN_LEVEL, level - STEP_DOWN);
                result = new Step(false, false, -1);
            }
        } else {
            if (level >= MAX_LEVEL) {
                int t = lastHeard >= MIN_LEVEL ? lastHeard : MAX_LEVEL;
                result = finishFrequency(t);
            } else {
                lastWasNotHeard = true;
                level = Math.min(MAX_LEVEL, level + STEP_UP);
                result = new Step(false, false, -1);
            }
        }
        presentations++;
        if (!result.frequencyDone && presentations >= MAX_PRESENTATIONS) {
            int t = lastHeard >= MIN_LEVEL ? lastHeard : level;
            result = finishFrequency(t);
        }
        return result;
    }

    private Step finishFrequency(int threshold) {
        int t = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, threshold));
        measured[ear][freqIndex] = t;
        boolean freqDone = true;
        boolean allDone = false;
        freqIndex++;
        if (freqIndex >= TEST_FREQS.length) {
            freqIndex = 0;
            ear++;
            if (ear >= 2) {
                ear = 1;
                computeBands();
                done = true;
                allDone = true;
            }
        }
        if (!done) {
            level = START_LEVEL;
            presentations = 0;
            lastHeard = -1;
            lastWasNotHeard = false;
        }
        return new Step(freqDone, allDone, t);
    }

    private void computeBands() {
        for (int e = 0; e < 2; e++) {
            int[] m = measured[e];
            int[] b = bands[e];
            b[0] = m[0]; // 250 Hz interpolated from 500 Hz
            b[1] = m[0]; // 500
            b[2] = m[1]; // 1000
            b[3] = m[2]; // 2000
            b[4] = (int) Math.round((m[2] + m[3]) / 2.0); // 3000
            b[5] = m[3]; // 4000
            b[6] = (int) Math.round((m[3] + m[4]) / 2.0); // 6000
            b[7] = m[4]; // 8000
        }
    }

    /** Measured thresholds for the five tested frequencies, [ear][test index]. */
    public int[][] measured() {
        int[][] out = new int[2][];
        out[0] = measured[0].clone();
        out[1] = measured[1].clone();
        return out;
    }

    /** Eight-band thresholds ready for Applying to the 0x2A audiogram payload, [ear][band]. */
    public int[][] bands() {
        int[][] out = new int[2][];
        out[0] = bands[0].clone();
        out[1] = bands[1].clone();
        return out;
    }
}
