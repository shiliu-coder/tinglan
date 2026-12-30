package com.podbridge.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telecom.TelecomManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.widget.Toast;

import com.podbridge.app.core.AppleAtt;
import com.podbridge.app.core.Backup;
import com.podbridge.app.core.BatteryStamp;
import com.podbridge.app.core.BleHeartRate;
import com.podbridge.app.core.Brands;
import com.podbridge.app.core.Bytes;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.FastPair;
import com.podbridge.app.core.FirmwareTimeline;
import com.podbridge.app.core.Controls;
import com.podbridge.app.core.ThirdPartyInfo;
import com.podbridge.app.core.DeviceProfiles;
import com.podbridge.app.core.Firmware;
import com.podbridge.app.core.Frames;
import com.podbridge.app.core.GestureDetector;
import com.podbridge.app.core.HearingLog;
import com.podbridge.app.core.HeartRate;
import com.podbridge.app.core.Messages;
import com.podbridge.app.core.Models;
import com.podbridge.app.core.Policy;
import com.podbridge.app.core.Proximity;
import com.podbridge.app.core.Session;
import com.podbridge.app.core.XiaomiConnectGuide;
import com.podbridge.app.core.XiaomiProtocol;
import com.podbridge.app.core.XiaomiOta;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Application-scoped engine: owns the protocol session, the L2CAP transport,
 * BLE scanning, auto-reconnect, head-gesture recognition, battery history and
 * persistence. The Activity (UI) and the foreground service are thin shells
 * over this object, so the connection survives the UI going to the background.
 */
public final class PodRuntime {
    private static final String TAG = "TingLan";

    public static final String PREFS = "podbridge";
    public static final String KEY_ADDRESS = "device.address";
    public static final String KEY_NAME = "device.name";
    public static final String KEY_IRK = "keys.irk";
    public static final String KEY_ENC = "keys.enc";
    public static final String KEY_PROFILES = "devices";
    public static final String KEY_HISTORY = "battery.history";
    public static final String KEY_AUTO_CONNECT = "set.autoConnect";
    public static final String KEY_POPUP = "set.popup";
    public static final String KEY_EAR_AUTO = "set.earAuto";
    public static final String KEY_STEM_KEYS = "set.stemKeys";
    public static final String KEY_CLAIM = "set.claimOwnership";
    public static final String KEY_HEAD_GESTURES = "set.headGestures";
    public static final String KEY_AUTO_RECONNECT = "set.autoReconnect";
    public static final String KEY_LOW_BATTERY = "set.lowBattery";
    public static final String KEY_ISLAND = "set.island";
    /** Home layout preference: false (default) = 2.x tide hero home, true = classic 2.0.2 layout. */
    public static final String KEY_HOME_CLASSIC = "set.homeClassic";
    public static final String KEY_OFFLINE = "set.offline";
    public static final String KEY_FIRMWARE_SEEN = "firmware.seen";
    public static final String KEY_FIRMWARE_LOG = "firmware.log";
    private static final String KEY_CONNECT_RING = "connect.ring";
    public static final String KEY_APPEARANCE = "set.appearance";
    public static final String KEY_ACCENT = "set.accent";
    public static final String KEY_BG = "set.bg";
    public static final String KEY_BG_URI = "set.bg.uri";
    public static final String KEY_WIDGET = "widget.snapshot";
    public static final String KEY_HEART_RATE = "set.heartRate";
    public static final String KEY_HR_MAX = "set.hr.max";
    private static final String KEY_HR_LAST = "hr.last";
    private static final String KEY_HR_LAST_AT = "hr.lastAt";
    private static final String KEY_HR_BLE_ADDR = "hr.ble.addr";
    private static final String KEY_HR_BLE_NAME = "hr.ble.name";
    public static final String KEY_BRAND = "device.brand";
    public static final String KEY_DEV_MODE = "set.devMode";
    public static final String KEY_FW_APPLE = "firmware.apple";
    public static final String KEY_FW_XIAOMI = "firmware.xiaomi";
    public static final String KEY_FW_AT = "firmware.checkedAt";
    private static final String BRAND_XIAOMI = "xiaomi";
    private static final String BRAND_AIRPODS = "airpods";

    public enum Connection {DISCONNECTED, CONNECTING, CONNECTED}

    public enum HrStatus {OFF, WAITING_FOR_DEVICE, WAITING_TO_BE_WORN, STARTING, CALIBRATING, LIVE, RECONNECTING, ERROR}

    /** Immutable snapshot of heart-rate monitoring state for the UI layer. */
    public static final class HrState {
        public final HrStatus status;
        public final int bpm;
        public final long bpmAt;
        public final int warmupDone;
        public final int warmupTotal;
        public final long startedAt;
        public final int serviceId;
        public final String error;
        public final List<HeartRate.Sample> samples;

        HrState(HrStatus status, int bpm, long bpmAt, int warmupDone, int warmupTotal,
                long startedAt, int serviceId, String error, List<HeartRate.Sample> samples) {
            this.status = status;
            this.bpm = bpm;
            this.bpmAt = bpmAt;
            this.warmupDone = warmupDone;
            this.warmupTotal = warmupTotal;
            this.startedAt = startedAt;
            this.serviceId = serviceId;
            this.error = error;
            this.samples = samples;
        }

        public HeartRate.Sample latest() {
            return samples.isEmpty() ? null : samples.get(samples.size() - 1);
        }
    }

    /** 0.9.0 extended Xiaomi config snapshot (all -1 when the device did not report the item). */
    public static final class XiaomiAdvanced {
        public final int adaptiveSound, promptSounds, personalizedNoise, smartNoise, audibilityAdapt;
        public final int sceneMode, spatialMode, immersion, callAnswer;
        public final int promptVolume, promptVolumeMin, promptVolumeMax;
        public final int fitSupport, fitLeft, fitRight;
        public final boolean fitRunning;
        public final int cycleLeft, cycleRight;
        public final int assistantWake, dialogueDuration; // configs 122/123, -1 unknown
        public final int spatialAudioRaw; // config 29 bitfield, -1 unknown
        public final int personalSpatialReady, personalSpatialOn; // configs 85/87, -1 unknown
        public final int swimLength; // config 84: 1=25m, 2=50m, 255=custom, -1 unknown
        public final int[] caseVolumes, caseSteps; // config 115 by kind 0/1/2, -1 unknown

        XiaomiAdvanced(int adaptiveSound, int promptSounds, int personalizedNoise, int smartNoise,
                       int audibilityAdapt, int sceneMode, int spatialMode, int immersion, int callAnswer,
                       int promptVolume, int promptVolumeMin, int promptVolumeMax,
                       int fitSupport, int fitLeft, int fitRight, boolean fitRunning,
                       int cycleLeft, int cycleRight,
                       int assistantWake, int dialogueDuration,
                       int spatialAudioRaw, int personalSpatialReady, int personalSpatialOn, int swimLength,
                       int[] caseVolumes, int[] caseSteps) {
            this.adaptiveSound = adaptiveSound;
            this.promptSounds = promptSounds;
            this.personalizedNoise = personalizedNoise;
            this.smartNoise = smartNoise;
            this.audibilityAdapt = audibilityAdapt;
            this.sceneMode = sceneMode;
            this.spatialMode = spatialMode;
            this.immersion = immersion;
            this.callAnswer = callAnswer;
            this.promptVolume = promptVolume;
            this.promptVolumeMin = promptVolumeMin;
            this.promptVolumeMax = promptVolumeMax;
            this.fitSupport = fitSupport;
            this.fitLeft = fitLeft;
            this.fitRight = fitRight;
            this.fitRunning = fitRunning;
            this.cycleLeft = cycleLeft;
            this.cycleRight = cycleRight;
            this.assistantWake = assistantWake;
            this.dialogueDuration = dialogueDuration;
            this.spatialAudioRaw = spatialAudioRaw;
            this.personalSpatialReady = personalSpatialReady;
            this.personalSpatialOn = personalSpatialOn;
            this.swimLength = swimLength;
            this.caseVolumes = normalizeCaseSound(caseVolumes);
            this.caseSteps = normalizeCaseSound(caseSteps);
        }

        private static int[] normalizeCaseSound(int[] v) {
            int[] out = {-1, -1, -1};
            if (v != null) {
                for (int i = 0; i < 3 && i < v.length; i++) out[i] = v[i];
            }
            return out;
        }
    }

    private static XiaomiAdvanced emptyAdvanced() {
        return new XiaomiAdvanced(-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, false, -1, -1, -1, -1, -1, -1, -1, -1, null, null);
    }

    /** Immutable snapshot of a connected (or last used) Xiaomi / Redmi / POCO earbud. */
    public static final class XiaomiState {
        public final String name;
        public final String version;
        public final String serial;
        public final String error;
        public final int vendor, product;
        public final int left, right, caseLevel; // -1 unknown
        public final boolean leftCharging, rightCharging, caseCharging;
        public final int noiseMode; // -1 unknown, 0 off, 1 ANC, 2 transparency
        public final int noiseLevel;
        public final int eqPreset; // -1 unknown
        public final int inEarRaw; // -1 unknown
        public final int autoAnswer, dualConnection, lowLatency, adaptiveVolume, adaptiveNoise, virtualSurround; // -1 unknown
        public final byte[] touchRaw; // config id 2 triples, null if unsupported
        public final boolean ringing;
        public final XiaomiAdvanced adv;
        public final XiaomiProtocol.CustomEq customEq; // config 55 report, null if unsupported
        public final long updatedAt;
        /** Timestamp + source of the last real battery readback (never the state change time). */
        public final BatteryStamp battery;
        /** Convenience mirrors of {@link #battery}; 0 / UNKNOWN when never read back. */
        public final long batteryAt;
        public final BatteryStamp.Source batterySource;

        XiaomiState(String name, String version, String serial, String error, int vendor, int product,
                    int left, int right, int caseLevel, boolean leftCharging, boolean rightCharging,
                    boolean caseCharging, int noiseMode, int noiseLevel, int eqPreset, int inEarRaw,
                    int autoAnswer, int dualConnection, int lowLatency, int adaptiveVolume,
                    int adaptiveNoise, int virtualSurround, byte[] touchRaw,
                    boolean ringing, XiaomiAdvanced adv, XiaomiProtocol.CustomEq customEq, long updatedAt,
                    BatteryStamp battery) {
            this.name = name;
            this.version = version;
            this.serial = serial;
            this.error = error;
            this.vendor = vendor;
            this.product = product;
            this.left = left;
            this.right = right;
            this.caseLevel = caseLevel;
            this.leftCharging = leftCharging;
            this.rightCharging = rightCharging;
            this.caseCharging = caseCharging;
            this.noiseMode = noiseMode;
            this.noiseLevel = noiseLevel;
            this.eqPreset = eqPreset;
            this.inEarRaw = inEarRaw;
            this.autoAnswer = autoAnswer;
            this.dualConnection = dualConnection;
            this.lowLatency = lowLatency;
            this.adaptiveVolume = adaptiveVolume;
            this.adaptiveNoise = adaptiveNoise;
            this.virtualSurround = virtualSurround;
            this.touchRaw = touchRaw;
            this.ringing = ringing;
            this.adv = adv == null ? emptyAdvanced() : adv;
            this.customEq = customEq;
            this.updatedAt = updatedAt;
            this.battery = battery == null ? BatteryStamp.UNKNOWN : battery;
            this.batteryAt = this.battery.at;
            this.batterySource = this.battery.source;
        }

        public boolean hasTouch() {
            return touchRaw != null && touchRaw.length >= 3;
        }

        public int[] touch(int slot) {
            return XiaomiProtocol.touchForSlot(touchRaw, slot);
        }

        public boolean hasBattery() {
            return left >= 0 || right >= 0 || caseLevel >= 0;
        }

        public String displayName() {
            return name == null || name.isEmpty() ? "Xiaomi 耳机" : name;
        }
    }

    /** Immutable snapshot of a connected OPPO / HUAWEI / vivo / generic third-party earbud. */
    public static final class ThirdPartyState {
        public final String name;
        public final String brandKey;
        public final String address;
        public final String manufacturer;
        public final String model;
        public final String firmware;
        public final String serial;
        /** Optional standard DIS characteristics (0x2A28 / 0x2A23 / 0x2A50); empty if not exposed. */
        public final String softwareRevision;
        public final String systemId;
        public final String pnpId;
        public final String error;
        public final int battery; // -1 unknown
        public final boolean gattConnected;
        public final long updatedAt;
        /** Timestamp + source of the last successful standard BLE 0x180F readback. */
        public final BatteryStamp batteryStamp;
        /** Optional 0x2BED Battery Level Status (charging state); null when not exposed. */
        public final ThirdPartyInfo.BatteryStatus batteryStatus;
        /** Convenience mirrors of {@link #batteryStamp}; 0 / UNKNOWN when never read back. */
        public final long batteryAt;
        public final BatteryStamp.Source batterySource;

        ThirdPartyState(String name, String brandKey, String address, String manufacturer, String model,
                        String firmware, String serial, String softwareRevision, String systemId, String pnpId,
                        String error, int battery, boolean gattConnected, long updatedAt,
                        BatteryStamp batteryStamp, ThirdPartyInfo.BatteryStatus batteryStatus) {
            this.name = name == null ? "" : name;
            this.brandKey = brandKey == null ? "" : brandKey;
            this.address = address == null ? "" : address;
            this.manufacturer = manufacturer == null ? "" : manufacturer;
            this.model = model == null ? "" : model;
            this.firmware = firmware == null ? "" : firmware;
            this.serial = serial == null ? "" : serial;
            this.softwareRevision = softwareRevision == null ? "" : softwareRevision;
            this.systemId = systemId == null ? "" : systemId;
            this.pnpId = pnpId == null ? "" : pnpId;
            this.error = error == null ? "" : error;
            this.battery = battery;
            this.gattConnected = gattConnected;
            this.updatedAt = updatedAt;
            this.batteryStamp = batteryStamp == null ? BatteryStamp.UNKNOWN : batteryStamp;
            this.batteryAt = this.batteryStamp.at;
            this.batterySource = this.batteryStamp.source;
            this.batteryStatus = batteryStatus;
        }

        public Brands.Brand brand() {
            return Brands.fromKey(brandKey);
        }

        public String displayName() {
            if (!name.isEmpty()) return name;
            return Brands.fromKey(brandKey).name() + " 耳机";
        }

        public boolean hasBattery() {
            return battery >= 0;
        }
    }

    public interface Listener {
        void onStateChanged();
    }

    public static final class Profile {
        public final String address;
        public final String name;
        public final String irkHex;
        public final String encHex;

        Profile(String address, String name, String irkHex, String encHex) {
            this.address = address;
            this.name = name;
            this.irkHex = irkHex;
            this.encHex = encHex;
        }
    }

    public static final class BatterySample {
        public final long t;
        public final int left, right, single, caseLevel; // -1 = not present
        /** Bluetooth address of the device this sample belongs to; null for legacy samples. */
        public final String address;
        /** Last real battery readback time for this sample; 0 = unknown (legacy/未读回). */
        public final long bt;

        BatterySample(long t, int left, int right, int single, int caseLevel) {
            this(t, null, left, right, single, caseLevel, 0L);
        }

        BatterySample(long t, String address, int left, int right, int single, int caseLevel) {
            this(t, address, left, right, single, caseLevel, 0L);
        }

        BatterySample(long t, String address, int left, int right, int single, int caseLevel, long bt) {
            this.t = t;
            this.address = address;
            this.left = left;
            this.right = right;
            this.single = single;
            this.caseLevel = caseLevel;
            this.bt = bt > 0 ? bt : 0L;
        }
    }

    public static final class DeviceEntry {
        public final String name;
        public final String address;
        public final boolean airpods;
        public final boolean xiaomi;
        /** true for OPPO / OnePlus / realme / HUAWEI / HONOR / vivo / iQOO accessories. */
        public final boolean thirdParty;
        public final Brands.Brand brand;
        /** true = connected in system Bluetooth, false = not connected, null = unknown. */
        public final Boolean systemConnected;
        /** Multi-device hub classification (watch/band/own hardware are kept out of earbud paths). */
        public final DeviceProfiles.Kind kind;

        DeviceEntry(String name, String address, boolean airpods, Boolean systemConnected, boolean xiaomi) {
            this.name = name;
            this.address = address;
            this.airpods = airpods;
            this.systemConnected = systemConnected;
            this.xiaomi = xiaomi;
            this.brand = Brands.detect(name);
            this.thirdParty = Brands.isThirdParty(brand);
            this.kind = DeviceProfiles.kindOf(name);
        }
    }

    /** Short-lived classification from scan results (name / brand / scanned BluetoothDevice). */
    private static final class ConnectHint {
        final String name;
        final boolean xiaomi;
        final boolean thirdParty;
        final Brands.Brand brand;
        final BluetoothDevice device;

        ConnectHint(String name, boolean xiaomi, boolean thirdParty, Brands.Brand brand, BluetoothDevice device) {
            this.name = name;
            this.xiaomi = xiaomi;
            this.thirdParty = thirdParty;
            this.brand = brand;
            this.device = device;
        }
    }

    private static PodRuntime instance;

    public static synchronized PodRuntime get(Context context) {
        if (instance == null) instance = new PodRuntime(context.getApplicationContext());
        return instance;
    }

