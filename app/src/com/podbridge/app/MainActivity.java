package com.podbridge.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.core.Session;
import com.podbridge.app.ui.ConnectPage;
import com.podbridge.app.ui.DevicePage;
import com.podbridge.app.ui.Page;
import com.podbridge.app.ui.SettingsPage;
import com.podbridge.app.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Native three-tab UI: device status, settings, connect.
 *
 * Hosts three long-lived [Page] instances (each owns its ScrollView), switching
 * tabs with visibility so scroll positions survive, and refreshing the visible
 * page in place on runtime state changes. Pages only rebuild when their
 * structural key changes (see [Page]).
 */
public final class MainActivity extends Activity implements PodRuntime.Listener, Page.Host {
    private static final int REQ_PERMISSIONS = 41;
    private static final String[] REQUEST_PERMISSIONS = {
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
    };

    private PodRuntime rt;
    private int tab = 0;
    private FrameLayout pageHost;
    private Page[] pages;
    private LinearLayout rootView;
    private LinearLayout topBar;
    private LinearLayout navBar;
    private View navLine;
    private TextView statusPill;
    private TextView[] navItems;

    // ---- lifecycle ---------------------------------------------------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rt = PodRuntime.get(this);
        if (savedInstanceState != null) tab = savedInstanceState.getInt("tab", 0);
        if (tab < 0 || tab > 2) tab = 0;
        Intent intent = getIntent();
        boolean demoRequested = intent != null && intent.getBooleanExtra("demo", false);
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (demoRequested && debuggable) rt.enableDemoState();
        setContentView(buildRoot());
        applySystemBars();
        rt.addListener(this);
        if (savedInstanceState == null) rt.autoConnectIfEnabled();
        rt.onPermissionsChanged();
        refreshChrome();
        for (int i = 0; i < pages.length; i++) pages[i].view().setVisibility(i == tab ? View.VISIBLE : View.GONE);
        pages[tab].refresh();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("demo", false)
                && (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            rt.enableDemoState();
            refreshCurrent();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        rt.addListener(this);
        rt.onPermissionsChanged();
        refreshChrome();
        refreshCurrent();
    }

    @Override
    protected void onPause() {
        rt.removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        rt.removeListener(this);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", tab);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySystemBars();
        refreshChrome();
        for (Page p : pages) p.themeChanged();
    }

    @Override
    public void onBackPressed() {
        if (tab != 0) {
            showTab(0);
            return;
        }
        if (PodService.isRunning() || rt.connection() != PodRuntime.Connection.DISCONNECTED) {
            moveTaskToBack(true);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            rt.onPermissionsChanged();
            refreshChrome();
            refreshCurrent();
        }
    }

    @Override
    public void onStateChanged() {
        runOnUiThread(this::refreshCurrent);
    }

