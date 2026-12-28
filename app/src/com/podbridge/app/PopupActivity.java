package com.podbridge.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.ui.BatteryIconView;
import com.podbridge.app.ui.Ui;

/**
 * Case-open popup: a dark glass card in the Dynamic-Island style showing the
 * device name, model and three battery gauges decoded from the proximity ad.
 */
public final class PopupActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout wrapper;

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

    private void buildPopup() {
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

        Intent intent = getIntent();
        String name = intent.getStringExtra("name");
        String subtitle = intent.getStringExtra("subtitle");

        LinearLayout card = Ui.column(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C1E); // opaque: avoid launcher/search-bar ghosting through the card
        bg.setCornerRadius(Ui.dp(this, 28));
        bg.setStroke(Ui.dp(this, 1), 0x26FFFFFF);
        card.setBackground(bg);
        card.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
        card.setElevation(Ui.dp(this, 14));

        LinearLayout header = Ui.row(this);
        header.addView(Ui.icon(this, R.drawable.ic_tab_device, 22, 0xFFFFFFFF));
        LinearLayout titles = Ui.column(this);
        LinearLayout.LayoutParams tlp = Ui.weight();
        tlp.setMarginStart(Ui.dp(this, 10));
        TextView nameView = Ui.text(this, name == null ? "AirPods" : name, 19, 0xFFFFFFFF, true);
        titles.addView(nameView);
        if (subtitle != null && !subtitle.isEmpty()) {
            titles.addView(Ui.text(this, subtitle, 12, 0xFF98989F, false));
        }
        header.addView(titles, tlp);
        TextView state = Ui.text(this, "已连接", 12, 0xFF30D158, true);
        header.addView(state);
        card.addView(header);

        LinearLayout row = Ui.row(this);
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Ui.dp(this, 16);
        card.addView(row, rlp);
        row.addView(batteryCol("左耳", intent.getIntExtra("left", -1), intent.getBooleanExtra("leftCharging", false)));
        row.addView(batteryCol("右耳", intent.getIntExtra("right", -1), intent.getBooleanExtra("rightCharging", false)));
        row.addView(batteryCol("充电盒", intent.getIntExtra("case", -1), intent.getBooleanExtra("caseCharging", false)));

        String hint = intent.getBooleanExtra("precise", false) ? "电量来自加密广播（精度 1%）" : "电量来自广播概略值（约 10% 精度）";
        TextView hintView = Ui.text(this, hint, 11, 0xFF8E8E93, false);
        LinearLayout.LayoutParams hlp = Ui.matchWrap();
        hlp.topMargin = Ui.dp(this, 12);
        card.addView(hintView, hlp);

        card.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });

        wrapper = Ui.column(this);
        wrapper.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wrapper.setPadding(Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 14), 0);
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

        // slide-down entrance
        wrapper.setAlpha(0f);
        wrapper.setTranslationY(-Ui.dp(this, 36));
        wrapper.animate().alpha(1f).translationY(0f).setDuration(240).start();

        handler.postDelayed(this::dismissAnimated, 5500);
    }

    private void dismissAnimated() {
        try {
            if (isFinishing() || wrapper == null) return;
            wrapper.animate().alpha(0f).translationY(-Ui.dp(this, 24)).setDuration(180)
                    .withEndAction(this::finish).start();
        } catch (Throwable t) {
            finish();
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
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private LinearLayout batteryCol(String title, int level, boolean charging) {
        LinearLayout col = Ui.column(this);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(Ui.text(this, title, 11, 0xFF98989F, false));
        LinearLayout valueRow = Ui.row(this);
        TextView val = Ui.text(this, level >= 0 ? level + "%" : "--", 22, 0xFFFFFFFF, true);
        valueRow.addView(val);
        BatteryIconView icon = new BatteryIconView(this, true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 12));
        ilp.setMarginStart(Ui.dp(this, 5));
        valueRow.addView(icon, ilp);
        icon.set(level, charging);
        col.addView(valueRow);
        if (charging) {
            col.addView(Ui.text(this, "充电中", 10, 0xFF30D158, true));
        }
        return col;
    }
}
