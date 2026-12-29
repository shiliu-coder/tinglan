package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import com.podbridge.app.R;

/** Circular battery gauge used by the home hero stage. */
public final class BatteryRingView extends View {
    private static final String[] LEVEL_LABELS = new String[101];
    private static final String UNKNOWN_LABEL = "--";
    private static final String CHARGING_LABEL = "充电中";
    private static final String CAPACITY_LABEL = "当前电量";

    static {
        for (int i = 0; i <= 100; i++) LEVEL_LABELS[i] = String.valueOf(i);
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pctPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics valueMetrics = new Paint.FontMetrics();
    private final RectF oval = new RectF();
    private final float fontScale;
    private final float baseValueSize;
    private final float baseLabelSize;
    private final float valueBaselineNudge;
    private int level = -1;
    private boolean charging;
    private float shown = -1f;
    private ValueAnimator animator;

    public BatteryRingView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        fontScale = c.getResources().getConfiguration().fontScale;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(9f * d);
        trackPaint.setColor(withAlpha(Ui.accentColor(c), 34));
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(9f * d);
        arcPaint.setColor(Ui.accentColor(c));
        int textColor = c.getColor(R.color.text);
        valuePaint.setColor(textColor);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        baseValueSize = Tokens.RING_VALUE * c.getResources().getDisplayMetrics().scaledDensity;
        valuePaint.setTextSize(baseValueSize);
        pctPaint.setColor(textColor);
        pctPaint.setTextAlign(Paint.Align.CENTER);
        pctPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        labelPaint.setColor(c.getColor(R.color.sub));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        baseLabelSize = 12f * c.getResources().getDisplayMetrics().scaledDensity; // Tokens.RING_LABEL
        labelPaint.setTextSize(baseLabelSize);
        valueBaselineNudge = Ui.dp(c, 3);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateContentDescription();
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private void updateContentDescription() {
        CharSequence desc = level < 0
                ? "电量未知"
                : ("电量 " + level + "%" + (charging ? "，充电中" : ""));
        if (!desc.equals(getContentDescription())) {
            setContentDescription(desc);
        }
    }

    private boolean canAnimate() {
        return Motion.enabled(getContext())
                && isAttachedToWindow()
                && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE
                && isShown();
    }

    private void stopAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void startAnimator(float from, float to) {
        animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(Motion.DUR_RING);
        animator.setInterpolator(Motion.interpolator());
        animator.addUpdateListener(a -> {
            if (!Motion.enabled(getContext())) {
                stopAnimator();
                shown = level < 0 ? -1f : level;
                invalidate();
                return;
            }
            shown = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void resumeAnimation() {
        if (level >= 0 && shown != level && canAnimate()) {
            float from = shown < 0 ? 0f : shown;
            startAnimator(from, level);
        }
    }

    public void set(int level, boolean charging) {
        int next = level < 0 ? -1 : Math.max(0, Math.min(100, level));
        if (next == this.level && charging == this.charging) return;
        boolean chargingChanged = charging != this.charging;
        this.level = next;
        this.charging = charging;
        stopAnimator();
        updateContentDescription();
        if (next < 0 || chargingChanged || !canAnimate()) {
            shown = next < 0 ? -1f : next;
            invalidate();
            return;
        }
        float from = shown < 0 ? 0f : shown;
        if (Math.abs(from - next) < 0.01f) {
            shown = next;
            invalidate();
            return;
        }
        startAnimator(from, next);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        resumeAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            resumeAnimation();
            invalidate();
        } else {
            stopAnimator();
            if (level >= 0) shown = level;
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            resumeAnimation();
            invalidate();
        } else {
            stopAnimator();
            if (level >= 0) shown = level;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int want = Ui.dp(getContext(), 118);
        int w = resolveSize(want, widthMeasureSpec);
        int h = resolveSize(want, heightMeasureSpec);
        int size = Math.min(w, h);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        // Ring value: min(28sp × fontScale, 0.30 × width); no per-draw allocation.
        float valueSize = Math.min(baseValueSize, w * 0.30f);
        valuePaint.setTextSize(valueSize);
        float stroke = Math.max(6f, w * 0.075f);
        arcPaint.setStrokeWidth(stroke);
        trackPaint.setStrokeWidth(stroke);
        float pad = stroke / 2f + 2f;
        oval.set(pad, pad, w - pad, h - pad);
        canvas.drawArc(oval, 0, 360, false, trackPaint);
        float shownLevel = level < 0 ? -1f
                : (shown < 0 ? level : Math.max(0f, Math.min(100f, shown)));
        if (level >= 0 && shownLevel > 0.5f) {
            float sweep = Math.max(4f, 360f * shownLevel / 100f);
            canvas.drawArc(oval, -90f, sweep, false, arcPaint);
            double rad = Math.toRadians(-90f + sweep);
            float r = oval.width() / 2f;
            float dotX = w / 2f + (float) (Math.cos(rad) * r);
            float dotY = h / 2f + (float) (Math.sin(rad) * r);
            dotPaint.setColor(arcPaint.getColor());
            canvas.drawCircle(dotX, dotY, stroke * 0.42f, dotPaint);
            dotPaint.setColor(0xFFFFFFFF);
            canvas.drawCircle(dotX, dotY, stroke * 0.18f, dotPaint);
        }
        float cx = w / 2f;
        float cy = h / 2f;
        valuePaint.getFontMetrics(valueMetrics);
        int displayLevel = Math.max(0, Math.min(100, Math.round(shownLevel)));
        String value = level < 0 ? UNKNOWN_LABEL : LEVEL_LABELS[displayLevel];
        float valueY = cy - (valueMetrics.ascent + valueMetrics.descent) / 2f + valueBaselineNudge;
        canvas.drawText(value, cx, valueY, valuePaint);
        if (level >= 0) {
            float pctSize = Math.max(baseLabelSize, valueSize * 0.42f);
            pctPaint.setTextSize(pctSize);
            float valW = valuePaint.measureText(value);
            canvas.drawText("%", cx + valW / 2f + pctSize * 0.42f, valueY - valueSize * 0.12f, pctPaint);
        }
        // In-ring label: 12sp; hidden when w × 0.14 < label size (e.g. 78dp) or fontScale > 1.3.
        boolean showLabel = fontScale <= 1.3f && w * 0.14f >= baseLabelSize;
        if (showLabel) {
            String label = charging ? CHARGING_LABEL : CAPACITY_LABEL;
            canvas.drawText(label, cx, cy + valueSize * 0.78f, labelPaint);
        }
    }
}
