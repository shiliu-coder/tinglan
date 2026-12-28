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
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float baseValueSize;
    private final float baseLabelSize;
    private int level = -1;
    private boolean charging;
    private float shown = -1f;
    private ValueAnimator animator;

    public BatteryRingView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(9f * d);
        trackPaint.setColor(withAlpha(Ui.accentColor(c), 34));
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(9f * d);
        arcPaint.setColor(Ui.accentColor(c));
        valuePaint.setColor(c.getColor(R.color.text));
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        baseValueSize = 27f * c.getResources().getDisplayMetrics().scaledDensity;
        valuePaint.setTextSize(baseValueSize);
        labelPaint.setColor(c.getColor(R.color.sub));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        baseLabelSize = 10f * c.getResources().getDisplayMetrics().scaledDensity;
        labelPaint.setTextSize(baseLabelSize);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    public void set(int level, boolean charging) {
        int next = level < 0 ? -1 : Math.max(0, Math.min(100, level));
        if (next == this.level && charging == this.charging) return;
        boolean chargingChanged = charging != this.charging;
        this.level = next;
        this.charging = charging;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (next < 0 || !isAttachedToWindow() || chargingChanged) {
            shown = next < 0 ? -1f : next;
            invalidate();
            return;
        }
        float from = shown < 0 ? 0f : shown;
        animator = ValueAnimator.ofFloat(from, next);
        animator.setDuration(520);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f));
        animator.addUpdateListener(a -> {
            shown = (float) a.getAnimatedValue();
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
        // Fit text to the ring width: 104dp at default font scale keeps 27sp/10sp,
        // while the 78dp preview ring and large font scales shrink to stay inside.
        valuePaint.setTextSize(Math.min(baseValueSize, w * 0.30f));
        labelPaint.setTextSize(Math.min(baseLabelSize, w * 0.115f));
        float stroke = Math.max(6f, w * 0.075f);
        arcPaint.setStrokeWidth(stroke);
        trackPaint.setStrokeWidth(stroke);
        float pad = stroke / 2f + 2f;
        oval.set(pad, pad, w - pad, h - pad);
        canvas.drawArc(oval, 0, 360, false, trackPaint);
        int lv = level < 0 ? 0 : level;
        float shownLevel = shown < 0 ? lv : Math.max(0f, Math.min(100f, shown));
        if (lv > 0 && shownLevel > 0.5f) {
            float sweep = Math.max(4f, 360f * shownLevel / 100f);
            canvas.drawArc(oval, -90f, sweep, false, arcPaint);
            double rad = Math.toRadians(-90f + sweep);
            float r = oval.width() / 2f;
            float dotX = w / 2f + (float) (Math.cos(rad) * r);
            float dotY = h / 2f + (float) (Math.sin(rad) * r);
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(arcPaint.getColor());
            canvas.drawCircle(dotX, dotY, arcPaint.getStrokeWidth() * 0.42f, dot);
            dot.setColor(0xFFFFFFFF);
            canvas.drawCircle(dotX, dotY, arcPaint.getStrokeWidth() * 0.18f, dot);
        }
        float cx = w / 2f;
        float cy = h / 2f;
        Paint.FontMetrics fm = valuePaint.getFontMetrics();
        String value = level < 0 ? "--" : String.valueOf(lv);
        float valueY = cy - (fm.ascent + fm.descent) / 2f + Ui.dp(getContext(), 3);
        canvas.drawText(value, cx, valueY, valuePaint);
        if (level >= 0) {
            float pctSize = valuePaint.getTextSize() * 0.42f;
            Paint pct = new Paint(valuePaint);
            pct.setTextSize(pctSize);
            float valW = valuePaint.measureText(value);
            canvas.drawText("%", cx + valW / 2f + pctSize * 0.42f, valueY - valuePaint.getTextSize() * 0.12f, pct);
        }
        String label = charging ? "充电中" : "当前电量";
        canvas.drawText(label, cx, cy + valuePaint.getTextSize() * 0.78f, labelPaint);
    }
}
