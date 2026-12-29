package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.podbridge.app.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Battery trend curve with two drawing modes:
 *
 * <ul>
 *   <li><b>legacy</b> — {@link #setValues(float[])} keeps the original 2.0.2 geometry
 *   (padX 5dp / padTop 8dp / padBottom 6dp, min span 6, no ticks or time labels) so the
 *   existing 68dp/92dp call sites render pixel-identically.</li>
 *   <li><b>series</b> — {@link #setSeries(float[], long[])} uses the 104dp/112dp canvas
 *   with 22dp top/bottom bands, a 40dp left tick gutter, 8dp right inset, 12sp min/max
 *   ticks + endpoint times, a “放大显示” marker for narrow spans and a “样本不足”
 *   state for fewer than two samples.</li>
 * </ul>
 *
 * The active mode is whichever setter was called last.
 */
public final class SparkView extends View {
    private static final int MODE_LEGACY = 0;
    private static final int MODE_SERIES = 1;

    // legacy geometry (must stay identical to the 2.0.2 baseline)
    private static final float LEGACY_PAD_X_DP = 5f;
    private static final float LEGACY_PAD_TOP_DP = 8f;
    private static final float LEGACY_PAD_BOTTOM_DP = 6f;
    private static final float LEGACY_LINE_DP = 2.2f;
    private static final float LEGACY_DOT_RING_DP = 4.5f;
    private static final float LEGACY_DOT_DP = 3f;
    private static final float LEGACY_MIN_SPAN = 6f;

    // series geometry
    private static final float SERIES_PAD_TOP_DP = 22f;
    private static final float SERIES_PAD_BOTTOM_DP = 22f;
    private static final float SERIES_PAD_LEFT_DP = 40f;
    private static final float SERIES_PAD_RIGHT_DP = 8f;
    private static final float SERIES_ZOOM_SPAN = 10f;
    private static final int SERIES_HEIGHT_DP = 104;
    private static final int SERIES_HEIGHT_LARGE_DP = 112;
    private static final float SERIES_LARGE_FONT_SCALE = 1.3f;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics tickMetrics = new Paint.FontMetrics();
    private final RectF gridRect = new RectF();
    private final int accent;
    private final float fontScale;
    private final float tickSize;
    private final String emptyText = "样本不足";
    private final String zoomText = "放大显示";
    private final String nowText = "现在";
    private final SimpleDateFormat startFormat = new SimpleDateFormat("MM-dd", Locale.ROOT);

    private float[] values;
    private long[] timestamps;
    private int mode = MODE_LEGACY;

    public SparkView(Context c) {
        super(c);
        fontScale = c.getResources().getConfiguration().fontScale;
        accent = Ui.accentColor(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, LEGACY_LINE_DP));
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(accent);
        fill.setStyle(Paint.Style.FILL);
        dot.setColor(accent);
        dotRing.setColor(c.getColor(R.color.card));

        tickSize = Tokens.SP_12 * c.getResources().getDisplayMetrics().scaledDensity;
        tick.setColor(c.getColor(R.color.text3));
        tick.setTextSize(tickSize);
        tick.setTypeface(Ui.font(Tokens.WEIGHT_REGULAR));
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density * 0.5f));
        grid.setColor(c.getColor(R.color.line));
    }

    /** Legacy mode: original geometry, called by HomePage / DevicePage 68dp & 92dp cards. */
    public void setValues(float[] v) {
        boolean changed = mode != MODE_LEGACY;
        values = v;
        timestamps = null;
        mode = MODE_LEGACY;
        if (changed) requestLayout();
        invalidate();
    }

    /** Series mode: timestamped history for the battery-detail dialog (BATT-09). */
    public void setSeries(float[] v, long[] ts) {
        boolean changed = mode != MODE_SERIES;
        values = v;
        timestamps = ts;
        mode = MODE_SERIES;
        if (changed) requestLayout();
        invalidate();
    }

    /** True while the last setter call selected the series canvas. */
    public boolean isSeriesMode() {
        return mode == MODE_SERIES;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (mode == MODE_SERIES) {
            int defaultH = Ui.dp(getContext(), fontScale >= SERIES_LARGE_FONT_SCALE
                    ? SERIES_HEIGHT_LARGE_DP : SERIES_HEIGHT_DP);
            int h = resolveSize(defaultH, heightMeasureSpec);
            int minW = Ui.dp(getContext(), 200);
            int w = resolveSize(Math.max(getSuggestedMinimumWidth(), minW), widthMeasureSpec);
            setMeasuredDimension(w, h);
            return;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mode == MODE_SERIES) {
            drawSeries(canvas);
            return;
        }
        drawLegacy(canvas);
    }

    // ---- legacy (2.0.2) -----------------------------------------------------
    private void drawLegacy(Canvas canvas) {
        if (values == null || values.length < 2) return;
        float w = getWidth();
        float h = getHeight();
        float padX = Ui.dp(getContext(), LEGACY_PAD_X_DP);
        float padTop = Ui.dp(getContext(), LEGACY_PAD_TOP_DP);
        float padBottom = Ui.dp(getContext(), LEGACY_PAD_BOTTOM_DP);
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (max - min < LEGACY_MIN_SPAN) {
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
        fill.setShader(new LinearGradient(0, padTop, 0, h,
                (accent & 0x00FFFFFF) | 0x44000000, (accent & 0x00FFFFFF) | 0x00000000,
                Shader.TileMode.CLAMP));
        canvas.drawPath(area, fill);
        canvas.drawPath(path, line);
        // latest point marker
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1],
                Ui.dp(getContext(), LEGACY_DOT_RING_DP), dotRing);
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1],
                Ui.dp(getContext(), LEGACY_DOT_DP), dot);
    }

    // ---- series (BATT-09) ---------------------------------------------------
    private void drawSeries(Canvas canvas) {
        Context c = getContext();
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        tick.getFontMetrics(tickMetrics);
        if (values == null || values.length < 2) {
            tick.setTextAlign(Paint.Align.CENTER);
            float cy = h / 2f - (tickMetrics.ascent + tickMetrics.descent) / 2f;
            canvas.drawText(emptyText, w / 2f, cy, tick);
            return;
        }
        float padL = Ui.dp(c, SERIES_PAD_LEFT_DP);
        float padR = Ui.dp(c, SERIES_PAD_RIGHT_DP);
        float padT = Ui.dp(c, SERIES_PAD_TOP_DP);
        float padB = Ui.dp(c, SERIES_PAD_BOTTOM_DP);
        float plotL = padL;
        float plotR = w - padR;
        float plotT = padT;
        float plotB = h - padB;
        if (plotR <= plotL + 1f || plotB <= plotT + 1f) return;

        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        boolean zoomed = (max - min) < SERIES_ZOOM_SPAN;
        if (zoomed) {
            // Ample scale around the narrow range so small changes stay readable.
            float mid = (max + min) / 2f;
            min = Math.max(0f, mid - SERIES_ZOOM_SPAN / 2f);
            max = Math.min(100f, min + SERIES_ZOOM_SPAN);
            if (max - min < SERIES_ZOOM_SPAN) min = Math.max(0f, max - SERIES_ZOOM_SPAN);
        }
        float span = Math.max(0.001f, max - min);

        // horizontal grid (top / mid / bottom of the plot area)
        gridRect.set(plotL, plotT, plotR, plotB);
        canvas.drawLine(plotL, plotT, plotR, plotT, grid);
        canvas.drawLine(plotL, (plotT + plotB) / 2f, plotR, (plotT + plotB) / 2f, grid);
        canvas.drawLine(plotL, plotB, plotR, plotB, grid);

        // 12sp min/max ticks inside the 40dp left gutter
        tick.setTextAlign(Paint.Align.RIGHT);
        float tickX = plotL - Ui.dp(c, Tokens.SPACE_4);
        float maxY = plotT - (tickMetrics.ascent + tickMetrics.descent) / 2f;
        float minY = plotB - (tickMetrics.ascent + tickMetrics.descent) / 2f;
        canvas.drawText(Math.round(max) + "%", tickX, maxY, tick);
        canvas.drawText(Math.round(min) + "%", tickX, minY, tick);

        // endpoint times in the 22dp bottom band, from timestamps when provided
        boolean timeOk = timestamps != null && timestamps.length == values.length
                && timestamps[0] > 0 && timestamps[values.length - 1] > 0;
        float bandCenter = plotB + padB / 2f;
        float bandBaseline = bandCenter - (tickMetrics.ascent + tickMetrics.descent) / 2f;
        if (timeOk) {
            tick.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(startFormat.format(new Date(timestamps[0])), plotL, bandBaseline, tick);
        }
        tick.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(nowText, plotR, bandBaseline, tick);

        // top band marker for a zoomed narrow range
        if (zoomed) {
            float topBaseline = padT / 2f - (tickMetrics.ascent + tickMetrics.descent) / 2f;
            canvas.drawText(zoomText, plotR, topBaseline, tick);
        }

        float plotW = plotR - plotL;
        float plotH = plotB - plotT;
        float[] xs = new float[values.length];
        float[] ys = new float[values.length];
        boolean useTimeAxis = timeOk && timestamps[values.length - 1] > timestamps[0];
        long t0 = useTimeAxis ? timestamps[0] : 0L;
        float tSpan = useTimeAxis ? (float) (timestamps[values.length - 1] - timestamps[0]) : 0f;
        for (int i = 0; i < values.length; i++) {
            float fx = useTimeAxis
                    ? (timestamps[i] - t0) / tSpan
                    : (float) i / (values.length - 1);
            xs[i] = plotL + plotW * Math.max(0f, Math.min(1f, fx));
            ys[i] = plotT + plotH * (1f - (values[i] - min) / span);
        }
        Path path = new Path();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < values.length; i++) {
            float midX = (xs[i - 1] + xs[i]) / 2f;
            path.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i]);
        }
        Path area = new Path(path);
        area.lineTo(xs[values.length - 1], plotB);
        area.lineTo(xs[0], plotB);
        area.close();
        fill.setShader(new LinearGradient(0, plotT, 0, plotB,
                (accent & 0x00FFFFFF) | 0x44000000, (accent & 0x00FFFFFF) | 0x00000000,
                Shader.TileMode.CLAMP));
        canvas.drawPath(area, fill);
        canvas.drawPath(path, line);
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1],
                Ui.dp(c, LEGACY_DOT_RING_DP), dotRing);
        canvas.drawCircle(xs[values.length - 1], ys[values.length - 1],
                Ui.dp(c, LEGACY_DOT_DP), dot);
    }
}
