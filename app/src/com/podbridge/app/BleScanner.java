package com.podbridge.app;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.util.Log;

import java.util.Collections;

/** Listens for AirPods proximity advertisements (Apple manufacturer data 0x004C). */
final class BleScanner {
    interface Listener {
        void onAdvert(byte[] data, String address, int rssi);

        void onScanFailed(int errorCode);
    }

    private static final String TAG = "PodBridge";
    private static final int APPLE_COMPANY_ID = 0x004C;

    private ScanCallback callback;
    private BluetoothLeScanner scanner;
    private boolean fast;

    @SuppressLint("MissingPermission")
    void start(BluetoothAdapter adapter, boolean fastMode, final Listener listener) {
        if (callback != null) {
            if (fast == fastMode) return;
            stop();
        }
        fast = fastMode;
        if (adapter == null || !adapter.isEnabled()) return;
        try {
            scanner = adapter.getBluetoothLeScanner();
        } catch (SecurityException e) {
            Log.w(TAG, "scanner unavailable: " + e);
            return;
        }
        if (scanner == null) return;

        ScanFilter filter = new ScanFilter.Builder()
                .setManufacturerData(APPLE_COMPANY_ID,
                        new byte[]{0x07, 0x19},
                        new byte[]{(byte) 0xFF, (byte) 0xFF})
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(fastMode ? ScanSettings.SCAN_MODE_LOW_LATENCY : ScanSettings.SCAN_MODE_BALANCED)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setReportDelay(0)
                .build();
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                if (result == null || result.getScanRecord() == null || result.getDevice() == null) return;
                byte[] data = result.getScanRecord().getManufacturerSpecificData(APPLE_COMPANY_ID);
                if (data == null || data.length == 0) return;
                try {
                    listener.onAdvert(data, result.getDevice().getAddress(), result.getRssi());
                } catch (Throwable e) {
                    Log.w(TAG, "advert handling failed: " + e);
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                Log.w(TAG, "ble scan failed: " + errorCode);
                try {
                    listener.onScanFailed(errorCode);
                } catch (Throwable ignored) {
                }
            }
        };
        callback = cb;
        try {
            scanner.startScan(Collections.singletonList(filter), settings, cb);
        } catch (Throwable e) {
            Log.w(TAG, "startScan: " + e);
            callback = null;
            try {
                listener.onScanFailed(-1);
            } catch (Throwable ignored) {
            }
        }
    }

    void stop() {
        ScanCallback cb = callback;
        callback = null;
        try {
            if (scanner != null && cb != null) scanner.stopScan(cb);
        } catch (Throwable ignored) {
        }
    }

    boolean isScanning() {
        return callback != null;
    }
}
