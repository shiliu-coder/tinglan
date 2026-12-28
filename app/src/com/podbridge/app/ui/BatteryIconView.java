package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.podbridge.app.R;

/** Small battery glyph: outline, level fill, charging bolt / low-battery color. */
public final class BatteryIconView extends View {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bolt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path boltPath = new Path();
    private int level = -1;
    private boolean charging;
    private final int textColor, subColor, greenColor, dangerColor;

    public BatteryIconView(Context c) {
        this(c, false);
    }

    public BatteryIconView(Context c, boolean forceDark) {
        super(c);
        if (forceDark) {
            textColor = 0xFFFFFFFF;
            subColor = 0xFFA0A0A5;
            greenColor = 0xFF30D158;
            dangerColor = 0xFFFF453A;
        } else {
            textColor = c.getColor(R.color.text);
            subColor = c.getColor(R.color.sub);
            greenColor = c.getColor(R.color.greenFill);
            dangerColor = c.getColor(R.color.dangerFill);
        }
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.dp(c, 1.2f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        bolt.setStyle(Paint.Style.FILL);
    }

    public void set(int level, boolean charging) {
        this.level = level;
        this.charging = charging;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(Ui.dp(getContext(), 27), widthMeasureSpec),
                resolveSize(Ui.dp(getContext(), 14), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float capW = Ui.dp(getContext(), 2.2f);
        float bodyRight = w - capW - Ui.dp(getContext(), 1);
        float top = h * 0.12f;
        float bottom = h * 0.88f;
        float radius = (bottom - top) * 0.28f;
        int color;
        if (charging) color = greenColor;
        else if (level >= 0 && level <= 20) color = dangerColor;
        else color = textColor;
        stroke.setColor(withAlpha(subColor, 150));
        rect.set(Ui.dp(getContext(), 0.8f), top, bodyRight, bottom);
        canvas.drawRoundRect(rect, radius, radius, stroke);
        // terminal cap
        fill.setColor(withAlpha(subColor, 150));
        float capTop = top + (bottom - top) * 0.28f;
        float capBottom = bottom - (bottom - top) * 0.28f;
        rect.set(bodyRight + Ui.dp(getContext(), 0.6f), capTop, w, capBottom);
        canvas.drawRoundRect(rect, capW / 2f, capW / 2f, fill);
        if (level > 0) {
            float inset = Ui.dp(getContext(), 2.2f);
            float innerLeft = inset;
            float innerRight = bodyRight - inset;
            float width = Math.max(0, (innerRight - innerLeft) * Math.min(100, level) / 100f);
            if (width > 0) {
                rect.set(innerLeft, top + inset * 0.8f, innerLeft + Math.max(width, inset * 0.6f), bottom - inset * 0.8f);
                fill.setColor(color);
                canvas.drawRoundRect(rect, radius * 0.5f, radius * 0.5f, fill);
            }
        }
        if (charging) {
            float cx = (bodyRight + Ui.dp(getContext(), 0.8f)) / 2f;
            float cy = (top + bottom) / 2f;
            float s = (bottom - top) * 0.62f;
            boltPath.reset();
            boltPath.moveTo(cx + s * 0.10f, cy - s * 0.62f);
            boltPath.lineTo(cx - s * 0.28f, cy + s * 0.06f);
            boltPath.lineTo(cx - s * 0.02f, cy + s * 0.06f);
            boltPath.lineTo(cx - s * 0.10f, cy + s * 0.62f);
            boltPath.lineTo(cx + s * 0.30f, cy - s * 0.08f);
            boltPath.lineTo(cx + s * 0.04f, cy - s * 0.08f);
            boltPath.close();
            // white bolt over the green fill, green bolt when the fill is empty
            bolt.setColor(level > 30 ? 0xFFFFFFFF : greenColor);
            canvas.drawPath(boltPath, bolt);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}