    public static synchronized PodRuntime peek() {
        return instance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sessionExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pod-session");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "pod-timer");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService xiaomiExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pod-xiaomi");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService firmwareExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pod-firmware");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService otaExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pod-xiaomi-ota");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService attExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pod-att");
        t.setDaemon(true);
        return t;
    });
    private final L2capClient client = new L2capClient();
    private final XiaomiClient xiaomiClient = new XiaomiClient();
    private final ThirdPartyClient thirdPartyClient;
    private final AttClient attClient = new AttClient();
    private final BleHeartRateClient bleHrClient;
    private final BleScanner scanner = new BleScanner();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final GestureDetector gestureDetector = new GestureDetector();
    private final Frames.StreamDecoder streamDecoder = new Frames.StreamDecoder();
    private final IslandOverlay islandOverlay;

    // debug-only demo state (see enableDemoState)
    private volatile boolean demoMode;
    private volatile boolean appForeground;
    private volatile boolean debugSurfaces;
    private volatile boolean debugLowBattery;
    private volatile boolean debugSystemConnected;
    private volatile boolean debugBatteryUnknown;
    private volatile int debugBatteryAgeMin = -1;
    private FirmwareTimeline.Pending fwPending;
    private String fwPendingKey = "";
    private List<BatterySample> demoHistory;
    private final Runnable demoScanTick = new Runnable() {
        private final int[] levels = {-52, -60, -68, -74, -63, -55};
        private int i;

        @Override
        public void run() {
            try {
                if (!demoMode || !finding) return;
                scanRssi = levels[i++ % levels.length];
                scanRssiAt = System.currentTimeMillis();
                notifyChanged();
                main.postDelayed(this, 1500);
            } catch (Throwable t) {
                Log.e(TAG, "demoScanTick failed", t);
            }
        }
    };

    // cached battery history snapshot, invalidated by recordBattery
    private List<BatterySample> cachedHistory;
    private int historyVersion;
    private int historyCacheVersion = -1;

    private volatile Session session = new Session();
    private volatile Connection connection = Connection.DISCONNECTED;
    private volatile long connectGeneration = 0;
    private volatile String error;
    private volatile String address;
    private volatile Session.State state = new Session.State();
    private volatile boolean userDisconnected;
    private int reconnectAttempt;
    private Runnable reconnectRunnable;
    private ScheduledFuture<?> pollFuture;

    private volatile boolean finding;
    private volatile int scanRssi;
    private volatile long scanRssiAt;
    private volatile String scanError;
    private String bondRetryAddr;
    private android.bluetooth.BluetoothDevice bondRetryDevice;
    private int bondRetryAttempt;
    private int bondRetrySeq;
    private boolean lidOpen;
    private long lastPopupAt;
    private boolean batteryAlerted;

    private volatile boolean gestureActive;
    private volatile String gestureStatus = "";
    private volatile int callState; // 0 idle, 1 ringing, 2 off-hook
    private Runnable gestureTimeout;
    private TelephonyCallback telephonyCallback;

    // ---- Xiaomi / Redmi / POCO earbuds (RCSP) ------------------------------
    private volatile boolean xiaomiMode;
    private volatile XiaomiState xiaomiSnap = emptyXiaomi();
    private final Object xiaomiLock = new Object();
    private String xName, xVersion, xSerial, xError;
    private int xVendor = -1, xProduct = -1, xLeft = -1, xRight = -1, xCase = -1;
    private boolean xLeftCharging, xRightCharging, xCaseCharging;
    private int xNoise = -1, xNoiseLevel = -1, xEqPreset = -1, xInEar = -1;
    private int xAutoAnswer = -1, xDualConnection = -1, xLowLatency = -1, xAdaptiveVolume = -1;
    private int xAdaptiveNoise = -1, xVirtualSurround = -1;
    private byte[] xTouchRaw;
    private boolean xRinging;
    private int xAdaptiveSound = -1, xPromptSounds = -1, xPersonalizedNoise = -1, xSmartNoise = -1, xAudibilityAdapt = -1;
    private int xSceneMode = -1, xSpatialMode = -1, xImmersion = -1, xCallAnswer = -1;
    private int xPromptVolume = -1, xPromptVolumeMin = -1, xPromptVolumeMax = -1;
    private int xFitSupport = -1, xFitLeft = -1, xFitRight = -1;
    private int xCycleLeft = -1, xCycleRight = -1;
    private int xSpatialRaw = -1, xPersonalSpatialReady = -1, xPersonalSpatialOn = -1, xSwimLength = -1;
    private int xAssistantWake = -1, xDialogueDuration = -1;
    private final int[] xCaseVolumes = {-1, -1, -1};
    private final int[] xCaseSteps = {-1, -1, -1};
    private XiaomiProtocol.CustomEq xCustomEq;
    private volatile boolean xFitRunning;
    private final FitTone fitTone = new FitTone();
    private Runnable fitTimeout;
    private Runnable fitDemoResult;
    private long xUpdatedAt;
    private BatteryStamp xBattery = BatteryStamp.UNKNOWN;
    private ScheduledFuture<?> xiaomiPoll;
    private volatile boolean xiaomiBatteryAlerted;
    private volatile boolean tpBatteryAlerted;
    private final java.util.Map<String, ConnectHint> connectHints = new java.util.HashMap<>();
    /** Latest Fast Pair (0xFE2C) battery advertisement per address: battery + uptime millis. */
    private final java.util.Map<String, Object[]> fastPairBatts = new java.util.HashMap<>();

    // ---- third-party earbuds (OPPO/HUAWEI/vivo, standard BLE GATT) ---------
    private volatile boolean thirdPartyMode;
    private volatile String thirdPartyBrand = "";
    private volatile ThirdPartyState thirdPartySnap = emptyThirdParty();
    private final Object thirdPartyLock = new Object();
    private String tpName = "", tpAddress = "", tpManufacturer = "", tpModel = "", tpFirmware = "", tpSerial = "";
    private String tpSoftware = "", tpSystemId = "", tpPnpId = "";
    private ThirdPartyInfo.BatteryStatus tpBatteryStatus;
    private String tpError = "";
    private int tpBattery = -1;
    private boolean tpGattConnected;
    private long tpUpdatedAt;
    private BatteryStamp tpBatteryStamp = BatteryStamp.UNKNOWN;
    private Runnable thirdPartyPollRunnable;

    // ---- AirPods ATT advanced audio (Loud Sound Reduction / Transparency / Hearing Aid)
    private final Object attLock = new Object();
    private volatile boolean attTried, attChecking, attAvailable;
    private volatile String attError;
    private volatile boolean attHasLoud, attLoudEnabled, attHasTransparency, attHasHearing;
    private volatile AppleAtt.TransparencySettings attTransparency;
    private volatile AppleAtt.HearingAidSettings attHearingAid;
    private byte[] attHearingRaw;

    // ---- diagnostic ring buffer (in-memory only, never persisted) ----------
    private final java.util.ArrayDeque<String> diagEvents = new java.util.ArrayDeque<>();

    // ---- firmware update identification ------------------------------------
    private volatile boolean firmwareBusy;
    private volatile String firmwareMessage = "";
    // Xiaomi firmware update pipeline (download -> MD5 verify -> user confirm -> RCSP OTA)
    private volatile boolean xiaomiOtaDownloading, xiaomiOtaRunning, xiaomiOtaRebooted;
    private volatile int xiaomiOtaProgress;
    private volatile String xiaomiOtaMessage = "", xiaomiOtaError = "";
    private volatile File xiaomiFirmwareFile;
    private volatile String xiaomiFirmwareLabel = "", xiaomiFirmwareMd5 = "";
    private volatile boolean xiaomiFirmwareVerified;
    private volatile long firmwareCheckedAt;
    private volatile Map<String, String> appleCatalog;
    private volatile List<Firmware.XiaomiEntry> xiaomiCatalog;

    // ---- heart-rate monitoring ---------------------------------------------
    private static final int HR_SESSION_MAX_SAMPLES = 6 * 60 * 60; // 6 h at 1 Hz, session is in memory only
    private static final int HR_WARMUP_SAMPLES = 4;
    private static final int HR_FIRST_SAMPLE_TIMEOUT_MS = 8000;
    private static final int HR_STALL_TIMEOUT_MS = 3500;

    private volatile boolean hrEnabled;
    private final Object hrLock = new Object();
    private HrStatus hrStatus = HrStatus.OFF;
    private String hrError;
    private int hrLiveBpm;
    private long hrLiveAt;
    private long hrStartedAt;
    private int hrWarmupDone;
    private int hrServiceId = -1;
    private final List<HeartRate.Sample> hrSamples = new ArrayList<>();
    private List<HeartRate.Sample> hrLastSamples = new ArrayList<>();
    private long hrLastAt;
    private int hrPersistTick;
    private volatile HrState hrCached;

    // Protocol heart-rate state is only touched on the session thread.
    private HeartRate.Connection hrConn;
    private long hrAttemptGen;
    private ScheduledFuture<?> hrTimer;
    private String hrStage = "idle";
    private boolean hrStreamActive;
    private boolean hrNeedsStop;
    private int hrActiveServiceId = -1;
    private boolean hrStreamStarted;
    private int hrWarmupLeft;
    private int hrRetryCount;
    private boolean hrAutoRecoveryUsed;
    private boolean hrLocalRecovering;
    private Boolean hrEarWorn;
    private boolean hrBleMode;
    private int hrLastSeq = -1;
    private int hrLastBpm = -1;
    private long hrLastAcceptedAt;

    // Demo (debug builds only): 1 Hz synthetic samples without hardware.
    private volatile boolean demoHrRunning;
    private int demoHrIndex;
    private int demoHrWarmupLeft;
    private final Runnable demoHrTick = new Runnable() {
        @Override
        public void run() {
            try {
                if (!demoMode || !hrEnabled || !demoHrRunning) return;
                int i = demoHrIndex++;
                double wave = 11 * Math.sin(i * 0.33) + 5 * Math.sin(i * 0.12);
                int trend = i > 22 ? Math.min(28, (i - 22) / 2) : 0;
                int bpm = (int) Math.round(72 + wave + trend);
                if (bpm < 52) bpm = 52;
                if (bpm > 168) bpm = 168;
                long now = System.currentTimeMillis();
                if (demoHrWarmupLeft > 0) {
                    demoHrWarmupLeft--;
                    synchronized (hrLock) {
                        hrWarmupDone = HR_WARMUP_SAMPLES - demoHrWarmupLeft;
                        hrStatus = HrStatus.CALIBRATING;
                        hrCached = buildHrSnapshotLocked();
                    }
                } else {
                    HeartRate.Sample sample = new HeartRate.Sample(bpm, i, now);
                    synchronized (hrLock) {
                        if (hrStartedAt == 0) hrStartedAt = now;
                        hrSamples.add(sample);
                        while (hrSamples.size() > HR_SESSION_MAX_SAMPLES) hrSamples.remove(0);
                        hrLiveBpm = bpm;
                        hrLiveAt = now;
                        hrWarmupDone = HR_WARMUP_SAMPLES;
                        hrStatus = HrStatus.LIVE;
                        hrCached = buildHrSnapshotLocked();
                    }
                }
                notifyChanged();
                if (demoHrRunning && demoMode && hrEnabled) main.postDelayed(this, 1000);
            } catch (Throwable t) {
                Log.e(TAG, "demoHrTick failed", t);
            }
        }
    };

    private PodRuntime(Context app) {
        this.app = app;
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.islandOverlay = new IslandOverlay(app, this);
        this.bleHrClient = new BleHeartRateClient(app);
        this.thirdPartyClient = new ThirdPartyClient(app);
        hrEnabled = prefBool(KEY_HEART_RATE, false);
        hrStatus = hrEnabled ? HrStatus.WAITING_FOR_DEVICE : HrStatus.OFF;
        loadHrLast();
        synchronized (hrLock) {
            hrCached = buildHrSnapshotLocked();
        }
        xiaomiMode = BRAND_XIAOMI.equals(prefStr(KEY_BRAND, ""));
        xName = prefStr(KEY_NAME, "小米耳机");
        try {
            firmwareCheckedAt = Long.parseLong(prefStr(KEY_FW_AT, "0"));
        } catch (Throwable ignored) {
            firmwareCheckedAt = 0;
        }
        synchronized (xiaomiLock) {
            xiaomiSnap = buildXiaomiLocked();
        }
        registerCallListener();
        // With an explicitly selected generic BLE heart-rate sensor, monitoring can
        // resume on app start without waiting for an AACP earphone session.
        if (hrEnabled && hasGenericBleHeartRate()) {
            postSession(this::hrOnEnabled);
        }
    }

    /** Runs a task on the session thread; a failure never kills the process. */
    private void postSession(Runnable task) {
        sessionExec.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                Log.e(TAG, "session task failed", t);
            }
        });
    }

    // ---- listeners ---------------------------------------------------------
    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyChanged() {
        main.post(() -> {
            try {
                islandOverlay.update();
            } catch (Throwable e) {
                Log.w(TAG, "island: " + e);
            }
            for (Listener l : listeners) {
                try {
                    l.onStateChanged();
                } catch (Throwable e) {
                    Log.w(TAG, "listener failed: " + e);
                }
            }
        });
    }

    // ---- accessors used by the UI -----------------------------------------
    public Connection connection() {
        return connection;
    }

    public String error() {
        return error;
    }

    public String address() {
        return address;
    }

    public boolean isDemo() {
        return demoMode;
    }

    public boolean appForeground() {
        return appForeground;
    }

    /** Overlay island hides while one of our own screens is in front. */
    public void setAppForeground(boolean f) {
        if (appForeground == f) return;
        appForeground = f;
        notifyChanged();
    }

    public Session.State state() {
        return state;
    }

    /**
     * Timestamp + source of the last real battery readback for the active mode.
     * Unknown when disconnected or never read back; covers AACP, Xiaomi readback and
     * standard BLE 0x180F without falling back to state change timestamps.
     */
    public BatteryStamp batteryStamp() {
        if (thirdPartyMode) {
            ThirdPartyState ts = thirdPartySnap;
            return ts == null ? BatteryStamp.UNKNOWN : ts.batteryStamp;
        }
        if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            return xs == null ? BatteryStamp.UNKNOWN : xs.battery;
        }
        if (connection != Connection.CONNECTED) return BatteryStamp.UNKNOWN;
        Session.State st = state;
        return st == null ? BatteryStamp.UNKNOWN : BatteryStamp.of(st.batteryAt, st.batterySource);
    }

    private static CapabilityMatrix.Family familyForState(Session.State st) {
        if (st == null) return CapabilityMatrix.Family.UNKNOWN;
        Models.Model m = st.model();
        String modelKind = m == null || m.kind == null ? "" : m.kind;
        return CapabilityMatrix.Family.infer(st.name(), modelKind, st.modelNumber(),
                false, false, false);
    }

    /**
     * Device family for the current connection; {@link CapabilityMatrix.Family#UNKNOWN}
     * when disconnected or not identifiable. All surfaces consult this single answer.
     */
    public CapabilityMatrix.Family family() {
        if (connection != Connection.CONNECTED) return CapabilityMatrix.Family.UNKNOWN;
        if (thirdPartyMode) return CapabilityMatrix.Family.THIRD_PARTY;
        if (xiaomiMode) return CapabilityMatrix.Family.XIAOMI;
        Session.State st = state;
        if (st != null && DeviceProfiles.isWatchLike(st.name())) return CapabilityMatrix.Family.WATCH;
        return familyForState(st);
    }

    /** Whether a writable mode/noise control may render: matrix allows + runtime reports support. */
    public boolean modeCapable() {
        CapabilityMatrix.Family fam = family();
        if (!CapabilityMatrix.modeAllowed(fam)) return false;
        if (thirdPartyMode) return false;
        if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            return xs != null && xs.noiseMode >= 0;
        }
        Session.State st = state;
        if (st == null) return false;
        return st.supports(Models.CAP_LISTENING_MODE) || st.listeningMode() != 0;
    }

    /** Connected AND capability gate for mode actions (tile/widget/notification). */
    public boolean modeControllable() {
        return connection == Connection.CONNECTED && modeCapable();
    }

    /** Whether any battery readout may render for the active device. */
    public boolean batteryReadoutAllowed() {
        return connection == Connection.CONNECTED
                && CapabilityMatrix.readout(family(), CapabilityMatrix.Capability.BATTERY);
    }

    /** Short status tag used as a visible suffix (待验证 / 模拟器 / 真机验证 …). */
    public static String statusTag(CapabilityMatrix.Family family, CapabilityMatrix.Capability cap) {
        if (family == null) family = CapabilityMatrix.Family.UNKNOWN;
        switch (CapabilityMatrix.cell(family, cap).status) {
            case VERIFIED: return "真机验证";
            case SIMULATOR: return "模拟器";
            case PENDING: return "待验证";
            case READ_ONLY: return "只读";
            case UNSUPPORTED: return "不支持";
            default: return "未知";
        }
    }

    public boolean isFinding() {
        return finding;
    }

    public int scanRssi() {
        return scanRssi;
    }

    public long scanRssiAt() {
        return scanRssiAt;
    }

    /** Last BLE scan failure to show in the find-earbuds card, or null. */
    public String scanError() {
        return scanError;
    }

    public boolean gestureActive() {
        return gestureActive;
    }

    public String gestureStatus() {
        return gestureStatus;
    }

    public int callState() {
        return callState;
    }

    // ---- heart-rate monitoring (public API) --------------------------------
    public boolean heartRateEnabled() {
        return hrEnabled;
    }

    public HrState heartRate() {
        HrState s = hrCached;
        return s != null ? s : new HrState(HrStatus.OFF, 0, 0, 0, HR_WARMUP_SAMPLES, 0, -1, null, Collections.emptyList());
    }

    public int heartRateMax() {
        return Math.max(HeartRate.MIN_CONFIGURED_MAX_HR,
                Math.min(HeartRate.MAX_CONFIGURED_MAX_HR, prefInt(KEY_HR_MAX, HeartRate.DEFAULT_MAX_HR)));
    }

    public void setHeartRateMax(int v) {
        int clamped = Math.max(HeartRate.MIN_CONFIGURED_MAX_HR, Math.min(HeartRate.MAX_CONFIGURED_MAX_HR, v));
        prefs.edit().putInt(KEY_HR_MAX, clamped).apply();
        hrRefreshSnapshot();
        notifyChanged();
    }

    // ---- heart-rate last-session persistence and CSV export -----------------

    private void loadHrLast() {
        List<HeartRate.Sample> out = new ArrayList<>();
        long at = 0;
        try {
            at = prefs.getLong(KEY_HR_LAST_AT, 0);
            String raw = prefs.getString(KEY_HR_LAST, null);
            if (raw != null && !raw.isEmpty()) {
                for (String line : raw.split("\n")) {
                    int comma = line.indexOf(',');
                    if (comma <= 0 || comma >= line.length() - 1) continue;
                    long t = Long.parseLong(line.substring(0, comma).trim());
                    int bpm = Integer.parseInt(line.substring(comma + 1).trim());
                    if (t > 0 && bpm >= 20 && bpm <= 250) out.add(new HeartRate.Sample(bpm, 0, t));
                }
            }
        } catch (Throwable ignored) {
            out.clear();
        }
        if (out.size() > 3600) out = new ArrayList<>(out.subList(out.size() - 3600, out.size()));
        hrLastSamples = out;
        hrLastAt = at;
    }

    /** Persists the active session (last hour max) every 10 samples, or immediately when forced. */
    private void persistHrLast(boolean force) {
        if (demoMode) return;
        List<HeartRate.Sample> copy;
        synchronized (hrLock) {
            if (hrSamples.isEmpty()) return;
            if (!force && (hrPersistTick++ % 10) != 0) return;
            int from = Math.max(0, hrSamples.size() - 3600);
            copy = new ArrayList<>(hrSamples.subList(from, hrSamples.size()));
        }
        StringBuilder sb = new StringBuilder(copy.size() * 14);
        for (HeartRate.Sample sample : copy) {
            sb.append(sample.atMillis).append(',').append(sample.bpm).append('\n');
        }
        long now = System.currentTimeMillis();
        prefs.edit().putString(KEY_HR_LAST, sb.toString()).putLong(KEY_HR_LAST_AT, now).apply();
        synchronized (hrLock) {
            hrLastSamples = copy;
            hrLastAt = now;
        }
    }

    public int heartRateLastCount() {
        synchronized (hrLock) {
            return hrLastSamples.size();
        }
    }

    public long heartRateLastSavedAt() {
        synchronized (hrLock) {
            return hrLastAt;
        }
    }

    /** Active session samples when present, otherwise the persisted last session. */
    public List<HeartRate.Sample> heartRateSamplesForExport() {
        synchronized (hrLock) {
            if (!hrSamples.isEmpty()) return new ArrayList<>(hrSamples);
            return new ArrayList<>(hrLastSamples);
        }
    }

    /** CSV export of the active (or last saved) heart-rate session; empty when there is no data.
     *  The zone column is the HeartRate.zoneIndex (0..5) against the configured max HR. */
    public String heartRateCsv() {
        List<HeartRate.Sample> samples = heartRateSamplesForExport();
        if (samples.isEmpty()) return "";
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US);
        StringBuilder sb = new StringBuilder(samples.size() * 56 + 56);
        sb.append("epoch_ms,time_iso,bpm,zone\n");
        int maxHr = heartRateMax();
        for (HeartRate.Sample sample : samples) {
            if (sample == null || sample.atMillis <= 0) continue;
            sb.append(sample.atMillis).append(',')
                    .append(fmt.format(new Date(sample.atMillis))).append(',')
                    .append(sample.bpm).append(',')
                    .append(HeartRate.zoneIndex(sample.bpm, maxHr)).append('\n');
        }
        return sb.toString();
    }

    public boolean healthConnectAvailable() {
        // Guard before touching HealthConnectWriter so the class (and its API-34
        // Health Connect references) is never loaded on older Android releases.
        return Build.VERSION.SDK_INT >= 34 && HealthConnectWriter.available(app);
    }

    /** Writes the active (or last saved) heart rate session to platform Health Connect. */
    public void syncHeartRateToHealthConnect(final java.util.function.BiConsumer<Boolean, String> cb) {
        List<HeartRate.Sample> samples = heartRateSamplesForExport();
        HealthConnectWriter.write(app, samples, new HealthConnectWriter.Callback() {
            @Override public void done(boolean ok, String message) {
                if (cb != null) cb.accept(ok, message);
            }
        });
    }

    /** Powerbeats Pro 2 broadcasts standard BLE heart rate under "Powerbeats HR". */
    public static boolean heartRateBleDevice(Session.State st) {
        if (st == null) return false;
        return BleHeartRate.isPowerbeatsIdentity(st.name(), st.modelNumber());
    }

    /** False only for a known model without a heart-rate sensor (e.g. AirPods Pro 2). */
    public static boolean heartRateSupported(Session.State st) {
        if (st == null) return false;
        Models.Model m = st.model();
        if (m != null && m.has(Models.CAP_HEART_RATE)) return true;
        if (heartRateBleDevice(st)) return true;
        return m == null;
    }

    // ---- generic BLE heart-rate device selection ---------------------------

    public boolean hasGenericBleHeartRate() {
        String addr = prefStr(KEY_HR_BLE_ADDR, null);
        return addr != null && !addr.isEmpty();
    }

    public String genericBleHeartRateAddress() {
        return prefStr(KEY_HR_BLE_ADDR, null);
    }

    public String genericBleHeartRateName() {
        return prefStr(KEY_HR_BLE_NAME, null);
    }

    /** True while HR uses a standard BLE heart-rate source (selected device or connected Beats). */
    public boolean heartRateBleActive() {
        return hrBleMode || hasGenericBleHeartRate();
    }

    public void setGenericBleHeartRateDevice(String address, String name) {
        if (address == null || address.trim().isEmpty()) return;
        String addr = address.trim();
        String nm = name == null ? "" : name.trim();
        prefs.edit().putString(KEY_HR_BLE_ADDR, addr).putString(KEY_HR_BLE_NAME, nm).apply();
        restartHrAfterBleSelectionChange();
        notifyChanged();
    }

    public void clearGenericBleHeartRateDevice() {
        prefs.edit().remove(KEY_HR_BLE_ADDR).remove(KEY_HR_BLE_NAME).apply();
        restartHrAfterBleSelectionChange();
        notifyChanged();
    }

    private void restartHrAfterBleSelectionChange() {
        if (demoMode || !hrEnabled) return;
        postSession(() -> {
            if (!hrEnabled || demoMode) return;
            hrStopStream(true);
            hrRetryCount = 0;
            hrAutoRecoveryUsed = false;
            hrLocalRecovering = false;
            hrBeginAttempt();
        });
    }

    public void setHeartRateEnabled(boolean on) {
        if (on == hrEnabled) return;
        if (on) {
            hrEnabled = true;
            if (!demoMode) prefs.edit().putBoolean(KEY_HEART_RATE, true).apply();
            synchronized (hrLock) {
                hrClearDataLocked();
                if (demoMode) {
                    hrStatus = HrStatus.STARTING;
                } else if (connection != Connection.CONNECTED && !hasGenericBleHeartRate()) {
                    hrStatus = HrStatus.WAITING_FOR_DEVICE;
                } else if (!hasGenericBleHeartRate() && !heartRateSupported(state)) {
                    hrStatus = HrStatus.ERROR;
                    hrError = "当前耳机不支持心率监测（需 AirPods Pro 3、Powerbeats Pro 2 或选择 BLE 心率设备）";
                } else {
                    hrStatus = HrStatus.STARTING;
                }
                hrCached = buildHrSnapshotLocked();
            }
            if (demoMode) {
                startDemoHr();
            } else {
                postSession(this::hrOnEnabled);
            }
            notifyChanged();
        } else {
            hrEnabled = false;
            if (!demoMode) {
                persistHrLast(true);
                prefs.edit().putBoolean(KEY_HEART_RATE, false).apply();
            }
            stopDemoHr();
            synchronized (hrLock) {
                hrClearDataLocked();
                hrStatus = HrStatus.OFF;
                hrCached = buildHrSnapshotLocked();
            }
            if (!demoMode) postSession(() -> hrStopStream(true));
            notifyChanged();
        }
    }

    public void retryHeartRate() {
        if (!hrEnabled) {
            setHeartRateEnabled(true);
            return;
        }
        if (demoMode) {
            synchronized (hrLock) {
                hrClearDataLocked();
                hrStatus = HrStatus.STARTING;
                hrCached = buildHrSnapshotLocked();
            }
            startDemoHr();
            notifyChanged();
            return;
        }
        postSession(() -> {
            if (!hrEnabled) return;
            hrStopStream(true);
            hrRetryCount = 0;
            hrAutoRecoveryUsed = false;
            hrLocalRecovering = false;
            hrBeginAttempt();
        });
    }

    // ---- heart-rate monitoring (protocol, session thread) ------------------
    private HrState buildHrSnapshotLocked() {
        return new HrState(hrStatus, hrLiveBpm, hrLiveAt, hrWarmupDone, HR_WARMUP_SAMPLES,
                hrStartedAt, hrServiceId, hrError,
                Collections.unmodifiableList(new ArrayList<>(hrSamples)));
    }

    private void hrClearDataLocked() {
        hrSamples.clear();
        hrLiveBpm = 0;
        hrLiveAt = 0;
        hrStartedAt = 0;
        hrWarmupDone = 0;
        hrServiceId = -1;
        hrError = null;
    }

    private void hrRefreshSnapshot() {
        synchronized (hrLock) {
            hrCached = buildHrSnapshotLocked();
        }
    }

    private void hrUpdateStatus(HrStatus status, String error) {
        synchronized (hrLock) {
            hrStatus = status;
            hrError = error;
            hrCached = buildHrSnapshotLocked();
        }
        notifyChanged();
    }

    private void hrCancelTimer() {
        ScheduledFuture<?> f = hrTimer;
        hrTimer = null;
        if (f != null) f.cancel(false);
    }

    private void hrSchedule(long delayMs, final long gen, final Runnable task) {
        hrCancelTimer();
        try {
            hrTimer = scheduler.schedule(() -> postSession(() -> {
                try {
                    if (gen != hrAttemptGen) return;
                    task.run();
                } catch (Throwable t) {
                    Log.e(TAG, "heart-rate task failed", t);
                }
            }), delayMs, TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            Log.w(TAG, "heart-rate schedule failed: " + t);
        }
    }

    private void startDemoHr() {
        stopDemoHr();
        demoHrIndex = 0;
        // BLE heart-rate broadcast streams live samples immediately (no optical warm-up).
        demoHrWarmupLeft = heartRateBleDevice(state) ? 0 : HR_WARMUP_SAMPLES;
        demoHrRunning = true;
        main.removeCallbacks(demoHrTick);
        main.postDelayed(demoHrTick, 650);
    }

    private void stopDemoHr() {
        demoHrRunning = false;
        main.removeCallbacks(demoHrTick);
    }

    private void hrOnEnabled() {
        if (!hrEnabled || demoMode) return;
        hrCancelTimer();
        hrAttemptGen++;
        hrRetryCount = 0;
        hrAutoRecoveryUsed = false;
        hrLocalRecovering = false;
        hrResetStreamFlags();
        hrBeginAttempt();
    }

    private void hrResetStreamFlags() {
        hrStreamActive = false;
        hrNeedsStop = false;
        hrActiveServiceId = -1;
        hrStreamStarted = false;
        hrWarmupLeft = 0;
        hrLastSeq = -1;
        hrLastBpm = -1;
        hrLastAcceptedAt = 0;
        hrStage = "idle";
    }

    private void hrStopStream(boolean sendStop) {
        hrCancelTimer();
        hrAttemptGen++;
        bleHrClient.stop();
        hrBleMode = false;
        if (sendStop && hrConn != null && hrActiveServiceId > 0 && (hrStreamActive || hrNeedsStop)
                && connection == Connection.CONNECTED && session != null) {
            try {
                byte[] stop = hrConn.stopFrame(hrActiveServiceId);
                if (stop != null) sendFrame(stop);
            } catch (Throwable t) {
                Log.w(TAG, "hr stop frame failed: " + t);
            }
        }
        hrResetStreamFlags();
    }

    private void hrOnTransportLost(boolean keepAutoRecovery) {
        if (hasGenericBleHeartRate() && hrEnabled && !demoMode) {
            // A generic BLE heart-rate sensor does not depend on the AACP transport.
            hrConn = null;
            hrEarWorn = null;
            return;
        }
        hrCancelTimer();
        hrAttemptGen++;
        bleHrClient.stop();
        hrBleMode = false;
        hrResetStreamFlags();
        hrConn = null;
        hrRetryCount = 0;
        hrEarWorn = null;
        if (!keepAutoRecovery) hrAutoRecoveryUsed = false;
        if (hrEnabled && !demoMode) {
            HrStatus current;
            synchronized (hrLock) {
                current = hrStatus;
            }
            if (!(keepAutoRecovery && current == HrStatus.RECONNECTING)) {
                hrUpdateStatus(HrStatus.WAITING_FOR_DEVICE, null);
            }
        }
    }

    private boolean hrCanContinue(long gen) {
        return gen == hrAttemptGen && hrEnabled && !demoMode
                && connection == Connection.CONNECTED && session != null;
    }

    private void hrBeginAttempt() {
        if (!hrEnabled || demoMode) return;
        final boolean genericBle = hasGenericBleHeartRate();
        if (!genericBle && (connection != Connection.CONNECTED || session == null)) {
            hrUpdateStatus(HrStatus.WAITING_FOR_DEVICE, null);
            return;
        }
        if (!genericBle && !heartRateSupported(state)) {
            hrUpdateStatus(HrStatus.ERROR, "当前耳机不支持心率监测（需 AirPods Pro 3、Powerbeats Pro 2 或选择 BLE 心率设备）");
            return;
        }
        if (hrConn == null) hrConn = new HeartRate.Connection();
        if (!genericBle && Boolean.FALSE.equals(hrEarWorn)) {
            hrUpdateStatus(HrStatus.WAITING_TO_BE_WORN, null);
            return;
        }
        hrCancelTimer();
        final long gen = ++hrAttemptGen;
        hrResetStreamFlags();
        synchronized (hrLock) {
            hrWarmupDone = 0;
        }
        hrUpdateStatus(HrStatus.STARTING, null);
        if (heartRateBleDevice(state) || genericBle) {
            hrSendBleStart(gen);
            return;
        }
        if (gestureActive) {
            gestureActive = false;
            gestureStatus = "";
            removeGestureTimeout();
            doRequest(Session.REQ_HEAD_TRACKING_STOP);
            hrSchedule(220, gen, () -> hrSendInitFrames(gen, 0));
        } else {
            hrSendInitFrames(gen, 0);
        }
    }

    /**
     * The first HR attempt fires before device info necessarily arrives, so a
     * Powerbeats Pro 2 can briefly enter the AACP/RTBuddy path. Once InfoEvent
     * identifies it, switch the in-flight attempt to the BLE heart-rate path.
     */
    private void maybeSwitchHrToBle() {
        if (demoMode || thirdPartyMode || !hrEnabled || connection != Connection.CONNECTED || session == null) return;
        if (hrBleMode || !heartRateBleDevice(state)) return;
        HrStatus status;
        synchronized (hrLock) {
            status = hrStatus;
        }
        if (status != HrStatus.STARTING && status != HrStatus.CALIBRATING && status != HrStatus.RECONNECTING) return;
        hrStopStream(true);
        hrRetryCount = 0;
        hrAutoRecoveryUsed = false;
        hrLocalRecovering = false;
        hrBeginAttempt();
    }

    private void hrSendBleStart(final long gen) {
        hrBleMode = true;
        hrUpdateStatus(HrStatus.STARTING, null);
        hrSchedule(20000, gen, () -> hrOnBleTimeout(gen));
        final boolean generic = hasGenericBleHeartRate();
        final String addr = generic ? genericBleHeartRateAddress() : null;
        String nm = genericBleHeartRateName();
        final String hint = generic ? "未发现所选 BLE 心率设备（" + (nm == null || nm.isEmpty() ? addr : nm)
                + "）：请确认设备已开机并处于心率广播状态" : null;
        try {
            bleHrClient.start(new BleHeartRateClient.Listener() {
                @Override public void onConnected() {
                    // notifications subscribed; samples follow
                }

                @Override public void onSample(final BleHeartRate.Sample sample) {
                    postSession(() -> hrAcceptBleSample(gen, sample));
                }

                @Override public void onClosed(final String reason) {
                    postSession(() -> hrBleFailed(gen, reason));
                }
            }, addr, generic, hint);
        } catch (Throwable t) {
            hrBleFailed(gen, "BLE 心率启动失败：" + t.getMessage());
        }
    }

    private void hrAcceptBleSample(long gen, BleHeartRate.Sample sample) {
        if (gen != hrAttemptGen || !hrEnabled || demoMode || !hrBleMode) return;
        if (sample == null || sample.bpm < 30 || sample.bpm > 220) return;
        if (!hrStreamStarted) {
            hrStreamStarted = true;
            hrRetryCount = 0;
        }
        long wall = sample.atMillis > 0 ? sample.atMillis : System.currentTimeMillis();
        synchronized (hrLock) {
            if (hrStartedAt == 0) hrStartedAt = wall;
            hrSamples.add(new HeartRate.Sample(sample.bpm, 0, wall));
            while (hrSamples.size() > HR_SESSION_MAX_SAMPLES) hrSamples.remove(0);
            hrLiveBpm = sample.bpm;
            hrLiveAt = wall;
            hrWarmupDone = HR_WARMUP_SAMPLES;
            hrStatus = HrStatus.LIVE;
            hrError = null;
            hrCached = buildHrSnapshotLocked();
        }
        notifyChanged();
        persistHrLast(false);
        hrSchedule(15000, gen, () -> hrOnBleTimeout(gen));
    }

    private void hrOnBleTimeout(long gen) {
        if (gen != hrAttemptGen || !hrEnabled) return;
        if (!hrBleMode) return;
        boolean generic = hasGenericBleHeartRate();
        String msg;
        if (generic) {
            msg = hrStreamStarted ? "BLE 心率广播中断" : "等待 BLE 心率数据超时";
        } else {
            msg = hrStreamStarted ? "Powerbeats 心率广播中断" : "等待 Powerbeats HR 心率数据超时";
        }
        hrBleFailed(gen, msg);
    }

    private void hrBleFailed(long gen, String reason) {
        if (gen != hrAttemptGen) return;
        final boolean generic = hasGenericBleHeartRate();
        hrCancelTimer();
        bleHrClient.stop();
        hrBleMode = false;
        hrResetStreamFlags();
        final long nextGen = ++hrAttemptGen;
        if (!hrEnabled || (!generic && (connection != Connection.CONNECTED || session == null))) {
            if (hrEnabled) hrUpdateStatus(HrStatus.WAITING_FOR_DEVICE, null);
            return;
        }
        if (hrRetryCount < 1) {
            hrRetryCount++;
            hrUpdateStatus(HrStatus.RECONNECTING, null);
            hrSchedule(1200, nextGen, this::hrBeginAttempt);
            return;
        }
        String fallback = generic
                ? "未能连接 BLE 心率设备，请确认设备已开机并处于心率广播状态后重试"
                : "未能连接 Powerbeats HR 心率广播，请确认已在 Beats / 耳机上开启心率共享后重试";
        hrUpdateStatus(HrStatus.ERROR, reason != null && !reason.isEmpty() ? reason : fallback);
    }

    private void hrSendInitFrames(final long gen, final int step) {
        if (!hrCanContinue(gen)) return;
        switch (step) {
            case 0:
                sendFrame(HeartRate.connectServiceFrame(0));
                hrStage = "connect0";
                hrSchedule(180, gen, () -> hrSendInitFrames(gen, 1));
                break;
            case 1:
                sendFrame(HeartRate.capabilitiesServiceFrame(0));
                hrStage = "caps0";
                hrSchedule(220, gen, () -> hrSendInitFrames(gen, 2));
                break;
            case 2:
                sendFrame(HeartRate.connectServiceFrame(4));
                hrStage = "connect4";
                hrSchedule(180, gen, () -> hrSendInitFrames(gen, 3));
                break;
            case 3:
                sendFrame(HeartRate.capabilitiesServiceFrame(4));
                hrStage = "caps4";
                hrSchedule(220, gen, () -> hrAwaitService(gen, SystemClock.elapsedRealtime() + 1500));
                break;
            default:
                break;
        }
    }

    private void hrAwaitService(final long gen, final long deadline) {
        if (!hrCanContinue(gen)) return;
        HeartRate.Connection hc = hrConn;
        if (hc == null) {
            hrFailAttempt(gen);
            return;
        }
        if (hc.discoveredFromMetadata()) {
            hrSendHrmState(gen);
            return;
        }
        if (SystemClock.elapsedRealtime() >= deadline) {
            if (hc.serviceId() < 0) {
                hrFailAttempt(gen);
                return;
            }
            hrSendHrmState(gen);
            return;
        }
        hrSchedule(80, gen, () -> hrAwaitService(gen, deadline));
    }

    private void hrSendHrmState(final long gen) {
        if (!hrCanContinue(gen)) return;
        HeartRate.Connection hc = hrConn;
        Session s = session;
        if (hc == null || s == null) return;
        int svc = hc.serviceId();
        if (svc < 0) {
            hrFailAttempt(gen);
            return;
        }
        hrActiveServiceId = svc;
        hrStage = "enable";
        try {
            byte[] ctrlFrame = s.send(Messages.control(new Controls.Command(Controls.HRM_STATE, 1)));
            s.state.controls.put(Controls.HRM_STATE, new byte[]{1, 0, 0, 0});
            state = s.state.copy();
            sendFrame(ctrlFrame);
            hrNeedsStop = true;
            synchronized (hrLock) {
                hrServiceId = svc;
                hrCached = buildHrSnapshotLocked();
            }
            notifyChanged();
        } catch (Throwable t) {
            Log.w(TAG, "hr enable frame failed: " + t);
            hrFailAttempt(gen);
            return;
        }
        hrSchedule(120, gen, () -> hrSendStart(gen));
    }

    private void hrSendStart(final long gen) {
        if (!hrCanContinue(gen)) return;
        HeartRate.Connection hc = hrConn;
        if (hc == null || hrActiveServiceId < 0) {
            hrFailAttempt(gen);
            return;
        }
        try {
            byte[] start = hc.startFrame(hrActiveServiceId);
            if (start == null) {
                hrFailAttempt(gen);
                return;
            }
            sendFrame(start);
        } catch (Throwable t) {
            Log.w(TAG, "hr start frame failed: " + t);
            hrFailAttempt(gen);
            return;
        }
        hrStreamActive = true;
        hrNeedsStop = true;
        hrStreamStarted = false;
        hrWarmupLeft = HR_WARMUP_SAMPLES;
        hrLastSeq = -1;
        hrLastBpm = -1;
        hrLastAcceptedAt = 0;
        hrStage = "streaming";
        synchronized (hrLock) {
            hrWarmupDone = 0;
            hrCached = buildHrSnapshotLocked();
        }
        notifyChanged();
        hrSchedule(HR_FIRST_SAMPLE_TIMEOUT_MS, gen, () -> hrOnWatchdog(gen));
    }

    private void hrOnWatchdog(final long gen) {
        if (!hrCanContinue(gen) || !hrStreamActive) return;
        hrFailAttempt(gen);
    }

    private void hrFailAttempt(final long gen) {
        if (gen != hrAttemptGen) return;
        hrCancelTimer();
        if (hrConn != null && hrActiveServiceId > 0 && (hrStreamActive || hrNeedsStop)
                && connection == Connection.CONNECTED && session != null) {
            try {
                byte[] stop = hrConn.stopFrame(hrActiveServiceId);
                if (stop != null) sendFrame(stop);
            } catch (Throwable t) {
                Log.w(TAG, "hr failure stop failed: " + t);
            }
        }
        hrResetStreamFlags();
        final long nextGen = ++hrAttemptGen;
        if (!hrEnabled || connection != Connection.CONNECTED || session == null || demoMode) {
            if (hrEnabled) hrUpdateStatus(HrStatus.WAITING_FOR_DEVICE, null);
            return;
        }
        if (Boolean.FALSE.equals(hrEarWorn)) {
            hrUpdateStatus(HrStatus.WAITING_TO_BE_WORN, null);
            return;
        }
        hrUpdateStatus(HrStatus.RECONNECTING, null);
        if (hrRetryCount < 1) {
            hrRetryCount++;
            hrSchedule(300, nextGen, this::hrBeginAttempt);
            return;
        }
        if (!hrAutoRecoveryUsed) {
            hrReconnectTransport();
            return;
        }
        hrUpdateStatus(HrStatus.ERROR, "未能启动心率监测，请确认佩戴 AirPods Pro 3 后重试");
    }

    private void hrReconnectTransport() {
        final String target = address;
        if (target == null || target.isEmpty()) {
            hrUpdateStatus(HrStatus.ERROR, "未能启动心率监测，请重新连接耳机后重试");
            return;
        }
        hrLocalRecovering = true;
        hrAutoRecoveryUsed = true;
        hrUpdateStatus(HrStatus.RECONNECTING, null);
        try {
            scheduler.schedule(() -> postSession(() -> {
                try {
                    if (!hrEnabled || demoMode) {
                        hrLocalRecovering = false;
                        return;
                    }
                    if (connection == Connection.CONNECTING) return;
                    connect(target);
                    if (connection == Connection.DISCONNECTED) {
                        // connect() rejected the request before opening a session (permissions/adapter).
                        hrLocalRecovering = false;
                        hrOnTransportLost(false);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "hr transport reconnect failed", t);
                    hrLocalRecovering = false;
                    hrUpdateStatus(HrStatus.ERROR, "未能启动心率监测，请重试");
                }
            }), 150, TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            hrLocalRecovering = false;
            hrUpdateStatus(HrStatus.ERROR, "未能启动心率监测，请重试");
        }
    }

    private void hrHandleRtBuddyFrame(byte[] frame) {
        if (hrConn == null) {
            if (connection != Connection.CONNECTED) return;
            hrConn = new HeartRate.Connection();
        }
        HeartRate.DecodeResult result;
        try {
            result = hrConn.process(frame);
        } catch (Throwable t) {
            Log.w(TAG, "hr frame failed: " + t);
            return;
        }
        int svc = hrConn.serviceId();
        boolean changed;
        synchronized (hrLock) {
            changed = svc != hrServiceId;
            if (changed) {
                hrServiceId = svc;
                hrCached = buildHrSnapshotLocked();
            }
        }
        if (changed) notifyChanged();
        if (result != null && result.samples != null) {
            for (HeartRate.Sample sample : result.samples) {
                hrAcceptSample(sample);
            }
        }
    }

    private void hrAcceptSample(HeartRate.Sample sample) {
        if (sample == null || !hrEnabled || demoMode || !hrStreamActive
                || !hrCanContinue(hrAttemptGen)) return;
        if (sample.bpm < HeartRate.MIN_BPM || sample.bpm > HeartRate.MAX_BPM) return;
        long elapsed = SystemClock.elapsedRealtime();
        if (sample.sequence == hrLastSeq && sample.bpm == hrLastBpm
                && elapsed - hrLastAcceptedAt < 450) {
            return;
        }
        long wall = sample.atMillis > 0 ? sample.atMillis : System.currentTimeMillis();
        hrLastSeq = sample.sequence;
        hrLastBpm = sample.bpm;
        hrLastAcceptedAt = elapsed;
        final long gen = hrAttemptGen;
        if (!hrStreamStarted) {
            hrStreamStarted = true;
            hrRetryCount = 0;
        }
        if (hrWarmupLeft > 0) {
            hrWarmupLeft--;
            int done = HR_WARMUP_SAMPLES - hrWarmupLeft;
            synchronized (hrLock) {
                hrWarmupDone = done;
                hrStatus = HrStatus.CALIBRATING;
                hrError = null;
                hrCached = buildHrSnapshotLocked();
            }
            notifyChanged();
            hrSchedule(HR_STALL_TIMEOUT_MS, gen, () -> hrOnWatchdog(gen));
            return;
        }
        synchronized (hrLock) {
            if (hrStartedAt == 0) hrStartedAt = wall;
            hrSamples.add(sample);
            while (hrSamples.size() > HR_SESSION_MAX_SAMPLES) hrSamples.remove(0);
            hrLiveBpm = sample.bpm;
            hrLiveAt = wall;
            hrWarmupDone = HR_WARMUP_SAMPLES;
            hrStatus = HrStatus.LIVE;
            hrError = null;
            hrCached = buildHrSnapshotLocked();
        }
        notifyChanged();
        persistHrLast(false);
        hrSchedule(HR_STALL_TIMEOUT_MS, gen, () -> hrOnWatchdog(gen));
    }

    private void hrOnEarSummary(String summary) {
        if (summary == null || "unknown".equals(summary)) return;
        boolean worn = !"noneIn".equals(summary);
        Boolean prev = hrEarWorn;
        hrEarWorn = worn;
        if (demoMode || !hrEnabled) return;
        if (!worn) {
            if (prev == null || prev) {
                if (connection == Connection.CONNECTED) {
                    hrStopStream(true);
                    hrUpdateStatus(HrStatus.WAITING_TO_BE_WORN, null);
                }
            }
            return;
        }
        if (prev != null && !prev && connection == Connection.CONNECTED && session != null) {
            // Wearing a bud again resumes monitoring and allows a fresh recovery attempt.
            hrAutoRecoveryUsed = false;
            hrStopStream(false);
            hrRetryCount = 0;
            hrBeginAttempt();
        }
    }

    // ---- Xiaomi / Redmi / POCO earbuds (public API) ------------------------
    public boolean xiaomiMode() {
        return xiaomiMode;
    }

    public XiaomiState xiaomi() {
        return xiaomiSnap;
    }

    public void xiaomiSetNoise(final int mode) {
        if (mode < 0 || mode > 2) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                xNoise = mode;
                xNoiseLevel = 0;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setNoiseMode(mode);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int actual = mode;
                    int level = -1;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_NOISE_STATE);
                        byte[] v = cfg.get(XiaomiProtocol.CONFIG_NOISE_STATE);
                        if (v != null && v.length > 0) {
                            actual = v[0] & 0xFF;
                            level = v.length > 1 ? (v[1] & 0xFF) : 0;
                            readBack = true;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) {
                        err = "切换降噪失败：设备未返回配置项 11 状态";
                    } else if (actual != mode) {
                        err = "降噪模式未生效（读回 " + XiaomiProtocol.noiseName(actual) + "）";
                    }
                    synchronized (xiaomiLock) {
                        xNoise = actual;
                        xNoiseLevel = level;
                        if (err == null) xError = null;
                        xUpdatedAt = System.currentTimeMillis();
                        xiaomiSnap = buildXiaomiLocked();
                    }
                } else {
                    err = "切换降噪失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "切换降噪失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiSetEq(final int preset) {
        if (preset < 0 || preset > 255) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                xEqPreset = preset;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_EQ_PRESET, new byte[]{(byte) preset});
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int actual = preset;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_EQ_PRESET);
                        byte[] v = cfg.get(XiaomiProtocol.CONFIG_EQ_PRESET);
                        if (v != null && v.length > 0) {
                            actual = v[0] & 0xFF;
                            readBack = true;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) {
                        err = "该机型未返回均衡器状态，可能不支持此预设";
                    } else if (actual != preset) {
                        err = "该机型未接受此均衡器预设（读回 " + XiaomiProtocol.eqPresetName(actual) + "）";
                    }
                    synchronized (xiaomiLock) {
                        xEqPreset = actual;
                        if (err == null) xError = null;
                        xUpdatedAt = System.currentTimeMillis();
                        xiaomiSnap = buildXiaomiLocked();
                    }
                } else {
                    err = "该机型不支持此均衡器预设（" + XiaomiProtocol.statusName(rsp.status()) + "）";
                }
            } catch (Throwable t) {
                err = "设置均衡器失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiFind(final boolean ring) {
        if (demoMode) {
            synchronized (xiaomiLock) {
                xRinging = ring;
                xError = null;
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_FIND_DEVICE,
                        XiaomiProtocol.findDeviceValue(ring, 3));
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    synchronized (xiaomiLock) {
                        xRinging = ring;
                        xError = null;
                        xiaomiSnap = buildXiaomiLocked();
                    }
                } else {
                    err = "查找耳机失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "查找耳机失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiRefresh() {
        if (demoMode) {
            notifyChanged();
            return;
        }
        final long gen = connectGeneration;
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            pollXiaomi(gen);
        });
    }

    public void xiaomiSetNoiseLevel(final int level) {
        if (demoMode) {
            String err = null;
            synchronized (xiaomiLock) {
                if (xNoise <= 0) err = "请先切换到降噪或通透模式，再调整等级";
                else if (!XiaomiProtocol.isNoiseLevelSupported(xNoise, level)) err = "当前降噪模式不支持该等级";
                else {
                    xNoiseLevel = level;
                    xError = null;
                }
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            int mode;
            synchronized (xiaomiLock) {
                mode = xNoise;
            }
            if (mode < 0 || mode > 2) {
                setXiaomiError("请先设置降噪模式，再调整降噪等级");
                xiaomiPublish();
                return;
            }
            if (mode == XiaomiProtocol.NOISE_OFF) {
                setXiaomiError("请先切换到降噪或通透模式，再调整等级");
                xiaomiPublish();
                return;
            }
            if (!XiaomiProtocol.isNoiseLevelSupported(mode, level)) {
                setXiaomiError("当前降噪模式不支持该等级");
                xiaomiPublish();
                return;
            }
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_NOISE_STATE,
                        XiaomiProtocol.noiseLevelValue(mode, level));
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int actualMode = mode;
                    int actualLevel = -1;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_NOISE_STATE);
                        byte[] v = cfg.get(XiaomiProtocol.CONFIG_NOISE_STATE);
                        if (v != null && v.length > 0) {
                            actualMode = v[0] & 0xFF;
                            actualLevel = v.length > 1 ? (v[1] & 0xFF) : -1;
                            readBack = true;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) err = "设置降噪等级失败：设备未返回配置项 11 状态";
                    else if (actualLevel != level) err = "该机型不支持此降噪等级（读回 " + actualLevel + "）";
                    synchronized (xiaomiLock) {
                        xNoise = actualMode;
                        xNoiseLevel = actualLevel;
                        if (err == null) xError = null;
                        xUpdatedAt = System.currentTimeMillis();
                        xiaomiSnap = buildXiaomiLocked();
                    }
                } else {
                    err = "设置降噪等级失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "设置降噪等级失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiSetConfigBool(final int configId, final boolean on) {
        if (configId != XiaomiProtocol.CONFIG_AUTO_ANSWER && configId != XiaomiProtocol.CONFIG_DUAL_CONNECTION
                && configId != XiaomiProtocol.CONFIG_VIRTUAL_SURROUND && configId != XiaomiProtocol.CONFIG_AUTO_ANC
                && configId != XiaomiProtocol.CONFIG_LOW_LATENCY && configId != XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME
                && configId != XiaomiProtocol.CONFIG_ADAPTIVE_SOUND && configId != XiaomiProtocol.CONFIG_PROMPT_SOUNDS
                && configId != XiaomiProtocol.CONFIG_PERSONALIZED_NOISE
                && configId != XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION
                && configId != XiaomiProtocol.CONFIG_SMART_NOISE
                && configId != XiaomiProtocol.CONFIG_ASSISTANT_WAKE) {
            return;
        }
        if (demoMode) {
            synchronized (xiaomiLock) {
                setXiaomiBoolFieldLocked(configId, on ? 1 : 0);
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String label = xiaomiAdvancedName(configId);
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(configId, new byte[]{(byte) (on ? 1 : 0)});
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int actual = -1;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(configId);
                        if (cfg.containsKey(configId)) {
                            actual = isNonZeroSwitchConfig(configId)
                                    ? parseSwitchConfig(cfg.get(configId))
                                    : parseBoolConfig(cfg.get(configId));
                            readBack = true;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) {
                        err = label + "设置失败：设备未返回配置项 " + configId;
                    } else if (actual != (on ? 1 : 0)) {
                        err = label + "未生效（读回 " + (actual < 0 ? "未知" : actual) + "）";
                    }
                    synchronized (xiaomiLock) {
                        if (actual >= 0) setXiaomiBoolFieldLocked(configId, actual);
                        if (err == null) xError = null;
                        xUpdatedAt = System.currentTimeMillis();
                        xiaomiSnap = buildXiaomiLocked();
                    }
                } else {
                    err = label + "设置失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = label + "设置失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    private static boolean isNonZeroSwitchConfig(int configId) {
        return configId == XiaomiProtocol.CONFIG_SMART_NOISE
                || configId == XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION;
    }

    private static String xiaomiAdvancedName(int configId) {
        switch (configId) {
            case XiaomiProtocol.CONFIG_AUTO_ANSWER: return "自动接听";
            case XiaomiProtocol.CONFIG_DUAL_CONNECTION: return "双连接";
            case XiaomiProtocol.CONFIG_VIRTUAL_SURROUND: return "虚拟环绕";
            case XiaomiProtocol.CONFIG_AUTO_ANC: return "自动降噪";
            case XiaomiProtocol.CONFIG_LOW_LATENCY: return "低延迟模式";
            case XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME: return "自适应音量";
            case XiaomiProtocol.CONFIG_ADAPTIVE_SOUND: return "自适应音效";
            case XiaomiProtocol.CONFIG_PROMPT_SOUNDS: return "提示音";
            case XiaomiProtocol.CONFIG_PERSONALIZED_NOISE: return "个性化降噪";
            case XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION: return "可听度自适应";
            case XiaomiProtocol.CONFIG_SMART_NOISE: return "智能降噪";
            case XiaomiProtocol.CONFIG_ASSISTANT_WAKE: return "语音助手唤醒";
            default: return "配置项 " + configId;
        }
    }

    private void setXiaomiBoolFieldLocked(int configId, int value) {
        switch (configId) {
            case XiaomiProtocol.CONFIG_AUTO_ANSWER: xAutoAnswer = value; break;
            case XiaomiProtocol.CONFIG_DUAL_CONNECTION: xDualConnection = value; break;
            case XiaomiProtocol.CONFIG_VIRTUAL_SURROUND: xVirtualSurround = value; break;
            case XiaomiProtocol.CONFIG_AUTO_ANC: xAdaptiveNoise = value; break;
            case XiaomiProtocol.CONFIG_LOW_LATENCY: xLowLatency = value; break;
            case XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME: xAdaptiveVolume = value; break;
            case XiaomiProtocol.CONFIG_ADAPTIVE_SOUND: xAdaptiveSound = value; break;
            case XiaomiProtocol.CONFIG_PROMPT_SOUNDS: xPromptSounds = value; break;
            case XiaomiProtocol.CONFIG_PERSONALIZED_NOISE: xPersonalizedNoise = value; break;
            case XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION: xAudibilityAdapt = value; break;
            case XiaomiProtocol.CONFIG_SMART_NOISE: xSmartNoise = value; break;
            case XiaomiProtocol.CONFIG_ASSISTANT_WAKE: xAssistantWake = value; break;
            default: break;
        }
    }

    /** side: 0 left, 1 right. Writes one config-2 triple and leaves the other side untouched (0xFF). */
    public void xiaomiSetTouch(final int slot, final int side, final int action) {
        if (slot != XiaomiProtocol.TOUCH_SLOT_SINGLE && slot != XiaomiProtocol.TOUCH_SLOT_DOUBLE
                && slot != XiaomiProtocol.TOUCH_SLOT_TRIPLE && slot != XiaomiProtocol.TOUCH_SLOT_LONG) return;
        if (side != 0 && side != 1) return;
        if (action < 0 || action > 255) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                updateXiaomiTouchLocked(slot, side, action);
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                byte[] value = XiaomiProtocol.encodeTouchSlot(slot,
                        side == 0 ? action : XiaomiProtocol.TOUCH_UNCHANGED,
                        side == 1 ? action : XiaomiProtocol.TOUCH_UNCHANGED);
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_TOUCH_CONTROLS, value);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    byte[] actualRaw = null;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_TOUCH_CONTROLS);
                        if (cfg.containsKey(XiaomiProtocol.CONFIG_TOUCH_CONTROLS)) {
                            actualRaw = cfg.get(XiaomiProtocol.CONFIG_TOUCH_CONTROLS);
                            readBack = actualRaw != null && actualRaw.length >= 3;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) {
                        err = "设置触控失败：设备未返回配置项 2";
                    } else {
                        int[] got = XiaomiProtocol.touchForSlot(actualRaw, slot);
                        if (got == null || got[side] != action) {
                            err = "该机型未接受此触控动作";
                        }
                        synchronized (xiaomiLock) {
                            xTouchRaw = actualRaw.clone();
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = "设置触控失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "设置触控失败：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    private void updateXiaomiTouchLocked(int slot, int side, int action) {
        byte[] arr = xTouchRaw == null ? new byte[0] : xTouchRaw.clone();
        int idx = -1;
        for (int i = 0; i + 2 < arr.length; i += 3) {
            int s = arr[i] & 0xFF;
            if (s == slot || (slot == XiaomiProtocol.TOUCH_SLOT_SINGLE && s == 0)) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            int oldLen = arr.length;
            arr = java.util.Arrays.copyOf(arr, oldLen + 3);
            arr[oldLen] = (byte) slot;
            arr[oldLen + 1] = 8; // none
            arr[oldLen + 2] = 8;
            idx = oldLen;
        }
        if (side == 0) arr[idx + 1] = (byte) action;
        else arr[idx + 2] = (byte) action;
        xTouchRaw = arr;
    }

    // ---- Xiaomi extended controls (0.9.0) ----------------------------------

    public void xiaomiSetSceneMode(int mode) {
        final byte[] value = XiaomiProtocol.sceneRenderingValue(mode);
        if (value == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xSceneMode >= 0) xSceneMode = mode;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_SCENE_RENDERING, value, mode, "设置场景渲染",
                v -> XiaomiProtocol.parseSceneRendering(v), v -> xSceneMode = v);
    }

    public void xiaomiSetSpatialMode(int mode) {
        final byte[] value = XiaomiProtocol.spatialAudioModeValue(mode);
        if (value == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xSpatialMode >= 0) xSpatialMode = mode;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_SPATIAL_AUDIO_MODE, value, mode, "设置空间音频模式",
                v -> XiaomiProtocol.parseSpatialAudioMode(v), v -> xSpatialMode = v);
    }

    public void xiaomiSetImmersion(int mode) {
        final byte[] value = XiaomiProtocol.commutingImmersionValue(mode);
        if (value == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xImmersion >= 0) xImmersion = mode;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        if (connection != Connection.CONNECTED) return;
        int inEar;
        synchronized (xiaomiLock) {
            inEar = xInEar;
        }
        if (inEar < 0 || !bothEarsWorn(inEar)) {
            setXiaomiError("请先佩戴双耳，再切换通勤沉浸模式");
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_COMMUTING_IMMERSION, value, mode, "设置通勤沉浸模式",
                v -> XiaomiProtocol.parseCommutingImmersion(v), v -> xImmersion = v);
    }

    private static boolean bothEarsWorn(int inEarRaw) {
        XiaomiProtocol.InEarState ie = XiaomiProtocol.parseInEar(inEarRaw);
        return ie.leftWorn && ie.rightWorn;
    }

    public void xiaomiSetCallAnswer(int code) {
        final byte[] value = XiaomiProtocol.autoAnswerDelayValue(code);
        if (value == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xCallAnswer >= 0) xCallAnswer = code;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_AUTO_ANSWER_DELAY, value, code, "设置自动接听延时",
                v -> XiaomiProtocol.parseAutoAnswerDelay(v), v -> xCallAnswer = v);
    }

    public void xiaomiSetPromptVolume(int value) {
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xPromptVolume < 0) return;
                int lo = xPromptVolumeMin >= 0 ? xPromptVolumeMin : 0;
                int hi = xPromptVolumeMax >= xPromptVolumeMin && xPromptVolumeMax >= 0 ? xPromptVolumeMax : 255;
                xPromptVolume = Math.max(lo, Math.min(hi, value));
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        int lo, hi, cur;
        synchronized (xiaomiLock) {
            lo = xPromptVolumeMin;
            hi = xPromptVolumeMax;
            cur = xPromptVolume;
        }
        if (lo < 0 || hi < lo) {
            setXiaomiError("当前机型未提供提示音音量范围");
            xiaomiPublish();
            return;
        }
        final int v = Math.max(lo, Math.min(hi, value));
        if (cur == v) return;
        final byte[] payload = XiaomiProtocol.promptVolumeValue(v);
        if (payload == null) return;
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_PROMPT_VOLUME, payload, v, "设置提示音音量",
                raw -> {
                    XiaomiProtocol.PromptVolume pv = XiaomiProtocol.parsePromptVolume(raw);
                    return pv == null ? -1 : pv.current;
                }, got -> xPromptVolume = got);
    }

    /** Config 10: long-press noise cycle mask per side (bits 1 off, 2 ANC, 4 transparency). */
    public void xiaomiSetNoiseCycle(int side, int mask) {
        final byte[] payload = XiaomiProtocol.noiseCycleValue(side, mask);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xCycleLeft < 0 || xCycleRight < 0) return;
                if (side == 0) xCycleLeft = mask;
                else xCycleRight = mask;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_NOISE_CYCLE, payload);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int[] actual = null;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_NOISE_CYCLE);
                        if (cfg.containsKey(XiaomiProtocol.CONFIG_NOISE_CYCLE)) {
                            actual = XiaomiProtocol.parseNoiseCycle(cfg.get(XiaomiProtocol.CONFIG_NOISE_CYCLE));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (actual == null) {
                        err = "设置长按降噪循环失败：设备未返回配置项 10";
                    } else {
                        int got = side == 0 ? actual[0] : actual[1];
                        if (got != mask) err = "该机型未接受此循环组合（读回 " + got + "）";
                        synchronized (xiaomiLock) {
                            xCycleLeft = actual[0];
                            xCycleRight = actual[1];
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = "设置长按降噪循环失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "设置长按降噪循环异常：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    // ---- Xiaomi spatial audio bitfield (29), personal HRTF (85/87), swim length (84) ----

    public void xiaomiSetSpatialAudio(boolean on) {
        xiaomiSetSpatialField(0, on ? 1 : 0);
    }

    public void xiaomiSetHeadTracking(boolean on) {
        xiaomiSetSpatialField(1, on ? 1 : 0);
    }

    public void xiaomiSetSpatialPreference(int pref) {
        if (pref < 0 || pref > 1) return;
        xiaomiSetSpatialField(2, pref);
    }

    private void xiaomiSetSpatialField(int field, int value) {
        int raw;
        synchronized (xiaomiLock) {
            raw = xSpatialRaw;
        }
        if (raw < 0) return;
        boolean spatial = XiaomiProtocol.spatialAudioEnabled(raw);
        boolean head = XiaomiProtocol.spatialHeadTracking(raw);
        int pref = XiaomiProtocol.spatialAudioPreference(raw);
        String label;
        if (field == 0) {
            spatial = value != 0;
            label = "空间音频开关";
        } else if (field == 1) {
            head = value != 0;
            label = "头部追踪开关";
        } else {
            pref = value;
            label = "空间音频音质偏好";
        }
        final byte[] payload = XiaomiProtocol.encodeSpatialAudio(raw, spatial, head, pref);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                xSpatialRaw = payload[0] & 0xFF;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        final int expected = payload[0] & 0xFF;
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_SPATIAL_AUDIO, payload, expected, label,
                v -> XiaomiProtocol.parseSpatialAudioRaw(v), v -> xSpatialRaw = v);
    }

    public void xiaomiSetPersonalSpatial(boolean on) {
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xPersonalSpatialReady != 1) return;
                xPersonalSpatialOn = on ? 1 : 0;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        int ready;
        synchronized (xiaomiLock) {
            ready = xPersonalSpatialReady;
        }
        if (ready != 1) {
            setXiaomiError("尚未创建个性化空间音频配置，无法开启（测量需小米官方音频算法，本应用不支持）");
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_PERSONAL_SPATIAL_ON, new byte[]{(byte) (on ? 1 : 0)},
                on ? 1 : 0, "个性化空间音频",
                v -> XiaomiProtocol.parsePersonalSpatialFlag(v), v -> xPersonalSpatialOn = v);
    }

    public void xiaomiSetSwimLength(int code) {
        final byte[] payload = XiaomiProtocol.swimLengthValue(code);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xSwimLength < 0) return;
                xSwimLength = code;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_SWIM_LENGTH, payload, code, "设置泳池长度",
                v -> XiaomiProtocol.parseSwimLength(v), v -> xSwimLength = v);
    }

    // ---- Xiaomi custom equalizer (config 55) -------------------------------

    public void xiaomiSetCustomEqGains(int[] gains) {
        XiaomiState snap = xiaomiSnap;
        final XiaomiProtocol.CustomEq eq = snap == null ? null : snap.customEq;
        if (eq == null || gains == null || gains.length != eq.bandCount) return;
        final int[] wanted = new int[eq.bandCount];
        for (int i = 0; i < wanted.length; i++) wanted[i] = eq.clampGain(gains[i]);
        final byte[] payload = XiaomiProtocol.customEqWriteValue(eq, wanted);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                xCustomEq = eq.withGains(wanted);
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_CUSTOM_EQ, payload);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    XiaomiProtocol.CustomEq actual = null;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_CUSTOM_EQ);
                        if (cfg.containsKey(XiaomiProtocol.CONFIG_CUSTOM_EQ)) {
                            actual = XiaomiProtocol.parseCustomEq(cfg.get(XiaomiProtocol.CONFIG_CUSTOM_EQ));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (actual == null) {
                        err = "设置自定义均衡失败：设备未返回有效的配置项 55 报告";
                    } else {
                        boolean same = actual.bandCount == wanted.length;
                        if (same) {
                            for (int i = 0; i < wanted.length; i++) {
                                if (actual.gains[i] != wanted[i]) {
                                    same = false;
                                    break;
                                }
                            }
                        }
                        if (!same) err = "自定义均衡未完全生效（已显示设备读回值）";
                        synchronized (xiaomiLock) {
                            xCustomEq = actual;
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = "设置自定义均衡失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "设置自定义均衡异常：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiResetCustomEq() {
        XiaomiProtocol.CustomEq eq = xiaomiSnap == null ? null : xiaomiSnap.customEq;
        if (eq == null) return;
        if (demoMode) {
            int[] zeros = new int[eq.bandCount];
            synchronized (xiaomiLock) {
                xCustomEq = eq.withGains(zeros);
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_CUSTOM_EQ,
                        XiaomiProtocol.customEqResetValue());
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    XiaomiProtocol.CustomEq actual = null;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_CUSTOM_EQ);
                        if (cfg.containsKey(XiaomiProtocol.CONFIG_CUSTOM_EQ)) {
                            actual = XiaomiProtocol.parseCustomEq(cfg.get(XiaomiProtocol.CONFIG_CUSTOM_EQ));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (actual == null) {
                        err = "重置自定义均衡失败：设备未返回配置项 55 报告";
                    } else {
                        synchronized (xiaomiLock) {
                            xCustomEq = actual;
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = "重置自定义均衡失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "重置自定义均衡异常：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    /** Shared write + readback + rollback-to-device-value helper for Xiaomi config items. */
    private void xiaomiWriteConfigChecked(final int configId, final byte[] payload, final int expected,
                                         final String label,
                                         final java.util.function.Function<byte[], Integer> parser,
                                         final java.util.function.IntConsumer apply) {
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(configId, payload);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    int actual = -1;
                    boolean readBack = false;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(configId);
                        if (cfg.containsKey(configId)) {
                            Integer parsed = parser.apply(cfg.get(configId));
                            if (parsed != null && parsed >= 0) {
                                actual = parsed;
                                readBack = true;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!readBack) {
                        err = label + "失败：设备未返回配置项 " + configId;
                    } else if (actual != expected) {
                        err = label + "未生效（读回 " + actual + "）";
                    }
                    if (readBack) {
                        synchronized (xiaomiLock) {
                            apply.accept(actual);
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = label + "失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = label + "异常：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    /** Config 116: adjusts the case prompt volume (0..steps-1 reported by config 115) for kind 0/1/2. */
    public void xiaomiSetCaseSoundVolume(final int kind, int volume) {
        if (kind < 0 || kind > 2 || volume < 0) return;
        int steps;
        synchronized (xiaomiLock) {
            steps = xCaseSteps[kind];
        }
        if (steps < 1) {
            setXiaomiError("当前设备未上报充电盒提示音设置（配置项 115）");
            xiaomiPublish();
            return;
        }
        final int target = Math.min(volume, steps - 1);
        final byte[] payload = XiaomiProtocol.caseSoundVolumeValue(kind, target);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                xCaseVolumes[kind] = target;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            String err = null;
            String kindName = XiaomiProtocol.caseSoundKindName(kind);
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_CASE_SOUND_WRITE, payload);
                if (rsp.status() == XiaomiProtocol.STATUS_OK) {
                    XiaomiProtocol.CaseSoundSetting[] actual = null;
                    try {
                        Map<Integer, byte[]> cfg = xiaomiClient.getConfig(XiaomiProtocol.CONFIG_CASE_SOUND_SETTINGS);
                        if (cfg.containsKey(XiaomiProtocol.CONFIG_CASE_SOUND_SETTINGS)) {
                            actual = XiaomiProtocol.parseCaseSoundSettings(cfg.get(XiaomiProtocol.CONFIG_CASE_SOUND_SETTINGS));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (actual == null) {
                        err = "设置" + kindName + "提示音音量失败：设备未返回配置项 115 状态";
                    } else {
                        int got = -1;
                        for (XiaomiProtocol.CaseSoundSetting c : actual) {
                            if (c.kind == kind) {
                                got = c.volume;
                                break;
                            }
                        }
                        if (got < 0) err = "设置" + kindName + "提示音音量失败：设备未返回该类型";
                        else if (got != target) err = kindName + "提示音音量未生效（读回 " + got + "）";
                        synchronized (xiaomiLock) {
                            for (XiaomiProtocol.CaseSoundSetting c : actual) {
                                xCaseVolumes[c.kind] = c.volume;
                                xCaseSteps[c.kind] = c.steps;
                            }
                            if (err == null) xError = null;
                            xUpdatedAt = System.currentTimeMillis();
                            xiaomiSnap = buildXiaomiLocked();
                        }
                    }
                } else {
                    err = "设置" + kindName + "提示音音量失败：" + XiaomiProtocol.statusName(rsp.status());
                }
            } catch (Throwable t) {
                err = "设置" + kindName + "提示音音量异常：" + friendlyXiaomiError(t);
            }
            if (err != null) setXiaomiError(err);
            xiaomiPublish();
        });
    }

    public void xiaomiSetDialogueDuration(int index) {
        final byte[] payload = XiaomiProtocol.dialogueDurationValue(index);
        if (payload == null) return;
        if (demoMode) {
            synchronized (xiaomiLock) {
                if (xDialogueDuration < 0) return;
                xDialogueDuration = index;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        xiaomiWriteConfigChecked(XiaomiProtocol.CONFIG_ASSISTANT_DIALOGUE, payload, index, "设置连续对话时长",
                v -> (v != null && v.length > 0 && (v[0] & 0xFF) <= 2) ? (v[0] & 0xFF) : -1,
                v -> xDialogueDuration = v);
    }

    // ---- Xiaomi ear-tip fit test (config 60/61/62) -------------------------

    public void xiaomiStartFitTest() {
        if (demoMode) {
            if (xFitSupport != 1) {
                setXiaomiError("当前演示机型不支持耳塞贴合度测试");
                xiaomiPublish();
                return;
            }
            cancelFitTimers();
            synchronized (xiaomiLock) {
                xFitRunning = true;
                xFitLeft = xFitRight = -1;
                xError = null;
                xUpdatedAt = System.currentTimeMillis();
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            fitDemoResult = () -> {
                if (!demoMode || !xiaomiMode || !xFitRunning) return;
                synchronized (xiaomiLock) {
                    xFitLeft = 1;
                    xFitRight = 1;
                    xFitRunning = false;
                    xError = null;
                    xUpdatedAt = System.currentTimeMillis();
                    xiaomiSnap = buildXiaomiLocked();
                }
                cancelFitTimers();
                xiaomiPublish();
            };
            main.postDelayed(fitDemoResult, 1800);
            return;
        }
        if (connection != Connection.CONNECTED) return;
        if (xFitSupport != 1) {
            setXiaomiError("当前耳机不支持耳塞贴合度测试（配置项 62 未开启）");
            xiaomiPublish();
            return;
        }
        final long gen = connectGeneration;
        synchronized (xiaomiLock) {
            if (xFitRunning) return;
            xFitRunning = true;
            xFitLeft = xFitRight = -1;
            xError = null;
            xUpdatedAt = System.currentTimeMillis();
            xiaomiSnap = buildXiaomiLocked();
        }
        xiaomiPublish();
        xiaomiExec.execute(() -> {
            if (gen != connectGeneration || !xiaomiMode || connection != Connection.CONNECTED) return;
            try {
                XiaomiProtocol.Frame rsp = xiaomiClient.setConfig(XiaomiProtocol.CONFIG_FIT_TEST, new byte[]{1});
                if (rsp.status() != XiaomiProtocol.STATUS_OK) {
                    failFitTest(gen, "启动贴合度测试失败：" + XiaomiProtocol.statusName(rsp.status()));
                    return;
                }
                startFitToneAndTimeout(gen);
            } catch (Throwable t) {
                failFitTest(gen, "启动贴合度测试失败：" + friendlyXiaomiError(t));
            }
        });
    }

    public void xiaomiStopFitTest() {
        if (demoMode) {
            if (!xFitRunning) return;
            cancelFitTimers();
            synchronized (xiaomiLock) {
                xFitRunning = false;
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
            return;
        }
        if (!xFitRunning) return;
        endFitTest(true);
        synchronized (xiaomiLock) {
            xiaomiSnap = buildXiaomiLocked();
        }
        xiaomiPublish();
    }

    private void startFitToneAndTimeout(final long gen) {
        main.post(() -> {
            if (gen != connectGeneration || !xiaomiMode || !xFitRunning) return;
            fitTone.start();
            removeFitTimeout();
            fitTimeout = () -> {
                if (gen != connectGeneration || !xFitRunning) return;
                endFitTest(true);
                setXiaomiError("贴合度测试超时：未收到耳机测量结果，请保持双耳佩戴后重试");
                xiaomiPublish();
            };
            main.postDelayed(fitTimeout, 12000);
        });
    }

    private void failFitTest(long gen, String msg) {
        if (gen != connectGeneration) return;
        endFitTest(false);
        setXiaomiError(msg);
        xiaomiPublish();
    }

    /** Stops tone/timers and optionally asks the earbuds to end the test. */
    private void endFitTest(boolean sendStop) {
        cancelFitTimers();
        boolean wasRunning = xFitRunning;
        xFitRunning = false;
        if (sendStop) {
            xiaomiExec.execute(() -> {
                if (!xiaomiMode || connection != Connection.CONNECTED) return;
                try {
                    xiaomiClient.setConfig(XiaomiProtocol.CONFIG_FIT_TEST, new byte[]{0});
                } catch (Throwable ignored) {
                }
            });
        }
    }

    private void cancelFitTimers() {
        fitTone.stop();
        removeFitTimeout();
        Runnable demo = fitDemoResult;
        fitDemoResult = null;
        if (demo != null) main.removeCallbacks(demo);
    }

    private void removeFitTimeout() {
        Runnable t = fitTimeout;
        fitTimeout = null;
        if (t != null) main.removeCallbacks(t);
    }

    private void resetXiaomiExtrasLocked() {
        xAdaptiveSound = xPromptSounds = xPersonalizedNoise = xSmartNoise = xAudibilityAdapt = -1;
        xSceneMode = xSpatialMode = xImmersion = xCallAnswer = -1;
        xPromptVolume = xPromptVolumeMin = xPromptVolumeMax = -1;
        xFitSupport = xFitLeft = xFitRight = -1;
        xCycleLeft = xCycleRight = -1;
        xSpatialRaw = xPersonalSpatialReady = xPersonalSpatialOn = xSwimLength = -1;
        xAssistantWake = xDialogueDuration = -1;
        java.util.Arrays.fill(xCaseVolumes, -1);
        java.util.Arrays.fill(xCaseSteps, -1);
        xCustomEq = null;
        xFitRunning = false;
    }

    // ---- Xiaomi private helpers (xiaomiExec) -------------------------------
    private static XiaomiState emptyXiaomi() {
        return new XiaomiState(null, null, null, null, -1, -1, -1, -1, -1,
                false, false, false, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, null, false, null, null, 0,
                BatteryStamp.UNKNOWN);
    }

    private XiaomiState buildXiaomiLocked() {
        XiaomiAdvanced adv = new XiaomiAdvanced(xAdaptiveSound, xPromptSounds, xPersonalizedNoise, xSmartNoise,
                xAudibilityAdapt, xSceneMode, xSpatialMode, xImmersion, xCallAnswer,
                xPromptVolume, xPromptVolumeMin, xPromptVolumeMax,
                xFitSupport, xFitLeft, xFitRight, xFitRunning, xCycleLeft, xCycleRight,
                xAssistantWake, xDialogueDuration,
                xSpatialRaw, xPersonalSpatialReady, xPersonalSpatialOn, xSwimLength,
                xCaseVolumes, xCaseSteps);
        return new XiaomiState(xName, xVersion, xSerial, xError, xVendor, xProduct,
                xLeft, xRight, xCase, xLeftCharging, xRightCharging, xCaseCharging,
                xNoise, xNoiseLevel, xEqPreset, xInEar,
                xAutoAnswer, xDualConnection, xLowLatency, xAdaptiveVolume,
                xAdaptiveNoise, xVirtualSurround, xTouchRaw == null ? null : xTouchRaw.clone(),
                xRinging, adv, xCustomEq, xUpdatedAt, xBattery);
    }

    private static int parseBoolConfig(byte[] v) {
        if (v == null || v.length == 0) return -1;
        int b = v[0] & 0xFF;
        if (b == 0) return 0;
        if (b == 1) return 1;
        return -1;
    }

    private void setXiaomiError(String err) {
        synchronized (xiaomiLock) {
            xError = err;
            xiaomiSnap = buildXiaomiLocked();
        }
    }

    private void xiaomiPublish() {
        try {
            if ((!demoMode || debugSurfaces || debugLowBattery) && xiaomiMode && connection == Connection.CONNECTED) {
                XiaomiState snap = xiaomiSnap;
                if (snap != null) {
                    recordBatteryValues(address, snap.left, snap.right, -1, snap.caseLevel,
                            snap.battery == null ? 0L : snap.battery.at);
                }
                checkXiaomiLowBattery();
            }
        } catch (Throwable t) {
            Log.w(TAG, "xiaomi low battery: " + t);
        }
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
    }

    private void checkXiaomiLowBattery() {
        if (demoMode && !debugLowBattery) return;
        if (!CapabilityMatrix.readout(CapabilityMatrix.Family.XIAOMI, CapabilityMatrix.Capability.BATTERY)) {
            xiaomiBatteryAlerted = false;
            return;
        }
        int threshold = evalLowBatteryThreshold();
        if (threshold <= 0) {
            xiaomiBatteryAlerted = false;
            return;
        }
        XiaomiState xs = xiaomiSnap;
        Policy.LowBatteryResult hit = Policy.lowBatteryHit(threshold,
                Policy.level(xs.left, xs.leftCharging),
                Policy.level(xs.right, xs.rightCharging),
                null,
                Policy.level(xs.caseLevel, xs.caseCharging));
        if (hit.isLow() && !xiaomiBatteryAlerted) {
            xiaomiBatteryAlerted = true;
            String which;
            if (hit.hit == Policy.LowBatteryHit.LEFT) which = "左耳";
            else if (hit.hit == Policy.LowBatteryHit.RIGHT) which = "右耳";
            else which = "充电盒";
            PodNotify.alert(app, xs.displayName(), which + "电量 " + hit.level + "%，请注意充电");
        } else if (!hit.isLow() && xiaomiBatteryAlerted) {
            boolean recovered = true;
            if (xs.left >= 0 && !xs.leftCharging && xs.left <= threshold + 5) recovered = false;
            if (xs.right >= 0 && !xs.rightCharging && xs.right <= threshold + 5) recovered = false;
            if (xs.caseLevel >= 0 && !xs.caseCharging && xs.caseLevel <= threshold + 5) recovered = false;
            if (recovered) xiaomiBatteryAlerted = false;
        }
    }

    private String remoteNameSafe(String target) {
        try {
            BluetoothAdapter a = adapter();
            if (a == null || target == null) return null;
            if (app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null;
            return a.getRemoteDevice(target).getName();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Watch/band targets must never enter AirPods / Xiaomi / third-party earbud paths. */
    private boolean isWatchTarget(String target) {
        if (target == null || target.isEmpty()) return false;
        if (DeviceProfiles.isWatchLike(profileName(target))) return true;
        if (DeviceProfiles.isWatchLike(remoteNameSafe(target))) return true;
        String savedAddr = prefStr(KEY_ADDRESS, null);
        return savedAddr != null && savedAddr.equalsIgnoreCase(target)
                && DeviceProfiles.isWatchLike(prefStr(KEY_NAME, null));
    }

    private static int deviceSortRank(String name) {
        switch (DeviceProfiles.kindOf(name)) {
            case AIRPODS: return 4;
            case XIAOMI_BUDS: return 3;
            case THIRD_PARTY_BUDS: return 2;
            case WATCH: return 1;
            default: return 0;
        }
    }

    /** Remember how a scan result was classified so later GATT/connect calls keep the route. */
    public void rememberScanHint(String address, String name, boolean xiaomi, boolean thirdParty,
                                 Brands.Brand brand, BluetoothDevice device) {
        if (address == null || address.trim().isEmpty()) return;
        String clean = name == null ? "" : name.trim();
        if ("未知设备".equals(clean)) clean = "";
        synchronized (connectHints) {
            ConnectHint old = connectHints.get(address.toUpperCase(Locale.ROOT));
            if (old != null) {
                if (clean.isEmpty()) clean = old.name;
                if (!xiaomi) xiaomi = old.xiaomi;
                if (!thirdParty) thirdParty = old.thirdParty;
                if (brand == null) brand = old.brand;
                if (device == null) device = old.device;
            }
            connectHints.put(address.toUpperCase(Locale.ROOT),
                    new ConnectHint(clean, xiaomi, thirdParty, brand, device));
        }
    }

    /**
     * Remember the newest Fast Pair 0xFE2C battery advertisement for one address,
     * parsed on the calling (scan) thread. Only shown-with-known-level payloads are kept.
     */
    public void rememberFastPair(String address, byte[] serviceData) {
        if (address == null || address.trim().isEmpty() || serviceData == null) return;
        FastPair.Battery b;
        try {
            b = FastPair.parse(serviceData);
        } catch (Throwable t) {
            return;
        }
        if (b == null || !b.shown || !b.hasKnownLevel()) return;
        synchronized (fastPairBatts) {
            fastPairBatts.put(address.toUpperCase(Locale.ROOT),
                    new Object[]{b, SystemClock.uptimeMillis()});
        }
    }

    /** Recent Fast Pair battery label for one address (≤10 min old), or "". */
    public String fastPairLabel(String target) {
        if (target == null || target.isEmpty()) return "";
        synchronized (fastPairBatts) {
            Object[] hit = fastPairBatts.get(target.toUpperCase(Locale.ROOT));
            if (hit == null) return "";
            long age = SystemClock.uptimeMillis() - (Long) hit[1];
            if (age > 10 * 60 * 1000L) return "";
            return FastPair.describe((FastPair.Battery) hit[0]);
        }
    }

    private ConnectHint hintFor(String target) {
        if (target == null || target.isEmpty()) return null;
        synchronized (connectHints) {
            return connectHints.get(target.toUpperCase(Locale.ROOT));
        }
    }

    /** Connect using scan-result classification hints (does not change legacy callers). */
    public void connectWithHint(String target, String name, boolean xiaomi, boolean thirdParty,
                                Brands.Brand brand, BluetoothDevice device) {
        rememberScanHint(target, name, xiaomi, thirdParty, brand, device);
        connect(target);
    }

    private boolean resolveXiaomi(String target) {
        if (target == null || target.isEmpty()) return false;
        if (isWatchTarget(target)) return false;
        ConnectHint hint = hintFor(target);
        if (hint != null && (hint.xiaomi || XiaomiProtocol.isXiaomiName(hint.name))) return true;
        if (xiaomiMode && target.equalsIgnoreCase(address)) return true;
        String prefAddr = prefStr(KEY_ADDRESS, null);
        if (prefAddr != null && prefAddr.equalsIgnoreCase(target)
                && BRAND_XIAOMI.equals(prefStr(KEY_BRAND, ""))) return true;
        for (Profile p : profiles()) {
            if (target.equalsIgnoreCase(p.address) && XiaomiProtocol.isXiaomiName(p.name)) return true;
        }
        try {
            BluetoothAdapter a = adapter();
            if (a != null && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                BluetoothDevice d = a.getRemoteDevice(target);
                if (XiaomiProtocol.isXiaomiName(d.getName())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void connectXiaomi(final String target, final BluetoothAdapter adapter) {
        diag("connectXiaomi target=" + Diag.maskAddress(target));
        stopThirdPartyPoll();
        clearReconnect();
        userDisconnected = false;
        error = null;
        address = target;
        connection = Connection.CONNECTING;
        xiaomiMode = true;
        thirdPartyMode = false;
        thirdPartyClient.close();
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked("");
        }
        xiaomiBatteryAlerted = false;
        prefs.edit().putString(KEY_ADDRESS, target).putString(KEY_BRAND, BRAND_XIAOMI).apply();
        updateScan(); // stop any AirPods BLE proximity/find scanning
        cancelXiaomiPoll();
        cancelFitTimers();
        xiaomiClient.close();
        postSession(this::teardownSession);
        state = new Session.State(); // drop any previous AACP model before the CONNECTING snapshot
        ConnectHint connectHint = hintFor(target);
        synchronized (xiaomiLock) {
            xError = null;
            String customName = customXiaomiName(target);
            if ((customName == null || customName.isEmpty()) && connectHint != null && !connectHint.name.isEmpty()) {
                customName = connectHint.name;
            }
            xName = (customName != null && !customName.isEmpty()) ? customName : prefStr(KEY_NAME, "小米耳机");
            xRinging = false;
            xNoise = -1;
            xNoiseLevel = -1;
            xEqPreset = -1;
            xInEar = -1;
            xAutoAnswer = xDualConnection = xLowLatency = xAdaptiveVolume = -1;
            xAdaptiveNoise = xVirtualSurround = -1;
            xTouchRaw = null;
            xLeft = xRight = xCase = -1;
            xLeftCharging = xRightCharging = xCaseCharging = false;
            xBattery = BatteryStamp.UNKNOWN;
            resetXiaomiExtrasLocked();
            xiaomiSnap = buildXiaomiLocked();
        }
        PodService.ensureRunning(app);
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
        final long gen = ++connectGeneration;
        xiaomiExec.execute(() -> {
            if (gen != connectGeneration || !xiaomiMode) return;
            try {
                xiaomiClient.open(app, adapter, target, connectHint == null ? null : connectHint.device,
                        new XiaomiClient.Listener() {
                    @Override public void onReady(XiaomiProtocol.TargetInfo info, Map<Integer, byte[]> config) {
                        xiaomiExec.execute(() -> handleXiaomiReady(gen, info, config));
                    }

                    @Override public void onConfigNotified(final Map<Integer, byte[]> config) {
                        xiaomiExec.execute(() -> handleXiaomiNotified(gen, config));
                    }

                    @Override public void onClosed(final String reason) {
                        xiaomiExec.execute(() -> handleXiaomiClosed(gen, reason));
                    }
                });
            } catch (final Throwable t) {
                final String reason = friendlyXiaomiError(t);
                xiaomiExec.execute(() -> handleXiaomiClosed(gen, reason));
            }
        });
    }

    private void handleXiaomiNotified(long gen, Map<Integer, byte[]> config) {
        if (gen != connectGeneration || !xiaomiMode || connection != Connection.CONNECTED || config == null) return;
        boolean fitResult = XiaomiProtocol.parseFitResult(config.get(XiaomiProtocol.CONFIG_FIT_RESULT)) != null;
        boolean fitFinished = false;
        synchronized (xiaomiLock) {
            xError = null;
            applyXiaomiLocked(null, config);
            byte[] find = config.get(XiaomiProtocol.CONFIG_FIND_DEVICE);
            if (find != null && find.length > 0) xRinging = (find[0] & 0xFF) != 0;
            if (fitResult && xFitRunning) {
                xFitRunning = false;
                fitFinished = true;
            }
            xiaomiSnap = buildXiaomiLocked();
        }
        if (fitFinished) endFitTest(true);
        xiaomiPublish();
    }

    private void handleXiaomiReady(long gen, XiaomiProtocol.TargetInfo info, Map<Integer, byte[]> config) {
        if (gen != connectGeneration || !xiaomiMode) return;
        diag("xiaomi ready name=" + (info == null ? "?" : info.name) + " version=" + (info == null ? "?" : info.version));
        diag("xiaomi trace: " + xiaomiClient.traceText());
        connection = Connection.CONNECTED;
        error = null;
        reconnectAttempt = 0;
        if (xiaomiOtaRebooted) {
            xiaomiOtaRebooted = false;
            xiaomiOtaMessage = "已重新连接，请确认固件版本";
        }
        recordConnectAttempt(true);
        String customName = customXiaomiName(address);
        synchronized (xiaomiLock) {
            xError = null;
            xRinging = false;
            applyXiaomiLocked(info, config);
            if (customName != null && !customName.isEmpty()) xName = customName;
            xiaomiSnap = buildXiaomiLocked();
        }
        if (customName != null && !customName.isEmpty()) {
            prefs.edit().putString(KEY_NAME, customName).apply();
            rememberProfile(address, customName, null, null);
        } else if (info != null && info.name != null && !info.name.isEmpty()) {
            prefs.edit().putString(KEY_NAME, info.name).apply();
            rememberProfile(address, info.name, null, null);
        }
        PodService.ensureRunning(app);
        xiaomiPublish();
        startXiaomiPoll(gen);
    }

    private void applyXiaomiLocked(XiaomiProtocol.TargetInfo info, Map<Integer, byte[]> config) {
        if (info != null) {
            if (info.name != null && !info.name.isEmpty()) xName = info.name;
            if (info.version != null) xVersion = info.version;
            xVendor = info.vendor;
            xProduct = info.product;
            xLeft = info.left.level;
            xRight = info.right.level;
            xCase = info.caseBattery.level;
            xLeftCharging = info.left.charging;
            xRightCharging = info.right.charging;
            xCaseCharging = info.caseBattery.charging;
            if (info.hasMultiBattery()) {
                xBattery = BatteryStamp.readback(xBattery, System.currentTimeMillis(),
                        BatteryStamp.Source.XIAOMI_READBACK, true);
            }
        }
        if (config != null) {
            byte[] eq = config.get(XiaomiProtocol.CONFIG_EQ_PRESET);
            if (eq != null && eq.length > 0) xEqPreset = eq[0] & 0xFF;
            byte[] ns = config.get(XiaomiProtocol.CONFIG_NOISE_STATE);
            if (ns != null && ns.length > 0) {
                xNoise = ns[0] & 0xFF;
                xNoiseLevel = ns.length > 1 ? (ns[1] & 0xFF) : -1;
            }
            byte[] ie = config.get(XiaomiProtocol.CONFIG_IN_EAR);
            if (ie != null && ie.length > 0) xInEar = ie[0] & 0xFF;
            byte[] ser = config.get(XiaomiProtocol.CONFIG_SERIAL);
            if (ser != null && ser.length > 0) {
                xSerial = new String(ser, StandardCharsets.UTF_8).replace("\0", "").trim();
            }
            byte[] touch = config.get(XiaomiProtocol.CONFIG_TOUCH_CONTROLS);
            if (touch != null && touch.length >= 3) xTouchRaw = touch.clone();
            if (config.containsKey(XiaomiProtocol.CONFIG_AUTO_ANSWER)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_AUTO_ANSWER));
                if (v >= 0) xAutoAnswer = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_DUAL_CONNECTION)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_DUAL_CONNECTION));
                if (v >= 0) xDualConnection = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_LOW_LATENCY)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_LOW_LATENCY));
                if (v >= 0) xLowLatency = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_ADAPTIVE_VOLUME));
                if (v >= 0) xAdaptiveVolume = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_AUTO_ANC)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_AUTO_ANC));
                if (v >= 0) xAdaptiveNoise = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_VIRTUAL_SURROUND)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_VIRTUAL_SURROUND));
                if (v >= 0) xVirtualSurround = v;
            }
            // 0.9.0 extended configs
            if (config.containsKey(XiaomiProtocol.CONFIG_ADAPTIVE_SOUND)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_ADAPTIVE_SOUND));
                if (v >= 0) xAdaptiveSound = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_PROMPT_SOUNDS)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_PROMPT_SOUNDS));
                if (v >= 0) xPromptSounds = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_PERSONALIZED_NOISE)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_PERSONALIZED_NOISE));
                if (v >= 0) xPersonalizedNoise = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_SMART_NOISE)) {
                int v = parseSwitchConfig(config.get(XiaomiProtocol.CONFIG_SMART_NOISE));
                if (v >= 0) xSmartNoise = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION)) {
                int v = parseSwitchConfig(config.get(XiaomiProtocol.CONFIG_AUDIBILITY_ADAPTATION));
                if (v >= 0) xAudibilityAdapt = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_SCENE_RENDERING)) {
                int v = XiaomiProtocol.parseSceneRendering(config.get(XiaomiProtocol.CONFIG_SCENE_RENDERING));
                if (v >= 0) xSceneMode = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_SPATIAL_AUDIO_MODE)) {
                int v = XiaomiProtocol.parseSpatialAudioMode(config.get(XiaomiProtocol.CONFIG_SPATIAL_AUDIO_MODE));
                if (v >= 0) xSpatialMode = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_COMMUTING_IMMERSION)) {
                int v = XiaomiProtocol.parseCommutingImmersion(config.get(XiaomiProtocol.CONFIG_COMMUTING_IMMERSION));
                if (v >= 0) xImmersion = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_AUTO_ANSWER_DELAY)) {
                int v = XiaomiProtocol.parseAutoAnswerDelay(config.get(XiaomiProtocol.CONFIG_AUTO_ANSWER_DELAY));
                if (v >= 0) xCallAnswer = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_PROMPT_VOLUME)) {
                XiaomiProtocol.PromptVolume pv = XiaomiProtocol.parsePromptVolume(config.get(XiaomiProtocol.CONFIG_PROMPT_VOLUME));
                if (pv != null) {
                    xPromptVolume = pv.current;
                    if (pv.hasRange) {
                        xPromptVolumeMin = pv.minimum;
                        xPromptVolumeMax = pv.maximum;
                    }
                }
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_FIT_SUPPORT)) {
                byte[] fs = config.get(XiaomiProtocol.CONFIG_FIT_SUPPORT);
                if (fs != null && fs.length > 0) xFitSupport = (fs[0] & 0xFF) != 0 ? 1 : 0;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_FIT_RESULT)) {
                int[] fit = XiaomiProtocol.parseFitResult(config.get(XiaomiProtocol.CONFIG_FIT_RESULT));
                if (fit != null) {
                    xFitLeft = fit[0];
                    xFitRight = fit[1];
                }
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_NOISE_CYCLE)) {
                int[] cyc = XiaomiProtocol.parseNoiseCycle(config.get(XiaomiProtocol.CONFIG_NOISE_CYCLE));
                if (cyc != null) {
                    xCycleLeft = cyc[0];
                    xCycleRight = cyc[1];
                }
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_SPATIAL_AUDIO)) {
                int v = XiaomiProtocol.parseSpatialAudioRaw(config.get(XiaomiProtocol.CONFIG_SPATIAL_AUDIO));
                if (v >= 0) xSpatialRaw = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_PERSONAL_SPATIAL_READY)) {
                int v = XiaomiProtocol.parsePersonalSpatialFlag(config.get(XiaomiProtocol.CONFIG_PERSONAL_SPATIAL_READY));
                if (v >= 0) xPersonalSpatialReady = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_PERSONAL_SPATIAL_ON)) {
                int v = XiaomiProtocol.parsePersonalSpatialFlag(config.get(XiaomiProtocol.CONFIG_PERSONAL_SPATIAL_ON));
                if (v >= 0) xPersonalSpatialOn = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_SWIM_LENGTH)) {
                int v = XiaomiProtocol.parseSwimLength(config.get(XiaomiProtocol.CONFIG_SWIM_LENGTH));
                if (v >= 0) xSwimLength = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_ASSISTANT_WAKE)) {
                int v = parseBoolConfig(config.get(XiaomiProtocol.CONFIG_ASSISTANT_WAKE));
                if (v >= 0) xAssistantWake = v;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_ASSISTANT_DIALOGUE)) {
                byte[] v = config.get(XiaomiProtocol.CONFIG_ASSISTANT_DIALOGUE);
                if (v != null && v.length > 0 && (v[0] & 0xFF) <= 2) xDialogueDuration = v[0] & 0xFF;
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_CASE_SOUND_SETTINGS)) {
                XiaomiProtocol.CaseSoundSetting[] cs = XiaomiProtocol.parseCaseSoundSettings(
                        config.get(XiaomiProtocol.CONFIG_CASE_SOUND_SETTINGS));
                if (cs != null) {
                    for (XiaomiProtocol.CaseSoundSetting c : cs) {
                        xCaseVolumes[c.kind] = c.volume;
                        xCaseSteps[c.kind] = c.steps;
                    }
                }
            }
            if (config.containsKey(XiaomiProtocol.CONFIG_CUSTOM_EQ)) {
                XiaomiProtocol.CustomEq ceq = XiaomiProtocol.parseCustomEq(config.get(XiaomiProtocol.CONFIG_CUSTOM_EQ));
                if (ceq != null) xCustomEq = ceq;
            }
        }
        xUpdatedAt = System.currentTimeMillis();
    }

    /** Smart-noise/audibility configs use "0 = off, nonzero = on" rather than strict 0/1. */
    private static int parseSwitchConfig(byte[] v) {
        if (v == null || v.length == 0) return -1;
        return (v[0] & 0xFF) != 0 ? 1 : 0;
    }

    private void startXiaomiPoll(final long gen) {
        cancelXiaomiPoll();
        try {
            xiaomiPoll = scheduler.scheduleWithFixedDelay(() -> xiaomiExec.execute(() -> {
                if (gen != connectGeneration || !xiaomiMode || connection != Connection.CONNECTED) return;
                pollXiaomi(gen);
            }), 30, 30, TimeUnit.SECONDS);
        } catch (Throwable t) {
            Log.w(TAG, "xiaomi poll schedule: " + t);
        }
    }

    private void cancelXiaomiPoll() {
        ScheduledFuture<?> f = xiaomiPoll;
        xiaomiPoll = null;
        if (f != null) f.cancel(false);
    }

    private void pollXiaomi(long gen) {
        try {
            XiaomiProtocol.TargetInfo info = xiaomiClient.getTargetInfo();
            Map<Integer, byte[]> cfg = xiaomiClient.getAllConfig();
            if (gen != connectGeneration) return;
            synchronized (xiaomiLock) {
                xError = null;
                applyXiaomiLocked(info, cfg);
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
        } catch (Throwable t) {
            handleXiaomiClosed(gen, friendlyXiaomiError(t));
        }
    }

    private void handleXiaomiClosed(long gen, String reason) {
        if (gen != connectGeneration) return;
        diag("xiaomi closed: " + reason);
        String xiaomiTrace = xiaomiClient.traceText();
        if (!xiaomiTrace.isEmpty()) diag("xiaomi trace: " + xiaomiTrace);
        cancelXiaomiPoll();
        cancelFitTimers();
        xFitRunning = false;
        xiaomiClient.close();
        if (xiaomiOtaRebooted && !userDisconnected) {
            xiaomiOtaRebooted = false;
            connection = Connection.DISCONNECTED;
            error = null;
            reconnectAttempt = 0;
            xiaomiOtaMessage = "固件更新完成，耳机重启中，正在自动重连…";
            diag("xiaomi post-ota reboot disconnect; scheduling reconnect");
            scheduleReconnect();
            error = xiaomiOtaMessage;
            updateNotification();
            persistWidgetSnapshot();
            notifyChanged();
            return;
        }
        boolean wasConnected = connection == Connection.CONNECTED;
        boolean wasConnecting = connection == Connection.CONNECTING;
        if ((wasConnected || wasConnecting) && !userDisconnected) recordConnectAttempt(false);
        connection = Connection.DISCONNECTED;
        error = reason;
        if (!wasConnected && !userDisconnected) {
            // First-attempt failure: append a short actionable hint derived from the link trace.
            String guide = XiaomiConnectGuide.suggest(xiaomiTrace, reason);
            if (!guide.isEmpty()) {
                error = error + " " + guide;
                diag("connect guide: " + guide);
            }
        }
        xiaomiBatteryAlerted = false;
        synchronized (xiaomiLock) {
            xError = error;
            xRinging = false;
            xBattery = BatteryStamp.UNKNOWN;
            xiaomiSnap = buildXiaomiLocked();
        }
        boolean retrying = Policy.shouldRetryReconnect(wasConnected, wasConnecting, userDisconnected,
                autoReconnect(), reconnectAttempt);
        if (retrying) {
            scheduleReconnect();
        } else {
            if (reconnectAttempt >= Policy.MAX_RECONNECT_ATTEMPTS) {
                error = (reason != null ? reason + "；" : "") + "自动重连失败，请手动重连";
                reconnectAttempt = 0;
            }
            PodNotify.clear(app);
            PodService.stop(app);
        }
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
    }

    private static String friendlyXiaomiError(Throwable t) {
        if (t == null) return "未知错误";
        String m = t.getMessage();
        if (m == null || m.trim().isEmpty()) m = t.getClass().getSimpleName();
        if (m.contains("Connection refused") || m.contains("ECONNREFUSED")) return "耳机拒绝了控制通道连接（请先在系统蓝牙中连接并佩戴耳机）";
        if (m.contains("Service discovery failed") || m.contains("read failed") || m.contains("socket closed")
                || m.contains("无法建立小米/Redmi 控制通道")) {
            return "无法打开 RCSP 控制串口（请确认耳机已与手机配对并连接，或该型号仅支持 BLE 通道）：" + m;
        }
        return m;
    }

    // ---- third-party earbuds (OPPO / HUAWEI / vivo, standard BLE GATT) -----
    private static ThirdPartyState emptyThirdParty() {
        return new ThirdPartyState("", "", "", "", "", "", "", "", "", "", "", -1, false, 0,
                BatteryStamp.UNKNOWN, null);
    }

    private ThirdPartyState buildThirdPartyLocked() {
        return new ThirdPartyState(tpName, thirdPartyBrand, tpAddress, tpManufacturer, tpModel, tpFirmware,
                tpSerial, tpSoftware, tpSystemId, tpPnpId, tpError, tpBattery, tpGattConnected, tpUpdatedAt,
                tpBatteryStamp, tpBatteryStatus);
    }

    private void resetThirdPartyLocked(String brandKey) {
        thirdPartyBrand = brandKey == null ? "" : brandKey;
        tpName = "";
        tpAddress = "";
        tpManufacturer = tpModel = tpFirmware = tpSerial = "";
        tpSoftware = tpSystemId = tpPnpId = "";
        tpBatteryStatus = null;
        tpError = "";
        tpBattery = -1;
        tpGattConnected = false;
        tpUpdatedAt = 0;
        tpBatteryStamp = BatteryStamp.UNKNOWN;
        thirdPartySnap = buildThirdPartyLocked();
    }

    public boolean thirdPartyMode() {
        return thirdPartyMode;
    }

    public ThirdPartyState thirdParty() {
        return thirdPartySnap;
    }

    public Brands.Brand thirdPartyBrand() {
        return Brands.fromKey(thirdPartyBrand);
    }

    /** True when the address belongs to a saved or named OPPO / HUAWEI / vivo accessory. */
    private Brands.Brand resolveThirdPartyBrand(String target) {
        if (target == null || target.isEmpty()) return null;
        if (isWatchTarget(target)) return null;
        ConnectHint hint = hintFor(target);
        if (hint != null) {
            if (hint.thirdParty && hint.brand != null && Brands.isThirdParty(hint.brand)) return hint.brand;
            if (XiaomiProtocol.isXiaomiName(hint.name)) return null;
        }
        if (thirdPartyMode && target.equalsIgnoreCase(address)) {
            Brands.Brand cur = Brands.fromKey(thirdPartyBrand);
            if (Brands.isThirdParty(cur)) return cur;
        }
        String prefAddr = prefStr(KEY_ADDRESS, null);
        if (prefAddr != null && prefAddr.equalsIgnoreCase(target)) {
            Brands.Brand b = Brands.fromKey(prefStr(KEY_BRAND, ""));
            if (Brands.isThirdParty(b)) return b;
        }
        for (Profile p : profiles()) {
            if (target.equalsIgnoreCase(p.address)) {
                Brands.Brand b = Brands.detect(p.name);
                if (Brands.isThirdParty(b)) return b;
            }
        }
        try {
            BluetoothAdapter a = adapter();
            if (a != null && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                BluetoothDevice d = a.getRemoteDevice(target);
                Brands.Brand b = Brands.detect(d.getName());
                if (Brands.isThirdParty(b)) return b;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void connectThirdParty(final String target, final BluetoothAdapter adapter, final Brands.Brand brand) {
        diag("connectThirdParty target=" + Diag.maskAddress(target) + " brand=" + Brands.key(brand));
        stopThirdPartyPoll();
        clearReconnect();
        clearBondRetry();
        userDisconnected = false;
        error = null;
        address = target;
        connection = Connection.CONNECTING;
        thirdPartyMode = true;
        tpBatteryAlerted = false;
        thirdPartyBrand = Brands.key(brand);
        if (xiaomiMode) {
            xiaomiMode = false;
            cancelXiaomiPoll();
            cancelFitTimers();
            xiaomiClient.close();
            synchronized (xiaomiLock) {
                xRinging = false;
                xError = null;
                xBattery = BatteryStamp.UNKNOWN;
                xiaomiSnap = buildXiaomiLocked();
            }
        }
        postSession(this::teardownSession);
        state = new Session.State(); // drop any previous AACP model before the CONNECTING snapshot
        updateScan();
        ConnectHint tpConnectHint = hintFor(target);
        String resolvedName = profileName(target);
        if (resolvedName == null || resolvedName.isEmpty()) {
            String prefAddr = prefStr(KEY_ADDRESS, null);
            if (prefAddr != null && prefAddr.equalsIgnoreCase(target)) resolvedName = prefStr(KEY_NAME, null);
        }
        if ((resolvedName == null || resolvedName.isEmpty()) && tpConnectHint != null && !tpConnectHint.name.isEmpty()) {
            resolvedName = tpConnectHint.name;
        }
        if (resolvedName == null || resolvedName.isEmpty()) {
            try {
                BluetoothDevice rd = tpConnectHint != null && tpConnectHint.device != null
                        ? tpConnectHint.device : adapter.getRemoteDevice(target);
                resolvedName = rd.getName();
            } catch (Throwable ignored) {
            }
        }
        synchronized (thirdPartyLock) {
            tpName = resolvedName == null ? "" : resolvedName;
            tpAddress = target;
            tpManufacturer = tpModel = tpFirmware = tpSerial = "";
            tpSoftware = tpSystemId = tpPnpId = "";
            tpBatteryStatus = null;
            tpError = "";
            tpBattery = -1;
            tpGattConnected = false;
            tpUpdatedAt = System.currentTimeMillis();
            tpBatteryStamp = BatteryStamp.UNKNOWN;
            thirdPartySnap = buildThirdPartyLocked();
        }
        prefs.edit().putString(KEY_ADDRESS, target).putString(KEY_BRAND, Brands.key(brand)).apply();
        if (resolvedName != null && !resolvedName.isEmpty()) rememberProfile(target, resolvedName, null, null);
        PodService.ensureRunning(app);
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
        final long gen = ++connectGeneration;
        BluetoothDevice tpDevice = tpConnectHint != null && tpConnectHint.device != null
                ? tpConnectHint.device : null;
        try {
            HiddenApi.connectProfiles(app, tpDevice != null ? tpDevice : adapter.getRemoteDevice(target));
        } catch (Throwable ignored) {
        }
        try {
            thirdPartyClient.open(adapter, target, tpDevice, new ThirdPartyClient.Listener() {
                @Override
                public void onBattery(final int percent) {
                    main.post(() -> handleThirdPartyBattery(gen, percent));
                }

                @Override
                public void onBatteryStatus(final int level, final boolean charging,
                                            final boolean discharging, final boolean unavailable) {
                    main.post(() -> handleThirdPartyBatteryStatus(gen, level, charging, discharging, unavailable));
                }

                @Override
                public void onInfo(final String manufacturer, final String model, final String firmware, final String serial) {
                    main.post(() -> handleThirdPartyInfo(gen, manufacturer, model, firmware, serial));
                }

                @Override
                public void onExtendedInfo(final String softwareRevision, final String systemId, final String pnpId) {
                    main.post(() -> handleThirdPartyExtendedInfo(gen, softwareRevision, systemId, pnpId));
                }

                @Override
                public void onGattState(final boolean connected) {
                    main.post(() -> handleThirdPartyGattState(gen, connected));
                }

                @Override
                public void onUnavailable(final String reason) {
                    main.post(() -> handleThirdPartyUnavailable(gen, reason));
                }

                @Override
                public void onClosed(final String reason) {
                    main.post(() -> handleThirdPartyClosed(gen, reason));
                }
            });
        } catch (final Throwable t) {
            main.post(() -> handleThirdPartyClosed(gen, "BLE 连接失败：" + shortError(t)));
        }
    }

    private void publishThirdParty() {
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
    }

    /** Periodic battery refresh for third-party earbuds whose firmware does not notify on change. */
    private void scheduleThirdPartyPoll() {
        stopThirdPartyPoll();
        thirdPartyPollRunnable = new Runnable() {
            @Override
            public void run() {
                if (!thirdPartyMode || connection != Connection.CONNECTED) return;
                try {
                    thirdPartyClient.refreshBattery();
                } catch (Throwable ignored) {
                }
                if (thirdPartyPollRunnable == this) main.postDelayed(this, 60000);
            }
        };
        main.postDelayed(thirdPartyPollRunnable, 60000);
    }

    private void stopThirdPartyPoll() {
        Runnable r = thirdPartyPollRunnable;
        thirdPartyPollRunnable = null;
        if (r != null) main.removeCallbacks(r);
    }

    private void handleThirdPartyGattState(long gen, boolean connected) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        diag("thirdparty gatt=" + connected);
        boolean becameConnected = false;
        synchronized (thirdPartyLock) {
            tpGattConnected = connected;
            tpUpdatedAt = System.currentTimeMillis();
            if (connected) {
                tpError = "";
                if (connection != Connection.CONNECTED) becameConnected = true;
                connection = Connection.CONNECTED;
                error = null;
                reconnectAttempt = 0;
            } else {
                tpBatteryStamp = BatteryStamp.UNKNOWN;
            }
            thirdPartySnap = buildThirdPartyLocked();
        }
        if (becameConnected) recordConnectAttempt(true);
        if (connected) {
            PodService.ensureRunning(app);
            scheduleThirdPartyPoll();
        }
        publishThirdParty();
    }

    private void handleThirdPartyBattery(long gen, int percent) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        if (percent < 0 || percent > 100) return;
        diag("thirdparty battery=" + percent);
        long now = System.currentTimeMillis();
        long batteryAt;
        boolean becameConnected = false;
        synchronized (thirdPartyLock) {
            tpBattery = percent;
            tpError = "";
            tpUpdatedAt = now;
            tpBatteryStamp = BatteryStamp.readback(tpBatteryStamp, now, BatteryStamp.Source.BLE_STD, true);
            batteryAt = tpBatteryStamp.at;
            if (connection != Connection.CONNECTED) {
                connection = Connection.CONNECTED;
                error = null;
                reconnectAttempt = 0;
                becameConnected = true;
                PodService.ensureRunning(app);
            }
            thirdPartySnap = buildThirdPartyLocked();
        }
        if (becameConnected) recordConnectAttempt(true);
        if (!demoMode || debugSurfaces || debugLowBattery) {
            recordBatteryValues(address, -1, -1, percent, -1, batteryAt);
            checkThirdPartyLowBattery(percent);
        }
        if (thirdPartyPollRunnable == null && !demoMode) scheduleThirdPartyPoll();
        publishThirdParty();
    }

    private void checkThirdPartyLowBattery(int percent) {
        if (demoMode && !debugLowBattery) return;
        if (!CapabilityMatrix.readout(CapabilityMatrix.Family.THIRD_PARTY, CapabilityMatrix.Capability.BATTERY)) {
            tpBatteryAlerted = false;
            return;
        }
        int threshold = evalLowBatteryThreshold();
        if (threshold <= 0) {
            tpBatteryAlerted = false;
            return;
        }
        Policy.LowBatteryResult hit = Policy.lowBatteryHit(threshold, null, null,
                Policy.level(percent, false), null);
        if (hit.isLow() && !tpBatteryAlerted) {
            tpBatteryAlerted = true;
            ThirdPartyState ts = thirdPartySnap;
            PodNotify.alert(app, ts == null ? "耳机" : ts.displayName(), "耳机电量 " + hit.level + "%，请注意充电");
        } else if (!hit.isLow() && percent > threshold + 5 && tpBatteryAlerted) {
            tpBatteryAlerted = false;
        }
    }

    private void handleThirdPartyBatteryStatus(long gen, int level, boolean charging,
                                               boolean discharging, boolean unavailable) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        ThirdPartyInfo.BatteryStatus st = new ThirdPartyInfo.BatteryStatus(level, charging, discharging, unavailable);
        synchronized (thirdPartyLock) {
            tpBatteryStatus = st;
            tpUpdatedAt = System.currentTimeMillis();
            thirdPartySnap = buildThirdPartyLocked();
        }
        diag("thirdparty battery status (0x2BED): " + ThirdPartyInfo.describe(st));
        publishThirdParty();
    }

    private void handleThirdPartyExtendedInfo(long gen, String softwareRevision, String systemId, String pnpId) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        synchronized (thirdPartyLock) {
            if (softwareRevision != null && !softwareRevision.isEmpty()) tpSoftware = softwareRevision;
            if (systemId != null && !systemId.isEmpty()) tpSystemId = systemId;
            if (pnpId != null && !pnpId.isEmpty()) tpPnpId = pnpId;
            tpUpdatedAt = System.currentTimeMillis();
            thirdPartySnap = buildThirdPartyLocked();
        }
        publishThirdParty();
    }

    private void handleThirdPartyInfo(long gen, String manufacturer, String model, String firmware, String serial) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        synchronized (thirdPartyLock) {
            if (manufacturer != null && !manufacturer.isEmpty()) tpManufacturer = manufacturer;
            if (model != null && !model.isEmpty()) tpModel = model;
            if (firmware != null && !firmware.isEmpty()) tpFirmware = firmware;
            if (serial != null && !serial.isEmpty()) tpSerial = serial;
            if ((tpName == null || tpName.isEmpty()) && !tpModel.isEmpty()) tpName = tpModel;
            tpUpdatedAt = System.currentTimeMillis();
            thirdPartySnap = buildThirdPartyLocked();
        }
        publishThirdParty();
    }

    private void handleThirdPartyUnavailable(long gen, String reason) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        diag("thirdparty unavailable: " + reason);
        boolean audioUp = false;
        try {
            BluetoothAdapter a = adapter();
            if (a != null && address != null) audioUp = Boolean.TRUE.equals(systemConnected(a.getRemoteDevice(address)));
        } catch (Throwable ignored) {
        }
        if (connection == Connection.CONNECTING && !audioUp) {
            handleThirdPartyClosed(gen, reason);
            return;
        }
        boolean becameConnected = false;
        synchronized (thirdPartyLock) {
            tpError = audioUp && connection == Connection.CONNECTED ? reason : (audioUp ? "已连接系统音频；" + reason : reason);
            tpUpdatedAt = System.currentTimeMillis();
            if (connection == Connection.CONNECTING && audioUp) {
                connection = Connection.CONNECTED;
                error = null;
                reconnectAttempt = 0;
                becameConnected = true;
                PodService.ensureRunning(app);
            }
            thirdPartySnap = buildThirdPartyLocked();
        }
        if (becameConnected) recordConnectAttempt(true);
        publishThirdParty();
    }

    private void handleThirdPartyClosed(long gen, String reason) {
        if (gen != connectGeneration || !thirdPartyMode) return;
        diag("thirdparty closed: " + reason);
        stopThirdPartyPoll();
        thirdPartyClient.close();
        // If the audio profile is still up, only the BLE metadata channel dropped.
        boolean audioUp = false;
        try {
            BluetoothAdapter a = adapter();
            if (a != null && address != null) audioUp = Boolean.TRUE.equals(systemConnected(a.getRemoteDevice(address)));
        } catch (Throwable ignored) {
        }
        if (connection == Connection.CONNECTED && audioUp) {
            synchronized (thirdPartyLock) {
                tpGattConnected = false;
                tpBatteryStamp = BatteryStamp.UNKNOWN;
                tpError = "BLE 数据通道已断开，系统音频可能仍在播放";
                tpUpdatedAt = System.currentTimeMillis();
                thirdPartySnap = buildThirdPartyLocked();
            }
            publishThirdParty();
            return;
        }
        boolean wasConnected = connection == Connection.CONNECTED;
        boolean wasConnecting = connection == Connection.CONNECTING;
        if ((wasConnected || wasConnecting) && !userDisconnected) recordConnectAttempt(false);
        connection = Connection.DISCONNECTED;
        error = reason;
        synchronized (thirdPartyLock) {
            tpGattConnected = false;
            tpBatteryStamp = BatteryStamp.UNKNOWN;
            tpError = reason == null ? "" : reason;
            tpUpdatedAt = System.currentTimeMillis();
            thirdPartySnap = buildThirdPartyLocked();
        }
        boolean retrying = Policy.shouldRetryReconnect(wasConnected, wasConnecting, userDisconnected,
                autoReconnect(), reconnectAttempt);
        if (retrying) {
            scheduleReconnect();
        } else {
            if (reconnectAttempt >= Policy.MAX_RECONNECT_ATTEMPTS) {
                error = (reason != null ? reason + "；" : "") + "自动重连失败，请手动重连";
                reconnectAttempt = 0;
            }
            PodNotify.clear(app);
            PodService.stop(app);
        }
        publishThirdParty();
    }

    private static String xiaomiNameKey(String addr) {
        return "xiaomi.name." + (addr == null ? "" : addr.toUpperCase(Locale.ROOT));
    }

    private String customXiaomiName(String addr) {
        if (addr == null || addr.isEmpty()) return null;
        String n = prefStr(xiaomiNameKey(addr), null);
        return n == null || n.trim().isEmpty() ? null : n.trim();
    }

    /** App-side display name for Xiaomi earbuds (also attempts to sync the system Bluetooth alias). */
    public void renameXiaomi(String name) {
        if (!xiaomiMode) return;
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return;
        final String addr = address != null && !address.isEmpty() ? address : prefStr(KEY_ADDRESS, null);
        boolean aliasOk = false;
        try {
            BluetoothAdapter a = adapter();
            if (a != null && addr != null && !addr.isEmpty() && !addr.startsWith("DEMO")) {
                aliasOk = HiddenApi.setAlias(a.getRemoteDevice(addr), trimmed);
            }
        } catch (Throwable ignored) {
        }
        if (addr != null && !addr.isEmpty()) {
            prefs.edit().putString(xiaomiNameKey(addr), trimmed).putString(KEY_NAME, trimmed).apply();
            rememberProfile(addr, trimmed, null, null);
        }
        synchronized (xiaomiLock) {
            xName = trimmed;
            xiaomiSnap = buildXiaomiLocked();
        }
        if (!aliasOk && !demoMode) {
            try {
                Toast.makeText(app, "已在本应用重命名（系统蓝牙别名可能需手动修改）", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        }
        xiaomiPublish();
    }

    public void renameThirdParty(String name) {
        if (!thirdPartyMode) return;
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) return;
        final String addr = address != null && !address.isEmpty() ? address : tpAddress;
        boolean aliasOk = false;
        try {
            BluetoothAdapter a = adapter();
            if (a != null && addr != null && !addr.isEmpty() && !addr.startsWith("DEMO")) {
                aliasOk = HiddenApi.setAlias(a.getRemoteDevice(addr), trimmed);
            }
        } catch (Throwable ignored) {
        }
        prefs.edit().putString(KEY_NAME, trimmed).apply();
        if (addr != null && !addr.isEmpty()) rememberProfile(addr, trimmed, null, null);
        synchronized (thirdPartyLock) {
            tpName = trimmed;
            tpUpdatedAt = System.currentTimeMillis();
            thirdPartySnap = buildThirdPartyLocked();
        }
        if (!aliasOk) {
            try {
                Toast.makeText(app, "已在本应用重命名（系统蓝牙别名可能需手动修改）", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        }
        publishThirdParty();
    }

    public void refreshThirdParty() {
        if (!thirdPartyMode) return;
        main.post(() -> {
            try {
                thirdPartyClient.refreshBattery();
            } catch (Throwable ignored) {
            }
        });
        notifyChanged();
    }

    // ---- AirPods ATT advanced audio (public API + persistence) -------------
    public static boolean appleAttSupported(Session.State st) {
        if (st == null) return false;
        Models.Model m = st.model();
        return m != null && (m.has(Models.CAP_HEARING_AID) || m.has(Models.CAP_LOUD_SOUND_REDUCTION));
    }

    public boolean attChecking() {
        return attChecking;
    }

    public boolean attAvailable() {
        return attAvailable;
    }

    public String attError() {
        return attError;
    }

    public boolean attHasLoud() {
        return attHasLoud;
    }

    public boolean attLoudEnabled() {
        return attLoudEnabled;
    }

    public boolean attHasTransparency() {
        return attHasTransparency;
    }

    public AppleAtt.TransparencySettings attTransparency() {
        AppleAtt.TransparencySettings t = attTransparency;
        return t == null ? null : t.copy();
    }

    public boolean attHasHearing() {
        return attHasHearing;
    }

    public AppleAtt.HearingAidSettings attHearingAid() {
        AppleAtt.HearingAidSettings h = attHearingAid;
        return h == null ? null : h.copy();
    }

    public void attRetry() {
        if (demoMode) {
            synchronized (attLock) {
                attAvailable = true;
                attError = null;
            }
            notifyChanged();
            return;
        }
        synchronized (attLock) {
            if (connection != Connection.CONNECTED || xiaomiMode) return;
            attTried = false;
            attChecking = false;
            attError = null;
        }
        postSession(this::maybeStartAppleAtt);
        notifyChanged();
    }

    public void attSetLoud(final boolean on) {
        if (demoMode) {
            synchronized (attLock) {
                if (attAvailable && attHasLoud) {
                    attLoudEnabled = on;
                    attError = null;
                }
            }
            notifyChanged();
            return;
        }
        attExec.execute(() -> {
            if (!attAvailable) return;
            String err = null;
            boolean actual = on;
            boolean readOk = false;
            try {
                boolean ok = attClient.writeHandle(AppleAtt.HANDLE_LOUD_SOUND_REDUCTION,
                        AppleAtt.loudSoundReductionValue(on), 2500);
                if (ok) {
                    byte[] rb = attClient.readHandle(AppleAtt.HANDLE_LOUD_SOUND_REDUCTION, 2000);
                    if (rb == null) err = "响度保护设置失败：设备未返回状态";
                    else {
                        actual = AppleAtt.parseLoudSoundReduction(rb);
                        readOk = true;
                        if (actual != on) err = "响度保护未生效（读回 " + (actual ? "开" : "关") + "）";
                    }
                } else {
                    err = "写入响度保护失败";
                }
            } catch (Throwable t) {
                err = "响度保护写入异常：" + t.getMessage();
            }
            synchronized (attLock) {
                if (readOk) attLoudEnabled = actual;
                attError = err;
            }
            notifyChanged();
        });
    }

    public void attSetTransparency(final AppleAtt.TransparencySettings settings) {
        if (settings == null) return;
        final AppleAtt.TransparencySettings copy = settings.copy();
        if (demoMode) {
            synchronized (attLock) {
                if (attAvailable) {
                    attTransparency = copy;
                    attHasTransparency = true;
                    attError = null;
                }
            }
            notifyChanged();
            return;
        }
        attExec.execute(() -> {
            if (!attAvailable) return;
            String err = null;
            AppleAtt.TransparencySettings actual = copy;
            try {
                boolean ok = attClient.writeHandle(AppleAtt.HANDLE_TRANSPARENCY,
                        AppleAtt.encodeTransparency(copy), 2500);
                if (ok) {
                    byte[] rb = attClient.readHandle(AppleAtt.HANDLE_TRANSPARENCY, 2500);
                    AppleAtt.TransparencySettings parsed = AppleAtt.parseTransparency(rb);
                    if (parsed == null) {
                        err = "通透自定义失败：设备读回数据无效";
                    } else {
                        actual = parsed;
                        if (parsed.enabled != copy.enabled
                                || Math.abs(parsed.netAmplification() - copy.netAmplification()) > 0.03f
                                || Math.abs(parsed.balance() - copy.balance()) > 0.03f) {
                            err = "通透自定义未完全生效（已显示设备读回值）";
                        }
                    }
                } else {
                    err = "写入通透自定义参数失败";
                }
            } catch (Throwable t) {
                err = "通透自定义写入异常：" + t.getMessage();
            }
            synchronized (attLock) {
                attHasTransparency = true;
                attTransparency = actual;
                attError = err;
            }
            notifyChanged();
        });
    }

    public void attSetHearingAid(final AppleAtt.HearingAidSettings settings) {
        if (settings == null) return;
        final AppleAtt.HearingAidSettings copy = settings.copy();
        if (demoMode) {
            synchronized (attLock) {
                if (attAvailable) {
                    attHearingAid = copy;
                    attHasHearing = true;
                    attError = null;
                }
            }
            notifyChanged();
            return;
        }
        attExec.execute(() -> {
            if (!attAvailable) return;
            String err = null;
            AppleAtt.HearingAidSettings actual = copy;
            byte[] patched;
            synchronized (attLock) {
                patched = AppleAtt.patchHearingAid(attHearingRaw, copy);
            }
            if (patched == null) {
                setAttError("助听器微调失败：设备未提供 104 字节配置");
                notifyChanged();
                return;
            }
            try {
                boolean ok = attClient.writeHandle(AppleAtt.HANDLE_HEARING_AID, patched, 2500);
                if (ok) {
                    byte[] rb = attClient.readHandle(AppleAtt.HANDLE_HEARING_AID, 2500);
                    AppleAtt.HearingAidSettings parsed = AppleAtt.parseHearingAid(rb);
                    if (parsed == null) {
                        err = "助听器微调失败：设备读回数据无效";
                    } else {
                        actual = parsed;
                        if (Math.abs(parsed.netAmplification() - copy.netAmplification()) > 0.03f
                                || Math.abs(parsed.balance() - copy.balance()) > 0.03f) {
                            err = "助听器微调未完全生效（已显示设备读回值）";
                        }
                        synchronized (attLock) {
                            attHearingRaw = rb.clone();
                        }
                    }
                } else {
                    err = "写入助听器微调参数失败";
                }
            } catch (Throwable t) {
                err = "助听器微调写入异常：" + t.getMessage();
            }
            synchronized (attLock) {
                attHasHearing = true;
                attHearingAid = actual;
                attError = err;
            }
            notifyChanged();
        });
    }

    private void setAttError(String err) {
        synchronized (attLock) {
            attError = err;
        }
    }

    private void resetAppleAtt() {
        attClient.close();
        synchronized (attLock) {
            attTried = false;
            attChecking = false;
            attAvailable = false;
            attError = null;
            attHasLoud = false;
            attLoudEnabled = false;
            attHasTransparency = false;
            attHasHearing = false;
            attTransparency = null;
            attHearingAid = null;
            attHearingRaw = null;
        }
    }

    /** Called on the session thread once device info/model is available. */
    private void maybeStartAppleAtt() {
        if (demoMode || xiaomiMode || connection != Connection.CONNECTED || session == null) return;
        if (!appleAttSupported(state)) return;
        final long gen = connectGeneration;
        final String addr = address;
        if (addr == null || addr.isEmpty()) return;
        synchronized (attLock) {
            if (attTried || attChecking) return;
            attTried = true;
            attChecking = true;
            attAvailable = false;
            attError = null;
        }
        notifyChanged();
        attExec.execute(() -> runAppleAtt(gen, addr));
    }

    private void runAppleAtt(final long gen, String addr) {
        try {
            BluetoothAdapter a = adapter();
            if (a == null) throw new IOException("蓝牙不可用");
            attClient.open(a, addr, new AttClient.Listener() {
                @Override public void onClosed(final String reason) {
                    attExec.execute(() -> {
                        if (gen != connectGeneration) return;
                        synchronized (attLock) {
                            attChecking = false;
                            attAvailable = false;
                            attError = "ATT 通道已断开：" + reason;
                        }
                        notifyChanged();
                    });
                }

                @Override public void onNotification(final int handle, final byte[] value) {
                    attExec.execute(() -> handleAttNotification(gen, handle, value));
                }
            });
            if (gen != connectGeneration || !attClient.isOpen()) {
                attClient.close();
                return;
            }
            byte[] loud = attClient.readHandle(AppleAtt.HANDLE_LOUD_SOUND_REDUCTION, 2500);
            byte[] transRaw = attClient.readHandle(AppleAtt.HANDLE_TRANSPARENCY, 2500);
            byte[] hearRaw = attClient.readHandle(AppleAtt.HANDLE_HEARING_AID, 2500);
            if (gen != connectGeneration) {
                attClient.close();
                return;
            }
            AppleAtt.TransparencySettings ts = AppleAtt.parseTransparency(transRaw);
            AppleAtt.HearingAidSettings hs = AppleAtt.parseHearingAid(hearRaw);
            boolean hasLoud = loud != null && loud.length >= 1;
            boolean any = hasLoud || ts != null || hs != null;
            if (!any) {
                attClient.close();
                synchronized (attLock) {
                    attChecking = false;
                    attAvailable = false;
                    attError = "ATT 通道已连接但未返回响度保护/通透/助听器属性（固件可能不支持）";
                }
                notifyChanged();
                return;
            }
            attClient.writeHandle(AppleAtt.CCCD_TRANSPARENCY, new byte[]{0x01}, 1500);
            attClient.writeHandle(AppleAtt.CCCD_HEARING_AID, new byte[]{0x01}, 1500);
            synchronized (attLock) {
                attChecking = false;
                attAvailable = true;
                attError = null;
                attHasLoud = hasLoud;
                attLoudEnabled = hasLoud && AppleAtt.parseLoudSoundReduction(loud);
                attHasTransparency = ts != null;
                attTransparency = ts;
                attHasHearing = hs != null;
                attHearingAid = hs;
                attHearingRaw = hs != null ? hearRaw : null;
            }
            notifyChanged();
        } catch (Throwable t) {
            attClient.close();
            if (gen != connectGeneration) return;
            synchronized (attLock) {
                attChecking = false;
                attAvailable = false;
                String m = t.getMessage();
                if (m == null || m.trim().isEmpty()) m = t.getClass().getSimpleName();
                attError = m;
            }
            notifyChanged();
        }
    }

    private void handleAttNotification(long gen, int handle, byte[] value) {
        if (gen != connectGeneration || value == null) return;
        synchronized (attLock) {
            if (!attAvailable) return;
            if (handle == AppleAtt.HANDLE_LOUD_SOUND_REDUCTION && value.length >= 1) {
                attHasLoud = true;
                attLoudEnabled = AppleAtt.parseLoudSoundReduction(value);
            } else if (handle == AppleAtt.HANDLE_TRANSPARENCY) {
                AppleAtt.TransparencySettings ts = AppleAtt.parseTransparency(value);
                if (ts != null) {
                    attHasTransparency = true;
                    attTransparency = ts;
                }
            } else if (handle == AppleAtt.HANDLE_HEARING_AID) {
                AppleAtt.HearingAidSettings hs = AppleAtt.parseHearingAid(value);
                if (hs != null) {
                    attHasHearing = true;
                    attHearingAid = hs;
                    attHearingRaw = value.clone();
                }
            }
        }
        notifyChanged();
    }

    private void setupDemoAppleAtt() {
        synchronized (attLock) {
            attTried = true;
            attChecking = false;
            attAvailable = true;
            attError = null;
            attHasLoud = true;
            attLoudEnabled = false;
            AppleAtt.TransparencySettings ts = new AppleAtt.TransparencySettings();
            ts.enabled = false;
            ts.ownVoiceAmplification = 0f;
            attHasTransparency = true;
            attTransparency = ts;
            AppleAtt.HearingAidSettings hs = new AppleAtt.HearingAidSettings();
            hs.ownVoiceAmplification = 0f;
            attHasHearing = true;
            attHearingAid = hs;
            byte[] raw = new byte[104];
            raw[0] = 0x02; raw[1] = 0x02; raw[2] = 0x60;
            attHearingRaw = raw;
        }
    }

    // ---- firmware update identification ------------------------------------
    private static final String APPLE_FW_URL = "https://support.apple.com/en-us/106340";
    private static final String XIAOMI_FW_URL = "https://raw.githubusercontent.com/BurgerZ/MiBudsM8/master/firmwares/README.md";

    public boolean firmwareBusy() {
        return firmwareBusy;
    }

    public String firmwareMessage() {
        return firmwareMessage;
    }

    public long firmwareCheckedAt() {
        return firmwareCheckedAt;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> appleCatalog() {
        Map<String, String> c = appleCatalog;
        if (c != null) return c;
        Map<String, String> out = new LinkedHashMap<>();
        try {
            String raw = prefStr(KEY_FW_APPLE, null);
            if (raw != null && !raw.isEmpty()) {
                JSONObject o = new JSONObject(raw);
                Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    String v = o.optString(k, null);
                    if (k != null && v != null && !v.isEmpty()) out.put(k, v);
                }
            }
        } catch (Throwable ignored) {
        }
        appleCatalog = out;
        return out;
    }

    private List<Firmware.XiaomiEntry> xiaomiCatalog() {
        List<Firmware.XiaomiEntry> c = xiaomiCatalog;
        if (c != null) return c;
        List<Firmware.XiaomiEntry> out = new ArrayList<>();
        try {
            String raw = prefStr(KEY_FW_XIAOMI, null);
            if (raw != null && !raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String model = o.optString("model", "");
                    String version = o.optString("version", "");
                    int vid = o.optInt("vid", -1);
                    int pid = o.optInt("pid", -1);
                    String link = o.optString("link", "");
                    String region = o.optString("region", "");
                    String md5 = o.optString("md5", "");
                    if (!model.isEmpty() && !version.isEmpty() && vid >= 0 && pid >= 0) {
                        out.add(new Firmware.XiaomiEntry(model, vid, pid, version, link, region, md5));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        xiaomiCatalog = out;
        return out;
    }

    public Firmware.Result appleFirmwareResult() {
        Session.State st = state;
        Models.Model m = st.model();
        String kind = m != null ? m.kind : null;
        return Firmware.checkApple(kind, st.firmwareVersion(), appleCatalog());
    }

    public Firmware.Result xiaomiFirmwareResult() {
        XiaomiState xs = xiaomiSnap;
        return Firmware.checkXiaomi(xs.name, xs.vendor, xs.product, xs.version, xiaomiCatalog());
    }

    /** All catalog rows matching the connected Xiaomi device (version/region/MD5/link). */
    public List<Firmware.XiaomiEntry> xiaomiFirmwareEntries() {
        XiaomiState xs = xiaomiSnap;
        return Firmware.matchingXiaomi(xs.name, xs.vendor, xs.product, xiaomiCatalog());
    }

    /** User-triggered firmware catalog refresh (Apple official page + MiBudsM8 table). */
    public void checkFirmwareUpdates() {
        if (firmwareBusy) return;
        if (offline()) {
            firmwareMessage = "离线模式已开启，未发起联网";
            notifyChanged();
            return;
        }
        diag("firmware check start");
        firmwareBusy = true;
        firmwareMessage = "正在检查固件更新…";
        notifyChanged();
        firmwareExec.execute(() -> {
            boolean appleOk = false;
            boolean xiaomiOk = false;
            String appleErr = null;
            String xiaomiErr = null;
            try {
            try {
                String html = fetchFirmwareText(APPLE_FW_URL, 512 * 1024);
                Map<String, String> parsed = Firmware.parseAppleSupport(html);
                if (parsed.isEmpty()) throw new IllegalStateException("未解析到 AirPods 固件条目");
                JSONObject o = new JSONObject();
                for (Map.Entry<String, String> e : parsed.entrySet()) o.put(e.getKey(), e.getValue());
                prefs.edit().putString(KEY_FW_APPLE, o.toString()).apply();
                appleCatalog = parsed;
                appleOk = true;
            } catch (Throwable t) {
                appleErr = shortError(t);
            }
            try {
                String md = fetchFirmwareText(XIAOMI_FW_URL, 256 * 1024);
                List<Firmware.XiaomiEntry> parsed = Firmware.parseXiaomiReadme(md);
                if (parsed.isEmpty()) throw new IllegalStateException("未解析到小米固件条目");
                JSONArray arr = new JSONArray();
                for (Firmware.XiaomiEntry e : parsed) {
                    JSONObject o = new JSONObject();
                    o.put("model", e.model);
                    o.put("vid", e.vendor);
                    o.put("pid", e.product);
                    o.put("version", e.version);
                    if (e.link != null && !e.link.isEmpty()) o.put("link", e.link);
                    if (e.region != null && !e.region.isEmpty()) o.put("region", e.region);
                    if (e.md5 != null && !e.md5.isEmpty()) o.put("md5", e.md5);
                    arr.put(o);
                }
                prefs.edit().putString(KEY_FW_XIAOMI, arr.toString()).apply();
                xiaomiCatalog = parsed;
                xiaomiOk = true;
            } catch (Throwable t) {
                xiaomiErr = shortError(t);
            }
            firmwareCheckedAt = System.currentTimeMillis();
            prefs.edit().putString(KEY_FW_AT, String.valueOf(firmwareCheckedAt)).apply();
            if (appleOk && xiaomiOk) {
                firmwareMessage = "固件目录已更新（Apple 官方支持页 + 小米 MiBudsM8 固件库）";
            } else if (appleOk) {
                firmwareMessage = "Apple 官方目录已更新；小米源失败（" + xiaomiErr + "），继续使用缓存/内置基线";
            } else if (xiaomiOk) {
                firmwareMessage = "小米固件库已更新；Apple 源失败（" + appleErr + "），继续使用缓存/内置基线";
            } else {
                firmwareMessage = "检查失败（Apple：" + appleErr + "；小米：" + xiaomiErr + "），继续使用缓存/内置基线";
            }
            } catch (Throwable t) {
                firmwareMessage = "检查失败：" + shortError(t);
            } finally {
                firmwareBusy = false;
                diag("firmware check done: " + firmwareMessage);
                notifyChanged();
            }
        });
    }

    private static String shortError(Throwable t) {
        String m = t == null ? "未知错误" : (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        return m.length() > 80 ? m.substring(0, 80) : m;
    }

    private String fetchFirmwareText(String url, int maxBytes) throws Exception {
        HttpURLConnection conn = null;
        try {
            if (offline()) throw new IllegalStateException("离线模式已开启，未发起联网");
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "TingLan/2.5.2 (Android)");
            conn.setRequestProperty("Accept", "text/html,text/plain,*/*");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (offline()) throw new IllegalStateException("离线模式已开启，已停止联网");
                    bos.write(buf, 0, n);
                    if (bos.size() > maxBytes) throw new IllegalStateException("响应过大");
                }
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---- Xiaomi firmware download / staged file / RCSP OTA ----------------
    private static final String XIAOMI_OTA_DIR = "xiaomi-ota";

    private static File xiaomiOtaDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), XIAOMI_OTA_DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public File newXiaomiManualFile() {
        return new File(xiaomiOtaDir(app), "manual-" + System.currentTimeMillis() + ".bin");
    }

    private boolean isXiaomiCacheFile(File f) {
        try {
            return f != null && f.getCanonicalPath().startsWith(xiaomiOtaDir(app).getCanonicalPath());
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean xiaomiOtaDownloading() {
        return xiaomiOtaDownloading;
    }

    public boolean xiaomiOtaRunning() {
        return xiaomiOtaRunning;
    }

    public boolean xiaomiOtaBusy() {
        return xiaomiOtaDownloading || xiaomiOtaRunning;
    }

    public int xiaomiOtaProgress() {
        return xiaomiOtaProgress;
    }

    public String xiaomiOtaMessage() {
        return xiaomiOtaMessage;
    }

    public String xiaomiOtaError() {
        return xiaomiOtaError;
    }

    public boolean xiaomiStagedFirmware() {
        File f = xiaomiFirmwareFile;
        return f != null && f.exists() && f.length() > 0;
    }

    public String xiaomiStagedLabel() {
        return xiaomiFirmwareLabel;
    }

    public String xiaomiStagedMd5() {
        return xiaomiFirmwareMd5;
    }

    public boolean xiaomiStagedVerified() {
        return xiaomiFirmwareVerified;
    }

    /**
     * Best matching catalog package with a downloadable HTTPS link and MD5 for the
     * connected Xiaomi device. Requires an online catalog refresh (baseline has no links).
     */
    public Firmware.XiaomiEntry xiaomiFirmwarePackage() {
        if (!xiaomiMode) return null;
        List<Firmware.XiaomiEntry> entries = xiaomiFirmwareEntries();
        Firmware.XiaomiEntry best = null;
        for (Firmware.XiaomiEntry e : entries) {
            if (e == null || e.link == null || e.md5 == null) continue;
            if (!e.link.toLowerCase(Locale.ROOT).startsWith("https://")) continue;
            if (e.md5.trim().length() != 32) continue;
            if (best == null || Firmware.compareVersions(e.version, best.version) > 0) best = e;
        }
        return best;
    }

    public void downloadXiaomiFirmware() {
        if (xiaomiOtaDownloading || xiaomiOtaRunning) return;
        if (offline()) {
            xiaomiOtaError = "离线模式已开启，未发起联网";
            xiaomiOtaMessage = "";
            notifyChanged();
            return;
        }
        if (!xiaomiMode || connection != Connection.CONNECTED) {
            xiaomiOtaError = "请先连接小米 / Redmi 耳机";
            xiaomiOtaMessage = "";
            notifyChanged();
            return;
        }
        final Firmware.XiaomiEntry entry = xiaomiFirmwarePackage();
        if (entry == null) {
            xiaomiOtaError = "目录暂无带 HTTPS 链接与 MD5 的固件包；请先点击「检查固件更新」刷新在线目录，或手动选择本机固件文件";
            xiaomiOtaMessage = "";
            notifyChanged();
            return;
        }
        String cur = xiaomiSnap == null ? "" : xiaomiSnap.version;
        if (cur != null && !cur.isEmpty()
                && Firmware.compareVersions(cur, entry.version) >= 0) {
            xiaomiOtaError = "当前版本 " + cur + " 已不低于目录固件 " + entry.version + "；如需重刷请手动选择固件文件";
            xiaomiOtaMessage = "";
            notifyChanged();
            return;
        }
        xiaomiOtaDownloading = true;
        xiaomiOtaProgress = 0;
        xiaomiOtaError = "";
        xiaomiOtaMessage = "正在下载 " + entry.model + " " + entry.version + "…";
        notifyChanged();
        final String label = entry.model + " " + entry.version
                + (entry.region == null || entry.region.isEmpty() ? "" : " · " + entry.region);
        otaExec.execute(() -> downloadXiaomiFirmwareWorker(entry, label));
    }

    private void downloadXiaomiFirmwareWorker(Firmware.XiaomiEntry entry, String label) {
        File dir = xiaomiOtaDir(app);
        File part = new File(dir, "download.part");
        File target = new File(dir, "firmware-download.bin");
        HttpURLConnection conn = null;
        try {
            if (offline()) throw new IOException("离线模式已开启，未发起联网");
            URL url = new URL(entry.link);
            if (!"https".equalsIgnoreCase(url.getProtocol())) throw new IOException("固件链接不是 HTTPS");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "TingLan/2.5.2 (Android)");
            conn.setRequestProperty("Accept", "application/octet-stream,*/*");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("下载失败：HTTP " + code);
            long total = conn.getContentLengthLong();
            if (total > XiaomiOta.MAX_FIRMWARE_BYTES) throw new IOException("固件文件超过 64 MB 上限");
            MessageDigest md = MessageDigest.getInstance("MD5");
            long done = 0;
            long lastPublish = 0;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (offline()) throw new IOException("离线模式已开启，已停止下载");
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    done += n;
                    if (done > XiaomiOta.MAX_FIRMWARE_BYTES) throw new IOException("固件文件超过 64 MB 上限");
                    long now = SystemClock.uptimeMillis();
                    if (now - lastPublish > 200) {
                        lastPublish = now;
                        long denom = total > 0 ? total : done;
                        xiaomiOtaProgress = (int) Math.min(95, done * 95 / Math.max(1, denom));
                        xiaomiOtaMessage = "正在下载固件 " + xiaomiOtaProgress + "%";
                        notifyChanged();
                    }
                }
                out.flush();
            }
            if (done <= 0) throw new IOException("固件文件为空");
            String actual = Bytes.hex(md.digest()).toLowerCase(Locale.ROOT);
            String expect = entry.md5 == null ? "" : entry.md5.trim().toLowerCase(Locale.ROOT);
            if (expect.isEmpty()) throw new IOException("目录缺少 MD5，无法校验固件");
            if (!expect.equals(actual)) {
                throw new IOException("固件 MD5 校验失败（期望 " + expect.substring(0, 8)
                        + "…，实际 " + actual.substring(0, 8) + "…）");
            }
            File old = xiaomiFirmwareFile;
            if (old != null && isXiaomiCacheFile(old) && !old.equals(target) && old.exists()) {
                //noinspection ResultOfMethodCallIgnored
                old.delete();
            }
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            if (!part.renameTo(target)) throw new IOException("无法保存固件文件");
            part = null;
            xiaomiFirmwareFile = target;
            xiaomiFirmwareLabel = label;
            xiaomiFirmwareMd5 = actual;
            xiaomiFirmwareVerified = true;
            xiaomiOtaProgress = 100;
            xiaomiOtaMessage = "固件已下载并通过 MD5 校验";
            xiaomiOtaError = "";
            diag("xiaomi firmware downloaded " + entry.version + " md5=" + actual);
        } catch (Throwable t) {
            if (part != null && part.exists()) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            }
            xiaomiOtaProgress = 0;
            xiaomiOtaMessage = "";
            xiaomiOtaError = "固件下载失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            diag("xiaomi firmware download failed: " + xiaomiOtaError);
        } finally {
            xiaomiOtaDownloading = false;
            if (conn != null) conn.disconnect();
            notifyChanged();
        }
    }

    private static String md5File(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return Bytes.hex(md.digest()).toLowerCase(Locale.ROOT);
    }

    /**
     * Stage a local firmware file (copied by the SAF picker). If its MD5 matches a
     * catalog entry for the connected model it is marked verified; otherwise it is still
     * staged but the UI must show an explicit unverified warning before flashing.
     */
    public boolean stageXiaomiFirmware(File file, String displayName) {
        if (xiaomiOtaDownloading || xiaomiOtaRunning) {
            xiaomiOtaError = "固件任务进行中，请稍候";
            notifyChanged();
            return false;
        }
        if (file == null || !file.exists() || !file.isFile()) {
            xiaomiOtaError = "固件文件不存在";
            notifyChanged();
            return false;
        }
        long len = file.length();
        if (len <= 0 || len > XiaomiOta.MAX_FIRMWARE_BYTES) {
            xiaomiOtaError = "固件文件大小无效（需小于 64 MB）";
            notifyChanged();
            return false;
        }
        try {
            String md5 = md5File(file);
            boolean matched = false;
            String label = displayName == null || displayName.trim().isEmpty() ? "本机固件文件" : displayName.trim();
            if (xiaomiMode) {
                for (Firmware.XiaomiEntry e : xiaomiFirmwareEntries()) {
                    if (e.md5 != null && !e.md5.isEmpty() && e.md5.equalsIgnoreCase(md5)) {
                        matched = true;
                        label = e.model + " " + e.version
                                + (e.region == null || e.region.isEmpty() ? "" : " · " + e.region);
                        break;
                    }
                }
            }
            File old = xiaomiFirmwareFile;
            if (old != null && isXiaomiCacheFile(old) && !old.equals(file) && old.exists()) {
                //noinspection ResultOfMethodCallIgnored
                old.delete();
            }
            xiaomiFirmwareFile = file;
            xiaomiFirmwareLabel = label;
            xiaomiFirmwareMd5 = md5;
            xiaomiFirmwareVerified = matched;
            xiaomiOtaProgress = 0;
            xiaomiOtaError = "";
            xiaomiOtaMessage = matched ? "固件文件已通过目录 MD5 校验" : "已选择固件文件（未匹配目录 MD5）";
            notifyChanged();
            return true;
        } catch (Throwable t) {
            xiaomiOtaError = "无法读取固件文件：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            notifyChanged();
            return false;
        }
    }

    public void clearXiaomiStagedFirmware() {
        if (xiaomiOtaBusy()) return;
        File f = xiaomiFirmwareFile;
        if (f != null && isXiaomiCacheFile(f) && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        xiaomiFirmwareFile = null;
        xiaomiFirmwareLabel = "";
        xiaomiFirmwareMd5 = "";
        xiaomiFirmwareVerified = false;
        xiaomiOtaProgress = 0;
        xiaomiOtaMessage = "";
        xiaomiOtaError = "";
        notifyChanged();
    }

    /** Start the confirmed RCSP OTA update on the staged firmware file. */
    public void startXiaomiOta() {
        if (xiaomiOtaDownloading || xiaomiOtaRunning) return;
        xiaomiOtaError = "";
        if (demoMode) {
            xiaomiOtaError = "演示模式不执行真实固件写入";
            notifyChanged();
            return;
        }
        if (!xiaomiMode || connection != Connection.CONNECTED) {
            xiaomiOtaError = "请先连接小米 / Redmi 耳机";
            notifyChanged();
            return;
        }
        final File file = xiaomiFirmwareFile;
        if (file == null || !file.exists() || file.length() <= 0) {
            xiaomiOtaError = "请先下载目录固件或选择本机固件文件";
            notifyChanged();
            return;
        }
        XiaomiState xs = xiaomiSnap;
        boolean charging = xs != null && (xs.leftCharging || xs.rightCharging);
        if (xs == null || xs.left < 0 || xs.right < 0) {
            xiaomiOtaError = "未读取到双耳电量，无法确认电量充足，已取消更新";
            notifyChanged();
            return;
        }
        if (Math.min(xs.left, xs.right) < XiaomiOta.MIN_BATTERY_PERCENT && !charging) {
            xiaomiOtaError = "双耳电量低于 " + XiaomiOta.MIN_BATTERY_PERCENT + "%（当前 "
                    + xs.left + "/" + xs.right + "%），请先充电后再更新";
            notifyChanged();
            return;
        }
        final long gen = connectGeneration;
        final String label = xiaomiFirmwareLabel;
        final String md5 = xiaomiFirmwareMd5;
        final boolean verified = xiaomiFirmwareVerified;
        xiaomiOtaRunning = true;
        xiaomiOtaRebooted = false;
        xiaomiOtaProgress = 0;
        xiaomiOtaMessage = "准备更新固件…";
        cancelXiaomiPoll();
        diag("xiaomi ota start label=" + label + " md5=" + md5 + " verified=" + verified);
        notifyChanged();
        xiaomiExec.execute(() -> {
            final long[] lastNotify = {0};
            try {
                xiaomiClient.otaUpdate(file, (percent, phase) -> {
                    long now = SystemClock.uptimeMillis();
                    if (percent < 100 && now - lastNotify[0] < 220) return;
                    lastNotify[0] = now;
                    xiaomiOtaProgress = Math.max(0, Math.min(100, percent));
                    xiaomiOtaMessage = phase + " " + xiaomiOtaProgress + "%";
                    notifyChanged();
                });
                if (gen != connectGeneration || !xiaomiMode) {
                    xiaomiOtaRunning = false;
                    xiaomiOtaError = "连接状态已变化，固件更新结果未知，请重新连接确认版本";
                    notifyChanged();
                    return;
                }
                xiaomiOtaRunning = false;
                xiaomiOtaProgress = 100;
                xiaomiOtaMessage = "固件更新完成，耳机正在重启；重连后请确认版本";
                xiaomiOtaError = "";
                xiaomiOtaRebooted = true;
                if (isXiaomiCacheFile(file) && file.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
                xiaomiFirmwareFile = null;
                xiaomiFirmwareLabel = "";
                xiaomiFirmwareMd5 = "";
                xiaomiFirmwareVerified = false;
                diag("xiaomi ota success");
                notifyChanged();
            } catch (Throwable t) {
                xiaomiOtaRunning = false;
                xiaomiOtaMessage = "固件更新失败";
                xiaomiOtaError = "固件更新失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                diag("xiaomi ota failed: " + xiaomiOtaError);
                try {
                    xiaomiClient.otaExitBestEffort();
                } catch (Throwable ignored) {
                }
                if (gen == connectGeneration && xiaomiMode && connection == Connection.CONNECTED) {
                    startXiaomiPoll(gen);
                }
                notifyChanged();
            }
        });
    }

    // ---- settings ----------------------------------------------------------
    private boolean prefBool(String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private int prefInt(String key, int def) {
        try {
            return prefs.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private String prefStr(String key, String def) {
        try {
            return prefs.getString(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public boolean autoConnect() { return prefBool(KEY_AUTO_CONNECT, true); }
    /**
     * 决议 B: saved user choice always wins; when the key is absent the runtime default
     * comes from CapabilityMatrix (all devices enabled, DEVICE_VERIFIED is empty).
     */
    public boolean popup() {
        boolean stored = prefBool(KEY_POPUP, true);
        try {
            if (prefs.contains(KEY_POPUP)) return stored;
        } catch (Throwable ignored) {
            return stored;
        }
        String key = prefStr(KEY_ADDRESS, "");
        return CapabilityMatrix.popupDefaultEnabled(key) && !CapabilityMatrix.autoDisablePopup(key);
    }
    public boolean earAuto() { return prefBool(KEY_EAR_AUTO, true); }
    public boolean stemKeys() { return prefBool(KEY_STEM_KEYS, true); }
    public boolean claimOwnership() { return prefBool(KEY_CLAIM, true); }
    /** Saved head-gesture preference; default off when the key was never written. */
    public boolean headGesturesPref() { return prefBool(KEY_HEAD_GESTURES, false); }
    /** Kept for existing UI bindings; returns the saved preference. */
    public boolean headGestures() { return headGesturesPref(); }
    /** Effective head-gesture state: preference on AND phone/call permission granted. */
    public boolean headGesturesEffective() {
        return Policy.headGesturesEffective(headGesturesPref(), phonePermissionGranted());
    }
    public boolean phonePermissionGranted() {
        try {
            return app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                    && app.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }
    public boolean autoReconnect() { return prefBool(KEY_AUTO_RECONNECT, true); }
    public int lowBatteryThreshold() { return prefInt(KEY_LOW_BATTERY, 20); }

    /** Debug-only evaluator threshold: debugLowBattery raises it so demo levels can trigger. */
    private int evalLowBatteryThreshold() {
        int threshold = lowBatteryThreshold();
        if (demoMode && debugLowBattery && isDebuggable()) return Math.max(threshold, 100);
        return threshold;
    }

    /**
     * Effective low-battery threshold shared by notifications and the home exception strip;
     * includes the debug-only demo override from {@code --ez debugLowBattery}.
     */
    public int effectiveLowBatteryThreshold() {
        return evalLowBatteryThreshold();
    }
    public boolean island() { return prefBool(KEY_ISLAND, false); }
    /** True when the user opted into the classic (2.0.2) home page; default is the new home. */
    public boolean homeClassic() { return prefBool(KEY_HOME_CLASSIC, false); }
    public void setHomeClassic(boolean v) {
        prefs.edit().putBoolean(KEY_HOME_CLASSIC, v).apply();
        notifyChanged();
    }
    public boolean offline() { return prefBool(KEY_OFFLINE, false); }
    public static boolean offlineEnabled(Context context) {
        if (context == null) return false;
        try {
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OFFLINE, false);
        } catch (Throwable t) {
            return false;
        }
    }
    public void setOffline(boolean v) {
        prefs.edit().putBoolean(KEY_OFFLINE, v).apply();
        if (v) {
            try {
                AppUpdater.get(app).onOfflineChanged();
            } catch (Throwable ignored) {
            }
        }
        notifyChanged();
    }
    /** Firmware timeline is read-only metadata; firmware downloads/flashing are never implemented. */
    public String currentFirmwareVersion() {
        if (thirdPartyMode) {
            String v = tpFirmware;
            return v == null ? "" : v.trim();
        }
        if (xiaomiMode) {
            String v = xVersion;
            return v == null ? "" : v.trim();
        }
        Session.State st = state;
        String v = st == null ? null : st.firmwareVersion();
        return v == null ? "" : v.trim();
    }
    private String firmwareDeviceKey() {
        String a = address;
        if (a == null || a.isEmpty()) a = prefStr(KEY_ADDRESS, "");
        return FirmwareTimeline.deviceKey(a);
    }
    private synchronized void observeFirmwareVersion() {
        if (connection != Connection.CONNECTED) return;
        String cur = currentFirmwareVersion();
        if (cur.isEmpty()) return;
        String key = firmwareDeviceKey();
        if ("unknown".equals(key)) return;
        java.util.Map<String, FirmwareTimeline.Seen> seenMap =
                FirmwareTimeline.decodeSeen(prefStr(KEY_FIRMWARE_SEEN, "{}"));
        FirmwareTimeline.Seen seen = seenMap.get(key);
        long now = System.currentTimeMillis();
        if (seen == null) {
            seenMap.put(key, new FirmwareTimeline.Seen(cur, now));
            prefs.edit().putString(KEY_FIRMWARE_SEEN, FirmwareTimeline.encodeSeen(seenMap)).apply();
            if (key.equals(fwPendingKey)) fwPending = null;
            return;
        }
        if (!cur.equals(seen.version)) {
            if (fwPending == null || !key.equals(fwPendingKey)
                    || !cur.equals(fwPending.to) || !seen.version.equals(fwPending.from)) {
                fwPending = new FirmwareTimeline.Pending(seen.version, cur, now);
                fwPendingKey = key;
            }
            return;
        }
        if (key.equals(fwPendingKey)) fwPending = null;
        if (now - seen.at > 60_000L) {
            seenMap.put(key, new FirmwareTimeline.Seen(cur, now));
            prefs.edit().putString(KEY_FIRMWARE_SEEN, FirmwareTimeline.encodeSeen(seenMap)).apply();
        }
    }
    public FirmwareTimeline.Pending firmwarePending() {
        observeFirmwareVersion();
        FirmwareTimeline.Pending p = fwPending;
        if (p == null) return null;
        String key = firmwareDeviceKey();
        return key.equals(fwPendingKey) ? p : null;
    }
    public FirmwareTimeline.Seen firmwareSeen() {
        observeFirmwareVersion();
        String key = firmwareDeviceKey();
        return FirmwareTimeline.decodeSeen(prefStr(KEY_FIRMWARE_SEEN, "{}")).get(key);
    }
    public java.util.List<FirmwareTimeline.Entry> firmwareLog() {
        return FirmwareTimeline.decodeLog(prefStr(KEY_FIRMWARE_LOG, "[]"));
    }
    public String firmwareTimelineSignature() {
        observeFirmwareVersion();
        FirmwareTimeline.Seen seen = firmwareSeen();
        FirmwareTimeline.Pending p = firmwarePending();
        return (seen == null ? "-" : seen.version + "@" + seen.at) + "|"
                + (p == null ? "-" : p.from + ">" + p.to) + "|" + firmwareLog().size();
    }
    public void confirmFirmwareChange() {
        observeFirmwareVersion();
        FirmwareTimeline.Pending p = fwPending;
        String key = fwPendingKey;
        if (p == null || key == null || key.isEmpty() || !key.equals(firmwareDeviceKey())) return;
        String cur = currentFirmwareVersion();
        if (cur.isEmpty()) cur = p.to;
        long now = System.currentTimeMillis();
        java.util.Map<String, FirmwareTimeline.Seen> seenMap =
                FirmwareTimeline.decodeSeen(prefStr(KEY_FIRMWARE_SEEN, "{}"));
        seenMap.put(key, new FirmwareTimeline.Seen(cur, now));
        java.util.List<FirmwareTimeline.Entry> log =
                FirmwareTimeline.append(firmwareLog(), new FirmwareTimeline.Entry(now, key, p.from, p.to));
        prefs.edit().putString(KEY_FIRMWARE_SEEN, FirmwareTimeline.encodeSeen(seenMap))
                .putString(KEY_FIRMWARE_LOG, FirmwareTimeline.encodeLog(log)).apply();
        fwPending = null;
        fwPendingKey = "";
        notifyChanged();
    }
    public void clearFirmwareLog() {
        // Only the confirmed log is cleared; seen baseline stays so a pending change is
        // re-detected and still requires explicit confirmation.
        prefs.edit().remove(KEY_FIRMWARE_LOG).apply();
        notifyChanged();
    }
    /** Last three connection attempts as a compact bit string ("1"=success, "0"=failure). */
    private synchronized void recordConnectAttempt(boolean ok) {
        recordConnectAttempt(ok, false);
    }

    private synchronized void recordConnectAttempt(boolean ok, boolean force) {
        if (demoMode && !force) return;
        String s = prefStr(KEY_CONNECT_RING, "") + (ok ? "1" : "0");
        if (s.length() > 3) s = s.substring(s.length() - 3);
        prefs.edit().putString(KEY_CONNECT_RING, s).apply();
    }
    public String connectRingSignal() {
        return prefStr(KEY_CONNECT_RING, "");
    }
    public int connectRingSuccesses() {
        int n = 0;
        for (int i = 0; i < connectRingSignal().length(); i++) {
            if (connectRingSignal().charAt(i) == '1') n++;
        }
        return n;
    }
    public int connectRingTotal() {
        return Math.min(3, connectRingSignal().length());
    }
    public void recordManualConnectSuccess() {
        if (connection != Connection.CONNECTED) return;
        recordConnectAttempt(true, true);
        notifyChanged();
    }
    public void clearBatteryHistory() {
        if (demoMode) {
            demoHistory = Collections.emptyList();
            notifyChanged();
            return;
        }
        prefs.edit().remove(KEY_HISTORY).apply();
        cachedHistory = Collections.emptyList();
        historyVersion++;
        historyCacheVersion = historyVersion;
        notifyChanged();
    }
    public void clearProfiles() {
        android.content.SharedPreferences.Editor ed = prefs.edit().remove(KEY_PROFILES);
        ed.remove(KEY_IRK).remove(KEY_ENC).apply();
        notifyChanged();
    }
    /** Sanitized backup JSON (no pairing keys, addresses, widget token or update state). */
    public String backupJson() {
        return Backup.exportJson(prefs.getAll(), System.currentTimeMillis());
    }
    /** Import validated backup JSON: merges safe prefs and battery history; corrupt input is rejected before changes. */
    public boolean importBackupJson(String json) {
        try {
            Backup.Parsed parsed = Backup.parse(json);
            android.content.SharedPreferences.Editor ed = prefs.edit();
            for (java.util.Map.Entry<String, Object> e : parsed.prefs.entrySet()) {
                String key = e.getKey();
                if (!Backup.exportableKey(key)) continue;
                Object v = e.getValue();
                String type = parsed.types.get(key);
                if (v instanceof Boolean) {
                    ed.putBoolean(key, (Boolean) v);
                } else if (v instanceof Number) {
                    Number n = (Number) v;
                    if ("i".equals(type)) ed.putInt(key, n.intValue());
                    else if ("f".equals(type)) ed.putFloat(key, n.floatValue());
                    else ed.putLong(key, n.longValue());
                } else if (v instanceof String) {
                    ed.putString(key, (String) v);
                }
            }
            if (!parsed.batteryHistory.isEmpty()) {
                java.util.List<java.util.Map<String, Object>> existing = new java.util.ArrayList<>();
                for (BatterySample b : batteryHistory()) {
                    java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
                    row.put("t", b.t);
                    // Keep the local address for existing rows so per-device history isolation
                    // survives an import; incoming rows stay address-free in the backup itself.
                    if (b.address != null && !b.address.isEmpty()) row.put("a", b.address);
                    if (b.bt > 0) row.put("bt", b.bt);
                    if (b.left >= 0) row.put("l", b.left);
                    if (b.right >= 0) row.put("r", b.right);
                    if (b.single >= 0) row.put("s", b.single);
                    if (b.caseLevel >= 0) row.put("c", b.caseLevel);
                    existing.add(row);
                }
                java.util.List<java.util.Map<String, Object>> merged = Backup.mergeHistory(existing, parsed.batteryHistory);
                ed.putString(KEY_HISTORY, Backup.historyJson(merged));
                cachedHistory = null;
                historyVersion++;
            }
            ed.apply();
            if (offline()) {
                try {
                    AppUpdater.get(app).onOfflineChanged();
                } catch (Throwable ignored) {
                }
            }
            notifyChanged();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
    public boolean developerMode() { return prefBool(KEY_DEV_MODE, false); }

    public void setDeveloperMode(boolean v) {
        prefs.edit().putBoolean(KEY_DEV_MODE, v).apply();
        diag("developerMode=" + v);
        notifyChanged();
    }

    /** Appends a compact timestamped event to the in-memory diagnostic ring. */
    public void diag(String msg) {
        if (msg == null) return;
        String line;
        try {
            line = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(new Date()) + " " + msg;
        } catch (Throwable t) {
            line = msg;
        }
        synchronized (diagEvents) {
            diagEvents.addLast(line);
            while (diagEvents.size() > 240) diagEvents.removeFirst();
        }
    }

    public List<String> diagEvents() {
        synchronized (diagEvents) {
            return new ArrayList<>(diagEvents);
        }
    }

    /** Text summary of runtime state for developer mode / crash reports. No keys or tokens. */
    public String diagReport() {
        StringBuilder sb = new StringBuilder();
        String appVersion = "";
        try {
            appVersion = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        sb.append("App: ").append(appVersion).append(" (").append(app.getPackageName()).append(")\n");
        sb.append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
                .append(") · ROM ").append(phoneOsLabel()).append(" · incremental=").append(Build.VERSION.INCREMENTAL)
                .append('\n');
        sb.append("连接: mode=").append(thirdPartyMode ? "third-party" : xiaomiMode ? "xiaomi" : demoMode ? "demo" : "airpods")
                .append(" state=").append(connection)
                .append(" error=").append(error == null ? "" : error)
                .append(" address=").append(Diag.maskAddress(address))
                .append(" reconnectAttempt=").append(reconnectAttempt)
                .append(" userDisconnected=").append(userDisconnected)
                .append(" developerMode=").append(developerMode()).append('\n');
        String fpLabel = fastPairLabel(address);
        if (!fpLabel.isEmpty()) {
            sb.append("Fast Pair 广播电量: ").append(fpLabel).append('\n');
        }
        int hearingCount = 0;
        try {
            hearingCount = HearingLog.decode(prefStr("hearing.records", "")).size();
        } catch (Throwable ignored) {
        }
        sb.append("数据: offline=").append(offline())
                .append(" connectRing=").append(connectRingSignal())
                .append(" firmwarePending=").append(fwPending != null)
                .append(" hearingRecords=").append(hearingCount)
                .append(" backupSchema=").append(Backup.SCHEMA).append('\n');
        if (thirdPartyMode) {
            ThirdPartyState ts = thirdPartySnap;
            sb.append("第三方耳机: brand=").append(ts.brandKey).append(" name=").append(ts.name)
                    .append(" address=").append(Diag.maskAddress(ts.address))
                    .append(" battery=").append(ts.battery).append(" gattConnected=").append(ts.gattConnected)
                    .append(" manufacturer=").append(ts.manufacturer).append(" model=").append(ts.model)
                    .append(" firmware=").append(ts.firmware).append(" serial=").append(Diag.maskSerial(ts.serial))
                    .append(" error=").append(ts.error).append('\n');
        } else if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            sb.append("小米耳机: name=").append(xs.name).append(" version=").append(xs.version)
                    .append(" serial=").append(Diag.maskSerial(xs.serial))
                    .append(" vendor=").append(String.format(Locale.ROOT, "%04X", xs.vendor))
                    .append(" product=").append(String.format(Locale.ROOT, "%04X", xs.product))
                    .append(" battery=").append(xs.left).append('/').append(xs.right).append('/').append(xs.caseLevel)
                    .append(" charging=").append(xs.leftCharging).append('/').append(xs.rightCharging).append('/').append(xs.caseCharging)
                    .append(" noise=").append(xs.noiseMode).append(" level=").append(xs.noiseLevel)
                    .append(" eq=").append(xs.eqPreset).append(" inEar=").append(xs.inEarRaw)
                    .append(" touch=").append(xs.touchRaw == null ? "none" : Bytes.hex(xs.touchRaw))
                    .append(" error=").append(xs.error).append('\n');
            String xTrace = xiaomiClient.traceText();
            if (!xTrace.isEmpty()) {
                if (xTrace.length() > 600) xTrace = xTrace.substring(xTrace.length() - 600);
                sb.append("小米链路: ").append(xTrace).append('\n');
            }
            XiaomiAdvanced adv = xs.adv;
            sb.append("小米高级: adaptiveSound=").append(adv.adaptiveSound).append(" promptSounds=").append(adv.promptSounds)
                    .append(" personalizedNoise=").append(adv.personalizedNoise).append(" smartNoise=").append(adv.smartNoise)
                    .append(" audibilityAdapt=").append(adv.audibilityAdapt).append(" scene=").append(adv.sceneMode)
                    .append(" spatial=").append(adv.spatialMode).append(" immersion=").append(adv.immersion)
                    .append(" callAnswer=").append(adv.callAnswer).append(" promptVol=").append(adv.promptVolume)
                    .append(" fit=").append(adv.fitSupport).append('/').append(adv.fitLeft).append('/').append(adv.fitRight)
                    .append(" running=").append(adv.fitRunning).append(" cycle=").append(adv.cycleLeft).append('/').append(adv.cycleRight)
                    .append(" assistantWake=").append(adv.assistantWake).append(" dialogue=").append(adv.dialogueDuration)
                    .append(" spatialRaw=").append(adv.spatialAudioRaw).append(" personalSpatial=").append(adv.personalSpatialReady).append('/').append(adv.personalSpatialOn)
                    .append(" swim=").append(adv.swimLength)
                    .append(" caseVol=").append(adv.caseVolumes[0]).append('/').append(adv.caseVolumes[1]).append('/').append(adv.caseVolumes[2])
                    .append(" caseSteps=").append(adv.caseSteps[0]).append('/').append(adv.caseSteps[1]).append('/').append(adv.caseSteps[2])
                    .append(" customEq=").append(xs.customEq == null ? "none" : xs.customEq.bandCount + "x" + xs.customEq.maxDb)
                    .append('\n');
        } else {
            Session.State st = state;
            Models.Model m = st.model();
            sb.append("AirPods: name=").append(st.name()).append(" model=").append(m == null ? "?" : m.kind + "/" + m.name)
                    .append(" firmware=").append(st.firmwareVersion()).append(" serial=").append(Diag.maskSerial(st.serialNumber()))
                    .append(" battery=")
                    .append(st.batteryLeft == null ? "-" : st.batteryLeft.level).append('/')
                    .append(st.batteryRight == null ? "-" : st.batteryRight.level).append('/')
                    .append(st.batteryCase == null ? "-" : st.batteryCase.level).append('/')
                    .append(st.batterySingle == null ? "-" : st.batterySingle.level)
                    .append(" mode=").append(st.listeningMode()).append(" ear=").append(st.earSummary())
                    .append(" info=").append(maskedInfo(st.infoFields)).append('\n');
            sb.append("ATT: tried=").append(attTried).append(" checking=").append(attChecking)
                    .append(" available=").append(attAvailable).append(" error=").append(attError == null ? "" : attError)
                    .append(" loud=").append(attHasLoud).append('/').append(attLoudEnabled)
                    .append(" trans=").append(attHasTransparency).append(" hearing=").append(attHasHearing).append('\n');
        }
        HrState hr = hrCached;
        sb.append("心率: enabled=").append(hrEnabled).append(" status=").append(hr == null ? "?" : hr.status)
                .append(" bpm=").append(hr == null ? -1 : hr.bpm).append(" samples=").append(hr == null || hr.samples == null ? 0 : hr.samples.size())
                .append(" error=").append(hr == null || hr.error == null ? "" : hr.error)
                .append(" genericBle=").append(hasGenericBleHeartRate() ? (genericBleHeartRateName() + "@" + Diag.maskAddress(genericBleHeartRateAddress())) : "none")
                .append(" bleActive=").append(heartRateBleActive()).append('\n');
        sb.append("固件: busy=").append(firmwareBusy).append(" msg=").append(firmwareMessage)
                .append(" checkedAt=").append(firmwareCheckedAt).append('\n');
        try {
            Firmware.Result ar = appleFirmwareResult();
            sb.append("  Apple: ").append(ar.status).append(" current=").append(ar.current).append(" latest=").append(ar.latest).append(" src=").append(ar.source).append('\n');
            Firmware.Result xr = xiaomiFirmwareResult();
            sb.append("  Xiaomi: ").append(xr.status).append(" current=").append(xr.current).append(" latest=").append(xr.latest).append(" src=").append(xr.source).append('\n');
        } catch (Throwable t) {
            sb.append("  firmware lookup failed: ").append(t).append('\n');
        }
        try {
            AppUpdater.State us = AppUpdater.get(app).state();
            sb.append("更新: current=").append(us.currentVersion).append(" latest=").append(us.latestVersion)
                    .append(" hasUpdate=").append(us.hasUpdate).append(" downloading=").append(us.downloading)
                    .append(" progress=").append(us.progress).append(" ready=").append(us.readyToInstall)
                    .append(" canInstall=").append(us.canInstallPackages).append(" error=").append(us.error).append('\n');
        } catch (Throwable t) {
            sb.append("更新状态读取失败: ").append(t).append('\n');
        }
        return sb.toString();
    }

    private static String maskedInfo(List<String> info) {
        if (info == null || info.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < info.size(); i++) {
            if (sb.length() > 0) sb.append('|');
            String v = info.get(i);
            if (i == 3 || i == 8 || i == 9) v = Diag.maskSerial(v);
            sb.append(v == null ? "" : v);
        }
        return sb.toString();
    }
    /** 0 = follow system, 1 = light, 2 = dark. */
    public int appearance() { return prefInt(KEY_APPEARANCE, 0); }

    /** Accent palette index: 0 blue, 1 teal, 2 purple, 3 orange, 4 pink, 5 green. */
    public int accent() { return prefInt(KEY_ACCENT, 0); }

    public void setAccent(int index) {
        prefs.edit().putInt(KEY_ACCENT, Math.max(0, Math.min(5, index))).apply();
        notifyChanged();
    }

    /** 0 system default, 1..3 gradients, 4 custom image (backgroundUri). */
    public int backgroundStyle() { return prefInt(KEY_BG, 0); }

    public void setBackgroundStyle(int style) {
        prefs.edit().putInt(KEY_BG, Math.max(0, Math.min(4, style))).apply();
        notifyChanged();
    }

    public String backgroundUri() { return prefStr(KEY_BG_URI, null); }

    public void setBackgroundUri(String uri) {
        if (uri == null) prefs.edit().remove(KEY_BG_URI).apply();
        else prefs.edit().putString(KEY_BG_URI, uri).apply();
        notifyChanged();
    }

    public void setAppearance(int mode) {
        int m = Math.max(0, Math.min(2, mode));
        prefs.edit().putInt(KEY_APPEARANCE, m).apply();
        applyStoredAppearance(app);
        notifyChanged();
    }

    /** Applies the in-app appearance choice to UiModeManager (per-app night mode). */
    public static void applyStoredAppearance(Context ctx) {
        try {
            int mode = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_APPEARANCE, 0);
            android.app.UiModeManager um = ctx.getSystemService(android.app.UiModeManager.class);
            if (um == null) return;
            int night = mode == 1 ? android.app.UiModeManager.MODE_NIGHT_NO
                    : mode == 2 ? android.app.UiModeManager.MODE_NIGHT_YES
                    : android.app.UiModeManager.MODE_NIGHT_AUTO;
            um.setApplicationNightMode(night);
        } catch (Throwable ignored) {
        }
    }

    public void setAutoConnect(boolean v) { prefs.edit().putBoolean(KEY_AUTO_CONNECT, v).apply(); notifyChanged(); }

    public void setPopup(boolean v) { prefs.edit().putBoolean(KEY_POPUP, v).apply(); updateScan(); notifyChanged(); }

    public void setEarAuto(boolean v) { prefs.edit().putBoolean(KEY_EAR_AUTO, v).apply(); notifyChanged(); }

    public void setStemKeys(boolean v) { prefs.edit().putBoolean(KEY_STEM_KEYS, v).apply(); notifyChanged(); }

    public void setClaimOwnership(boolean v) {
        prefs.edit().putBoolean(KEY_CLAIM, v).apply();
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            s.claimOwnershipOnStart = v;
            if (connection == Connection.CONNECTED) {
                sendFrame(s.request(v ? Session.REQ_CLAIM_OWNERSHIP : Session.REQ_RELEASE_OWNERSHIP));
                publishState();
            }
        });
        notifyChanged();
    }

    public void setHeadGestures(boolean v) {
        prefs.edit().putBoolean(KEY_HEAD_GESTURES, v).apply();
        if (!v) {
            gestureActive = false;
            gestureStatus = "";
            removeGestureTimeout();
            notifyChanged();
        } else {
            if (callState == 1 && connection == Connection.CONNECTED && !hrEnabled
                    && headGesturesEffective()) startGestureSession();
            notifyChanged();
        }
    }

    public void setAutoReconnect(boolean v) { prefs.edit().putBoolean(KEY_AUTO_RECONNECT, v).apply(); notifyChanged(); }

    public void setLowBatteryThreshold(int v) {
        prefs.edit().putInt(KEY_LOW_BATTERY, Math.max(0, Math.min(50, v))).apply();
        batteryAlerted = false;
        xiaomiBatteryAlerted = false;
        tpBatteryAlerted = false;
        notifyChanged();
    }

    public void setIsland(boolean v) {
        prefs.edit().putBoolean(KEY_ISLAND, v).apply();
        notifyChanged();
    }

    /** Called by PodNotificationListener when notification access is granted / revoked. */
    public void onNotificationAccessChanged() {
        notifyChanged();
    }

    public boolean hasSavedDevice() {
        String saved = prefStr(KEY_ADDRESS, null);
        return saved != null && !saved.isEmpty();
    }

    /**
     * After in-app bonding: bring up audio profiles (best effort) then connect AACP.
     * Retail ROMs often reject the hidden profile connect calls, and the accessory may
     * need a few seconds to become connectable after bonding, so try up to three times.
     */
    public void connectAfterBond(String addr, android.bluetooth.BluetoothDevice device) {
        if (addr == null || addr.isEmpty()) return;
        try {
            ConnectHint h = hintFor(addr);
            String n = device == null ? null : device.getName();
            if (n == null || n.trim().isEmpty() || "未知设备".equals(n.trim())) {
                if (h != null && !h.name.isEmpty()) n = h.name;
            }
            if (n != null && !n.trim().isEmpty()) {
                rememberScanHint(addr, n, XiaomiProtocol.isXiaomiName(n),
                        Brands.isThirdParty(Brands.detect(n)), Brands.detect(n), device);
                if (XiaomiProtocol.isXiaomiName(n) || Brands.isThirdParty(Brands.detect(n))) {
                    prefs.edit().putString(KEY_NAME, n).apply();
                    rememberProfile(addr, n, null, null);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            HiddenApi.connectProfiles(app, device);
        } catch (Throwable ignored) {
        }
        final int seq = ++bondRetrySeq;
        bondRetryAddr = addr;
        bondRetryDevice = device;
        bondRetryAttempt = 0;
        main.postDelayed(() -> {
            try {
                tryBondConnect(seq);
            } catch (Throwable t) {
                Log.w(TAG, "connectAfterBond: " + t);
            }
        }, 800);
    }

    private void tryBondConnect(final int seq) {
        if (seq != bondRetrySeq) return;
        String addr = bondRetryAddr;
        if (addr == null) return;
        if (demoMode || userDisconnected) {
            clearBondRetry();
            return;
        }
        if (connection == Connection.CONNECTED || connection == Connection.CONNECTING) return;
        String saved = prefStr(KEY_ADDRESS, null);
        if (saved != null && !saved.isEmpty() && !saved.equalsIgnoreCase(addr)) {
            clearBondRetry();
            return;
        }
        bondRetryAttempt++;
        if (bondRetryAttempt > 1 && bondRetryDevice != null) {
            try {
                HiddenApi.connectProfiles(app, bondRetryDevice);
            } catch (Throwable ignored) {
            }
        }
        connect(addr);
        if (bondRetryAttempt < 3) {
            // L2CAP connect has an 8s watchdog; poll until that attempt resolves,
            // then retry immediately (or stop if the user disconnected/cancelled).
            scheduleBondRetryCheck(seq, SystemClock.uptimeMillis() + 10000);
        }
    }

    private void scheduleBondRetryCheck(final int seq, final long deadline) {
        main.postDelayed(() -> {
            try {
                if (seq != bondRetrySeq) return;
                if (connection == Connection.DISCONNECTED) {
                    if (userDisconnected) clearBondRetry();
                    else tryBondConnect(seq);
                } else if (connection == Connection.CONNECTED) {
                    clearBondRetry();
                } else if (SystemClock.uptimeMillis() < deadline) {
                    scheduleBondRetryCheck(seq, deadline);
                } else {
                    // Did not settle within connect timeout + margin; stop auto retries.
                    clearBondRetry();
                }
            } catch (Throwable t) {
                Log.w(TAG, "bond connect retry check: " + t);
            }
        }, 450);
    }

    private void clearBondRetry() {
        bondRetrySeq++;
        bondRetryAddr = null;
        bondRetryDevice = null;
        bondRetryAttempt = 0;
    }

    private static String modelKindOf(Session.State st) {
        try {
            Models.Model m = st == null ? null : st.model();
            return m == null || m.kind == null ? "" : m.kind;
        } catch (Throwable t) {
            return "";
        }
    }

    private static void putSnapshotMeta(JSONObject o, CapabilityMatrix.Family family, String brandKey,
                                        String modelId, boolean modeCapable, BatteryStamp stamp) throws Exception {
        o.put("family", (family == null ? CapabilityMatrix.Family.UNKNOWN : family).name());
        o.put("brandKey", brandKey == null ? "" : brandKey);
        o.put("modelId", modelId == null ? "" : modelId);
        o.put("modeCapable", modeCapable);
        o.put("batteryAt", stamp == null ? 0L : stamp.at);
        o.put("batterySource", stamp == null ? BatteryStamp.Source.UNKNOWN.key : stamp.source.key);
    }

    /** Persists the state widgets render from (so they work without the process alive). */
    private void persistWidgetSnapshot() {
        try {
            Session.State st = state;
            BatteryStamp stamp = batteryStamp();
            JSONObject o = new JSONObject();
            // Xiaomi / third-party snapshots must never derive model metadata from the AACP
            // Session.State: after a direct mode switch it can still hold the old AirPods model.
            if (thirdPartyMode) {
                ThirdPartyState ts = thirdPartySnap;
                String name = ts.displayName();
                CapabilityMatrix.Family family = CapabilityMatrix.Family.infer(
                        name, "", "", xiaomiMode, thirdPartyMode, false);
                o.put("name", name);
                o.put("connected", connection == Connection.CONNECTED);
                o.put("connecting", connection == Connection.CONNECTING);
                o.put("mode", 0);
                o.put("ear", "unknown");
                if (ts.battery >= 0) o.put("single", ts.battery);
                putSnapshotMeta(o, family, thirdPartyBrand, "", false, stamp);
                o.put("at", System.currentTimeMillis());
                prefs.edit().putString(KEY_WIDGET, o.toString()).apply();
                PodWidgets.updateAll(app);
                return;
            }
            if (xiaomiMode) {
                XiaomiState xs = xiaomiSnap;
                String name = xs.displayName();
                CapabilityMatrix.Family family = CapabilityMatrix.Family.infer(
                        name, "", "", xiaomiMode, thirdPartyMode, false);
                boolean modeCapable = CapabilityMatrix.modeAllowed(family) && xs.noiseMode >= 0;
                o.put("name", name);
                o.put("connected", connection == Connection.CONNECTED);
                o.put("connecting", connection == Connection.CONNECTING);
                int mapped = xs.noiseMode == XiaomiProtocol.NOISE_OFF ? 1
                        : xs.noiseMode == XiaomiProtocol.NOISE_ANC ? 2
                        : xs.noiseMode == XiaomiProtocol.NOISE_TRANSPARENCY ? 3 : 0;
                o.put("mode", mapped);
                String ear = "unknown";
                if (xs.inEarRaw >= 0) {
                    XiaomiProtocol.InEarState ie = XiaomiProtocol.parseInEar(xs.inEarRaw);
                    if (ie.leftWorn && ie.rightWorn) ear = "bothIn";
                    else if (ie.leftWorn || ie.rightWorn) ear = "oneIn";
                    else if (ie.leftInCase || ie.rightInCase) ear = "noneIn";
                }
                o.put("ear", ear);
                if (xs.left >= 0) { o.put("left", xs.left); o.put("leftChg", xs.leftCharging); }
                if (xs.right >= 0) { o.put("right", xs.right); o.put("rightChg", xs.rightCharging); }
                if (xs.caseLevel >= 0) { o.put("case", xs.caseLevel); o.put("caseChg", xs.caseCharging); }
                putSnapshotMeta(o, family, BRAND_XIAOMI, "", modeCapable, stamp);
                o.put("at", System.currentTimeMillis());
                prefs.edit().putString(KEY_WIDGET, o.toString()).apply();
                PodWidgets.updateAll(app);
                return;
            }
            String name = st.name();
            if (name == null || name.isEmpty() || "AirPods".equals(name)) {
                String saved = prefStr(KEY_NAME, null);
                if (saved != null && !saved.isEmpty()) name = saved;
            }
            String modelKind = modelKindOf(st);
            CapabilityMatrix.Family family = CapabilityMatrix.Family.infer(
                    name, modelKind, st.modelNumber(), xiaomiMode, thirdPartyMode, false);
            boolean modeCapable = CapabilityMatrix.modeAllowed(family)
                    && (st.supports(Models.CAP_LISTENING_MODE) || st.listeningMode() != 0);
            o.put("name", name == null ? "AirPods" : name);
            o.put("connected", connection == Connection.CONNECTED);
            o.put("connecting", connection == Connection.CONNECTING);
            o.put("mode", st.listeningMode());
            o.put("ear", st.earSummary());
            if (st.batteryLeft != null) {
                o.put("left", st.batteryLeft.level);
                o.put("leftChg", st.batteryLeft.status == 1);
            }
            if (st.batteryRight != null) {
                o.put("right", st.batteryRight.level);
                o.put("rightChg", st.batteryRight.status == 1);
            }
            if (st.batteryCase != null) {
                o.put("case", st.batteryCase.level);
                o.put("caseChg", st.batteryCase.status == 1);
            }
            if (st.batterySingle != null) o.put("single", st.batterySingle.level);
            putSnapshotMeta(o, family, BRAND_AIRPODS, modelKind, modeCapable, stamp);
            o.put("at", System.currentTimeMillis());
            prefs.edit().putString(KEY_WIDGET, o.toString()).apply();
            PodWidgets.updateAll(app);
        } catch (Throwable e) {
            Log.w(TAG, "widget snapshot: " + e);
        }
    }

    // ---- connection lifecycle ----------------------------------------------
    private BluetoothAdapter adapter() {
        BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    public boolean isBluetoothEnabled() {
        BluetoothAdapter a = adapter();
        return a != null && a.isEnabled();
    }

    private static String makerLower() {
        return Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
    }

    private static String incrementalLower() {
        return Build.VERSION.INCREMENTAL == null ? "" : Build.VERSION.INCREMENTAL.toLowerCase(Locale.ROOT);
    }

    public static boolean isHyperOs() {
        String maker = makerLower();
        if (maker.equals("xiaomi") || maker.equals("redmi")) return true;
        String inc = incrementalLower();
        return inc.contains("hyperos") || inc.contains("miui");
    }

    public static boolean isColorOs() {
        String maker = makerLower();
        if (maker.equals("oppo") || maker.equals("oneplus") || maker.equals("realme")) return true;
        String inc = incrementalLower();
        return inc.contains("coloros") || inc.contains("realmeui") || inc.contains("oxygenos");
    }

    public static boolean isHarmonyOs() {
        String maker = makerLower();
        if (maker.equals("huawei") || maker.equals("honor")) return true;
        String inc = incrementalLower();
        return inc.contains("harmony") || inc.contains("magic");
    }

    public static boolean isOriginOs() {
        String maker = makerLower();
        if (maker.equals("vivo") || maker.equals("iqoo")) return true;
        String inc = incrementalLower();
        return inc.contains("originos") || inc.contains("funtouch");
    }

    /** Human-readable phone ROM name used by the permission center. */
    public static String phoneOsLabel() {
        if (isHyperOs()) return "HyperOS 4";
        if (isColorOs()) return "ColorOS";
        if (isHarmonyOs()) return "HarmonyOS";
        if (isOriginOs()) return "OriginOS";
        return "Android";
    }

    public void autoConnectIfEnabled() {
        if (demoMode) return;
        diag("autoConnectIfEnabled");
        String saved = prefStr(KEY_ADDRESS, null);
        if (saved == null || saved.isEmpty()) return;
        if (connection != Connection.DISCONNECTED) return;
        boolean sys = false;
        if (debugSystemConnected && isDebuggable()) {
            sys = true;
        } else {
            try {
                BluetoothAdapter a = adapter();
                if (a != null) sys = Boolean.TRUE.equals(systemConnected(a.getRemoteDevice(saved)));
            } catch (Throwable ignored) {
            }
        }
        if (!Policy.shouldAutoConnect(autoConnect(), sys)) {
            if (autoConnect() && sys) {
                error = "系统已连接 · 点按接管";
                diag("autoConnectIfEnabled skipped: system already connected");
                notifyChanged();
            }
            return;
        }
        userDisconnected = false;
        connect(saved);
    }

    /** Manual "reconnect last earbuds" action used by the device page welcome card. */
    public void reconnectSaved() {
        if (demoMode || connection == Connection.CONNECTING || connection == Connection.CONNECTED) return;
        String saved = prefStr(KEY_ADDRESS, null);
        if (saved == null || saved.isEmpty()) return;
        userDisconnected = false;
        connect(saved);
    }

    private void failConnect(String message) {
        diag("failConnect: " + message);
        recordConnectAttempt(false);
        error = message;
        connection = Connection.DISCONNECTED;
        PodNotify.clear(app);
        PodService.stop(app);
        persistWidgetSnapshot();
        notifyChanged();
    }

    public void connect(String target) {
        if (xiaomiOtaRunning) {
            error = "固件更新进行中，请等待完成后再切换或重连设备";
            notifyChanged();
            return;
        }
        if (demoMode) clearDemo();
        diag("connect target=" + Diag.maskAddress(target));
        if (target == null || target.isEmpty() || connection == Connection.CONNECTING) return;
        final BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            failConnect("此设备不支持蓝牙");
            return;
        }
        if (!adapter.isEnabled()) {
            failConnect("蓝牙未开启，请先打开系统蓝牙");
            return;
        }
        if (app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            failConnect("缺少蓝牙连接权限");
            return;
        }
        if (isWatchTarget(target)) {
            failConnect("检测到手表/手环设备：当前版本专注蓝牙耳机管理，设备中枢将在后续版本接入");
            return;
        }
        clearFindState();
        if (resolveXiaomi(target)) {
            connectXiaomi(target, adapter);
            return;
        }
        Brands.Brand tpBrand = resolveThirdPartyBrand(target);
        if (tpBrand != null) {
            connectThirdParty(target, adapter, tpBrand);
            return;
        }
        if (xiaomiMode) {
            xiaomiMode = false;
            cancelXiaomiPoll();
            xiaomiClient.close();
            synchronized (xiaomiLock) {
                xRinging = false;
                xError = null;
                xBattery = BatteryStamp.UNKNOWN;
                xiaomiSnap = buildXiaomiLocked();
            }
        }
        if (thirdPartyMode) {
            thirdPartyMode = false;
            stopThirdPartyPoll();
            thirdPartyClient.close();
            synchronized (thirdPartyLock) {
                resetThirdPartyLocked("");
            }
        }
        updateScan();
        clearReconnect();
        userDisconnected = false;
        error = null;
        address = target;
        connection = Connection.CONNECTING;
        prefs.edit().putString(KEY_ADDRESS, target).putString(KEY_BRAND, BRAND_AIRPODS).apply();
        PodService.ensureRunning(app);
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
        final long gen = ++connectGeneration;
        postSession(() -> {
            teardownSession();
            client.open(adapter, target, new L2capClient.Listener() {
                @Override public void onOpen() {
                    postSession(() -> handleOpen(gen));
                }

                @Override public void onPacket(byte[] data) {
                    postSession(() -> {
                        if (gen == connectGeneration) handlePacket(data);
                    });
                }

                @Override public void onClosed(String reason) {
                    postSession(() -> {
                        if (gen == connectGeneration) handleClosed(reason);
                    });
                }
            });
        });
    }

    /** User-initiated disconnect: cancels reconnects and stops the service. */
    public void disconnect() {
        if (xiaomiOtaRunning) {
            error = "固件更新进行中，请等待完成后再断开连接";
            notifyChanged();
            return;
        }
        diag("disconnect");
        stopThirdPartyPoll();
        if (demoMode) {
            clearDemo();
            return;
        }
        clearFindState();
        connectGeneration++;
        userDisconnected = true;
        reconnectAttempt = 0;
        clearReconnect();
        clearBondRetry();
        cancelXiaomiPoll();
        cancelFitTimers();
        xFitRunning = false;
        xiaomiClient.close();
        synchronized (xiaomiLock) {
            xRinging = false;
            xError = null;
            xBattery = BatteryStamp.UNKNOWN;
            xiaomiSnap = buildXiaomiLocked();
        }
        thirdPartyClient.close();
        synchronized (thirdPartyLock) {
            tpGattConnected = false;
            tpError = "";
            tpBattery = -1;
            tpUpdatedAt = System.currentTimeMillis();
            tpBatteryStamp = BatteryStamp.UNKNOWN;
            thirdPartySnap = buildThirdPartyLocked();
        }
        gestureActive = false;
        gestureStatus = "";
        removeGestureTimeout();
        postSession(() -> {
            teardownSession();
            connection = Connection.DISCONNECTED;
            error = null;
            state = new Session.State();
            updateScan();
            PodNotify.clear(app);
            PodService.stop(app);
            persistWidgetSnapshot();
            notifyChanged();
        });
    }

    // ---- external automation (see core/Automation allow-list) ---------------

    /** Human label for the connected (or last) device, used in automation toasts. */
    private String connectedLabel() {
        if (xiaomiMode) return xName == null || xName.isEmpty() ? "小米耳机" : xName;
        if (thirdPartyMode) return tpName == null || tpName.isEmpty() ? "第三方耳机" : tpName;
        String addr = address != null && !address.isEmpty() ? address : prefStr(KEY_ADDRESS, "");
        if (!addr.isEmpty()) {
            String n = remoteNameSafe(addr);
            if (n != null && !n.trim().isEmpty()) return n.trim();
        }
        return "耳机";
    }

    public String automationConnectLast() {
        String addr = prefStr(KEY_ADDRESS, null);
        if (addr == null || addr.trim().isEmpty()) return "还没有连接记录，请先在听澜里连接一次耳机";
        if (connection == Connection.CONNECTED || connection == Connection.CONNECTING) return "已连接，无需重连";
        connect(addr.trim());
        return "正在连接 " + connectedLabel();
    }

    public String automationDisconnect() {
        if (connection == Connection.DISCONNECTED) return "当前未连接";
        String label = connectedLabel();
        disconnect();
        return "已断开 " + label;
    }

    public String automationCycleMode() {
        if (connection != Connection.CONNECTED) return "耳机未连接";
        if (demoMode) return "演示模式不支持切换";
        if (thirdPartyMode) return "当前耳机不支持切换聆听模式";
        cycleListeningMode();
        return "已发送切换聆听模式指令";
    }

    private void handleOpen(long gen) {
        if (gen != connectGeneration || connection != Connection.CONNECTING) {
            // superseded or cancelled while the channel was being opened
            if (gen == connectGeneration) client.close();
            return;
        }
        Session s = new Session();
        s.claimOwnershipOnStart = claimOwnership();
        session = s;
        connection = Connection.CONNECTED;
        error = null;
        reconnectAttempt = 0;
        recordConnectAttempt(true);
        diag("airpods L2CAP open");
        state = s.state.copy();
        hrConn = new HeartRate.Connection();
        hrRetryCount = 0;
        hrEarWorn = null;
        hrLocalRecovering = false;
        hrResetStreamFlags();
        if (hrEnabled && !demoMode) {
            synchronized (hrLock) {
                hrWarmupDone = 0;
                hrStatus = HrStatus.STARTING;
                hrError = null;
                hrCached = buildHrSnapshotLocked();
            }
        }
        resetAppleAtt();
        scheduleStartup(s);
        updateScan();
        publishState();
    }

    private void scheduleStartup(Session s) {
        cancelPoll();
        long at = 0;
        for (Session.Step step : s.startupSteps()) {
            at += step.delayMs;
            final byte[] frame = step.frame;
            scheduler.schedule(() -> postSession(() -> {
                if (session == s) sendFrame(frame);
            }), at, TimeUnit.MILLISECONDS);
        }
        final long settle = at + 250;
        for (final int req : new int[]{Session.REQ_BATTERY, Session.REQ_EAR_DETECTION, Session.REQ_CONNECTED_DEVICES, Session.REQ_AUDIO_SOURCE}) {
            scheduler.schedule(() -> postSession(() -> {
                if (session == s) doRequest(req);
            }), settle, TimeUnit.MILLISECONDS);
        }
        if (hrEnabled && !demoMode) {
            scheduler.schedule(() -> postSession(() -> {
                if (session == s && hrEnabled && connection == Connection.CONNECTED) {
                    hrBeginAttempt();
                }
            }), settle + 350, TimeUnit.MILLISECONDS);
        }
        if (!demoMode) {
            scheduler.schedule(() -> postSession(() -> {
                if (session == s && connection == Connection.CONNECTED) maybeStartAppleAtt();
            }), settle + 700, TimeUnit.MILLISECONDS);
        }
        pollFuture = scheduler.scheduleWithFixedDelay(() -> postSession(() -> {
            if (session == s && connection == Connection.CONNECTED) {
                doRequest(Session.REQ_BATTERY);
                doRequest(Session.REQ_EAR_DETECTION);
            }
        }), 30, 30, TimeUnit.SECONDS);
    }

    private void cancelPoll() {
        ScheduledFuture<?> f = pollFuture;
        pollFuture = null;
        if (f != null) f.cancel(false);
    }

    private void teardownSession() {
        cancelPoll();
        resetAppleAtt();
        boolean hrLocal = hrLocalRecovering;
        hrLocalRecovering = false;
        hrOnTransportLost(hrLocal);
        client.close();
        streamDecoder.reset();
        MediaKeys.restore(app);
        Session s = session;
        session = null;
        if (s != null) s.disconnected();
        // Tearing down ends any previous AACP model metadata; Xiaomi / third-party sessions
        // must not inherit the old AirPods model after a direct mode switch.
        state = new Session.State();
    }

    private void sendFrame(byte[] frame) {
        if (frame != null && frame.length > 0) client.send(frame);
    }

    private void handlePacket(byte[] data) {
        Session s = session;
        if (s == null) return;
        List<byte[]> frames;
        try {
            frames = streamDecoder.feed(data);
        } catch (Throwable t) {
            Log.e(TAG, "deframe failed", t);
            streamDecoder.reset();
            return;
        }
        if (frames.isEmpty()) return;
        for (byte[] frame : frames) {
            if (HeartRate.isRtBuddyFrame(frame)) {
                try {
                    hrHandleRtBuddyFrame(frame);
                } catch (Throwable t) {
                    Log.w(TAG, "hr frame handling failed: " + t);
                }
                continue;
            }
            List<Session.Event> events;
            try {
                events = s.ingest(frame);
            } catch (Throwable t) {
                Log.e(TAG, "ingest failed", t);
                continue;
            }
            for (Session.Event e : events) {
                try {
                    handleEvent(e);
                } catch (Throwable t) {
                    Log.e(TAG, "event handling failed", t);
                }
            }
        }
        publishState();
    }

    private void doRequest(int req) {
        Session s = session;
        if (s == null) return;
        sendFrame(s.request(req));
    }

    private void handleEvent(Session.Event e) {
        if (e instanceof Session.BatteryEvent) {
            Session s = session;
            if (s != null) {
                s.state.batteryAt = System.currentTimeMillis();
                s.state.batterySource = BatteryStamp.Source.AACP;
            }
        } else if (e instanceof Session.EarEvent) {
            Session.EarEvent ear = (Session.EarEvent) e;
            String action = ear.action;
            if (action != null && earAuto()) {
                if ("play".equals(action)) MediaKeys.play(app);
                else MediaKeys.pause(app);
            }
            try {
                hrOnEarSummary(ear.summary);
            } catch (Throwable t) {
                Log.w(TAG, "hr ear update: " + t);
            }
        } else if (e instanceof Session.StemPressEvent) {
            Session.StemPressEvent sp = (Session.StemPressEvent) e;
            if (stemKeys()) {
                switch (sp.kind) {
                    case 5: MediaKeys.playPause(app); break;
                    case 6: MediaKeys.next(app); break;
                    case 7: MediaKeys.previous(app); break;
                    case 8: cycleListeningMode(); break;
                    default: break;
                }
            }
        } else if (e instanceof Session.ConversationEvent) {
            Boolean speaking = ((Session.ConversationEvent) e).speaking;
            if (speaking != null) {
                if (speaking) MediaKeys.duck(app);
                else MediaKeys.restore(app);
            }
        } else if (e instanceof Session.MagicKeysEvent || e instanceof Session.InfoEvent) {
            persistIdentity();
            if (e instanceof Session.InfoEvent) {
                // state is refreshed at the end of handlePacket; check eligibility after that copy lands.
                postSession(this::maybeStartAppleAtt);
                postSession(this::maybeSwitchHrToBle);
            }
        } else if (e instanceof Session.LinkEvent) {
            if ("disconnect".equals(((Session.LinkEvent) e).kind)) handleClosed("设备已断开");
        } else if (e instanceof Session.HeadTrackingEvent) {
            if (gestureActive) {
                Session.HeadTrackingEvent ht = (Session.HeadTrackingEvent) e;
                int result = gestureDetector.feed(ht.sample.horizontal, ht.sample.vertical);
                if (result == GestureDetector.NOD) finishGesture(true);
                else if (result == GestureDetector.SHAKE) finishGesture(false);
            }
        }
    }

    private void persistIdentity() {
        Session s = session;
        if (s == null) return;
        byte[] irk = s.state.irk();
        byte[] enc = s.state.encKey();
        String name = s.state.name();
        SharedPreferences.Editor ed = prefs.edit();
        if (irk != null) ed.putString(KEY_IRK, Bytes.hex(irk));
        if (enc != null) ed.putString(KEY_ENC, Bytes.hex(enc));
        if (!"AirPods".equals(name)) ed.putString(KEY_NAME, name);
        else ed.remove(KEY_NAME);
        ed.apply();
        if (address != null) rememberProfile(address, name, irk == null ? null : Bytes.hex(irk), enc == null ? null : Bytes.hex(enc));
        // Newly learned keys make proximity verification (case popup) possible even when disconnected.
        if (irk != null) updateScan();
    }

    private void publishState() {
        Session s = session;
        if (s == null) {
            state = new Session.State();
        } else {
            Session.State snap = s.state.copy();
            state = snap;
            if (connection == Connection.CONNECTED && (!demoMode || debugSurfaces || debugLowBattery)) {
                recordBattery(snap);
                checkLowBattery(snap);
            }
        }
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    private void handleClosed(String reason) {
        if (connection == Connection.DISCONNECTED && session == null) return; // already handled
        diag("airpods closed: " + reason);
        Session s = session;
        boolean wasConnected = connection == Connection.CONNECTED;
        boolean wasConnecting = connection == Connection.CONNECTING;
        if ((wasConnected || wasConnecting) && !userDisconnected) recordConnectAttempt(false);
        cancelPoll();
        resetAppleAtt();
        client.close();
        streamDecoder.reset();
        MediaKeys.restore(app);
        session = null;
        if (s != null) s.disconnected();
        connection = Connection.DISCONNECTED;
        error = reason;
        state = new Session.State();
        hrOnTransportLost(false);
        gestureActive = false;
        gestureStatus = "";
        removeGestureTimeout();
        updateScan();
        boolean retrying = Policy.shouldRetryReconnect(wasConnected, wasConnecting, userDisconnected,
                autoReconnect(), reconnectAttempt);
        if (retrying) {
            scheduleReconnect();
        } else {
            if (reconnectAttempt >= Policy.MAX_RECONNECT_ATTEMPTS) {
                error = (reason != null ? reason + "；" : "") + "自动重连失败，请手动重连";
                reconnectAttempt = 0;
            }
            PodNotify.clear(app);
            PodService.stop(app);
        }
        updateNotification();
        persistWidgetSnapshot();
        notifyChanged();
    }

    private void scheduleReconnect() {
        clearReconnect();
        long delay = Math.min(15000, 2000 + reconnectAttempt * 2000);
        reconnectAttempt++;
        error = "连接已断开，" + (delay / 1000) + " 秒后自动重连（第 " + reconnectAttempt + " 次）…";
        notifyChanged();
        reconnectRunnable = () -> {
            try {
                reconnectRunnable = null;
                if (connection == Connection.DISCONNECTED && !userDisconnected) connect(address);
            } catch (Throwable t) {
                Log.e(TAG, "reconnect failed", t);
            }
        };
        main.postDelayed(reconnectRunnable, delay);
    }

    private void clearReconnect() {
        if (reconnectRunnable != null) {
            main.removeCallbacks(reconnectRunnable);
            reconnectRunnable = null;
        }
    }

    // ---- commands ----------------------------------------------------------
    public void apply(int id, int... value) {
        if (thirdPartyMode) return;
        if (demoMode) {
            Session.State st = state.copy();
            Controls.Command cmd = new Controls.Command(id, value);
            st.controls.put(cmd.id, cmd.raw.clone());
            state = st;
            persistWidgetSnapshot();
            notifyChanged();
            return;
        }
        final int[] vals = value;
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            sendFrame(s.apply(id, vals));
            publishState();
        });
    }

    public void toggle(int id, boolean on) {
        if (thirdPartyMode) return;
        if (id == Controls.PPE_TOGGLE_CONFIG) apply(id, on ? 1 : 0);
        else apply(id, on ? 1 : 2);
    }

    public void setListeningMode(int modeByte) {
        apply(Controls.LISTENING_MODE, modeByte);
    }

    public void cycleListeningMode() {
        if (thirdPartyMode) return;
        if (xiaomiMode) {
            int cur;
            synchronized (xiaomiLock) {
                cur = xNoise;
            }
            int next = cur == XiaomiProtocol.NOISE_ANC ? XiaomiProtocol.NOISE_TRANSPARENCY
                    : cur == XiaomiProtocol.NOISE_TRANSPARENCY ? XiaomiProtocol.NOISE_OFF
                    : XiaomiProtocol.NOISE_ANC;
            xiaomiSetNoise(next);
            return;
        }
        if (demoMode) {
            Session.State st = state;
            setListeningMode(Controls.nextListeningMode(st.listeningMode(), st.listeningModeSet()));
            return;
        }
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            int next = Controls.nextListeningMode(s.state.listeningMode(), s.state.listeningModeSet());
            sendFrame(s.apply(Controls.LISTENING_MODE, next));
            publishState();
        });
    }

    public void rename(String name) {
        if (thirdPartyMode) {
            renameThirdParty(name);
            return;
        }
        if (xiaomiMode) {
            renameXiaomi(name);
            return;
        }
        if (demoMode) {
            String trimmed = name == null ? "" : name.trim();
            Session.State st = state.copy();
            st.renamedTo = trimmed.isEmpty() ? "AirPods" : trimmed;
            state = st;
            persistWidgetSnapshot();
            notifyChanged();
            return;
        }
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            sendFrame(s.rename(name));
            publishState();
        });
    }

    public void setEq(boolean enabled, int low, int mid, int high) {
        if (thirdPartyMode) return;
        if (demoMode) {
            Session.State st = state.copy();
            st.hasEq = true;
            st.eqState = enabled ? 2 : 1;
            st.eqLow = Math.max(0, Math.min(100, low));
            st.eqMid = Math.max(0, Math.min(100, mid));
            st.eqHigh = Math.max(0, Math.min(100, high));
            state = st;
            persistWidgetSnapshot();
            notifyChanged();
            return;
        }
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            sendFrame(s.setEq(enabled, low, mid, high));
            publishState();
        });
    }

    public void setTone(boolean phone, boolean media, float[] eq) {
        if (thirdPartyMode) return;
        if (demoMode) {
            Session.State st = state.copy();
            st.hasPme = true;
            st.pmePhone = phone;
            st.pmeMedia = media;
            if (eq != null) st.pmeEq = Arrays.copyOf(eq, 8);
            state = st;
            persistWidgetSnapshot();
            notifyChanged();
            return;
        }
        postSession(() -> {
            Session s = session;
            if (s == null) return;
            sendFrame(s.setTone(phone, media, eq));
            publishState();
        });
    }

    /** Current mobile media title/artist (requires notification access); null when idle. */
    public String mediaNowPlaying() {
        try {
            return MediaKeys.nowPlaying(app);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Current playback state label (播放中 / 已暂停 …); null when no active session. */
    public String mediaPlaybackState() {
        try {
            return MediaKeys.playbackStateLabel(app);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Media transport helpers for the third-party page (via system MediaController). */
    public void mediaPlayPause() {
        try {
            MediaKeys.playPause(app);
        } catch (Throwable t) {
            Log.w(TAG, "mediaPlayPause: " + t);
        }
    }

    public void mediaNext() {
        try {
            MediaKeys.next(app);
        } catch (Throwable t) {
            Log.w(TAG, "mediaNext: " + t);
        }
    }

    public void mediaPrevious() {
        try {
            MediaKeys.previous(app);
        } catch (Throwable t) {
            Log.w(TAG, "mediaPrevious: " + t);
        }
    }

    public void request(int req) {
        if (thirdPartyMode) return;
        if (demoMode) {
            notifyChanged();
            return;
        }
        postSession(() -> {
            doRequest(req);
            publishState();
        });
    }

    public void refresh() {
        if (thirdPartyMode) {
            refreshThirdParty();
            return;
        }
        if (demoMode) {
            notifyChanged();
            return;
        }
        if (xiaomiMode) {
            final long gen = connectGeneration;
            xiaomiExec.execute(() -> {
                if (gen == connectGeneration && xiaomiMode && connection == Connection.CONNECTED) {
                    pollXiaomi(gen);
                }
            });
            return;
        }
        postSession(() -> {
            doRequest(Session.REQ_BATTERY);
            doRequest(Session.REQ_EAR_DETECTION);
            doRequest(Session.REQ_CONNECTED_DEVICES);
            doRequest(Session.REQ_AUDIO_SOURCE);
            doRequest(Session.REQ_NOTIFICATIONS);
            publishState();
        });
    }

    /** Hands the last [max] packet-log entries to [cb] on the main thread. */
    public void packetLog(int max, java.util.function.Consumer<List<Session.LogEntry>> cb) {
        if (demoMode || thirdPartyMode) {
            main.post(() -> {
                try {
                    cb.accept(Collections.emptyList());
                } catch (Throwable t) {
                    Log.e(TAG, "packetLog cb failed", t);
                }
            });
            return;
        }
        postSession(() -> {
            Session s = session;
            List<Session.LogEntry> out = s == null ? java.util.Collections.emptyList() : s.packetLog(max);
            main.post(() -> {
                try {
                    cb.accept(out);
                } catch (Throwable t) {
                    Log.e(TAG, "packetLog cb failed", t);
                }
            });
        });
    }

    // ---- notification ------------------------------------------------------
    private void updateNotification() {
        if (demoMode && !debugSurfaces) return;
        PodNotify.update(app, true);
    }

    /**
     * Ongoing-notification payload built from live state under the same capability
     * gates as every other readout surface. Returns null when the notification should
     * be cleared (disconnected without a reconnect message).
     */
    PodNotify.Payload notificationPayload() {
        Connection c = connection;
        if (c == Connection.DISCONNECTED) {
            if (error != null && error.contains("重连")) {
                return PodNotify.Payload.message("听澜", error);
            }
            return null;
        }
        if (c == Connection.CONNECTING) {
            String text;
            if (thirdPartyMode) {
                ThirdPartyState ts = thirdPartySnap;
                text = "正在连接 " + (ts == null || ts.name == null || ts.name.isEmpty() ? "耳机" : ts.displayName()) + "…";
            } else if (xiaomiMode) {
                text = "正在连接小米耳机…";
            } else {
                text = "正在连接…";
            }
            return PodNotify.Payload.message("听澜", text);
        }
        CapabilityMatrix.Family fam = family();
        boolean readout = CapabilityMatrix.readout(fam, CapabilityMatrix.Capability.BATTERY);
        boolean modeOk = modeCapable();
        boolean allowCycle = modeOk && CapabilityMatrix.modeAllowed(fam);
        String cycleLabel = "切换模式" + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.NOISE);
        String title;
        if (thirdPartyMode) {
            ThirdPartyState ts = thirdPartySnap;
            title = ts == null || ts.name == null || ts.name.isEmpty() ? "耳机" : ts.displayName();
        } else if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            title = xs == null || xs.name == null || xs.name.isEmpty() ? "耳机" : xs.displayName();
        } else {
            title = state == null ? null : state.name();
            if (title == null || title.isEmpty()) title = "听澜";
        }
        if (!readout) {
            // UNKNOWN / UNSUPPORTED battery: neutral body, never a percentage or a mode action.
            return new PodNotify.Payload(title, "已连接 · 能力待确认", "已连接 · 能力待确认",
                    -1, false, cycleLabel);
        }
        long now = System.currentTimeMillis();
        List<String> batteryParts = new ArrayList<>();
        String modePart = "";
        if (thirdPartyMode) {
            ThirdPartyState ts = thirdPartySnap;
            if (ts != null && ts.battery >= 0) batteryParts.add("电量 " + ts.battery + "%");
        } else if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            if (xs != null) {
                if (xs.left >= 0) batteryParts.add("左 " + xs.left + "%");
                if (xs.right >= 0) batteryParts.add("右 " + xs.right + "%");
                if (xs.caseLevel >= 0) batteryParts.add("盒 " + xs.caseLevel + "%");
                if (modeOk && xs.noiseMode >= 0) {
                    modePart = XiaomiProtocol.noiseName(xs.noiseMode)
                            + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.NOISE);
                }
            }
        } else {
            Session.State st = state;
            if (st != null) {
                if (st.batterySingle != null) {
                    batteryParts.add("电量 " + st.batterySingle.level + "%");
                } else {
                    if (st.batteryLeft != null) batteryParts.add("左 " + st.batteryLeft.level + "%");
                    if (st.batteryRight != null) batteryParts.add("右 " + st.batteryRight.level + "%");
                    if (st.batteryCase != null) batteryParts.add("盒 " + st.batteryCase.level + "%");
                }
                if (modeOk) {
                    Controls.ListeningMode lm = Controls.ListeningMode.fromByte(st.listeningMode());
                    if (lm != null) {
                        modePart = lm.label + PodWidgets.parenTag(fam, CapabilityMatrix.Capability.NOISE);
                    }
                }
            }
        }
        List<String> parts = new ArrayList<>();
        if (!batteryParts.isEmpty()) {
            if (modePart.isEmpty()) {
                String tag = PodWidgets.parenTag(fam, CapabilityMatrix.Capability.BATTERY);
                int last = batteryParts.size() - 1;
                batteryParts.set(last, batteryParts.get(last) + tag);
            }
            parts.addAll(batteryParts);
        }
        if (!modePart.isEmpty()) parts.add(modePart);
        if (parts.isEmpty()) parts.add("已连接");
        BatteryStamp stamp = batteryStamp();
        parts.add(PodWidgets.updateTimeText(stamp.at, now));
        String text = joinParts(parts);
        int level = -1;
        if (thirdPartyMode) {
            ThirdPartyState ts = thirdPartySnap;
            if (ts != null) level = ts.battery;
        } else if (xiaomiMode) {
            XiaomiState xs = xiaomiSnap;
            if (xs != null) {
                if (xs.left >= 0) level = xs.left;
                if (xs.right >= 0) level = level < 0 ? xs.right : Math.min(level, xs.right);
                if (level < 0) level = xs.caseLevel;
            }
        } else if (state != null) {
            level = state.headlineBattery();
        }
        if (level < 0 || level > 100) level = -1;
        return new PodNotify.Payload(title, text, text, level, allowCycle, cycleLabel);
    }

    private static String joinParts(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(p);
        }
        return sb.toString();
    }

    // ---- battery history & low-battery alert -------------------------------
    public synchronized List<BatterySample> batteryHistory() {
        if (demoMode) return demoHistory == null ? Collections.emptyList() : demoHistory;
        if (cachedHistory != null && historyCacheVersion == historyVersion) return cachedHistory;
        List<BatterySample> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefStr(KEY_HISTORY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String addr = o.has("a") ? o.optString("a", null) : null;
                out.add(new BatterySample(o.optLong("t", 0), addr, o.optInt("l", -1), o.optInt("r", -1),
                        o.optInt("s", -1), o.optInt("c", -1), o.optLong("bt", 0L)));
            }
        } catch (Throwable ignored) {
        }
        cachedHistory = Collections.unmodifiableList(out);
        historyCacheVersion = historyVersion;
        return cachedHistory;
    }

    /**
     * Battery history for one earbud model. New samples carry their Bluetooth
     * address so AirPods / Xiaomi / third-party histories never mix; legacy
     * entries without an address are only shown for AirPods.
     */
    public synchronized List<BatterySample> batteryHistoryFor(String addr, boolean includeLegacy) {
        List<BatterySample> all = batteryHistory();
        if (demoMode || addr == null || addr.isEmpty()) return all;
        List<BatterySample> out = new ArrayList<>();
        for (BatterySample b : all) {
            if (b.address == null || b.address.isEmpty()) {
                if (includeLegacy) out.add(b);
            } else if (b.address.equalsIgnoreCase(addr)) {
                out.add(b);
            }
        }
        return out;
    }

    private synchronized void recordBattery(Session.State st) {
        int l = st.batteryLeft != null ? st.batteryLeft.level : -1;
        int r = st.batteryRight != null ? st.batteryRight.level : -1;
        int s = st.batterySingle != null ? st.batterySingle.level : -1;
        int c = st.batteryCase != null ? st.batteryCase.level : -1;
        recordBatteryValues(address, l, r, s, c, st.batteryAt);
    }

    private synchronized void recordBatteryValues(String addr, int l, int r, int s, int c, long bt) {
        if (demoMode) return;
        if (l < 0 && r < 0 && s < 0 && c < 0) return;
        List<BatterySample> list = new ArrayList<>(batteryHistory());
        long now = System.currentTimeMillis();
        BatterySample last = list.isEmpty() ? null : list.get(list.size() - 1);
        boolean sameAddr = last != null && (last.address == null
                ? (addr == null || addr.isEmpty())
                : last.address.equalsIgnoreCase(addr));
        if (last != null && sameAddr && last.left == l && last.right == r && last.single == s
                && last.caseLevel == c && now - last.t < 60000) return;
        list.add(new BatterySample(now, addr == null || addr.isEmpty() ? null : addr, l, r, s, c, bt));
        while (list.size() > 500 || (!list.isEmpty() && now - list.get(0).t > 7L * 24 * 3600 * 1000)) list.remove(0);
        JSONArray arr = new JSONArray();
        for (BatterySample b : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("t", b.t);
                if (b.bt > 0) o.put("bt", b.bt);
                if (b.address != null && !b.address.isEmpty()) o.put("a", b.address);
                if (b.left >= 0) o.put("l", b.left);
                if (b.right >= 0) o.put("r", b.right);
                if (b.single >= 0) o.put("s", b.single);
                if (b.caseLevel >= 0) o.put("c", b.caseLevel);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply();
        cachedHistory = Collections.unmodifiableList(new ArrayList<>(list));
        historyVersion++;
        historyCacheVersion = historyVersion;
    }

    private void checkLowBattery(Session.State st) {
        if (demoMode && !debugLowBattery) return;
        if (!CapabilityMatrix.readout(familyForState(st), CapabilityMatrix.Capability.BATTERY)) {
            batteryAlerted = false;
            return;
        }
        int threshold = evalLowBatteryThreshold();
        if (threshold <= 0) {
            batteryAlerted = false;
            return;
        }
        Policy.LowBatteryResult hit = Policy.lowBatteryHit(threshold,
                st.batteryLeft == null ? null : Policy.level(st.batteryLeft.level, st.batteryLeft.status == 1),
                st.batteryRight == null ? null : Policy.level(st.batteryRight.level, st.batteryRight.status == 1),
                st.batterySingle == null ? null : Policy.level(st.batterySingle.level, st.batterySingle.status == 1),
                null);
        if (hit.isLow() && !batteryAlerted) {
            batteryAlerted = true;
            String which;
            if (hit.hit == Policy.LowBatteryHit.LEFT) which = "左耳";
            else if (hit.hit == Policy.LowBatteryHit.RIGHT) which = "右耳";
            else which = "耳机";
            String text = which + "电量 " + hit.level + "%，请注意充电";
            PodNotify.alert(app, st.name(), text);
        } else if (!hit.isLow() && batteryAlerted) {
            boolean recovered = true;
            if (st.batteryLeft != null && st.batteryLeft.status != 1 && st.batteryLeft.level <= threshold + 5) recovered = false;
            if (st.batteryRight != null && st.batteryRight.status != 1 && st.batteryRight.level <= threshold + 5) recovered = false;
            if (st.batterySingle != null && st.batterySingle.status != 1 && st.batterySingle.level <= threshold + 5) recovered = false;
            if (recovered) batteryAlerted = false;
        }
    }

    // ---- multi-pair profiles ----------------------------------------------
    public synchronized List<Profile> profiles() {
        List<Profile> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(prefStr(KEY_PROFILES, "{}"));
            Iterator<String> it = root.keys();
            while (it.hasNext()) {
                String addr = it.next();
                JSONObject o = root.optJSONObject(addr);
                if (o == null) continue;
                out.add(new Profile(addr, o.optString("name", null), o.optString("irk", null), o.optString("enc", null)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private synchronized void rememberProfile(String addr, String name, String irkHex, String encHex) {
        if (addr == null) return;
        try {
            JSONObject root = new JSONObject(prefStr(KEY_PROFILES, "{}"));
            JSONObject o = root.optJSONObject(addr);
            if (o == null) o = new JSONObject();
            if (name != null && !name.isEmpty()) o.put("name", name);
            if (irkHex != null) o.put("irk", irkHex);
            if (encHex != null) o.put("enc", encHex);
            root.put(addr, o);
            prefs.edit().putString(KEY_PROFILES, root.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    public String profileName(String addr) {
        for (Profile p : profiles()) {
            if (addr != null && addr.equalsIgnoreCase(p.address) && p.name != null && !p.name.isEmpty()) return p.name;
        }
        return null;
    }

    // ---- paired devices list ----------------------------------------------
    public static boolean isAirpods(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("airpods") || n.contains("beats") || n.contains("powerbeats");
    }

    /** Best-effort system Bluetooth connection state using public profile APIs. */
    private Boolean systemConnected(BluetoothDevice d) {
        if (debugSystemConnected && isDebuggable()) return Boolean.TRUE;
        try {
            BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
            if (bm == null) return null;
            for (int profile : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.GATT}) {
                if (bm.getConnectionState(d, profile) == BluetoothProfile.STATE_CONNECTED) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        } catch (Throwable t) {
            return null;
        }
    }

    public List<DeviceEntry> bondedDevices() {
        List<DeviceEntry> out = new ArrayList<>();
        if (demoMode) {
            if (xiaomiMode) {
                out.add(new DeviceEntry("Redmi Buds 6（演示）", address == null ? "DEMO-XIAOMI" : address, false, Boolean.TRUE, true));
            } else if (thirdPartyMode) {
                out.add(new DeviceEntry("OPPO Enco X3（演示）", address == null ? "DEMO-OPPO" : address, false, Boolean.TRUE, false));
            } else {
                out.add(new DeviceEntry("AirPods Pro（演示）", address == null ? "DEMO" : address, true, Boolean.TRUE, false));
            }
            return out;
        }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) return out;
        if (app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return out;
        try {
            List<BluetoothDevice> devices = new ArrayList<>(a.getBondedDevices());
            final java.util.Map<String, Boolean> connStates = new java.util.HashMap<>();
            for (BluetoothDevice d : devices) connStates.put(d.getAddress(), systemConnected(d));
            devices.sort((x, y) -> {
                String nx = x.getName() == null ? "" : x.getName();
                String ny = y.getName() == null ? "" : y.getName();
                int rx = deviceSortRank(nx);
                int ry = deviceSortRank(ny);
                if (rx != ry) return ry - rx;
                boolean cx = Boolean.TRUE.equals(connStates.get(x.getAddress()));
                boolean cy = Boolean.TRUE.equals(connStates.get(y.getAddress()));
                if (cx != cy) return cx ? -1 : 1;
                return nx.compareToIgnoreCase(ny);
            });
            for (BluetoothDevice d : devices) {
                String name = d.getName() == null ? d.getAddress() : d.getName();
                boolean watchLike = DeviceProfiles.isWatchLike(name);
                out.add(new DeviceEntry(name, d.getAddress(), !watchLike && isAirpods(name), connStates.get(d.getAddress()),
                        !watchLike && XiaomiProtocol.isXiaomiName(name)));
            }
        } catch (Throwable e) {
            Log.w(TAG, "bondedDevices: " + e);
        }
        return out;
    }

    // ---- BLE scanning: popup, find-earbuds, RSSI ---------------------------
    private void updateScan() {
        Runnable task = () -> {
            try {
                updateScanOnMain();
            } catch (Throwable t) {
                Log.e(TAG, "updateScan failed", t);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) task.run();
        else main.post(task);
    }

    private void updateScanOnMain() {
        if (demoMode || xiaomiMode || thirdPartyMode) {
            scanner.stop();
            lidOpen = false;
            return;
        }
        boolean want = (popup() && hasPopupIdentity()) || finding;
        if (!want) {
            scanner.stop();
            lidOpen = false;
            scanError = null;
            return;
        }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) {
            scanner.stop();
            lidOpen = false;
            if (finding) scanError = "蓝牙未开启，请先打开系统蓝牙";
            return;
        }
        boolean can = app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        if (!can) {
            scanner.stop();
            lidOpen = false;
            if (finding) scanError = "缺少蓝牙扫描权限，请先在设备页授权";
            return;
        }
        scanError = null;
        scanner.start(a, finding, new BleScanner.Listener() {
            @Override
            public void onAdvert(byte[] data, String addr, int rssi) {
                main.post(() -> {
                    try {
                        onAdvert(data, addr, rssi);
                    } catch (Throwable t) {
                        Log.e(TAG, "onAdvert failed", t);
                    }
                });
            }

            @Override
            public void onScanFailed(int errorCode) {
                main.post(() -> {
                    try {
                        if (finding) {
                            scanError = "扫描启动失败（错误 " + errorCode + "），请关闭再打开蓝牙后重试";
                            notifyChanged();
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "scan failure handling: " + t);
                    }
                });
            }
        });
    }

    /** True when at least one saved device has a 16-byte IRK usable for proximity verification. */
    private boolean hasPopupIdentity() {
        try {
            byte[] primary = Bytes.parseHex(prefStr(KEY_IRK, null));
            if (primary != null && primary.length == 16) return true;
            for (Profile p : profiles()) {
                byte[] irk = Bytes.parseHex(p.irkHex);
                if (irk != null && irk.length == 16) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Stops find-earbuds scanning and clears its transient RSSI/error state. */
    private void clearFindState() {
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        scanError = null;
        main.removeCallbacks(demoScanTick);
    }

    public void setFinding(boolean on) {
        finding = on;
        main.removeCallbacks(demoScanTick);
        scanError = null;
        if (on) {
            if (demoMode) {
                scanRssi = -62;
                scanRssiAt = System.currentTimeMillis();
                main.postDelayed(demoScanTick, 1500);
            } else {
                scanRssi = 0;
                scanRssiAt = 0;
            }
        }
        updateScan();
        notifyChanged();
    }

    private void onAdvert(byte[] data, String addr, int rssi) {
        String[] parts = addr == null ? new String[0] : addr.split(":");
        if (parts.length != 6) return;
        byte[] rpa = new byte[6];
        try {
            for (int i = 0; i < 6; i++) rpa[i] = (byte) Integer.parseInt(parts[i], 16);
        } catch (Throwable e) {
            return;
        }
        List<Profile> candidates = new ArrayList<>();
        candidates.add(new Profile(null, prefStr(KEY_NAME, null), prefStr(KEY_IRK, null), prefStr(KEY_ENC, null)));
        candidates.addAll(profiles());
        boolean haveIrk = false;
        Profile matchedProfile = null;
        Proximity.Ad matchedAd = null;
        for (Profile p : candidates) {
            byte[] irk = Bytes.parseHex(p.irkHex);
            if (irk == null || irk.length != 16) continue;
            haveIrk = true;
            byte[] enc = Bytes.parseHex(p.encHex);
            Proximity.Result r = Proximity.analyze(data, enc, irk, rpa);
            if (!r.ok || r.verified == null || !r.verified) continue;
            if (r.ad != null && r.ad.paired) {
                matchedProfile = p;
                matchedAd = r.ad;
            }
            break;
        }
        // Find-earbuds RSSI: only trust adverts that verified against a saved IRK,
        // or any AirPods-pattern advert when no IRK has been learned yet.
        if (finding && (matchedAd != null || !haveIrk)) {
            scanRssi = rssi;
            scanRssiAt = System.currentTimeMillis();
            notifyChanged();
        }
        if (!popup() && !finding) return;
        if (matchedAd == null) return;
        Proximity.Ad ad = matchedAd;
        long now = System.currentTimeMillis();
        boolean open = ad.lidOpen;
        if (open && !lidOpen && now - lastPopupAt > 4000) {
            lastPopupAt = now;
            String name = matchedProfile != null ? matchedProfile.name : null;
            if (name == null) name = prefStr(KEY_NAME, null);
            if (name == null && ad.model() != null) name = ad.model().name;
            launchPopup(name == null ? "AirPods" : name, ad, now);
        }
        lidOpen = open;
    }

    /** Family used for the popup gate; falls back to live/snapshot metadata when needed. */
    private CapabilityMatrix.Family popupFamily(String name, Proximity.Ad ad) {
        Models.Model m = ad == null ? null : ad.model();
        String kind = m != null && m.kind != null ? m.kind : "";
        String number = m != null && m.modelNumbers != null && m.modelNumbers.length > 0 ? m.modelNumbers[0] : "";
        // Prefer the name/model carried by the advert/profile: a connected Beats device must
        // stay blocked even before its AACP Information frame has replaced the default name.
        CapabilityMatrix.Family f = CapabilityMatrix.Family.infer(name, kind, number, false, false, false);
        if (connection == Connection.CONNECTED) {
            CapabilityMatrix.Family cur = family();
            boolean curBeatsOrWatch = cur == CapabilityMatrix.Family.BEATS_POWERBEATS_PRO2
                    || cur == CapabilityMatrix.Family.BEATS_OTHER
                    || cur == CapabilityMatrix.Family.WATCH;
            if (curBeatsOrWatch) {
                // Live evidence says Beats/watch: never let a fallback "AirPods" name open the popup.
                f = cur;
            } else if (f == CapabilityMatrix.Family.UNKNOWN && cur != CapabilityMatrix.Family.UNKNOWN) {
                f = cur;
            } else if (f == CapabilityMatrix.Family.AIRPODS_OTHER
                    && cur == CapabilityMatrix.Family.AIRPODS_PRO3) {
                f = cur;
            }
        }
        if (f == CapabilityMatrix.Family.UNKNOWN) {
            f = CapabilityMatrix.Family.infer(prefStr(KEY_NAME, null), modelKindOf(state),
                    state == null ? null : state.modelNumber(), false, false, false);
        }
        if (f == CapabilityMatrix.Family.UNKNOWN) {
            CapabilityMatrix.Family snap = PodWidgets.load(app).family;
            if (snap != CapabilityMatrix.Family.UNKNOWN) f = snap;
        }
        return f;
    }

    private void launchPopup(String name, Proximity.Ad ad, long adAt) {
        if (!popup()) return;
        CapabilityMatrix.Family family = popupFamily(name, ad);
        if (!CapabilityMatrix.popupAllowed(family)) {
            diag("popup suppressed for family=" + family);
            return;
        }
        boolean batteryReadout = CapabilityMatrix.readout(family, CapabilityMatrix.Capability.BATTERY);
        String subtitle = ad.model() != null ? ad.model().name : "";
        Intent i = new Intent(app, PopupActivity.class);
        i.putExtra("name", name);
        i.putExtra("subtitle", subtitle);
        i.putExtra("family", family.name());
        i.putExtra("connected", connection == Connection.CONNECTED);
        // Popup advert time is independent from battery readback time and never feeds batteryAt.
        i.putExtra("adAt", adAt);
        i.putExtra("adSource", ad.precise ? "ENC" : "PLAIN");
        i.putExtra("left", batteryReadout && ad.left != null ? ad.left.level : -1);
        i.putExtra("leftCharging", batteryReadout && ad.left != null && ad.left.charging);
        i.putExtra("right", batteryReadout && ad.right != null ? ad.right.level : -1);
        i.putExtra("rightCharging", batteryReadout && ad.right != null && ad.right.charging);
        i.putExtra("case", batteryReadout && ad.caseLevel != null ? ad.caseLevel.level : -1);
        i.putExtra("caseCharging", batteryReadout && ad.caseLevel != null && ad.caseLevel.charging);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            app.startActivity(i);
        } catch (Throwable e) {
            Log.w(TAG, "popup failed: " + e);
            // Background activity starts can be refused; surface the same numbers as a heads-up notification.
            try {
                String text = "";
                if (batteryReadout) {
                    StringBuilder sb = new StringBuilder();
                    if (ad.left != null) sb.append("左耳 ").append(ad.left.level).append("% ");
                    if (ad.right != null) sb.append("右耳 ").append(ad.right.level).append("% ");
                    if (ad.caseLevel != null) sb.append("充电盒 ").append(ad.caseLevel.level).append('%');
                    text = sb.toString().trim();
                }
                PodNotify.alert(app, name + " 已开盖", text.isEmpty() ? "点击查看" : text);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- debug demo state --------------------------------------------------
    private boolean isDebuggable() {
        try {
            return (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Debug-only flags from adb extras; release builds ignore every setter. */
    public void setDebugSurfaces(boolean on) {
        if (!isDebuggable()) return;
        debugSurfaces = on;
        if (on) updateNotification();
    }

    public void setDebugLowBattery(boolean on) {
        if (!isDebuggable()) return;
        debugLowBattery = on;
    }

    public void setDebugSystemConnected(boolean on) {
        if (!isDebuggable()) return;
        debugSystemConnected = on;
    }

    public void setDebugBatteryUnknown(boolean on) {
        if (!isDebuggable()) return;
        debugBatteryUnknown = on;
    }

    /** Minutes to subtract from the demo battery readback stamp (-1/0 = now). */
    public void setDebugBatteryAgeMin(int minutes) {
        if (!isDebuggable()) return;
        debugBatteryAgeMin = minutes;
    }

    private BatteryStamp seedDemoBattery(BatteryStamp.Source source) {
        if (debugBatteryUnknown) return BatteryStamp.UNKNOWN;
        long now = System.currentTimeMillis();
        int age = Math.max(0, debugBatteryAgeMin);
        long at = now - age * 60_000L;
        return BatteryStamp.readback(BatteryStamp.UNKNOWN, at, source, true);
    }

    /** Debug builds only: inject one Xiaomi readback through applyXiaomiLocked. */
    public void debugInjectXiaomiReadback(final boolean withBattery) {
        if (!isDebuggable() || !xiaomiMode) return;
        final XiaomiProtocol.TargetInfo info = new XiaomiProtocol.TargetInfo();
        info.name = "Redmi Buds 6";
        info.version = "1.1.2.6";
        info.vendor = 0x2717;
        info.product = 0x509F;
        if (withBattery) {
            info.left = new XiaomiProtocol.Battery(75, false);
            info.right = new XiaomiProtocol.Battery(74, false);
            info.caseBattery = new XiaomiProtocol.Battery(60, false);
        }
        xiaomiExec.execute(() -> {
            if (!xiaomiMode || connection != Connection.CONNECTED) return;
            synchronized (xiaomiLock) {
                applyXiaomiLocked(info, null);
                xiaomiSnap = buildXiaomiLocked();
            }
            xiaomiPublish();
        });
    }

    /** Debug builds only: simulate a successful third-party 0x180F battery callback. */
    public void debugInjectThirdPartyBattery(int percent) {
        if (!isDebuggable() || !thirdPartyMode) return;
        if (percent < 0 || percent > 100) return;
        handleThirdPartyBattery(connectGeneration, percent);
    }

    /** Debug builds only: run the active mode's low-battery evaluation once. */
    public void debugEvaluateLowBattery() {
        if (!isDebuggable()) return;
        try {
            if (thirdPartyMode) {
                ThirdPartyState ts = thirdPartySnap;
                checkThirdPartyLowBattery(ts == null ? -1 : ts.battery);
            } else if (xiaomiMode) {
                checkXiaomiLowBattery();
            } else {
                checkLowBattery(state);
            }
        } catch (Throwable t) {
            Log.w(TAG, "debugEvaluateLowBattery: " + t);
        }
    }

    /** Debug builds only: feed a raw AACP frame into a synthetic session to
     * exercise the real deframer / Session / battery-history / widget pipeline. */
    public void debugInjectFrame(byte[] frame) {
        if (frame == null || frame.length == 0) return;
        postSession(() -> {
            boolean fresh = connection != Connection.CONNECTED || session == null || demoMode;
            if (session == null || demoMode) session = new Session();
            if (fresh) {
                streamDecoder.reset();
                hrConn = new HeartRate.Connection();
                hrResetStreamFlags();
            }
            if (hrConn == null) hrConn = new HeartRate.Connection();
            connection = Connection.CONNECTED;
            error = null;
            handlePacket(frame);
        });
    }

    /** Debug builds only: synthetic Redmi Buds 6 state to preview the Xiaomi UI. */
    public void enableXiaomiDemoState() {
        cancelFitTimers();
        demoMode = true;
        resetAppleAtt();
        bleHrClient.stop();
        stopDemoHr();
        thirdPartyClient.close();
        thirdPartyMode = false;
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked("");
        }
        hrEnabled = false;
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        userDisconnected = false;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        error = null;
        address = "DEMO-XIAOMI";
        xiaomiMode = true;
        state = new Session.State();
        cancelPoll();
        cancelXiaomiPoll();
        xiaomiClient.close();
        client.close();
        session = null;
        connection = Connection.CONNECTED;
        synchronized (xiaomiLock) {
            xName = "Redmi Buds 6";
            xVersion = "1.1.2.6";
            xSerial = "DEMO-XM-0001";
            xVendor = 0x2717;
            xProduct = 0x509F;
            xLeft = 88;
            xRight = 86;
            xCase = 54;
            xLeftCharging = false;
            xRightCharging = true;
            xCaseCharging = false;
            xNoise = XiaomiProtocol.NOISE_ANC;
            xNoiseLevel = 1;
            xEqPreset = 0;
            xInEar = 0x0C;
            xAutoAnswer = 1;
            xDualConnection = 1;
            xLowLatency = 0;
            xAdaptiveVolume = 1;
            xAdaptiveNoise = 0;
            xVirtualSurround = 0;
            xTouchRaw = new byte[]{4, 1, 3, 1, 1, 3, 2, 8, 8, 3, 8, 8};
            xRinging = false;
            xAdaptiveSound = 1;
            xPromptSounds = 1;
            xPersonalizedNoise = 0;
            xSmartNoise = 1;
            xAudibilityAdapt = 0;
            xSceneMode = 0;
            xSpatialMode = 0;
            xImmersion = 0;
            xCallAnswer = 10;
            xPromptVolume = 60;
            xPromptVolumeMin = 0;
            xPromptVolumeMax = 100;
            xFitSupport = 1;
            xFitLeft = xFitRight = -1;
            xFitRunning = false;
            xCycleLeft = 7;
            xCycleRight = 7;
            xSpatialRaw = 0x01;
            xPersonalSpatialReady = 1;
            xPersonalSpatialOn = 0;
            xSwimLength = 1;
            xAssistantWake = 1;
            xDialogueDuration = 1;
            xCaseVolumes[0] = xCaseVolumes[1] = xCaseVolumes[2] = 2;
            xCaseSteps[0] = xCaseSteps[1] = xCaseSteps[2] = 5;
            xCustomEq = new XiaomiProtocol.CustomEq(10, 10, 0, 1, "自定义",
                    new byte[]{0x64, 0x00, (byte) 0xF4, 0x01, (byte) 0xE8, 0x03, (byte) 0xA0, 0x0F, 0x40, 0x1F},
                    new int[]{100, 500, 1000, 4000, 8000}, new int[]{0, 2, 1, 3, 0});
            xError = null;
            xUpdatedAt = System.currentTimeMillis();
            xBattery = seedDemoBattery(BatteryStamp.Source.XIAOMI_READBACK);
            xiaomiSnap = buildXiaomiLocked();
        }
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    /** Debug builds only: Powerbeats Pro 2 state to preview the BLE heart-rate path. */
    public void enablePowerbeatsDemoState() {
        cancelFitTimers();
        demoMode = true;
        xiaomiMode = false;
        thirdPartyClient.close();
        thirdPartyMode = false;
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked("");
        }
        resetAppleAtt();
        cancelPoll();
        cancelXiaomiPoll();
        bleHrClient.stop();
        xiaomiClient.close();
        client.close();
        session = null;
        stopDemoHr();
        hrEnabled = false;
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        userDisconnected = false;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        error = null;
        address = "DEMO-POWERBEATS";
        Session.State st = new Session.State();
        st.batteryLeft = new Messages.BatteryEntry(1, 1, 90, 0, 0);
        st.batteryRight = new Messages.BatteryEntry(2, 1, 87, 0, 0);
        st.batteryCase = new Messages.BatteryEntry(3, 1, 60, 0, 0);
        BatteryStamp pbSeed = seedDemoBattery(BatteryStamp.Source.AACP);
        st.batteryAt = pbSeed.at;
        st.batterySource = pbSeed.source;
        st.hasEar = true;
        st.earPrimary = 0;
        st.earSecondary = 0;
        st.infoFields = new ArrayList<>(Arrays.asList(
                "Powerbeats Pro 2", "A3157", "Beats", "DEMO-PB-0001", "1.0.0", "", "1.0", "",
                "DEMO-PBL-0001", "DEMO-PBR-0001", "1"));
        state = st;
        demoHistory = buildDemoHistory();
        connection = Connection.CONNECTED;
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    private void resetDemoRuntimeForPreview() {
        cancelFitTimers();
        demoMode = true;
        xiaomiMode = false;
        thirdPartyClient.close();
        thirdPartyMode = false;
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked("");
        }
        resetAppleAtt();
        cancelPoll();
        cancelXiaomiPoll();
        bleHrClient.stop();
        xiaomiClient.close();
        client.close();
        session = null;
        stopDemoHr();
        hrEnabled = false;
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        userDisconnected = false;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        error = null;
    }

    private static Session.State demoAppleState(String name, String modelNumber, String vendor,
                                                String serialPrefix, int left, int right, int caseLevel,
                                                BatteryStamp stamp, boolean hasEar) {
        Session.State st = new Session.State();
        st.batteryLeft = new Messages.BatteryEntry(1, 1, left, 0, 0);
        st.batteryRight = new Messages.BatteryEntry(2, 1, right, 0, 0);
        st.batteryCase = new Messages.BatteryEntry(3, 1, caseLevel, 0, 0);
        st.batteryAt = stamp.at;
        st.batterySource = stamp.source;
        st.hasEar = hasEar;
        if (hasEar) {
            st.earPrimary = 0;
            st.earSecondary = 0;
        }
        st.infoFields = new ArrayList<>(Arrays.asList(
                name, modelNumber, vendor, serialPrefix + "-0001", "1.0.0", "", "1.0", "",
                serialPrefix + "-L", serialPrefix + "-R", "1"));
        return st;
    }

    /**
     * Debug builds only: Beats (other than Powerbeats Pro 2) preview. The state carries
     * seeded battery values and a real AACP stamp so the matrix readout gate can be
     * observed suppressing numbers, actions and popups.
     */
    public void enableBeatsDemoState() {
        if (!isDebuggable()) return;
        resetDemoRuntimeForPreview();
        address = "DEMO-BEATS";
        state = demoAppleState("Beats Studio Buds +", "A3031", "Beats", "DEMO-BEATS",
                80, 75, 50, seedDemoBattery(BatteryStamp.Source.AACP), false);
        demoHistory = buildDemoHistory();
        connection = Connection.CONNECTED;
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    /**
     * Debug builds only: AirPods 4 preview (Model A3053, kind airpods4): no ANC, no heart
     * rate, seeded battery values + stamp.
     */
    public void enableAirpods4DemoState() {
        if (!isDebuggable()) return;
        resetDemoRuntimeForPreview();
        address = "DEMO-AIRPODS4";
        state = demoAppleState("AirPods 4", "A3053", "Apple Inc.", "DEMO-A4",
                80, 75, 50, seedDemoBattery(BatteryStamp.Source.AACP), true);
        demoHistory = buildDemoHistory();
        connection = Connection.CONNECTED;
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    /** Debug builds only: synthetic OPPO Enco state to preview the third-party UI. */
    public void enableThirdPartyDemoState() {
        cancelFitTimers();
        demoMode = true;
        xiaomiMode = false;
        resetAppleAtt();
        cancelPoll();
        cancelXiaomiPoll();
        bleHrClient.stop();
        xiaomiClient.close();
        thirdPartyClient.close();
        client.close();
        session = null;
        stopDemoHr();
        hrEnabled = false;
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        userDisconnected = false;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        error = null;
        address = "DEMO-OPPO";
        thirdPartyMode = true;
        thirdPartyBrand = Brands.key(Brands.Brand.OPPO);
        state = new Session.State();
        connection = Connection.CONNECTED;
        synchronized (thirdPartyLock) {
            tpName = "OPPO Enco X3";
            tpAddress = "DEMO-OPPO";
            tpManufacturer = "OPPO";
            tpModel = "ETEE1";
            tpFirmware = "1.0.0.120";
            tpSerial = "DEMO-OPPO-0001";
            tpSoftware = "1.0.0";
            tpSystemId = "4C:B1:6C:2D:3E:4F";
            tpPnpId = "000D00000001";
            tpError = "";
            tpBattery = 76;
            tpGattConnected = true;
            tpUpdatedAt = System.currentTimeMillis();
            tpBatteryStamp = seedDemoBattery(BatteryStamp.Source.BLE_STD);
            thirdPartySnap = buildThirdPartyLocked();
        }
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    /**
     * Debug builds only: populates a realistic connected state so every
     * connected-only page can be inspected on an emulator without AirPods.
     * Any real connect/disconnect exits demo mode.
     */
    public void enableDemoState() {
        cancelFitTimers();
        demoMode = true;
        xiaomiMode = false;
        thirdPartyClient.close();
        thirdPartyMode = false;
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked("");
        }
        cancelXiaomiPoll();
        bleHrClient.stop();
        xiaomiClient.close();
        stopDemoHr();
        hrEnabled = false;
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        userDisconnected = false;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        error = null;
        address = "A4:83:E7:1A:2B:3C";
        state = buildDemoState();
        BatteryStamp demoSeed = seedDemoBattery(BatteryStamp.Source.AACP);
        state.batteryAt = demoSeed.at;
        state.batterySource = demoSeed.source;
        setupDemoAppleAtt();
        demoHistory = buildDemoHistory();
        connection = Connection.CONNECTED;
        persistWidgetSnapshot();
        updateNotification();
        notifyChanged();
    }

    private void clearDemo() {
        cancelFitTimers();
        stopThirdPartyPoll();
        demoMode = false;
        resetAppleAtt();
        bleHrClient.stop();
        cancelXiaomiPoll();
        xiaomiClient.close();
        thirdPartyClient.close();
        xiaomiMode = BRAND_XIAOMI.equals(prefStr(KEY_BRAND, ""));
        Brands.Brand savedBrand = Brands.fromKey(prefStr(KEY_BRAND, ""));
        boolean tpSaved = Brands.isThirdParty(savedBrand);
        synchronized (thirdPartyLock) {
            resetThirdPartyLocked(tpSaved ? Brands.key(savedBrand) : "");
            if (tpSaved) {
                tpName = prefStr(KEY_NAME, "");
                tpAddress = prefStr(KEY_ADDRESS, "");
                thirdPartySnap = buildThirdPartyLocked();
            }
        }
        thirdPartyMode = tpSaved;
        synchronized (xiaomiLock) {
            xName = prefStr(KEY_NAME, "小米耳机");
            xVersion = null;
            xSerial = null;
            xVendor = -1;
            xProduct = -1;
            xLeft = xRight = xCase = -1;
            xLeftCharging = xRightCharging = xCaseCharging = false;
            xNoise = -1;
            xNoiseLevel = -1;
            xEqPreset = -1;
            xInEar = -1;
            xAutoAnswer = xDualConnection = xLowLatency = xAdaptiveVolume = -1;
            xAdaptiveNoise = xVirtualSurround = -1;
            xTouchRaw = null;
            xRinging = false;
            xError = null;
            xBattery = BatteryStamp.UNKNOWN;
            resetXiaomiExtrasLocked();
            xUpdatedAt = 0;
            xiaomiSnap = buildXiaomiLocked();
        }
        stopDemoHr();
        hrEnabled = prefBool(KEY_HEART_RATE, false);
        synchronized (hrLock) {
            hrClearDataLocked();
            hrStatus = hrEnabled ? HrStatus.WAITING_FOR_DEVICE : HrStatus.OFF;
            hrCached = buildHrSnapshotLocked();
        }
        demoHistory = null;
        finding = false;
        scanRssi = 0;
        scanRssiAt = 0;
        main.removeCallbacks(demoScanTick);
        connectGeneration++;
        connection = Connection.DISCONNECTED;
        error = null;
        address = null;
        state = new Session.State();
        updateScan();
        PodNotify.clear(app);
        persistWidgetSnapshot();
        notifyChanged();
    }

    private static void putControl(Session.State st, int id, int... value) {
        Controls.Command cmd = new Controls.Command(id, value);
        st.controls.put(cmd.id, cmd.raw.clone());
    }

    private static Session.State buildDemoState() {
        Session.State st = new Session.State();
        st.batteryLeft = new Messages.BatteryEntry(1, 1, 92, 0, 0);
        st.batteryRight = new Messages.BatteryEntry(2, 1, 88, 0, 0);
        st.batteryCase = new Messages.BatteryEntry(3, 1, 45, 1, 0);
        st.hasEar = true;
        st.earPrimary = 0;
        st.earSecondary = 0;

        putControl(st, Controls.LISTENING_MODE, Controls.ListeningMode.ADAPTIVE.value);
        putControl(st, Controls.LISTENING_MODE_CONFIGS, Controls.LISTENING_MODE_ALL);
        putControl(st, Controls.AUTO_ANC_STRENGTH, 65);
        putControl(st, Controls.ALLOW_OFF_OPTION, 2);

        putControl(st, Controls.CONVERSATION_DETECT_CONFIG, 1);
        putControl(st, Controls.EAR_DETECTION, 1);
        putControl(st, Controls.ADAPTIVE_VOLUME_CONFIG, 1);
        putControl(st, Controls.ONE_BUD_ANC_MODE, 2);
        putControl(st, Controls.VOLUME_SWIPE_MODE, 1);
        putControl(st, Controls.SLEEP_DETECTION_CONFIG, 2);
        putControl(st, Controls.IN_CASE_TONE_CONFIG, 1);
        putControl(st, Controls.HEARING_ASSIST_CONFIG, 2);
        putControl(st, Controls.HPS_GAIN_SWIPE, 2);
        putControl(st, Controls.PPE_TOGGLE_CONFIG, 1);
        putControl(st, Controls.HRM_STATE, 2);
        putControl(st, Controls.SIRI_MULTITONE_CONFIG, 1);
        putControl(st, Controls.DYNAMIC_END_OF_CHARGE, 1);
        putControl(st, Controls.VOICE_TRIGGER, 2);
        putControl(st, Controls.PPE_CAP_LEVEL_CONFIG, 80);

        putControl(st, Controls.SINGLE_CLICK_MODE, Controls.BUTTON_CHOICES[0].value);
        putControl(st, Controls.DOUBLE_CLICK_MODE, Controls.BUTTON_CHOICES[1].value);
        putControl(st, Controls.CLICK_HOLD_MODE, Controls.PressHold.ASSISTANT.value, Controls.PressHold.NOISE_CONTROL.value);
        putControl(st, Controls.AUTOMATIC_CONNECTION, 1);
        putControl(st, Controls.ALLOW_AUTO_CONNECT, 1);
        putControl(st, Controls.AUTO_ANSWER_MODE, 2);
        putControl(st, Controls.SOFTWARE_MUTE_CONFIG, 2);

        putControl(st, Controls.MIC_MODE, Controls.MicMode.AUTOMATIC.value);
        putControl(st, Controls.VOLUME_SWIPE_INTERVAL, Controls.SwipeSpeed.DEFAULT.value);
        putControl(st, Controls.DOUBLE_CLICK_INTERVAL, Controls.PressSpeed.DEFAULT.value);
        putControl(st, Controls.CLICK_HOLD_INTERVAL, Controls.PressSpeed.DEFAULT.value);
        putControl(st, Controls.CHIME_VOLUME, 60);
        putControl(st, Controls.IN_CASE_TONE_VOLUME, 50);
        putControl(st, Controls.HEARING_AID, 1, 2);
        putControl(st, Controls.OWNS_CONNECTION, 1);

        st.hasPme = true;
        st.pmePhone = false;
        st.pmeMedia = true;
        // Demo mirrors AirPods Pro 3, which does not report 0x63 custom-EQ state,
        // so the Settings EQ card stays hidden unless a device actually advertises it.
        st.hasEq = false;
        st.infoFields = new ArrayList<>(Arrays.asList(
                "AirPods Pro", "A3063", "Apple Inc.", "DEMO-A1B2C3D4", "1.2.3", "", "1.0", "",
                "DEMO-L-0001", "DEMO-R-0001", "1"));
        st.capabilities.add(new Messages.Capability(1, 1));
        st.capabilities.add(new Messages.Capability(2, 1));
        st.capabilities.add(new Messages.Capability(3, Controls.LISTENING_MODE_ALL));
        st.connectedDevices.add(new Messages.ConnectedDevice(new byte[]{(byte) 0xA4, (byte) 0x83, (byte) 0xE7, 0x11, 0x22, 0x33}, 0, 0));
        st.audioSourceMac = new byte[]{(byte) 0xA4, (byte) 0x83, (byte) 0xE7, 0x11, 0x22, 0x33};
        st.audioSourceStatus = 2;
        return st;
    }

    private static List<BatterySample> buildDemoHistory() {
        long now = System.currentTimeMillis();
        int n = 14;
        int[] left = {98, 97, 97, 96, 96, 95, 95, 94, 94, 93, 93, 92, 92, 92};
        int[] right = {95, 95, 94, 93, 93, 92, 91, 91, 90, 90, 89, 89, 88, 88};
        List<BatterySample> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long t = now - (long) (n - 1 - i) * 25L * 60 * 1000;
            out.add(new BatterySample(t, null, left[i], right[i], -1, 45, t));
        }
        return Collections.unmodifiableList(out);
    }

    // ---- call state & head gestures ---------------------------------------
    private final class CallStateCallback extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int state) {
            final int mapped = state == TelephonyManager.CALL_STATE_RINGING ? 1
                    : state == TelephonyManager.CALL_STATE_OFFHOOK ? 2 : 0;
            main.post(() -> {
                try {
                    handleCallState(mapped);
                } catch (Throwable t) {
                    Log.e(TAG, "handleCallState failed", t);
                }
            });
        }
    }

    private void registerCallListener() {
        if (telephonyCallback != null) return;
        try {
            if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
            TelephonyManager tm = (TelephonyManager) app.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return;
            TelephonyCallback cb = new CallStateCallback();
            tm.registerTelephonyCallback(app.getMainExecutor(), cb);
            telephonyCallback = cb;
        } catch (Throwable e) {
            Log.w(TAG, "call listener: " + e);
            telephonyCallback = null;
        }
    }

    /** Removes the listener (used when the runtime is torn down in tests/exit). */
    private void unregisterCallListener() {
        TelephonyCallback cb = telephonyCallback;
        telephonyCallback = null;
        if (cb == null) return;
        try {
            TelephonyManager tm = (TelephonyManager) app.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) tm.unregisterTelephonyCallback(cb);
        } catch (Throwable ignored) {
        }
    }

    /** Called by the Activity after permissions are granted or on resume. */
    public void onPermissionsChanged() {
        registerCallListener();
        updateScan();
        notifyChanged();
    }

    private void handleCallState(int st) {
        callState = st;
        if (st == 1) {
            // Head gestures and heart-rate streaming share the RTBuddy sensor path; heart rate wins.
            if (headGesturesEffective() && connection == Connection.CONNECTED && !hrEnabled) startGestureSession();
        } else if (gestureActive) {
            gestureActive = false;
            gestureStatus = "";
            removeGestureTimeout();
            postSession(() -> doRequest(Session.REQ_HEAD_TRACKING_STOP));
        }
        notifyChanged();
    }

    private void startGestureSession() {
        if (gestureActive || connection != Connection.CONNECTED) return;
        gestureActive = true;
        gestureStatus = "检测中：点头接听 / 摇头挂断";
        gestureDetector.reset();
        postSession(() -> doRequest(Session.REQ_HEAD_TRACKING_START));
        removeGestureTimeout();
        gestureTimeout = () -> {
            try {
                gestureTimeout = null;
                if (!gestureActive) return;
                gestureActive = false;
                gestureStatus = "未检测到手势";
                postSession(() -> doRequest(Session.REQ_HEAD_TRACKING_STOP));
                notifyChanged();
                main.postDelayed(() -> {
                    try {
                        if (!gestureActive) {
                            gestureStatus = "";
                            notifyChanged();
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "gesture timeout failed", t);
                    }
                }, 2500);
            } catch (Throwable t) {
                Log.e(TAG, "gesture timeout failed", t);
            }
        };
        main.postDelayed(gestureTimeout, 12000);
        notifyChanged();
    }

    private void removeGestureTimeout() {
        if (gestureTimeout != null) {
            main.removeCallbacks(gestureTimeout);
            gestureTimeout = null;
        }
    }

    private void finishGesture(boolean accept) {
        gestureActive = false;
        removeGestureTimeout();
        postSession(() -> doRequest(Session.REQ_HEAD_TRACKING_STOP));
        boolean ok = callAction(accept ? "answer" : "decline");
        gestureStatus = accept
                ? (ok ? "已通过点头接听来电" : "点头手势已识别（缺少通话权限）")
                : (ok ? "已通过摇头挂断来电" : "摇头手势已识别（缺少通话权限）");
        final String status = gestureStatus;
        main.post(() -> {
            try {
                Toast.makeText(app, status, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        });
        notifyChanged();
        main.postDelayed(() -> {
            try {
                if (!gestureActive) {
                    gestureStatus = "";
                    notifyChanged();
                }
            } catch (Throwable t) {
                Log.e(TAG, "gesture status reset failed", t);
            }
        }, 3000);
    }

    private boolean callAction(String action) {
        try {
            if (app.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false;
            TelecomManager tm = (TelecomManager) app.getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) return false;
            if ("answer".equals(action)) {
                tm.acceptRingingCall();
                return true;
            }
            if ("decline".equals(action) && Build.VERSION.SDK_INT >= 28) return tm.endCall();
        } catch (Throwable e) {
            Log.w(TAG, "callAction: " + e);
        }
        return false;
    }
}
