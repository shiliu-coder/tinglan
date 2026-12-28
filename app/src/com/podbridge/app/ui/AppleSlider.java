package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.podbridge.app.R;

import java.util.function.IntConsumer;

/** iOS-style slider: slim track, filled leading portion, white circular thumb. */
public final class AppleSlider extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int min, max;
    private final float thumbR, trackH;
    private int value;
    private boolean dragging;
    private IntConsumer onDone;
    private IntConsumer onProgress;

    public AppleSlider(Context c, int min, int max, int value) {
        super(c);
        this.min = min;
        this.max = Math.max(min, max);
        this.value = clamp(value);
        float d = c.getResources().getDisplayMetrics().density;
        thumbR = 11 * d;
        trackH = 4 * d;
        trackPaint.setColor(c.getColor(R.color.fill));
        activePaint.setColor(c.getColor(R.color.accent));
        thumbPaint.setColor(0xFFFFFFFF);
        shadowPaint.setColor(0x26000000);
        setClickable(true);
    }

    public void setOnDone(IntConsumer l) {
        onDone = l;
    }

    public void setOnProgress(IntConsumer l) {
        onProgress = l;
    }

    public boolean isDragging() {
        return dragging;
    }

    public int getValue() {
        return value;
    }

    private int clamp(int v) {
        return Math.max(min, Math.min(max, v));
    }

    /** Updates from state unless the user is dragging the thumb. */
    public void bind(int v) {
        if (dragging) return;
        int c = clamp(v);
        if (c != value) {
            value = c;
            invalidate();
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.4f);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = resolveSize(Ui.dp(getContext(), 200), widthMeasureSpec);
        int h = resolveSize((int) Math.ceil(Math.max(Ui.dp(getContext(), 34), thumbR * 2 + Ui.dp(getContext(), 8))), heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    private float pad() {
        return thumbR + Ui.dp(getContext(), 2);
    }

    private float fraction() {
        return max == min ? 0f : (value - min) / (float) (max - min);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float cy = getHeight() / 2f;
        float left = pad();
        float right = w - pad();
        if (right <= left) return;
        rect.set(left, cy - trackH / 2f, right, cy + trackH / 2f);
        float r = trackH / 2f;
        canvas.drawRoundRect(rect, r, r, trackPaint);
        float cx = left + (right - left) * fraction();
        rect.set(left, cy - trackH / 2f, cx, cy + trackH / 2f);
        canvas.drawRoundRect(rect, r, r, activePaint);
        canvas.drawCircle(cx, cy + Ui.dp(getContext(), 0.8f), thumbR + 0.5f, shadowPaint);
        canvas.drawCircle(cx, cy, thumbR, thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                updateFromX(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) updateFromX(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    updateFromX(e.getX());
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    if (onDone != null) onDone.accept(value);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void updateFromX(float x) {
        float left = pad();
        float right = getWidth() - pad();
        if (right <= left) return;
        float t = Math.max(0f, Math.min(1f, (x - left) / (right - left)));
        int v = clamp(Math.round(min + t * (max - min)));
        if (v != value) {
            value = v;
            if (onProgress != null) onProgress.accept(value);
            invalidate();
        }
    }
}
