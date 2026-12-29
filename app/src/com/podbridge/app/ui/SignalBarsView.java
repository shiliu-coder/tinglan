package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.podbridge.app.R;

/**
 * Five-bar signal strength indicator for the find-earbuds card. Optionally renders a
 * 12sp level label (无信号 / 很远 / 有点远 / 较近 / 很近 / 非常近) to the right of the
 * bars when the view is wide enough; the bar-only geometry is unchanged.
 */
public final class SignalBarsView extends View {
    private static final String[] LEVELS = {"无信号", "很远", "有点远", "较近", "很近", "非常近"};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics labelMetrics = new Paint.FontMetrics();
    private final RectF barRect = new RectF();
    private final float labelSize;
    private final int onColor;
    private final int offColor;
    private final float gapPx;
    private int bars;
    private String levelText;

    public SignalBarsView(Context c) {
        super(c);
        onColor = Ui.accentColor(c);
        offColor = c.getColor(R.color.line);
        labelSize = Tokens.SP_12 * c.getResources().getDisplayMetrics().scaledDensity;
        labelPaint.setColor(c.getColor(R.color.text3));
        labelPaint.setTextSize(labelSize);
        labelPaint.setTypeface(Ui.font(Tokens.WEIGHT_REGULAR));
        labelPaint.setTextAlign(Paint.Align.LEFT);
        gapPx = Ui.dp(c, Tokens.SPACE_8);
        updateContentDescription();
    }

    /** Level wording for a 0–5 bar count. */
    public static String levelText(int bars) {
        int clamped = Math.max(0, Math.min(5, bars));
        return LEVELS[clamped];
    }

    public void setBars(int bars) {
        this.bars = Math.max(0, Math.min(5, bars));
        updateContentDescription();
        invalidate();
    }

    /** Optional 12sp level label drawn beside the bars when the view has room. */
    public void setLevelText(String text) {
        levelText = text == null || text.isEmpty() ? null : text;
        updateContentDescription();
        invalidate();
    }

    /** Convenience: set both bar count and level wording in one call. */
    public void setBars(int bars, String text) {
        this.bars = Math.max(0, Math.min(5, bars));
        this.levelText = text == null || text.isEmpty() ? null : text;
        updateContentDescription();
        invalidate();
    }

    private void updateContentDescription() {
        String label = levelText == null ? levelText(bars) : levelText;
        String desc = "信号强度 " + bars + "/5 · " + label;
        if (!desc.equals(getContentDescription())) setContentDescription(desc);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float barsW = w;
        String shownLabel = null;
        if (levelText != null) {
            float textW = labelPaint.measureText(levelText);
            if (textW + gapPx < w * 0.75f) {
                barsW = Math.max(Ui.dp(getContext(), 24), w - textW - gapPx);
                shownLabel = levelText;
            }
        }
        float gap = barsW * 0.06f;
        float barW = (barsW - gap * 4) / 5f;
        for (int i = 0; i < 5; i++) {
            float bh = h * (i + 1) / 5f;
            float left = i * (barW + gap);
            float top = h - bh;
            paint.setColor(i < bars ? onColor : offColor);
            barRect.set(left, top, left + barW, h);
            canvas.drawRoundRect(barRect, barW / 3f, barW / 3f, paint);
        }
        if (shownLabel != null) {
            labelPaint.getFontMetrics(labelMetrics);
            float baseline = h / 2f - (labelMetrics.ascent + labelMetrics.descent) / 2f;
            canvas.drawText(shownLabel, barsW + gapPx, baseline, labelPaint);
        }
    }
}