    // ---- window & root layout ---------------------------------------------
    private void applySystemBars() {
        Window w = getWindow();
        try {
            w.setStatusBarColor(getColor(R.color.bg));
            w.setNavigationBarColor(getColor(R.color.bg));
            boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(night ? 0 : mask, mask);
            }
        } catch (Exception ignored) {
            // decor not installed yet: the next refresh applies it
        }
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);
        rootView = root;

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        top.addView(Ui.text(this, "PodBridge", 18, getColor(R.color.text), true), Ui.weight());
        statusPill = Ui.text(this, "未连接", 12, getColor(R.color.sub), true);
        Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line));
        top.addView(statusPill);
        root.addView(top);
        topBar = top;

        pageHost = new FrameLayout(this);
        pages = new Page[]{new DevicePage(this), new SettingsPage(this), new ConnectPage(this)};
        for (int i = 0; i < pages.length; i++) {
            View v = pages[i].view();
            v.setVisibility(i == tab ? View.VISIBLE : View.GONE);
            pageHost.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
        navLine = line;

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(getColor(R.color.bg));
        navBar = nav;
        navItems = new TextView[3];
        String[] labels = {"设备", "设置", "连接"};
        for (int i = 0; i < 3; i++) {
            final int index = i;
            TextView t = Ui.text(this, labels[i], 12, getColor(i == tab ? R.color.accent : R.color.sub), true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
            Ui.clickable(t, () -> showTab(index));
            nav.addView(t, Ui.weight());
            navItems[i] = t;
        }
        root.addView(nav);
        return root;
    }

    // ---- tab & chrome ------------------------------------------------------
    private void showTab(int index) {
        if (index < 0 || index > 2) return;
        tab = index;
        for (int i = 0; i < pages.length; i++) {
            pages[i].view().setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        refreshChrome();
        if (index == 2) rt.onPermissionsChanged();
        pages[index].refresh();
    }

    /** Updates window-level colors and the header pill (cheap, no page work). */
    private void refreshChrome() {
        if (rootView == null) return;
        int bg = getColor(R.color.bg);
        rootView.setBackgroundColor(bg);
        topBar.setBackgroundColor(bg);
        navBar.setBackgroundColor(bg);
        navLine.setBackgroundColor(getColor(R.color.line));
        fitSystemBarsColors();
        PodRuntime.Connection c = rt.connection();
        String label = c == PodRuntime.Connection.CONNECTED ? "已连接"
                : c == PodRuntime.Connection.CONNECTING ? "连接中…" : "未连接";
        if (!label.equals(statusPill.getText().toString())) statusPill.setText(label);
        if (c == PodRuntime.Connection.CONNECTED) {
            Ui.stylePill(statusPill, getColor(R.color.accent), getColor(R.color.accentSoft));
        } else if (c == PodRuntime.Connection.CONNECTING) {
            Ui.stylePill(statusPill, getColor(R.color.warn), getColor(R.color.warnSoft));
        } else {
            Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line));
        }
        for (int i = 0; i < navItems.length; i++) {
            navItems[i].setTextColor(getColor(i == tab ? R.color.accent : R.color.sub));
        }
    }

    private void fitSystemBarsColors() {
        try {
            getWindow().setStatusBarColor(getColor(R.color.bg));
            getWindow().setNavigationBarColor(getColor(R.color.bg));
        } catch (Exception ignored) {
        }
    }

    private void refreshCurrent() {
        if (pages == null || tab < 0 || tab >= pages.length) return;
        refreshChrome();
        pages[tab].refresh();
    }

    // ---- Page.Host ---------------------------------------------------------
    @Override
    public Context context() {
        return this;
    }

    @Override
    public PodRuntime runtime() {
        return rt;
    }

    @Override
    public void switchTab(int index) {
        showTab(index);
    }

    // ---- permissions & system pages ---------------------------------------
    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void requestCorePermissions() {
        List<String> missing = new ArrayList<>();
        for (String p : REQUEST_PERMISSIONS) {
            if (!granted(p)) missing.add(p);
        }
        if (missing.isEmpty()) {
            rt.onPermissionsChanged();
            refreshCurrent();
        } else {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private boolean tryStart(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openDetails() {
        tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private Intent permissionEditor(int pid) {
        Intent intent = new Intent("miui.intent.action.APP_PERM_EDITOR");
        intent.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
        intent.putExtra("extra_pkgname", getPackageName());
        if (pid > 0) intent.putExtra("extra_pid", pid);
        return intent;
    }

    @Override
    public void openPage(String what, int pid) {
        String w = what == null ? "" : what;
        if ("autostart".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            Intent auto = new Intent("miui.intent.action.OP_AUTO_START");
            auto.setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
            if (tryStart(auto)) return;
            openDetails();
            return;
        }
        if ("hyperos".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            if (tryStart(permissionEditor(0))) return;
            openDetails();
            return;
        }
        if ("overlay".equals(w)) {
            if (!tryStart(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", getPackageName(), null)))) openDetails();
            return;
        }
        if ("notification".equals(w)) {
            if (!tryStart(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))) {
                tryStart(new Intent(Settings.ACTION_SETTINGS));
            }
            return;
        }
        if ("battery".equals(w)) {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", getPackageName(), null));
            if (!tryStart(i)) tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        }
        if ("bluetooth".equals(w)) {
            if (tryStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) return;
        }
        openDetails();
    }

    // ---- dialogs -----------------------------------------------------------
    @Override
    public void showRenameDialog(String current) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setText(current == null ? "" : current);
        input.setSelection(input.getText().length());
        int pad = Ui.dp(this, 16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("重命名耳机")
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> rt.rename(input.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void showLogDialog() {
        rt.packetLog(200, entries -> {
            if (isFinishing() || isDestroyed()) return;
            StringBuilder sb = new StringBuilder();
            for (Session.LogEntry e : entries) {
                sb.append(e.outgoing ? "→ " : "← ").append(e.hex).append('\n');
            }
            TextView tv = Ui.text(this, sb.length() == 0 ? "暂无日志" : sb.toString(), 11, getColor(R.color.sub), false);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            int pad = Ui.dp(this, 16);
            ScrollView sv = new ScrollView(this);
            sv.setPadding(pad, pad / 2, pad, 0);
            sv.addView(tv);
            try {
                new AlertDialog.Builder(this)
                        .setTitle("数据包日志")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .show();
            } catch (Exception ignored) {
                // activity went away before the log arrived
            }
        });
    }
}
