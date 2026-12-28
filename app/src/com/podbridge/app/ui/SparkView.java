package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import com.podbridge.app.R;

/** Smooth battery-history curve with a soft area fill; auto-scales to its data range. */
public final class SparkView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] values;
    private final int accent;

    public SparkView(Context c) {
        super(c);
        accent = c.getColor(R.color.accent);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 2.2f));
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(accent);
        fill.setStyle(Paint.Style.FILL);
        dot.setColor(accent);
        dotRing.setColor(c.getColor(R.color.card));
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
        float padX = Ui.dp(getContext(), 5);
        float padTop = Ui.dp(getContext(), 8);
        float padBottom = Ui.dp(getContext(), 6);
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (max - min < 6f) {
            float mid = (max + min) / 2f;
            min = mid - 3f;
            max = mid + 3f;
        }
        float span = max - min;
        float usableW = w - 2 * padX;
        float usableH = h - padTop - padBottom;
        float[] xs = new float[values.length];
        float[] ys = new float[values.length];
        for (int i = 0; i < values.length; i++) {
            xs[i] = padX + usableW * i / (values.length - 1);
            ys[i] = padTop + usableH * (1f - (values[i] - min) / span);
        }
        Path path = new Path();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < values.length; i++) {
            float midX = (xs[i - 1] + xs[i]) / 2f;
            path.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i]);
        }
        Path area = new Path(path);
        area.lineTo(xs[values.length - 1], h);
        area.lineTo(xs[0], h);
        area.close();
        fill.setShader(new LinearGradient(0, padTop, 0, h, (accent & 0x00FFFFFF) | 0x44000000, (accent & 0x00FFFFFF) | 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawPath(area, fill);
        canvas.drawPath(path, line);
        // latest point marker
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1], Ui.dp(getContext(), 4.5f), dotRing);
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1], Ui.dp(getContext(), 3f), dot);
    }
}
