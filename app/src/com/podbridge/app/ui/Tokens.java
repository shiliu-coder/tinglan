package com.podbridge.app.ui;

import android.content.Context;
import android.content.res.Resources;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * 「潮汐 Tide」design tokens — the single source of truth for type scale,
 * spacing, radii, touch heights, motion durations, and haptics.
 *
 * <p>Type mapping used in this migration: 10/10.5/11/11.5 → 12; 12.5/13/13.5 → 13;
 * 14/14.5/15/15.5/16 → 15; 17/19 → 17; 20/22/25/26 → 24; 28/30/32/33 → 32; 64 → 64.
 * New UI code should reference these constants (or {@link #space}/{@link #pad})
 * instead of raw dp/sp literals so the static gates stay meaningful:
 * type scale 7+1, spacing 6 tiers, radii 4+full, touch heights 3 tiers.</p>
 */
public final class Tokens {
    private Tokens() {
    }

    // ---- Type scale (sp): 7 steps + self-drawn ring value exception --------
    public static final float SP_12 = 12f;
    public static final float SP_13 = 13f;
    public static final float SP_15 = 15f;
    public static final float SP_17 = 17f;
    public static final float SP_24 = 24f;
    public static final float SP_32 = 32f;
    public static final float SP_64 = 64f;

    /** Allowed type sizes for Ui.text / widget text (7 steps). */
    public static final float[] TYPE = {SP_12, SP_13, SP_15, SP_17, SP_24, SP_32, SP_64};

    /** Self-drawn ring value (clamped to 0.30 × ring width). */
    public static final float RING_VALUE = 28f;
    /** In-ring label; also the minimum legible size for self-drawn Paint text. */
    public static final float RING_LABEL = SP_12;
    /** In-ring label is only drawn while w × 0.14 ≥ label size and fontScale ≤ 1.3. */
    public static final float RING_LABEL_WIDTH_RATIO = 0.14f;
    public static final float RING_VALUE_WIDTH_RATIO = 0.30f;
    public static final float RING_MAX_INLINE_FONT_SCALE = 1.3f;

    // ---- Font weights -------------------------------------------------------
    public static final int WEIGHT_REGULAR = 400;
    public static final int WEIGHT_SEMIBOLD = 600;
    public static final int WEIGHT_BOLD = 700;

    // ---- Spacing (dp): 6 tiers {0, 4, 8, 12, 16, 24} ------------------------
    public static final int SPACE_0 = 0;
    public static final int SPACE_4 = 4;
    public static final int SPACE_8 = 8;
    public static final int SPACE_12 = 12;
    public static final int SPACE_16 = 16;
    public static final int SPACE_24 = 24;
    public static final int[] SPACES = {SPACE_0, SPACE_4, SPACE_8, SPACE_12, SPACE_16, SPACE_24};

    // ---- Radii (dp): 4 tiers + full pill ------------------------------------
    public static final int RADIUS_8 = 8;
    public static final int RADIUS_12 = 12;
    public static final int RADIUS_20 = 20;
    public static final int RADIUS_28 = 28;
    /** Pill/capsule radius; GradientDrawable clamps it to half the view size. */
    public static final int RADIUS_FULL = 999;
    public static final int[] RADII = {RADIUS_8, RADIUS_12, RADIUS_20, RADIUS_28};

    // Semantic aliases (surface hierarchy: L2 inner 12, L1 card 20, L3 dialog 28).
    public static final int RADIUS_SMALL = RADIUS_8;
    public static final int RADIUS_INNER = RADIUS_12;
    public static final int RADIUS_CARD = RADIUS_20;
    public static final int RADIUS_LARGE = RADIUS_28;

    // ---- Heights (dp): 3 touch tiers + shell dimensions ---------------------
    /** Visual chip height; callers should wrap to a 48dp touch target. */
    public static final int HEIGHT_CHIP = 40;
    /** Minimum control / button / segment / icon-button touch height. */
    public static final int HEIGHT_CONTROL = 44;
    /** Minimum list-row / touch-container height. */
    public static final int HEIGHT_ROW = 48;
    /** Bottom-tab item minimum height. */
    public static final int HEIGHT_TAB_ITEM = 50;
    public static final int[] HEIGHTS = {HEIGHT_CONTROL, HEIGHT_ROW, HEIGHT_TAB_ITEM};
    public static final int HEIGHT_TOP_BAR = 46;
    public static final int HEIGHT_TAB_BAR = 62;
    public static final int WIDTH_TAB_ITEM = 72;

    // ---- Haptics: 3 tiers (light / default click / strong) ------------------
    public static final int HAPTIC_LIGHT = HapticFeedbackConstants.KEYBOARD_TAP;
    public static final int HAPTIC_CLICK = HapticFeedbackConstants.CONTEXT_CLICK;
    public static final int HAPTIC_STRONG = HapticFeedbackConstants.LONG_PRESS;

    // ---- Motion token aliases (canonical values + helpers live in Motion) ---
    public static final int DUR_NONE = Motion.DUR_NONE;
    public static final int DUR_PRESS = Motion.DUR_PRESS;
    public static final int DUR_FAST = Motion.DUR_FAST;
    public static final int DUR_QUICK = Motion.DUR_QUICK;
    public static final int DUR_RELEASE = Motion.DUR_RELEASE;
    public static final int DUR_SELECT = Motion.DUR_SELECT;
    public static final int DUR_TAB = Motion.DUR_TAB;
    public static final int DUR_STANDARD = Motion.DUR_STANDARD;
    public static final int DUR_RING = Motion.DUR_RING;
    public static final int DUR_WAVE = Motion.DUR_WAVE;
    public static final int[] DURATIONS = Motion.DURATIONS;

    /** Resolves a spacing token to pixels (parameter must be one of the 6 tiers). */
    public static int space(Context c, int dp) {
        return Ui.dp(c, dp);
    }

    /** Context-free spacing resolution for callers that do not hold a Context. */
    public static int space(int dp) {
        return (int) (dp * Resources.getSystem().getDisplayMetrics().density + 0.5f);
    }

    /** Applies a 4-sided padding from the 6-tier spacing scale. */
    public static void pad(View view, int left, int top, int right, int bottom) {
        Context c = view.getContext();
        view.setPadding(space(c, left), space(c, top), space(c, right), space(c, bottom));
    }

    public static boolean isSpace(int value) {
        return value == SPACE_0 || value == SPACE_4 || value == SPACE_8
                || value == SPACE_12 || value == SPACE_16 || value == SPACE_24;
    }

    public static boolean isRadius(int value) {
        return value == RADIUS_8 || value == RADIUS_12 || value == RADIUS_20
                || value == RADIUS_28 || value == RADIUS_FULL;
    }
}
