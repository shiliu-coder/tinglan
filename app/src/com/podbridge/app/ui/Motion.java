package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;

/**
 * Unified motion policy: the allowed duration set, shared interpolators, and
 * the system "remove animations" fallback.
 *
 * <p>When {@link #enabled(Context)} is false, callers must jump directly to the
 * final state (no fade/slide/scale, no running animator).</p>
 */
public final class Motion {
    private Motion() {
    }

    // Allowed duration set: {0, 90, 120, 160, 180, 200, 220, 240, 480, 6000} ms.
    public static final int DUR_NONE = 0;
    /** Press scale-down. */
    public static final int DUR_PRESS = 90;
    /** Fast micro transition. */
    public static final int DUR_FAST = 120;
    /** Short transition (island/overlay steps). */
    public static final int DUR_QUICK = 160;
    /** Release scale-up; AppleSwitch and overlay exits. */
    public static final int DUR_RELEASE = 180;
    /** Segmented-control thumb slide. */
    public static final int DUR_SELECT = 200;
    /** Tab switch. */
    public static final int DUR_TAB = 220;
    /** Standard page / dialog transition. */
    public static final int DUR_STANDARD = 240;
    /** BatteryRing arc + number sync. */
    public static final int DUR_RING = 480;
    /** StageWaves breathing cycle. */
    public static final int DUR_WAVE = 6000;

    public static final int[] DURATIONS = {
            DUR_NONE, DUR_PRESS, DUR_FAST, DUR_QUICK, DUR_RELEASE,
            DUR_SELECT, DUR_TAB, DUR_STANDARD, DUR_RING, DUR_WAVE
    };

    public static final float DECELERATE_FACTOR = 1.6f;
    public static final float PRESS_FACTOR = 1.8f;

    /**
     * True while system animators are enabled. Honors the "Remove animations"
     * accessibility setting and animator duration scale = 0.
     */
    public static boolean enabled(Context c) {
        return ValueAnimator.areAnimatorsEnabled();
    }

    /** Duration that collapses to 0 when animations are disabled. */
    public static int duration(Context c, int durationMs) {
        return enabled(c) ? durationMs : DUR_NONE;
    }

    /** Standard decelerate (1.6) for selection / ring / page transitions. */
    public static Interpolator interpolator() {
        return new DecelerateInterpolator(DECELERATE_FACTOR);
    }

    /** Slightly stronger decelerate (1.8) for press release. */
    public static Interpolator pressInterpolator() {
        return new DecelerateInterpolator(PRESS_FACTOR);
    }

    /** Gentle accelerate/decelerate breathing for StageWaves. */
    public static Interpolator waveInterpolator() {
        return new AccelerateDecelerateInterpolator();
    }
}
