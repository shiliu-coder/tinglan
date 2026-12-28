package com.podbridge.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.datatypes.Device;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.Record;
import android.os.Build;
import android.os.OutcomeReceiver;
import android.util.Log;

import com.podbridge.app.core.HeartRate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Direct write to the platform Health Connect service on Android 14+ (API 34).
 * Health Connect permissions are standard runtime permissions there, so no
 * AndroidX client library is required. On older releases the service may not
 * exist and callers hide the action.
 */
final class HealthConnectWriter {
    private static final String TAG = "PodBridge";
    static final String WRITE_HEART_RATE = "android.permission.health.WRITE_HEART_RATE";
    private static final int SAMPLES_PER_RECORD = 500;

    interface Callback {
        void done(boolean ok, String message);
    }

    private HealthConnectWriter() {
    }

    static boolean available(Context ctx) {
        if (Build.VERSION.SDK_INT < 34) return false;
        try {
            return ctx.getSystemService(HealthConnectManager.class) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean hasPermission(Context ctx) {
        if (Build.VERSION.SDK_INT < 34) return false;
        return ctx.checkSelfPermission(WRITE_HEART_RATE) == PackageManager.PERMISSION_GRANTED;
    }

    static void write(Context ctx, List<HeartRate.Sample> samples, final Callback cb) {
        if (Build.VERSION.SDK_INT < 34) {
            cb.done(false, "需要 Android 14+ 系统内置 Health Connect");
            return;
        }
        if (samples == null || samples.isEmpty()) {
            cb.done(false, "没有可同步的心率样本");
            return;
        }
        if (!hasPermission(ctx)) {
            cb.done(false, "未授予 Health Connect 心率写入权限");
            return;
        }
        final HealthConnectManager manager;
        try {
            manager = ctx.getSystemService(HealthConnectManager.class);
        } catch (Throwable t) {
            cb.done(false, "Health Connect 不可用：" + t.getMessage());
            return;
        }
        if (manager == null) {
            cb.done(false, "当前系统未提供 Health Connect");
            return;
        }
        try {
            List<Record> records = new ArrayList<>();
            Device device = new Device.Builder()
                    .setManufacturer("PodBridge")
                    .setModel("PodBridge Heart Rate")
                    .setType(Device.DEVICE_TYPE_PHONE)
                    .build();
            int total = samples.size();
            for (int from = 0; from < total; from += SAMPLES_PER_RECORD) {
                int to = Math.min(total, from + SAMPLES_PER_RECORD);
                List<HeartRateRecord.HeartRateSample> hrSamples = new ArrayList<>();
                long firstMs = -1, lastMs = -1;
                for (int i = from; i < to; i++) {
                    HeartRate.Sample s = samples.get(i);
                    if (s == null || s.atMillis <= 0) continue;
                    Instant at = Instant.ofEpochMilli(s.atMillis);
                    hrSamples.add(new HeartRateRecord.HeartRateSample(s.bpm, at));
                    if (firstMs < 0 || s.atMillis < firstMs) firstMs = s.atMillis;
                    if (s.atMillis > lastMs) lastMs = s.atMillis;
                }
                if (hrSamples.isEmpty() || firstMs < 0) continue;
                Instant start = Instant.ofEpochMilli(firstMs);
                Instant end = Instant.ofEpochMilli(Math.max(lastMs, firstMs + 1000));
                Metadata meta = new Metadata.Builder()
                        .setDevice(device)
                        .setRecordingMethod(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED)
                        .build();
                records.add(new HeartRateRecord.Builder(meta, start, end, hrSamples).build());
            }
            if (records.isEmpty()) {
                cb.done(false, "没有有效的心率样本");
                return;
            }
            manager.insertRecords(records, ctx.getMainExecutor(),
                    new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
                        @Override
                        public void onResult(InsertRecordsResponse result) {
                            int n = result == null || result.getRecords() == null ? 0 : result.getRecords().size();
                            Log.i(TAG, "health connect insert ok records=" + n);
                            cb.done(true, "已写入 Health Connect（" + n + " 条记录）");
                        }

                        @Override
                        public void onError(HealthConnectException e) {
                            int code = e == null ? -1 : e.getErrorCode();
                            Log.w(TAG, "health connect insert error code=" + code + (e == null ? "" : " msg=" + e.getMessage()));
                            String hint;
                            if (code == HealthConnectException.ERROR_SECURITY) hint = "权限被拒绝";
                            else if (code == HealthConnectException.ERROR_RATE_LIMIT_EXCEEDED) hint = "写入过于频繁，请稍后再试";
                            else if (code == HealthConnectException.ERROR_INVALID_ARGUMENT) hint = "数据参数无效";
                            else hint = "错误码 " + code;
                            cb.done(false, "Health Connect 写入失败：" + hint);
                        }
                    });
        } catch (Throwable t) {
            Log.w(TAG, "health connect write failed: " + t);
            cb.done(false, "Health Connect 写入异常：" + t.getMessage());
        }
    }
}
