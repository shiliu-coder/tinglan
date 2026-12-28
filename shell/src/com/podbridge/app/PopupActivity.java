package com.podbridge.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Compact battery card shown when the charging case opens nearby. The data
 * comes from the proximity advertisement decoded by the Rust core in JS.
 */
public final class PopupActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        float dp = getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (20 * dp), (int) (16 * dp), (int) (20 * dp), (int) (16 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(27, 28, 30));
        bg.setCornerRadius(24 * dp);
        card.setBackground(bg);

        try {
            JSONObject o = new JSONObject(getIntent().getStringExtra("json"));
            card.addView(label(o.optString("name", "AirPods"), 18, 0xFFFFFFFF, true, dp));
            String sub = o.optString("subtitle", "");
            if (sub.length() > 0) {
                card.addView(label(sub, 12, 0xFFB0B3B8, false, dp));
            }
            JSONObject ad = o.optJSONObject("ad");
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, (int) (12 * dp), 0, 0);
            row.addView(batteryColumn(dp, "左耳", ad == null ? null : ad.optJSONObject("left")), weight());
            row.addView(batteryColumn(dp, "右耳", ad == null ? null : ad.optJSONObject("right")), weight());
            row.addView(batteryColumn(dp, "充电盒", ad == null ? null : ad.optJSONObject("case")), weight());
            card.addView(row);
        } catch (Exception e) {
            card.addView(label("AirPods", 18, 0xFFFFFFFF, true, dp));
        }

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

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private TextView label(String text, float sp, int color, boolean bold, float dp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
        return tv;
    }

    private LinearLayout batteryColumn(float dp, String title, JSONObject level) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(label(title, 12, 0xFFB0B3B8, false, dp));
        String value = "--";
        String hint = "";
        if (level != null) {
            if (!level.isNull("level")) value = level.optInt("level") + "%";
            if (level.optBoolean("charging", false)) hint = "充电中";
        }
        col.addView(label(value, 24, 0xFFFFFFFF, true, dp));
        TextView hintView = label(hint, 10, 0xFF7BD5C9, false, dp);
        col.addView(hintView, wrap());
        return col;
    }
}
