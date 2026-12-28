package com.podbridge.app.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;

import java.util.Map;

/**
 * One tab of the UI. A page owns a ScrollView + content column that stay alive
 * across state updates. State changes are diffed by a structural key: when the
 * shape of the page is unchanged only [bind] runs and updates widgets in place
 * (scroll position, slider drags and switch animations are preserved); when
 * the shape changes (connection state, available controls, …) the content is
 * rebuilt and the previous scroll position is restored.
 */
public abstract class Page {
    public interface Host {
        Context context();

        PodRuntime runtime();

        void switchTab(int index);

        void requestCorePermissions();

        void openPage(String what, int pid);

        void showRenameDialog(String current);

        void showLogDialog();

        void requestPinWidget();

        void toast(String msg);

        void pickBackgroundImage();

        void exportHeartRateCsv();

        void syncHeartRateToHealthConnect();

        void chooseBleHeartRateDevice();

        void exportDiagnostics();

        /** Jump to a brand section inside the device tab (0 = control, 1 = second tab, …). */
        void openDeviceTab(int index);

        /** Open the settings tab directly on a subpage id (appearance/behavior/headphones/…). */
        void openSettingsSubpage(String id);
    }

    protected final Host host;
    protected final PodRuntime rt;
    protected final Context ctx;
    protected final ScrollView scroll;
    protected final LinearLayout container;
    /** True while widgets are being populated from state; action callbacks ignore changes. */
    protected boolean binding;
    private String lastKey;

