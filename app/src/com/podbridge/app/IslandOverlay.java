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

import com.podbridge.app.core.BatteryStamp;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.ui.BatteryIconView;
import com.podbridge.app.ui.Motion;
import com.podbridge.app.ui.Tokens;
import com.podbridge.app.ui.Ui;

/**
 * Self-drawn "Dynamic Island" overlay: a black capsule hugging the top center
 * of the screen while an Apple-family earbud is connected. Compact shows battery
 * levels; tap to expand into a card with three batteries, ear state and noise-mode
 * chips. Hidden for third-party / Xiaomi / Beats / unknown families.
 */
final class IslandOverlay {
    /** Auto-collapse delay; reuses the allowed 6000ms motion bucket. */
    private static final long AUTO_COLLAPSE_MS = Motion.DUR_WAVE;
    private final Context app;
    private final PodRuntime rt;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IslandRoot root;
    private boolean attached;
    private boolean expanded;
    private View compactView, expandedView;
    private TextView compactText, expName, expMode, expEar, expUpdated;
    private LinearLayout chipsRow;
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
        CapabilityMatrix.Family fam = rt.family();
        boolean appleFamily = fam == CapabilityMatrix.Family.AIRPODS_PRO3
                || fam == CapabilityMatrix.Family.AIRPODS_OTHER;
        // Apple-family only: never show for third-party, Xiaomi, Beats or unknown devices.
        boolean want = connected && rt.island() && !rt.appForeground() && Settings.canDrawOverlays(app)
                && !rt.thirdPartyMode() && !rt.xiaomiMode() && appleFamily;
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
        capsule.setCornerRadius(Ui.dp(app, Tokens.RADIUS_FULL));
        capsule.setStroke(Math.max(1, Ui.dp(app, 0.5f)), 0x26FFFFFF);
        compact.setBackground(capsule);
        Tokens.pad(compact, Tokens.SPACE_12, Tokens.SPACE_8, Tokens.SPACE_12, Tokens.SPACE_8);
        compact.setMinimumHeight(Ui.dp(app, Tokens.HEIGHT_CONTROL));
        compact.setElevation(Ui.dp(app, 8));
        compact.setContentDescription("灵动岛，点按展开");
        compact.addView(Ui.icon(app, R.drawable.ic_tab_device, 16, 0xFFFFFFFF));
        compactText = Ui.text(app, "", Tokens.SP_13, 0xFFFFFFFF, true);
        compactText.setSingleLine(true);
        LinearLayout.LayoutParams ctlp = Ui.wrap();
        ctlp.setMarginStart(Tokens.space(app, Tokens.SPACE_8));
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
        card.setCornerRadius(Ui.dp(app, Tokens.RADIUS_LARGE));
        card.setStroke(Math.max(1, Ui.dp(app, 0.5f)), 0x26FFFFFF);
        exp.setBackground(card);
        Tokens.pad(exp, Tokens.SPACE_16, Tokens.SPACE_12, Tokens.SPACE_16, Tokens.SPACE_16);
        exp.setElevation(Ui.dp(app, 12));

        LinearLayout header = Ui.row(app);
        expName = Ui.text(app, "耳机", Tokens.SP_15, 0xFFFFFFFF, true);
        expName.setSingleLine(true);
        expName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(expName, Ui.weight());
        expMode = Ui.text(app, "", Tokens.SP_12, 0xFF64D2FF, true);
        LinearLayout.LayoutParams mlp = Ui.wrap();
        mlp.setMarginStart(Tokens.space(app, Tokens.SPACE_8));
        header.addView(expMode, mlp);
        TextView collapse = Ui.text(app, "收起", Tokens.SP_12, 0xFF98989F, false);
        LinearLayout.LayoutParams xlp = Ui.wrap();
        xlp.setMarginStart(Tokens.space(app, Tokens.SPACE_12));
        Tokens.pad(collapse, Tokens.SPACE_8, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_4);
        collapse.setMinHeight(Ui.dp(app, Tokens.HEIGHT_CONTROL));
        collapse.setGravity(Gravity.CENTER);
        collapse.setOnClickListener(v -> setExpanded(false));
        header.addView(collapse, xlp);
        exp.addView(header);

