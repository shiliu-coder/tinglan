package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.R;
import com.podbridge.app.core.CapabilityMatrix;

/**
 * 6-state capability badge (真机验证 / 模拟器验证 / 待验证 / 未知 / 不支持 / 只读).
 *
 * <p>Single reusable component for the home capability line, capability panel and
 * control-page section headers. Icon shape, colour and label all come from
 * {@link CapabilityMatrix.Status}: 24dp high, full pill radius, 12dp vector-drawn icon
 * plus a 12sp/600 label. The state is communicated by icon + text, never colour alone,
 * and exposed through {@code contentDescription}.</p>
 */
public final class StatusBadge extends LinearLayout {
    private static final int HEIGHT_DP = 24;
    private static final int ICON_DP = 12;

    private StatusBadge(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(Ui.dp(c, HEIGHT_DP));
        int pad = Tokens.space(c, Tokens.SPACE_8);
        setPadding(pad, 0, pad, 0);
    }

    /** Direct construction: {@code new StatusBadge(ctx, CapabilityMatrix.Status.PENDING)}. */
    public StatusBadge(Context c, CapabilityMatrix.Status status) {
        this(c);
        bind(c, status);
    }

    private void bind(Context c, CapabilityMatrix.Status status) {
        if (status == null) status = CapabilityMatrix.Status.UNKNOWN;
        int fg = fgColor(c, status);
        int bg = bgColor(c, status);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(bg);
        pill.setCornerRadius(Ui.dp(c, Tokens.RADIUS_FULL));
        setBackground(pill);

        IconView icon = new IconView(c, status, fg);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, ICON_DP), Ui.dp(c, ICON_DP));
        addView(icon, ilp);

        TextView label = Ui.text(c, status.label, Tokens.SP_12, fg, true);
        label.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(Tokens.space(c, Tokens.SPACE_4));
        addView(label, tlp);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("能力状态：" + status.label);
    }

    /** Badge for a matrix status. */
    public static StatusBadge of(Context c, CapabilityMatrix.Status status) {
        return new StatusBadge(c, status);
    }

    /** Badge for a family/capability cell (reads the status straight from the matrix). */
    public static StatusBadge of(Context c, CapabilityMatrix.Family family, CapabilityMatrix.Capability cap) {
        return new StatusBadge(c, CapabilityMatrix.cell(family, cap).status);
    }

    /** Alias for callers that prefer the "forCapability" wording. */
    public static StatusBadge forCapability(Context c, CapabilityMatrix.Family family,
                                            CapabilityMatrix.Capability cap) {
        return of(c, family, cap);
    }

    /** Badge for an already-resolved matrix cell. */
    public static StatusBadge of(Context c, CapabilityMatrix.Cell cell) {
        return new StatusBadge(c, cell == null ? CapabilityMatrix.Status.UNKNOWN : cell.status);
    }

    /** Alias kept for callers that prefer a generic View return type. */
    public static View create(Context c, CapabilityMatrix.Status status) {
        return of(c, status);
    }

    /** Alias kept for callers that prefer a generic View return type. */
    public static View create(Context c, CapabilityMatrix.Family family, CapabilityMatrix.Capability cap) {
        return of(c, family, cap);
    }

    /** Alias kept for callers that prefer a generic View return type. */
    public static View create(Context c, CapabilityMatrix.Cell cell) {
        return of(c, cell);
    }

    /** Single source of badge wording (also read by TalkBack). */
    public static String label(CapabilityMatrix.Status status) {
        return status == null ? CapabilityMatrix.Status.UNKNOWN.label : status.label;
    }

    /** Foreground/icon colour for a status (paired with {@link #bgColor}). */
    public static int fgColor(Context c, CapabilityMatrix.Status status) {
        if (status == null) status = CapabilityMatrix.Status.UNKNOWN;
        switch (status) {
            case VERIFIED:
                return c.getColor(R.color.green);
            case SIMULATOR:
                return Ui.accentColor(c);
            case PENDING:
                return c.getColor(R.color.warn);
            case UNSUPPORTED:
                return c.getColor(R.color.text3);
            case READ_ONLY:
                return c.getColor(R.color.sub);
            case UNKNOWN:
            default:
                return c.getColor(R.color.sub);
        }
    }

    /** Soft background colour for a status. */
    public static int bgColor(Context c, CapabilityMatrix.Status status) {
        if (status == null) status = CapabilityMatrix.Status.UNKNOWN;
        switch (status) {
            case VERIFIED:
                return c.getColor(R.color.greenSoft);
            case SIMULATOR:
                return Ui.accentSoftColor(c);
            case PENDING:
                return c.getColor(R.color.warnSoft);
            case UNSUPPORTED:
            case READ_ONLY:
            case UNKNOWN:
            default:
                return c.getColor(R.color.fill);
        }
    }

    /**
     * 12dp vector icon drawn in code so the badge needs no extra drawable resources:
     * ✓ (verified) / double ring (simulator) / ! (pending) / ? (unknown) /
     * ⊘ (unsupported) / document (read-only).
     */
    private static final class IconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final CapabilityMatrix.Status status;
        private final float stroke;

        IconView(Context c, CapabilityMatrix.Status status, int color) {
            super(c);
            this.status = status;
            this.stroke = Math.max(Ui.dp(c, 1.2f), getResources().getDisplayMetrics().density * 1.5f);
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            switch (status) {
                case VERIFIED: {
                    path.reset();
                    path.moveTo(w * 0.18f, h * 0.54f);
                    path.lineTo(w * 0.42f, h * 0.76f);
                    path.lineTo(w * 0.84f, h * 0.26f);
                    canvas.drawPath(path, paint);
                    break;
                }
                case SIMULATOR: {
                    canvas.drawCircle(cx, cy, w * 0.40f, paint);
                    canvas.drawCircle(cx, cy, w * 0.20f, paint);
                    break;
                }
                case PENDING: {
                    canvas.drawLine(cx, h * 0.16f, cx, h * 0.58f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, h * 0.84f, Math.max(stroke * 0.65f, w * 0.08f), paint);
                    break;
                }
                case UNSUPPORTED: {
                    canvas.drawCircle(cx, cy, w * 0.40f, paint);
                    canvas.drawLine(w * 0.22f, h * 0.78f, w * 0.78f, h * 0.22f, paint);
                    break;
                }
                case READ_ONLY: {
                    rect.set(w * 0.24f, h * 0.12f, w * 0.76f, h * 0.88f);
                    canvas.drawRoundRect(rect, w * 0.10f, w * 0.10f, paint);
                    canvas.drawLine(w * 0.36f, h * 0.40f, w * 0.64f, h * 0.40f, paint);
                    canvas.drawLine(w * 0.36f, h * 0.60f, w * 0.64f, h * 0.60f, paint);
                    break;
                }
                case UNKNOWN:
                default: {
                    rect.set(w * 0.22f, h * 0.10f, w * 0.78f, h * 0.64f);
                    canvas.drawArc(rect, 190f, 200f, false, paint);
                    canvas.drawLine(w * 0.50f, h * 0.66f, w * 0.50f, h * 0.68f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, h * 0.84f, Math.max(stroke * 0.65f, w * 0.08f), paint);
                    break;
                }
            }
        }
    }
}
