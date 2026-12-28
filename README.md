# PodBridge — 安卓直连 AirPods（适配 HyperOS 4 / Android 17）

免 root、免 Xposed，在安卓上直接通过 L2CAP（PSM `0x1001`）使用苹果私有的 AACP 协议，
把 iPhone 上 AirPods 的原生体验搬过来。

**0.2 架构（原生 Android 应用，非 WebView 壳）**：协议核心用 Java 完整实现，连接 / BLE 扫描 /
自动重连 / 头部手势 / 电量历史全部放在应用级 `PodRuntime` 里，由前台 `PodService` 保活；
界面是原生 View（三页：设备 / 设置 / 连接），不依赖 WebView、WebAssembly、Gradle 或 AndroidX。

**界面重构（0.2）**：三个 Tab 各自持有长期存活的 `ScrollView` + 页面类（`DevicePage` /
`SettingsPage` / `ConnectPage`），切 Tab 只切可见性，滚动位置天然保留。状态更新时页面按
“结构指纹 key” 做差异：结构没变就**原地绑定**更新控件（不重建视图树、滑块拖动与开关动画不被打断、
不闪屏、不跳滚动）；结构变化（连接状态、可用控制项等）才重建并恢复原滚动位置。按钮 / 标签 /
开关全部带水波纹反馈，点击带轻震动。仅 debug 构建支持演示数据模式，用于在模拟器上查看
“已连接”全套页面（release 构建忽略）。

`build.sh` 一条命令出 APK：JDK 17 编译 + Android SDK 的 aapt / D8(r8.jar) / zipalign / apksigner。

```
podbridge/
├── app/                          Android 应用（纯 Java，原生 UI）
│   ├── AndroidManifest.xml
│   ├── res/                      颜色（含深色）、样式、圆角卡片/按钮/标签背景、图标
│   └── src/com/podbridge/app/
│       ├── core/                 协议核心（纯 Java，桌面可单测，无 Android 依赖）
│       │   ├── Bytes.java        字节 / hex / MAC / 读写游标
│       │   ├── Controls.java     控制指令表（id、枚举、开关编码、模式轮换）
│       │   ├── Frames.java       AACP 帧编解码 + 粘包拆分
│       │   ├── Messages.java     全部消息类型编解码（电量、入耳、控制、信息、密钥、EQ、头动…）
│       │   ├── Models.java       机型 → 功能能力表（13 个型号）
│       │   ├── Proximity.java    BLE 广播解析 + AES 解密 + IRPA 地址校验
│       │   ├── Session.java      会话状态机：握手序列、事件、状态、指令构造
│       │   └── GestureDetector.java  头部手势识别（点头 / 摇头）
│       ├── PodRuntime.java       应用级引擎：连接、重连、扫描、弹窗、电量历史、手势、通知
│       ├── L2capClient.java      L2CAP 0x1001 收发线程 + 8 秒连接超时
│       ├── BleScanner.java       BLE 扫描（苹果 0x004C 广播，含 RSSI）
│       ├── MediaKeys.java        媒体键 + 对话感知音量躲避
│       ├── PodNotify.java        常驻通知（切换模式 / 断开操作）+ 低电量提醒
│       ├── PodService.java       前台服务（connectedDevice）保活
│       ├── PodTileService.java   控制中心磁贴：切换降噪模式
│       ├── PopupActivity.java    开盖弹窗卡片
│       ├── MainActivity.java     三 Tab 宿主（保留三个页面 ScrollView）+ 系统栏 / 权限 / 对话框
│       └── ui/
│           ├── Page.java         页面基类：结构 key 差异、原地绑定、重建后恢复滚动
│           ├── DevicePage.java   设备页：状态/电量/降噪模式/开关/信息/历史/查找
│           ├── SettingsPage.java 设置页：HyperOS 权限/应用行为/耳机控制/EQ/音调/日志
│           ├── ConnectPage.java  连接页：权限/已配对设备/连接控制
│           ├── Ui.java           控件工厂（水波纹按钮、行、滑条、芯片、开关）
│           ├── SparkView.java    电量折线图
│           └── SignalBarsView.java 信号格
├── core/                         Rust 版协议核心（协议参考实现 + 86 项测试，不打包进 APK）
├── test/java/.../CoreTests.java  Java 协议核心测试（38 项，纯 JDK 运行）
├── build.sh                      一条命令出 APK（4 步，无 Gradle）
├── test.sh                       一条命令跑 Java + Rust 测试
└── dist/PodBridge-v0.1.0.apk     构建产物（GitHub Releases 附件）
```

## 构建与测试

```bash
./build.sh        # aapt 资源 → javac → D8 → aapt 打包 → zipalign → apksigner
                  # 产物：dist/PodBridge-v0.1.0.apk
DEBUG=1 ./build.sh  # 可调试变体（dist/PodBridge-v0.1.0-debug.apk），用于模拟器演示模式：
                    # adb shell am start -n com.podbridge.app/.MainActivity --ez demo true
./test.sh         # Java 核心 38 项 + Rust 参考核心 86+1 项
```

`build.sh` 环境变量（都有默认探测）：`JDK`、`ANDROID_SDK`、`ANDROID_JAR`、`AAPT_JAR`、
`BUILD_TOOLS`、`R8_JAR`、`KEYDIR`、`OUT_DIR`。

- D8 用 `r8.jar`（build-tools 30 自带的 d8 在 JDK 17 上会崩）：放到 `tools/r8.jar` 或设 `R8_JAR`。
- 签名密钥首次构建自动生成在 `~/.podbridge/release.jks`（密码在同目录 `release.pass`）；
  换机器构建要带上它，否则旧安装无法覆盖升级。

## 功能

