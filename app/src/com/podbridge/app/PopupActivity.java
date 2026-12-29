package com.podbridge.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Controls;
import com.podbridge.app.ui.BatteryIconView;
import com.podbridge.app.ui.Motion;
import com.podbridge.app.ui.Tokens;
import com.podbridge.app.ui.Ui;

/**
 * Case-open popup: a dark glass card in the Dynamic-Island style.
 *
 * <p>Contract: the sender passes {@code family}, {@code connected}, {@code adAt}
 * (the moment the lid-open advert was received, independent from batteryAt) and
 * {@code adSource} ({@code ENC}/{@code PLAIN}). Release builds finish immediately when
 * required extras are missing; debug previews may omit them and fall back to inference
 * from the name/subtitle. The source line only reads adAt + adSource.</p>
 */
public final class PopupActivity extends Activity {
    private static final long STAY_MS = 5500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout wrapper;
    private int buildSeq;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildPopup();
        } catch (Throwable t) {
            PodApp.report(this, "popup", t);
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        try {
            // singleInstance: repeated lid opens arrive here while the card is visible.
            setIntent(intent);
            if (wrapper != null) {
                try {
                    wrapper.animate().cancel();
                } catch (Throwable ignored) {
                }
            }
            handler.removeCallbacksAndMessages(null);
            buildSeq++;
            buildPopup();
        } catch (Throwable t) {
            PodApp.report(this, "popup", t);
            finish();
        }
    }

    private void buildPopup() {
        Intent intent = getIntent();
        boolean debug = isDebuggable();
        String name = intent == null ? null : intent.getStringExtra("name");
        String subtitle = intent == null ? null : intent.getStringExtra("subtitle");

        boolean hasFamily = intent != null && intent.hasExtra("family");
        boolean hasConnected = intent != null && intent.hasExtra("connected");
        boolean hasAdAt = intent != null && intent.hasExtra("adAt");
        boolean hasSource = intent != null && intent.hasExtra("adSource");
        if (!debug && (!hasFamily || !hasConnected || !hasAdAt || !hasSource)) {
            finish();
            return;
        }
        CapabilityMatrix.Family family = null;
        if (hasFamily) {
            String raw = intent.getStringExtra("family");
            if (raw != null) {
                try {
                    family = CapabilityMatrix.Family.valueOf(raw.trim());
                } catch (Throwable ignored) {
                    family = null;
                }
            }
        }
        if (family == null) {
            if (!debug) {
                finish();
                return;
            }
            String guess = (name == null ? "" : name) + " " + (subtitle == null ? "" : subtitle);
            family = CapabilityMatrix.Family.infer(guess, "", "", false, false, false);
        }
        if (!debug && !CapabilityMatrix.popupAllowed(family)) {
            finish();
            return;
        }
        boolean connected = intent != null && intent.getBooleanExtra("connected", false);
        long adAt = intent == null ? 0L : intent.getLongExtra("adAt", 0L);
        String adSource = intent == null ? null : intent.getStringExtra("adSource");
        if (debug && intent != null) {
            if (intent.getBooleanExtra("debugAdUnknown", false)) {
                adAt = 0L;
            } else if (intent.hasExtra("debugAdAgeMin")) {
                int mins = intent.getIntExtra("debugAdAgeMin", 0);
                if (mins > 0) adAt = System.currentTimeMillis() - mins * 60_000L;
            }
        }
        boolean readout = CapabilityMatrix.readout(family, CapabilityMatrix.Capability.BATTERY);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        try {
            android.view.Window w = getWindow();
            w.setStatusBarColor(0x00000000);
            w.setNavigationBarColor(0x00000000);
            boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            android.view.WindowInsetsController wic = w.getInsetsController();
            if (wic != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                wic.setSystemBarsAppearance(night ? 0 : mask, mask);
            }
        } catch (Throwable ignored) {
        }

        LinearLayout card = Ui.column(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C1E); // opaque: avoid launcher/search-bar ghosting through the card
        bg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_LARGE));
        bg.setStroke(Math.max(1, Ui.dp(this, 0.5f)), 0x26FFFFFF);
        card.setBackground(bg);
        Tokens.pad(card, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16);
        card.setElevation(Ui.dp(this, 14));

        LinearLayout header = Ui.row(this);
        header.addView(Ui.icon(this, R.drawable.ic_tab_device, 24, 0xFFFFFFFF));
        LinearLayout titles = Ui.column(this);
        LinearLayout.LayoutParams tlp = Ui.weight();
        tlp.setMarginStart(Tokens.space(this, Tokens.SPACE_12));
        TextView nameView = Ui.text(this, name == null || name.isEmpty() ? "耳机" : name, Tokens.SP_17, 0xFFFFFFFF, true);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(nameView);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subView = Ui.text(this, subtitle, Tokens.SP_12, 0xFF98989F, false);
            subView.setSingleLine(true);
            subView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titles.addView(subView);
        }
        header.addView(titles, tlp);

        LinearLayout statusBox = Ui.row(this);
        TextView state = Ui.text(this, connected ? "已连接" : "已开盖 · 附近", Tokens.SP_12,
                connected ? 0xFF30D158 : 0xFFFFB84D, true);
        statusBox.addView(state);
        String badgeText = PodRuntime.statusTag(family, CapabilityMatrix.Capability.POPUP);
        if (!badgeText.isEmpty()) {
            TextView badge = Ui.text(this, badgeText, Tokens.SP_12, 0xFFFFB84D, true);
            Ui.stylePill(badge, 0xFFFFB84D, 0x33FFB84D);
            Tokens.pad(badge, Tokens.SPACE_8, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_4);
            badge.setMinHeight(Ui.dp(this, 24));
            badge.setGravity(Gravity.CENTER);
            badge.setContentDescription("能力状态：" + badgeText);
            LinearLayout.LayoutParams blp = Ui.wrap();
            blp.setMarginStart(Tokens.space(this, Tokens.SPACE_8));
            statusBox.addView(badge, blp);
        }
        header.addView(statusBox);
        card.addView(header);
        String badgeDesc = badgeText.isEmpty() ? "" : " · " + badgeText;

        int left = readout ? intExtra(intent, "left", -1) : -1;
        int right = readout ? intExtra(intent, "right", -1) : -1;
        int caseLevel = readout ? intExtra(intent, "case", -1) : -1;
        boolean leftChg = readout && boolExtra(intent, "leftCharging", false);
        boolean rightChg = readout && boolExtra(intent, "rightCharging", false);
        boolean caseChg = readout && boolExtra(intent, "caseCharging", false);

        LinearLayout row = Ui.row(this);
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Tokens.space(this, Tokens.SPACE_16);
        card.addView(row, rlp);
        row.addView(batteryCol("左耳", left, leftChg));
        row.addView(batteryCol("右耳", right, rightChg));
        row.addView(batteryCol("充电盒", caseLevel, caseChg));

        String sourceLine = sourceText(adAt, adSource, System.currentTimeMillis());
        TextView hintView = Ui.text(this, sourceLine, Tokens.SP_12, 0xFF8E8E93, false);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        card.addView(hintView, hlp);

        PodRuntime activeRt = PodRuntime.peek();
        if (connected && activeRt != null && activeRt.connection() == PodRuntime.Connection.CONNECTED
                && CapabilityMatrix.modeAllowed(family)
                && CapabilityMatrix.display(family, CapabilityMatrix.Capability.NOISE,
                activeRt.modeControllable())) {
            addModeBar(card, family, activeRt);
        }

        String desc = (name == null || name.isEmpty() ? "耳机" : name)
                + " · " + (connected ? "已连接" : "已开盖 · 附近")
                + badgeDesc + " · " + sourceLine;
        card.setContentDescription(desc);

        card.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra("route", "home")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        });

        wrapper = Ui.column(this);
        wrapper.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        Tokens.pad(wrapper, Tokens.SPACE_12, Tokens.SPACE_16, Tokens.SPACE_12, Tokens.SPACE_0);
        wrapper.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        FrameLayout root = new FrameLayout(this);
        root.addView(wrapper, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        setContentView(root);
        try {
            boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            int flags = night ? 0
                    : (android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            getWindow().getDecorView().setSystemUiVisibility(flags);
        } catch (Throwable ignored) {
        }

        final int seq = ++buildSeq;
        boolean animate = Motion.enabled(this);
        if (animate) {
            // slide-down entrance: 220ms + 12dp (reduced motion shows the card directly)
            wrapper.setAlpha(0f);
            wrapper.setTranslationY(-Tokens.space(this, Tokens.SPACE_12));
            wrapper.animate().alpha(1f).translationY(0f).setDuration(Motion.DUR_TAB)
                    .setInterpolator(Motion.interpolator()).start();
        } else {
            wrapper.setAlpha(1f);
            wrapper.setTranslationY(0f);
        }
        handler.postDelayed(() -> {
            if (seq == buildSeq) dismissAnimated(seq);
        }, STAY_MS);
    }

    private void dismissAnimated(int seq) {
        try {
            if (isFinishing() || wrapper == null) return;
            if (!Motion.enabled(this)) {
                if (seq == buildSeq) finish();
                return;
            }
            wrapper.animate().alpha(0f).translationY(-Tokens.space(this, Tokens.SPACE_12))
                    .setDuration(Motion.DUR_QUICK)
                    .withEndAction(() -> {
                        if (seq == buildSeq) finish();
                    }).start();
        } catch (Throwable t) {
            if (seq == buildSeq) finish();
        }
    }

    private void addModeBar(LinearLayout card, CapabilityMatrix.Family family, PodRuntime rt) {
        LinearLayout bar = Ui.column(this);
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Tokens.space(this, Tokens.SPACE_12);
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "降噪模式", Tokens.SP_12, 0xFF98989F, true), Ui.weight());
        String tag = PodRuntime.statusTag(family, CapabilityMatrix.Capability.NOISE);
        if (!tag.isEmpty()) {
            TextView badge = Ui.text(this, tag, Tokens.SP_12, 0xFFFFB84D, true);
            Ui.stylePill(badge, 0xFFFFB84D, 0x33FFB84D);
            Tokens.pad(badge, Tokens.SPACE_8, Tokens.SPACE_4, Tokens.SPACE_8, Tokens.SPACE_4);
            badge.setMinHeight(Ui.dp(this, 24));
            badge.setGravity(Gravity.CENTER);
            badge.setContentDescription("能力状态：" + tag);
            head.addView(badge);
        }
        bar.addView(head);
        Controls.ListeningMode[] modes = Controls.ListeningMode.values();
        final LinearLayout[] row = new LinearLayout[1];
        row[0] = Ui.row(this);
        final int[] selected = {rt.state().listeningMode()};
        for (Controls.ListeningMode m : modes) {
            final Controls.ListeningMode mode = m;
            TextView chip = Ui.text(this, m.label, Tokens.SP_12, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(Ui.dp(this, Tokens.HEIGHT_CONTROL));
            chip.setSingleLine(true);
            chip.setContentDescription("切换降噪模式：" + m.label);
            final TextView chipRef = chip;
            chip.setTag(mode.value);
            Ui.clickable(chip, () -> {
                try {
                    rt.setListeningMode(mode.value);
                    selected[0] = mode.value;
                    for (int i = 0; i < row[0].getChildCount(); i++) {
                        View v = row[0].getChildAt(i);
                        Object tv = v.getTag();
                        boolean sel = tv instanceof Integer && ((Integer) tv) == selected[0];
                        styleModeChip(v, sel);
                    }
                } catch (Throwable ignored) {
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (row[0].getChildCount() > 0) clp.setMarginStart(Tokens.space(this, Tokens.SPACE_8));
            row[0].addView(chip, clp);
            styleModeChip(chip, mode.value == selected[0]);
        }
        bar.addView(row[0], topGap(Tokens.space(this, Tokens.SPACE_8)));
        card.addView(bar, blp);
    }

    private void styleModeChip(View v, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? 0xFF0A84FF : 0x22FFFFFF);
        bg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_FULL));
        v.setBackground(bg);
        if (v instanceof TextView) ((TextView) v).setTextColor(selected ? 0xFFFFFFFF : 0xFFD1D1D6);
    }

    private LinearLayout.LayoutParams topGap(int px) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = px;
        return lp;
    }

    private static String sourceText(long adAt, String adSource, long now) {
        if (adAt <= 0L) return "更新时间未知";
        String prefix = "ENC".equalsIgnoreCase(adSource) ? "来自加密开盖广播 · " : "来自开盖广播 · ";
        long age = Math.max(0L, now - adAt);
        long mins = age / 60_000L;
        if (mins <= 0L) return prefix + "刚刚更新";
        return prefix + "已 " + mins + " 分钟未更新";
    }

    private static int intExtra(Intent intent, String key, int def) {
        if (intent == null) return def;
        try {
            return intent.getIntExtra(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean boolExtra(Intent intent, String key, boolean def) {
        if (intent == null) return def;
        try {
            return intent.getBooleanExtra(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private boolean isDebuggable() {
        try {
            return (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            PodRuntime rt = PodRuntime.peek();
            if (rt != null) rt.setAppForeground(true);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onPause() {
        try {
            PodRuntime rt = PodRuntime.peek();
            if (rt != null) rt.setAppForeground(false);
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        buildSeq++;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /**
     * Reading unit S: label 12sp -> value 17sp/600 -> 3dp threshold bar -> status.
     * Unknown levels render "--" with an empty bar and never fabricate a number.
     */
    private LinearLayout batteryCol(String title, int level, boolean charging) {
        LinearLayout col = Ui.column(this);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(this, title, Tokens.SP_12, 0xFF98989F, false));
        LinearLayout valueRow = Ui.row(this);
        TextView val = Ui.text(this, level >= 0 ? level + "%" : "--", Tokens.SP_17, 0xFFFFFFFF, true);
        val.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
        val.setIncludeFontPadding(false);
        valueRow.addView(val);
        BatteryIconView icon = new BatteryIconView(this, true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 12));
        ilp.setMarginStart(Tokens.space(this, Tokens.SPACE_4));
        valueRow.addView(icon, ilp);
        icon.set(level, charging);
        LinearLayout.LayoutParams vlp = Ui.matchWrap();
        vlp.topMargin = Tokens.space(this, Tokens.SPACE_4);
        col.addView(valueRow, vlp);

        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(0x33FFFFFF);
        trackBg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_FULL));
        track.setBackground(trackBg);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 3));
        tlp.topMargin = Tokens.space(this, Tokens.SPACE_8);
        col.addView(track, tlp);
        if (level >= 0) {
            int pct = Math.max(0, Math.min(100, level));
            int fillColor = pct >= 40 ? 0xFF30D158 : pct >= 21 ? 0xFFFFB84D : 0xFFFF453A;
            View fill = new View(this);
            GradientDrawable fillBg = new GradientDrawable();
            fillBg.setColor(fillColor);
            fillBg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_FULL));
            fill.setBackground(fillBg);
            float frac = pct / 100f;
            track.addView(fill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, frac));
            if (frac < 1f) {
                track.addView(new View(this), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f - frac));
            }
        } else {
            track.addView(new View(this), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        if (charging) {
            TextView chargingView = Ui.text(this, "充电中", Tokens.SP_12, 0xFF30D158, true);
            LinearLayout.LayoutParams clp = Ui.matchWrap();
            clp.topMargin = Tokens.space(this, Tokens.SPACE_4);
            col.addView(chargingView, clp);
        }
        return col;
    }
}
