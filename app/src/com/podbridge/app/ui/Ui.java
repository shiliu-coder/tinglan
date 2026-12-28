package com.podbridge.app.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.podbridge.app.R;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Small view-building helpers shared by the native pages. */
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

    public static TextView button(Context c, String label, boolean primary) {
        TextView tv = text(c, label, 13, c.getColor(primary ? R.color.onAccent : R.color.accent), true);
        tv.setBackgroundResource(primary ? R.drawable.shape_btn_primary : R.drawable.shape_btn_soft);
        tv.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setMinHeight(dp(c, 36));
        return tv;
    }

    public static TextView chip(Context c, String label, boolean selected) {
        TextView tv = text(c, label, 12, c.getColor(selected ? R.color.onAccent : R.color.text), selected);
        tv.setBackgroundResource(selected ? R.drawable.shape_chip_on : R.drawable.shape_chip);
        tv.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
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

    /**
     * A settings row: title + optional subtitle on the left, optional button on
     * the right. With a null button label the row is just text.
     */
    public static LinearLayout item(Context c, String title, String sub, String btnLabel, boolean primary, boolean enabled, Runnable onClick) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 8), 0, dp(c, 8));
        LinearLayout left = column(c);
        if (title != null && !title.isEmpty()) left.addView(text(c, title, 15, c.getColor(R.color.text), false));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(c, sub, 12, c.getColor(R.color.sub), false);
            s.setLineSpacing(0f, 1.15f);
            left.addView(s);
        }
        r.addView(left, weight());
        if (btnLabel != null) {
            TextView btn = button(c, btnLabel, primary);
            if (onClick != null) btn.setOnClickListener(v -> onClick.run());
            if (!enabled) {
                btn.setEnabled(false);
                btn.setAlpha(0.4f);
            }
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginStart(dp(c, 10));
            r.addView(btn, lp);
        }
        return r;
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

    /** Title + current value + slider; the callback fires once when the finger lifts. */
    public static LinearLayout sliderItem(Context c, String title, int min, int max, int value, IntConsumer onDone) {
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
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                valueView.setText(String.valueOf(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                onDone.accept(seekBar.getProgress());
            }
        });
        col.addView(bar, matchWrap());
        return col;
    }

    /** A titled set of chips; up to three per row, wrapping onto more rows. */
    public static LinearLayout choiceItem(Context c, String title, String[] labels, int selected, IntConsumer onPick) {
        LinearLayout col = column(c);
        col.setPadding(0, dp(c, 4), 0, dp(c, 6));
        if (title != null && !title.isEmpty()) {
            col.addView(text(c, title, 15, c.getColor(R.color.text), false));
        }
        LinearLayout current = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 3 == 0) {
                current = row(c);
                current.setPadding(0, dp(c, 4), 0, 0);
                col.addView(current);
            }
            final int index = i;
            TextView chip = chip(c, labels[i], i == selected);
            chip.setOnClickListener(v -> onPick.accept(index));
            LinearLayout.LayoutParams lp = wrap();
            lp.setMarginEnd(dp(c, 6));
            current.addView(chip, lp);
        }
        return col;
    }

    /** A pill-shaped label with a rounded background (used by the status badge). */
    public static void stylePill(TextView tv, int textColor, int bgColor, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(tv.getContext(), radiusDp));
        tv.setBackground(bg);
        tv.setTextColor(textColor);
        tv.setPadding(dp(tv.getContext(), 10), dp(tv.getContext(), 3), dp(tv.getContext(), 10), dp(tv.getContext(), 3));
    }
}
