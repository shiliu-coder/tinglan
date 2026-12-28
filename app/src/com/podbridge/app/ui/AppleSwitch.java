package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;

import com.podbridge.app.R;

/** iOS-style switch: green capsule track with a spring-animated white thumb. */
public final class AppleSwitch extends View {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(AppleSwitch sw, boolean isChecked);
    }

    private final float trackW, trackH, thumbR;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int onColor, offColor;
    private boolean checked;
    private float progress;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public AppleSwitch(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        trackW = 51 * d;
        trackH = 31 * d;
        thumbR = 13.5f * d;
        onColor = c.getColor(R.color.greenFill);
        offColor = c.getColor(R.color.switchTrackOff);
        trackPaint.setColor(offColor);
        thumbPaint.setColor(0xFFFFFFFF);
        shadowPaint.setColor(0x26000000);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> {
            if (!isEnabled()) return;
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            toggleInternal();
        });
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
        listener = l;
    }

    public boolean isChecked() {
        return checked;
    }

    /** Programmatic update (does not notify the listener). */
    public void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        float target = value ? 1f : 0f;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (isAttachedToWindow()) {
            animator = ValueAnimator.ofFloat(progress, target);
            animator.setDuration(190);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            progress = target;
            invalidate();
        }
    }

    /** Toggles like a tap (ignored while disabled); notifies the listener. */
    public void toggle() {
        if (!isEnabled()) return;
        toggleInternal();
    }

    private void toggleInternal() {
        setChecked(!checked);
        if (listener != null) listener.onCheckedChanged(this, checked);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.4f);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = (int) Math.ceil(trackW);
        int h = (int) Math.ceil(trackH);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = (getWidth() - trackW) / 2f;
        float top = (getHeight() - trackH) / 2f;
        rect.set(left, top, left + trackW, top + trackH);
        float r = trackH / 2f;
        int track = blend(offColor, onColor, progress);
        trackPaint.setColor(track);
        canvas.drawRoundRect(rect, r, r, trackPaint);
        float cx = left + r + (trackW - 2 * r) * progress;
        float cy = top + r;
        canvas.drawCircle(cx, cy + getContext().getResources().getDisplayMetrics().density, thumbR + 0.5f, shadowPaint);
        canvas.drawCircle(cx, cy, thumbR, thumbPaint);
    }

    private static int blend(int a, int b, float t) {
        float u = 1f - t;
        int aa = (int) (((a >>> 24) & 0xFF) * u + ((b >>> 24) & 0xFF) * t);
        int rr = (int) (((a >> 16) & 0xFF) * u + ((b >> 16) & 0xFF) * t);
        int gg = (int) (((a >> 8) & 0xFF) * u + ((b >> 8) & 0xFF) * t);
        int bb = (int) ((a & 0xFF) * u + (b & 0xFF) * t);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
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
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override
    public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(event);
        event.setClassName("android.widget.Switch");
        event.setChecked(checked);
    }
}
