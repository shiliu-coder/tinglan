# PodBridge — 安卓直连 AirPods（适配 HyperOS 4 / Android 17）

免 root、免 Xposed，在安卓上直接通过 L2CAP（PSM `0x1001`）使用苹果私有的 AACP 协议，
把 iPhone 上 AirPods 的原生体验搬过来。

架构：**Java + WebView 壳**（无 Gradle / 无 Kotlin / 无 Android Studio）+ **Rust 协议核心编译成 WebAssembly**
（在 WebView 里运行）+ 原生 JS/CSS 界面。`build.sh` 一条命令出 APK，依赖本机已有的 JDK 17、
Android SDK（android-35 / android-30 jar + build-tools 30.0.3）与 r8.jar。

```
podbridge/
├── core/                         Rust 协议核心（零第三方依赖，cargo test 86+1 全绿）
│   ├── src/frame.rs              AACP 帧编解码（Connect / Message / Disconnect）
│   ├── src/message.rs            消息类型编解码（电量、入耳、降噪、信息、密钥、EQ、头动…）
│   ├── src/control.rs            控制指令词汇表（Setting ↔ 7 字节 Control 命令）
│   ├── src/session.rs            会话状态机、启动握手序列、事件生成、状态 JSON
│   ├── src/proximity.rs          BLE 靠近广播解析（开盖弹窗、加密电量块）
│   ├── src/aes.rs                纯 Rust AES + 蓝牙 RPA 解析（ah）
│   ├── src/model.rs              机型数据库（型号 → 支持的功能）
│   ├── src/json.rs / bytes.rs    极简 JSON 序列化、hex / base64 / MAC 工具
│   ├── src/wasm.rs               wasm32 导出（C ABI：pod_alloc / pod_ingest / pod_state…）
│   └── src/jni.rs                JNI 桥（原生库路线备用，host 测试覆盖）
├── shell/                        Java WebView 壳（约 10 个文件）
│   ├── AndroidManifest.xml
│   ├── res/                      图标 / 主题 / 字符串
│   └── src/com/podbridge/app/
│       ├── MainActivity.java     WebView + JS 桥（PodAndroid：蓝牙 / 通知 / 媒体 / 权限页 / prefs）
│       ├── L2capClient.java      L2CAP 0x1001 连接与收发线程
│       ├── BleProximity.java     BLE 扫描苹果广播（含 RSSI）
│       ├── MediaKeys.java        媒体键 + 对话感知音量躲避
│       ├── PodNotify.java        常驻通知（带“切换模式 / 断开”操作）与低电量提醒
│       ├── PodService.java       前台服务：保持后台连接 + 断线重连期间存活
│       ├── PodEngine.java        Service / 磁贴 → WebView 页面的命令通道
│       ├── PodTileService.java   控制中心磁贴：切换降噪模式
│       └── PopupActivity.java    开盖弹窗卡片
├── web/                          Web 前端（原生 JS/CSS，无框架）
│   ├── index.html / styles.css
│   ├── app.js                    WASM 调用 + 状态 + 渲染 + 手势检测
│   └── core.wasm                 Rust 核心构建产物（build.sh 生成，不入库）
├── test/
│   ├── wasm-test.mjs             node 里跑 wasm 全流程（9 项）
│   └── ui-test.mjs               jsdom 里跑 app.js + 假 PodAndroid 桥（14 项）
├── build.sh                      一条命令出 APK（5 步，无 Gradle）
├── test.sh                       一条命令跑全部检查
└── dist/PodBridge-v0.1.0.apk     构建产物（发布时作为 GitHub Release 附件）
```

## 构建与测试

```bash
./build.sh        # Rust→WASM → javac → D8(r8.jar) → aapt → zipalign → apksigner
                  # 产物：dist/PodBridge-v0.1.0.apk
./test.sh         # cargo test（86+1）→ wasm 构建 → node wasm 端到端（9）→ jsdom UI（14）
```

`build.sh` 环境变量（都有默认探测）：`JDK`、`ANDROID_SDK`、`ANDROID_JAR`、`AAPT_JAR`、
`BUILD_TOOLS`、`R8_JAR`、`KEYDIR`、`OUT_DIR`。

- D8 用 `r8.jar`（build-tools 30 自带的 d8 在 JDK 17 上会崩）：放到 `tools/r8.jar` 或设 `R8_JAR`。
- 签名密钥首次构建自动生成在 `~/.podbridge/release.jks`（密码在同目录 `release.pass`）；
  换机器构建要带上它，否则旧安装无法覆盖升级。
- UI 测试需要 `jsdom`：`npm i jsdom`（在 `test/`）或用 `JSDOM_PATH` 指向已装位置。

## 功能

