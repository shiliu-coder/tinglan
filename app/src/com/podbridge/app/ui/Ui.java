package com.podbridge.app.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Apple-style view helpers shared by all pages (cards, rows, buttons, chips, sliders). */
public final class Ui {
    // Contrast-checked accents: light accents carry white text (≥6.2:1 on white and on
    // their own accentSoft), dark accents carry dark #111111 text (≥6.2:1).
    private static final int[] ACCENT_LIGHT = {
            0xFF005FBE, 0xFF006A6F, 0xFF7A2FB0, 0xFF9A4A00, 0xFFB81834, 0xFF1B6E2E,
    };
    private static final int[] ACCENT_DARK = {
            0xFF5AA9FF, 0xFF5FD3E3, 0xFFD08BF5, 0xFFFFB84D, 0xFFFF6B8A, 0xFF4CD964,
    };

    private Ui() {
    }

    public static boolean isNight(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Current theme accent color (follows the user's 主题色 choice and light/dark mode). */
    public static int accentColor(Context c) {
        PodRuntime rt = PodRuntime.peek();
        int idx = rt != null ? rt.accent() : 0;
        return accentColorForIndex(c, idx);
    }

    /**
     * Pure palette lookup for a saved accent index and the current night mode. Never
     * touches PodRuntime, so widgets and cold-process surfaces can resolve the accent
     * from shared prefs without waking the runtime.
     */
    public static int accentColorForIndex(Context c, int idx) {
        int[] palette = isNight(c) ? ACCENT_DARK : ACCENT_LIGHT;
        return palette[Math.max(0, Math.min(palette.length - 1, idx))];
    }

    public static int accentSoftColor(Context c) {
        int alpha = isNight(c) ? 0x29 : 0x1F;
        return (accentColor(c) & 0x00FFFFFF) | (alpha << 24);
    }

    public static int onAccentColor(Context c) {
        return isNight(c) ? 0xFF111111 : 0xFFFFFFFF;
    }

    public static RippleDrawable rippleCapsule(Context c, int bgColor, int rippleColor) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(bgColor);
        content.setCornerRadius(dp(c, Tokens.RADIUS_FULL));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(c, Tokens.RADIUS_FULL));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static Typeface font(int weight) {
        try {
            return Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false);
        } catch (Throwable t) {
            return weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        }
    }