    protected Page(Host host) {
        this.host = host;
        this.rt = host.runtime();
        this.ctx = host.context();
        scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        container = Ui.column(ctx);
        int bottom = Ui.dp(ctx, 118);
        container.setPadding(0, Ui.dp(ctx, 2), 0, bottom);
        scroll.addView(container, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public View view() {
        return scroll;
    }

    public ScrollView scrollView() {
        return scroll;
    }

    /** Called when the hosting activity is destroyed. */
    public void onDestroy() {
    }

    /** Handle the system back press inside this page; return true when consumed. */
    public boolean onBack() {
        return false;
    }

    /** Called after a runtime permission request returns to the activity. */
    public void onPermissionResult() {
    }

    /** Called by the activity whenever runtime state (or settings) changed. */
    public final void refresh() {
        try {
            Session.State st = rt.state();
            PodRuntime.Connection conn = rt.connection();
            String key = key(st, conn);
            if (!key.equals(lastKey)) {
                lastKey = key;
                final int y = scroll.getScrollY();
                container.removeAllViews();
                binding = true;
                try {
                    rebuild(st, conn);
                } finally {
                    binding = false;
                }
                if (y > 0) scroll.post(() -> {
                    try {
                        scroll.scrollTo(0, y);
                    } catch (Throwable ignored) {
                    }
                });
            }
            binding = true;
            try {
                bind(st, conn);
            } finally {
                binding = false;
            }
        } catch (Throwable t) {
            com.podbridge.app.PodApp.report(ctx, "page.refresh", t);
        }
    }

    /** Forces a rebuild with fresh resource colors (light/dark switch). */
    public final void themeChanged() {
        lastKey = null;
        refresh();
    }

    /** Structural fingerprint: equal key → bind in place, different → rebuild. */
    protected abstract String key(Session.State st, PodRuntime.Connection conn);

    protected abstract void rebuild(Session.State st, PodRuntime.Connection conn);

    protected abstract void bind(Session.State st, PodRuntime.Connection conn);

    // ---- shared helpers ----------------------------------------------------
    protected void addLargeTitle(String title) {
        String kicker = "首页".equals(title) ? "00 / HOME"
                : "控制".equals(title) ? "01 / CONTROL"
                : "设备".equals(title) ? "02 / DEVICES"
                : "设置".equals(title) ? "03 / SETTINGS" : "";
        if (!kicker.isEmpty()) {
            TextView eye = Ui.text(ctx, kicker, 10, Ui.accentColor(ctx), false);
            eye.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            eye.setLetterSpacing(0.14f);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.setMargins(Ui.dp(ctx, 18), Ui.dp(ctx, 8), Ui.dp(ctx, 18), 0);
            container.addView(eye, elp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), Ui.dp(ctx, 0), Ui.dp(ctx, 16), Ui.dp(ctx, 2));
        container.addView(Ui.largeTitle(ctx, title), lp);
    }

    /** Applies the shared card surface (solid, or glass when a custom background is active). */
    protected void applyCardBackground(View card) {
        applyCardBackground(card, 20);
    }

    protected void applyCardBackground(View card, int radiusDp) {
        try {
            card.setElevation(Ui.dp(ctx, 0.9f));
        } catch (Throwable ignored) {
        }
        if (rt.backgroundStyle() != 0) {
            GradientDrawable glass = new GradientDrawable();
            int cardColor = ctx.getColor(R.color.card);
            glass.setColor((cardColor & 0x00FFFFFF) | 0xD9000000);
            glass.setCornerRadius(Ui.dp(ctx, radiusDp));
            glass.setStroke(Math.max(1, Ui.dp(ctx, 0.5f)), ctx.getColor(R.color.glassStroke));
            card.setBackground(glass);
        } else {
            GradientDrawable solid = new GradientDrawable();
            solid.setColor(ctx.getColor(R.color.card));
            solid.setCornerRadius(Ui.dp(ctx, radiusDp));
            card.setBackground(solid);
        }
    }

    protected LinearLayout addCard(String title, View content) {
        boolean hasTitle = title != null && !title.isEmpty();
        if (hasTitle) container.addView(Ui.sectionHeader(ctx, title));
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card);
        int padH = Ui.dp(ctx, 16);
        card.setPadding(padH, Ui.dp(ctx, 6), padH, Ui.dp(ctx, 10));
        card.addView(content, Ui.matchWrap());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), hasTitle ? 0 : Ui.dp(ctx, 10), Ui.dp(ctx, 16), Ui.dp(ctx, 4));
        container.addView(card, lp);
        return card;
    }

    /**
     * A card whose body can be expanded/collapsed in place. The expansion state
     * is remembered per page in [states] and survives rebuilds; widgets inside
     * [content] still exist while collapsed so bind() can update them.
     */
    protected void addCollapsibleCard(String title, View content, String stateKey,
                                      boolean defaultExpanded, Map<String, Boolean> states) {
        boolean expanded = states.containsKey(stateKey)
                ? Boolean.TRUE.equals(states.get(stateKey)) : defaultExpanded;
        LinearLayout header = Ui.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(Ui.dp(ctx, 48));
        header.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 14), Ui.dp(ctx, 20), Ui.dp(ctx, 6));
        TextView tv = Ui.text(ctx, title, 13, ctx.getColor(R.color.sub), false);
        tv.setTypeface(Ui.font(600));
        header.addView(tv, Ui.weight());
        TextView toggle = Ui.text(ctx, expanded ? "收起 ▴" : "展开 ▾", 12, Ui.accentColor(ctx), true);
        header.addView(toggle);
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card);
        int padH = Ui.dp(ctx, 16);
        card.setPadding(padH, Ui.dp(ctx, 6), padH, Ui.dp(ctx, 10));
        content.setVisibility(View.VISIBLE);
        card.addView(content, Ui.matchWrap());
        card.setVisibility(expanded ? View.VISIBLE : View.GONE);
        Ui.clickable(header, () -> {
            boolean next = card.getVisibility() != View.VISIBLE;
            card.setVisibility(next ? View.VISIBLE : View.GONE);
            states.put(stateKey, next);
            toggle.setText(next ? "收起 ▴" : "展开 ▾");
        });
        container.addView(header);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(ctx, 16), 0, Ui.dp(ctx, 16), Ui.dp(ctx, 4));
        container.addView(card, lp);
    }

    protected void addSeparated(LinearLayout col, View item) {
        if (col.getChildCount() > 0) col.addView(Ui.divider(ctx));
        col.addView(item);
    }

    protected static String join(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    protected static String earLabel(String summary) {
        if ("bothIn".equals(summary)) return "双耳入耳";
        if ("oneIn".equals(summary)) return "单耳入耳";
        if ("noneIn".equals(summary)) return "未入耳";
        return "未知";
    }

    protected static boolean hasListeningMode(Session.State st) {
        return st.supports(Models.CAP_LISTENING_MODE) || st.listeningMode() != 0;
    }

    protected static void syncSwitch(AppleSwitch sw, boolean checked) {
        if (sw != null && sw.isChecked() != checked) sw.setChecked(checked);
    }

    protected static void syncText(TextView tv, String text) {
        if (tv != null && text != null && !text.contentEquals(tv.getText())) tv.setText(text);
    }

    /** The AppleSwitch inside a row built by Ui.switchItem. */
    protected static AppleSwitch lastSwitch(View row) {
        if (row instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) row;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View c = g.getChildAt(i);
                if (c instanceof AppleSwitch) return (AppleSwitch) c;
            }
        }
        return null;
    }

    protected boolean hasNotificationAccess() {
        try {
            android.app.NotificationManager nm = ctx.getSystemService(android.app.NotificationManager.class);
            if (nm != null) {
                return nm.isNotificationListenerAccessGranted(
                        new android.content.ComponentName(ctx, com.podbridge.app.PodNotificationListener.class));
            }
        } catch (Throwable ignored) {
        }
        try {
            String enabled = android.provider.Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(ctx.getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }

    protected boolean notificationsEnabled() {
        try {
            android.app.NotificationManager nm = ctx.getSystemService(android.app.NotificationManager.class);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Throwable e) {
            return true;
        }
    }

    protected boolean batteryIgnored() {
        try {
            android.os.PowerManager pm = ctx.getSystemService(android.os.PowerManager.class);
            return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }
}
