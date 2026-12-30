package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import com.podbridge.app.R;
import com.podbridge.app.core.HearingLog;

import java.util.Locale;

/**
 * Local-only 8-band hearing-record chart (250..8000 Hz, 0..120 dB HL, Y inverted).
 * Left ear: accent solid line + filled dots. Right ear: secondary dashed line + hollow dots.
 * Optional overlay compare: another record is drawn behind as a thin ghost line.
 */
public final class HearingChartView extends View {
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leftLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rightLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leftDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rightDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leftPath = new Path();
    private final Path rightPath = new Path();
    private final Paint compareLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint compareDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path comparePath = new Path();
    private final int accent;
    private final int sub;
    private final int text3;
    private int[][] bands;
    private int[][] compareBands;
    private String compareLabel;
    private final float density;

    public HearingChartView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        accent = Ui.accentColor(c);
        sub = c.getColor(R.color.sub);
        text3 = c.getColor(R.color.text3);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Math.max(1f, density * 0.5f));
        grid.setColor(c.getColor(R.color.line));
        axisText.setColor(text3);
        axisText.setTextSize(Tokens.SP_12 * c.getResources().getDisplayMetrics().scaledDensity);
        axisText.setTypeface(Ui.font(Tokens.WEIGHT_REGULAR));
        leftLine.setStyle(Paint.Style.STROKE);
        leftLine.setStrokeWidth(2f * density);
        leftLine.setStrokeCap(Paint.Cap.ROUND);
        leftLine.setColor(accent);
        rightLine.setStyle(Paint.Style.STROKE);
        rightLine.setStrokeWidth(2f * density);
        rightLine.setStrokeCap(Paint.Cap.ROUND);
        rightLine.setColor(sub);
        rightLine.setPathEffect(new DashPathEffect(new float[]{6f * density, 4f * density}, 0f));
        leftDot.setStyle(Paint.Style.FILL);
        leftDot.setColor(accent);
        rightDot.setStyle(Paint.Style.STROKE);
        rightDot.setStrokeWidth(1.8f * density);
        rightDot.setColor(sub);
        compareLine.setStyle(Paint.Style.STROKE);
        compareLine.setStrokeWidth(1.5f * density);
        compareLine.setStrokeCap(Paint.Cap.ROUND);
        compareLine.setColor(text3);
        compareDot.setStyle(Paint.Style.STROKE);
        compareDot.setStrokeWidth(1.5f * density);
        compareDot.setColor(text3);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setBands(int[][] bands) {
        this.bands = bands;
        refreshDescription();
        invalidate();
    }

    /** Overlays another record as a thin ghost line so two sessions can be compared at a glance. */
    public void setCompare(int[][] bands, String label) {
        compareBands = bands != null && bands.length >= 2 ? bands : null;
        compareLabel = compareBands != null && label != null && !label.isEmpty() ? label : null;
        refreshDescription();
        invalidate();
    }

    public void clearCompare() {
        compareBands = null;
        compareLabel = null;
        refreshDescription();
        invalidate();
    }

    private void refreshDescription() {
        if (bands != null && bands.length >= 2) {
            StringBuilder sb = new StringBuilder("最近一次听力记录图：左耳 ");
            for (int i = 0; i < HearingLog.BANDS; i++) {
                if (i > 0) sb.append("、");
                sb.append(HearingLog.FREQS[i]).append("赫兹 ").append(bands[0][i]).append("分贝");
            }
            sb.append("；右耳 ");
            for (int i = 0; i < HearingLog.BANDS; i++) {
                if (i > 0) sb.append("、");
                sb.append(HearingLog.FREQS[i]).append("赫兹 ").append(bands[1][i]).append("分贝");
            }
            if (compareLabel != null) sb.append("。叠加对比：").append(compareLabel);
            setContentDescription(sb.toString());
        } else {
            setContentDescription("暂无听力记录");
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int wantW = Ui.dp(getContext(), 320);
        int wantH = Ui.dp(getContext(), 220);
        setMeasuredDimension(resolveSize(wantW, widthMeasureSpec), resolveSize(wantH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float padL = 42f * density;
        float padR = 14f * density;
        float padT = 14f * density;
        float padB = 44f * density;
        float plotL = padL;
        float plotR = w - padR;
        float plotT = padT;
        float plotB = h - padB;
        if (plotR <= plotL || plotB <= plotT) return;

        // Y grid: 0 / 40 / 80 / 120 dB HL (inverted).
        axisText.setTextAlign(Paint.Align.RIGHT);
        Paint.FontMetrics fm = axisText.getFontMetrics();
        for (int db = 0; db <= 120; db += 40) {
            float y = plotT + (plotB - plotT) * db / 120f;
            canvas.drawLine(plotL, y, plotR, y, grid);
            float base = y - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(String.valueOf(db), plotL - 4f * density, base, axisText);
        }
        // X grid + frequency labels.
        axisText.setTextAlign(Paint.Align.CENTER);
        float[] x = new float[HearingLog.BANDS];
        for (int i = 0; i < HearingLog.BANDS; i++) {
            float frac = (float) (Math.log(HearingLog.FREQS[i] / 250.0) / Math.log(8000.0 / 250.0));
            x[i] = plotL + (plotR - plotL) * Math.max(0f, Math.min(1f, frac));
            canvas.drawLine(x[i], plotT, x[i], plotB, grid);
            String label = HearingLog.FREQS[i] >= 1000
                    ? (HearingLog.FREQS[i] / 1000) + "k" : String.valueOf(HearingLog.FREQS[i]);
            canvas.drawText(label, x[i], plotB + 18f * density, axisText);
        }
        // Legend (12sp): left/right.
        axisText.setTextAlign(Paint.Align.LEFT);
        float ly = plotB + 36f * density;
        canvas.drawCircle(plotL + 5f * density, ly - 4f * density, 4f * density, leftDot);
        canvas.drawText("左耳", plotL + 14f * density, ly, axisText);
        canvas.drawCircle(plotL + 62f * density, ly - 4f * density, 4f * density, rightDot);
        canvas.drawText("右耳", plotL + 71f * density, ly, axisText);
        if (compareLabel != null) {
            canvas.drawCircle(plotL + 119f * density, ly - 4f * density, 4f * density, compareDot);
            canvas.drawText("对比", plotL + 128f * density, ly, axisText);
        }

        if (bands == null || bands.length < 2) {
            axisText.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("暂无记录", (plotL + plotR) / 2f, (plotT + plotB) / 2f, axisText);
            return;
        }
        leftPath.reset();
        rightPath.reset();
        float[] ly2 = new float[HearingLog.BANDS];
        float[] ry = new float[HearingLog.BANDS];
        for (int i = 0; i < HearingLog.BANDS; i++) {
            float lv = Math.max(0, Math.min(120, bands[0] != null && i < bands[0].length ? bands[0][i] : 0));
            float rv = Math.max(0, Math.min(120, bands[1] != null && i < bands[1].length ? bands[1][i] : 0));
            ly2[i] = plotT + (plotB - plotT) * lv / 120f;
            ry[i] = plotT + (plotB - plotT) * rv / 120f;
            if (i == 0) {
                leftPath.moveTo(x[i], ly2[i]);
                rightPath.moveTo(x[i], ry[i]);
            } else {
                leftPath.lineTo(x[i], ly2[i]);
                rightPath.lineTo(x[i], ry[i]);
            }
        }
        // Ghost line for the overlaid record (left/right average), drawn behind the main lines.
        if (compareBands != null && compareBands.length >= 2) {
            comparePath.reset();
            float[] cy = new float[HearingLog.BANDS];
            for (int i = 0; i < HearingLog.BANDS; i++) {
                int band = compareBands[0] != null && i < compareBands[0].length ? compareBands[0][i]
                        : compareBands[1] != null && i < compareBands[1].length ? compareBands[1][i] : 0;
                cy[i] = plotT + (plotB - plotT) * Math.max(0f, Math.min(120f, band)) / 120f;
                if (i == 0) comparePath.moveTo(x[i], cy[i]); else comparePath.lineTo(x[i], cy[i]);
            }
            canvas.drawPath(comparePath, compareLine);
            for (int i = 0; i < HearingLog.BANDS; i++) {
                canvas.drawCircle(x[i], cy[i], 3.2f * density, compareDot);
            }
        }
        canvas.drawPath(rightPath, rightLine);
        canvas.drawPath(leftPath, leftLine);
        for (int i = 0; i < HearingLog.BANDS; i++) {
            canvas.drawCircle(x[i], ly2[i], 4f * density, leftDot);
            canvas.drawCircle(x[i], ry[i], 4f * density, rightDot);
        }
    }

    /** Neutral numeric summary helper used by the settings page (no judgement words). */
    public static String summary(int[][] bands) {
        if (bands == null || bands.length < 2) return "暂无记录";
        int l = 0, r = 0;
        for (int i = 0; i < HearingLog.BANDS; i++) {
            l += bands[0][i];
            r += bands[1][i];
        }
        return String.format(Locale.ROOT, "8 段平均值：左耳 %d dB HL · 右耳 %d dB HL",
                Math.round(l / 8f), Math.round(r / 8f));
    }
}
