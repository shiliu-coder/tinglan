package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import com.podbridge.app.R;

/** Minimal line chart for the battery history card (0–100 % vertically). */
public final class SparkView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] values;

    public SparkView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(c, 2));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(c.getColor(R.color.accent));
    }

    public void setValues(float[] v) {
        values = v;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (values == null || values.length < 2) return;
        float w = getWidth();
        float h = getHeight();
        float pad = Ui.dp(getContext(), 4);
        Path path = new Path();
        for (int i = 0; i < values.length; i++) {
            float x = pad + (w - 2 * pad) * i / (values.length - 1);
            float level = Math.max(0, Math.min(100, values[i]));
            float y = pad + (h - 2 * pad) * (1f - level / 100f);
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        canvas.drawPath(path, paint);
    }
}
