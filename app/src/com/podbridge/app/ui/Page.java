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

        /** Phone/call permissions for head gestures, requested separately from core permissions. */
        void requestHeadGesturePermissions();

        void openPage(String what, int pid);

        void showRenameDialog(String current);

        void showLogDialog();

        void requestPinWidget();

        void toast(String msg);

        void pickBackgroundImage();

        void exportHeartRateCsv();

        void exportBackup();

        void importBackup();

        void exportHearingCsv(String csv);

        /** Open SAF to pick a local Xiaomi/Redmi firmware file and stage it for OTA. */
        void pickXiaomiFirmwareFile();

        void syncHeartRateToHealthConnect();

        void chooseBleHeartRateDevice();

        void exportDiagnostics();

        /**
         * Compatibility adapter for positional callers: jump to a section inside the
         * device tab by index (0 = first section, 1 = second section, …).
         */
        void openDeviceTab(int index);

        /**
         * Jump to a control-page section by stable section id (common / health / info /
         * audio / advanced); ids that do not exist for the connected family fall back to common.
         */
        void openDeviceSection(String id);

        /** Open the settings tab directly on a subpage id (appearance/behavior/headphones/…). */
        void openSettingsSubpage(String id);

        /**
         * Navigate by semantic route: home / control / control/&lt;sectionId&gt; / devices /
         * devices/scan / settings / settings/&lt;subpage&gt;; unknown values fall back to home.
         */
        void openRoute(String route);
    }

    protected final Host host;
    protected final PodRuntime rt;
    protected final Context ctx;
    protected final ScrollView scroll;
    protected final LinearLayout container;
    /** True while widgets are being populated from state; action callbacks ignore changes. */
    protected boolean binding;
    private String lastKey;
    private FrameLayout pageRoot;
    private View staleOverlay;
    private boolean stale;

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
        pageRoot = new FrameLayout(ctx);
        pageRoot.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public View view() {
        return pageRoot;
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
            lastKey = key;
            clearStale();
        } catch (Throwable t) {
            com.podbridge.app.PodApp.report(ctx, "page.refresh", t);
            lastKey = null;
            stale = true;
            showStaleOverlay();
        }
    }

    private void showStaleOverlay() {
        try {
            if (pageRoot == null) return;
            if (staleOverlay != null) {
                staleOverlay.setVisibility(View.VISIBLE);
                return;
            }
            LinearLayout box = Ui.column(ctx);
            box.setBackgroundColor(ctx.getColor(R.color.bg));
            box.setGravity(Gravity.CENTER);
            int pad = Tokens.space(ctx, 24);
            box.setPadding(pad, pad, pad, pad);
            TextView msg = Ui.text(ctx, "页面刷新失败，请重试", 15, ctx.getColor(R.color.sub), false);
            msg.setGravity(Gravity.CENTER);
            box.addView(msg);
            TextView retry = Ui.button(ctx, "重试", true);
            Ui.clickable(retry, () -> {
                try {
                    themeChanged();
                } catch (Throwable ignored) {
                }
            });
            LinearLayout.LayoutParams lp = Ui.wrap();
            lp.topMargin = Tokens.space(ctx, 12);
            box.addView(retry, lp);
            box.setClickable(true);
            staleOverlay = box;
            pageRoot.addView(staleOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable ignored) {
        }
    }

    private void clearStale() {
        try {
            if (!stale && staleOverlay == null) return;
            stale = false;
            if (staleOverlay != null) staleOverlay.setVisibility(View.GONE);
        } catch (Throwable ignored) {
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, 16), 0, Tokens.space(ctx, 16), Tokens.space(ctx, 4));
        container.addView(Ui.largeTitle(ctx, title), lp);
    }

    /**
     * Glass title-board surface used when a gradient or image background is active
     * (DS-01 ⑤): 0xEE in light, 0xF2 in dark, over the card hue plus a 0.5dp stroke.
     */
    public static GradientDrawable titleBoardBackground(Context context) {
        int cardColor = context.getColor(R.color.card);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor((cardColor & 0x00FFFFFF) | (Ui.isNight(context) ? 0xF2000000 : 0xEE000000));
        glass.setStroke(Math.max(1, Ui.dp(context, 0.5f)), context.getColor(R.color.glassStroke));
        return glass;
    }

    /** Applies the shared card surface (solid, or glass when a custom background is active). */
    protected void applyCardBackground(View card) {
        applyCardBackground(card, 20);
    }

    /** radiusDp must be 20 or 28 (Tokens.RADIUS_CARD / Tokens.RADIUS_LARGE). */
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
        Tokens.pad(card, 16, 8, 16, 12);
        card.addView(content, Ui.matchWrap());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tokens.space(ctx, 16), hasTitle ? 0 : Tokens.space(ctx, 12), Tokens.space(ctx, 16), Tokens.space(ctx, 4));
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
        header.setMinimumHeight(Ui.dp(ctx, Tokens.HEIGHT_ROW));
        Tokens.pad(header, 16, 12, 16, 8);
        TextView tv = Ui.text(ctx, title, 13, ctx.getColor(R.color.sub), false);
        tv.setTypeface(Ui.font(600));
        header.addView(tv, Ui.weight());
        TextView toggle = Ui.text(ctx, expanded ? "收起 ▴" : "展开 ▾", 12, Ui.accentColor(ctx), true);
        header.addView(toggle);
        LinearLayout card = Ui.column(ctx);
        applyCardBackground(card);
        Tokens.pad(card, 16, 8, 16, 12);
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
        lp.setMargins(Tokens.space(ctx, 16), 0, Tokens.space(ctx, 16), Tokens.space(ctx, 4));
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
        return Readiness.isOk(ctx, Readiness.Item.NOTIFICATION_ACCESS);
    }

    protected boolean notificationsEnabled() {
        return Readiness.isOk(ctx, Readiness.Item.NOTIFICATION_PERMISSION);
    }

    protected boolean batteryIgnored() {
        return Readiness.isOk(ctx, Readiness.Item.BATTERY_OPTIMIZATION);
    }
}
