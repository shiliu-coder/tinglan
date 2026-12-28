package com.podbridge.app;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Session;
import com.podbridge.app.ui.BatteryIconView;
import com.podbridge.app.ui.Ui;

/**
 * Self-drawn "Dynamic Island" overlay: a black capsule hugging the top center
 * of the screen while AirPods are connected. Compact shows battery levels; tap
 * to expand into a card with three batteries, ear state and noise-mode chips.
 */
final class IslandOverlay {
    private final Context app;
    private final PodRuntime rt;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IslandRoot root;
    private boolean attached;
    private boolean expanded;
    private View compactView, expandedView;
    private TextView compactText, expName, expMode, expEar;
    private final TextView[] expBat = new TextView[3];
    private final TextView[] expLabel = new TextView[3];
    private final BatteryIconView[] expIcon = new BatteryIconView[3];
    private final LinearLayout[] expCol = new LinearLayout[3];
    private final TextView[] modeChips = new TextView[4];
    private final Runnable collapseTask = () -> setExpanded(false);

    IslandOverlay(Context app, PodRuntime rt) {
        this.app = app;
        this.rt = rt;
        this.wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    void update() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::update);
            return;
        }
        boolean connected = rt.connection() == PodRuntime.Connection.CONNECTED;
        // The island is AirPods-specific (AACP batteries/modes); hide it in Xiaomi RCSP mode.
        boolean want = connected && rt.island() && !rt.appForeground() && Settings.canDrawOverlays(app) && !rt.xiaomiMode();
        if (!want) {
            hide();
            return;
        }
        if (!attached) show();
        bind(rt.state());
    }

    private void hide() {
        main.removeCallbacks(collapseTask);
        if (attached && root != null) {
            try {
                wm.removeView(root);
            } catch (Throwable ignored) {
            }
        }
        attached = false;
        expanded = false;
        root = null;
        compactView = expandedView = null;
    }

    private void show() {
        if (wm == null) return;
        root = new IslandRoot(this);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        LinearLayout holder = Ui.column(app);
        holder.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // compact capsule
        LinearLayout compact = Ui.row(app);
        compact.setGravity(Gravity.CENTER);
        GradientDrawable capsule = new GradientDrawable();
        capsule.setColor(0xFF000000);
        capsule.setCornerRadius(Ui.dp(app, 21));
        capsule.setStroke(Math.max(1, Ui.dp(app, 0.5f)), 0x26FFFFFF);
        compact.setBackground(capsule);
        compact.setPadding(Ui.dp(app, 12), Ui.dp(app, 8), Ui.dp(app, 14), Ui.dp(app, 8));
        compact.setElevation(Ui.dp(app, 8));
        compact.addView(Ui.icon(app, R.drawable.ic_tab_device, 16, 0xFFFFFFFF));
        compactText = Ui.text(app, "", 12.5f, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams ctlp = Ui.wrap();
        ctlp.setMarginStart(Ui.dp(app, 6));
        compact.addView(compactText, ctlp);
        compact.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            setExpanded(true);
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        holder.addView(compact, clp);
        compactView = compact;

        // expanded card
        LinearLayout exp = Ui.column(app);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xFF000000);
        card.setCornerRadius(Ui.dp(app, 28));
        card.setStroke(Math.max(1, Ui.dp(app, 0.5f)), 0x26FFFFFF);
        exp.setBackground(card);
        exp.setPadding(Ui.dp(app, 18), Ui.dp(app, 14), Ui.dp(app, 18), Ui.dp(app, 16));
        exp.setElevation(Ui.dp(app, 12));

        LinearLayout header = Ui.row(app);
        expName = Ui.text(app, "AirPods", 15, 0xFFFFFFFF, true);
        header.addView(expName, Ui.weight());
        expMode = Ui.text(app, "", 12, 0xFF64D2FF, true);
        LinearLayout.LayoutParams mlp = Ui.wrap();
        mlp.setMarginStart(Ui.dp(app, 8));
        header.addView(expMode, mlp);
        TextView collapse = Ui.text(app, "收起", 12, 0xFF98989F, false);
        LinearLayout.LayoutParams xlp = Ui.wrap();
        xlp.setMarginStart(Ui.dp(app, 12));
        collapse.setPadding(Ui.dp(app, 4), Ui.dp(app, 2), Ui.dp(app, 4), Ui.dp(app, 2));
        collapse.setOnClickListener(v -> setExpanded(false));
        header.addView(collapse, xlp);
        exp.addView(header);

        LinearLayout batRow = Ui.row(app);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Ui.dp(app, 10);
        exp.addView(batRow, brlp);
        for (int i = 0; i < 3; i++) {
            final LinearLayout col = Ui.column(app);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            expLabel[i] = Ui.text(app, i == 0 ? "左耳" : i == 1 ? "右耳" : "充电盒", 11, 0xFF98989F, false);
            col.addView(expLabel[i]);
            LinearLayout valRow = Ui.row(app);
            expBat[i] = Ui.text(app, "--", 22, 0xFFFFFFFF, true);
            valRow.addView(expBat[i]);
            expIcon[i] = new BatteryIconView(app, true);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(app, 24), Ui.dp(app, 12));
            ilp.setMarginStart(Ui.dp(app, 5));
            valRow.addView(expIcon[i], ilp);
            col.addView(valRow);
            batRow.addView(col);
            expCol[i] = col;
        }

        expEar = Ui.text(app, "", 12, 0xFF98989F, false);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Ui.dp(app, 8);
        exp.addView(expEar, elp);

        LinearLayout chips = Ui.row(app);
        LinearLayout.LayoutParams chlp = Ui.matchWrap();
        chlp.topMargin = Ui.dp(app, 12);
        exp.addView(chips, chlp);
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        for (int i = 0; i < modes.length; i++) {
            final Controls.ListeningMode m = modes[i];
            TextView chip = Ui.text(app, m.label, 12, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(Ui.dp(app, 34));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginStart(i == 0 ? 0 : Ui.dp(app, 6));
            chip.setOnClickListener(v -> {
                if (!v.isEnabled()) return;
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                rt.setListeningMode(m.value);
                bind(rt.state());
                scheduleCollapse();
            });
            chips.addView(chip, lp);
            modeChips[i] = chip;
        }

        LinearLayout media = Ui.row(app);
        media.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams medlp = Ui.matchWrap();
        medlp.topMargin = Ui.dp(app, 12);
        exp.addView(media, medlp);
        media.addView(mediaButton(R.drawable.ic_media_prev, () -> MediaKeys.previous(app)));
        media.addView(mediaButton(R.drawable.ic_media_playpause, () -> MediaKeys.playPause(app)));
        media.addView(mediaButton(R.drawable.ic_media_next, () -> MediaKeys.next(app)));

        int cardWidth = Math.min(Ui.dp(app, 304), app.getResources().getDisplayMetrics().widthPixels - Ui.dp(app, 32));
        LinearLayout.LayoutParams elp2 = new LinearLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        holder.addView(exp, elp2);
        expandedView = exp;
        exp.setVisibility(View.GONE);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = statusBarHeight(app) + Ui.dp(app, 2);
        try {
            wm.addView(root, lp);
            attached = true;
        } catch (Throwable e) {
            attached = false;
            root = null;
            compactView = expandedView = null;
            return;
        }
        compact.setAlpha(0f);
        compact.setScaleX(0.75f);
        compact.setScaleY(0.75f);
        compact.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start();
    }

    private ImageView mediaButton(int res, Runnable action) {
        ImageView iv = new ImageView(app);
        iv.setImageResource(res);
        iv.setColorFilter(0xFFFFFFFF);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Ui.dp(app, 9);
        iv.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2C2C2E);
        bg.setCornerRadius(Ui.dp(app, 19));
        iv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(app, 54), Ui.dp(app, 38));
        lp.setMarginStart(Ui.dp(app, 6));
        lp.setMarginEnd(Ui.dp(app, 6));
        iv.setLayoutParams(lp);
        iv.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            try {
                action.run();
                scheduleCollapse();
            } catch (Throwable ignored) {
            }
        });
        return iv;
    }

    private void bind(Session.State st) {
        if (!attached || compactView == null) return;
        int left = st.batteryLeft != null ? st.batteryLeft.level : -1;
        int right = st.batteryRight != null ? st.batteryRight.level : -1;
        int caseLevel = st.batteryCase != null ? st.batteryCase.level : -1;
        int single = st.batterySingle != null ? st.batterySingle.level : -1;
        boolean leftChg = st.batteryLeft != null && st.batteryLeft.status == 1;
        boolean rightChg = st.batteryRight != null && st.batteryRight.status == 1;
        boolean caseChg = st.batteryCase != null && st.batteryCase.status == 1;

        String compact;
        int minLevel = Integer.MAX_VALUE;
        if (single >= 0) {
            compact = single + "%";
            minLevel = single;
        } else if (left >= 0 || right >= 0) {
            compact = "L " + (left >= 0 ? left : "--") + "%  R " + (right >= 0 ? right : "--") + "%";
            if (left >= 0) minLevel = Math.min(minLevel, left);
            if (right >= 0) minLevel = Math.min(minLevel, right);
        } else {
            compact = st.name();
        }
        sync(compactText, compact);
        compactText.setTextColor(minLevel != Integer.MAX_VALUE && minLevel <= 20 ? 0xFFFF453A : 0xFFFFFFFF);

        sync(expName, st.name());
        Controls.ListeningMode lm = Controls.ListeningMode.fromByte(st.listeningMode());
        sync(expMode, lm == null ? "" : lm.label);

        if (single >= 0) {
            sync(expLabel[0], "电量");
            setBat(0, single, false);
            expCol[1].setVisibility(View.GONE);
            expCol[2].setVisibility(View.GONE);
        } else {
            sync(expLabel[0], "左耳");
            sync(expLabel[1], "右耳");
            sync(expLabel[2], "充电盒");
            expCol[1].setVisibility(View.VISIBLE);
            expCol[2].setVisibility(View.VISIBLE);
            setBat(0, left, leftChg);
            setBat(1, right, rightChg);
            setBat(2, caseLevel, caseChg);
        }
        String ear = st.hasEar ? ("入耳状态：" + earLabel(st.earSummary())) : "";
        sync(expEar, ear);
        expEar.setVisibility(ear.isEmpty() ? View.GONE : View.VISIBLE);

        int mask = st.listeningModeSet();
        int cur = st.listeningMode();
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        for (int i = 0; i < modes.length; i++) {
            boolean allowed = mask == 0 || (mask & (1 << i)) != 0;
            boolean sel = modes[i].value == cur;
            TextView chip = modeChips[i];
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? 0xFFFFFFFF : 0xFF2C2C2E);
            bg.setCornerRadius(Ui.dp(app, 17));
            chip.setBackground(bg);
            chip.setTextColor(sel ? 0xFF000000 : 0xFFFFFFFF);
            chip.setEnabled(allowed);
            chip.setAlpha(allowed ? 1f : 0.35f);
        }
    }

    private void setBat(int i, int level, boolean charging) {
        sync(expBat[i], level >= 0 ? level + "%" : "--");
        expIcon[i].set(level, charging);
    }

    private static String earLabel(String summary) {
        if ("bothIn".equals(summary)) return "双耳入耳";
        if ("oneIn".equals(summary)) return "单耳入耳";
        if ("noneIn".equals(summary)) return "未入耳";
        return "未知";
    }

    private static void sync(TextView tv, String text) {
        if (tv != null && !text.contentEquals(tv.getText())) tv.setText(text);
    }

    void setExpanded(boolean e) {
        if (!attached || compactView == null || expandedView == null) {
            expanded = false;
            return;
        }
        main.removeCallbacks(collapseTask);
        if (expanded == e) {
            if (e) scheduleCollapse();
            return;
        }
        expanded = e;
        if (e) {
            compactView.setVisibility(View.GONE);
            expandedView.setVisibility(View.VISIBLE);
            expandedView.setAlpha(0f);
            expandedView.setScaleX(0.9f);
            expandedView.setScaleY(0.9f);
            expandedView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
            scheduleCollapse();
        } else {
            expandedView.setVisibility(View.GONE);
            compactView.setVisibility(View.VISIBLE);
            compactView.setAlpha(0f);
            compactView.setScaleX(0.85f);
            compactView.setScaleY(0.85f);
            compactView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start();
        }
    }

    private void scheduleCollapse() {
        main.removeCallbacks(collapseTask);
        main.postDelayed(collapseTask, 6000);
    }

    private static int statusBarHeight(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : Ui.dp(c, 28);
    }

    private static final class IslandRoot extends FrameLayout {
        private final IslandOverlay owner;

        IslandRoot(IslandOverlay owner) {
            super(owner.app);
            this.owner = owner;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                owner.setExpanded(false);
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}