| 功能 | 位置 |
| --- | --- |
| 电量（左/右/充电盒/单耳头戴、充电状态） | 设备页、通知、开盖弹窗 |
| 降噪模式切换（关闭/降噪/通透/自适应）+ 按 bitmask 禁选项 | 设备页分段按钮、磁贴、通知操作、长按循环 |
| 自适应强度 / 提示音音量 / 入盒提示音音量滑条 | 设备页 / 设置页 |
| 入耳检测：双耳入耳播放、全取出暂停（可关） | 事件 → `MediaKeys` |
| 对话感知：说话压低媒体音量，结束恢复 | 同上 |
| 耳机柄按键：单击播放/暂停、双击下一首、三击上一首、长按切模式 | 同上 |
| 重命名（UTF-8，128 字节截断） | 设备页弹层 |
| 机型/固件/序列号 + 完整 Information 字段 | 设备页“设备信息” |
| 开盖弹窗 + 精确电量（AES 解密 + IRK 校验地址后才显示） | `Proximity` + BLE 扫描 + `PopupActivity` |
| 控制项：单击/双击/长按功能、麦克风、入耳检测、对话感知、个性化音量、单耳降噪、睡眠检测、入盒提示音、助听增强、动态结束充电、语音唤醒、助听器录入/开启、心率、听力保护+等级、自动接听、软件静音、自动连接、允许自动回连、Siri 多音调、高增益滑动、数码旋钮方向 | 设备页“功能开关”、设置页 |
| 三频 EQ（低/中/高 0–100）、音调增强（通话/媒体） | 设置页 |
| 数据包日志 | 设置页对话框 |
| HyperOS 4 权限引导（自启动 1624 / 后台弹出界面 1625 / 蓝牙自主重新配对 2297）、悬浮窗、通知使用权、电池优化白名单 | 设置页 |
| 头部手势：来电时点头两下接听 / 摇头两下挂断 | `GestureDetector` + 通话状态监听 |
| 多副耳机档案：按蓝牙地址记住名称与 IRK/ENC_KEY | prefs `devices` |
| 电量历史（7 天，设备页显示近 6 小时折线） | prefs + `SparkView` |
| 低电量提醒（阈值可调，独立通知） | 设置页 + `PodNotify.alert` |
| 查找耳机：BLE 信号强度探测（5 格信号条 + 远近文字） | 设备页 + BLE RSSI |
| 前台服务保活 + 通知“切换模式/断开”操作 | `PodService` / `PodNotify` |
| 断线自动重连（最多 5 次，退避 2–15 秒） | `PodRuntime` |
| 控制中心磁贴：切换降噪模式 | `PodTileService` |

## 澎湃OS 4 / Android 17 适配

- L2CAP：`BluetoothDevice.createInsecureL2capChannel(0x1001)`，Android 16 QPR3 / Android 17 起对第三方开放，免 root；
  低版本系统返回系统拒绝，界面显示原因。连接超时 8 秒（看门狗），失败即提示而不卡“连接中”。
- `minSdk 31`、`targetSdk 34`（与 aapt v1 + android-30 资源表兼容的组合）。
- 权限引导按 MIUI 安全中心 `pId` 跳转，失败逐级回退（通用权限页 → 应用详情页）。
- 深色/浅色跟随系统（`values-night` + 系统栏图标适配），字体用系统字体。
- 前台服务类型 `connectedDevice` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` 权限；
  应用在后台时保持连接、弹窗与自动重连；按返回键在连接期间只退到后台不销毁会话。

## 已在模拟器验证（Android 15 / API 35，本机 nwsim35 AVD）

- debug 演示模式下三页完整渲染（设备 / 设置 / 连接，已连接与未连接两种状态），深色 / 浅色主题
- 原地绑定：开关切换、芯片选择、滑条数值、查找耳机信号条（1.5 秒刷新）均不重建页面、不跳滚动
- 三 Tab 切换滚动位置各自保留；结构变化重建后恢复原滚动位置
- 均衡器草稿：拖动低频 → 切 Tab 往返不被刷新覆盖 → “应用”下发；重命名对话框保存后标题原地更新
- 数据包日志 / 重命名对话框、未连接状态、演示模式“断开”退出演示
- 启动无崩溃；release 构建忽略 `--ez demo true`（不进入演示模式）
- 先前已验证：权限申请流程、HyperOS 权限入口回退、深色模式切换、旋转、查找耳机进出
- 尚未在真机（HyperOS 4 + AirPods）上验证真实蓝牙连接

## 已知限制（0.1.0）

- 连接与 BLE 扫描由前台服务保活；从“最近任务”里划掉应用后进程结束，连接断开（重开自动重连）。
- 开盖弹窗依赖先连接过一次以取得 IRK / ENC_KEY；未验证地址的广播不弹窗。
- 真机（HyperOS 4 + AirPods）尚未实测，需要真机安装验证。
- 未实现（需要 BLE GATT / ATT 通道）：响度保护、通透模式自定义、助听器精细调节 / 听力测试。

## 实现来源与原创性（避免版权 / 开源协议风险）

- 协议常量（帧头、opcode、控制项 id、消息布局、广播字段偏移、AES 标准）属于客观事实，
  来自公开协议文档、抓包观察与蓝牙规范（FIPS-197 / Core Spec）。
- 代码为独立设计编写（Java 协议核心、原生 UI、Rust 参考核心），没有复制粘贴任何参考项目源码。
- 手势检测为自研简化状态机（方向翻转 + 极值幅度阈值 + 三次交替），不是参考实现的高斯平滑/方差置信度算法。
- 未引入任何 GPL-3.0 项目（LibrePods / CAPod）的源码或资源；本项目不继承 GPL，许可由作者决定。

## 版本

- **0.1.0** — 首个可用版本（原生实现），APK 见 GitHub Releases `v0.1.0`。
