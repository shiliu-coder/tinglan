package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/** Subtle breathing sound-wave rings behind the hero stage. */
public final class StageWavesView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase = 0f;
    private ValueAnimator animator;

    public StageWavesView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(c, 1f));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnim();
    }

    private void startAnim() {
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(5200);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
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
        float base = Ui.dp(getContext(), 44);
        float spread = Ui.dp(getContext(), 28);
        for (int i = 0; i < 4; i++) {
            int alpha = (int) (18 + 10 * (1f - Math.abs(phase - i * 0.22f) / 0.6f));
            alpha = Math.max(5, Math.min(34, alpha));
            paint.setColor((accent & 0x00FFFFFF) | (alpha << 24));
            float r = base + i * spread + phase * Ui.dp(getContext(), 10);
            canvas.drawCircle(cx, cy, r, paint);
        }
    }
}
