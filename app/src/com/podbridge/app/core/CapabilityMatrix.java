package com.podbridge.app.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Single source of truth for "what can TingLan do with this device".
 *
 * <p>PH-0 pure-Java core: 6 statuses x 8 device families x 17 capabilities (including the
 * connection channel). Every surface (home summary, device page sections, system tiles,
 * settings visibility, snapshot gates) must consult this matrix instead of re-deriving
 * support rules elsewhere. No Android dependencies.</p>
 *
 * <p>Product rules (决议 A): unsupported/unknown capabilities never render a writable
 * control or data readout; conditional / simulator capabilities only appear when the
 * runtime condition holds and the UI visibly labels them. Firmware is no longer a
 * read-only cell: Xiaomi exposes a user-confirmed MD5-gated RCSP OTA flow (experimental),
 * while AirPods/third-party keep firmware metadata pending official-app upgrades.</p>
 *
 * <p>Product rule (决议 B): popup defaults stay enabled for every ROM until verified
 * real-device evidence exists; {@link #DEVICE_VERIFIED} is the intentionally empty
 * override list and {@link #autoDisablePopup(String)} never disables anything.</p>
 */
public final class CapabilityMatrix {
    private CapabilityMatrix() {
    }

    /** Evidence level of a capability for a device family. */
    public enum Status {
        VERIFIED("真机验证"),
        SIMULATOR("模拟器验证"),
        PENDING("待验证"),
        UNKNOWN("未知"),
        UNSUPPORTED("不支持"),
        READ_ONLY("只读");

        public final String label;

        Status(String label) {
            this.label = label;
        }
    }

    /** Device families that share capability expectations. */
    public enum Family {
        AIRPODS_PRO3("AirPods Pro 3"),
        AIRPODS_OTHER("其他 AirPods"),
        BEATS_POWERBEATS_PRO2("Beats Powerbeats Pro 2"),
        BEATS_OTHER("其他 Beats"),
        XIAOMI("小米 / Redmi / POCO"),
        THIRD_PARTY("第三方耳机"),
        WATCH("手表 / 手环（预留）"),
        UNKNOWN("未识别设备");

        public final String label;

        Family(String label) {
            this.label = label;
        }

        /** See {@link CapabilityMatrix#infer(String, String, String, boolean, boolean, boolean)}. */
        public static Family infer(String name, String modelKind, String modelNumber,
                                   boolean xiaomiMode, boolean thirdPartyMode, boolean watchLike) {
            return CapabilityMatrix.infer(name, modelKind, modelNumber, xiaomiMode, thirdPartyMode, watchLike);
        }
    }

    /** The 17 capabilities tracked for every family (including the connection channel). */
    public enum Capability {
        CONNECTION("连接通道"),
        BATTERY("电量"),
        NOISE("降噪/通透"),
        MEDIA("媒体"),
        FIND("查找"),
        POPUP("开盖弹窗"),
        HEART_RATE("心率"),
        HEARING_TEST("听力筛查"),
        ATT("ATT"),
        HEARING_PROTECTION("听力保护"),
        CONVERSATION("对话感知"),
        EQ("EQ/空间音频"),
        TOUCH("触控（小米 RCSP）"),
        FIT("贴合度"),
        RING("响铃"),
        FIRMWARE("固件"),
        RENAME_INFO("重命名/设备信息");

        public final String label;

        Capability(String label) {
            this.label = label;
        }
    }

    /** Runtime preconditions for a capability cell. */
    public enum Requirement {
        NONE("无额外条件"),
        NEEDS_ANC("仅带 ANC 的型号"),
        NEEDS_ATT_DID("需系统 Apple DID 支持"),
        NEEDS_RT_BUDDY_HR("需运行时发现 Pro 3 RTBuddy 心率服务"),
        PB2_BLE_HR_0x180D("仅 Powerbeats Pro 2 标准 BLE 0x180D 心率"),
        XIAOMI_OTA("小米 RCSP OTA：MD5 校验后可更新（实验性）"),
        OFFICIAL_UPGRADE("官方 App / 系统升级（应用内不刷写）"),
        SPECIFIC_MODEL("仅特定型号"),
        DEVICE_PROFILE_WATCH("手表 / 手环设备中枢预留");

        public final String label;

        Requirement(String label) {
            this.label = label;
        }
    }

    /** One matrix cell: status + runtime requirement + human-readable note. */
    public static final class Cell {
        public final Status status;
        public final Requirement requirement;
        public final String note;

        public Cell(Status status, Requirement requirement, String note) {
            this.status = status == null ? Status.UNKNOWN : status;
            this.requirement = requirement == null ? Requirement.NONE : requirement;
            this.note = note == null ? "" : note;
        }
    }

    private static final Map<Family, Map<Capability, Cell>> MATRIX = new EnumMap<>(Family.class);
    private static final Map<Family, List<String>> SECTIONS = new EnumMap<>(Family.class);
    private static final Map<String, ExtraGroup> EXTRA_GROUPS;

    /**
     * Families or device keys with verified popup-sharing evidence. Intentionally empty
     * (决议 B): until a real-device entry is added we never auto-disable the popup by ROM
     * family, because {@code isHyperOs} cannot reliably distinguish HyperOS versions and
     * would wrongly disable the only verified HyperOS 4 + AirPods Pro 3 setup.
     */
    public static final List<String> DEVICE_VERIFIED = Collections.emptyList();

    public static final String SECTION_COMMON = "common";

    /** Xiaomi extra group ids; exception groups have no owning cell among the 17 capabilities. */
    public static final String XIAOMI_GROUP_NOISE = "noise";
    public static final String XIAOMI_GROUP_ASSISTANT = "voiceAssistant";
    public static final String XIAOMI_GROUP_PROMPT = "prompt";
    public static final String XIAOMI_GROUP_SPORT = "sport";
    public static final String XIAOMI_GROUP_COMMON = "commonSwitches";

    private static Cell c(Status status, Requirement requirement, String note) {
        return new Cell(status, requirement, note);
    }

    private static void row(Family family, Cell... cells) {
        Capability[] caps = Capability.values();
        if (cells.length != caps.length) {
            throw new IllegalStateException("matrix row " + family + " has " + cells.length
                    + " cells, expected " + caps.length);
        }
        EnumMap<Capability, Cell> map = new EnumMap<>(Capability.class);
        for (int i = 0; i < caps.length; i++) {
            if (cells[i] == null) throw new IllegalStateException("missing cell " + family + "/" + caps[i]);
            map.put(caps[i], cells[i]);
        }
        MATRIX.put(family, map);
    }

    static {
        row(Family.AIRPODS_PRO3,
                c(Status.VERIFIED, Requirement.NONE,
                        "AACP 经典 L2CAP 真机验证：0.2.5 HyperOS 4 / Android 17 + AirPods Pro 3（README.md:883）"),
                c(Status.PENDING, Requirement.NONE, "AACP 三电量待真机复验"),
                c(Status.PENDING, Requirement.NONE, "AACP 降噪/通透模式待真机复验"),
                c(Status.SIMULATOR, Requirement.NONE, "媒体控制仅在模拟器验证（播放/暂停/切歌）"),
                c(Status.PENDING, Requirement.NONE, "查找播放声音待验证"),
                c(Status.PENDING, Requirement.NONE, "开盖 BLE 广播弹窗待验证"),
                c(Status.PENDING, Requirement.NEEDS_RT_BUDDY_HR, "RTBuddy 心率服务，需运行时发现服务且开启心率后显示"),
                c(Status.SIMULATOR, Requirement.NONE, "听力筛查为模拟器演示，不构成医疗结论"),
                c(Status.PENDING, Requirement.NEEDS_ATT_DID, "ATT 高级音频（PSM 31）需系统 Apple DID 支持"),
                c(Status.PENDING, Requirement.NONE, "听力保护（音量降低）待验证"),
                c(Status.PENDING, Requirement.NONE, "对话感知待验证"),
                c(Status.PENDING, Requirement.NONE, "EQ 与空间音频待验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 专属；AirPods 请使用 iPhone 系统设置"),
                c(Status.UNSUPPORTED, Requirement.NONE, "AirPods Pro 3 无贴合度测试接口；请使用 iPhone 系统设置"),
                c(Status.UNSUPPORTED, Requirement.NONE, "AirPods 无响铃接口；请使用系统「查找」播放声音"),
                c(Status.PENDING, Requirement.OFFICIAL_UPGRADE, "版本对照与 Apple 官方升级指引；Android 无公开刷写通道，需 iPhone/系统完成升级"),
                c(Status.PENDING, Requirement.NONE, "设备信息与重命名待验证"));

        row(Family.AIRPODS_OTHER,
                c(Status.PENDING, Requirement.NONE, "AACP 经典 L2CAP 待真机验证"),
                c(Status.PENDING, Requirement.NONE, "AACP 三电量待真机验证"),
                c(Status.PENDING, Requirement.NEEDS_ANC, "仅带 ANC 的 AirPods 型号（如 AirPods 4 ANC / Pro）支持降噪/通透"),
                c(Status.SIMULATOR, Requirement.NONE, "媒体控制仅在模拟器验证（播放/暂停/切歌）"),
                c(Status.PENDING, Requirement.NONE, "查找播放声音待验证"),
                c(Status.PENDING, Requirement.NONE, "开盖 BLE 广播弹窗待验证"),
                c(Status.UNKNOWN, Requirement.SPECIFIC_MODEL, "仅特定 AirPods 型号具备心率，当前仅 AirPods Pro 3 列入"),
                c(Status.UNKNOWN, Requirement.SPECIFIC_MODEL, "仅特定 AirPods 型号支持听力筛查"),
                c(Status.UNKNOWN, Requirement.SPECIFIC_MODEL, "仅特定 AirPods 型号支持 ATT，且需系统 Apple DID"),
                c(Status.UNKNOWN, Requirement.SPECIFIC_MODEL, "仅特定 AirPods 型号支持听力保护"),
                c(Status.UNKNOWN, Requirement.SPECIFIC_MODEL, "仅特定 AirPods 型号支持对话感知"),
                c(Status.PENDING, Requirement.NONE, "EQ 与空间音频待验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 专属；AirPods 请使用 iPhone 系统设置"),
                c(Status.UNSUPPORTED, Requirement.NONE, "AirPods 无贴合度测试接口；请使用 iPhone 系统设置"),
                c(Status.UNSUPPORTED, Requirement.NONE, "AirPods 无响铃接口；请使用系统「查找」播放声音"),
                c(Status.PENDING, Requirement.OFFICIAL_UPGRADE, "版本对照与 Apple 官方升级指引；Android 无公开刷写通道，需 iPhone/系统完成升级"),
                c(Status.PENDING, Requirement.NONE, "设备信息与重命名待验证"));

        row(Family.BEATS_POWERBEATS_PRO2,
                c(Status.UNKNOWN, Requirement.NONE, "Beats 不走 AACP 连接通道，尚未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 电量未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "ANC 视型号而定，尚未验证；请使用 Beats App"),
                c(Status.SIMULATOR, Requirement.NONE, "媒体控制仅在模拟器验证（播放/暂停/切歌）"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 查找未验证；请使用系统「查找」"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 开盖弹窗未验证"),
                c(Status.PENDING, Requirement.PB2_BLE_HR_0x180D,
                        "仅 Powerbeats Pro 2 标准 BLE 0x180D 心率，待真机验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 听力筛查未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats ATT 未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 听力保护未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 对话感知未验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "听澜不支持 Beats EQ/空间音频；请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 专属；Beats 请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "Beats 无贴合度测试接口；请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "Beats 无响铃接口；请使用系统「查找」"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 固件未验证，不做刷写；请使用 Beats App"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 重命名/设备信息未验证；请使用 Beats App"));

        row(Family.BEATS_OTHER,
                c(Status.UNKNOWN, Requirement.NONE, "Beats 不走 AACP 连接通道，尚未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 电量未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "ANC 视型号而定，尚未验证；请使用 Beats App"),
                c(Status.SIMULATOR, Requirement.NONE, "媒体控制仅在模拟器验证（播放/暂停/切歌）"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 查找未验证；请使用系统「查找」"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 开盖弹窗未验证"),
                c(Status.UNKNOWN, Requirement.PB2_BLE_HR_0x180D,
                        "仅 Powerbeats Pro 2 具备标准 BLE 0x180D 心率，其他 Beats 不适用"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 听力筛查未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats ATT 未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 听力保护未验证"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 对话感知未验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "听澜不支持 Beats EQ/空间音频；请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 专属；Beats 请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "Beats 无贴合度测试接口；请使用 Beats App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "Beats 无响铃接口；请使用系统「查找」"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 固件未验证，不做刷写；请使用 Beats App"),
                c(Status.UNKNOWN, Requirement.NONE, "Beats 重命名/设备信息未验证；请使用 Beats App"));

        row(Family.XIAOMI,
                c(Status.PENDING, Requirement.NONE, "RCSP RFCOMM + BLE GATT AF00 回退连接，待真机验证"),
                c(Status.PENDING, Requirement.NONE, "三电量读回待真机验证"),
                c(Status.PENDING, Requirement.NONE, "降噪三档与等级待真机验证"),
                c(Status.SIMULATOR, Requirement.NONE, "媒体控制仅在模拟器验证（播放/暂停/切歌）"),
                c(Status.PENDING, Requirement.NONE, "查找响铃待真机验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无开盖弹窗广播；请使用小米耳机官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无心率支持；请使用小米耳机官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无听力筛查支持；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无 ATT 支持；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无听力保护支持；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "小米 RCSP 无对话感知支持；请使用厂商官方 App"),
                c(Status.PENDING, Requirement.NONE, "EQ 预设与空间音频待真机验证"),
                c(Status.PENDING, Requirement.NONE, "小米 RCSP 触控自定义待真机验证"),
                c(Status.PENDING, Requirement.NONE, "耳塞贴合度测试待真机验证"),
                c(Status.PENDING, Requirement.NONE, "响铃复用查找（config 9）待真机验证"),
                c(Status.PENDING, Requirement.XIAOMI_OTA, "RCSP OTA：目录或本机固件经 MD5 校验后可更新（实验性，需真机验证）"),
                c(Status.PENDING, Requirement.NONE, "重命名/设备信息待真机验证"));

        row(Family.THIRD_PARTY,
                c(Status.PENDING, Requirement.NONE, "标准 BLE GATT / 系统音频连接，待真机验证"),
                c(Status.PENDING, Requirement.NONE, "标准 BLE 0x180F 电量待真机验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径不支持降噪控制；请使用厂商官方 App"),
                c(Status.PENDING, Requirement.NONE, "媒体控制待真机验证"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无查找响铃；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "第三方耳机无开盖弹窗；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无心率支持；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无听力筛查；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无 ATT；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无听力保护；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无对话感知；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无 EQ/空间音频；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无触控自定义；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无贴合度测试；请使用厂商官方 App"),
                c(Status.UNSUPPORTED, Requirement.NONE, "通用 GATT 路径无响铃；请使用厂商官方 App"),
                c(Status.PENDING, Requirement.OFFICIAL_UPGRADE, "版本对照与厂商官方 App 升级指引；未提供公开固件刷写通道"),
                c(Status.PENDING, Requirement.NONE, "设备信息（DIS）与重命名待真机验证"));

        Cell[] watch = new Cell[Capability.values().length];
        for (int i = 0; i < watch.length; i++) {
            watch[i] = c(Status.UNSUPPORTED, Requirement.DEVICE_PROFILE_WATCH,
                    "手表/手环为设备中枢预留，当前耳机模块不支持；请使用厂商官方 App");
        }
        row(Family.WATCH, watch);

        Cell[] unknown = new Cell[Capability.values().length];
        for (int i = 0; i < unknown.length; i++) {
            unknown[i] = c(Status.UNKNOWN, Requirement.NONE,
                    "未识别设备：不显示控件与读数，不猜测能力；请使用厂商官方 App");
        }
        row(Family.UNKNOWN, unknown);

        SECTIONS.put(Family.AIRPODS_PRO3, Collections.unmodifiableList(Arrays.asList("common", "health", "info")));
        SECTIONS.put(Family.AIRPODS_OTHER, Collections.unmodifiableList(Arrays.asList("common", "info")));
        SECTIONS.put(Family.XIAOMI, Collections.unmodifiableList(Arrays.asList("common", "audio", "advanced", "info")));
        SECTIONS.put(Family.THIRD_PARTY, Collections.unmodifiableList(Arrays.asList("common", "info")));
        SECTIONS.put(Family.BEATS_POWERBEATS_PRO2, Collections.unmodifiableList(Arrays.asList("common", "health")));
        SECTIONS.put(Family.BEATS_OTHER, Collections.unmodifiableList(Arrays.asList("common")));
        SECTIONS.put(Family.WATCH, Collections.unmodifiableList(Arrays.asList("common")));
        SECTIONS.put(Family.UNKNOWN, Collections.unmodifiableList(Arrays.asList("common")));

        LinkedHashMap<String, ExtraGroup> extras = new LinkedHashMap<>();
        // Xiaomi RCSP cards that live outside the 17 matrix capabilities.
        extras.put("cycleNoise", new ExtraGroup("cycleNoise", Capability.NOISE, XIAOMI_GROUP_NOISE,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.cycleLeft / xs.adv.cycleRight",
                "长按降噪循环；运行时配置非 -1 才显示"));
        extras.put("personalizedNoise", new ExtraGroup("personalizedNoise", Capability.NOISE, XIAOMI_GROUP_NOISE,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.personalizedNoise",
                "个性化降噪；运行时字段非 -1 才显示"));
        extras.put("audibilityAdapt", new ExtraGroup("audibilityAdapt", Capability.NOISE, XIAOMI_GROUP_NOISE,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.audibilityAdapt",
                "可听度自适应；运行时字段非 -1 才显示"));
        extras.put("smartNoise", new ExtraGroup("smartNoise", Capability.NOISE, XIAOMI_GROUP_NOISE,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.smartNoise",
                "智能降噪；运行时字段非 -1 才显示"));
        extras.put("adaptiveNoise", new ExtraGroup("adaptiveNoise", Capability.NOISE, XIAOMI_GROUP_NOISE,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adaptiveNoise",
                "自动降噪；运行时字段非 -1 才显示"));
        extras.put("autoAnswer", new ExtraGroup("autoAnswer", null, XIAOMI_GROUP_ASSISTANT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.autoAnswer",
                "自动接听（语音助手组例外）；运行时字段非 -1 才显示"));
        extras.put("callAnswer", new ExtraGroup("callAnswer", null, XIAOMI_GROUP_ASSISTANT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.callAnswer",
                "自动接听延时（语音助手组例外）；运行时字段非 -1 才显示"));
        extras.put("dialogueDuration", new ExtraGroup("dialogueDuration", null, XIAOMI_GROUP_ASSISTANT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.dialogueDuration",
                "连续对话（语音助手组例外）；运行时字段非 -1 才显示"));
        extras.put("assistantWake", new ExtraGroup("assistantWake", null, XIAOMI_GROUP_ASSISTANT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.assistantWake",
                "语音助手唤醒（语音助手组例外）；运行时字段非 -1 才显示"));
        extras.put("promptSounds", new ExtraGroup("promptSounds", null, XIAOMI_GROUP_PROMPT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.promptSounds",
                "提示音开关（提示音组例外）；运行时字段非 -1 才显示"));
        extras.put("casePrompt", new ExtraGroup("casePrompt", null, XIAOMI_GROUP_PROMPT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.caseVolumes / xs.adv.caseSteps",
                "充电盒提示音（提示音组例外）；运行时配置非 -1 才显示"));
        extras.put("promptVolume", new ExtraGroup("promptVolume", null, XIAOMI_GROUP_PROMPT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.promptVolume",
                "提示音音量（提示音组例外）；运行时字段非 -1 才显示"));
        extras.put("swimLength", new ExtraGroup("swimLength", null, XIAOMI_GROUP_SPORT,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adv.swimLength",
                "运动/泳池长度（运动组例外）；运行时字段非 -1 才显示"));
        extras.put("dualConnection", new ExtraGroup("dualConnection", null, XIAOMI_GROUP_COMMON,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.dualConnection",
                "双连接（常用开关组例外）；运行时字段非 -1 才显示"));
        extras.put("lowLatency", new ExtraGroup("lowLatency", null, XIAOMI_GROUP_COMMON,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.lowLatency",
                "低延迟（常用开关组例外）；运行时字段非 -1 才显示"));
        extras.put("adaptiveVolume", new ExtraGroup("adaptiveVolume", null, XIAOMI_GROUP_COMMON,
                Status.PENDING, Requirement.SPECIFIC_MODEL, "xs.adaptiveVolume",
                "自适应音量（常用开关组例外）；运行时字段非 -1 才显示"));
        EXTRA_GROUPS = Collections.unmodifiableMap(extras);
    }

    /** A Xiaomi RCSP card row outside the 17-capability grid. */
    public static final class ExtraGroup {
        public final String key;
        /** Owning capability among the 17 cells, or null for an explicit exception group. */
        public final Capability owningCell;
        /** Card group id: noise / voiceAssistant / prompt / sport / commonSwitches. */
        public final String group;
        public final Status status;
        public final Requirement requirement;
        /** Runtime field that must not be -1 for the row to appear (e.g. {@code xs.adv.swimLength}). */
        public final String runtimeField;
        public final String note;

        ExtraGroup(String key, Capability owningCell, String group, Status status,
                   Requirement requirement, String runtimeField, String note) {
            this.key = key;
            this.owningCell = owningCell;
            this.group = group;
            this.status = status;
            this.requirement = requirement;
            this.runtimeField = runtimeField;
            this.note = note;
        }

        public boolean isExceptionGroup() {
            return owningCell == null;
        }
    }

    /** All Xiaomi RCSP extras, in stable display order. */
    public static final Map<String, ExtraGroup> XIAOMI_EXTRA_GROUPS = EXTRA_GROUPS;

    public static ExtraGroup xiaomiExtra(String key) {
        return key == null ? null : XIAOMI_EXTRA_GROUPS.get(key);
    }

    /** Runtime gate for a Xiaomi extra row: known key and runtime value not -1. */
    public static boolean xiaomiExtraVisible(String key, int runtimeValue) {
        return xiaomiExtra(key) != null && runtimeValue != -1;
    }

    public static Cell cell(Family family, Capability capability) {
        if (family == null) family = Family.UNKNOWN;
        if (capability == null) throw new IllegalArgumentException("capability is null");
        Map<Capability, Cell> row = MATRIX.get(family);
        Cell cell = row == null ? null : row.get(capability);
        if (cell == null) throw new IllegalStateException("missing matrix cell " + family + "/" + capability);
        return cell;
    }

    /**
     * Infer the device family from already-classified mode flags and model metadata.
     *
     * <p>{@code modelKind} is {@link Models.Model#kind} (for example {@code airpodspro3});
     * never compare the integer {@code bleModelId}, because AirPods Pro 3 uses -1 there.</p>
     */
    public static Family infer(String name, String modelKind, String modelNumber,
                               boolean xiaomiMode, boolean thirdPartyMode, boolean watchLike) {
        if (xiaomiMode) return Family.XIAOMI;
        if (thirdPartyMode) return Family.THIRD_PARTY;
        if (watchLike) return Family.WATCH;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        String kind = modelKind == null ? "" : modelKind.trim().toLowerCase(Locale.ROOT);
        String num = modelNumber == null ? "" : modelNumber.trim().toUpperCase(Locale.ROOT);
        boolean powerbeats = n.contains("powerbeats");
        if (n.contains("beats") || powerbeats) {
            if (powerbeats && (n.contains("pro 2") || "A3157".equals(num))) {
                return Family.BEATS_POWERBEATS_PRO2;
            }
            return Family.BEATS_OTHER;
        }
        if ("airpodspro3".equals(kind) || "A3063".equals(num) || "A3064".equals(num) || "A3065".equals(num)) {
            return Family.AIRPODS_PRO3;
        }
        if (n.contains("airpods") || kind.startsWith("airpods")) {
            return Family.AIRPODS_OTHER;
        }
        return Family.UNKNOWN;
    }

    /**
     * Whether a writable control / data surface may render.
     * UNKNOWN/UNSUPPORTED/READ_ONLY never render; conditional cells require runtime=true.
     */
    public static boolean display(Family family, Capability capability, boolean runtime) {
        Cell cell = cell(family, capability);
        switch (cell.status) {
            case VERIFIED:
            case SIMULATOR:
            case PENDING:
                if (cell.requirement == Requirement.XIAOMI_OTA
                        || cell.requirement == Requirement.OFFICIAL_UPGRADE) return true;
                return cell.requirement == Requirement.NONE || runtime;
            default:
                return false;
        }
    }

    /** Whether data readouts may render. Unknown, unsupported and read-only cells never read out. */
    public static boolean readout(Family family, Capability capability) {
        return displayable(cell(family, capability).status);
    }

    /** True for read-only firmware cells: show read-only info, never a write control. */
    public static boolean shownAsReadOnly(Family family, Capability capability) {
        return cell(family, capability).status == Status.READ_ONLY;
    }

    /** Popup sharing is allowed when the popup cell is VERIFIED/SIMULATOR/PENDING. */
    public static boolean popupAllowed(Family family) {
        return displayable(cell(family, Capability.POPUP).status);
    }

    /** Noise/transparency mode control is allowed when the noise cell is VERIFIED/SIMULATOR/PENDING. */
    public static boolean modeAllowed(Family family) {
        return displayable(cell(family, Capability.NOISE).status);
    }

    /** 决议 B: popup defaults to enabled for every ROM/device; no automatic opt-out. */
    public static boolean popupDefaultEnabled(String deviceKey) {
        return true;
    }

    /** 决议 B: override list is empty, so this always returns false until verified entries exist. */
    public static boolean autoDisablePopup(String deviceKey) {
        return deviceKey != null && DEVICE_VERIFIED.contains(deviceKey);
    }

    private static boolean displayable(Status status) {
        return status == Status.VERIFIED || status == Status.SIMULATOR || status == Status.PENDING;
    }

    /** Stable control-page section ids for a family. */
    public static List<String> sectionsFor(Family family) {
        if (family == null) family = Family.UNKNOWN;
        List<String> sections = SECTIONS.get(family);
        return sections == null ? Collections.singletonList(SECTION_COMMON) : sections;
    }

    /** Route a requested section id to an existing section, falling back to {@code common}. */
    public static String routeSection(Family family, String requestedId) {
        return routeSection(null, family, requestedId);
    }

    /**
     * Route a requested section id against an optional current section list plus the
     * family's stable sections; missing/unknown ids fall back to {@code common}.
     */
    public static String routeSection(List<String> sections, Family family, String requestedId) {
        if (family == null) family = Family.UNKNOWN;
        if (requestedId == null) return SECTION_COMMON;
        String id = requestedId.trim();
        List<String> familySections = sectionsFor(family);
        if (familySections.contains(id) && (sections == null || sections.contains(id))) {
            return id;
        }
        return SECTION_COMMON;
    }

    /**
     * Deterministic Markdown rendering of the whole matrix for README reconciliation
     * (golden-tested in CoreTests).
     */
    public static String renderMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 听澜能力矩阵\n\n");
        sb.append("状态：");
        Status[] statuses = Status.values();
        for (int i = 0; i < statuses.length; i++) {
            if (i > 0) sb.append(" / ");
            sb.append(statuses[i].label).append('(').append(statuses[i].name()).append(')');
        }
        sb.append("\n\n");
        sb.append("| 能力 |");
        for (Family f : Family.values()) sb.append(' ').append(f.label).append(" |");
        sb.append("\n|---|");
        for (int i = 0; i < Family.values().length; i++) sb.append("---|");
        sb.append('\n');
        for (Capability cap : Capability.values()) {
            sb.append("| ").append(cap.label).append(" |");
            for (Family f : Family.values()) {
                Cell cell = cell(f, cap);
                sb.append(' ').append(cell.status.name());
                if (cell.requirement != Requirement.NONE) {
                    sb.append(" (").append(cell.requirement.name()).append(')');
                }
                sb.append(" |");
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
