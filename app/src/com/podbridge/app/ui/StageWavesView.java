package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Subtle breathing sound-wave rings behind the hero stage. */
public final class StageWavesView extends View {
    private static final int WAVE_COUNT = 2;
    // Hero-controlled wave strength: 5–16% while animating, one static ring at 8% in reduced motion.
    private static final int ALPHA_MIN = Math.round(0.05f * 255f);
    private static final int ALPHA_MAX = Math.round(0.16f * 255f);
    private static final int ALPHA_STATIC = Math.round(0.08f * 255f);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float phase = 0f;
    private ValueAnimator animator;

    public StageWavesView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(c, 1f));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private boolean canAnimate() {
        return Motion.enabled(getContext())
                && isAttachedToWindow()
                && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE
                && isShown();
    }

    private void syncAnimator() {
        if (paint == null) return;
        if (!canAnimate()) {
            stopAnim();
            return;
        }
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Motion.DUR_WAVE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setInterpolator(Motion.waveInterpolator());
        animator.addUpdateListener(a -> {
            if (!Motion.enabled(getContext())) {
                stopAnim();
                phase = 0f;
                invalidate();
                return;
            }
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnim() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            syncAnimator();
            invalidate();
        } else {
            stopAnim();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            syncAnimator();
            invalidate();
        } else {
            stopAnim();
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        int accent = Ui.accentColor(getContext());
        float cx = w * 0.84f;
        float cy = h * 0.38f;
        float base = 44f * density;
        float spread = 28f * density;
        if (!Motion.enabled(getContext())) {
            // "Remove animations": one static ring at 8%, no running animator.
            paint.setColor((accent & 0x00FFFFFF) | (ALPHA_STATIC << 24));
            canvas.drawCircle(cx, cy, base, paint);
            return;
        }
        for (int i = 0; i < WAVE_COUNT; i++) {
            float distance = Math.abs(phase - i * 0.5f);
            float weight = clamp01(1f - distance / 0.5f);
            int alpha = Math.round(ALPHA_MIN + (ALPHA_MAX - ALPHA_MIN) * weight);
            alpha = Math.max(ALPHA_MIN, Math.min(ALPHA_MAX, alpha));
            paint.setColor((accent & 0x00FFFFFF) | (alpha << 24));
            float r = base + i * spread + phase * 10f * density;
            canvas.drawCircle(cx, cy, r, paint);
        }
    }
}
