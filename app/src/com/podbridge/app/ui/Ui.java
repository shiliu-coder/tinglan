package com.podbridge.app.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.podbridge.app.R;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** View-building helpers shared by the pages (cards, rows, buttons, chips, sliders). */
public final class Ui {
    private Ui() {
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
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
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    /** Adds a click listener that gives haptic feedback and runs [action]. */
    public static void clickable(View v, Runnable action) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(x -> {
            x.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            action.run();
        });
    }

    public static TextView button(Context c, String label, boolean primary) {
        TextView tv = text(c, label, 13, c.getColor(primary ? R.color.onAccent : R.color.accent), true);
        tv.setBackgroundResource(primary ? R.drawable.ripple_btn_primary : R.drawable.ripple_btn_soft);
        tv.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(c, 36));
        return tv;
    }

    /** Re-styles a button created by [button] (used when binding changes its label/role). */
    public static void styleButton(Context c, TextView btn, String label, boolean primary) {
        btn.setText(label);
        btn.setBackgroundResource(primary ? R.drawable.ripple_btn_primary : R.drawable.ripple_btn_soft);
        btn.setTextColor(c.getColor(primary ? R.color.onAccent : R.color.accent));
    }

    public static TextView chip(Context c, String label, boolean selected) {
        TextView tv = text(c, label, 12, c.getColor(selected ? R.color.onAccent : R.color.text), selected);
        tv.setBackgroundResource(selected ? R.drawable.ripple_chip_on : R.drawable.ripple_chip);
        tv.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(c.getColor(R.color.line));
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    public static View card(Context c, String title, View content) {
        LinearLayout card = column(c);
        card.setBackgroundResource(R.drawable.shape_card);
        card.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 12));
        if (title != null && !title.isEmpty()) {
            TextView t = text(c, title, 12, c.getColor(R.color.accent), true);
            t.setPadding(0, dp(c, 2), 0, dp(c, 4));
            card.addView(t);
        }
        card.addView(content, matchWrap());
        return card;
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
        r.setPadding(0, dp(c, 8), 0, dp(c, 8));
        LinearLayout left = column(c);
        TextView t = null;
        TextView s = null;
        if (title != null && !title.isEmpty()) {
            t = text(c, title, 15, c.getColor(R.color.text), false);
            left.addView(t);
        }
        if (sub != null && !sub.isEmpty()) {
            s = text(c, sub, 12, c.getColor(R.color.sub), false);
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
        return row.view;
    }

    public static LinearLayout kv(Context c, String label, String value) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 8), 0, dp(c, 8));
        r.addView(text(c, label, 13, c.getColor(R.color.sub), false), weight());
        TextView v = text(c, value, 13, c.getColor(R.color.text), false);
        v.setGravity(Gravity.END);
        r.addView(v, wrap());
        return r;
    }

    public static LinearLayout switchItem(Context c, String title, String sub, boolean checked, Consumer<Boolean> onChange) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 6), 0, dp(c, 6));
        LinearLayout left = column(c);
        left.addView(text(c, title, 15, c.getColor(R.color.text), false));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(c, sub, 12, c.getColor(R.color.sub), false);
            s.setLineSpacing(0f, 1.15f);
            left.addView(s);
        }
        r.addView(left, weight());
        Switch sw = new Switch(c);
        sw.setText("");
        sw.setChecked(checked);
        sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{c.getColor(R.color.accent), c.getColor(R.color.sub)}));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{c.getColor(R.color.accentSoft), c.getColor(R.color.line)}));
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChange.accept(isChecked));
        LinearLayout.LayoutParams lp = wrap();
        lp.setMarginStart(dp(c, 10));
        r.addView(sw, lp);
        return r;
    }

    // ---- bind-able slider ---------------------------------------------------

    public static final class Slider {
        public final LinearLayout view;
        public final SeekBar bar;
        public final TextView value;
        public boolean dragging;

        Slider(LinearLayout view, SeekBar bar, TextView value) {
            this.view = view;
            this.bar = bar;
            this.value = value;
        }

        /** Syncs the slider from state unless the user is currently dragging it. */
        public void bind(int v) {
            if (dragging) return;
            int clamped = Math.max(bar.getMin(), Math.min(bar.getMax(), v));
            if (bar.getProgress() != clamped) bar.setProgress(clamped);
            String text = String.valueOf(bar.getProgress());
            if (!text.equals(value.getText().toString())) value.setText(text);
        }
    }

    public static Slider slider(Context c, String title, int min, int max, int value, IntConsumer onDone) {
        LinearLayout col = column(c);
        col.setPadding(0, dp(c, 6), 0, dp(c, 6));
        LinearLayout top = row(c);
        top.addView(text(c, title, 15, c.getColor(R.color.text), false), weight());
        final int clamped = Math.max(min, Math.min(max, value));
        TextView valueView = text(c, String.valueOf(clamped), 13, c.getColor(R.color.accent), true);
        top.addView(valueView);
        col.addView(top);
        SeekBar bar = new SeekBar(c);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(clamped);
        bar.setProgressTintList(ColorStateList.valueOf(c.getColor(R.color.accent)));
        bar.setThumbTintList(ColorStateList.valueOf(c.getColor(R.color.accent)));
        Slider holder = new Slider(col, bar, valueView);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                valueView.setText(String.valueOf(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                holder.dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                holder.dragging = false;
                onDone.accept(seekBar.getProgress());
            }
        });
        col.addView(bar, matchWrap());
        return holder;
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
                boolean selected = i == index;
                chips[i].setBackgroundResource(selected ? R.drawable.ripple_chip_on : R.drawable.ripple_chip);
                chips[i].setTextColor(chips[i].getContext().getColor(selected ? R.color.onAccent : R.color.text));
                chips[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    public static Choices choices(Context c, String title, String[] labels, int selected, IntConsumer onPick) {
        LinearLayout col = column(c);
        col.setPadding(0, dp(c, 4), 0, dp(c, 6));
        if (title != null && !title.isEmpty()) {
            col.addView(text(c, title, 15, c.getColor(R.color.text), false));
        }
        TextView[] chips = new TextView[labels.length];
        LinearLayout current = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 3 == 0) {
                current = row(c);
                current.setPadding(0, dp(c, 4), 0, 0);
                col.addView(current);
            }
            final int index = i;
            TextView chip = chip(c, labels[i], i == selected);
            clickable(chip, () -> onPick.accept(index));
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginEnd(dp(c, 6));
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
        bg.setCornerRadius(dp(c, 12));
        tv.setBackground(bg);
        tv.setTextColor(textColor);
        tv.setPadding(dp(c, 10), dp(c, 3), dp(c, 10), dp(c, 3));
    }
}
