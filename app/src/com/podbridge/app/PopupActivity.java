package com.podbridge.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Compact battery card shown when the charging case opens nearby. The data
 * comes from the proximity advertisement decoded by the runtime.
 */
public final class PopupActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        float dp = getResources().getDisplayMetrics().density;
        Intent intent = getIntent();
        String name = intent.getStringExtra("name");
        String subtitle = intent.getStringExtra("subtitle");

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (20 * dp), (int) (16 * dp), (int) (20 * dp), (int) (16 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(27, 28, 30));
        bg.setCornerRadius(24 * dp);
        card.setBackground(bg);

        card.addView(label(name == null ? "AirPods" : name, 18, 0xFFFFFFFF, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            card.addView(label(subtitle, 12, 0xFFB0B3B8, false));
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (12 * dp), 0, 0);
        row.addView(column("左耳", intent.getIntExtra("left", -1), intent.getBooleanExtra("leftCharging", false)));
        row.addView(column("右耳", intent.getIntExtra("right", -1), intent.getBooleanExtra("rightCharging", false)));
        row.addView(column("充电盒", intent.getIntExtra("case", -1), intent.getBooleanExtra("caseCharging", false)));
        card.addView(row);
        String hint = intent.getBooleanExtra("precise", false) ? "电量来自加密广播（精度 1%）" : "电量来自广播概略值（约 10% 精度）";
        TextView hintView = label(hint, 10, 0xFF8E9196, false);
        hintView.setPadding(0, (int) (10 * dp), 0, 0);
        card.addView(hintView);

        card.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wrapper.setPadding((int) (12 * dp), (int) (56 * dp), (int) (12 * dp), 0);
        wrapper.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(wrapper);

        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 6000);
    }

    private TextView label(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(tv.getTypeface(), Typeface.BOLD);
        return tv;
    }

    private LinearLayout column(String title, int level, boolean charging) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(label(title, 12, 0xFFB0B3B8, false));
        col.addView(label(level >= 0 ? level + "%" : "--", 24, 0xFFFFFFFF, true));
        col.addView(label(charging ? "充电中" : "", 10, 0xFF7BD5C9, false));
        return col;
    }
}
