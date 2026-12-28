package com.podbridge.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.R;

import java.util.function.IntConsumer;

/**
 * iOS-style segmented control: capsule track with a sliding thumb and
 * evenly weighted text segments.
 */
public final class SegmentedControl extends LinearLayout {
    private final TextView[] segments;
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();
    private final boolean[] allowed;
    private final IntConsumer onSelect;
    private int selected;
    private float thumbPos;
    private ValueAnimator animator;

    public SegmentedControl(Context c, String[] labels, int selected, IntConsumer onSelect) {
        super(c);
        this.onSelect = onSelect;
        setOrientation(HORIZONTAL);
        setWillNotDraw(false);
        int pad = Ui.dp(c, 2);
        setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(c.getColor(R.color.fill));
        bg.setCornerRadius(Ui.dp(c, 10));
        setBackground(bg);
        thumbPaint.setColor(c.getColor(R.color.segmentThumb));
        shadowPaint.setColor(0x14000000);
        segments = new TextView[labels.length];
        allowed = new boolean[labels.length];
        this.selected = selected;
        this.thumbPos = selected;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView tv = new TextView(c);
            tv.setText(labels[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tv.setMinHeight(Ui.dp(c, 40));
            tv.setPadding(Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6));
            tv.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, TypedValue.COMPLEX_UNIT_SP);
            allowed[i] = true;
            tv.setOnClickListener(v -> {
                if (!allowed[index]) return;
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                select(index, true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            addView(tv, lp);
            segments[i] = tv;
        }
        updateTextColors();
    }

    public int getSelected() {
        return selected;
    }

    /** Programmatic selection: no callback. */
    public void select(int index) {
        if (index < 0) {
            selected = -1;
            updateTextColors();
            return;
        }
        select(index, false);
    }

    private void select(int index, boolean notify) {
        if (index < 0 || index >= segments.length) return;
        if (!allowed[index] && notify) return;
        boolean changed = selected != index;
        selected = index;
        updateTextColors();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (isAttachedToWindow() && getWidth() > 0) {
            animator = ValueAnimator.ofFloat(thumbPos, (float) index);
            animator.setDuration(200);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                thumbPos = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            thumbPos = index;
            invalidate();
        }
        if (notify && changed && onSelect != null) onSelect.accept(index);
    }

    public void setSegmentEnabled(int index, boolean enabled) {
        if (index < 0 || index >= segments.length) return;
        allowed[index] = enabled;
        segments[index].setEnabled(enabled);
        segments[index].setAlpha(enabled ? 1f : 0.32f);
    }

    private void updateTextColors() {
        Context c = getContext();
        for (int i = 0; i < segments.length; i++) {
            boolean sel = i == selected;
            segments[i].setTextColor(c.getColor(sel ? R.color.text : R.color.sub));
            segments[i].setTypeface(Ui.font(sel ? 600 : 400));
            segments[i].setSelected(sel);
        }
        invalidate();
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
    public void onRtlPropertiesChanged(int layoutDirection) {
        super.onRtlPropertiesChanged(layoutDirection);
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (getChildCount() > 0 && selected >= 0) {
            int i = Math.max(0, Math.min(segments.length - 1, selected));
            // interpolate between segment bounds so the thumb slides across the track
            float pos = Math.max(0f, Math.min(Math.max(0, segments.length - 1), thumbPos));
            int lo = (int) Math.floor(pos);
            int hi = Math.min(segments.length - 1, lo + 1);
            float frac = pos - lo;
            View a = getChildAt(lo);
            View b = getChildAt(hi);
            float left = a.getLeft() + (b.getLeft() - a.getLeft()) * frac;
            float right = a.getRight() + (b.getRight() - a.getRight()) * frac;
            float top = a.getTop();
            float bottom = a.getBottom();
            float radius = Ui.dp(getContext(), 8);
            thumbRect.set(left, top, right, bottom);
            RectF shadow = new RectF(left, top + Ui.dp(getContext(), 1), right, bottom + Ui.dp(getContext(), 1));
            canvas.drawRoundRect(shadow, radius, radius, shadowPaint);
            canvas.drawRoundRect(thumbRect, radius, radius, thumbPaint);
            if (i != selected) invalidate();
        }
        super.dispatchDraw(canvas);
    }
}
