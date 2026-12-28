package com.podbridge.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothA2dp;
import android.content.Context;
import android.util.Log;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Small wrapper around the LSPosed HiddenApiBypass exemptions used by the
 * classic-Bluetooth transport: BluetoothSocket/BluetoothDevice for the secure
 * L2CAP channel, and the profile proxies for connecting audio profiles after an
 * in-app pairing completes.
 */
final class HiddenApi {
    private static final String TAG = "TingLan";
    private static boolean prepared = false;
    private static boolean ok = false;

    private HiddenApi() {
    }

    static synchronized boolean prepare() {
        if (prepared) return ok;
        prepared = true;
        try {
            ok = HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/bluetooth/BluetoothSocket;",
                    "Landroid/bluetooth/BluetoothDevice;",
                    "Landroid/bluetooth/BluetoothAdapter;",
                    "Landroid/bluetooth/BluetoothA2dp;",
                    "Landroid/bluetooth/BluetoothHeadset;");
            Log.i(TAG, "hidden api exemptions=" + ok);
        } catch (Throwable t) {
            ok = false;
            Log.w(TAG, "hidden api exemption failed: " + t);
        }
        return ok;
    }

    /**
     * Best-effort A2DP + HEADSET connection after bonding so the audio profiles
     * come up without the user opening system Bluetooth settings. The L2CAP
     * caller still works if these hidden calls are unavailable.
     */
    static void connectProfiles(Context ctx, BluetoothDevice device) {
        if (device == null) return;
        prepare();
        try {
            android.bluetooth.BluetoothManager bm =
                    (android.bluetooth.BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            final BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            if (adapter == null) return;
            // Preferred: one hidden call that brings up every enabled audio profile.
            try {
                HiddenApiBypass.invoke(BluetoothAdapter.class, adapter, "connectAllEnabledProfiles", device);
                Log.i(TAG, "connectAllEnabledProfiles requested");
            } catch (Throwable t) {
                Log.w(TAG, "connectAllEnabledProfiles unavailable: " + t);
            }
            // Fallbacks for ROMs that lack the aggregate method (or reject it).
            connectProfile(ctx, adapter, device, BluetoothProfile.A2DP);
            connectProfile(ctx, adapter, device, BluetoothProfile.HEADSET);
        } catch (Throwable t) {
            Log.w(TAG, "connectProfiles failed: " + t);
        }
    }

    /** Best-effort disconnect of A2DP/HEADSET for third-party earbuds. */
    static void disconnectProfiles(Context ctx, BluetoothDevice device) {
        if (device == null) return;
        prepare();
        try {
            android.bluetooth.BluetoothManager bm =
                    (android.bluetooth.BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            final BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            if (adapter == null) return;
            for (final int profile : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET}) {
                try {
                    adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                        @Override
                        public void onServiceConnected(int p, BluetoothProfile proxy) {
                            try {
                                if (p == BluetoothProfile.A2DP && proxy instanceof BluetoothA2dp) {
                                    HiddenApiBypass.invoke(BluetoothA2dp.class, proxy, "disconnect", device);
                                } else if (p == BluetoothProfile.HEADSET && proxy instanceof BluetoothHeadset) {
                                    HiddenApiBypass.invoke(BluetoothHeadset.class, proxy, "disconnect", device);
                                }
                            } catch (Throwable ignored) {
                            } finally {
                                try {
                                    adapter.closeProfileProxy(p, proxy);
                                } catch (Throwable ignored) {
                                }
                            }
                        }

                        @Override
                        public void onServiceDisconnected(int p) {
                        }
                    }, profile);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "disconnectProfiles failed: " + t);
        }
    }

    /** System-level Bluetooth alias for third-party earbuds (best effort). */
    static boolean setAlias(BluetoothDevice device, String alias) {
        if (device == null || alias == null) return false;
        prepare();
        try {
            Object r = HiddenApiBypass.invoke(BluetoothDevice.class, device, "setAlias", alias);
            if (r instanceof Integer && ((Integer) r) == 0) return true;
        } catch (Throwable ignored) {
        }
        try {
            return device.setAlias(alias) == 0;
        } catch (Throwable t) {
            Log.w(TAG, "setAlias failed: " + t);
            return false;
        }
    }

    private static void connectProfile(final Context ctx, final BluetoothAdapter adapter,
                                       final BluetoothDevice device, final int profile) {
        try {
            adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int p, BluetoothProfile proxy) {
                    try {
                        if (p == BluetoothProfile.A2DP && proxy instanceof BluetoothA2dp) {
                            HiddenApiBypass.invoke(BluetoothA2dp.class, proxy, "connect", device);
                        } else if (p == BluetoothProfile.HEADSET && proxy instanceof BluetoothHeadset) {
                            HiddenApiBypass.invoke(BluetoothHeadset.class, proxy, "connect", device);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try {
                            adapter.closeProfileProxy(p, proxy);
                        } catch (Throwable ignored) {
                        }
                    }
                }

                @Override
                public void onServiceDisconnected(int p) {
                }
            }, profile);
        } catch (Throwable ignored) {
        }
    }
}
