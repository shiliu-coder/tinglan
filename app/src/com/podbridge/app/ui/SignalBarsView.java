package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.podbridge.app.R;

/** Five-bar signal strength indicator for the find-earbuds card. */
public final class SignalBarsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int onColor;
    private final int offColor;
    private int bars;

    public SignalBarsView(Context c) {
        super(c);
        onColor = c.getColor(R.color.accent);
        offColor = c.getColor(R.color.line);
    }

    public void setBars(int bars) {
        this.bars = Math.max(0, Math.min(5, bars));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float gap = w * 0.06f;
        float barW = (w - gap * 4) / 5f;
        for (int i = 0; i < 5; i++) {
            float bh = h * (i + 1) / 5f;
            float left = i * (barW + gap);
            float top = h - bh;
            paint.setColor(i < bars ? onColor : offColor);
            canvas.drawRoundRect(new RectF(left, top, left + barW, h), barW / 3f, barW / 3f, paint);
        }
    }
}