        LinearLayout batRow = Ui.row(app);
        LinearLayout.LayoutParams brlp = Ui.matchWrap();
        brlp.topMargin = Tokens.space(app, Tokens.SPACE_12);
        exp.addView(batRow, brlp);
        for (int i = 0; i < 3; i++) {
            final LinearLayout col = Ui.column(app);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            expLabel[i] = Ui.text(app, i == 0 ? "左耳" : i == 1 ? "右耳" : "充电盒", Tokens.SP_12, 0xFF98989F, false);
            col.addView(expLabel[i]);
            LinearLayout valRow = Ui.row(app);
            expBat[i] = Ui.text(app, "--", Tokens.SP_17, 0xFFFFFFFF, true);
            expBat[i].setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
            expBat[i].setIncludeFontPadding(false);
            valRow.addView(expBat[i]);
            expIcon[i] = new BatteryIconView(app, true);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(app, 24), Ui.dp(app, 12));
            ilp.setMarginStart(Tokens.space(app, Tokens.SPACE_4));
            valRow.addView(expIcon[i], ilp);
            col.addView(valRow);
            batRow.addView(col);
            expCol[i] = col;
        }

        expEar = Ui.text(app, "", Tokens.SP_12, 0xFF98989F, false);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.topMargin = Tokens.space(app, Tokens.SPACE_8);
        exp.addView(expEar, elp);

        LinearLayout chips = Ui.row(app);
        LinearLayout.LayoutParams chlp = Ui.matchWrap();
        chlp.topMargin = Tokens.space(app, Tokens.SPACE_12);
        exp.addView(chips, chlp);
        chipsRow = chips;
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        for (int i = 0; i < modes.length; i++) {
            final Controls.ListeningMode m = modes[i];
            TextView chip = Ui.text(app, m.label, Tokens.SP_12, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(Ui.dp(app, Tokens.HEIGHT_CONTROL));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginStart(i == 0 ? 0 : Tokens.space(app, Tokens.SPACE_8));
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
        medlp.topMargin = Tokens.space(app, Tokens.SPACE_12);
        exp.addView(media, medlp);
        media.addView(mediaButton(R.drawable.ic_media_prev, "上一首", () -> MediaKeys.previous(app)));
        media.addView(mediaButton(R.drawable.ic_media_playpause, "播放或暂停", () -> MediaKeys.playPause(app)));
        media.addView(mediaButton(R.drawable.ic_media_next, "下一首", () -> MediaKeys.next(app)));

        expUpdated = Ui.text(app, "", Tokens.SP_12, 0xFF98989F, false);
        LinearLayout.LayoutParams ulp = Ui.matchWrap();
        ulp.topMargin = Tokens.space(app, Tokens.SPACE_8);
        exp.addView(expUpdated, ulp);

        int cardWidth = Math.min(Ui.dp(app, 304), app.getResources().getDisplayMetrics().widthPixels
                - Tokens.space(app, Tokens.SPACE_16) * 2);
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
        lp.y = statusBarHeight(app) + Tokens.space(app, Tokens.SPACE_4);
        try {
            wm.addView(root, lp);
            attached = true;
        } catch (Throwable e) {
            attached = false;
            root = null;
            compactView = expandedView = null;
            return;
        }
        if (Motion.enabled(app)) {
            compact.setAlpha(0f);
            compact.setScaleX(0.75f);
            compact.setScaleY(0.75f);
            compact.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.DUR_SELECT).start();
        } else {
            compact.setAlpha(1f);
            compact.setScaleX(1f);
            compact.setScaleY(1f);
        }
    }

    private ImageView mediaButton(int res, String desc, Runnable action) {
        ImageView iv = new ImageView(app);
        iv.setImageResource(res);
        iv.setColorFilter(0xFFFFFFFF);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Tokens.space(app, Tokens.SPACE_12);
        iv.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2C2C2E);
        bg.setCornerRadius(Ui.dp(app, Tokens.RADIUS_CARD));
        iv.setBackground(bg);
        iv.setContentDescription(desc);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(app, Tokens.HEIGHT_CONTROL), Ui.dp(app, Tokens.HEIGHT_CONTROL));
        lp.setMarginStart(Tokens.space(app, Tokens.SPACE_8));
        lp.setMarginEnd(Tokens.space(app, Tokens.SPACE_8));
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
        CapabilityMatrix.Family fam = rt.family();
        boolean readout = CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY);
        boolean modeOk = CapabilityMatrix.modeAllowed(fam)
                && (st.supports(Models.CAP_LISTENING_MODE) || st.listeningMode() != 0);
        int left = readout && st.batteryLeft != null ? st.batteryLeft.level : -1;
        int right = readout && st.batteryRight != null ? st.batteryRight.level : -1;
        int caseLevel = readout && st.batteryCase != null ? st.batteryCase.level : -1;
        int single = readout && st.batterySingle != null ? st.batterySingle.level : -1;
        boolean leftChg = readout && st.batteryLeft != null && st.batteryLeft.status == 1;
        boolean rightChg = readout && st.batteryRight != null && st.batteryRight.status == 1;
        boolean caseChg = readout && st.batteryCase != null && st.batteryCase.status == 1;

        String name = st.name();
        if (name == null || name.isEmpty()) name = "耳机";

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
            compact = name;
        }
        sync(compactText, compact);
        compactText.setTextColor(minLevel != Integer.MAX_VALUE && minLevel <= 20 ? 0xFFFF453A : 0xFFFFFFFF);
        if (compactView != null) compactView.setContentDescription("灵动岛 · " + compact + "，点按展开");

        sync(expName, name);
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

        if (chipsRow != null) chipsRow.setVisibility(modeOk ? View.VISIBLE : View.GONE);
        int mask = st.listeningModeSet();
        int cur = st.listeningMode();
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        for (int i = 0; i < modes.length; i++) {
            boolean allowed = modeOk && (mask == 0 || (mask & (1 << i)) != 0);
            boolean sel = modes[i].value == cur;
            TextView chip = modeChips[i];
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? 0xFFFFFFFF : 0xFF2C2C2E);
            bg.setCornerRadius(Ui.dp(app, Tokens.RADIUS_CARD));
            chip.setBackground(bg);
            chip.setTextColor(sel ? 0xFF000000 : 0xFFFFFFFF);
            chip.setEnabled(allowed);
            chip.setAlpha(allowed ? 1f : 0.35f);
        }
        BatteryStamp stamp = rt.batteryStamp();
        sync(expUpdated, PodWidgets.updateTimeText(stamp == null ? 0L : stamp.at, System.currentTimeMillis()));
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
            if (Motion.enabled(app)) {
                expandedView.setAlpha(0f);
                expandedView.setScaleX(0.9f);
                expandedView.setScaleY(0.9f);
                expandedView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.DUR_RELEASE).start();
            } else {
                expandedView.setAlpha(1f);
                expandedView.setScaleX(1f);
                expandedView.setScaleY(1f);
            }
            scheduleCollapse();
        } else {
            expandedView.setVisibility(View.GONE);
            compactView.setVisibility(View.VISIBLE);
            if (Motion.enabled(app)) {
                compactView.setAlpha(0f);
                compactView.setScaleX(0.85f);
                compactView.setScaleY(0.85f);
                compactView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.DUR_QUICK).start();
            } else {
                compactView.setAlpha(1f);
                compactView.setScaleX(1f);
                compactView.setScaleY(1f);
            }
        }
    }

    private void scheduleCollapse() {
        main.removeCallbacks(collapseTask);
        main.postDelayed(collapseTask, AUTO_COLLAPSE_MS);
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
