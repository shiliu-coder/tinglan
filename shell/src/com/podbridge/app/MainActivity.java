package com.podbridge.app;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The whole Android shell: a WebView that hosts the bundled web UI (served
 * from assets under a virtual https origin) plus a small JavaScript bridge
 * exposing Bluetooth, notifications, media keys and HyperOS settings pages.
 *
 * The protocol logic lives in Rust compiled to WebAssembly (`assets/core.wasm`).
 */
public final class MainActivity extends Activity implements PodEngine.Host {
    private static final String TAG = "PodBridge";
    private static final String HOST = "podbridge.local";
    private static final String ORIGIN = "https://" + HOST + "/";
    static final String VERSION = "0.1.0";
    private static final int REQ_PERMISSIONS = 41;
    private static final String PREFS = "podbridge";

    private WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final L2capClient client = new L2capClient();
    private final BleProximity ble = new BleProximity();
    private volatile long connectGeneration = 0;
    private PhoneStateListener phoneStateListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PodNotify.ensureChannel(this);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setBackgroundColor(0xFFF2F2F7);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.d(TAG, "js: " + m.message() + " @" + m.lineNumber());
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "PodAndroid");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return !req.getUrl().toString().startsWith(ORIGIN);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri uri = req.getUrl();
                if (!HOST.equals(uri.getHost())) return null;
                String path = uri.getPath() == null ? "/" : uri.getPath();
                if (path.contains("..")) return emptyResponse();
                try {
                    // Assets are packaged straight from web/: index.html sits at
                    // the root of the APK's assets directory.
                    String asset = "/".equals(path) ? "index.html" : path.substring(1);
                    String mime = mimeFor(asset);
                    InputStream in = getAssets().open(asset);
                    String encoding = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") ? "UTF-8" : null;
                    return new WebResourceResponse(mime, encoding, in);
                } catch (IOException e) {
                    return emptyResponse();
                }
            }
        });
        setContentView(web);
        PodEngine.attach(this);
        web.loadUrl(ORIGIN + "index.html");
    }

    /** PodEngine.Host: runs script in the page on the UI thread. */
    @Override
    public void eval(String js) {
        evaluateJs(js);
    }

    private static WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", null, new ByteArrayInputStream(new byte[0]));
    }

    private static String mimeFor(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerCallListener();
        emitJs("onResume");
    }

    /** Pushes call state changes (0 idle, 1 ringing, 2 off-hook) to the UI for head gestures. */
    @SuppressWarnings("deprecation")
    private void registerCallListener() {
        if (phoneStateListener != null) return;
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
        TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        if (tm == null) return;
        try {
            phoneStateListener = new PhoneStateListener() {
                @Override
                public void onCallStateChanged(int state, String phoneNumber) {
                    emitJs("onCallState", String.valueOf(mapCallState(state)));
                }
            };
            tm.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE);
        } catch (Exception e) {
            Log.w(TAG, "call listener: " + e);
            phoneStateListener = null;
        }
    }

    @SuppressWarnings("deprecation")
    private void unregisterCallListener() {
        PhoneStateListener listener = phoneStateListener;
        phoneStateListener = null;
        if (listener == null) return;
        try {
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) tm.listen(listener, PhoneStateListener.LISTEN_NONE);
        } catch (Exception ignored) {
        }
    }

    private static int mapCallState(int state) {
        if (state == TelephonyManager.CALL_STATE_RINGING) return 1;
        if (state == TelephonyManager.CALL_STATE_OFFHOOK) return 2;
        return 0;
    }

    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("(window.__podHandleBack && window.__podHandleBack()) ? true : false", value -> {
            if ("true".equals(value)) return;
            // While the foreground service is keeping the connection alive, going
            // back should background the app rather than tear the session down.
            if (PodService.isRunning()) {
                moveTaskToBack(true);
            } else {
                MainActivity.super.onBackPressed();
            }
        });
    }

    @Override
    protected void onDestroy() {
        connectGeneration++;
        PodEngine.detach(this);
        PodService.stop(this);
        unregisterCallListener();
        client.close();
        ble.stop();
        PodNotify.clear(this);
        if (web != null) {
            try {
                web.removeJavascriptInterface("PodAndroid");
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            registerCallListener();
            emitJs("onPermissions");
        }
    }

    private BluetoothAdapter adapter() {
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    private void evaluateJs(String js) {
        main.post(() -> {
            if (web != null) web.evaluateJavascript(js, null);
        });
    }

    /** Calls `window.__podNative.<fn>(args…)`; every argument is already JSON-encoded. */
    private void emitJs(String fn, String... jsonArgs) {
        StringBuilder sb = new StringBuilder("window.__podNative&&window.__podNative.").append(fn)
                .append("&&window.__podNative.").append(fn).append('(');
        for (int i = 0; i < jsonArgs.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(jsonArgs[i]);
        }
        sb.append(')');
        evaluateJs(sb.toString());
    }

    private boolean hasNotificationAccess() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean batteryIgnored() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isHyperOs() {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        if (maker.equals("xiaomi") || maker.equals("redmi")) return true;
        String inc = Build.VERSION.INCREMENTAL == null ? "" : Build.VERSION.INCREMENTAL.toLowerCase(Locale.ROOT);
        return inc.contains("hyperos") || inc.contains("miui");
    }

    private boolean isAirpods(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("airpods") || n.contains("beats") || n.contains("powerbeats");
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

    private void openSettingsPage(String what, int pid) {
        String w = what == null ? "" : what;
        if ("autostart".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            Intent auto = new Intent("miui.intent.action.OP_AUTO_START");
            auto.setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
            if (tryStart(auto)) return;
            openDetails();
            return;
        }
        if ("bluetooth".equals(w)) {
            if (!tryStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) openDetails();
            return;
        }
        if ("overlay".equals(w)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", getPackageName(), null));
            if (!tryStart(i)) openDetails();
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
        if ("hyperos".equals(w)) {
            if (tryStart(permissionEditor(pid))) return;
            if (tryStart(permissionEditor(0))) return;
            openDetails();
            return;
        }
        openDetails();
    }

    private Intent permissionEditor(int pid) {
        Intent intent = new Intent("miui.intent.action.APP_PERM_EDITOR");
        intent.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
        intent.putExtra("extra_pkgname", getPackageName());
        if (pid > 0) intent.putExtra("extra_pid", pid);
        return intent;
    }

    // ---- JS bridge ---------------------------------------------------------

    public final class Bridge {
        @JavascriptInterface
        public String appVersion() {
            return VERSION;
        }

        @JavascriptInterface
        public String platformInfo() {
            JSONObject o = new JSONObject();
            try {
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("release", Build.VERSION.RELEASE);
                o.put("manufacturer", Build.MANUFACTURER == null ? "" : Build.MANUFACTURER);
                o.put("model", Build.MODEL == null ? "" : Build.MODEL);
                o.put("hyperos", isHyperOs());
                BluetoothAdapter bt = adapter();
                o.put("bluetooth", bt != null && bt.isEnabled());
                o.put("overlay", Settings.canDrawOverlays(MainActivity.this));
                o.put("notificationAccess", hasNotificationAccess());
                o.put("batteryIgnored", batteryIgnored());
            } catch (Exception e) {
                Log.w(TAG, "platformInfo: " + e);
            }
            return o.toString();
        }

        @JavascriptInterface
        public boolean hasPermission(String name) {
            return checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface
        public void requestPermissions() {
            runOnUiThread(() -> {
                String[] wanted = new String[]{
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.READ_PHONE_STATE,
                        Manifest.permission.ANSWER_PHONE_CALLS,
                };
                List<String> missing = new ArrayList<>();
                for (String p : wanted) {
                    if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
                }
                if (missing.isEmpty()) {
                    emitJs("onPermissions");
                } else {
                    MainActivity.this.requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
                }
            });
        }

        @JavascriptInterface
        public String bondedDevices() {
            JSONArray arr = new JSONArray();
            try {
                BluetoothAdapter adapter = adapter();
                if (adapter == null) return "[]";
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return "[]";
                List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
                devices.sort((a, b) -> {
                    boolean pa = isAirpods(a.getName());
                    boolean pb = isAirpods(b.getName());
                    if (pa != pb) return pa ? -1 : 1;
                    String na = a.getName() == null ? "" : a.getName();
                    String nb = b.getName() == null ? "" : b.getName();
                    return na.compareToIgnoreCase(nb);
                });
                for (BluetoothDevice d : devices) {
                    JSONObject o = new JSONObject();
                    o.put("name", d.getName() == null ? d.getAddress() : d.getName());
                    o.put("address", d.getAddress());
                    o.put("airpods", isAirpods(d.getName()));
                    arr.put(o);
                }
            } catch (Exception e) {
                Log.w(TAG, "bondedDevices: " + e);
            }
            return arr.toString();
        }

        @JavascriptInterface
        public void connect(String address) {
            runOnUiThread(() -> {
                BluetoothAdapter adapter = adapter();
                if (adapter == null || !adapter.isEnabled()) {
                    emitJs("onClosed", JSONObject.quote("蓝牙未开启"));
                    return;
                }
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    emitJs("onClosed", JSONObject.quote("缺少蓝牙连接权限"));
                    return;
                }
                if (address == null || address.isEmpty()) {
                    emitJs("onClosed", JSONObject.quote("设备地址为空"));
                    return;
                }
                final long generation = ++connectGeneration;
                client.close();
                client.open(adapter, address, new L2capClient.Listener() {
                    @Override
                    public void onOpen() {
                        if (generation == connectGeneration) emitJs("onOpen");
                    }

                    @Override
                    public void onPacket(byte[] data) {
                        if (generation == connectGeneration) emitJs("onPacket", JSONObject.quote(toHex(data)));
                    }

                    @Override
                    public void onClosed(String reason) {
                        if (generation == connectGeneration) emitJs("onClosed", JSONObject.quote(reason));
                    }
                });
            });
        }

        @JavascriptInterface
        public void send(String hex) {
            byte[] data = hexToBytes(hex);
            if (data != null) client.send(data);
        }

        @JavascriptInterface
        public void disconnect() {
            runOnUiThread(() -> {
                connectGeneration++;
                client.close();
                ble.stop();
                PodNotify.clear(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void startScan() {
            runOnUiThread(() -> {
                BluetoothAdapter adapter = adapter();
                if (adapter == null || !adapter.isEnabled()) return;
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return;
                ble.start(adapter, (advHex, address, rssi) -> emitJs("onProximity", JSONObject.quote(advHex), JSONObject.quote(address), String.valueOf(rssi)));
            });
        }

        @JavascriptInterface
        public void stopScan() {
            runOnUiThread(ble::stop);
        }

        @JavascriptInterface
        public void showPopup(String json) {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(MainActivity.this, PopupActivity.class);
                    intent.putExtra("json", json);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(intent);
                } catch (Exception e) {
                    Log.w(TAG, "popup failed: " + e);
                }
            });
        }

        @JavascriptInterface
        public void notifyState(String title, String text) {
            PodNotify.show(MainActivity.this, title == null ? "PodBridge" : title, text == null ? "" : text);
        }

        @JavascriptInterface
        public void clearNotification() {
            PodNotify.clear(MainActivity.this);
        }

        /** Starts or stops the foreground service that keeps the process alive. */
        @JavascriptInterface
        public void keepAlive(boolean on) {
            if (on) PodService.ensureRunning(MainActivity.this);
            else PodService.stop(MainActivity.this);
        }

        @JavascriptInterface
        public void alert(String title, String text) {
            PodNotify.alert(MainActivity.this, title == null ? "PodBridge" : title, text == null ? "" : text);
        }

        @JavascriptInterface
        public void media(String action) {
            MediaKeys.handle(MainActivity.this, action);
        }

        @JavascriptInterface
        public String getPref(String key) {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            return p.getString(key, null);
        }

        @JavascriptInterface
        public void setPref(String key, String value) {
            if (key == null) return;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(key, value).apply();
        }

        @JavascriptInterface
        public void removePref(String key) {
            if (key == null) return;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(key).apply();
        }

        @JavascriptInterface
        public boolean callAction(String action) {
            try {
                if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false;
                TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
                if (tm == null) return false;
                if ("answer".equals(action)) {
                    tm.acceptRingingCall();
                    return true;
                }
                if ("decline".equals(action) && Build.VERSION.SDK_INT >= 28) {
                    return tm.endCall();
                }
            } catch (Exception e) {
                Log.w(TAG, "callAction: " + e);
            }
            return false;
        }

        @JavascriptInterface
        public void openPage(String what, int pid) {
            runOnUiThread(() -> openSettingsPage(what, pid));
        }
    }

    // ---- hex helpers -------------------------------------------------------

    static String toHex(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString().toUpperCase(Locale.ROOT);
    }

    static byte[] hexToBytes(String hex) {
        if (hex == null || (hex.length() & 1) != 0) return null;
        int n = hex.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
