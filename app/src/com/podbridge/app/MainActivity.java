package com.podbridge.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.core.Automation;
import com.podbridge.app.core.Bytes;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiOta;
import com.podbridge.app.ui.ConnectPage;
import com.podbridge.app.ui.DevicePage;
import com.podbridge.app.ui.HomePage;
import com.podbridge.app.ui.Motion;
import com.podbridge.app.ui.Page;
import com.podbridge.app.ui.Readiness;
import com.podbridge.app.ui.SettingsPage;
import com.podbridge.app.ui.Tokens;
import com.podbridge.app.ui.Ui;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Hosts four long-lived [Page] instances (each owns its ScrollView), switching
 * tabs with visibility so scroll positions survive, and refreshing the visible
 * page in place on runtime state changes. Apple-style chrome: large titles that
 * collapse into a compact bar, floating glass tab capsule.
 */
public final class MainActivity extends Activity implements PodRuntime.Listener, Page.Host {
    private static final int REQ_PERMISSIONS = 41;
    private static final int REQ_HEAD_GESTURE_PERMISSIONS = 45;
    private static final String[] TAB_LABELS = {"首页", "控制", "设备", "设置"};
    private static final int[] TAB_ICONS = {R.drawable.ic_tab_home, R.drawable.ic_tab_device, R.drawable.ic_tab_connect, R.drawable.ic_tab_settings};
    public static final int TAB_HOME = 0;
    public static final int TAB_DEVICE = 1;
    public static final int TAB_CONNECT = 2;
    public static final int TAB_SETTINGS = 3;
    // Full semantic route key set (shared by cold-start pendingRoute and onNewIntent).
    private static final String ROUTE_HOME = "home";
    private static final String ROUTE_CONTROL = "control";
    private static final String ROUTE_DEVICES = "devices";
    private static final String ROUTE_DEVICES_SCAN = "devices/scan";
    private static final String ROUTE_SETTINGS = "settings";
    /** Phone/call permissions are requested only from the head-gesture settings path. */
    private static final String[] HEAD_GESTURE_PERMISSIONS = {
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
    };

    private PodRuntime rt;
    private int tab = 0;
    private int lastUiMode = -1;
    private int lastAccent = -1;
    private String lastBgKey = "";
    private int barTopColor = 0;
    private int barBottomColor = 0;
    private Bitmap bgBitmap;
    private String bgBitmapUri;
    private static final int REQ_PICK_BG = 42;
    private static final int REQ_EXPORT_HR = 43;
    private static final int REQ_HC_PERMS = 44;
    private static final int REQ_EXPORT_BACKUP = 46;
    private static final int REQ_IMPORT_BACKUP = 47;
    private static final int REQ_EXPORT_HEARING = 48;
    private static final int REQ_PICK_XIAOMI_FIRMWARE = 49;
    private String pendingHrCsv;
    private String pendingBackupJson;
    private String pendingHearingCsv;
    private boolean pendingHcSync;
    private boolean pendingBleHrPicker;
    /** Cold-start route held until pages exist (resolved before setContentView). */
    private String pendingRoute;
    private FrameLayout rootView;
    private FrameLayout pageHost;
    private Page[] pages;
    private LinearLayout topBar;
    private LinearLayout navBar;
    private View navLine;
    private TextView compactTitle;
    private TextView statusPill;
    private TextView brandBadge;
    private TextView protocolPill;
    private TextView telemetryBar;
    private LinearLayout[] navBoxes;
    private ImageView[] navIcons;
    private TextView[] navItems;

