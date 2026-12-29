package com.podbridge.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.podbridge.app.core.UpdateFeed;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-app updates from GitHub Releases.
 *
 * Flow: check https://api.github.com/repos/shiliu-coder/tinglan/releases/latest
 * → compare dotted versions → download the APK over HTTPS to the app-specific
 * external Download dir with progress → verify SHA-256 (GitHub asset digest),
 * package name, versionCode and signing certificate against the installed app
 * → expose the single verified file through the non-exported read-only
 * UpdateFileProvider → launch the system package installer. Android always
 * requires the user to confirm installation; silent install is not attempted.
 *
 * Direct streaming is used instead of DownloadManager so progress/verification
 * are fully app-controlled and do not depend on the system network being marked
 * VALIDATED (which fails on offline/emulator networks).
 */
public final class AppUpdater {
    private static final String TAG = "TingLan";
    public static final String RELEASE_API = "https://api.github.com/repos/shiliu-coder/tinglan/releases/latest";
    private static final String FILE_NAME = UpdateFileProvider.APK_NAME;
    private static final long AUTO_CHECK_INTERVAL_MS = 30L * 60L * 1000L;
    private static final long MAX_APK_BYTES = 200L * 1024L * 1024L;
    private static final String PREFS = PodRuntime.PREFS;
    private static final String KEY_AUTO_CHECK = "update.autoCheck";
    private static final String KEY_AUTO_DOWNLOAD = "update.autoDownload";
    private static final String KEY_WIFI_ONLY = "update.wifiOnly";
    private static final String KEY_LAST_CHECK = "update.lastCheckAt";
    private static final String KEY_RELEASE_JSON = "update.releaseJson";
    private static final String KEY_PENDING_VERSION = "update.pendingVersion";
    private static final String KEY_PENDING_SHA = "update.pendingSha";
    private static final String KEY_PENDING_ASSET = "update.pendingAsset";
    private static final String KEY_PENDING_URL = "update.pendingUrl";
    private static final String KEY_READY = "update.ready";

    public interface Listener {
        void onUpdateStateChanged();
    }

    public static final class State {
        public final String currentVersion;
        public final String latestVersion;
        public final String releaseNotes;
        public final String releaseUrl;
        public final String assetName;
        public final long assetSize;
        public final String error;
        public final boolean checking;
        public final boolean downloading;
        public final boolean hasUpdate;
        public final boolean readyToInstall;
        public final boolean canInstallPackages;
        public final int progress;
        public final long lastCheckAt;

        State(String currentVersion, String latestVersion, String releaseNotes, String releaseUrl,
              String assetName, long assetSize, String error, boolean checking, boolean downloading,
              boolean hasUpdate, boolean readyToInstall, boolean canInstallPackages, int progress,
              long lastCheckAt) {
            this.currentVersion = currentVersion == null ? "" : currentVersion;
            this.latestVersion = latestVersion == null ? "" : latestVersion;
            this.releaseNotes = releaseNotes == null ? "" : releaseNotes;
            this.releaseUrl = releaseUrl == null ? "" : releaseUrl;
            this.assetName = assetName == null ? "" : assetName;
            this.assetSize = assetSize;
            this.error = error == null ? "" : error;
            this.checking = checking;
            this.downloading = downloading;
            this.hasUpdate = hasUpdate;
            this.readyToInstall = readyToInstall;
            this.canInstallPackages = canInstallPackages;
            this.progress = progress;
            this.lastCheckAt = lastCheckAt;
        }
    }

    private static AppUpdater instance;
    private static volatile String debugFeedUrl;

    /** Debug builds only (adb --es updateFeed <url>): point the feed at a local server. */
    public static void setDebugFeedUrl(String url) {
        debugFeedUrl = url;
    }