| 功能 | 位置 |
| --- | --- |
| 电量（左/右/充电盒/单耳头戴、充电状态） | 设备页、通知、开盖弹窗 |
| 降噪模式切换（关闭/降噪/通透/自适应）+ 按 bitmask 禁选项 | 设备页分段按钮、磁贴、通知操作、长按循环 |
| 自适应强度 / 提示音音量 / 入盒提示音音量滑条 | 设备页 / 设置页 |
| 入耳检测：双耳入耳播放、全取出暂停（可关） | wasm 事件 → `MediaKeys` |
| 对话感知：说话压低媒体音量，结束恢复 | 同上 |
| 耳机柄按键：单击播放/暂停、双击下一首、三击上一首、长按切模式 | 同上 |
| 重命名（UTF-8，128 字节截断） | 设备页弹层 |
| 机型/固件/序列号/左右耳序列号 + 完整 Information 字段 | 设备页“设备信息” |
| 开盖弹窗 + 精确电量（AES 解密 + IRK 校验地址后才显示） | `proximity.rs` + BLE 扫描 + `PopupActivity` |
| 控制项：单击/双击/长按功能、麦克风、入耳检测、对话感知、个性化音量、单耳降噪、睡眠检测、入盒提示音、助听增强、动态结束充电、语音唤醒、助听器录入/开启、心率、听力保护+等级、自动接听、软件静音、自动连接、允许自动回连、Siri 多音调、高增益滑动、数码旋钮方向 | 设备页“功能开关”、设置页 |
| 三频 EQ（低/中/高 0–100）、音调增强（通话/媒体） | 设置页 |
| 数据包日志 | 设置页 |
| HyperOS 4 权限引导（自启动 1624 / 后台弹出界面 1625 / 悬浮窗 1826 / 蓝牙自主重新配对 2297）、通知使用权、电池优化白名单 | 设置页 |
| 头部手势：来电时点头两下接听 / 摇头两下挂断 | 设备页 + Java 通话状态监听 |
| 多副耳机档案：按蓝牙地址记住名称与 IRK/ENC_KEY | JS + prefs |
| 电量历史（7 天，设备页显示近 6 小时折线） | 设备页 + localStorage |
| 低电量提醒（阈值可调，独立通知） | 设置页 + `PodNotify.alert` |
| 查找耳机：BLE 信号强度探测（5 格信号条） | 设备页 + BLE RSSI |
| 前台服务保活 + 通知“切换模式/断开”操作 | `PodService` / `PodNotify` |
| 断线自动重连（最多 5 次，退避 2–15 秒） | `web/app.js` |
| 控制中心磁贴：切换降噪模式 | `PodTileService` |

## 澎湃OS 4 / Android 17 适配

- L2CAP：`BluetoothDevice.createInsecureL2capChannel(0x1001)`，Android 16 QPR3 / Android 17 起对第三方开放，免 root；
  低版本系统会返回系统拒绝，界面显示原因。
- `targetSdk 34`、`minSdk 26`（与 aapt v1 + android-30 资源表兼容的组合）。
- 权限引导按 MIUI 安全中心 `pId` 跳转，失败逐级回退（通用权限页 → 应用详情页）。
- 深色/浅色跟随系统（`prefers-color-scheme`），字体用系统字体。
- 前台服务类型 `connectedDevice` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` 权限；
  应用在后台时保持连接、弹窗与自动重连；按返回键在连接期间只退到后台不销毁会话。

## 已知限制（0.1.0）

- 连接由 WebView 页面持有；从“最近任务”里划掉应用后进程结束，连接断开（重开应用会自动重连）。
- 开盖弹窗依赖用户先连接过一次以取得 IRK / ENC_KEY；未验证地址的广播不弹窗。
- 真机（HyperOS 4 + AirPods）尚未实测，需要真机安装验证。

## 功能差异评估（vs 苹果 / LibrePods）

已补齐：AACP 控制项全部接线；头部手势；完整设备信息；以及自研增强（多副档案、电量历史、
低电量提醒、查找耳机、前台服务保活、自动重连、磁贴）。

尚未做：
| 功能 | 原因 |
| --- | --- |
| 响度保护（Loud Sound Reduction）、通透模式自定义、助听器精细调节 / 听力测试 | 走 BLE GATT（ATT 通道，需另写 GATT 传输层） |
| 通话控制映射（0x24） | 协议值语义未公开，无法验证 |
| 固件升级 | 依赖苹果服务器 |
| 查找网络 / iCloud / Siri / 空间音频 | 平台或苹果私有生态能力 |

## 实现来源与原创性（避免版权 / 开源协议风险）

- 协议常量（帧头、opcode、控制项 id、消息布局、广播字段偏移、AES 标准）属于客观事实，
  来自公开协议文档、抓包观察与蓝牙规范（FIPS-197 / Core Spec）。
- 代码为独立设计编写（Rust 核心、Java 壳、Web 前端、测试），没有复制粘贴任何参考项目源码。
- 手势检测为自研简化状态机（方向翻转 + 极值幅度阈值 + 三次交替），不是参考实现的高斯平滑/方差置信度算法。
- 未引入任何 GPL-3.0 项目（LibrePods / CAPod）的源码或资源；本项目不继承 GPL，许可由作者决定。

## 版本

- **0.1.0** — 首个可用版本（完整功能清单见上），APK 见 GitHub Releases `v0.1.0`。