    // ---- lifecycle ---------------------------------------------------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            super.onCreate(savedInstanceState);
        } catch (Throwable t) {
            showCrashScreen(t);
            return;
        }
        try {
            onCreateInner(savedInstanceState);
        } catch (Throwable t) {
            showCrashScreen(t);
        }
    }

    private void onCreateInner(Bundle savedInstanceState) {
        rt = PodRuntime.get(this);
        if (savedInstanceState != null) tab = savedInstanceState.getInt("tab", 0);
        if (tab < 0 || tab > 3) tab = 0;
        Intent intent = getIntent();
        boolean demoRequested = intent != null && intent.getBooleanExtra("demo", false);
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (debuggable && intent != null && intent.getBooleanExtra("forceCrash", false)) {
            throw new IllegalStateException("TingLan debug startup crash test");
        }
        applyDebugConfig(intent);
        // First launch shows the focused onboarding flow; debug previews / deep links skip it.
        SharedPreferences onboardingPrefs = getSharedPreferences(PodRuntime.PREFS, MODE_PRIVATE);
        boolean onboardingDone = onboardingPrefs.getBoolean("onboarding.done", false);
        boolean forceOnboarding = debuggable && intent != null && intent.getBooleanExtra("onboarding", false);
        boolean skipOnboarding = debuggable && intent != null
                && (demoRequested || intent.hasExtra("preview") || intent.hasExtra("tab")
                || intent.hasExtra("route")
                || intent.getStringExtra("updateFeed") != null || intent.hasExtra("debugFrame")
                || intent.hasExtra("debugSystemConnected") || intent.hasExtra("debugSurfaces")
                || intent.hasExtra("debugLowBattery") || intent.hasExtra("debugBatteryAgeMin")
                || intent.hasExtra("debugBatteryUnknown") || intent.hasExtra("debugAdAgeMin")
                || intent.hasExtra("debugAdUnknown") || intent.hasExtra("debugInjectXiaomiReadback")
                || intent.hasExtra("debugInjectThirdPartyBattery")
                || intent.hasExtra("homeClassic"));
        if (forceOnboarding || (!onboardingDone && !skipOnboarding)) {
            boolean replay = onboardingDone && !forceOnboarding;
            startActivity(new Intent(this, OnboardingActivity.class).putExtra("replay", replay));
            finish();
            return;
        }
        if (savedInstanceState == null && intent != null && intent.hasExtra("tab")) {
            tab = intent.getIntExtra("tab", 0);
            if (tab < 0 || tab > 3) tab = 0;
        }
        // Resolve the semantic route now, but apply it only after buildRoot/showTab so the
        // pages already exist (cold-start routes must not be dropped silently).
        pendingRoute = savedInstanceState == null ? resolveRoute(intent) : null;
        // Widget / QS tile launches carry noAutoConnect so a cold open lands on home without
        // starting a connection (previously this still ran autoConnectIfEnabled()).
        boolean noAutoConnect = intent != null && intent.getBooleanExtra("noAutoConnect", false);
        if (demoRequested && debuggable) rt.enableDemoState();
        String preview = debuggable && intent != null ? intent.getStringExtra("preview") : null;
        if (preview != null && !"widgets".equals(preview) && !"popup".equals(preview)) {
            if (applyPreviewState(preview)) tab = TAB_DEVICE;
        }
        // Combined form: `--es preview widgets --es previewMode xiaomi|thirdparty|beats|...`.
        if ("widgets".equals(preview)) {
            String previewMode = intent.getStringExtra("previewMode");
            if (previewMode != null && !previewMode.trim().isEmpty()) applyPreviewState(previewMode);
        }
        if (debuggable && intent != null && intent.hasExtra("debugFrame")) injectDebugFrame(intent);
        runDebugActions(intent);
        if ("widgets".equals(preview)) {
            setContentView(buildWidgetPreview());
            applySystemBars();
            return;
        }
        if ("popup".equals(preview)) {
            startPopupPreview(intent);
            finish();
            return;
        }
        if (debuggable && intent != null && intent.getStringExtra("updateFeed") != null) {
            AppUpdater.setDebugFeedUrl(intent.getStringExtra("updateFeed"));
        }
        setContentView(buildRoot());
        applySystemBars();
        rt.addListener(this);
        AppUpdater.get(this).onAppStart();
        if (debuggable && intent != null && intent.getStringExtra("updateFeed") != null) {
            AppUpdater.get(this).checkNow(true);
        }
        if (!noAutoConnect) rt.autoConnectIfEnabled();
        rt.onPermissionsChanged();
        refreshChrome();
        for (int i = 0; i < pages.length; i++) pages[i].view().setVisibility(i == tab ? View.VISIBLE : View.GONE);
        showTab(tab, false);
        applyPendingRoute();
        // Launcher shortcut launches carry an `automation` extra (same allow-list as broadcasts).
        if (intent != null) runAutomationExtra(intent);
    }

    /** Run an allow-listed automation extra if present; never throws. */
    private void runAutomationExtra(Intent intent) {
        try {
            String action = intent.getStringExtra("automation");
            if (action != null) AutomationReceiver.run(this, action);
        } catch (Throwable t) {
            PodApp.report(this, "automationExtra", t);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        try {
            setIntent(intent);
            if (intent == null) return;
            boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
            applyDebugConfig(intent);
            if (intent.getBooleanExtra("demo", false) && debuggable) {
                rt.enableDemoState();
                refreshCurrent();
            }
            // Widget / QS tile launches carry noAutoConnect: onNewIntent never calls
            // autoConnectIfEnabled(), so this path only applies route=home without connecting.
            String preview = debuggable ? intent.getStringExtra("preview") : null;
            if (preview != null && !"widgets".equals(preview) && !"popup".equals(preview)) {
                if (applyPreviewState(preview)) showTab(TAB_DEVICE, true);
            }
            if ("widgets".equals(preview)) {
                String previewMode = intent.getStringExtra("previewMode");
                if (previewMode != null && !previewMode.trim().isEmpty()) applyPreviewState(previewMode);
            }
            if ("popup".equals(preview)) {
                startPopupPreview(intent);
                return;
            }
            if (debuggable && intent.getStringExtra("updateFeed") != null) {
                AppUpdater.setDebugFeedUrl(intent.getStringExtra("updateFeed"));
                AppUpdater.get(this).onAppStart();
                AppUpdater.get(this).checkNow(true);
            }
            if (debuggable && intent.hasExtra("debugFrame")) injectDebugFrame(intent);
            runDebugActions(intent);
            if ("widgets".equals(preview)) {
                setContentView(buildWidgetPreview());
                applySystemBars();
                return;
            }
            runAutomationExtra(intent);
            // Semantic route wins over the legacy tab extra; openRoute handles a not-yet-built UI.
            if (intent.hasExtra("route")) {
                openRoute(intent.getStringExtra("route"));
            } else if (intent.hasExtra("tab")) {
                int next = intent.getIntExtra("tab", 0);
                if (next < 0 || next > 3) next = 0;
                showTab(next, true);
            }
        } catch (Throwable t) {
            PodApp.report(this, "onNewIntent", t);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            rt.addListener(this);
            rt.setAppForeground(true);
            rt.onPermissionsChanged();
            AppUpdater.get(this).onAppStart();
            refreshChrome();
            refreshCurrent();
            publishShortcuts();
        } catch (Throwable t) {
            PodApp.report(this, "onResume", t);
        }
    }

    /** Long-press launcher shortcuts for the automation allow-list (best-effort). */
    private void publishShortcuts() {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null) return;
            java.util.List<ShortcutInfo> list = new java.util.ArrayList<>();
            String[] actions = new String[]{Automation.CONNECT_LAST,
                    Automation.CYCLE_LISTENING_MODE, Automation.DISCONNECT};
            for (String action : actions) {
                Intent target = new Intent(this, MainActivity.class)
                        .putExtra("automation", action)
                        .putExtra("route", "home")
                        .putExtra("noAutoConnect", true);
                list.add(new ShortcutInfo.Builder(this, action)
                        .setShortLabel(Automation.describe(action))
                        .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_tile))
                        .setIntent(target)
                        .build());
            }
            sm.setDynamicShortcuts(list);
        } catch (Throwable ignored) {
            // shortcut publishing is best-effort
        }
    }

    @Override
    protected void onPause() {
        rt.removeListener(this);
        rt.setAppForeground(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        rt.removeListener(this);
        if (pages != null) {
            for (Page p : pages) {
                try {
                    p.onDestroy();
                } catch (Throwable ignored) {
                }
            }
        }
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
        if (pages == null) return;
        try {
            lastUiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            applySystemBars();
            refreshChrome();
            for (Page p : pages) {
                try {
                    p.themeChanged();
                } catch (Throwable t) {
                    PodApp.report(this, "themeChanged", t);
                }
            }
            updateHeader(pages[tab].scrollView().getScrollY());
        } catch (Throwable t) {
            PodApp.report(this, "onConfigurationChanged", t);
        }
    }

    @Override
    public void onBackPressed() {
        if (pages != null && tab >= 0 && tab < pages.length && pages[tab].onBack()) {
            return;
        }
        if (tab != TAB_HOME) {
            showTab(TAB_HOME, true);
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
            boolean resumePicker = pendingBleHrPicker;
            pendingBleHrPicker = false;
            if (rt != null) {
                rt.onPermissionsChanged();
                if (pages != null && tab >= 0 && tab < pages.length) {
                    try {
                        pages[tab].onPermissionResult();
                    } catch (Throwable t) {
                        PodApp.report(this, "onPermissionResult", t);
                    }
                }
            }
            refreshCurrent();
            if (resumePicker && rt != null) {
                if (hasBleScanPermissions()) chooseBleHeartRateDevice();
                else toast("未授予蓝牙扫描/位置权限，无法选择 BLE 心率设备");
            }
        } else if (requestCode == REQ_HEAD_GESTURE_PERMISSIONS) {
            if (rt != null) {
                rt.onPermissionsChanged();
                if (pages != null && tab >= 0 && tab < pages.length) {
                    try {
                        pages[tab].onPermissionResult();
                    } catch (Throwable t) {
                        PodApp.report(this, "onPermissionResult", t);
                    }
                }
            }
            refreshCurrent();
        } else if (requestCode == REQ_HC_PERMS) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            boolean wantSync = pendingHcSync;
            pendingHcSync = false;
            if (granted) {
                if (wantSync) doSyncHealthConnect();
                else toast("已授予 Health Connect 心率写入权限");
            } else {
                toast("未授予 Health Connect 心率写入权限");
            }
            refreshCurrent();
        }
    }

    @Override
    public void onStateChanged() {
        try {
            runOnUiThread(this::refreshCurrent);
        } catch (Throwable t) {
            PodApp.report(this, "onStateChanged", t);
        }
    }

    /** Debug-only preview of the three widget layouts (adb --es preview widgets). */
    private View buildWidgetPreview() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(getColor(R.color.bg));
        sv.setFitsSystemWindows(true);
        LinearLayout col = Ui.column(this);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 32));
        TextView title = Ui.largeTitle(this, "小组件预览");
        col.addView(title);
        String[] labels = {"2×2 电量", "4×2 设备卡", "4×1 状态条"};
        for (int kind = 0; kind < 3; kind++) {
            col.addView(Ui.sectionHeader(this, labels[kind]));
            try {
                View v = PodWidgets.preview(this, kind).apply(this, null);
                int width = kind == 0 ? Ui.dp(this, 180) : ViewGroup.LayoutParams.MATCH_PARENT;
                FrameLayout box = new FrameLayout(this);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, kind == 2 ? Ui.dp(this, 64) : Ui.dp(this, kind == 0 ? 180 : 176));
                box.addView(v, lp);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.setMargins(kind == 0 ? Ui.dp(this, 20) : 0, 0, 0, 0);
                col.addView(box, blp);
            } catch (Throwable e) {
                col.addView(Ui.text(this, "预览失败: " + e, 12, getColor(R.color.danger), false));
            }
        }
        sv.addView(col);
        return sv;
    }

    private void injectDebugFrame(Intent intent) {
        try {
            byte[] frame = Bytes.parseHex(intent.getStringExtra("debugFrame"));
            if (frame != null) rt.debugInjectFrame(frame);
        } catch (Throwable t) {
            PodApp.report(this, "debugFrame", t);
        }
    }

    /** Debug builds only: configure runtime debug flags from intent extras (release ignores). */
    private void applyDebugConfig(Intent intent) {
        if (intent == null || rt == null) return;
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (!debuggable) return;
        try {
            rt.setDebugSurfaces(intent.getBooleanExtra("debugSurfaces", false));
            rt.setDebugLowBattery(intent.getBooleanExtra("debugLowBattery", false));
            rt.setDebugSystemConnected(intent.getBooleanExtra("debugSystemConnected", false));
            rt.setDebugBatteryUnknown(intent.getBooleanExtra("debugBatteryUnknown", false));
            rt.setDebugBatteryAgeMin(intent.getIntExtra("debugBatteryAgeMin", -1));
            // PH-4 classic home toggle (`--ez homeClassic true|false`), persisted in prefs.
            if (intent.hasExtra("homeClassic")) {
                rt.setHomeClassic(intent.getBooleanExtra("homeClassic", false));
                refreshCurrent();
            }
        } catch (Throwable t) {
            PodApp.report(this, "debugConfig", t);
        }
    }

    /**
     * Debug builds only: seeds the demo state for a preview mode (hr / xiaomi / blehr /
     * thirdparty / beats / airpods4 / demo). Shared by `--es preview <mode>` and the
     * combined `--es preview widgets --es previewMode <mode>` form. Returns false when
     * the mode is unknown or the build is not debuggable.
     */
    private boolean applyPreviewState(String mode) {
        if (mode == null || rt == null) return false;
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (!debuggable) return false;
        switch (mode.trim()) {
            case "hr":
                if (rt.connection() != PodRuntime.Connection.CONNECTED) rt.enableDemoState();
                rt.setHeartRateEnabled(true);
                return true;
            case "xiaomi":
                rt.enableXiaomiDemoState();
                return true;
            case "blehr":
                rt.enablePowerbeatsDemoState();
                rt.setHeartRateEnabled(true);
                return true;
            case "thirdparty":
                rt.enableThirdPartyDemoState();
                return true;
            case "beats":
                rt.enableBeatsDemoState();
                return true;
            case "airpods4":
                rt.enableAirpods4DemoState();
                return true;
            case "demo":
                rt.enableDemoState();
                return true;
            default:
                return false;
        }
    }

    /** Debug-only popup preview with the full PopupActivity contract extras. */
    private void startPopupPreview(Intent intent) {
        boolean connected = !intent.hasExtra("connected") || intent.getBooleanExtra("connected", true);
        boolean adUnknown = intent.getBooleanExtra("debugAdUnknown", false);
        int ageMin = intent.getIntExtra("debugAdAgeMin", -1);
        long adAt = adUnknown ? 0L : System.currentTimeMillis() - Math.max(0, ageMin) * 60_000L;
        String adSource = intent.getStringExtra("adSource");
        if (adSource == null || adSource.trim().isEmpty()) adSource = "ENC";
        startActivity(new Intent(this, PopupActivity.class)
                .putExtra("name", "AirPods Pro")
                .putExtra("subtitle", "AirPods Pro (3rd generation)")
                .putExtra("left", 92).putExtra("right", 88)
                .putExtra("case", 45).putExtra("caseCharging", true)
                .putExtra("precise", true)
                .putExtra("family", "AIRPODS_PRO3")
                .putExtra("connected", connected)
                .putExtra("adAt", adAt)
                .putExtra("adSource", adSource));
    }

    /** Debug builds only: run one-shot debug injections after demo/preview setup. */
    private void runDebugActions(Intent intent) {
        if (intent == null || rt == null) return;
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (!debuggable) return;
        try {
            if (intent.hasExtra("debugInjectXiaomiReadback")) {
                rt.debugInjectXiaomiReadback(intent.getBooleanExtra("debugInjectXiaomiReadback", false));
            }
            if (intent.hasExtra("debugInjectThirdPartyBattery")) {
                rt.debugInjectThirdPartyBattery(intent.getIntExtra("debugInjectThirdPartyBattery", -1));
            }
            if (intent.getBooleanExtra("debugLowBattery", false)) {
                rt.debugEvaluateLowBattery();
            }
        } catch (Throwable t) {
            PodApp.report(this, "debugInject", t);
        }
    }

    /** Last-resort screen: never crash on launch; show the stack trace so it can be reported. */
    private void showCrashScreen(Throwable t) {
        String trace = android.util.Log.getStackTraceString(t);
        try {
            PodApp.writeCrash(this, "startup", trace);
        } catch (Throwable ignored) {
        }
        String header = "启动出错（已拦截，未闪退）\n"
                + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n";
        try {
            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(true);
            sv.setBackgroundColor(0xFFFFFFFF);
            LinearLayout col = Ui.column(this);
            col.setPadding(Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 28));
            TextView title = Ui.text(this, "TingLan 启动出错", 24, 0xFF1C1C1E, true);
            col.addView(title);
            TextView info = Ui.text(this, header, 12, 0xFF63676E, false);
            LinearLayout.LayoutParams ilp = Ui.matchWrap();
            ilp.topMargin = Ui.dp(this, 8);
            col.addView(info, ilp);
            TextView copy = Ui.text(this, "复制崩溃日志", 15, 0xFF005FBE, true);
            copy.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 8));
            copy.setOnClickListener(v -> {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("TingLan crash", header + trace));
                    toast("已复制");
                } catch (Throwable ignored) {
                }
            });
            col.addView(copy);
            TextView body = Ui.text(this, trace, 12, 0xFF1C1C1E, false);
            body.setTypeface(Typeface.MONOSPACE);
            body.setTextIsSelectable(true);
            col.addView(body);
            sv.addView(col);
            setContentView(sv);
            styleCrashBars();
        } catch (Throwable ignored) {
            try {
                TextView tv = new TextView(this);
                tv.setText(header + trace);
                tv.setTextColor(0xFF000000);
                tv.setBackgroundColor(0xFFFFFFFF);
                tv.setTextIsSelectable(true);
                setContentView(tv);
                styleCrashBars();
            } catch (Throwable ignored2) {
            }
        }
    }

    private void styleCrashBars() {
        try {
            Window w = getWindow();
            w.setStatusBarColor(0xFFFFFFFF);
            w.setNavigationBarColor(0xFFFFFFFF);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(mask, mask);
            }
        } catch (Throwable ignored) {
        }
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
        } catch (Throwable ignored) {
            // decor not installed yet / API differences: purely cosmetic
        }
    }

    private View buildRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);
        rootView = root;

        LinearLayout column = Ui.column(this);

        // Compact top bar (fades in once the page scrolls past its large title)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        FrameLayout topInner = new FrameLayout(this);
        brandBadge = Ui.text(this, "◆ " + getString(R.string.app_name), 13, Ui.accentColor(this), true);
        brandBadge.setLetterSpacing(0.06f);
        brandBadge.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        topInner.addView(brandBadge, blp);
        compactTitle = Ui.text(this, "", 17, getColor(R.color.text), true);
        compactTitle.setAlpha(0f);
        FrameLayout.LayoutParams ctLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        topInner.addView(compactTitle, ctLp);
        LinearLayout rightGroup = Ui.row(this);
        rightGroup.setGravity(Gravity.CENTER_VERTICAL);
        protocolPill = Ui.text(this, "—", 12, getColor(R.color.sub), false);
        protocolPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        protocolPill.setLetterSpacing(0.05f);
        Ui.stylePill(protocolPill, getColor(R.color.sub), getColor(R.color.line));
        protocolPill.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        rightGroup.addView(protocolPill);
        statusPill = Ui.text(this, "未连接", 12, getColor(R.color.sub), true);
        Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line));
        LinearLayout.LayoutParams pillLp = Ui.wrap();
        pillLp.setMarginStart(Ui.dp(this, 6));
        rightGroup.addView(statusPill, pillLp);
        FrameLayout.LayoutParams rgLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        topInner.addView(rightGroup, rgLp);
        top.addView(topInner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, Tokens.HEIGHT_TOP_BAR)));
        column.addView(top);
        topBar = top;

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        line.setAlpha(0f);
        column.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f))));
        navLine = line;

        // Geek telemetry strip: visible only in developer mode.
        telemetryBar = Ui.text(this, "", 12, getColor(R.color.sub), false);
        telemetryBar.setTypeface(Typeface.MONOSPACE);
        telemetryBar.setSingleLine(true);
        telemetryBar.setEllipsize(android.text.TextUtils.TruncateAt.END);
        telemetryBar.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 12), Ui.dp(this, 5));
        telemetryBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 2));
        column.addView(telemetryBar, tlp);

        pageHost = new FrameLayout(this);
        pages = new Page[]{new HomePage(this), new DevicePage(this), new ConnectPage(this), new SettingsPage(this)};
        for (int i = 0; i < pages.length; i++) {
            final int idx = i;
            View v = pages[i].view();
            v.setVisibility(i == tab ? View.VISIBLE : View.GONE);
            pageHost.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            pages[i].scrollView().setOnScrollChangeListener((view, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                if (tab == idx) updateHeader(scrollY);
            });
        }
        column.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating glass tab capsule
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundResource(R.drawable.shape_tab_bar);
        nav.setElevation(Ui.dp(this, 10));
        int navPad = Ui.dp(this, 6);
        nav.setPadding(navPad, navPad, navPad, navPad);
        navItems = new TextView[4];
        navIcons = new ImageView[4];
        navBoxes = new LinearLayout[4];
        for (int i = 0; i < 4; i++) {
            final int index = i;
            boolean selected = i == tab;
            int color = selected ? Ui.accentColor(this) : getColor(R.color.sub);
            LinearLayout item = Ui.column(this);
            item.setGravity(Gravity.CENTER);
            Tokens.pad(item, Tokens.SPACE_12, Tokens.SPACE_0, Tokens.SPACE_12, Tokens.SPACE_0);
            item.setMinimumWidth(Ui.dp(this, Tokens.WIDTH_TAB_ITEM));
            item.setMinimumHeight(Ui.dp(this, Tokens.HEIGHT_TAB_ITEM));
            item.setBackgroundResource(R.drawable.ripple_tab);
            ImageView icon = Ui.icon(this, TAB_ICONS[i], 24, color);
            icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
            item.addView(icon);
            TextView label = Ui.text(this, TAB_LABELS[i], 12, color, selected);
            label.setPadding(0, Ui.dp(this, 2), 0, 0);
            item.addView(label);
            bindTabItem(item, index);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.setMarginStart(i == 0 ? 0 : Ui.dp(this, 2));
            ilp.setMarginEnd(i == 3 ? 0 : Ui.dp(this, 2));
            nav.addView(item, ilp);
            navIcons[i] = icon;
            navItems[i] = label;
            navBoxes[i] = item;
        }
        navBar = nav;
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, Tokens.HEIGHT_TAB_BAR), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        navLp.bottomMargin = Ui.dp(this, 10);
        root.addView(nav, navLp);
        return root;
    }

    /**
     * Binds one bottom-bar item. Re-tapping the active tab short-circuits (no haptic,
     * no transition); other tabs haptic-click and switch without resetting scroll.
     */
    private void bindTabItem(View item, int index) {
        item.setClickable(true);
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            if (index == tab) return;
            v.performHapticFeedback(Tokens.HAPTIC_CLICK);
            showTab(index, false);
        });
        item.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (!view.isEnabled() || !Motion.enabled(view.getContext())) break;
                    view.animate().cancel();
                    view.animate().scaleX(0.965f).scaleY(0.965f)
                            .setDuration(Motion.DUR_PRESS).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (view.getScaleX() == 1f && view.getScaleY() == 1f) break;
                    view.animate().cancel();
                    if (Motion.enabled(view.getContext())) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(Motion.DUR_RELEASE)
                                .setInterpolator(Motion.pressInterpolator()).start();
                    } else {
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private void updateHeader(int scrollY) {
        float t = Math.max(0f, Math.min(1f, scrollY / 48f));
        if (compactTitle != null) compactTitle.setAlpha(t);
        if (navLine != null) navLine.setAlpha(t);
    }

    // ---- tab & chrome ------------------------------------------------------
    private void showTab(int index, boolean scrollTop) {
        if (index < 0 || index > 3) return;
        if (pages == null) return;
        try {
            boolean sameTab = index == tab;
            tab = index;
            for (int i = 0; i < pages.length; i++) {
                pages[i].view().setVisibility(i == index ? View.VISIBLE : View.GONE);
            }
            refreshChrome();
            if (index == TAB_CONNECT) rt.onPermissionsChanged();
            pages[index].refresh();
            if (scrollTop) {
                pages[index].scrollView().scrollTo(0, 0);
            }
            View shown = pages[index].view();
            shown.animate().cancel();
            if (sameTab || !Motion.enabled(this)) {
                // Active tab re-tap or system animations removed: jump straight to the end state.
                shown.setAlpha(1f);
                shown.setTranslationY(0f);
            } else {
                shown.setAlpha(0f);
                shown.setTranslationY(Tokens.space(this, Tokens.SPACE_8));
                shown.animate().alpha(1f).translationY(0f).setDuration(Motion.DUR_TAB)
                        .setInterpolator(Motion.interpolator()).start();
            }
            updateHeader(pages[index].scrollView().getScrollY());
        } catch (Throwable t) {
            PodApp.report(this, "showTab", t);
        }
    }

    /** Updates window-level colors, the header pill and tab bar tints. */
    private void refreshChrome() {
        if (rootView == null) return;
        try {
            refreshChromeInner();
        } catch (Throwable t) {
            PodApp.report(this, "refreshChrome", t);
        }
    }

    private void refreshChromeInner() {
        int bg = getColor(R.color.bg);
        Drawable background = buildAppBackground(bg);
        if (background != null) {
            rootView.setBackground(background);
            topBar.setBackground(Page.titleBoardBackground(this));
        } else {
            rootView.setBackgroundColor(bg);
            topBar.setBackgroundColor(bg);
        }
        navLine.setBackgroundColor(getColor(R.color.line));
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(getColor(R.color.tabBg));
        navBg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_FULL));
        navBg.setStroke(Math.max(1, Ui.dp(this, 0.5f)), getColor(R.color.glassStroke));
        navBar.setBackground(navBg);
        fitSystemBarsColors();
        PodRuntime.Connection c = rt.connection();
        String label = c == PodRuntime.Connection.CONNECTED ? "已连接"
                : c == PodRuntime.Connection.CONNECTING ? "连接中…" : "未连接";
        if (c == PodRuntime.Connection.CONNECTED) {
            // UNKNOWN / UNSUPPORTED / READ_ONLY never read out numbers on the top bar.
            boolean allowReadout = CapabilityMatrix.readout(
                    currentFamily(), CapabilityMatrix.Capability.BATTERY);
            if (allowReadout) {
                int batt = -1;
                try {
                    if (rt.thirdPartyMode()) {
                        batt = rt.thirdParty().battery;
                    } else if (rt.xiaomiMode()) {
                        PodRuntime.XiaomiState xs = rt.xiaomi();
                        if (xs.left >= 0) batt = xs.left;
                        if (xs.right >= 0) batt = batt < 0 ? xs.right : Math.min(batt, xs.right);
                        if (xs.caseLevel >= 0) batt = batt < 0 ? xs.caseLevel : Math.min(batt, xs.caseLevel);
                    } else {
                        batt = rt.state().headlineBattery();
                    }
                } catch (Throwable ignored) {
                }
                if (batt >= 0) label = "已连接 · " + batt + "%";
            }
        }
        if (!label.contentEquals(statusPill.getText())) statusPill.setText(label);
        if (c == PodRuntime.Connection.CONNECTED) {
            Ui.stylePill(statusPill, getColor(R.color.green), getColor(R.color.greenSoft));
        } else if (c == PodRuntime.Connection.CONNECTING) {
            Ui.stylePill(statusPill, getColor(R.color.warn), getColor(R.color.warnSoft));
        } else {
            Ui.stylePill(statusPill, getColor(R.color.sub), getColor(R.color.line));
        }
        compactTitle.setText(TAB_LABELS[tab]);
        compactTitle.setTextColor(getColor(R.color.text));
        int accent = Ui.accentColor(this);
        int accentSoft = Ui.accentSoftColor(this);
        if (brandBadge != null) {
            brandBadge.setTextColor(accent);
            GradientDrawable bb = new GradientDrawable();
            bb.setColor(accentSoft);
            bb.setCornerRadius(Ui.dp(this, Tokens.RADIUS_12));
            bb.setStroke(Math.max(1, Ui.dp(this, 0.5f)), getColor(R.color.glassStroke));
            brandBadge.setBackground(bb);
        }
        String proto = rt.thirdPartyMode() ? "BLE·GATT" : rt.xiaomiMode() ? "RCSP"
                : rt.isDemo() ? "DEMO" : rt.connection() == PodRuntime.Connection.DISCONNECTED && !rt.hasSavedDevice() ? "—" : "AACP";
        if (protocolPill != null) {
            // To-C header stays clean: protocol badge is a developer-mode detail.
            protocolPill.setVisibility(rt.developerMode() ? View.VISIBLE : View.GONE);
            protocolPill.setText(proto);
            Ui.stylePill(protocolPill, c == PodRuntime.Connection.CONNECTED ? accent : getColor(R.color.sub),
                    c == PodRuntime.Connection.CONNECTED ? accentSoft : getColor(R.color.line));
            protocolPill.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        }
        if (telemetryBar != null) {
            boolean dev = rt.developerMode();
            telemetryBar.setVisibility(dev ? View.VISIBLE : View.GONE);
            if (dev) {
                telemetryBar.setText(buildTelemetry());
                telemetryBar.setTextColor(getColor(R.color.sub));
                GradientDrawable tbg = new GradientDrawable();
                tbg.setColor((getColor(R.color.card) & 0x00FFFFFF) | 0xCC000000);
                tbg.setCornerRadius(Ui.dp(this, Tokens.RADIUS_12));
                tbg.setStroke(Math.max(1, Ui.dp(this, 0.5f)), getColor(R.color.glassStroke));
                telemetryBar.setBackground(tbg);
            }
        }
        for (int i = 0; i < navItems.length; i++) {
            boolean sel = i == tab;
            int color = sel ? accent : getColor(R.color.sub);
            navItems[i].setTextColor(color);
            navItems[i].setTypeface(Ui.font(sel ? Tokens.WEIGHT_SEMIBOLD : Tokens.WEIGHT_REGULAR));
            navIcons[i].setColorFilter(color);
            if (navBoxes != null && navBoxes[i] != null) {
                navBoxes[i].setBackground(Ui.rippleCapsule(this, sel ? accentSoft : 0x00000000, getColor(R.color.ripple)));
            }
        }
    }

    /** Monospace telemetry string shown under the top bar in developer mode. */
    private String buildTelemetry() {
        StringBuilder sb = new StringBuilder();
        PodRuntime.Connection c = rt.connection();
        sb.append(c == PodRuntime.Connection.CONNECTED ? "LINK:UP"
                : c == PodRuntime.Connection.CONNECTING ? "LINK:SYNC" : "LINK:DOWN");
        sb.append(" · ");
        if (rt.thirdPartyMode()) {
            PodRuntime.ThirdPartyState ts = rt.thirdParty();
            sb.append("GATT/").append(ts.brandKey.toUpperCase(Locale.ROOT));
            if (ts.battery >= 0) sb.append(" · BAT:").append(ts.battery).append('%');
            if (!ts.firmware.isEmpty()) sb.append(" · FW:").append(ts.firmware);
            if (!ts.gattConnected) sb.append(" · BLE:OFF");
        } else if (rt.xiaomiMode()) {
            PodRuntime.XiaomiState xs = rt.xiaomi();
            sb.append("RCSP");
            if (xs.hasBattery()) {
                sb.append(" · L:").append(levelPct(xs.left)).append(" R:").append(levelPct(xs.right))
                        .append(" C:").append(levelPct(xs.caseLevel));
            }
            if (xs.noiseMode >= 0) sb.append(" · ANC:").append(xs.noiseMode);
            if (xs.version != null && !xs.version.isEmpty()) sb.append(" · FW:").append(xs.version);
        } else {
            sb.append(rt.isDemo() ? "DEMO/AACP" : "AACP/L2CAP");
            Session.State st = rt.state();
            if (st.hasBattery()) {
                if (st.batterySingle != null) {
                    sb.append(" · BAT:").append(levelPct(st.batterySingle.level));
                } else {
                    sb.append(" · L:").append(st.batteryLeft == null ? "--" : st.batteryLeft.level + "%")
                            .append(" R:").append(st.batteryRight == null ? "--" : st.batteryRight.level + "%")
                            .append(" C:").append(st.batteryCase == null ? "--" : st.batteryCase.level + "%");
                }
            }
            if (st.firmwareVersion() != null && !st.firmwareVersion().isEmpty()) sb.append(" · FW:").append(st.firmwareVersion());
        }
        if (rt.heartRateEnabled()) {
            PodRuntime.HrState hr = rt.heartRate();
            if (hr != null) sb.append(" · HR:").append(hr.bpm > 0 ? hr.bpm + "bpm" : String.valueOf(hr.status));
        }
        sb.append(" · DEV:ON");
        return sb.toString();
    }

    private static String levelPct(int level) {
        return level >= 0 ? level + "%" : "--";
    }

    private void fitSystemBarsColors() {
        try {
            int bg = getColor(R.color.bg);
            getWindow().setStatusBarColor(barTopColor != 0 ? barTopColor : bg);
            getWindow().setNavigationBarColor(barBottomColor != 0 ? barBottomColor : bg);
        } catch (Throwable ignored) {
        }
    }

    /** Builds the configured app background; null means the default solid bg color. */
    private Drawable buildAppBackground(int bg) {
        barTopColor = bg;
        barBottomColor = bg;
        int style = rt.backgroundStyle();
        boolean night = Ui.isNight(this);
        if (style >= 1 && style <= 3 || style == 5) {
            int[][] light = {
                    {},
                    {0xFFEAF2FF, 0xFFF5F7FB, 0xFFE6F4F3},
                    {0xFFDCEBFF, 0xFFF0F6FF, 0xFFD9F3F1},
                    {0xFFFFE9E2, 0xFFF8ECFF, 0xFFE9E5FF},
                    {},
                    {0xFFE7F0FF, 0xFFF1EAFF, 0xFFE2FBF4},
            };
            int[][] dark = {
                    {},
                    {0xFF0B1220, 0xFF111214, 0xFF0A191B},
                    {0xFF071B2E, 0xFF0A1928, 0xFF062026},
                    {0xFF2A1322, 0xFF1A1226, 0xFF101322},
                    {},
                    {0xFF081426, 0xFF141029, 0xFF07201C},
            };
            int[] colors = night ? dark[style] : light[style];
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
            barTopColor = colors[0];
            barBottomColor = colors[2];
            return g;
        }
        if (style == 4) {
            Bitmap bmp = loadBackgroundBitmap(rt.backgroundUri());
            if (bmp != null) {
                barTopColor = bg;
                barBottomColor = bg;
                Drawable cover = new CoverDrawable(bmp);
                Drawable scrim = new ColorDrawable(night ? 0x99000000 : 0x66FFFFFF);
                return new LayerDrawable(new Drawable[]{cover, scrim});
            }
        }
        return null;
    }

    private Bitmap loadBackgroundBitmap(String uriStr) {
        if (uriStr == null || uriStr.isEmpty()) return null;
        if (bgBitmap != null && uriStr.equals(bgBitmapUri)) return bgBitmap;
        try {
            ContentResolver cr = getContentResolver();
            android.net.Uri uri = android.net.Uri.parse(uriStr);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = cr.openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp;
            try (InputStream in = cr.openInputStream(uri)) {
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp != null) {
                bgBitmap = bmp;
                bgBitmapUri = uriStr;
            }
            return bmp;
        } catch (Throwable t) {
            PodApp.report(this, "background image", t);
            return null;
        }
    }

    private static final class CoverDrawable extends Drawable {
        private final Bitmap bmp;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Rect src = new Rect();
        private final Rect dst = new Rect();

        CoverDrawable(Bitmap bmp) {
            this.bmp = bmp;
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            float bw = bmp.getWidth();
            float bh = bmp.getHeight();
            if (bw <= 0 || bh <= 0) return;
            float scale = Math.max(w / bw, h / bh);
            float sw = w / scale;
            float sh = h / scale;
            float left = (bw - sw) / 2f;
            float top = (bh - sh) / 2f;
            src.set((int) left, (int) top, (int) (left + sw), (int) (top + sh));
            dst.set(0, 0, w, h);
            canvas.drawBitmap(bmp, src, dst, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private void refreshCurrent() {
        if (pages == null || tab < 0 || tab >= pages.length) return;
        try {
            int curMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            int curAccent = rt.accent();
            String curBgKey = rt.backgroundStyle() + ":" + (rt.backgroundUri() == null ? "" : rt.backgroundUri());
            if (lastUiMode == -1) lastUiMode = curMode;
            if (lastAccent == -1) lastAccent = curAccent;
            if (lastBgKey.isEmpty()) lastBgKey = curBgKey;
            if (curMode != lastUiMode || curAccent != lastAccent || !curBgKey.equals(lastBgKey)) {
                lastUiMode = curMode;
                lastAccent = curAccent;
                lastBgKey = curBgKey;
                applySystemBars();
                refreshChrome();
                for (Page p : pages) p.themeChanged();
            }
            refreshChrome();
            pages[tab].refresh();
            updateHeader(pages[tab].scrollView().getScrollY());
        } catch (Throwable t) {
            PodApp.report(this, "refreshCurrent", t);
        }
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
        showTab(index, false);
    }

    @Override
    public void openDeviceTab(int index) {
        if (pages == null || pages.length < 2) return;
        showTab(TAB_DEVICE, true);
        if (pages[TAB_DEVICE] instanceof DevicePage) {
            ((DevicePage) pages[TAB_DEVICE]).setDeviceTab(index);
        }
    }

    @Override
    public void openDeviceSection(String id) {
        String section = id == null ? "" : id.trim();
        if (pages == null || pages.length < 2) {
            pendingRoute = normalizeRoute(ROUTE_CONTROL + "/" + (section.isEmpty() ? "common" : section));
            return;
        }
        showTab(TAB_DEVICE, true);
        if (pages[TAB_DEVICE] instanceof DevicePage) {
            ((DevicePage) pages[TAB_DEVICE]).setDeviceSection(section);
        }
    }

    @Override
    public void openSettingsSubpage(String id) {
        if (pages == null || pages.length < 4) return;
        showTab(TAB_SETTINGS, true);
        if (pages[TAB_SETTINGS] instanceof SettingsPage) {
            ((SettingsPage) pages[TAB_SETTINGS]).openSubpage(id);
        }
    }

    /** Resolves a route extra, or null when the intent carries no route at all. */
    private String resolveRoute(Intent intent) {
        if (intent == null || !intent.hasExtra("route")) return null;
        return normalizeRoute(intent.getStringExtra("route"));
    }

    /** Maps a semantic route to its canonical key; unknown values fall back to home. */
    private static String normalizeRoute(String raw) {
        if (raw == null) return ROUTE_HOME;
        String r = raw.trim();
        while (r.startsWith("/")) r = r.substring(1);
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        if (r.isEmpty()) return ROUTE_HOME;
        if (ROUTE_HOME.equals(r) || ROUTE_CONTROL.equals(r) || ROUTE_DEVICES.equals(r)
                || ROUTE_DEVICES_SCAN.equals(r) || ROUTE_SETTINGS.equals(r)) {
            return r;
        }
        if (r.startsWith(ROUTE_CONTROL + "/")) {
            String section = r.substring(ROUTE_CONTROL.length() + 1);
            if (isSingleSegment(section)) return ROUTE_CONTROL + "/" + section;
            return ROUTE_HOME;
        }
        if (r.startsWith(ROUTE_SETTINGS + "/")) {
            String sub = r.substring(ROUTE_SETTINGS.length() + 1);
            if (isSingleSegment(sub)) return ROUTE_SETTINGS + "/" + sub;
            return ROUTE_HOME;
        }
        return ROUTE_HOME;
    }

    private static boolean isSingleSegment(String s) {
        return s != null && !s.isEmpty() && s.indexOf('/') < 0;
    }

    private void applyPendingRoute() {
        String route = pendingRoute;
        pendingRoute = null;
        if (route == null) return;
        openRoute(route);
    }

    @Override
    public void openRoute(String route) {
        String r = normalizeRoute(route);
        if (pages == null) {
            pendingRoute = r;
            return;
        }
        if (r.startsWith(ROUTE_CONTROL + "/")) {
            openDeviceSection(r.substring(ROUTE_CONTROL.length() + 1));
            return;
        }
        if (r.startsWith(ROUTE_SETTINGS + "/")) {
            openSettingsSubpage(r.substring(ROUTE_SETTINGS.length() + 1));
            return;
        }
        switch (r) {
            case ROUTE_CONTROL:
                openDeviceSection("common");
                break;
            case ROUTE_DEVICES_SCAN:
                if (pages.length > TAB_CONNECT && pages[TAB_CONNECT] != null) {
                    showTab(TAB_CONNECT, true);
                    if (pages[TAB_CONNECT] instanceof ConnectPage) {
                        ((ConnectPage) pages[TAB_CONNECT]).requestScanOnNextShow();
                    }
                    pages[TAB_CONNECT].refresh();
                }
                break;
            case ROUTE_DEVICES:
                if (pages.length > TAB_CONNECT) showTab(TAB_CONNECT, true);
                break;
            case ROUTE_SETTINGS:
                if (pages.length > TAB_SETTINGS) {
                    showTab(TAB_SETTINGS, true);
                    if (pages[TAB_SETTINGS] instanceof SettingsPage) {
                        // Return to the settings hub (closes any open subpage).
                        ((SettingsPage) pages[TAB_SETTINGS]).openSubpage("hub");
                    }
                }
                break;
            case ROUTE_HOME:
            default:
                showTab(TAB_HOME, true);
                break;
        }
    }

    /** Family of the currently shown/connected device, used for top-bar readout gating. */
    private CapabilityMatrix.Family currentFamily() {
        try {
            if (rt == null) return CapabilityMatrix.Family.UNKNOWN;
            if (rt.thirdPartyMode()) return CapabilityMatrix.Family.THIRD_PARTY;
            if (rt.xiaomiMode()) return CapabilityMatrix.Family.XIAOMI;
            Session.State st = rt.state();
            if (st == null) return CapabilityMatrix.Family.UNKNOWN;
            Models.Model m = st.model();
            String kind = m == null || m.kind == null ? "" : m.kind;
            return CapabilityMatrix.Family.infer(st.name(), kind, st.modelNumber(),
                    false, false, false);
        } catch (Throwable ignored) {
            return CapabilityMatrix.Family.UNKNOWN;
        }
    }

    // ---- permissions & system pages ---------------------------------------
    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void requestCorePermissions() {
        String[] missing = Readiness.missingCorePermissions(this);
        if (missing.length == 0) {
            rt.onPermissionsChanged();
            refreshCurrent();
        } else {
            try {
                requestPermissions(missing, REQ_PERMISSIONS);
            } catch (Throwable t) {
                PodApp.report(this, "requestPermissions", t);
            }
        }
    }

    @Override
    public void requestHeadGesturePermissions() {
        List<String> missing = new ArrayList<>();
        for (String p : HEAD_GESTURE_PERMISSIONS) {
            if (!granted(p)) missing.add(p);
        }
        if (missing.isEmpty()) {
            if (rt != null) rt.onPermissionsChanged();
            refreshCurrent();
        } else {
            try {
                requestPermissions(missing.toArray(new String[0]), REQ_HEAD_GESTURE_PERMISSIONS);
            } catch (Throwable t) {
                PodApp.report(this, "requestHeadGesturePermissions", t);
            }
        }
    }

    private boolean tryStart(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private void openDetails() {
        tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private boolean tryStartComponent(String pkg, String cls) {
        try {
            Intent i = new Intent();
            i.setClassName(pkg, cls);
            return tryStart(i);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean tryVendorAutoStart(int pid) {
        if (PodRuntime.isHyperOs()) {
            if (tryStart(permissionEditor(pid))) return true;
            Intent auto = new Intent("miui.intent.action.OP_AUTO_START");
            auto.setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
            if (tryStart(auto)) return true;
        }
        if (PodRuntime.isColorOs()) {
            String[][] comps = {
                    {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
                    {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                    {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"},
                    {"com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"},
                    {"com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (PodRuntime.isHarmonyOs()) {
            String[][] comps = {
                    {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                    {"com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"},
                    {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                    {"com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (PodRuntime.isOriginOs()) {
            String[][] comps = {
                    {"com.iqoo.secure", "com.iqoo.secure.safeguard.PurviewTabActivity"},
                    {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
                    {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (tryStart(permissionEditor(pid))) return true;
        openDetails();
        return true;
    }

    private boolean tryVendorBackground() {
        if (PodRuntime.isColorOs()) {
            String[][] comps = {
                    {"com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"},
                    {"com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"},
                    {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (PodRuntime.isHarmonyOs()) {
            String[][] comps = {
                    {"com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"},
                    {"com.huawei.systemmanager", "com.huawei.systemmanager.power.ui.HwPowerManagerActivity"},
                    {"com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (PodRuntime.isOriginOs()) {
            String[][] comps = {
                    {"com.iqoo.secure", "com.iqoo.secure.safeguard.PurviewTabActivity"},
                    {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
            };
            for (String[] c : comps) if (tryStartComponent(c[0], c[1])) return true;
        }
        if (tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return true;
        openDetails();
        return true;
    }

    private Intent permissionEditor(int pid) {
        Intent intent = new Intent("miui.intent.action.APP_PERM_EDITOR");
        intent.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
        intent.putExtra("extra_pkgname", getPackageName());
        if (pid > 0) intent.putExtra("extra_pid", pid);
        return intent;
    }

    @Override
    public void exportDiagnostics() {
        try {
            Diag.collect(this, rt, report -> {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("TingLan diagnostics", report));
                    }
                    toast("诊断日志已复制到剪贴板");
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "听澜 TingLan 诊断日志");
                    send.putExtra(Intent.EXTRA_TEXT, report);
                    startActivity(Intent.createChooser(send, "分享诊断日志"));
                } catch (Throwable t) {
                    PodApp.report(this, "exportDiagnostics", t);
                    toast("诊断日志已生成，但无法打开分享面板（已尝试复制到剪贴板）");
                }
            });
        } catch (Throwable t) {
            PodApp.report(this, "exportDiagnostics.collect", t);
            toast("诊断日志生成失败");
        }
    }

    @Override
    public void openPage(String what, int pid) {
        String w = what == null ? "" : what;
        if ("autostart".equals(w)) {
            tryVendorAutoStart(pid);
            return;
        }
        if ("background".equals(w)) {
            tryVendorBackground();
            return;
        }
        if ("permissions".equals(w)) {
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
        if ("appnotify".equals(w)) {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            if (!tryStart(i)) openDetails();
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

    @Override
    public void requestPinWidget() {
        boolean ok = PodWidgets.requestPin(this);
        if (!ok) toast("当前桌面不支持一键添加小组件，请长按桌面手动添加");
    }

    @Override
    public void toast(String msg) {
        try {
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void pickBackgroundImage() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_PICK_BG);
        } catch (Throwable t) {
            PodApp.report(this, "pickBackgroundImage", t);
            toast("无法打开系统文件选择器");
        }
    }

    @Override
    public void exportHeartRateCsv() {
        try {
            String csv = rt.heartRateCsv();
            if (csv == null || csv.isEmpty()) {
                toast("暂无可导出的心率数据");
                return;
            }
            pendingHrCsv = csv;
            String name = "TingLan-heart-rate-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".csv";
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, REQ_EXPORT_HR);
        } catch (Throwable t) {
            PodApp.report(this, "exportHeartRateCsv", t);
            toast("无法打开文件选择器");
        }
    }

    @Override
    public void exportBackup() {
        try {
            pendingBackupJson = rt.backupJson();
            String name = "TingLan-backup-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".json";
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, REQ_EXPORT_BACKUP);
        } catch (Throwable t) {
            PodApp.report(this, "exportBackup", t);
            toast("无法打开文件选择器");
        }
    }

    @Override
    public void importBackup() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_IMPORT_BACKUP);
        } catch (Throwable t) {
            PodApp.report(this, "importBackup", t);
            toast("无法打开文件选择器");
        }
    }

    @Override
    public void exportHearingCsv(String csv) {
        try {
            if (csv == null || csv.isEmpty()) {
                toast("暂无可导出的听力记录");
                return;
            }
            pendingHearingCsv = csv;
            String name = "TingLan-hearing-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".csv";
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, REQ_EXPORT_HEARING);
        } catch (Throwable t) {
            PodApp.report(this, "exportHearingCsv", t);
            toast("无法打开文件选择器");
        }
    }

    @Override
    public void pickXiaomiFirmwareFile() {
        try {
            if (rt.xiaomiOtaBusy()) {
                toast("固件任务进行中，请稍候");
                return;
            }
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_PICK_XIAOMI_FIRMWARE);
        } catch (Throwable t) {
            PodApp.report(this, "pickXiaomiFirmwareFile", t);
            toast("无法打开文件选择器");
        }
    }

    @Override
    public void syncHeartRateToHealthConnect() {
        try {
            if (Build.VERSION.SDK_INT < 34) {
                toast("需要 Android 14+ 系统内置 Health Connect");
                return;
            }
            if (!HealthConnectWriter.available(this)) {
                toast("当前系统未提供 Health Connect");
                return;
            }
            if (!HealthConnectWriter.hasPermission(this)) {
                pendingHcSync = true;
                requestPermissions(new String[]{HealthConnectWriter.WRITE_HEART_RATE}, REQ_HC_PERMS);
                return;
            }
            doSyncHealthConnect();
        } catch (Throwable t) {
            PodApp.report(this, "syncHeartRateToHealthConnect", t);
            toast("同步到 Health Connect 失败");
        }
    }

    private boolean hasBleScanPermissions() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void chooseBleHeartRateDevice() {
        try {
            if (!hasBleScanPermissions()) {
                pendingBleHrPicker = true;
                toast("请先授予蓝牙扫描与位置权限");
                requestCorePermissions();
                return;
            }
            if (!rt.isBluetoothEnabled()) {
                toast("蓝牙未开启，请先打开系统蓝牙");
                return;
            }
            final AlertDialog scanning = new AlertDialog.Builder(this)
                    .setTitle("扫描 BLE 心率设备")
                    .setMessage("正在扫描标准心率服务（0x180D）与 Beats / Powerbeats 设备…")
                    .setCancelable(false)
                    .create();
            scanning.show();
            BleHeartRateClient.scanCandidates(this, 6000, new BleHeartRateClient.ScanListener() {
                @Override
                public void onFinished(final List<BleHeartRateClient.Candidate> list) {
                    try {
                        if (scanning.isShowing()) scanning.dismiss();
                    } catch (Throwable ignored) {
                    }
                    showBleHeartRatePicker(list);
                }

                @Override
                public void onError(final String message) {
                    try {
                        if (scanning.isShowing()) scanning.dismiss();
                    } catch (Throwable ignored) {
                    }
                    toast(message == null || message.isEmpty() ? "BLE 扫描失败" : message);
                }
            });
        } catch (Throwable t) {
            PodApp.report(this, "chooseBleHeartRateDevice", t);
            toast("无法扫描 BLE 心率设备");
        }
    }

    private void showBleHeartRatePicker(final List<BleHeartRateClient.Candidate> list) {
        final List<BleHeartRateClient.Candidate> found = list == null ? new ArrayList<>() : list;
        final List<String> labels = new ArrayList<>();
        labels.add("自动（Powerbeats HR 等 Beats 设备）");
        for (BleHeartRateClient.Candidate c : found) {
            labels.add(c.displayName() + " · " + c.address() + "  RSSI " + c.rssi());
        }
        new AlertDialog.Builder(this)
                .setTitle("选择 BLE 心率设备（发现 " + found.size() + " 个）")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    try {
                        if (which == 0) {
                            rt.clearGenericBleHeartRateDevice();
                            toast("已恢复自动发现（Powerbeats HR）");
                        } else if (which - 1 < found.size()) {
                            BleHeartRateClient.Candidate c = found.get(which - 1);
                            rt.setGenericBleHeartRateDevice(c.address(), c.displayName());
                            toast("已选择 BLE 心率设备：" + c.displayName());
                        }
                        refreshCurrent();
                    } catch (Throwable t) {
                        PodApp.report(this, "bleHrPick", t);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doSyncHealthConnect() {
        if (rt.heartRateSamplesForExport().isEmpty()) {
            toast("没有可同步的心率样本");
            return;
        }
        toast("正在同步到 Health Connect…");
        rt.syncHeartRateToHealthConnect((ok, message) -> runOnUiThread(() -> toast(message)));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        try {
            if (requestCode == REQ_EXPORT_HR) {
                final String csv = pendingHrCsv;
                pendingHrCsv = null;
                if (resultCode == RESULT_OK && data != null && data.getData() != null && csv != null) {
                    final Uri uri = data.getData();
                    new Thread(() -> {
                        boolean ok = false;
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(csv.getBytes(StandardCharsets.UTF_8));
                                os.flush();
                                ok = true;
                            }
                        } catch (Throwable t) {
                            PodApp.report(MainActivity.this, "hrExportWrite", t);
                        }
                        final boolean done = ok;
                        runOnUiThread(() -> toast(done ? "心率 CSV 已导出" : "心率 CSV 导出失败"));
                    }, "hr-export").start();
                }
            } else if (requestCode == REQ_EXPORT_BACKUP) {
                final String json = pendingBackupJson;
                pendingBackupJson = null;
                if (resultCode == RESULT_OK && data != null && data.getData() != null && json != null) {
                    final Uri uri = data.getData();
                    new Thread(() -> {
                        boolean ok = false;
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(json.getBytes(StandardCharsets.UTF_8));
                                os.flush();
                                ok = true;
                            }
                        } catch (Throwable t) {
                            PodApp.report(MainActivity.this, "backupExportWrite", t);
                        }
                        final boolean done = ok;
                        runOnUiThread(() -> toast(done ? "备份已导出（不含密钥/地址）" : "备份导出失败"));
                    }, "backup-export").start();
                }
            } else if (requestCode == REQ_IMPORT_BACKUP) {
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    final Uri uri = data.getData();
                    new Thread(() -> {
                        boolean ok = false;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            if (in != null) {
                                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = in.read(buf)) > 0) {
                                    bos.write(buf, 0, n);
                                    if (bos.size() > 2 * 1024 * 1024) throw new IllegalStateException("备份文件过大");
                                }
                                ok = rt.importBackupJson(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                            }
                        } catch (Throwable t) {
                            PodApp.report(MainActivity.this, "backupImportRead", t);
                        }
                        final boolean done = ok;
                        runOnUiThread(() -> {
                            toast(done ? "备份已导入并合并；配对密钥/地址未变更" : "备份文件无效，未修改现有数据");
                            refreshCurrent();
                        });
                    }, "backup-import").start();
                }
            } else if (requestCode == REQ_EXPORT_HEARING) {
                final String csv = pendingHearingCsv;
                pendingHearingCsv = null;
                if (resultCode == RESULT_OK && data != null && data.getData() != null && csv != null) {
                    final Uri uri = data.getData();
                    new Thread(() -> {
                        boolean ok = false;
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(csv.getBytes(StandardCharsets.UTF_8));
                                os.flush();
                                ok = true;
                            }
                        } catch (Throwable t) {
                            PodApp.report(MainActivity.this, "hearingCsvWrite", t);
                        }
                        final boolean done = ok;
                        runOnUiThread(() -> toast(done ? "听力记录 CSV 已导出" : "听力记录 CSV 导出失败"));
                    }, "hearing-export").start();
                }
            } else if (requestCode == REQ_PICK_XIAOMI_FIRMWARE) {
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    final Uri uri = data.getData();
                    String seg = uri.getLastPathSegment();
                    if (seg != null && seg.contains("/")) seg = seg.substring(seg.lastIndexOf('/') + 1);
                    final String displayName = seg == null || seg.trim().isEmpty() ? "本机固件文件" : seg.trim();
                    final File target = rt.newXiaomiManualFile();
                    new Thread(() -> {
                        boolean ok = false;
                        String error = null;
                        try (InputStream in = getContentResolver().openInputStream(uri);
                             FileOutputStream out = new FileOutputStream(target)) {
                            if (in == null) throw new java.io.IOException("无法读取文件");
                            byte[] buf = new byte[16384];
                            int n;
                            long total = 0;
                            while ((n = in.read(buf)) > 0) {
                                total += n;
                                if (total > XiaomiOta.MAX_FIRMWARE_BYTES) {
                                    throw new java.io.IOException("固件文件超过 64 MB 上限");
                                }
                                out.write(buf, 0, n);
                            }
                            out.flush();
                            if (total <= 0) throw new java.io.IOException("固件文件为空");
                            ok = rt.stageXiaomiFirmware(target, displayName);
                            if (!ok) error = rt.xiaomiOtaError();
                        } catch (Throwable t) {
                            error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        }
                        if (!ok && target.exists()) {
                            // Self-created cache temp file on failed read/stage.
                            //noinspection ResultOfMethodCallIgnored
                            try { target.delete(); } catch (Throwable ignored) {
                            }
                        }
                        final boolean done = ok;
                        final String err = error;
                        runOnUiThread(() -> {
                            if (done) {
                                toast(rt.xiaomiStagedVerified()
                                        ? "固件已选择并通过目录 MD5 校验"
                                        : "已选择固件文件（未匹配目录 MD5，请确认来源可信）");
                            } else {
                                toast("无法读取固件文件" + (err == null || err.isEmpty() ? "" : "：" + err));
                            }
                            refreshCurrent();
                        });
                    }, "xiaomi-firmware-pick").start();
                }
            } else if (requestCode == REQ_PICK_BG) {
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    android.net.Uri uri = data.getData();
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Throwable ignored) {
                    }
                    rt.setBackgroundUri(uri.toString());
                    rt.setBackgroundStyle(4);
                }
                refreshCurrent();
            }
        } catch (Throwable t) {
            PodApp.report(this, "onActivityResult", t);
        }
    }

    // ---- dialogs -----------------------------------------------------------
    @Override
    public void showRenameDialog(String current) {
        try {
            showRenameDialogInner(current);
        } catch (Throwable t) {
            PodApp.report(this, "showRenameDialog", t);
        }
    }

    private void showRenameDialogInner(String current) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setText(current == null ? "" : current);
        input.setSelection(input.getText().length());
        int pad = Ui.dp(this, 20);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("重命名耳机")
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> rt.rename(input.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        styleDialog(dialog);
    }

    private void styleDialog(AlertDialog dialog) {
        try {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void showLogDialog() {
        rt.packetLog(200, entries -> {
            try {
                showLogDialogInner(entries);
            } catch (Throwable t) {
                PodApp.report(this, "showLogDialog", t);
            }
        });
    }

    private void showLogDialogInner(java.util.List<Session.LogEntry> entries) {
        {
            if (isFinishing() || isDestroyed()) return;
            StringBuilder sb = new StringBuilder();
            String crash = PodApp.readCrash(this);
            if (crash != null && !crash.trim().isEmpty()) {
                sb.append("== 崩溃日志 ==\n").append(crash.trim()).append("\n\n== 数据包日志 ==\n");
            }
            for (Session.LogEntry e : entries) {
                sb.append(e.outgoing ? "→ " : "← ").append(e.hex).append('\n');
            }
            final String logText = sb.toString();
            TextView tv = Ui.text(this, logText.isEmpty() ? "暂无日志" : logText, 12, getColor(R.color.sub), false);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            int pad = Ui.dp(this, 20);
            ScrollView sv = new ScrollView(this);
            sv.setPadding(pad, pad / 2, pad, 0);
            sv.addView(tv);
            try {
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle("日志")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .setNeutralButton("复制", (d, w) -> {
                            try {
                                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("TingLan log", logText));
                                toast("已复制");
                            } catch (Throwable ignored) {
                            }
                        })
                        .create();
                dialog.show();
                styleDialog(dialog);
            } catch (Throwable ignored) {
                // activity went away before the log arrived
            }
        }
    }
}