    public static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    public static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(font(bold ? 600 : 400));
        return tv;
    }

    public static TextView largeTitle(Context c, CharSequence s) {
        TextView tv = text(c, s, 32, c.getColor(R.color.text), true);
        tv.setTypeface(font(700));
        tv.setPadding(dp(c, 4), dp(c, 2), 0, dp(c, 6));
        return tv;
    }

    public static TextView sectionHeader(Context c, String s) {
        TextView tv = text(c, s, 13, c.getColor(R.color.sub), false);
        tv.setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 6));
        return tv;
    }

    public static ImageView icon(Context c, int resId, int sizeDp, int tint) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(resId);
        iv.setColorFilter(tint);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    /** Adds a click listener that gives haptic feedback, a subtle press spring and runs [action]. */
    public static void clickable(View v, Runnable action) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(x -> {
            x.performHapticFeedback(Tokens.HAPTIC_CLICK);
            action.run();
        });
        v.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (!view.isEnabled() || !Motion.enabled(view.getContext())) break;
                    view.animate().cancel();
                    view.animate().scaleX(0.965f).scaleY(0.965f)
                            .setDuration(Motion.DUR_PRESS).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (view.getScaleX() == 1f && view.getScaleY() == 1f) break;
                    view.animate().cancel();
                    if (Motion.enabled(view.getContext())) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(Motion.DUR_RELEASE)
                                .setInterpolator(Motion.pressInterpolator()).start();
                    } else {
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    public static TextView button(Context c, String label, boolean primary) {
        TextView tv = text(c, label, 15, primary ? onAccentColor(c) : accentColor(c), true);
        tv.setBackground(rippleCapsule(c, primary ? accentColor(c) : accentSoftColor(c),
                c.getColor(primary ? R.color.rippleOnAccent : R.color.ripple)));
        Tokens.pad(tv, 16, 8, 16, 8);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(c, Tokens.HEIGHT_CONTROL));
        tv.setSingleLine(true);
        return tv;
    }

    /** Re-styles a button created by [button] (used when binding changes its label/role). */
    public static void styleButton(Context c, TextView btn, String label, boolean primary) {
        if (btn == null) return;
        btn.setText(label);
        btn.setBackground(rippleCapsule(c, primary ? accentColor(c) : accentSoftColor(c),
                c.getColor(primary ? R.color.rippleOnAccent : R.color.ripple)));
        btn.setTextColor(primary ? onAccentColor(c) : accentColor(c));
    }

    public static TextView chip(Context c, String label, boolean selected) {
        TextView tv = text(c, label, 13, selected ? onAccentColor(c) : c.getColor(R.color.text), selected);
        styleChip(tv, selected);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(c, Tokens.HEIGHT_CHIP));
        return tv;
    }

    /** Re-styles an existing chip (multi-select groups, preset selection, …). */
    public static void styleChip(TextView chip, boolean selected) {
        if (chip == null) return;
        Context c = chip.getContext();
        int bg = selected ? accentColor(c) : c.getColor(R.color.fill);
        int ripple = c.getColor(selected ? R.color.rippleOnAccent : R.color.ripple);
        chip.setBackground(rippleCapsule(c, bg, ripple));
        chip.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        chip.setTextColor(selected ? onAccentColor(c) : c.getColor(R.color.text));
        chip.setTypeface(font(selected ? 600 : 400));
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(c.getColor(R.color.line));
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.5f))));
        return v;
    }

    // ---- bind-able rows ----------------------------------------------------

    /** A settings row with retained references so it can be updated in place. */
    public static final class Row {
        public final LinearLayout view;
        public final TextView title;
        public final TextView sub;
        public final TextView button;

        Row(LinearLayout view, TextView title, TextView sub, TextView button) {
            this.view = view;
            this.title = title;
            this.sub = sub;
            this.button = button;
        }
    }

    public static Row itemRow(Context c, String title, String sub, String btnLabel, boolean primary, Runnable onClick) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 10), 0, dp(c, 10));
        r.setMinimumHeight(dp(c, Tokens.HEIGHT_ROW));
        LinearLayout left = column(c);
        TextView t = null;
        TextView s = null;
        if (title != null && !title.isEmpty()) {
            t = text(c, title, 15, c.getColor(R.color.text), false);
            left.addView(t);
        }
        if (sub != null && !sub.isEmpty()) {
            s = text(c, sub, 13, c.getColor(R.color.sub), false);
            s.setLineSpacing(0f, 1.15f);
            left.addView(s);
        }
        r.addView(left, weight());
        TextView b = null;
        if (btnLabel != null) {
            b = button(c, btnLabel, primary);
            if (onClick != null) clickable(b, onClick);
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginStart(dp(c, 10));
            r.addView(b, lp);
        }
        return new Row(r, t, s, b);
    }

    public static LinearLayout item(Context c, String title, String sub, String btnLabel, boolean primary, boolean enabled, Runnable onClick) {
        Row row = itemRow(c, title, sub, btnLabel, primary, onClick);
        if (row.button != null && !enabled) {
            row.button.setEnabled(false);
            row.button.setAlpha(0.4f);
        }
        if (enabled && onClick != null) {
            // To-C touch target: the whole row is tappable, not just the small capsule.
            clickable(row.view, onClick);
        } else {
            row.view.setEnabled(false);
        }
        return row.view;
    }

    public static LinearLayout kv(Context c, String label, String value) {
        // Width heuristic only covers a full-screen page using the standard
        // Page.addCard / Page.addCollapsibleCard chrome (16dp outer margin + 16dp card
        // padding per side ≈ 64dp). Split-screen, multi-window and freeform windows are
        // intentionally out of scope and may take the wrong branch.
        String lbl = label == null ? "" : label;
        String val = value == null ? "" : value;
        float avail = c.getResources().getDisplayMetrics().widthPixels - dp(c, 64);
        Paint measure = new Paint();
        measure.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f,
                c.getResources().getDisplayMetrics()));
        float needed = measure.measureText(lbl) + measure.measureText(val) + dp(c, 12);
        boolean stack = val.length() > 16 || needed > avail * 0.92f;
        LinearLayout r = stack ? column(c) : row(c);
        r.setPadding(0, dp(c, 10), 0, dp(c, 10));
        r.setMinimumHeight(dp(c, Tokens.HEIGHT_ROW));
        if (stack) {
            if (!lbl.isEmpty()) {
                TextView l = text(c, lbl, 13, c.getColor(R.color.sub), false);
                l.setLineSpacing(0f, 1.2f);
                r.addView(l, matchWrap());
            }
            TextView v = text(c, val, 15, c.getColor(R.color.text), false);
            v.setLineSpacing(0f, 1.2f);
            r.addView(v, matchWrap());
        } else {
            r.addView(text(c, lbl, 15, c.getColor(R.color.sub), false), weight());
            TextView v = text(c, val, 15, c.getColor(R.color.text), false);
            v.setGravity(Gravity.END);
            r.addView(v, wrap());
        }
        return r;
    }

    public static LinearLayout switchItem(Context c, String title, String sub, boolean checked, Consumer<Boolean> onChange) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 8), 0, dp(c, 8));
        r.setMinimumHeight(dp(c, Tokens.HEIGHT_ROW));
        LinearLayout left = column(c);
        left.addView(text(c, title, 15, c.getColor(R.color.text), false));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(c, sub, 13, c.getColor(R.color.sub), false);
            s.setLineSpacing(0f, 1.15f);
            left.addView(s);
        }
        r.addView(left, weight());
        AppleSwitch sw = new AppleSwitch(c);
        sw.setContentDescription(title);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChange.accept(isChecked));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(c, 12));
        r.addView(sw, lp);
        // Whole-row touch target; the switch keeps its own tap target.
        clickable(r, sw::toggle);
        return r;
    }

    // ---- bind-able slider ---------------------------------------------------

    public static final class Slider {
        public final LinearLayout view;
        public final AppleSlider bar;
        public final TextView value;

        Slider(LinearLayout view, AppleSlider bar, TextView value) {
            this.view = view;
            this.bar = bar;
            this.value = value;
        }

        /** True while the user is dragging the thumb. */
        public boolean isDragging() {
            return bar.isDragging();
        }

        /** Syncs the slider from state unless the user is currently dragging it. */
        public void bind(int v) {
            bar.bind(v);
            String text = String.valueOf(bar.getValue());
            if (!text.contentEquals(value.getText())) value.setText(text);
        }
    }

    public static Slider slider(Context c, String title, int min, int max, int value, IntConsumer onDone) {
        LinearLayout col = column(c);
        col.setPadding(0, dp(c, 8), 0, dp(c, 4));
        LinearLayout top = row(c);
        top.addView(text(c, title, 15, c.getColor(R.color.text), false), weight());
        final int clamped = Math.max(min, Math.min(max, value));
        TextView valueView = text(c, String.valueOf(clamped), 15, accentColor(c), true);
        top.addView(valueView);
        col.addView(top);
        AppleSlider bar = new AppleSlider(c, min, max, clamped);
        bar.setOnProgress(v -> {
            String text = String.valueOf(v);
            if (!text.contentEquals(valueView.getText())) valueView.setText(text);
        });
        bar.setOnDone(v -> {
            if (onDone != null) onDone.accept(v);
        });
        col.addView(bar, matchWrap());
        return new Slider(col, bar, valueView);
    }

    public static LinearLayout sliderItem(Context c, String title, int min, int max, int value, IntConsumer onDone) {
        return slider(c, title, min, max, value, onDone).view;
    }

    // ---- bind-able chip group ----------------------------------------------

    public static final class Choices {
        public final LinearLayout view;
        public final TextView[] chips;

        Choices(LinearLayout view, TextView[] chips) {
            this.view = view;
            this.chips = chips;
        }

        public void setSelected(int index) {
            for (int i = 0; i < chips.length; i++) {
                styleChip(chips[i], i == index);
            }
        }
    }

    public static Choices choices(Context c, String title, String[] labels, int selected, IntConsumer onPick) {
        LinearLayout col = column(c);
        col.setPadding(0, dp(c, 6), 0, dp(c, 6));
        if (title != null && !title.isEmpty()) {
            col.addView(text(c, title, 15, c.getColor(R.color.text), false));
        }
        TextView[] chips = new TextView[labels.length];
        LinearLayout current = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 3 == 0) {
                current = row(c);
                current.setPadding(0, dp(c, 5), 0, 0);
                col.addView(current);
            }
            final int index = i;
            TextView chip = chip(c, labels[i], i == selected);
            clickable(chip, () -> onPick.accept(index));
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginEnd(dp(c, 7));
            current.addView(chip, lp);
            chips[i] = chip;
        }
        return new Choices(col, chips);
    }

    /** A chip row whose visual selection is updated optimistically on tap. */
    public static Choices selectableChoices(Context c, String title, String[] labels, int selected, IntConsumer onPick) {
        final Choices[] holder = new Choices[1];
        Choices created = choices(c, title, labels, selected, index -> {
            holder[0].setSelected(index);
            onPick.accept(index);
        });
        holder[0] = created;
        return created;
    }

    public static LinearLayout choiceItem(Context c, String title, String[] labels, int selected, IntConsumer onPick) {
        return selectableChoices(c, title, labels, selected, onPick).view;
    }

    /** A pill-shaped label with a rounded background (used by the status badge). */
    public static void stylePill(TextView tv, int textColor, int bgColor) {
        Context c = tv.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(c, Tokens.RADIUS_FULL));
        tv.setBackground(bg);
        tv.setTextColor(textColor);
        tv.setPadding(dp(c, 11), dp(c, 5), dp(c, 11), dp(c, 5));
        tv.setTypeface(font(600));
    }
}
