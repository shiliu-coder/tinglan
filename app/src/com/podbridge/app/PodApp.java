package com.podbridge.app;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Captures uncaught exceptions into files/crash.txt and crash.txt in the app's
 * external files dir, so a crash on a device without adb still leaves a trace
 * that the in-app log dialog can show and copy.
 */
public final class PodApp extends Application {
    private static final String FILE = "crash.txt";
    private static final int MAX_BYTES = 48 * 1024;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            PodRuntime.applyStoredAppearance(this);
        } catch (Throwable ignored) {
        }
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                writeCrash(PodApp.this, "uncaught:" + thread.getName(), Log.getStackTraceString(throwable));
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }

    public static void report(Context ctx, String where, Throwable t) {
        try {
            Log.e("PodBridge", where, t);
            writeCrash(ctx, where, Log.getStackTraceString(t));
        } catch (Throwable ignored) {
        }
    }

    static synchronized void writeCrash(Context ctx, String where, String trace) {
        String appVersion = "";
        try {
            appVersion = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        String entry = "time=" + new Date() + "\nwhere=" + where
                + "\ndevice=" + Build.MANUFACTURER + " " + Build.MODEL + " Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ") app=" + appVersion + "\n" + trace + "\n\n";
        byte[] bytes = entry.getBytes(StandardCharsets.UTF_8);
        writeFile(new File(ctx.getExternalFilesDir(null), FILE), bytes, false);
        writeFile(new File(ctx.getFilesDir(), FILE), bytes, true);
    }

    private static void writeFile(File f, byte[] bytes, boolean append) {
        if (f == null) return;
        try {
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            boolean doAppend = append && f.exists() && f.length() + bytes.length <= MAX_BYTES;
            try (FileOutputStream out = new FileOutputStream(f, doAppend)) {
                if (!doAppend) {
                    // keep only the tail of the new entry if it is huge
                    if (bytes.length > MAX_BYTES) {
                        int start = bytes.length - MAX_BYTES;
                        out.write(bytes, start, MAX_BYTES);
                    } else {
                        out.write(bytes);
                    }
                } else {
                    out.write(bytes);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    static String readCrash(Context ctx) {
        String ext = readFile(new File(ctx.getExternalFilesDir(null), FILE));
        if (ext != null && !ext.isEmpty()) return ext;
        return readFile(new File(ctx.getFilesDir(), FILE));
    }

    private static String readFile(File f) {
        if (f == null || !f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bos.size() < MAX_BYTES) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