    public static synchronized AppUpdater get(Context context) {
        if (instance == null) instance = new AppUpdater(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tinglan-update");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService downloadExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tinglan-update-dl");
        t.setDaemon(true);
        return t;
    });
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Object dlLock = new Object();
    private volatile State snap;

    private volatile boolean checking;
    private volatile boolean downloading;
    private volatile boolean hasUpdate;
    private volatile boolean ready;
    private volatile String latestVersion = "";
    private volatile String releaseNotes = "";
    private volatile String releaseUrl = "";
    private volatile String assetName = "";
    private volatile String assetUrl = "";
    private volatile long assetSize;
    private volatile String expectedSha = "";
    private volatile String error = "";
    private volatile int progress = -1;
    private volatile long lastCheckAt;
    private volatile String pendingVersion = "";
    private volatile long downloadedBytes;
    private volatile HttpURLConnection activeDownloadConn;

    private AppUpdater(Context ctx) {
        this.app = ctx;
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        lastCheckAt = prefs.getLong(KEY_LAST_CHECK, 0);
        ready = prefs.getBoolean(KEY_READY, false);
        pendingVersion = prefs.getString(KEY_PENDING_VERSION, "");
        expectedSha = prefs.getString(KEY_PENDING_SHA, "");
        assetName = prefs.getString(KEY_PENDING_ASSET, "");
        assetUrl = prefs.getString(KEY_PENDING_URL, "");
        restoreRelease(prefs.getString(KEY_RELEASE_JSON, ""));
        if (ready) {
            File f = downloadFile();
            boolean stale = !hasUpdate
                    || UpdateFeed.compareVersions(currentVersionName(), pendingVersion) >= 0
                    || f == null || !f.isFile() || f.length() <= 0;
            if (stale) clearReady();
        }
        snap = buildState();
    }

    private void restoreRelease(String json) {
        if (json == null || json.isEmpty()) return;
        UpdateFeed.Release r = UpdateFeed.parseRelease(json);
        if (r == null) return;
        String cur = currentVersionName();
        latestVersion = r.version();
        releaseNotes = r.notes;
        releaseUrl = r.htmlUrl;
        hasUpdate = UpdateFeed.isNewer(cur, r);
        UpdateFeed.Asset a = UpdateFeed.pickApk(r);
        if (a != null) {
            if (assetName.isEmpty()) {
                assetName = a.name;
                assetSize = a.size;
                assetUrl = a.url;
            }
            if (!ready) expectedSha = a.sha256() == null ? "" : a.sha256();
        }
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public State state() {
        State s = snap;
        return s != null ? s : buildState();
    }

    private State buildState() {
        return new State(currentVersionName(), latestVersion, releaseNotes, releaseUrl, assetName, assetSize,
                error, checking, downloading, hasUpdate, ready, canInstallPackages(), progress, lastCheckAt);
    }

    private void publish() {
        snap = buildState();
        main.post(() -> {
            for (Listener l : listeners) {
                try {
                    l.onUpdateStateChanged();
                } catch (Throwable t) {
                    Log.w(TAG, "update listener: " + t);
                }
            }
        });
    }

    private void diag(String msg) {
        try {
            PodRuntime rt = PodRuntime.peek();
            if (rt != null) rt.diag("update: " + msg);
        } catch (Throwable ignored) {
        }
    }

    private boolean isDebuggable() {
        try {
            return (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public String currentVersionName() {
        try {
            String v = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    private long currentVersionCode() {
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    public boolean canInstallPackages() {
        try {
            if (Build.VERSION.SDK_INT >= 26) return app.getPackageManager().canRequestPackageInstalls();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean autoCheck() {
        return prefs.getBoolean(KEY_AUTO_CHECK, true);
    }

    public void setAutoCheck(boolean v) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, v).apply();
        publish();
    }

    public boolean autoDownload() {
        return prefs.getBoolean(KEY_AUTO_DOWNLOAD, true);
    }

    public void setAutoDownload(boolean v) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD, v).apply();
        publish();
    }

    public boolean wifiOnly() {
        return prefs.getBoolean(KEY_WIFI_ONLY, true);
    }

    public void setWifiOnly(boolean v) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, v).apply();
        publish();
    }

    private boolean isWifiConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean offline() {
        return PodRuntime.offlineEnabled(app);
    }

    /** Called when the offline switch turns on/off; an active download is paused. */
    public void onOfflineChanged() {
        if (!offline()) return;
        boolean cancel = false;
        synchronized (dlLock) {
            if (downloading) {
                downloading = false;
                progress = -1;
                error = "离线模式已开启，已暂停下载";
                cancel = true;
            }
        }
        if (cancel) {
            HttpURLConnection c = activeDownloadConn;
            if (c != null) {
                try { c.disconnect(); } catch (Throwable ignored) {}
            }
            prefs.edit().putBoolean(KEY_READY, false).apply();
            publish();
        }
    }

    /** Called from MainActivity on start/resume: auto-download pending update, auto-check (throttled). */
    public void onAppStart() {
        if (offline()) return;
        exec.execute(() -> {
            if (offline()) return;
            if (hasUpdate && !ready && !downloading && !checking && autoDownload()
                    && (!wifiOnly() || isWifiConnected())) {
                startDownloadAsync(false);
            }
            boolean due = autoCheck() && (System.currentTimeMillis() - lastCheckAt > AUTO_CHECK_INTERVAL_MS);
            if (due && !checking && !downloading && !ready) {
                main.post(() -> checkNow(false));
            }
        });
    }

    private File downloadFile() {
        try {
            File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) return null;
            if (!dir.exists()) dir.mkdirs();
            return new File(dir, FILE_NAME);
        } catch (Throwable t) {
            return null;
        }
    }

    private void clearReady() {
        ready = false;
        progress = -1;
        prefs.edit().putBoolean(KEY_READY, false).apply();
        try {
            File f = downloadFile();
            // only the app's own verified-download temp file
            if (f != null && f.exists()) {
                // noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Manual or automatic check. Network work runs on the update thread. */
    public void checkNow(boolean manual) {
        if (offline()) {
            error = "离线模式已开启，未发起联网";
            publish();
            return;
        }
        if (checking) return;
        checking = true;
        error = "";
        diag("check start manual=" + manual);
        publish();
        exec.execute(() -> {
            try {
                String url = (isDebuggable() && debugFeedUrl != null && !debugFeedUrl.isEmpty())
                        ? debugFeedUrl : RELEASE_API;
                String json = httpGetText(url, 512 * 1024);
                UpdateFeed.Release r = UpdateFeed.parseRelease(json);
                if (r == null) throw new IllegalStateException("发布信息格式异常");
                String cur = currentVersionName();
                String latest = r.version();
                UpdateFeed.Asset asset = UpdateFeed.pickApk(r);
                lastCheckAt = System.currentTimeMillis();
                prefs.edit().putLong(KEY_LAST_CHECK, lastCheckAt).apply();
                latestVersion = latest;
                releaseNotes = r.notes;
                releaseUrl = r.htmlUrl;
                boolean newer = UpdateFeed.isNewer(cur, r);
                hasUpdate = newer;
                diag("check result current=" + cur + " latest=" + latest + " newer=" + newer
                        + " asset=" + (asset == null ? "none" : asset.name));
                if (newer && asset == null) {
                    error = "最新发布中未找到可用的 APK 安装包";
                } else if (newer) {
                    boolean samePending = latest.equals(pendingVersion) && asset.name.equals(assetName);
                    if (!samePending) {
                        clearReady();
                        assetName = asset.name;
                        assetSize = asset.size;
                        assetUrl = asset.url;
                        expectedSha = asset.sha256() == null ? "" : asset.sha256();
                        pendingVersion = latest;
                        prefs.edit()
                                .putString(KEY_PENDING_VERSION, pendingVersion)
                                .putString(KEY_PENDING_SHA, expectedSha)
                                .putString(KEY_PENDING_ASSET, assetName)
                                .putString(KEY_PENDING_URL, assetUrl)
                                .apply();
                    }
                    if (!ready && !downloading) {
                        if (manual || (autoDownload() && (!wifiOnly() || isWifiConnected()))) {
                            startDownloadAsync(manual);
                        } else if (wifiOnly() && !isWifiConnected()) {
                            error = "发现新版本 " + latest + "，等待 Wi-Fi 后自动下载";
                        }
                    }
                } else {
                    error = "";
                    if (ready || !pendingVersion.isEmpty()) clearReady();
                }
                if (newer && asset != null) persistRelease(json);
            } catch (Throwable t) {
                String m = friendlyNetError(t);
                diag("check failed: " + m);
                if (manual) error = m;
            } finally {
                checking = false;
                publish();
            }
        });
    }

    private void persistRelease(String json) {
        try {
            prefs.edit().putString(KEY_RELEASE_JSON, json).apply();
        } catch (Throwable ignored) {
        }
    }

    private static String httpGetText(String url, int maxBytes) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            if (!"https".equalsIgnoreCase(u.getProtocol())
                    && !("http".equalsIgnoreCase(u.getProtocol())
                    && (u.getHost().equals("127.0.0.1") || u.getHost().equals("localhost")
                    || u.getHost().equals("10.0.2.2")))) {
                throw new IllegalArgumentException("仅允许 HTTPS 更新源");
            }
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            conn.setRequestProperty("User-Agent", "TingLan/2.4.3 (Android)");
            int code = conn.getResponseCode();
            if (code == 404) throw new IllegalStateException("未找到 GitHub 发布信息（仓库需公开且已创建 Release）");
            if (code == 403 || code == 429) throw new IllegalStateException("GitHub API 请求过于频繁，请稍后重试（HTTP " + code + "）");
            if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > maxBytes) throw new IllegalStateException("响应过大");
                }
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String friendlyNetError(Throwable t) {
        if (t == null) return "检查更新失败";
        String m = t.getMessage();
        if (m == null || m.trim().isEmpty()) m = t.getClass().getSimpleName();
        if (m.contains("Unable to resolve host") || m.contains("UnknownHost")) return "网络不可用或无法解析 GitHub 域名";
        if (m.contains("timed out") || m.contains("timeout") || m.contains("Timeout")) return "连接超时，请稍后重试";
        return m;
    }

    /** Manual button: download newest APK, or check first when metadata is absent. */
    public void downloadNow() {
        if (offline()) {
            error = "离线模式已开启，未发起联网";
            publish();
            return;
        }
        if (checking) return;
        if (hasUpdate && assetUrl != null && !assetUrl.isEmpty()) {
            startDownloadAsync(true);
        } else {
            checkNow(true);
        }
    }

    private void startDownloadAsync(boolean manual) {
        if (offline()) {
            synchronized (dlLock) {
                error = "离线模式已开启，未发起联网";
                downloading = false;
                progress = -1;
            }
            publish();
            return;
        }
        synchronized (dlLock) {
            if (downloading || ready) return;
            downloading = true;
            progress = 0;
            downloadedBytes = 0;
            error = "";
        }
        diag("download start manual=" + manual + " version=" + latestVersion);
        publish();
        downloadExec.execute(() -> runDownload(manual));
    }

    private boolean isAllowedAssetUrl(String url) {
        try {
            if (url == null || url.isEmpty()) return false;
            URL u = new URL(url);
            if (isDebuggable()) {
                if (u.getHost().equals("127.0.0.1") || u.getHost().equals("localhost")
                        || u.getHost().equals("10.0.2.2")) return true;
            }
            if (!"https".equalsIgnoreCase(u.getProtocol())) return false;
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            return host.equals("github.com") || host.endsWith(".github.com")
                    || host.endsWith(".githubusercontent.com");
        } catch (Throwable t) {
            return false;
        }
    }

    private void runDownload(boolean manual) {
        HttpURLConnection conn = null;
        File part = null;
        try {
            if (offline()) throw new IllegalStateException("离线模式已开启，未发起联网");
            if (!isNetworkAvailable()) throw new IllegalStateException("网络不可用，无法下载更新包");
            if (!manual && wifiOnly() && !isWifiConnected()) {
                throw new IllegalStateException("已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试");
            }
            if (!isAllowedAssetUrl(assetUrl)) {
                throw new IllegalStateException("更新包下载地址不受信任（仅允许 GitHub HTTPS 链接）");
            }
            File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) throw new IllegalStateException("外部存储不可用，无法保存更新包");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("无法创建下载目录");
            File outFile = new File(dir, FILE_NAME);
            part = new File(dir, FILE_NAME + ".part");
            // Clean only our own previous partial/full temp files before a fresh download.
            if (part.exists()) {
                // noinspection ResultOfMethodCallIgnored
                part.delete();
            }
            if (outFile.exists()) {
                // noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            conn = (HttpURLConnection) new URL(assetUrl).openConnection();
            activeDownloadConn = conn;
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "TingLan/2.4.3 (Android)");
            conn.setRequestProperty("Accept", "application/octet-stream");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("下载失败：HTTP " + code);
            long total = conn.getContentLengthLong();
            if (total > MAX_APK_BYTES) throw new IllegalStateException("更新包大小异常");
            if (total > 0) assetSize = total;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long done = 0;
            long lastPublish = 0;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (offline()) throw new IllegalStateException("离线模式已开启，已暂停下载");
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    done += n;
                    downloadedBytes = done;
                    if (done > MAX_APK_BYTES) throw new IllegalStateException("更新包超过大小上限");
                    long now = SystemClock.uptimeMillis();
                    if (now - lastPublish > 120) {
                        lastPublish = now;
                        progress = total > 0 ? (int) Math.min(99, done * 100 / total) : -1;
                        publish();
                    }
                }
                out.flush();
            }
            String actualSha = hex(md.digest());
            String expect = expectedSha == null ? "" : expectedSha.trim().toLowerCase(Locale.ROOT);
            if (!expect.isEmpty() && !expect.equals(actualSha)) {
                throw new IllegalStateException("更新包 SHA-256 校验失败（期望 " + shortSha(expect) + "，实际 " + shortSha(actualSha) + "）");
            }
            if (!part.renameTo(outFile)) throw new IllegalStateException("无法保存更新包");
            part = null;
            String reject = verifyApk(outFile);
            if (reject != null) {
                // noinspection ResultOfMethodCallIgnored
                outFile.delete();
                throw new IllegalStateException(reject);
            }
            diag("download verified version=" + pendingVersion + " sha=" + shortSha(actualSha));
            synchronized (dlLock) {
                ready = true;
                downloading = false;
                progress = 100;
                error = "";
            }
            prefs.edit().putBoolean(KEY_READY, true).apply();
            publish();
        } catch (Throwable t) {
            if (part != null && part.exists()) {
                // session-created temp file cleanup
                // noinspection ResultOfMethodCallIgnored
                part.delete();
            }
            if (offline()) {
                synchronized (dlLock) {
                    downloading = false;
                    ready = false;
                    progress = -1;
                    error = "离线模式已开启，已暂停下载";
                }
                diag("download paused: offline mode");
            } else {
                failDownload(t);
            }
            publish();
        } finally {
            activeDownloadConn = null;
            if (conn != null) conn.disconnect();
        }
    }

    private void failDownload(Throwable t) {
        String msg = friendlyNetError(t);
        if (!msg.startsWith("下载") && !msg.startsWith("更新包")) msg = "下载失败：" + msg;
        diag("download failed: " + msg);
        synchronized (dlLock) {
            downloading = false;
            ready = false;
            error = msg;
            progress = -1;
        }
        prefs.edit().putBoolean(KEY_READY, false).apply();
    }

    private static String shortSha(String s) {
        return s == null || s.length() <= 8 ? String.valueOf(s) : s.substring(0, 8) + "…";
    }

    /** Returns null when valid, otherwise a user-facing rejection reason. */
    private String verifyApk(File f) {
        try {
            PackageManager pm = app.getPackageManager();
            int flags = PackageManager.GET_SIGNING_CERTIFICATES;
            PackageInfo archive = pm.getPackageArchiveInfo(f.getAbsolutePath(), flags);
            if (archive == null) return "更新包不是有效的 APK";
            if (!app.getPackageName().equals(archive.packageName)) {
                return "更新包包名不匹配（" + archive.packageName + "）";
            }
            long vc = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
            if (vc <= currentVersionCode()) {
                return "更新包版本不高于当前已安装版本";
            }
            PackageInfo current = pm.getPackageInfo(app.getPackageName(), flags);
            Set<String> cur = signerDigests(current.signingInfo);
            Set<String> next = signerDigests(archive.signingInfo);
            if (cur.isEmpty() || next.isEmpty()) return "无法读取签名证书，已拒绝安装";
            boolean match = false;
            for (String c : cur) {
                if (next.contains(c)) {
                    match = true;
                    break;
                }
            }
            if (!match) return "更新包签名与当前应用不一致，已拒绝安装";
            return null;
        } catch (Throwable t) {
            return "更新包校验失败：" + t.getMessage();
        }
    }

    private static Set<String> signerDigests(SigningInfo info) {
        Set<String> out = new HashSet<>();
        if (info == null) return out;
        try {
            Signature[] sigs = info.hasMultipleSigners()
                    ? info.getApkContentsSigners() : info.getSigningCertificateHistory();
            if (sigs != null) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                for (Signature s : sigs) {
                    if (s == null) continue;
                    out.add(hex(md.digest(s.toByteArray())));
                    md.reset();
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
    }

    /** Launches the system installer for a verified download. */
    public boolean installReady() {
        if (!ready) {
            error = "还没有已下载并校验通过的更新包";
            publish();
            return false;
        }
        if (!canInstallPackages()) {
            openInstallPermissionSettings();
            error = "请在系统设置中允许“安装未知应用”，返回后点击“安装更新”";
            publish();
            return false;
        }
        try {
            File f = downloadFile();
            if (f == null || !f.isFile() || f.length() <= 0) {
                error = "更新包文件不存在，请重新下载";
                publish();
                return false;
            }
            // Re-verify right before handing to the installer.
            String reject = verifyApk(f);
            if (reject != null) {
                clearReady();
                error = reject;
                publish();
                return false;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(UpdateFileProvider.uri(), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            app.startActivity(i);
            diag("installer launched version=" + pendingVersion);
            return true;
        } catch (Throwable t) {
            error = "无法拉起系统安装器：" + t.getMessage();
            publish();
            return false;
        }
    }

    public void openInstallPermissionSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + app.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
            } catch (Throwable ignored) {
            }
        }
    }

    public boolean isReady() {
        return ready;
    }
}
