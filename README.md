# 听澜 TingLan — 安卓耳机全能管理（AirPods / 小米 / OPPO / 华为 / vivo）

> **范围确认（2026-12-29 更新）**：固件更新不再只读——小米 / Redmi / POCO 支持「目录或本机固件 MD5 校验 → 用户二次确认 → 实验性 RCSP OTA」；AirPods / Beats 与 OPPO / 华为 / vivo 仍以版本对照与官方 App 升级指引为主（Android 无公开刷写通道）。第三方固件存在变砖/不可回滚风险，需用户明确确认；
> OPPO / 华为 / vivo 配套耳机采用「标准 BLE + 系统音频」管理边界（电量/设备信息/厂商型号固件/重命名/通用 BLE 心率 + 官方 App 跳转；不实现私有 ANC/EQ/多点协议）。
>
> 「听澜」取“聆听声澜、见微知著”之意：在 Android 上把 AirPods 的原生体验、小米 RCSP 的深度配置，
> 以及 OPPO / 华为 / vivo 等第三方耳机的标准 BLE 能力，收进一个统一、克制、可审计的原生应用。
> 仓库：`shiliu-coder/tinglan` · 版本 **2.6.1**（versionCode 261）· 应用 ID `com.podbridge.app`（仅用于 0.9.x 无损升级）。

免 root、免 Xposed。AirPods 通过经典 L2CAP（PSM `0x1001`）使用 AACP 协议，把 iPhone 上
AirPods 的原生体验搬到安卓；Xiaomi / Redmi / POCO 通过 RCSP（RFCOMM / BLE GATT 回退）深度管理；
OPPO / OnePlus / realme、HUAWEI / HONOR、vivo / iQOO 使用系统音频 profile + 标准 BLE
Battery/Device Information 服务（0x180F / 0x180A）读取电量与设备信息，并提供官方固件 App 跳转。

**原生 Android 应用（非 WebView 壳）**：协议核心用 Java 完整实现，连接 / BLE 扫描 /
自动重连 / 头部手势 / 电量历史全部放在应用级 `PodRuntime` 里，由前台 `PodService` 保活；
界面是纯原生 View，不依赖 WebView、WebAssembly、Gradle 或 AndroidX。
`build.sh` 一条命令出 APK：JDK 17 编译 + Android SDK 的 aapt / D8(r8.jar) / zipalign / apksigner。

**合规声明（重要）**：1.0.0 起采用 `LICENSE` 中的 **TingLan Source-Available License 1.0**
（Apache-2.0 + 禁止 Anthropic/Claude 生态读取与训练的附加条款；属于源码可用而非 OSI 开源协议）。
法律评估与整改记录见 `LEGAL.md`，第三方许可见 `THIRD_PARTY_NOTICES.md` / `NOTICE`，
商标与非关联声明见 `TRADEMARKS.md`，隐私见 `PRIVACY.md`，安全见 `SECURITY.md`，
AI 使用限制见 `AI_USAGE_POLICY.md`。**禁止任何 Claude / Anthropic 工具、模型、插件、MCP、
爬虫、代理或云端通道读取本仓库或衍生内容。**

## 2.6.1 协议解析 fuzz 测试器（仅 Android）

> 版本 **2.6.1**（versionCode 261）。已发布 [`v2.6.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.6.1)（release id `503305605`），随附 `SHA256SUMS` 校验文件。落地 [`BUILD_RESEARCH.md`](BUILD_RESEARCH.md) 的 fuzz 方案 1：仓库内纯 Java 随机字节测试器，零新增依赖。

- **新增 `FuzzTests`**：向六个纯 Java 协议解析入口（`HeartRate.Connection.process` 及帧辅助、`FastPair.parse`、`ThirdPartyInfo`、`HearingLog.decode`、`XiaomiOta` 帧解析、`Automation`）灌入随机字节、变异字节（翻转/截断/插入/删除）与结构化垃圾，断言不变量：不抛未捕获异常、样本/电平/频段/偏移均在文档化范围内、`HearingLog` encode→decode 往返一致。
- **固定种子可重放**（`0x5a2bed26`），失败打印输入 hex、退出码 1；`FUZZ=1 ./test.sh` 启用（默认测试行为不变），`FUZZ_ROUNDS=N` 覆盖轮数。
- **应用代码零改动**（仅版本号 bump）；压测每目标 100,000 轮（共 60 万次调用）零违例，本轮未发现解析器新问题。
- **验证范围**：106 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；`dist/TingLan-v2.6.1.apk`（491,555 B，SHA-256 `21d568d7d9a98d729760335d9200597de7e6593304b5a62dac7d1e851b03110f`，与 Release 资产 digest 及随附 SHA256SUMS 一致），签名证书与既往版本一致。

## 2.6.0 小组件深链与构建可验证（仅 Android）

> 版本 **2.6.0**（versionCode 260）。已发布 [`v2.6.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.6.0)（release id `503280414`），随附 `SHA256SUMS` 校验文件。

- **小组件深链参数化**：桌面小组件点击不再一律回首页——2×2 电量与 4×2 设备卡的根区域点击直达「控制」页（电量详情与聆听模式所在），4×1 状态条仍进「首页」；小组件"切换模式"不可用时的兜底跳转同样落到「控制」页。`BaseWidgetProvider.openHome` 重构为参数化的 `openRoute`，所有路由仍经 `MainActivity.normalizeRoute` 校验，未知值一律回首页。
- **build.sh 生成 SHA256SUMS**：每次构建在输出目录生成 `SHA256SUMS`（`shasum -a 256` 标准格式），随 Release 作为第二资产上传，用户可 `shasum -a 256 -c SHA256SUMS` 自行核验；应用内自更新不受影响（`pickApk` 只挑 `.apk` 资产）。
- **可复现构建实证**：同一源码树连续两次构建输出逐字节一致（sha256 相同，APK 内全部条目时间戳归一化为 1980-01-01）；依赖条件清单与换环境核对表见新增的 [`BUILD_RESEARCH.md`](BUILD_RESEARCH.md)。
- **fuzz 调研结论**：`cargo-fuzz` / Jazzer 均未安装，本版不引入新工具；推荐后续小版本落地"仓库内纯 Java 随机字节测试器"方案（零依赖、可挂进 test.sh），对比与理由见 `BUILD_RESEARCH.md`。
- **验证范围**：106 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；`dist/TingLan-v2.6.0.apk`（491,555 B，SHA-256 `eaaa5839bdd3e77ee248a1d6efe24aa07ce0edf3052c40440fdabfe49fba35e1`，与 Release 资产 digest 及随附 SHA256SUMS 一致），签名证书与既往版本一致。

## 2.5.2 听力对比与心率区间（仅 Android）

> 版本 **2.5.2**（versionCode 252）。已发布 [`v2.5.2`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.5.2)（release id `503272871`）。

- **听力记录叠加对比**：「最近一次记录」与任意历史记录详情弹窗新增「叠加对比」，可选另一条记录以灰色细 ghost 线（左右耳平均）叠加在同一张 8 段图上，图例新增「对比」项，再点一次取消；图表无障碍描述同步带出被叠加记录。
- **心率 CSV 区间列**：导出表头变为 `epoch_ms,time_iso,bpm,zone`，`zone` 为按配置最大心率计算的区间索引 0–5（低于目标 / 恢复 / 耐力 / 节奏 / 阈值 / 峰值），与设备页区间条同一模型。
- **上次会话区间统计**：设备页「上次记录」行新增上次会话的区间分布摘要（如「恢复 25% · 耐力 50% · 节奏 25%」）；核心新增纯函数 `HeartRate.zoneSummary()` 与 `ZONE_NAMES`。
- **验证范围**：106 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；`dist/TingLan-v2.5.2.apk`（491,555 B，SHA-256 `8cad0b32c6bfa7f36a39977caa877c851032c9b7cd15996c6c9291a8b2ad47f8`，与 Release 资产 digest 一致），签名证书与既往版本一致。

## 2.5.1 第三方耳机增强（仅 Android）

> 版本 **2.5.1**（versionCode 251）。已发布 [`v2.5.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.5.1)（release id `503255980`）。

- **0x2BED 电量状态**：第三方耳机连接时额外读取标准 BLE「Battery Level Status」特征，设备页「信息」分栏新增「电量状态」行（如 `85% · 充电中`）；设备未开放该特征时不显示，行为与 2.5.0 一致，不影响既有 0x180F 电量。
- **播放状态展示**：媒体控制卡片正在播放行带播放状态前缀（播放中 / 已暂停 / 缓冲中 …），无媒体会话时保持原文案。
- **解析抽核可单测**：新增纯 Java `core/ThirdPartyInfo`（0x2BED 解析 / describe / hex / DIS 清理），`ThirdPartyClient` 改为调用该核；新增 7 项单测（Java 99 → 106）。
- **验证范围**：106 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；`dist/TingLan-v2.5.1.apk`（491,555 B，SHA-256 `322e221a20d2c88c8658ac359af975a31bd30d0098502e73e06b8ee8e7d5741e`，与 Release 资产 digest 一致），签名证书与既往版本一致。

## 2.5.0 固件更新可发现性（仅 Android）

> 版本 **2.5.0**（versionCode 250）。针对"找不到更新按钮"反馈的调研与修复。已发布 [`v2.5.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.5.0)（release id `503249210`）。

- **调研结论**：固件按钮本就存在（设备页「信息」分栏），但小米「开始更新」初始隐藏（须先暂存固件）、首页"去更新 ›"仅目录发现更新时出现，导致可发现性差。Beats/未识别设备的无按钮降级与 AirPods/第三方仅指引按钮是既定产品边界（Android 无公开刷写通道），未改动。
- **小米「开始更新」常驻可见**：未就绪时置灰并显示提示行说明下一步——未暂存固件提示先「下载固件」或「选择文件」；已暂存未连接提示先连接耳机；演示模式提示不支持写入。
- **首页固件行**：小米已暂存固件时入口链接显示「去更新 ›」，与「开始更新」流程对应。
- **验证范围**：99 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；`dist/TingLan-v2.5.0.apk`（491,555 B，SHA-256 `9ae5eed45e0099a2b427af56f67267caeda04c3ac009d8df457b8ab53a0285db`，与 Release 资产 digest 一致），签名证书与既往版本一致。

## 2.4.4 启动器快捷方式（仅 Android）

> 版本 **2.4.4**（versionCode 244）。长按桌面图标直达三个常用操作，复用 2.4.3 的自动化白名单。已发布 [`v2.4.4`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.4)（release id `503194490`）。

- **连接上次设备**：一键重连最近连接过的耳机；无连接记录时提示先在应用内连接一次。
- **切换聆听模式**：降噪 / 通透 / 关闭循环切换（演示与第三方耳机模式下会说明原因）。
- **断开当前耳机**：未连接时提示“当前未连接”。

实现要点：

- 通过系统 `ShortcutManager.setDynamicShortcuts` 发布动态快捷方式，不依赖 AndroidX；
  每次进入主界面（`onResume`）刷新一次，保证与当前状态一致。
- 快捷方式点击后带 `automation` extra 启动 `MainActivity`，与 v2.4.3 的广播自动化
  共用同一入口 `AutomationReceiver.run(Context, String)`，白名单校验、Toast 提示、
  诊断事件记录三条路径完全一致；不会额外触发自动回连（`noAutoConnect`）。
- 无新增权限、无新增依赖。

- **验证范围**：99 项 Java 核心测试 + Rust 参考核心 86+1 项全部通过；
  已生成 `dist/TingLan-v2.4.4.apk`（491,555 B，SHA-256 `1234e33445e8c3eaa6afea4bfa84814b315652c7d5aa4f0d2e28f22aec842913`，与 Release 资产 digest 一致），签名证书与既往版本一致。

## 2.4.3 外部自动化接口（仅 Android）

> 版本 **2.4.3**（versionCode 243）。Tasker / Termux / 系统快捷指令可以用广播控制听澜，结果以 Toast 提示并写入诊断事件。已发布 [`v2.4.3`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.3)（release id `503186768`）。

- **白名单 action**（其余一律忽略，不暴露任意方法调用）：`com.podbridge.app.action.CONNECT_LAST`（连接上次设备）、`…DISCONNECT`（断开当前耳机）、`…CYCLE_LISTENING_MODE`（切换聆听模式：降噪 → 通透 → 关闭）。
- **用法示例**：`adb shell am broadcast -a com.podbridge.app.action.CONNECT_LAST`；Termux 内 `am broadcast -a …` 同理；Tasker 用「发送 Intent」填 action 即可。
- **实现**：新增 `core/Automation` 纯白名单逻辑（可单测）+ `AutomationReceiver` 广播接收器；`PodRuntime` 新增三个 automation 方法（连接/断开/切换均有状态守卫：未连接、演示模式、第三方耳机不支持时给出明确提示）。
- **验证范围**：99 项 Java 核心测试（新增白名单测试）+ Rust 参考核心 86+1 项通过；已生成 `dist/TingLan-v2.4.3.apk`（491,555 B，SHA-256 `e48380f66bf3f99cb7206f1894e3434dc2435be36919fbcf905fcbdcc2f75a0f`，与 Release 资产 digest 一致），签名证书与既往版本一致；aapt 已确认接收器与三个 action 进入打包清单。

## 2.4.2 Fast Pair 被动电量（仅 Android）

> 版本 **2.4.2**（versionCode 242）。扫描列表里支持 Google Fast Pair 的耳机，开盖广播时直接在扫描行显示「左耳 / 右耳 / 充电盒」电量（含充电中、未知标记），无需先建立连接。已发布 [`v2.4.2`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.2)（release id `502693017`）。

- **纯解析器**：新增 `core/FastPair`，按 Google Fast Pair 规范解析 0xFE2C service data 的 TLV 字段（仅电量字段 T=3/4；未知版本、截断、配对模式 model id 一律安全忽略）。只解析公开广播字节，不配对、不存储、不上传任何账户密钥。
- **扫描行展示**：连接页 LE 扫描实时解析并展示电量标签（粘滞：经典蓝牙发现命中时保留最近一次 LE 读到的电量）。
- **诊断**：`PodRuntime` 记住每台设备最近 10 分钟内的 Fast Pair 电量，写入脱敏诊断报告（`Fast Pair 广播电量:` 行）。
- **验证范围**：98 项 Java 核心测试（新增 5 项 Fast Pair 解析/展示测试，含真实广播样本回归）+ Rust 参考核心 86+1 项通过；已生成 `dist/TingLan-v2.4.2.apk`（487,459 B，SHA-256 `6b5090ab6f937fcf77c9dfbbcaab88444a952e3a029a2bb1c65f58aa458667ae`，与 Release 资产 digest 一致），签名证书与既往版本一致。
- **边界**：Fast Pair 电量是否出现取决于耳机固件是否实现该通知（多为开盖时广播），不是所有耳机都有。

## 2.4.1 小米连接失败引导（仅 Android）

> 版本 **2.4.1**（versionCode 241）。针对「小米耳机连接不上」的持续打磨：连接失败时不再只有一句技术文案，而是根据链路追踪自动附上一句可操作的中文建议。已发布 [`v2.4.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.1)（release id `501851108`）。

- **配对状态入链路**：`XiaomiClient` 连接时记录 `bond=`（已配对 / 配对中 / 未配对），随 `小米链路:` 行进入诊断报告。
- **失败引导**：新增 `core/XiaomiConnectGuide`（纯逻辑、可单测），按链路追踪与错误文案匹配规则给出建议——未配对 → 先去系统蓝牙配对；全部通道失败 → 放回充电盒合盖重开、靠近手机、必要时忽略设备重新配对；通道连上但 RCSP 无响应 → 检查耳机是否被另一台手机占用；超时 → 确认耳机已取出开机。首次连接失败时该建议追加在错误信息末尾并写入诊断事件（`connect guide:`）。
- **验证范围**：93 项 Java 核心测试（新增引导规则测试）+ Rust 参考核心 86+1 项通过；已生成 `dist/TingLan-v2.4.1.apk`（487,459 B，SHA-256 `73eed8eb82bac203bd3e06a9127fab95b28fcb18b68b37991564d73f322e2821`，与 Release 资产 digest 一致），签名证书与既往版本一致；引导规则为纯函数已单测覆盖，真实小米连接仍待实体硬件回归。

## 2.4.0 小米连接加固与实验性固件更新（仅 Android）

> 版本 **2.4.0**（versionCode 240）。用户明确要求取消固件只读限制并修复小米连接问题：本轮新增小米实验性 RCSP 固件更新链路与多项小米连接/扫描修复；**真机 OTA 与小米连接仍需实体硬件回归，不能视为已验证**。已发布 [`v2.4.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.0)（release id `501831540`）。

### 小米连接加固（针对“连接不上”）

- **发现阶段**：设备页扫描同时启动经典蓝牙发现与 BLE LE 扫描（25 秒窗口/手动停止同步收尾）；名称读取增加 `EXTRA_NAME` / `getAlias()` 兜底；扫描结果按地址去重并记住分类提示（名称/品牌/是否为小米或第三方/原始 `BluetoothDevice`）。
- **路由提示**：新增 `PodRuntime.rememberScanHint` / `connectWithHint`，`resolveXiaomi` / `resolveThirdPartyBrand` / `connectAfterBond` 均参考扫描提示；解决扫描时名称缺失或配对后 `getName()` 为空导致误走 AirPods AACP 的问题。扫描得到的 `BluetoothDevice` 直接传给 `XiaomiClient` / `ThirdPartyClient`，保留 BLE-only 随机地址类型；BLE-only 设备在系统拒绝经典配对时直接尝试 GATT。
- **传输层回退**：RFCOMM 在 FD2D / XiaoAI / SPP 之后新增非加密 SPP 与固定 RFCOMM 通道 1 回退（小米/杰理耳机常见通道），再回退 BLE GATT AF00；错误信息列出所有尝试路径。
- **BLE GATT 兼容**：Android 13+ 使用 `writeDescriptor(descriptor, value)` 新 API；仅支持 Indicate 的 AF06 使用 `ENABLE_INDICATION_VALUE`；保留 MTU 512 与无响应写节流。
- **链路追踪**：`XiaomiClient` 记录本次连接每一步的结果（设备来源、`rfcomm-fd2d`/`rfcomm-xiaoai`/`rfcomm-spp`/`rfcomm-insecure`/`rfcomm-ch1`/`gatt-af00` 各回退、最终 `transport`、`auth`/`target-info`/`config` 与 GATT 重试路径），最多保留 32 条；连接成功或失败时写入诊断事件，诊断报告新增 `小米链路:` 行（≤600 字）。失败原因不再只有一句汇总文案，可直接看出卡在哪一步。
- **验证范围**：以上路径通过编译、静态检查与模拟器界面回归；因无实体小米耳机，**真实连接是否恢复仍取决于具体型号/ROM/耳机状态，请连接后导出诊断日志反馈**（诊断新增 `数据` 行与 `小米链路` 行）。

### 固件更新（取消只读，小米实验性 RCSP OTA）

- **能力矩阵**：固件不再标记 `READ_ONLY`：小米为 `PENDING / XIAOMI_OTA`，AirPods 与第三方为 `PENDING / OFFICIAL_UPGRADE`；`READ_ONLY` 枚举保留但不再用于固件。首页 / 控制页 / 设备页 / 旧版首页 / 设置帮助中的「只读 / 不下载 / 不刷写」文案同步更新。
- **核心协议**：新增 `core/XiaomiOta`（0xE1 文件标识偏移、0xE2 资格询问、0xE3 进入升级、0xE8 内容大小、0xE5 设备拉取分块、0xE6 校验状态、0xE7 重启），设备驱动式流程（设备拉块、主机按请求窗口回传原始固件字节），带 64 MB 文件上限、30+ 秒空闲/校验超时、E4 失败回退与结果码中文映射。
- **双路径准备固件**：设备页「下载固件」从在线目录条目的 HTTPS 链接下载（64 MB 上限、进度/离线中止、流式 MD5 校验）；「选择文件」通过 SAF 读取本机固件（64 MB 上限、复制到应用缓存、MD5 与当前型号目录条目比对，未匹配时明确警示）。无链接/无 MD5 的离线基线不允许直接下载，但可手动选文件。
- **安全门禁**：仅在小米已连接、非演示模式、双耳电量 ≥30%（或充电中）且已选固件时允许开始；开始前二次确认列出固件名、当前版本、双耳电量、MD5 匹配状态及变砖/不可回滚风险；更新期间禁止切换设备/断开；成功后等待耳机重启并自动重连，由既有固件时间线检测版本变化并待确认；失败时显示原因并尽力发送 E4 退出升级模式。
- **其他品牌**：AirPods / Beats 与 OPPO / 华为 / vivo 仍无公开 rootless 刷写通道，保留版本对照 + 官方 App/系统升级指引与「打开官方 App」入口；不伪造刷写成功。
- **隐私**：`PRIVACY.md` 与「数据与联网」新增第 4 个联网目的地：仅用户主动点击「下载固件」时访问目录条目的 HTTPS 链接，离线模式阻断。

### 验证记录（2.4.0 工作区）

- Java 核心测试 **92 项** 通过（新增 XiaomiOta 解析/MD5/错误码测试）；Rust 参考核心 **86+1 项** 通过；静态门禁通过。
- 临时副本构建 `release` 与 `debug` APK 成功（2.4.0 / versionCode 240，签名证书不变）；已生成 `dist/TingLan-v2.4.0.apk`（487,459 B，SHA-256 `5650c4e96ce7d72502d2917f2b3ef1196bb2c3a3366d16794b5c10d0767617a1`），旧版本 APK 保留不覆盖；已发布 GitHub Release [`v2.4.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.4.0)（release id `501831540`，tag 指向远端提交 `ac6c9b7…`，资产 `TingLan-v2.4.0.apk` 487,459 B，sha256 与上方一致）。
- 模拟器（nwsim35，API 35，debug）验证：小米设备页新固件卡（目录包提示、下载/选择文件、已选固件信息、开始更新/移除按钮、演示模式拒绝写入提示）、本机固件 SAF 选择与未匹配 MD5 警示、已有配置/页面无崩溃；真实小米连接与 OTA 写入因无实体设备**未验证**。

## 2.3.0 听力记录回看与单条管理、诊断补全（仅 Android）

> 版本 **2.3.0**（versionCode 230），在 2.2.x 基础上补齐听力记录详情/单条删除，并扩展脱敏诊断；协议与能力边界不变。已发布 [`v2.3.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.3.0)（release id `501781502`）。

### 本次迭代

- **听力记录详情弹窗**：设置 → 听力自测与记录的每条历史记录现在整行可点（右侧「查看 ›」），打开与 Tide 系统一致的详情弹窗：日期/设备、非医疗徽章、8 段左右耳图、8 段平均值、与上一条记录的中性差值（左/右耳分行）、8 段数值列表、本机/非医疗边界说明。
- **单条删除**：详情弹窗提供「删除这条记录」，经二次确认后只删除当前记录（校验时间戳，避免索引漂移误删）；其余记录与最近一次记录卡片自动刷新；核心新增 `HearingLog.removeAt` 纯函数与边界测试。
- **诊断补全**：开发者诊断报告新增「数据」行：`offline`、`connectRing`、`firmwarePending`、`hearingRecords`、`backupSchema`，便于排查离线/备份/听力记录相关问题；不包含地址或密钥。

### 验证记录（2.3.0 工作区）

- Java 核心测试 **91 项** 通过（新增 removeAt 单条删除/非法索引/空输入测试）；Rust 参考核心 **86+1 项** 通过；静态门禁通过。
- 在临时副本构建 `release` 与 `debug` APK 成功（2.3.0 / versionCode 230，签名证书与 2.1.0 一致）；已生成 `dist/TingLan-v2.3.0.apk`（471,075 B，SHA-256 `af8df51b6229149491d09a7da3f27d81b01244b610ba8a6246d4c82055f857d9`），`dist/TingLan-v2.2.1.apk` 及更早发布包保留未覆盖；已发布 GitHub Release [`v2.3.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.3.0)（tag `v2.3.0` 在远端提交 `801e707c…`，资产 `TingLan-v2.3.0.apk` 471,075 B，sha256 与上方一致）。
- 模拟器（现有 `nwsim35`，API 35，debug 包）在 1.3× 字号下回归：注入两条听力记录 → 打开第二条详情（图、均值、较上一条差值、8 段读数、非医疗说明）→ 删除单条并二次确认 → 仅保留第一条且页面刷新；`adb logcat` 无 `FATAL EXCEPTION`。

## 2.2.1 体验打磨：听力自测视觉统一、数据分层与大字号可读性（仅 Android）

> 版本 **2.2.1**（versionCode 221），2.2.0 的体验打磨版本；不改变协议与能力边界，2.2.0 及更早发布包继续保留。已发布 [`v2.2.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.2.1)（release id `501694583`）。

### 本次打磨

- **听力自测对话框接入 Tide 设计系统**：由系统默认灰色方块按钮改为圆角主/次按钮（44dp 触控高度）、非医疗徽章、说明/进度/状态字阶、结果填充卡片与底部「关闭」；内容可滚动，1.3× 大字号与深色模式不裁切；结果页隐藏已禁用的应答行，仅保留结果与「填入听力图」；关闭时同时停止测试音并清理延时回调。
- **电量详情过期信息更明确**：超过 10 分钟的旧读数在提示「可能已过期」时同时给出上次刷新时刻（来源 · 上次刷新 HH:mm（已 N 分钟未更新 · 可能已过期））。
- **数据与联网分层**：「离线模式」拆为独立卡片（开关 + 说明 + 外部链接提示），「联网目的地」仅保留 3 类目的地，避免开关与说明列表混在一起；演示模式下的「清除电量历史」现在会真正清空演示样本并在页面显示 0 条。
- **可读性细节**：听力记录「较上次变化」按左耳/右耳分两行展示；设备页连接环境去掉重复的「就绪：待开启…」前缀；首页英雄卡副标题在等宽字体缩放 ≥1.25× 时允许 3 行，1.3× 字号下不再截断「固件/充电」信息。

### 验证记录（2.2.1 工作区）

- Java 核心测试 **90 项** 通过；Rust 参考核心 **86+1 项** 通过；静态门禁通过（`Ui.text` 字号 / 圆角 / 动效 / 新界面禁用词检查）。
- 在临时副本构建 `release` 与 `debug` APK 成功（2.2.1 / versionCode 221，签名证书与 2.1.0 一致）；已生成 `dist/TingLan-v2.2.1.apk`（471,075 B，SHA-256 `7d9a36ce6417182db6cd06e2202990daede1c958715c2e082d244613c27672d7`），`dist/TingLan-v2.2.0.apk` 及更早发布包保留未覆盖；已发布 GitHub Release [`v2.2.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.2.1)（tag `v2.2.1` 在远端提交 `900715c4…`，资产 `TingLan-v2.2.1.apk` 471,075 B，sha256 与上方一致）。
- 模拟器（现有 `nwsim35`，API 35，debug 包）在 **1.3× 字号 + 深色模式** 下回归：新版听力自测对话框与完整自测结果页（自动保存、结果卡片、按钮区隐藏）、首页英雄卡 3 行副标题、电量详情过期时间提示（注入 15 分钟旧读数）、数据页离线/联网分层与演示电量历史清除到 0 条、设备页连接环境就绪缺项文案；`adb logcat` 无 `FATAL EXCEPTION`。

## 2.2.0 可信闭环：电量详情、连接环境、固件时间线与本机数据（PH-7，仅 Android）

> 版本 **2.2.0**（versionCode 220），在 2.1.0 基础上补齐 PH-7 的六项闭环；2.1.0 与更早发布包保留在 `dist/`，不覆盖旧产物。2.2.0 已完成 release/debug 构建与模拟器回归，并发布 [`v2.2.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.2.0)（release id `501689185`）。

### 已落地功能

- **BATT-09 电量详情**：新增 `core/BatteryTrend` 与 `ui/BatteryDetailDialog`。首页/控制页读数与趋势入口可打开详情：显示读回来源与时间（未知/过期明确标注，≥10 分钟提示可能已过期）、充电盒单独读取说明、近 6 小时原始样本与近 7 天按小时聚合/最多 48 点趋势、统计值、一次性「刷新一次」与 1.5 秒超时提示，并声明数据仅本机、仅作参考、不作为测量依据。
- **CHECK-08 连接体检与验机卡**：新增 `core/CheckupCard`；设备页新增默认折叠的「本机连接环境」卡：原始 Build 字段（不推断 ROM）、连接通道与原生接入未知边界、`Readiness` 就绪缺项（不含电话权限）与单步跳转、完整 8×17 能力矩阵弹窗、脱敏验机卡（≤400 字、复制/分享）及「记一次连接成功」；`PodRuntime` 记录最近 3 次连接结果（1/0 位串）。
- **FW-11 固件时间线（只读）**：新增 `core/FirmwareTimeline`；`PodRuntime` 以 SHA-256 短哈希标识设备，记录已见版本、检测版本变化并等待用户「确认升级完成」（不宣称升级成功），确认后写入最多 10 条本机记录；AirPods/Xiaomi/第三方固件卡与 Beats 信息卡展示三步只读时间线、升级前检查、待确认与清除记录；首页新信息同步提示待确认。仍不下载、不刷写固件。
- **DATA-10 数据与联网**：设置「信任与系统 → 数据与联网」展示本机数据计数、带确认的清除电量历史/耳机档案、JSON 备份导出/导入与离线模式开关。新增 `core/Backup`（schema 1）：备份不含 IRK/ENC、蓝牙地址、完整 MAC、配对档案密钥、组件令牌、更新缓存与固件目录缓存；导入严格校验 schema/类型，仅合并安全设置、本机记录与去地址电量历史，损坏文件不改现有数据。离线模式阻断更新检查/下载（进行中下载暂停）与固件目录请求；列出 3 类联网目的地，与 `PRIVACY.md` 对齐。
- **HEAR-12 听力自测留痕**：设置「个性化 → 听力自测与记录」；`core/HearingLog` 最多保留 10 条（本机），新增 `ui/HearingChartView` 显示 250–8000 Hz 8 段左/右耳图、8 段均值、与上次的中性差值（本次 - 上次，dB HL）、CSV 导出与带确认的清除；完成自测自动保存记录（`HearingTestDialog.Finished`），文案明确非医疗、非苹果官方测试、不可替代医院检查，不出现判定词。
- **开盖弹窗一触即控**：`PopupActivity` 在已连接且能力矩阵允许 NOISE 显示时，于电量下方增加与卡面一致的深色模式条（关闭/降噪/通透/自适应，44dp 触控高度，保留状态标签与无能力隐藏）；点击直接调用 `setListeningMode` 并即时更新选中态。

### 验证记录（2.2.0 工作区）

- Java 核心测试 **90 项** 通过（新增 BatteryTrend / CheckupCard / Backup / FirmwareTimeline / HearingLog）；Rust 参考核心 **86+1 项** 通过（`cargo test --offline`）。
- 在临时副本构建 `release` 与 `debug` APK 成功（2.2.0 / versionCode 220，签名证书与 2.1.0 一致）；已生成 `dist/TingLan-v2.2.0.apk`（471,075 B，SHA-256 `9dba324adfc28cd43dcf37e2d27811b67dc599d9a2f5e281f7d436344016dc27`），`dist/TingLan-v2.1.0.apk` 及更早发布包保留未覆盖；已发布 GitHub Release [`v2.2.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.2.0)（tag `v2.2.0` 在远端提交 `24ffd7cb…`，资产 `TingLan-v2.2.0.apk` 471,075 B，sha256 与上方一致）。
- 静态门禁通过：`Ui.text` 字号均走 `Tokens.SP_*`；`setCornerRadius`/`setDuration` 无常量直写；新界面无「精度/±/误差」及听力判定词；`core/Messages.java` 未改动。
- 模拟器（现有 `nwsim35`，API 35，debug 包）验证：电量详情 6h/7d 切换、刷新 1.5 秒超时提示；设备页连接环境展开/折叠、完整矩阵、验机卡脱敏与 1/1 连接环更新；固件待确认注入→确认→日志→清除；数据页离线开关阻断更新/固件联网、备份导出（无地址/密钥）与导入；听力页空态、图表/差值/CSV 导出/清除确认，并以完整自测流程验证自动保存；弹窗模式条单次点击从「自适应」切到「通透」；`adb logcat` 无 `FATAL EXCEPTION`。

## 2.1.0 产品蜕变：先查后控、潮汐设计系统与可信表面（仅 Android）

> 版本 **2.2.0**（versionCode 220），基于 2.0.2 源码的大幅迭代：`dist/TingLan-v2.1.0.apk` 为 2.1.0 发布产物，保留 `dist/TingLan-v2.0.2.apk` 旧发布包不覆盖；已发布 [`v2.1.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.1.0)。

### 产品卖点与形态

- **对用户最大的卖点**：听澜是 Android 的「耳机层」——**先查后控**：连之前先告诉你，这副耳机配这台手机哪些已验证、哪些待验证、哪些不支持/未知；不支持的开关不出现，未知不假装能用也不显示读数；需要时再显示待验证/模拟器/只读标记。免 root、不登录、无广告，数据只留本机。
- **产品形态**：应用层实现的「原生系统表面集合 + 一个控制台 + 按需解释层」；品牌 × 能力矩阵是唯一事实源，首页、控制页、设备中心、设置、首启、弹窗、通知、组件、磁贴、灵动岛全部复用同一规则。4 Tab（首页/控制/设备/设置）作为过渡保留，是否收敛为 3 入口待用户样稿测试与访谈（PH-R）决定。

### 已落地改造

- **先查后控**：`core/CapabilityMatrix`（6 态 × 8 Family × 17 能力 + 条件 Requirement）、`core/Policy`、`core/BatteryStamp`；`PodRuntime` 三模式电量时间戳与连续读回语义、统一 `batteryStamp()`、三模式 Widget 快照补全 family/modeCapable/batteryAt/source。
- **两项产品决议**：A. 不出现不支持/不存在的开关；UNKNOWN 不出可写控件与读数；待验证/模拟器在运行时能力满足并显式标注后展示；只读固件仅只读信息。B. 真机证据前不对任何 ROM 默认关闭开盖弹窗，统一默认开启、可手动关闭，保留空 `DEVICE_VERIFIED` 接口。
- **信任与状态闭环**：`ui/Readiness` 单一就绪源；电话/通话权限仅在开启头部手势时按需单独申请；重连上限统一 3 次（退避 2–6 秒）；`Page` 刷新失败显示可重试覆盖层；`SettingsPage.key` 纳入 Family 与设备身份，切换设备后 hub 正确重建。
- **潮汐 Tide 设计系统**：`ui/Tokens`（7+1 字阶、6 档间距、5 档圆角、3 档触控高度、动效/触感常量）与 `ui/Motion`（系统关闭动画时全站降级为静态/跳位）；`Ui`、`Page`、自绘组件、MainActivity 外壳与 shape XML 收口；浅/深色关键对比度均 ≥ 4.5；`widget_*.xml` 与 `Ui.text` 字号纳入统一字阶；`BatteryRingView` 12sp 标签、`0.14w` 阈值、零分配绘制与未知电量保护。
- **首页与控制页**：首页改为「此刻」单英雄卡 + 0–1 例外条 + 设备切换 + ≤3 条新信息，能力状态行/待验证/模拟器/只读徽章显式展示；保留 `home.classic` 经典首页回退（debug extra `--ez homeClassic true|false`，默认新版）。控制页分段由 Family 经 `CapabilityMatrix.sectionsFor` 动态生成，按 section id 渲染，Beats/UNKNOWN 不显示假开关/假读数，AIRPODS_OTHER 无空健康段，保留 `onBack` 分段回退。
- **设备/设置/首启/表面**：设备中心当前连接置顶、权限/扫描/体检单源；设置中心重组为「个性化 / 当前耳机 / 信任与系统」，外观页新增主题样板预览；首启三屏改为用户语言与「能做什么/不能做什么」；弹窗 `adAt`/`onNewIntent` 契约、无「精度」文案；通知/低电量/开盖通知/组件/磁贴/灵动岛/顶栏统一读数门禁。
- **语义路由**：`MainActivity` 支持 `--es route home|control|control/<section>|devices|devices/scan|settings|settings/<subpage>`；旧 `--ei tab` 继续兼容。

### 能力矩阵片段

完整矩阵见 `core/CapabilityMatrix.renderMarkdown()`；核心状态摘要：

| Family | 连接通道 | 电量/降噪/查找 | 媒体 | 进阶（心率/听力/ATT） | 固件 |
| --- | --- | --- | --- | --- | --- |
| AirPods Pro 3 | 真机验证（HyperOS 4/Android 17 + Pro 3，README:883） | 电量/降噪/查找 待验证 | 模拟器 | 心率/听力/ATT 待验证，运行时满足条件才出现 | 只读 |
| 其他 AirPods（含 AirPods 4） | 待验证 | 电量/降噪（需 ANC 型号）/查找 待验证 | 模拟器 | 未知（特定型号） | 只读 |
| Beats Powerbeats Pro 2 | 未知 | 电量/降噪/查找 未知 | 模拟器 | BLE 0x180D 心率 待验证 | 未知/只读指引 |
| 其他 Beats | 未知 | 未知 | 模拟器 | 未知 | 未知/只读指引 |
| 小米 / Redmi / POCO | 待验证 | 电量/降噪/触控/贴合/响铃 待验证；弹窗不支持 | 模拟器 | 专属能力按读回字段显示并标待验证 | 只读 |
| OPPO / 华为 / vivo 等第三方 | 待验证 | 电量/设备信息 待验证；降噪/查找/弹窗不支持 | 待验证 | 不支持 | 只读 |
| 手表/手环（预留） | 不支持 | 不支持 | — | — | — |

### 12 处读数入口核对

顶栏状态胶囊、常驻通知正文、低电量提醒（AACP / 小米 / 第三方三路）、开盖通知、首页英雄卡与电量趋势、控制页三路读数与历史、开盖弹窗（独立 `adAt`）、灵动岛、三种桌面组件、快捷设置磁贴——均已走 `CapabilityMatrix.readout/display` 与 `batteryStamp` 门禁。模拟器已验证 Beats/第三方/AirPods 4/AirPods Pro 3 预览的 UI 文本与冷进程快照字段；动态低电量/通知/磁贴/组件触发链路以代码审计与构建门禁为准，未逐一身真机触发。

### 验证记录（当前工作区源码）

- Java 核心测试 **85 项** 通过（含能力矩阵 8×17 不变量、Family.infer、Policy、BatteryStamp）；Rust 参考核心 **86+1 项** 通过（`cargo test --offline`）。
- 在与工作区一致的临时副本构建 `release` 与 `debug` APK 成功（版本 2.1.0 / versionCode 210），签名证书与旧版一致；已生成 `dist/TingLan-v2.1.0.apk`（438,307 B，SHA-256 `8f0b6b2f8b0ceedb026df2eb6b537de819cf4c2e019ddcd4fa7cf29e60953b2b`；保留旧 `dist/TingLan-v2.0.2.apk`），并作为 GitHub Release [`v2.1.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.1.0) 发布。
- 静态门禁通过：全包 `Ui.text` 调用（295 处）字号 ⊆ `{12,13,15,17,24,32,64}`；直接 `setTextSize` 合规；`widget_*.xml` 字号 ⊆ `{12,13,15,17,24,32}`；`setCornerRadius` / `setDuration` 无常量直写；`Typeface.MONOSPACE` 仅允许文件保留；`SettingsPage` 无旧 `openDeviceTab/switchTab`；`HomePage` 旧区块方法与 `⚡`/kicker 清零；`PopupActivity` 无「精度」；`git diff --check` 通过；`core/Messages.java` 未改动。
- 对比度复算：浅色 accent/onAccent 6.21、text3/bg 5.09、text3/fill 4.70；深色 accent/onAccent 7.69、text3/bg 6.45、text3/fill **4.53**（`values-night` 的 `fill` 调整为 `#282829`）。
- 模拟器（现有 `nwsim35`，API 35，debug 包）验证：首启三屏（新文案、无旧 kicker）、`route devices/scan` 冷启动直达设备页且显示权限/扫描入口、新版首页（无旧 2×2 工具格/体验优化/开始前检查）、Beats 控制页仅显示未知说明而无假电量/假开关、AirPods 4 分段仅「常用/信息」且无健康/ATT/助听、设置中心 Beats 不显示「耳机与操作」、弹窗含「待验证」与 `adAt` 来源且无「精度」、`homeClassic true` 回退旧首页；`adb logcat` 无 `FATAL EXCEPTION`。
- 已知样式例外（不静默）：底栏胶囊外内边距保留 6dp 视觉压边，不在 6 档 spacing token 内；双弹窗提示沿用 `Ui.switchItem` 13sp 副文案；`values-night/colors.xml` 的 `dangerOnSoft` 作为保留语义色暂未使用。

### 尚未覆盖 / 后续路线

- **真机 P0 回归未执行**（无实体测试硬件）：所有真机未验证能力（含 AirPods/小米/第三方实际电量、降噪、弹窗、查找、心率、ATT 等）继续标为「待验证/未知」，不得写成已验证。
- **PH-R 用户研究未执行**：未完成 5–8 位目标用户两版首页样稿测试与 10–20 位访谈；按默认保留 4 Tab，主楔子文案未作为已确认对外承诺。
- **版本与发布**：已升版为 2.1.0 / versionCode 210，生成 `dist/TingLan-v2.1.0.apk` 并发布 GitHub Release [`v2.1.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.1.0)。
- **PH-7 路线已在 2.2.0 实现**：电量详情（6 小时/7 天趋势）、连接体检/验机卡、固件时间线、数据与联网/离线开关、听力自测留痕与弹窗模式条，见上方 2.2.0 章节。
- 未完成完整 1.5× 大字号与所有深色/浅色表面截图集；模拟器验证覆盖关键页面与流程，不替代真机验证。

## 2.0.2 可读性、触控与设备页信息架构打磨（仅 Android）

2.0.1 之后的一轮全局可用性打磨，重点是浅色对比度、触控命中、状态反馈与三品牌控制页的卡片重组：

- **可读性与对比度**：浅色主题的绿 / 橙 / 红文字色改为可读的深色值，开关、电池图标与电量圆环改用 `greenFill` / `warnFill` / `dangerFill` 填充色；主题强调色与深色模式前景色按对比度重新校正；`Ui.kv` 在值较长或空间不足时自动改为上下堆叠；`BatteryRingView` 按圆环宽度缩放文字并支持未知电量（`--`）；`SegmentedControl` 自适应字号、40dp 触控高度，通透模式四段标签压缩为 标准 / 人声 / 环境 / 人声+；折叠卡标题最小高度 48dp；设备标题过长时省略。
- **整行触控与授权续接**：开关行整行点击即可切换；设置 / 引导 / 设备的权限与授权行整行可点；权限缺失时从设备页或首页发起扫描 / 查找耳机，授权返回后自动继续（`MainActivity` 权限回调转发至 `PodRuntime.onPermissionsChanged()` 与 `Page.onPermissionResult()`）。
- **连接状态一致性**：连接 / 断开时清理查找耳机瞬态（`clearFindState`），连接后刷新扫描状态；状态胶囊支持显示 0% 电量。
- **控制页重组（AirPods）**：查找耳机上移至降噪模式之后；媒体卡显示当前播放标题；听力保护开关与上限滑杆合并为同一卡片；常用功能与更多功能拆为折叠卡，头部手势后移。
- **控制页重组（小米 / Redmi）**：按 控制 / 音效 / 高级 / 信息 四栏整理——控制页（降噪、媒体、响铃查找、常用开关）、音效页（均衡器、空间音频、虚拟环绕、自适应音效）、高级页（触控、贴合度测试、通话与提示音、提示音折叠卡、运动、高级降噪与语音助手）、信息页（固件与设备信息）。自定义均衡器增加草稿 / 写入中 / 超时状态机：未应用提示、应用与重置写入后等待读回确认并禁用重复提交，15 秒超时恢复为设备值。
- **首页与设置**：首页快捷工具按当前品牌裁剪（AirPods / 小米 / 第三方各自 4 个入口）；体验优化卡可折叠并显示待开启数量；固件卡按钮并排、更新横幅展示下载错误并可重试；首页 / 小米 / 第三方主卡显示错误行。设置中心“权限与保活”归入“应用与系统”，新增“蓝牙与附近设备权限”行，权限摘要纳入蓝牙权限与灵动岛悬浮窗；耳机子页在连接小米 / 第三方时给出对应说明和跳转按钮；修复均衡器预设点选后选中态被旧值覆盖、开发者模式开关未随状态同步的问题。

### 验证（2.0.2）

- `./test.sh`：Java 核心 67 项 + Rust 86+1 全部通过；`./build.sh` 生成 release APK（versionCode 202 / versionName 2.0.2，签名证书不变，可覆盖升级 2.0.1）。
- 模拟器（nwsim35 API 35）验证：全新安装三步引导 → 跳过进入首页；AirPods 演示首页与控制页；小米预览 控制 / 音效 / 高级 / 信息 四栏、折叠卡与固件 / 设备信息卡；第三方预览控制页；设置中心显示版本 v2.0.2 与新的“权限与保活”位置；“使用偏好”子页点击开关行文字区域可整行切换（耳机柄按键控制媒体由开变关）；2.0.2 release 冷启动无崩溃，logcat 无 `FATAL EXCEPTION`。
- 真机回归仍受无硬件限制，未在实体设备上验证。

- 版本 **2.0.2**（versionCode 202），release APK 已发布：[`v2.0.2`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.0.2)，`TingLan-v2.0.2.apk` 380,963 B，SHA-256 `283874518b8d8a621ac3bb2e04fa584323c073fa93e270c10d1ab353f7f8e7cf`。

## 2.0.1 交互细节与状态刷新维护（仅 Android）

2.0.0 整体重构后的第一轮维护，集中在可点区域、状态一致性与细节体验：

- **整行可点**：`Ui.item` 行在启用状态下整行可点击（按钮仍独立响应；禁用态整行不可点），改善设置子页、关于与帮助、首页权限清单、设备中心的触控命中面积。
- **首页 → 查找耳机**：在首页点“查找耳机”启动 BLE 信号探测并跳到控制页后，会自动平滑滚动到“查找耳机”信号强度卡片，不再停在顶部。
- **设置中心摘要实时刷新**：设置页结构 key 纳入通知使用权/通知权限/电池优化与更新状态，授权返回或更新检查完成后，中心页“权限与保活 / 软件更新”摘要立即更新，不再停留在旧文案。
- **媒体控制增强**：开启通知使用权后，首页媒体控制行显示当前播放的标题/歌手（系统 MediaSession）；三枚纯图标按钮补充无障碍 contentDescription。
- **快捷设置磁贴**：第三方耳机连接时不再错误显示/切换 AACP 降噪状态，改为“第三方耳机 · 打开听澜”；AirPods/小米保持点击切换模式，磁贴标题统一为“听澜 · 耳机降噪”。
- **文案修正**：使用指南与扫描错误提示中的“连接页/设备页”统一为新的“设备页/控制页”。

### 验证

- `./test.sh` Java 核心 67 项 + Rust 86+1 全部通过；`./build.sh` 生成 release APK（versionCode 201 / versionName 2.0.1，签名证书不变，可覆盖升级 2.0.0）。
- 模拟器（nwsim35 API 35）验证：首页查找耳机自动滚到信号卡片；设置中心 → 关于与帮助 → 整行点击“使用指南”弹出指南；2.0.1 release 冷启动无崩溃、logcat 无异常。
- 真机回归仍受无硬件限制，未在实体设备上验证。

- 版本 **2.0.1**（versionCode 201），release APK 已发布：[`v2.0.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.0.1)，`TingLan-v2.0.1.apk` 376,867 B，SHA-256 `78d8bfc1f710db1dff01be545c5e0a9b61158f767771ebb653d0c2752068374b`。

## 2.0.0 听澜 App 整体重构：首页控制台、设置中心、首启引导与灵动主题（仅 Android）

针对“页面功能模块和展示太乱、需要 App 端整体重构”的反馈，2.0.0 不再是局部改版，而是重做信息架构、导航壳子、视觉语言与核心业务流程（仅 Android）：

### 1. 全局壳子：4 Tab 与跨页导航

- 底部导航由 3 Tab 调整为 **首页 / 控制 / 设备 / 设置**，对应“看状态 → 调当前耳机 → 管/连设备 → 配应用”的完整用户旅程；`00 / HOME`、`01 / CONTROL`、`02 / DEVICES`、`03 / SETTINGS` 编号体系统一。
- 新增页面级返回栈 `Page.onBack()` 与跨页跳转 `openDeviceTab(index)` / `openSettingsSubpage(id)`：首页快捷入口可直达品牌控制分栏或设置子页，系统返回键在设置子页逐级回退，再回到首页。
- 顶栏协议胶囊仅在开发者模式显示；普通模式只保留品牌标识与状态胶囊（含实时电量），减少技术噪音。

### 2. 新首页控制台（HomePage）

- **活跃设备主卡**：柔和主题渐变 + 呼吸声波底纹 + 圆环电量仪表（`BatteryRingView` / `StageWavesView`），按品牌显示连接状态、佩戴/充电、三路电量胶囊或单电量。
- **一键快捷控制**：AirPods / 小米直接在首页切换降噪模式；支持媒体控制（上一首 / 播放暂停 / 下一首，无通知使用权时提供一键跳转授权）；查找耳机、重命名、全部控制、设备信息。
- **快捷工具 2×2**：控制中心、声音/听力与健康或设备信息、固件与升级（显示当前状态）、设置中心（显示待优化权限数）。
- **电量趋势卡片**：近 6 小时电量曲线（复用 `SparkView`，按设备地址隔离历史）。
- **固件与升级卡片**：AirPods / 小米显示当前/目录版本、检查状态与详情跳转；第三方显示当前固件与升级指引。
- **我的设备**：已配对耳机按品牌徽标展示，可直接连接 / 断开 / 切换，并提示已隔离的手表/手环设备数量；权限缺失时给出授权入口。
- **体验优化卡片**：仅在通知使用权、通知权限、电池优化或悬浮窗缺失时出现，点击直达对应系统设置。
- **应用更新卡片**：发现新版本 / 下载中 / 已下载待安装时在首页顶部提示并可直接下载或安装。
- **未连接首页**：新手引导主卡、4 个能力预览卡、开始前权限检查清单（蓝牙权限、系统蓝牙、通知权限、通知使用权）以及上次耳机重新连接入口。

### 3. 首次启动引导（OnboardingActivity）

- 新安装首次启动进入三步引导：**欢迎（灵动圆环 + 声波）→ 必要权限（逐项状态与一键授权）→ 连接第一副耳机（步骤说明 + 前往设备页 / 先进入首页）**。
- 支持跳过、返回上一步、权限授权后回来自动刷新状态；完成标记写入本机偏好，之后启动直接进入首页。
- “设置 → 关于与帮助 → 新手引导”可随时重看；debug 构建可通过 `--ez onboarding true` 强制进入。

### 4. 设置中心 + 独立子页

- 设置页由长滚动分类改为 **设置中心**：个性化（外观与主题 / 使用偏好）、耳机与设备（耳机与操作 / 权限与保活）、应用（软件更新 / 开发者与诊断 / 关于与帮助），每行带状态摘要与跳转箭头。
- 每个入口打开独立子页，页面顶部提供“‹ 设置”返回与说明；系统返回键先回设置中心，再回首页。
- **外观与主题**新增实时预览卡：切换浅色/深色、6 套主题色、背景样式时立即生效；新增“极光”柔和渐变背景（保留“相册图片”自定义玻璃背景）。低频耳机设置（麦克风与音量、助听与听力、AirPods ATT、均衡器、音调增强、高级控制）默认折叠，状态保留。
- 关于与帮助新增：新手引导回放、使用指南、隐私与数据、许可与合规（TingLan Source-Available License 1.0 + 非关联声明）。
- 权限子页保持 HyperOS / ColorOS / HarmonyOS / OriginOS 厂商入口与通知使用权/通知/电池/悬浮窗/电话权限实时状态；更新子页保留 GitHub Releases 四重校验自更新。

### 5. 设备页（控制）与设备中心（设备）

- **控制页**：标题统一为“控制”，未连接时使用紧凑提示卡；连接后保留固定设备概要 + 品牌分栏（AirPods 控制/健康/信息；小米 控制/音效/高级/信息；第三方 控制/信息），切换分栏加入淡入上移动画。
- 小米设备页支持 **重命名**（本机持久化并尝试同步系统蓝牙别名，同名地址独立保存）；第三方控制页新增“官方 App”快捷卡片；所有 UI 文案去掉配置项/协议术语（仅保留在折叠的高级信息与诊断中）。
- **设备中心**：权限/蓝牙正常时收起状态大卡，改为轻量“蓝牙已就绪”状态行；设备行使用品牌徽标（A / 米 / O / 华 / V / ♪ / 表）+ 名称 + 品牌/系统连接状态；扫描区使用全宽主按钮，扫描结果按品牌/信号强度排序并以“信号很强/良好/一般/较弱”展示；配对模式说明收进弹窗；手表/手环明确标记“预留”。

### 6. 灵动视觉与主题

- 全局点击加入轻微按压缩放 + 触感反馈；Tab 切换加入淡入上移过渡；底部 Tab 选中图标弹性放大；分段控件/圆环电量/声波底纹带轻量动画。
- 卡片加入细腻阴影与 20–26dp 圆角；首页主卡使用随主题色变化的渐变与声波；深色模式适配全部新页面（设备卡、设置中心、新手引导、实时预览）。
- 启动图标更新为“耳机 + 声波”听澜新标识；Aurora（极光）背景与既有晨雾/海洋/暮色并列。

### 7. To-C 功能补齐

- **全品牌媒体控制**：AirPods / 小米 / 第三方首页与设备页均可控制手机当前媒体，未授权通知使用权时引导开启。
- **全品牌电量历史**：历史样本按设备地址隔离，AirPods / 小米 / 第三方互不混用（旧版无地址样本仅回退给 AirPods）。
- **小米重命名**、**第三方低电量提醒**（遵循全局低电量阈值，支持恢复重置）、**设备切换**、**单步权限体检**、**应用更新首页提示**、**新手引导回放**全部补齐。
- 保留并整合既有能力：心率/听力/ATT/均衡器/贴合度/查找耳机、桌面小组件、灵动岛悬浮胶囊、快捷设置磁贴、低电量通知、只读固件升级助手、自更新、诊断导出。

### 8. 验证与发布

- `./test.sh`：Java 核心 **67 项** + Rust **86+1 项**全部通过；`./build.sh` 生成 release APK（versionCode 200 / versionName 2.0.0），签名证书保持不变（可覆盖升级 1.0.x）。
- 模拟器（nwsim35 API 35，headless）验证：全新安装进入三步引导并可“前往设备页”；首页未连接/连接 AirPods/小米/OPPO 演示、电量趋势、固件卡片、设备列表、权限优化卡片；控制页品牌分栏与小米重命名；设备中心权限态/已就绪态、品牌徽标行、扫描主按钮；设置中心全部子页、实时主题切换（紫）、极光背景映射、深色模式、返回逐级回退、新手引导重放入口；无崩溃日志。
- 说明：真机（AirPods Pro 3 / 小米 / OPPO / 华为 / vivo）回归仍受硬件条件限制，尚未在真机验证蓝牙链路与系统安装器；模拟器验证不代表真机结论。
- 版本 **2.0.0**（versionCode 200），release APK 已发布：[`v2.0.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v2.0.0)，`TingLan-v2.0.0.apk` 376,867 B，SHA-256 `ef11f9d1205127072f5f1fd5b6cd60111b4194c59a4c65e49feed78868b77ca3`。

## 1.0.3 功能板块再重构：品牌内分栏 + 设置分类（仅 Android）

继续只维护 Android 版本，对功能布局做第二轮结构重构，把“长滚动页”改为“顶部固定设备概要 + 页内分栏”，减少寻找成本：

### 设备页：固定概要 + 分品牌内部分栏

- 连接后设备概要卡固定在顶部（名称/固件/电量/佩戴状态 + 刷新/重命名），其下新增分段控制器，切换分栏时自动回到顶部：
  - **AirPods：控制 / 健康 / 信息**
    - 控制：降噪模式、功能开关、听力保护、头部手势、查找耳机
    - 健康：心率监测（专用视图，不再默认折叠）
    - 信息：固件更新、多设备与音频源、设备信息、电量历史
  - **小米 / Redmi：控制 / 音效 / 高级 / 信息**
    - 控制：降噪模式与等级、常用开关（设备上报）、查找耳机
    - 音效：均衡器预设、自定义均衡器、场景渲染、空间音频模式、通勤沉浸、空间音频位域、个性化空间音频
    - 高级：通话与提示音（长按循环/自动接听延时/连续对话时长/提示音音量/充电盒提示音）、泳池长度、触控设置、耳塞贴合度测试
    - 信息：**固件更新** + 新增「设备信息」卡（名称/协议/VID:PID/固件/序列号/蓝牙地址）
  - **第三方耳机：控制 / 信息**
    - 控制：媒体控制（上一首/播放暂停/下一首）、通用 BLE 心率
    - 信息：设备信息（含 0x2A28/0x2A23/0x2A50）、固件与升级、兼容范围与能力边界
- 未连接时只显示简洁的未连接引导卡，不再显示空电量/空心率等半残卡片；切换 AirPods/小米/第三方设备时自动回到「控制」分栏。

### 设置页：通用 / 耳机 / 权限 分类

- 顶部增加分段控制器：
  - **通用**：外观、本应用行为、软件更新、开发者、关于
  - **耳机**（仅连接 AirPods 时出现）：全部 AirPods 专属控制（按键/长按循环/连接与通话/数码旋钮/麦克风/助听与听力/ATT/均衡器/音调/高级控制）
  - **权限**：厂商权限与保活入口（HyperOS/ColorOS/HarmonyOS/OriginOS 适配）
- 切换分类回到顶部；未连接 AirPods 时仅显示通用/权限，不再把耳机控制混入通用设置长列表。

### 其它细节

- 顶栏状态胶囊显示当前电量：`已连接 · 88%`（AirPods 取最低电量/小米取 L/R/盒最低/第三方取电量）。
- 连接页「系统与协议」卡改为默认折叠，进一步突出配对列表与扫描操作。
- 验证：Java 67 项 + Rust 86+1 通过；模拟器（nwsim35 API35）逐项验证 AirPods 控制/健康/信息、小米 控制/音效/高级/信息、第三方 控制/信息、设置 通用/耳机/权限 分类切换与连接页，无崩溃。
- 版本 **1.0.3**（versionCode 103），release APK 已发布：[`v1.0.3`](https://github.com/shiliu-coder/tinglan/releases/tag/v1.0.3)，`TingLan-v1.0.3.apk` 335,084 B，SHA-256 `6f26d2ae9cb8944f4b1fcdb5d0ff99d24580933c7854552789eca4066c28dcc0`。

## 1.0.2 蓝牙耳机模块细化与设备中枢前置铺垫（仅 Android）

在 1.0.1 布局重构基础上，只维护 Android 版本，继续迭代耳机管理模块并为后续手表/自有硬件做最小前置铺垫（不引入手表 UI，避免功能发散）：

### 耳机管理迭代

- **第三方耳机标准 BLE 信息增强**：`ThirdPartyClient` 在 0x180F 电量、0x180A 厂商/型号/固件/序列号之外，可选读取标准 Device Information 特征：Software Revision `0x2A28`、System ID `0x2A23`、PnP ID `0x2A50`；设备存在才展示，第三方设备页“设备信息”新增对应行；状态快照扩展 `softwareRevision/systemId/pnpId`，页面 key 纳入这些字段。
- **第三方耳机周期刷新**：连接成功且 BLE 通道存活时每 60 秒自动读取一次电量（`PodRuntime.scheduleThirdPartyPoll`，`ThirdPartyClient.refreshBattery` 读队列串行化 + `reading` volatile），兼容不主动通知电量变化的固件；断开/切换设备/退出演示时停止轮询。
- **保持 1.0.1 布局与媒体控制**：第三方页“媒体控制”（上一首/播放暂停/下一首）、紧凑固件助手与官方 App 跳转保持不变；设备信息支持更多标准字段。

### 设备中枢前置铺垫（为 Watch S3 / 自有硬件）

- 新增 `core/DeviceProfiles.java`：统一 `Kind`（AIRPODS / XIAOMI_BUDS / THIRD_PARTY_BUDS / WATCH / OWN_DEVICE / OTHER）与 `Transport`、展示标签、`connectHint`、`futureNote`；`isWatchLike` 识别 watch / smart band / miband / 红米手环 / 手表 / 手环等名称，并让手表/手环优先于品牌耳机分类。
- `PodRuntime.DeviceEntry` 增加 `kind`；`bondedDevices` 不再把 “Xiaomi Watch / HUAWEI WATCH / Mi Band” 标成耳机；连接解析（`resolveXiaomi` / `resolveThirdPartyBrand`）与 `connect()` 拒绝手表目标并提示“当前版本专注蓝牙耳机管理，设备中枢将在后续版本接入”，避免误走 AACP/RCSP/第三方 BLE 耳机协议。
- 连接页主列表只收耳机 kind；手表/手环仅出现在“显示其他设备”中，按钮置为「预留」不可连接；系统与协议卡片注明“手表/手环等 BLE 设备已识别并隔离”。
- 该 Profile 表即后续接入 **Vela QuickApp 手表互联**（Watch S3）与**自有硬件 GATT 协议/OTA** 的挂载点；本轮不实现手表 UI、不引入额外跨端依赖。

### 验证

- Java 核心测试 **67 项**（新增 DeviceProfiles 分类/预留/传输类型 20+ 断言）+ Rust 86+1 通过。
- 模拟器（nwsim35 API35）验证第三方演示页显示 Software Revision / System ID / PnP ID、周期轮询回调无崩溃；耳机页面与 1.0.1 布局保持一致。
- 版本 **1.0.2**（versionCode 102），release APK 已发布：[`v1.0.2`](https://github.com/shiliu-coder/tinglan/releases/tag/v1.0.2)，`TingLan-v1.0.2.apk` 335,084 B，SHA-256 `f5387b7c1a309eeacd8f586373d17707f5b79080917fdce69c2eb39f17180a82`。

## 1.0.1 页面布局重构与交互打磨（仅 Android）

针对“现有板块布局不合理”的整体评估，只维护 Android 版本，1.0.1（versionCode 101）做以下信息架构与细节调整：

- **底部导航重排为「设备 / 连接 / 设置」**：设备（查看与控制）→ 连接（配对与列表）→ 设置（配置），符合先连接再配置的心智模型；kicker 同步为 `01 / DEVICE`、`02 / CONNECT`、`03 / SETTINGS`，连接页权限刷新 index 同步修正。
- **AirPods 设备页重排**：
  - 顶部设备卡新增「刷新状态」快捷按钮（与「重命名」放同一行，避免挤压设备名）；
  - 顺序调整为：设备卡 → 降噪模式（最高频）→ 功能开关 → **固件更新**（从页面底部上移）→ 条件高级项（听力保护 / 头部手势 / 多设备与音频源）→ 设备信息 → **心率监测（未启用时折叠，启用后展开）** → 电量历史 → 查找耳机；
  - 移除与设置页重复的「本应用行为」卡片（入耳自动播放仍在设置页，刷新移到设备卡）。
- **小米设备页分组折叠**：首屏只保留高频项（电量/佩戴 → 降噪模式与等级 → 均衡器预设 → 常用开关 → 固件更新）；自定义均衡器、空间音频与音效（场景/空间音频模式/通勤沉浸/配置 29/个性化 HRTF/泳池长度）、通话与提示音（长按循环/自动接听延时/连续对话时长/提示音音量/充电盒提示音）、触控设置、耳塞贴合度测试收进可展开卡片，展开状态在页面重建后保留；页面从二十多张平铺卡片收敛为少量主卡片，查找耳机保留在底部。
- **第三方耳机页（OPPO/华为/vivo 等）**：新增「媒体控制」卡片（上一首 / 播放暂停 / 下一首，经系统 MediaController，需通知使用权）；固件卡片改为紧凑摘要（当前固件/来源/不下载不刷写声明）+「详情 / 升级指引」弹窗 +「打开官方 App」，不再把长检查清单直接铺在页面；设备信息与通用 BLE 心率保持不变。
- **连接页拆分**：由一张大卡片拆为「连接状态」（蓝牙权限/蓝牙开关/连接中/错误）→「已配对耳机」（列表 + 显示其他设备 + 简短提示）→「添加新耳机」（扫描按钮置顶，找到的设备与配对提示紧随其后，长品牌配对指引降为底部小字）→「系统与协议」。
- **设置页重排**：由“权限引导占满首屏”改为「外观 → 本应用行为 → 耳机专属控制（连接 AirPods 时）→ 权限与保活 → 软件更新 → 开发者 → 关于」；移除原「调试」重复卡片，数据包日志统一收进「开发者」卡片（始终可见），最近诊断事件仅在开发者模式显示。
- **通用可折叠卡片**：新增 `Page.addCollapsibleCard`（无内容时整个卡片隐藏、展开状态记录在页面 Map 中、折叠时控件仍存在可正常 bind），修复初版折叠后残留空白卡片条的问题。
- **验证**：Java 66 项 + Rust 86+1 继续通过；模拟器（nwsim35 API35）验证 AirPods / 小米 / 第三方演示页、连接页、设置页新布局与折叠/展开、媒体按钮点击、无崩溃；release APK 重建并作为 GitHub Release [`v1.0.1`](https://github.com/shiliu-coder/tinglan/releases/tag/v1.0.1) 发布（`TingLan-v1.0.1.apk` 330,988 B，SHA-256 `a55b2d8dd6fddb2b25185005514397ddbb862b52d34629516f298c9067690cef`，可被 1.0.0 的自更新链路发现）。

## 1.0.0 听澜：多品牌、自更新、极客壳子与合规加固

### 1. 品牌重命名与仓库

- 应用显示名 / 通知 / 磁贴 / 桌面组件 / 文档 / 仓库统一更名为 **听澜 / TingLan**；版本 **1.0.0**（versionCode 100）。
- 为保留 0.9.x → 1.0.0 的覆盖升级与数据连续性，Android applicationId 仍为 `com.podbridge.app`，
  签名证书保持不变（`~/.podbridge/release.jks`）；内部类名/偏好文件名保留历史命名，不影响用户界面。
- `LICENSE` 采用自定义 source-available 协议；`LICENSE-APACHE-2.0.txt` 保留 Apache 2.0 原文。

### 2. OPPO / 华为 / vivo 与第三方耳机支持

- 品牌识别 `core/Brands.java`：Apple（AirPods/Beats/Powerbeats）、Xiaomi/Redmi/POCO、OPPO/OnePlus/realme/Enco、
  HUAWEI/HONOR/FreeBuds、vivo/iQOO（含中文名称）以及 OTHER。
- 新增 `ThirdPartyClient`：对已配对第三方耳机建立标准 BLE GATT（0x180F Battery `0x2A19` +
  0x180A Device Information `0x2A29` 厂商 / `0x2A24` 型号 / `0x2A26` 固件 / `0x2A25` 序列号），
  串行读队列 + CCCD 通知 + 12 秒超时 + 代次防护；支持断开重连、系统音频仍在时降级保留、重命名尝试写系统蓝牙别名（best effort）。
- `PodRuntime` 新增第三方路由（`thirdPartyMode` / `connectThirdParty` / `ThirdPartyState`）并接入连接页、
  设备页、通知、桌面组件快照、自动重连与演示预览（debug：`--es preview thirdparty`）。设备页显示电量、
  设备信息、固件与升级指引、标准 BLE 能力边界、通用 BLE 心率入口（选择/清除/CSV/Health Connect）。
- 手机系统识别：`isColorOs() / isHarmonyOs() / isOriginOs()`，设置页权限中心按 ColorOS / HarmonyOS /
  OriginOS 显示自启动、后台运行/应用启动管理、权限管理等入口（`MainActivity.openPage` 按厂商组件依次尝试，失败回退应用详情）。
- **兼容与合规边界**：OPPO/华为/vivo 的私有 ANC/通透/EQ/多点/佩戴协议未公开，社区实现多来自反编译且
  参考仓库为 GPL/AGPL/无许可证；本应用**不实现私有通道写入、不绕过认证/加密**，只做系统音频 + 标准 BLE。
  调研记录与法律理由见 `LEGAL.md` 第 4 节。

### 3. GitHub 云端自动更新（`AppUpdater`）

- 元数据：`https://api.github.com/repos/shiliu-coder/tinglan/releases/latest`（HTTPS，响应上限 512KB）。
- 版本比较：`core/UpdateFeed` 解析 `tag_name` / `assets[]`，按点分数字比较；自动忽略 debug APK 与预发布后缀。
- 发现新版本后：默认仅 Wi-Fi 自动下载（可在设置关闭自动检查 / 自动下载 / 仅 Wi-Fi）；应用内单线程 HTTPS 流式下载
  到应用专属外部目录 `Download/tinglan-update.apk`（`.part` 临时文件，实时进度；手动下载允许移动网络）。
  未使用系统 DownloadManager，因为其要求网络被标记 VALIDATED（离线/模拟器网络会永久 pending），且自研流式下载可完全掌控进度与校验。
- 安装前强制校验：GitHub asset `digest` 的 SHA-256（存在时）、APK 包名、versionCode 必须大于当前版本、
  APK 签名证书 SHA-256 必须与已安装应用证书一致；任一失败拒绝安装并给出原因；拉起安装器前再次复验。
- 校验通过后通过**只读、非导出** ContentProvider `UpdateFileProvider`（仅允许 `tinglan-update.apk`、只读模式、
  临时 URI 授权）把文件交给系统安装器；首次需在系统设置允许“安装未知应用”。
  **Android 安全模型要求用户在系统安装器手动点“安装”，应用不会也无法静默安装。**
- 设置页新增「软件更新（GitHub Releases）」卡片：状态/当前版本/最新版本/更新说明/进度/错误、
  检查更新、下载更新/安装更新/授予安装权限按钮、自动检查/自动下载/仅 Wi-Fi 开关。
- Debug 测试：`--es updateFeed http://127.0.0.1:8765/latest.json`（仅 debuggable 生效；`network_security_config`
  仅放行 127.0.0.1 / localhost / 10.0.2.2 明文，生产 HTTPS-only）。
- 前提：仓库与 Release 必须公开（私有仓库匿名 API 返回 404；应用不内嵌任何 token）。

### 4. 固件更新功能：深度调研后的“只读升级助手”

- 完整调研见 `FIRMWARE_RESEARCH.md`（Apple UARP/AACP、小米 RCSP 0xE1–E7 + AUTH_CHECK、OPPO OPO/Free4 OTA、华为 SPP service 0x09、
  vivo GAIA/VIPC BES TOTA 可行性矩阵与技术/法律依据）：没有厂商授权、可恢复、可公开验证的 rootless 刷写路径；第三方刷写工具
  （如 MiBudsM8）明确提示跨区不可逆、错误固件可永久损坏设备，且固件受版权保护、社区 MD5 不等于厂商签名。
- 因此 1.0.0 将固件功能打磨为 **只读 Firmware Update Assistant**：
  - 固件目录增强：`Firmware.XiaomiEntry` 解析 MiBudsM8 表格的版本 / 链接 / 区域 / MD5（链接做相对路径解析与
    `..` 路径拒绝、MD5 格式校验），缓存到 prefs；`matchingXiaomi()` 供目录条目展示。
  - 设备页固件卡片新增「固件详情」「升级指引」（小米另加「打开小米耳机」）；第三方设备页内嵌完整升级清单与「打开官方 App」。
  - 详情展示当前/目录版本、区域、来源与最后检查时间；**不展示下载链接、不复制链接、不下载、不解压、不刷写固件**。
  - 升级指引提供通用检查清单（型号/区域、电量 ≥50%、双耳入盒、官方 App 前台、勿断连/清后台、第三方耳机先断开本应用、官方 App 通常不可回滚）与各品牌官方升级路径。
  - 一键跳转官方 App：小米 `com.mi.earphone`、OPPO `com.heytap.headset` / `com.oplus.melody`、华为 `com.huawei.smartaudio` / `com.huawei.smarthome`、vivo `com.vivo.vivotws`；未安装时提示。
  - AirPods：只显示 Apple 官方支持页链接与“由系统自动推送、安卓无手动刷写通道”的说明。
- 未实现真机 OTA 刷写是**刻意的安全/合规决策**，不是遗漏；详见 `LEGAL.md` 与本节调研依据。

### 5. Apple × 极客风壳子 UI

- 顶栏：左侧品牌徽标（◆ 听澜，跟随主题色）、居中折叠标题、右侧协议胶囊（`AACP` / `RCSP` / `BLE·GATT` / `DEMO`）+ 状态胶囊（已连接/连接中/未连接）。
- 大标题上方增加等宽字距 kicker（`01 / DEVICE`、`02 / SETTINGS`、`03 / CONNECT`），保持 Apple 大标题层级。
- 底部悬浮玻璃 Tab：选中项使用主题色半透明胶囊高亮 + 涟漪 + 触感反馈；未选中为灰色。
- 开发者模式开启时顶栏下方显示等宽遥测条（`LINK:UP · AACP/L2CAP · L:92% R:88% C:45% · FW:9B47 · HR:72bpm · DEV:ON`），
  按 AirPods / 小米 / 第三方 / 心率动态生成；关闭开发者模式即隐藏，不干扰普通界面。
- 外观、背景渐变/相册玻璃卡片、深浅主题与 6 主题色保持原有行为并适配新配色。

### 6. 开发者模式与诊断日志

- 设置页新增「开发者」卡片：开发者模式开关、导出诊断日志、开发者模式下可查看「最近诊断事件」与「数据包日志」。
- `PodRuntime` 增加内存诊断环形缓冲（240 条，时间戳 + 关键事件：连接/断开/失败、L2CAP open、小米 ready/closed、
  第三方 GATT/电量/不可用/关闭、固件检查、更新检查/下载/校验/安装），不持久化、不上传。
- `Diag.collect` 生成诊断报告：版本/设备/ROM、运行模式与状态、AirPods/Xiaomi/第三方/ATT/心率/固件/更新状态、
  最近事件、崩溃记录（`crash.txt`）、最近 300 条协议帧。**蓝牙地址中间位与序列号中间字符自动脱敏；绝不含 IRK/ENC/签名密钥/token**。
- 导出后自动复制到剪贴板并打开系统分享面板（ACTION_SEND text/plain），便于直接发给开发者定位问题。

### 7. 安全与渗透性加固

- 生产网络仅 HTTPS：新增 `res/xml/network_security_config.xml` + `usesCleartextTraffic="false"`；仅 debug 测试允许回环明文。
- 自更新四重校验（SHA-256 / 包名 / versionCode / 签名证书）与下载域名白名单；不内嵌 GitHub token。
- 桌面组件自定义动作（`WIDGET_CYCLE` / `WIDGET_REFRESH`）增加每安装随机 128-bit token 校验：
  组件 provider 因 AppWidgetManager 必须导出，此前任意应用可伪造广播触发切换/刷新，现已拒绝无 token 广播。
- 导出组件复核：`MainActivity`（launcher、debug extras 仅 debuggable 生效）、`BootReceiver`（校验 action）、
  3 个 widget provider（新增 token 校验）、`PodNotificationListener` / `PodTileService`（平台 BIND 权限）、
  `ViewPermissionUsageActivity`（系统 START_VIEW_PERMISSION_USAGE 权限）；`PopupActivity`、`PodService` 不导出。
- `allowBackup="false"`；`PendingIntent` 全部 `FLAG_IMMUTABLE`；无 WebView / JS 桥 / 动态代码加载 / exec；
  新增 `REQUEST_INSTALL_PACKAGES` 仅用于自更新，`ACCESS_NETWORK_STATE` 用于网络判断。
- 诊断导出脱敏；`PRIVACY.md` 逐项列出权限与网络端点；`SECURITY.md` 提供私密漏洞报告流程与安全模型。
- 修复/保留：小米/第三方 BLE 回调代次校验、GATT 读队列串行化、12 秒超时、关闭时幂等。

### 8. 测试与验证

- Java 协议核心测试 **66 项**（新增 Brands 品牌识别 20+ 断言、MiniJson 解析与畸形输入拒绝、UpdateFeed 版本/资产/digest、
  固件链接/区域/MD5 解析与路径穿越拒绝）；Rust 参考核心保持 86+1 通过。
- 模拟器回归（Android 15 / API 35，debug）：第三方 OPPO 页（BLE·GATT 胶囊、电量 76%、设备信息、只读固件升级指引）、
  AirPods 演示页（DEMO/AACP 遥测、电量历史）、小米演示页（RCSP 遥测、固件卡片三按钮、固件详情弹窗无下载链接）、
  设置页权限中心/更新卡片、开发者模式开关→遥测条与最近诊断事件/导出、无崩溃。
- 自更新全链路模拟器实测（本地 mock GitHub feed）：发现 v1.0.1 → 应用内流式下载 → SHA-256 与签名校验通过 →
  系统安装器弹窗“听澜 是否更新此应用” → 点 UPDATE 后实际安装为 versionCode 101 / versionName 1.0.1 → 回装 1.0.0（-d）。
  另用篡改 SHA-256 的 v1.0.2 feed 验证被拒绝（`update.ready=false`）。
- **真机限制**：当前环境无 AirPods Pro 3 / 小米 / OPPO / 华为 / vivo 真机连接，真实蓝牙/L2CAP/RCSP/GATT 通道、
  第三方耳机 BLE 服务可用性、真机安装更新仍需在实体设备上回归验证。
- **发布**：GitHub Release [`v1.0.0`](https://github.com/shiliu-coder/tinglan/releases/tag/v1.0.0) 已上传 `TingLan-v1.0.0.apk`
  （326,892 bytes，SHA-256 `37d1d11cfbe9e3e318d6c8b00e1fa7c62eb52227e3429800683d2fe1e45844fa`），与 GitHub asset digest 一致。
- **Flutter 多端实验（已停止并清理，2026-12-29）**：本地 Flutter SDK、`~/Desktop/tinglan_flutter`、pub/Dart 缓存共约 4.6 GB 已按确认移除；GitHub 实验仓库 `shiliu-coder/tinglan-flutter` 已转为私有并归档（只读保留历史）。后续只维护 Android 原生版本。


## 0.9.14 小米充电盒提示音音量（配置项 115/116）

- **解析配置项 115**：按四元组 `[kind, sound, volume, steps]` 解析（kind 0 开盖、1 合盖、2 充电），校验类型范围、档位数 ≥1、音量 < 档位数、同类型不重复，畸形/截断输入返回 null。
- **设备页「充电盒提示音」卡片**：对设备上报的类型各显示一个 0 到 `steps-1` 的音量滑块；调整后写配置项 116 `[1, kind, volume]`，重新读取 115 并校验对应 kind 音量，不一致时回退设备读回值并提示；滑块拖动期间不被轮询覆盖。配置 114 的音效 ID 列表与更换音效（116 `[0, kind, sound]`）暂未提供界面。
- **配置读取**：`ALL_CONFIG_IDS` 扩至 32 项（新增 115）；演示状态为 3 类各 5 档、当前音量 2。
- **测试与验证**：Java 62 项（新增 115 解析/非法输入拒绝、116 写入值、类型名称与配置 ID 完整性检查）+ Rust 86+1 通过；模拟器验证演示页「充电盒提示音」三滑块（0–4）渲染，拖动开盖音量 2→4 成功，无崩溃。真机回归仍待硬件连接。
- 版本 0.9.14（versionCode 32）。

## 0.9.13 小米语音助手唤醒与连续对话时长（配置项 122/123）

- **语音助手唤醒（配置项 122）**：加入小米高级开关列表（0/1 写入并读回校验）。
- **连续对话时长（配置项 123）**：设备上报时显示 10 秒 / 20 秒 / 30 秒选择，写入索引 0/1/2 并读回校验。
- `ALL_CONFIG_IDS` 扩至 31 项（仍带 11 项基线回退）；演示状态默认 唤醒=开、连续对话=20 秒。
- 测试与验证：Java 62 项（新增对话时长编码/非法索引/名称与配置 ID 完整性检查）+ Rust 86+1 通过；模拟器验证小米演示页出现「语音助手唤醒」开关与「连续对话时长」三档选择并切换 30 秒，无崩溃。真机回归仍待硬件连接。
- 版本 0.9.13（versionCode 31）。

## 0.9.12 BLE 心率错误提示与授权拒绝反馈细节

- **拒绝授权反馈**：点击「选择/更换」触发权限请求后，若用户未授予蓝牙扫描/位置权限，原先返回应用后无提示；现在权限回调中会提示「未授予蓝牙扫描/位置权限，无法选择 BLE 心率设备」。
- **服务缺失原因提示**：扫描到并连接了所选/Beats 设备但发现其没有标准心率服务 `0x180D/0x2A37` 时，记录拒绝原因；15 秒超时错误会以「设备未提供标准心率服务 0x180D/0x2A37；未发现所选 BLE 心率设备…」形式同时说明“找到了设备但不兼容”，不再只提示未发现。
- **不支持文案**：心率卡片的不支持提示更新为「需要 AirPods Pro 3、Powerbeats Pro 2，或选择通用 BLE 心率设备」。
- 测试：Java 62 项 + Rust 86+1 通过；真机回归仍待硬件连接。
- 版本 0.9.12（versionCode 30）。

## 0.9.11 BLE 心率设备扫描授权后自动续扫

- **自动续扫**：从心率卡片点「选择」打开 BLE 心率设备列表时，若缺少蓝牙扫描/位置权限，原先授权完成后需要用户再点一次「选择」；现在记录 `pendingBleHrPicker`，在权限回调中确认扫描与位置权限已授予后自动继续启动 BLE 心率设备扫描，用户只需完成一次授权操作。
- 测试：Java 62 项 + Rust 86+1 通过；模拟器撤销扫描/位置权限后点击「选择」走完授权流程，自动进入「扫描 BLE 心率设备」并在 6 秒后显示选择结果对话框，无崩溃。真机回归仍待硬件连接。
- 版本 0.9.11（versionCode 29）。

## 0.9.10 通用 BLE 心率设备选择（标准 0x180D）

- **设备选择器**：`BleHeartRateClient.scanCandidates` 做 6 秒低延迟扫描，收集广播标准 Heart Rate Service `0x180D` 或名称含 Beats/Powerbeats 的外设（按 Beats 优先、RSSI 降序排序）；心率卡片新增「BLE 心率设备」行（默认自动发现 Powerbeats HR，「选择」打开扫描结果列表，可切换为任意标准 BLE 心率设备或恢复自动），选择保存在 prefs `hr.ble.addr` / `hr.ble.name`；缺蓝牙扫描/位置权限时跳转权限请求。
- **连接逻辑**：`BleHeartRateClient.start(listener, preferredAddress, allowGeneric, notFoundMessage)` 支持指定设备地址优先匹配（仅连接所选外设）或通用模式（Beats/Powerbeats 名称或广播 `0x180D` 均可）；仍只订阅 `0x180D/0x2A37`，缺少心率服务的接口记录后继续扫描；超时提示可带所选设备名。
- **脱离耳机会话运行**：选中通用 BLE 心率设备后，`PodRuntime` 不再要求已连接 AirPods/Beats 才允许开启心率：应用启动时若开关已开且已选设备会自动开始 BLE 扫描；AACP 传输断开不会停止通用 BLE 心率；无会话时仍可显示实时 BPM/曲线/统计并导出/同步；清除选择或改选会重启当前监测。
- **UI**：心率卡片显示「当前 BLE 心率设备：<名称> (<地址>)」或「自动（Powerbeats HR / 标准 0x180D）」，提供「选择/更换」与「清除」；提示文案与状态标签按 BLE/光学心率切换（「正在查找 BLE 心率广播…」）。
- **模拟器验证（API 35）**：心率卡片显示 BLE 设备行与「选择」；授予扫描/位置/电话权限后扫描提示与结果对话框正常（无外设时显示“发现 0 个”与自动选项）；注入 `hr.ble.addr/name` 且关闭模拟耳机连接后重启：自动进入「正在查找 BLE 心率广播…」，15 秒超时重试一次后显示「未发现所选 BLE 心率设备（Test HR Strap）：请确认设备已开机并处于心率广播状态」，无崩溃。
- 测试：Java 62 项 + Rust 86+1 全部通过；真机回归仍待硬件连接。
- 版本 0.9.10（versionCode 28）。

## 0.9.9 旧系统加载隔离与心率历史展示细节

- **Health Connect 旧系统类加载隔离**：`PodRuntime.healthConnectAvailable()` 先判断 `Build.VERSION.SDK_INT >= 34` 再调用 `HealthConnectWriter`，确保 Android 13 及以下不会加载含 API 34 类型引用的类；按钮在旧系统直接隐藏，继续保留本地持久化 + CSV 导出。
- **心率“上次记录”展示**：若 `hr.lastAt` 缺失/为 0，只显示「上次记录：N 次采样」不再显示 1970 时间。
- 测试：Java 62 项 + Rust 86+1 通过；模拟器复验心率卡片与 Health Connect 按钮、无崩溃；真机回归仍待硬件连接。
- 版本 0.9.9（versionCode 27）。

## 0.9.8 听力自测应答防重入修复

- **修复双击重复应答**：在`HearingTestDialog`中，用户点「听到了/没听到」后到下一次测试音开始前（250–600 ms 调度间隔）按钮原先仍可点击，快速双击会把同一档测试音提交两次，导致听阈/进度错位。现在提交应答的同一时刻立即锁定「重播/听到了/没听到」并标记播放中，待下一次测试音播放完成后再恢复；同时移除未使用的辅助方法。
- 测试：Java 62 项 + Rust 86+1 通过；模拟器验证听力自测对话框中快速双击「听到了」只推进一次（40→30 dB HL，第 2 次），未跳档；无崩溃。真机回归仍待硬件连接。
- 版本 0.9.8（versionCode 26）。

## 0.9.7 Android 14+ 直接写入 Health Connect（平台 API，无 AndroidX）

- **实现方式**：声明 `android.permission.health.WRITE_HEART_RATE` 与 `ViewPermissionUsageActivity`（`ACTION_VIEW_PERMISSION_USAGE` + `CATEGORY_HEALTH_PERMISSIONS` 隐私说明别名）；通过 `Context.getSystemService(HealthConnectManager.class)` 直接调用 Android 14+ 系统内置 Health Connect，不引入 AndroidX 客户端库。
- **同步行为**：心率卡片在存在样本（当前会话或上次持久化会话）且系统提供 Health Connect 服务时显示「同步到 Health Connect」。首次点击通过标准 `requestPermissions` 弹出 Health Connect 授权页（仅 Heart rate 写入）；授权后自动继续同步。样本按每批最多 500 条拆成 `HeartRateRecord`（`Metadata` + `Device` + 每样本 BPM/时间），调用 `insertRecords`；成功/失败通过 Toast 与 logcat 反馈，常见错误码（权限、频率限制、参数无效）转换为中文提示。
- **降级边界**：Android 13 及以下、或系统未提供 Health Connect 服务时不显示该按钮（保留本地持久化 + CSV 导出）；所有平台 API 调用位于独立 `HealthConnectWriter` 并做 `SDK_INT >= 34` 守卫与异常兜底，旧系统不会加载该类。
- **模拟器实测（API 35）**：`healthconnect` 服务与 Health Connect 控制器存在；点击同步 → 系统授权页选择 Allow all → Heart rate 开关 → Allow，返回应用后 `insertRecords` 成功（logcat：`health connect insert ok records=1`），无崩溃；权限状态在 `dumpsys package` 中为 `granted=true`。
- 测试：Java 62 项 + Rust 86+1 全部通过；真机回归仍待硬件连接。
- 版本 0.9.7（versionCode 25）。

## 0.9.6 应用内听力自测（5 频筛查 → 8 段听力图）

- **听力自测流程（`core/HearingTest` + `HearingTonePlayer` + `HearingTestDialog`）**：在 ATT 助听器听力图区域新增「运行听力自测（应用内筛查）」按钮。依次测左/右耳 500/1000/2000/4000/8000 Hz：手机通过 `AudioTrack` 双声道只播放被测耳的单声道纯音（电平等比映射，10 ms 淡入淡出防爆音），用户点「听到了 / 没听到」；采用简化升降法（起始 40 dB HL，听到降 10、没听到升 5，回升确认或到 0/100 或 16 次上限结束），每频点记录听阈，全部完成后按最近邻/相邻平均插值生成 8 段（250/500/1000/2000/3000/4000/6000/8000 Hz）左右耳听阈。
- **结果写入**：完成后展示实测 5 频与 8 段结果，点「填入听力图」把 8 段数值写入 0x2A 助听器微调稿并同步滑块，再由用户点击「应用助听器微调与听力图」写回耳机（保留原有 Apply + 读回校验流程）。关闭对话框/切页会停止播放。
- **诚实定位**：这是应用内筛查工具，不是苹果官方引导式听力测试、没有经过医疗设备校准，也不提供诊断；界面与 README 均明确提示，仅用于生成可手动修正的听阈并写入助听器听力图。
- **测试**：Java 核心测试 **62 项**（新增 `HearingTest` 全流程状态机：目标听阈模拟、全听到/全听不到边界、8 段插值、完成后响应忽略）+ Rust 86+1 通过；模拟器验证对话框渲染、播放/应答推进、完成后填入听力图并同步滑块、无崩溃。真机回归仍待硬件连接。
- 版本 0.9.6（versionCode 24）。

## 0.9.5 小米降噪等级补全与模式切换刷新修正

- **按模式补全等级选项**：降噪模式支持 均衡 / 轻度 / 深度 / 抗风噪（配置值 0/1/2/4），通透模式支持 标准 / 增强人声 / 增强环境音 / 增强人声+（配置值 0/1/2/3）；写入仍保持 `[mode, level]` 并读回校验，非法/不支持的等级在写入前拒绝。
- **修正模式切换时等级控件不刷新**：设备页结构 key 原先只记录“有降噪模式/有降级等级”的布尔标记，直接 降噪 ↔ 通透 切换时不会重建等级控件，档位名称与取值会沿用旧模式；现在 key 包含实际 `noiseMode`，切换模式即重建对应的 4 档等级控件并正确选中当前读回值。
- 测试：Java 61 项（新增两模式等级数组/名称/索引/合法性校验）+ Rust 86+1 全部通过；模拟器验证 降噪 4 档（含抗风噪）→ 直接切 通透 后标签变为 标准/增强人声/增强环境音/增强人声+ 并选中对应档位、无崩溃。真机回归仍待硬件连接。
- 版本 0.9.5（versionCode 23）。

## 0.9.4 心率会话本地持久化与 CSV 导出

- **上次会话持久化**：每新增 10 个实时心率样本把当前会话（最多保留最近 3600 条，约 1 小时）写入本地 `SharedPreferences`（`hr.last` / `hr.lastAt`）；关闭心率开关前强制保存；应用重启后恢复上次会话样本与保存时间。演示模式不写入磁盘，避免污染真实记录。
- **心率卡片**：未启用或新会话尚无样本时显示「上次记录：N 次采样 · 保存于 MM-dd HH:mm」；新增「导出心率 CSV」按钮（当前会话有样本优先导出当前，否则导出上次会话；无数据时提示）。
- **CSV 导出（SAF，无需存储权限）**：点击后通过系统 `ACTION_CREATE_DOCUMENT` 选择保存位置（默认文件名 `TingLan-heart-rate-yyyyMMdd-HHmmss.csv`，`text/csv`），后台线程写入 UTF-8 文件并 Toast 成功/失败；列：`epoch_ms,time_iso,bpm`（`time_iso` 为本地时区 ISO-8601）。
- **边界说明**：未接入 Health Connect SDK 直接写入（避免引入 AndroidX/额外依赖），以本地持久化 + CSV 导出提供可迁移的运动心率记录；真机实测仍待硬件接入。
- **模拟器验证**：心率演示运行 85+ 样本后点击「导出心率 CSV」，在系统文件选择器保存到 Downloads，校验文件内容为 `epoch_ms,time_iso,bpm` 且 ISO 时间带本地时区偏移；向应用 prefs 注入 3 条上次会话数据并重启，心率卡片恢复显示「上次记录：3 次采样 · 保存于…」并成功导出 3 行 CSV；无崩溃。
- 版本 0.9.4（versionCode 22）。

## 0.9.3 小米自定义均衡器（配置项 55）

- **解析设备报告**：按 `[1, mode, maxDb(0 视为 10), min, id, nameLen, name, bandCount]` + 每段 `[频率 2 字节, 增益 1 字节]` 解析配置项 55 报告；频率字节序按 16–24000 Hz 合理性识别（并原样保留原始字节），增益 0–127 为正、128+n 为 -n；校验长度/段数上限避免畸形数据。
- **设备页「自定义均衡器」卡片**：仅当设备返回有效 55 报告时显示；按报告里的段数与 ±maxDb 生成每段滑块（频点标签来自报告），可调整各段增益；「应用自定义均衡」按 `[1, 10, 1, 1, 1, 0, count]` + 原始频点 + 编码增益写入并重新读取 55 报告，比较各段增益，不一致时提示并显示设备读回值；「重置」写 `[4, 1, 1, 1]` 并读回。拖动期间不被轮询/通知覆盖。
- **配置读取**：`ALL_CONFIG_IDS` 扩至 29 项（新增 55），仍带 11 项基线回退；演示状态提供 5 段（100/500/1000/4000/8000 Hz）自定义均衡报告供界面回归。
- **测试与验证**：Java 61 项（新增自定义均衡报告解析、负增益编码、钳制、错段数/畸形输入拒绝与写回字节校验）+ Rust 86+1 全部通过；模拟器复验设置页 8 段听力图与小米演示页自定义均衡滑块/应用/重置，无崩溃。**真机逐项回归仍待连接 AirPods Pro 3 / 小米或 Redmi / Powerbeats Pro 2 硬件**（`adb devices` 为空）。
- 版本 0.9.3（versionCode 21）。

## 0.9.2 小米空间音频位域、个性化 HRTF 开关与泳池长度

- **空间音频（配置项 29）**：解码 bit0 空间音频、bit1–2 音质偏好（高音质 / 低延迟）、bit3 头部追踪、bit4 虚拟环绕；提供空间音频、头部追踪开关与音质偏好选择，写入时只重建自己管理的位并保留 bit4 及更高位，读回校验。
- **个性化空间音频（配置项 85/87）**：读取 85 是否已创建个人 HRTF 配置文件；已创建时显示「使用个性化空间音频」开关写 87 并读回校验；未创建时显示说明。配置 79/52 的个人 HRTF 测量与创建需要 LC3 解码与小米私有 nativeDetect 算法，本应用明确不伪造该流程。
- **泳池长度（配置项 84）**：设备上报 25 米 / 50 米 / 自定义时显示选择（25 米 / 50 米写入并读回校验；自定义 255 显示提示，选择固定长度会覆盖）。
- **配置读取**：`ALL_CONFIG_IDS` 扩至 28 项，仍带 11 项基线回退；30 秒轮询同步全部状态。演示页补全 29/85/87/84 数据。
- **测试与验证**：Java 61 项（新增空间音频位域编解码/保留位、个性化 HRTF 标志、泳池长度解析校验）+ Rust 86+1 全部通过；模拟器复验小米演示页空间音频位域开关/偏好、个性化空间音频开关、泳池长度卡片与原有卡片，无崩溃。**真机逐项回归仍待连接 AirPods Pro 3 / 小米或 Redmi / Powerbeats Pro 2 硬件**（`adb devices` 为空）。
- 版本 0.9.2（versionCode 20）。

## 0.9.1 听力图（听阈）手动编辑与应用

- **ATT 助听器听力图/听阈（0x2A 载荷）**：在设置页「AirPods 高级音频（ATT）」的助听器微调中新增 8 段 250/500/1000/2000/3000/4000/6000/8000 Hz 左右耳听阈滑块（0–120 dB HL），对应 0x2A 104 字节载荷中左右耳各 8 个 EQ float 位（苹果格式忽略 125/750 Hz）；与现有助听器增益/平衡/音调/对话增强/环境噪声降低/自身语音放大一起通过 `patchHearingAid` 原地写回并读回校验。外部通知或读回更新时会同步滑块，拖动期间不被覆盖。
- **诚实说明**：本应用不执行苹果引导式听力测试/听力学测量，只支持手动调整或按已验证的听力图结果写入听阈；引导式测试本身仍需苹果设备/后续研究。
- 测试与验证：Java 61 项 + Rust 86+1 通过；模拟器复验设置页 8 段滑块渲染、拖动左 250 Hz 到 76、点击「应用助听器微调与听力图」后读回保持且无崩溃。真机回归仍待硬件连接。
- 版本 0.9.1（versionCode 19）。

## 0.9.0 小米扩展配置全量补齐 + 耳塞贴合度测试

在 0.8.2 的基础上继续补齐公开协议文档中已明确的其余小米/Redmi 配置项与贴合度测试，全部采用“仅显示设备上报的项 + 写入后强制读回校验”：

- **场景渲染（配置项 54）**：关闭 / 标准 / 音乐 / 视频 / 游戏 / 有声书（写 `[0]` 或 `[1, mode]`，读回解析校验）。
- **空间音频模式（配置项 104）**：小米空间音频 / Dolby。
- **通勤沉浸（配置项 103）**：关闭 / 飞机 / 地铁 / 高铁；写入前检查配置项 12 双耳佩戴状态，未双耳佩戴时拒绝并提示。
- **自动接听延时（配置项 13）**：关闭 / 5 秒 / 10 秒 / 15 秒 / 始终自动接听（`[on, seconds]`，关闭写 `[0,0]` 且读回按语义判定）。
- **提示音音量（配置项 161）**：仅当设备上报 4 字节 `[current, recommended, maximum, minimum]` 范围时显示滑块，按 min–max 钳制并读回校验；单字节机型不显示滑块。
- **长按降噪循环（配置项 10）**：左右耳分别设置 关闭/降噪/通透 位掩码（至少保留一种）；单侧写入另一侧 `0xFF` 保持不变，读回同步两侧实际值。
- **新增高级开关**：自适应音效 (41)、提示音 (58)、个性化降噪 (59)、可听度自适应 (89)、智能降噪 (102，非零视为开启)，与原有 6 个开关一致走写入+读回校验。
- **耳塞贴合度测试（配置项 60/61/62）**：仅当设备上报 62=1 时显示卡片；点击开始写 60 `[1]`，手机用 `AudioTrack` 播放 80 Hz 低频测试音（`FitTone`，最长 12 秒安全兜底），耳机通过 61 通知 `[left, right]`（1 贴合良好、2 贴合不佳）；收到结果后自动停音、写 60 `[0]` 结束并显示左右耳结果；12 秒超时、手动停止、断线/退出演示都会停音并复位。演示模式 1.8 秒后模拟双耳贴合良好供界面回归。
- **配置读取健壮性**：连接与 30 秒轮询读取全部 23 个配置项（`ALL_CONFIG_IDS`）；若固件拒绝包含未知项的批量请求/返回空，自动回退只读原有 11 项基线配置，避免可选扩展项影响基础连接流程。
- **测试与验证**：Java 核心测试 **61 项**（新增场景/通勤/空间音频/自动接听延时/提示音音量/长按循环/贴合结果编解码与边界校验）+ Rust 86+1 全部通过；模拟器复验小米演示页新卡片全交互（通勤选地铁、左耳循环取消关闭、自动接听选 15 秒、提示音音量滑块 60→83、5 个新开关切换、贴合测试开始/测量中/完成显示贴合良好）、原有降噪/EQ/触控/查找/固件卡片、AirPods 演示页，无崩溃。**真机逐项回归仍待连接 AirPods Pro 3 / 小米或 Redmi / Powerbeats Pro 2 硬件**（`adb devices` 为空）。
- 版本 0.9.0（versionCode 18）。

## 0.8.2 真机回归前第二轮静态审计修复

针对 0.8.0/0.8.1 新增真机链路做并发与协议复核，修复以下会影响实测的问题：

- **Powerbeats BLE 心率扫描被旧 GATT 断连误杀**：跳过无 `0x180D` 的 Beats 音频 BLE 接口时，关闭旧 GATT 触发的 `STATE_DISCONNECTED` 回调会被当成当前连接断开，从而终止重新扫描；现在按当前 GATT 句柄过滤陈旧回调，并忽略已淘汰/已关闭句柄的服务、描述符与通知事件。
- **Powerbeats 身份识别与路径切换**：`heartRateBleDevice` 改为同时识别型号 `A3157`/`A315x` 与名称（用户重命名后仍走 BLE 心率）；`InfoEvent` 到达并确认是 Powerbeats 时，若第一次尝试已进入 AACP/RTBuddy 路径会自动停掉并切到 BLE 心率广播路径。BLE 演示模式也不再显示光学校准进度，直接进入实时 BPM。
- **小米 BLE GATT 初始化竞态**：1.6 秒 MTU 兜底定时器在 Service Discovery 尚未完成时不再提前占用一次性通知订阅标记；发现完成后按“跳过 MTU 请求、直接以 23 字节分片订阅 AF06”继续，避免冷连接较慢时必然卡到 12 秒超时。
- **小米 RFCOMM watchdog 竞态**：连接完成与 6 秒看门狗关闭 socket 改为同一把锁串行化，消除 `connect()` 刚返回瞬间 socket 被误关的窗口；超时按失败处理并继续尝试下一个 UUID。
- **设备主动 NOTIFY_DEVICE_CONFIG (0xF4)**：耳机端按键修改降噪/EQ/触控/查找等状态时，客户端解析变更项并回复成功应答，同时把新配置写入运行时状态、刷新设备页/通知/组件；设备发起的 AUTH_CHECK 在应答后补发 `0x51 01 00` 确认（与协议笔记一致）。
- **降噪等级显示修正**：仅在降噪/通透模式下显示等级（关闭模式隐藏，避免向关闭状态写入等级），并按模式显示 均衡/轻度/深度 与 标准/增强人声/增强环境音。
- 测试与回归：Java 60 项 + Rust 86+1 全部通过；模拟器复验小米演示（降噪三档切换、等级随模式显示/隐藏、通透等级标签、EQ、触控/高级卡片）、Powerbeats BLE 心率演示（直接实时 80 BPM）、AirPods 演示设置页 ATT 分区、无崩溃。**真机逐项回归仍待连接 AirPods Pro 3 / 小米或 Redmi / Powerbeats Pro 2 硬件**（当前环境 `adb devices` 为空）。
- 版本 0.8.2（versionCode 17）。

## 0.8.1 真机回归前静态审查修复

- **ATT 启动时机**：`InfoEvent` 到达时 `state` 副本尚未发布，立即判断机型能力会读到旧状态导致 ATT 通道不启动；改为排队到 `handlePacket` 发布新状态后再检查（另有启动 settle 后的定时兜底）。
- **Powerbeats HR 扫描重试**：扫到 Beats 音频 BLE 接口（无 0x180D 服务）时不再直接失败，记录地址跳过并继续扫描直到找到 “Powerbeats HR” 接口；15 秒总超时内仍有效。
- 测试：Java 60 项 + Rust 86+1 全部通过；模拟器 demo 回归通过；**真机逐项回归仍待连接 AirPods Pro 3 / 小米或 Redmi / Powerbeats Pro 2 硬件**（当前环境 `adb devices` 为空，无法执行）。
- 版本 0.8.1（versionCode 16）。

## 0.8.0 完整能力补齐：Xiaomi BLE GATT 回退、小米高级控制、AirPods ATT 高级音频、Powerbeats BLE 心率

- **小米 BLE-only GATT 回退（`XiaomiClient`）**：RFCOMM 三个串口全部失败（或串口连上但 RCSP 认证/读取静默失败）时自动回退到 BLE GATT
  服务 `AF00`（写 `AF05`、通知 `AF06`，CCCD 订阅），请求 MTU 512 并按 `MTU-3` 分片写入；兼容 `WRITE_TYPE_DEFAULT` 与
  `WRITE_TYPE_NO_RESPONSE`（无响应写按 20ms 节流），完成连接/服务发现/MTU/通知 12 秒初始化超时保护，失败时错误信息同时列出
  RFCOMM 与 GATT 两路原因。
- **小米高级控制（设备上报，配置项写入后强制读回校验）**：自动接听 (3)、双连接 (4)、低延迟/游戏模式 (47)、自适应音量 (72)、
  自动降噪 (37)、虚拟环绕 (36) 开关；降噪等级 (11，[mode, level] 保持当前模式，0–2)；触控设置 (2) 单击/双击/三击/长按 ×
  左/右耳动作循环选择（0 语音/1 播放暂停/2 上一首/3 下一首/4 音量+/5 音量-/6 降噪切换/7 游戏模式/8 无/9 拍照/10 录音/
  11 调音量/12 AI 字幕/13 切歌，写单侧三元组另一侧 `0xFF` 保持不变）；仅显示设备实际返回的配置项，读回不一致/缺失时回退实际值并提示。
  demo 状态包含全部高级项与触控数据供模拟器回归。
- **AirPods ATT 高级音频（`AttClient` + `core/AppleAtt` + 设置页 UI）**：通过经典 L2CAP PSM 31 原始 ATT 通道读写
  handles `0x18` 通透 / `0x1B` 响度保护 / `0x2A` 助听器（CCCD `0x19`/`0x2B` 订阅通知）：
  - 响度保护开关（1 字节 0/1）；
  - 通透模式自定义：100/104 字节小端 float 布局，启用开关、整体放大、左右平衡、对话增强、环境噪声降低、自身语音放大，
    保留设备原始 8 段 EQ；
  - 助听器微调：在设备 104 字节原始结构上原地修改（保留 EQ/曲线与头部字段，写回第 2 字节 0x64），整体增益、左右平衡、
    音调、对话增强、环境噪声降低、自身语音放大；写入后读回校验并显示设备实际值；
  - 仅对支持 HEARING_AID/LOUD_SOUND_REDUCTION 的机型（AirPods Pro 2/3）显示；PSM 31 被系统拒绝时（需要系统把手机识别为
    Apple 设备 / Android 17 适配）显示明确说明与「重试检测」，不伪造成功；demo 状态提供可交互预览。
- **Powerbeats Pro 2 标准 BLE 心率（`core/BleHeartRate` + `BleHeartRateClient`）**：按名称匹配 “Powerbeats HR”/Beats 的 BLE
  广播（不依赖广播里是否带 0x180D UUID），连接 GATT、发现标准心率服务 `0x180D` 与特征 `0x2A37`、订阅通知；解析 flags
  （8/16 位 BPM、接触支持/检测、能量消耗、RR 间期），接入现有心率卡片（BLE 提示与状态文案、自动重试/超时/断开处理），
  与 AirPods Pro 3 的 AACP RTBuddy 路径按设备自动分流；demo 预览 `--ez demo true --es preview blehr`。
- **测试与验证**：Java 核心测试 **60 项**（新增 Apple ATT PDU/通透/助听器编解码、标准 BLE 心率、小米触控/降噪等级及
  畸形输入模糊测试）+ Rust 86+1 全部通过；模拟器验证小米高级控制/触控/降噪等级、AirPods ATT 全部滑块与读回、Powerbeats
  BLE 心率卡片演示、无崩溃。**真机验证仍未进行**（当前环境没有连接 AirPods Pro 3 或小米/Redmi 真机）：ATT 需要系统 Apple
  DID 支持，小米 GATT/高级配置与 Powerbeats HR 广播需真实硬件逐项确认。
- 版本 0.8.0（versionCode 15）。

## 0.7.1 最终稳定版：全量回归与细节打磨

- **开盖弹窗视觉修复**：弹窗卡片由 95% 半透明改为完全不透明（`0xFF1C1C1E`），修复桌面搜索栏/壁纸透过卡片形成“重影文字”的问题。
- **XiaomiClient 竞态修复**：仅允许当前持有 socket 的读线程上报断开/未就绪；修复 FD2D 静默通道失败后切换 SPP 成功时，旧读线程可能误把新连接标为未就绪或触发 spurious onClosed 的竞态。
- **小米运行时加固**：切换到小米模式时停止 AirPods BLE 查找/弹窗扫描；小米演示模式启动时停止心率演示；真正刷新固件时用 `try/finally` 保证 `firmwareBusy` 一定复位；小米设备也纳入低电量提醒（左/右/盒，阈值与恢复逻辑）；连接失败提示明确列出已尝试 FD2D / XiaoAI / SPP 三个通道。
- **崩溃诊断页细节**：启动被兜底拦截时强制白色状态栏/导航栏 + 深色图标，修复白色图标在白底上不可见。
- **权限中心细节**：保留每行原始说明，不再把副标题覆盖成“已开启 / 未开启”导致与按钮重复；状态由按钮（已开启置灰 / 去设置 / 授权）表达。
- **配对/扫描超时保护**：连接页配对等待 60 秒、经典蓝牙发现 25 秒后自动复位状态并提示重试，避免系统不回调时卡在“等待配对/正在扫描”。
- **小米写入读回校验**：降噪模式（配置 11）与 EQ 预设（配置 7）写入后强制读回；设备未返回或读回不一致时回退到实际值并提示失败，避免“表面成功、实际无效”。
- **测试**：新增畸形输入模糊测试（Xiaomi 帧解析/配置/TargetInfo、Apple/Xiaomi 固件解析、版本比较、认证非法输入），Java 核心测试 **57 项** + Rust **86+1** 全部通过。
- **模拟器全量回归**：AirPods 演示三页（模式四档切换、开关、重命名弹窗、固件在线刷新、设置项、主题色/背景、日志弹窗、连接页）；小米演示全控件（降噪三档、6 个 EQ 预设、查找响铃开关、在线固件刷新、设置页 AirPods 专属分区隐藏、连接页设备/断开）；心率演示（校准→实时→关闭→重新开始，持续 2 分钟 125 样本稳定）；开盖弹窗与 3 个组件预览（连接态）；浅色/深色/应用内深色/晨雾渐变/横竖屏旋转；启动崩溃诊断页；全部无崩溃。
- **已知未真机验证项不变**：AirPods 真机上的头部手势/媒体控制/开盖弹窗/Live Updates、心率真实上报、小米/Redmi 真机 RCSP 全链路仍需真机回归；仅 BLE 的 Xiaomi 型号暂不支持 GATT 回退。
- 版本 0.7.1（versionCode 14）。

## 0.7.0 二期基线：小米 / Redmi / POCO 耳机兼容 + 跨来源固件更新识别

- **小米/Redmi/POCO RCSP 控制通道（`XiaomiClient` + `core/XiaomiProtocol` + `core/XiaomiAuth`）**：
  - 传输：经典蓝牙 RFCOMM，按顺序尝试 MIUI 服务 `0000fd2d-…`、XiaoAI `00001101-…8584d01810`、标准 SPP
    `00001101-…00805f9b34fb`；6 秒连接看门狗；读线程按 `FE DC BA | flags | opcode | len u16be | payload | EF`
    重组帧（拆包/粘包/垃圾字节/错误尾帧重同步）。
  - 认证：`AUTH_CHECK (0x50)` 17 字节挑战 → 校验设备返回的 16 字节变换 → `AUTH_SEND_CALC_RESULT (0x51)` 确认；
    自动回应耳机发起的反向挑战。变换为 SAFER+ E21 变体（固定占位地址 `11 22 33 33 22 11`，无需设备密钥），
    用 3 组公开真机捕获向量做单元测试自检。
  - 设备能力：`GET_TARGET_INFO (0x02)` 解析名称、固件版本（nibble 十进制）、VID:PID、左/右/盒三电量与充电状态；
    `GET_CONFIG (0xF3)` 读取配置项 7（EQ 预设）、11（降噪模式/等级）、12（入耳/在盒位图）、39（序列号）；
    30 秒轮询电量/状态；断线沿用 5 次退避自动重连；前台服务通知、桌面组件快照、控制中心磁贴（循环降噪）与
    应用内“连接”路由均已支持小米模式。
  - 设备页「小米耳机（RCSP）」：名称/固件/VID:PID/序列号、三电量与充电、佩戴状态、降噪模式三档
    （`SET_TARGET_INFO` 厂商 TLV `02 04 <mode>` 真正切换 DSP，随后读回配置项 11 校准显示）、常见 EQ 预设芯片
    （配置项 7 写入，机型不支持时显示设备返回状态）、查找耳机响铃/停止（配置项 9）。小米模式下自动隐藏
    AirPods 专属设置分区与自绘灵动岛；连接页默认同时列出 AirPods/Beats 与小米/Redmi/POCO 已配对设备，
    应用内配对后按设备名自动路由到 AACP 或 RCSP。
- **固件更新识别（`core/Firmware` + `core/XiaomiFirmwareData` + 设备页固件卡片）**：
  - Apple 源：解析官方支持页 `support.apple.com/en-us/106340`（AirPods 最新固件列表 HTML），附带 2026-12-28
    内置基线（Pro 3 / AirPods 4 / 5 / Pro 2 为 `9B47`，旧款 `6F21`/`6F25`/`7E108`/`6.8.8`）。
  - 小米源：解析 MiBudsM8 公开固件表（`BurgerZ/MiBudsM8` README），按 `VID:PID` 优先、型号名兜底匹配，
    附带 53 条内置基线（含 Redmi Buds 6 / 6 Pro / 5 系列、Xiaomi Buds 3/4/5/6 等）；点分数字版本号数值比较。
  - 设备页新增「固件更新」卡片：当前固件、目录版本、来源、上次检查时间、已是最新 / 发现可用更新 / 版本不同 /
    暂无目录数据；「检查固件更新」按钮**由用户主动触发**才联网（新增 `INTERNET` 权限，8s/12s 超时与响应大小上限），
    两个源独立容错，失败继续使用缓存或内置基线；不上传任何数据。
- **调试预览**：debug 包 `--ez demo true --es preview xiaomi` 进入 Redmi Buds 6 模拟状态（电量 88/86/54、
  降噪/通透切换、EQ 低音增强、查找响铃切换、固件 1.1.2.6 vs 目录 1.1.7.8 更新提示）。
- **验证**：Java 核心测试 56 项（新增小米认证 3 组硬件向量、帧/解析/TLV/电量、Apple HTML 与小米固件表解析、
  版本比较）+ Rust 86+1 通过；模拟器验证小米设备页全部控件交互、在线刷新 Apple + 小米固件目录并显示来源、
  AirPods 固件卡片、设置页隐藏 AirPods 专属分区、无崩溃。
- **来源与限制**：小米协议事实参考公开逆向资料 `creeperkafasi/redmi-buds-linux`（MIT）、
  `Omega-Destroyer/PairFree` 文档与 `BurgerZ/MiBudsM8` 固件表，Java 实现为独立编写；**尚未在真实小米/Redmi
  耳机上实测**；0.7.0 当时仅实现 RFCOMM 通道（仅 BLE 的型号需 GATT `AF00/AF05/AF06` 回退，尚未实现）；
  小米降噪等级、触控自定义、空间音频、场景渲染、双连接、佩戴自动暂停等高级项未在本期实现（0.8.0 已补 GATT 回退/触控/降噪等级等，0.9.0 已补场景渲染/空间音频模式/通勤沉浸/自动接听延时/提示音音量/长按循环/贴合度测试等）。
- 版本 0.7.0（versionCode 13）。

## 0.6.1 自查修复轮（P0/P1）

- **入耳自动暂停对齐 Apple**：取下任一耳即暂停媒体，放回恢复；双耳都取下后不再自动续播；AirPods Max（头戴检测）放回/戴上恢复。`Session.mediaAction` 改为按入耳数量变化判定，并补齐单耳/头戴测试。
- **修正 AirPods Pro 3 配对指引**：Pro 3 无盒背配对按钮，改为与 AirPods 4/5 相同的“开盖双击盒正面指示灯下方”；连接页与 README 同步。
- **开盖弹窗监听条件修复**：不再要求 AACP 已连接；只要开启开盖弹窗且存在已保存的 16 字节 IRK（当前设备或任一档案），断开/重连期间也启动 BLE 扫描；学到新 IRK 后立即刷新扫描。（断开后若系统回收进程，BLE 弹窗仍会停止，需应用进程存活。）
- **EQ 卡片按设备门控**：仅当设备上报 `0x63` EQ 状态（`State.hasEq`）时显示并允许发送；普通 AirPods 不再出现看似可用实际无效的均衡器；demo 状态同步改为不上报 EQ。
- **Live Updates 改为诚实 best-effort**：移除“HyperOS 4 免审核直接渲染胶囊”的过度注释；`applyLiveUpdate` 返回是否真正安装 ProgressStyle，失败时走普通常驻通知 fallback，不再无条件附加 promoted extra。
- **低电量提醒支持单耳/头戴设备**：`batterySingle`（如 AirPods Max）纳入阈值检查与恢复判定。
- **应用内配对增强**：优先尝试隐藏 `BluetoothAdapter.connectAllEnabledProfiles`，失败再回退 A2DP/Headset proxy；配对后的 AACP 连接由固定 1 次 700ms 改为最多 3 次重试（间隔约 2.6s），手动断开或切换设备会取消重试。
- **权限引导补全**：设置页新增“电话状态与通话权限”实时状态行（头部手势来电接听/挂断），修正悬浮窗/通知使用权说明（不再误写开盖弹窗需要悬浮窗、通知使用权用于自动调音量）。
- **查找耳机错误反馈**：BLE 扫描失败、缺少扫描权限、蓝牙未开启时在信号卡片显示明确原因，不再永远停在“搜索中…”。
- **心率长时监测**：单次会话样本上限由 30 分钟提升到 6 小时（1Hz，内存），避免长时监测后统计/采样数不一致。
- **文案与文档清理**：修正与代码矛盾的 Android 17/L2CAP 段落（真实实现是 hidden classic L2CAP）、连接页/错误提示中的版本与 L2CAP 断言、Pro 3 配对指引、Live Updates 未真机验证标注与已知限制。
- 测试：Java 49 项 + Rust 86+1 全部通过；模拟器验证见下。版本 0.6.1（versionCode 12）。

## 0.6.0 AirPods Pro 3 心率监测（AACP / RTBuddy 闭环）

- **协议调研结论**：AirPods Pro 3 的心率数据**不走标准 BLE GATT 心率服务（0x180D）**，而是复用
  经典蓝牙 L2CAP PSM `0x1001` 上的 AACP 扩展通道：
  1. 启动前若头部手势占用传感器则先停止（等待 220ms）；
  2. 发送 AACP 1.3 服务初始化四帧：service 0 Connect (`00 00 00 00 01 00 03 00 …`)、
     service 0 Capabilities (`04 00 00 00 01 00 00`)、service 4 Connect、service 4 Capabilities；
  3. 等待设备上报的 `HeartRateService` 元数据解析出心率服务 id（最多 1.5s，未发现则回退旧版
     service 19/0x13；被 `HostLibHID` 标记的服务绝不当作心率服务）；
  4. 发送 `HRM_STATE (0x30)` 布尔开启命令，120ms 后发送 0x17 消息族 RTBuddy 流开始帧
     （protobuf：service id + interval 1,000,000µs，序列号从 9059 递增，启动/停止帧字节已单测锁定）；
  5. 以 1Hz 接收 18 字节 SensorDataWX 上报：校验 protobuf 封装、实时日志类型（1/3）、BPM 范围
     （30–220）与合法状态尾字节，拒绝校准/收敛态脏数据；连续 4 个有效样本校准后开始展示实时心率；
  6. 8 秒首样本超时、3.5 秒断流超时：先停止流并用同一 service 发送零周期停止帧，自动重试 1 次，
     仍失败则做一次完整 AACP 重连恢复；仍失败停在可手动重试的错误态，不无限重连；
  7. 摘下双耳自动暂停（发送停止帧），重新佩戴自动恢复；头部手势与心率共用传感器路径，开启心率时
     来电不启动头部手势（心率优先）；退出/断线时清理定时器并停止采集。
- **修改已存在的流式解帧器**：`Frames.StreamDecoder` 识别 RTBuddy 0x17 帧头
  `04 00 04 00 17 00 00 00 10 00` + u16 载荷长度，按真实长度切分（支持逐字节拆分、粘包、未知消息后
  重同步），避免把心率上报误当成 49 字节头部追踪通知而破坏后续帧；其余 AACP 帧路径保持不变。
- **设备页「心率监测」卡片**：开关启用（持久化 `set.heartRate`，重连自动恢复）；实时大号 BPM +
  当前心率区间百分比；校准进度（n/4）、信号/等待/重连/错误状态与「重试」按钮；最近 60 秒平滑曲线；
  本次监测最低/平均/最高 BPM、持续时长与有效采样数；可调最大心率基准（120–240，默认 190，持久化）
  与 6 档心率区间（低于目标 / 恢复 / 耐力 / 节奏 / 阈值 / 峰值）计数与比例条；不支持的已知机型
  显示明确提示且不发起协议请求；数据仅在内存与本地界面展示，不上传。
- **调试与验证**：debug 包支持 `--ez demo true --es preview hr` 一键进入模拟 AirPods Pro 3 心率演示
  （1Hz 合成数据、校准→实时、区间统计）；模拟器已验证浅色/深色、开关起停与重新校准、曲线与统计、
  滑条调整最大心率后区间实时重算、无崩溃。新增 Java 核心测试 6 组（共 49 项）覆盖初始化帧/启停帧
  精确字节、实时上报解析与脏数据拒绝、元数据服务发现与 HostLibHID 排除、区间计算、RTBuddy 流式
  拆包/粘包/重同步、畸形帧模糊输入；Rust 参考核心 86+1 项继续通过。
- 版本 0.6.0（versionCode 11）。

## 0.5.0 应用内扫描配对（免先去系统蓝牙设置）

- **连接页新增「添加新耳机（应用内配对）」**：无需先手动进系统蓝牙设置——
  1. 按页面指引让耳机进入配对模式（含 AirPods 1/2/3、AirPods Pro 1/2 长按盒背按钮；AirPods 4/4 ANC、AirPods Pro 3、AirPods 5 双击盒正面
     指示灯下方；AirPods Max 长按噪声控制按钮；Beats 长按电源/配对按钮）；
  2. 应用内点「扫描附近耳机」启动经典蓝牙发现（`BluetoothAdapter.startDiscovery` + `ACTION_FOUND`
     接收器，AirPods/Beats 优先、按信号排序）；
  3. 点「配对」调用 `BluetoothDevice.createBond()` —— Android 会弹一次系统配对确认框（安全要求，
     免 root 无法跳过），确认后自动通过隐藏 profile 接口（`BluetoothA2dp/BluetoothHeadset.connect`，
     HiddenApiBypass 豁免，失败不影响后续）尝试拉起音频，再 700ms 自动建立 AACP L2CAP 连接并跳到设备页。
- 已配对设备在扫描列表里直接显示「连接」（跳过配对）；扫描/配对状态、错误提示、停止扫描均实时更新；
  页面销毁时自动取消扫描并注销广播接收器。
- 复用扩展后的 `HiddenApi` 工具类（统一管理 BluetoothSocket/Device/A2dp/Headset 的 hidden API 豁免）。
- 模拟器验证：连接页配对卡片与指引渲染、扫描开始/停止/12 秒结束、无崩溃；纯逻辑测试 43 项 + Rust 86+1 通过。
- 版本 0.5.0（versionCode 10）。

## 0.4.0 一期增强：主题/背景管理、灵动岛媒体控制、全系列兼容

- **背景切换**：设置页「外观 → 背景」支持 系统默认 / 晨雾 / 海洋 / 暮色 三种渐变，
  以及「相册图片」通过系统 `ACTION_OPEN_DOCUMENT` 选择本地图片（仅持久化 URI 读取授权，
  不申请存储权限）；自定义背景下卡片自动变为半透明玻璃、标题栏透明露出背景，渐变同时匹配系统栏颜色。
- **主题管理**：外观支持跟随系统 / 浅色 / 深色 + 6 种主题色（系统蓝/青绿/紫色/橙色/粉色/绿色）；
  按钮、芯片、滑条、折线图、信号格、标签栏选中色全部改为运行时动态配色（`Ui.accentColor` + 程序化
  RippleDrawable），切换即时生效并持久化；启动时由 `PodApp` 恢复应用级夜间模式。
- **灵动岛更全面**：展开卡片新增媒体控制（上一首 / 播放暂停 / 下一首，走通知监听 + MediaController）；
  卡片宽度按屏幕宽度自适应；紧凑态显示 `L 92%  R 88%`（单耳/头戴显示 `xx%`），低电量（≤20%）文字变红；
  保留三电量、入耳状态、4 个降噪芯片、点外部/6 秒自动收起、应用前台隐藏。
- **兼容苹果全系列**：新增「高级控制（设备上报）」卡片——除已专用 UI 渲染的控制项外，设备上报的
  任意其他控制 ID（含新固件/Beats/未知机型）都会自动展示，可按 1/2 或 0/1 布尔语义直接开关，
  其他数值只读显示；未知机型/Beats 也会显示头部手势入口（不再仅依赖机型能力表）。
- **修复**：设置页在有可选控制项缺失时（如部分机型没有滑动速度/双击间隔/长按间隔）发生
  `Integer` 自动拆箱 NPE（通过注入真实控制帧在模拟器发现并修复）。
- 模拟器已验证：主题色/背景实时切换、相册图片选择与重启持久化、深浅色持久化、自定义背景玻璃卡片、
  灵动岛展开媒体控制、高级控制卡片显示、无崩溃。
- 版本 0.4.0（versionCode 9）。

## 0.3.0 功能扩展与打磨

- **外观设置**：设置页新增「外观」跟随系统 / 浅色 / 深色（`UiModeManager.setApplicationNightMode`
  应用级夜间模式，立即生效且保留滚动位置，持久化并在进程启动时恢复）。
- **长按循环模式自定义**：设置页新增「长按循环模式」多选芯片，写入 `LISTENING_MODE_CONFIGS (0x1A)`
  bitmask（至少保留一个模式），设备页降噪分段控制器同步禁用未启用模式。
- **多设备与音频源信息**：启动/刷新时请求 `ConnectedDevices (0x2D/0x2E)` 与 `AudioSource (0x0D/0x0E)`，
  设备页新增「多设备与音频源」卡片展示已连接设备 MAC、当前音频源 MAC 与状态（空闲/通话中/播放媒体）。
- **连接页显示系统蓝牙连接状态**：通过 `BluetoothManager.getConnectionState(A2DP/HEADSET/GATT)` 公共 API
  检测每台已配对设备是否已在系统蓝牙连接（已连接优先排序），副标题提示“系统蓝牙已连接 /
  未连接，请先连接”，并在键变化时刷新。
- **EQ 预设**：均衡器新增「平直 / 低音 / 人声 / 高音」预设芯片，一键写入三频草稿并打开 EQ 开关，
  手动拖动滑条自动切换到匹配预设或取消选中。
- **日志对话框新增「复制」**：一键复制崩溃日志 + 数据包日志到剪贴板。
- **灵动岛/组件/协议自查**：延续 0.2.5（安全 BR/EDR L2CAP、未知消息流切分、魔钥容错、PPE 布尔）。
- 版本 0.3.0（versionCode 8）。

## 0.2.5 AirPods Pro 3 协议适配与自查修复

- **流式解帧兼容新固件未知消息**：AirPods Pro 3（9A348 等）会发送 0x4F/0x44/0x54 等新消息，
  旧 `StreamDecoder` 遇到未知类型会吞掉同包后续帧；现改为向后扫描下一个可校验的完整帧边界，
  正确切分「未知/畸形消息 + 后续已知帧」，并避免 0x31 魔钥数量不符时卡死流。
- **魔钥响应容错**：部分 Pro 3 固件 `0x31` 声明 2 个 key 却只回 1 个（如只回 16 字节 IRK），
  旧解析直接失败丢失 IRK；现按已到达条目解析，保留 IRK 供开盖弹窗地址校验使用。
- **听力保护（PPE 0x37）Pro 3 语义**：Pro 3 用普通布尔（1=开 / 0=关），旧代码发送 2 当“关”
  且解析 `toggle()` 需要 1/2；现针对 0x37 发送 1/0 并按 1/0 解析（演示数据同步兼容）。
- **连接页**：错误条改为常驻节点（重连失败后的错误状态变化也能即时显示）；若没有任何名称含
  AirPods/Beats 的已配对设备（耳机被改过名），自动列出全部已配对设备并给出说明。
- **构建**：`build.sh` 在缺少 `hiddenapibypass-6.2.aar` 时自动从 Maven Central 下载到全局 `~/.m2`。
- 测试新增：未知消息+已知消息粘包切分、Pro 3 截断魔钥响应解析、PPE 布尔语义（Java 增至 43 项）。
- 版本 0.2.5（versionCode 7）。

## 0.2.4 AirPods Pro 3 真机连接修复（经典蓝牙安全 L2CAP）

- **根因：用错了公共 API**。`BluetoothDevice.createL2capChannel / createInsecureL2capChannel`
  在 Android 上只创建 **LE CoC（TYPE_L2CAP_LE）** socket，AirPods 的 AACP 控制通道是
  **经典蓝牙 BR/EDR L2CAP PSM 0x1001**，且必须 **auth=true / encrypt=true** 并携带 Apple 服务 UUID
  (`74ec2172-0bad-4d01-8f77-997b2be0722a`)；此前用的 insecure 公共 API 既不是经典蓝牙也不是加密通道，
  在真机上必然连不上。
- **修复**：引入 LSPosed `HiddenApiBypass 6.2`（Apache-2.0，位于全局 `~/.m2` 缓存，仅约 19KB），
  对 `Landroid/bluetooth/BluetoothSocket;` 与 `BluetoothDevice` 申请 hidden API 豁免；运行时枚举
  `BluetoothSocket` 全部构造器，按模板匹配安全构造器（含 Android 17 新增 `BluetoothAdapter` 前缀
  与尾部附加参数的默认值填充），用 `TYPE_L2CAP=3, auth=true, encrypt=true, PSM=0x1001, Apple UUID`
  创建通道；再回退隐藏的 `BluetoothDevice.createL2capSocket(0x1001)`，最后才退回公共 API。
- **移除中途发送 CAPABILITIES_REQUEST**：AirPods Pro 3 在会话中途收到 0x0001 会关闭 L2CAP 流，
  启动 settle 与刷新不再发该请求（UI 也未使用 capabilities 数据）。
- **连接错误可见**：连接页新增红色错误条 + 连接前提示（先在系统蓝牙连接 AirPods / 开盖佩戴）；
  ACL/read failed/超时等错误给出可执行的中文指引。
- 模拟器验证：hidden API 豁免 `true`，成功通过隐藏构造器
  `(int,boolean,boolean,BluetoothDevice,int,ParcelUuid)` 创建安全 BR/EDR socket（旧代码路径无法产生经典蓝牙 socket），
  假地址返回的 ACL 错误被正确展示且进程稳定；41 项 Java + 86+1 项 Rust 测试通过。
- 版本 0.2.4（versionCode 6）。

## 0.2.3 真机启动闪退根因修复

- **根因 1（确定性崩溃）：电量历史缓存返回不可变列表**。`batteryHistory()` 加了缓存后返回
  `Collections.unmodifiableList`，而 `recordBattery()` 直接 `list.add(...)` → 真机任何一次
  收到电量包（包括启动自动连接成功后的第一次电量回应）都会在会话线程抛
  `UnsupportedOperationException`，线程死亡导致整个进程闪退；模拟器演示模式不走 `recordBattery`，
  所以此前未暴露。现改为 `new ArrayList<>(batteryHistory())`，并用调试帧注入在模拟器完整验证。
- **根因 2（确定性崩溃）：前台服务启动/停止竞态**。启动自动连接时 `startForegroundService()`
  已调用，但 L2CAP 快速失败（设备不在旁边 / 非 AirPods / 蓝牙拒绝）后 `handleClosed` 立刻
  `stopService()`，此时 `PodService.onCreate/startForeground()` 尚未执行，Android 直接抛
  `ForegroundServiceDidNotStartInTimeException` 杀进程——与“旧版本保存过设备 → 打开即自动重连 →
  秒退”完全吻合。已在模拟器复现并修复：`PodService` 记录 `starting/foregroundActive/stopPending`，
  停止请求延迟到 `startForeground()` 完成（或超时兜底）后再执行。
- **其他加固**：L2CAP 读流新增 `Frames.StreamDecoder` 按帧重组（读不保证帧对齐，修复分片/粘包丢帧，
  含 Information/HeadTracking 长度）；`Proximity.analyze` 兜底 `Throwable`（AES 异常不再杀死主线程）；
  `Session.ingest` 逐帧兜底并补充畸形输入测试；`MainActivity.onResume/onNewIntent/showTab/刷新/对话框`
  全部异常保护并记入崩溃日志；`PodService`/`Booter`/`Tile`/`NotificationListener`/`PodWidgets`
  全链路 `Throwable` 兜底；SharedPreferences 读取类型容错（旧版本脏数据不再抛 ClassCastException）；
  `PodNotify` 反射失败多级回退到最简通知；权限检查补上定位（`ACCESS_FINE_LOCATION`）。
- 版本 0.2.3（versionCode 5）。

## 0.2.2 真机启动闪退加固

- 新增 `PodApp` 全局异常捕获（崩溃堆栈写入应用文件 + 应用内“数据包日志”对话框可查看/复制）。
- `MainActivity.onCreate` 外层加 `Throwable` 兜底：即使启动阶段抛错也不再闪退，而是显示
  “听澜 启动出错”诊断页（含机型 / Android 版本 / 完整堆栈 / 一键复制日志）。
- 所有 `sessionExec` 任务统一 try/catch Throwable；`Session.ingest` 对畸形/未知帧逐帧兜底，
  真实耳机返回异常数据不会再让进程崩溃；`L2capClient` 连接线程、`BleScanner` 回调、
  `BaseWidgetProvider` 均改为 Throwable 兜底。
- 来电监听从已废弃的 `PhoneStateListener` 迁移到 API 31+ 的 `TelephonyCallback`
  （Android 17 兼容）；`PodNotify` Live Updates 反射失败时回退普通常驻通知；
  系统栏等废弃 API 调用全部改为 `catch Throwable`；`Ui.font` 字重回退。
- 版本 0.2.2（versionCode 4）。

## 0.2.1 代码审查与业务闭环修复

- **通知使用权真正可用**：新增 `PodNotificationListener`（NotificationListenerService），
  媒体控制改走 `MediaSessionManager.getActiveSessions(listener)` → 活跃 `MediaController`
  的 `TransportControls`（现代 Android 第三方应用无法再用 `AudioManager.dispatchMediaKeyEvent`
  注入全局媒体键）；未授权时保留旧回退。设置页“通知使用权”状态改用
  `NotificationManager.isNotificationListenerAccessGranted`，授权后实时变绿。
- **音量闭环**：断开 / 重连 / 关闭会话时自动恢复被对话感知压低的媒体音量，不再卡在 40%。
- **传输与重连闭环**：取消连接时关闭 in-flight L2CAP socket（修复连接线程挂起）；连接前置失败
  （无蓝牙 / 蓝牙关闭 / 无权限）时停止前台服务并清理通知；设备断开后的重连提示会刷新到通知；
  `PodService` 被系统粘性重启时若有已保存设备且开启自动重连则自动重连、否则自停；
  应用被系统回收后重建也执行自动重连；开启“连接时接管音频”立即下发 OwnsConnection；
  来电中开启头部手势立即开始检测。
- **查找耳机修复**：断线状态点“开始”后界面切换为信号卡片（结构 key 补 isFinding）；
  无扫描权限时先走权限申请；RSSI 仅采信通过 IRK 校验的广播（有 IRK 时）；查找模式用
  `SCAN_MODE_LOW_LATENCY`，开盖检测用 `SCAN_MODE_BALANCED`；停止扫描重置开盖边沿状态。
- **其他修复**：切 Tab 保留各自滚动位置（仅重点当前 Tab 回顶部）；Android 12/12L 不再请求
  不存在的 POST_NOTIFICATIONS（避免反复弹授权）；重命名回 AirPods 清理旧名字缓存；连接页优先
  显示应用内保存的设备名；控制中心磁贴副标题显示当前降噪模式；通知点击回到设备页；
  开盖弹窗后台启动失败时改发高优先级提醒通知；状态条小组件不再操作不存在的 RemoteViews id；
  4×2 设备组件在高格子内垂直居中；灵动岛默认关闭（在设置里显式开启并授权悬浮窗后出现）。

## 0.2.0 产品级重构（Apple 风格 + 生态组件）

- **设计系统**：Apple 语义色板（浅/深色，iOS systemBlue / systemGreen / groupedBackground）、
  33sp 大标题折叠成 17sp 紧凑标题、分组内嵌卡片（20dp 同心圆角）、胶囊按钮与芯片、
  **自绘 iOS 风格开关**（绿色轨道 + 弹性白滑块）、**分段控制器**（滑动选中块、超长动画）、
  **自绘细轨道滑条**（白色圆滑块 + 按压高亮）、电池图标（充电绿 + 闪电 / 低电红）、
  平滑渐变电量曲线、水波纹 + 轻震动反馈、底部悬浮玻璃胶囊 Tab。
- **三页 + 弹层重排**：设备 / 设置 / 连接三页全部按 Apple 分组列表重做；权限中心带实时状态
  （已开启绿色 + 按钮置灰）；重命名 / 日志 / 开盖弹窗均为圆角深色卡片；开盖弹窗改为灵动岛风格。
- **自研灵动岛悬浮胶囊**：连接耳机后在屏幕顶部居中显示黑色胶囊（左右耳电量），
  点按展开为卡片（三电量 + 入耳状态 + 4 个降噪模式快捷芯片），点外部或 6 秒自动收起；
  进入本应用或弹窗时自动隐藏；可在设置里开关（需悬浮窗权限；无权限时不显示）。
- **Android Live Updates 通知**：Android 16+ 通过反射构造 `Notification.ProgressStyle`
  并请求 promoted ongoing（`android.requestPromotedOngoing`、`colorized=false`），
  HyperOS 4 上可由系统显示为状态栏胶囊，无需小米审核；低版本自动退回普通常驻通知。
- **桌面小组件（标准 AppWidget，全机型含 HyperOS 原生通道）**：
  2×2 电量组件、4×2 设备卡（含“切换模式”按钮）、4×1 状态条；
  深色/浅色跟随系统、`updatePeriodMillis=0` 由应用状态变化主动刷新、点击直达应用、
  设置页“添加”可一键 Pin 到桌面；`widget.snapshot` 快照保证进程不在时也能显示上次状态。
- **HyperOS 4 深度适配**：权限中心逐项检测（悬浮窗 / 通知使用权 / 通知权限 / 电池白名单）+
  MIUI 安全中心 pId 跳转回退；`BOOT_COMPLETED` 开机自启重连；前台服务 connectedDevice；
  `POST_PROMOTED_NOTIFICATIONS`、`RECEIVE_BOOT_COMPLETED`；Android 17 配置变化不重建适配。

### 为什么不用小米官方“超级岛”

官方超级岛（`miui.focus.param` / HyperOS 3+）需要企业开发者认证、应用上架小米应用商店、
开通超级岛服务并通过场景/模板审核、签名指纹与 OAID 白名单联调；个人账号无法上架小米商店，
且准入规则禁止长期常驻 / 纯状态展示类场景。本项目为个人主体、不上架小米商城，因此采用：

1. **自研悬浮灵动岛**（完全可控，全版本可用，视觉对齐 iOS）；
2. **Android 原生 Live Updates / promoted ongoing**（HyperOS 4 支持，无需小米审核）；
3. 不写 `miuiWidget` 标记（需上架小米商店并过审，未过审反而会挡掉原生小组件入口），
   只走标准 AppWidget，HyperOS 桌面的原生组件池可直接添加。

```
podbridge/
├── app/                          Android 应用（纯 Java，原生 UI）
│   ├── AndroidManifest.xml
│   ├── res/                      色板、样式、涟漪/胶囊/卡片 drawable、原创矢量图标、
│   │                             桌面组件布局（layout/widget_*.xml）与 provider 配置（xml/）
│   └── src/com/podbridge/app/
│       ├── core/                 协议核心（纯 Java，桌面可单测，无 Android 依赖）
│       │   ├── Bytes.java / Controls.java / Frames.java / Messages.java
│       │   ├── Models.java / Proximity.java / Session.java / GestureDetector.java
│       ├── PodRuntime.java       应用级引擎：连接、重连、扫描、弹窗、历史、手势、通知、快照
│       ├── L2capClient.java      L2CAP 0x1001 收发线程 + 8 秒连接超时
│       ├── BleScanner.java       BLE 扫描（苹果 0x004C 广播，含 RSSI）
│       ├── IslandOverlay.java    自研灵动岛悬浮胶囊（紧凑/展开/动画）
│       ├── PodNotificationListener.java 通知监听（授予 MediaController 控制权）
│       ├── PodNotify.java        常驻通知 + Live Updates 反射 + 低电量提醒
│       ├── PodWidgets.java       桌面组件渲染/刷新/快照/Pin
│       ├── BaseWidgetProvider.java + Widget{Battery,Device,Status}Provider.java
│       ├── BootReceiver.java     开机/更新后自动重连
│       ├── MediaKeys.java        媒体键 + 对话感知音量躲避
│       ├── PodService.java       前台服务（connectedDevice）保活
│       ├── PodTileService.java   控制中心磁贴：切换降噪模式
│       ├── PopupActivity.java    开盖弹窗（灵动岛风格深色玻璃卡）
│       ├── MainActivity.java     四 Tab 宿主 + 语义路由 + 折叠大标题 + 悬浮玻璃胶囊 Tab + 对话框
│       └── ui/
│           ├── Page.java         页面基类：结构 key 差异、原地绑定、重建后恢复滚动
│           ├── DevicePage.java   设备页：电量/降噪分段/开关/信息/历史/查找
│           ├── SettingsPage.java 设置页：权限中心/应用行为/耳机控制/EQ/音调/日志
│           ├── ConnectPage.java  连接页：权限/已配对设备/连接控制
│           ├── Ui.java           控件工厂（胶囊按钮、行、滑条、芯片、开关、大标题）
│           ├── AppleSwitch.java  自绘 iOS 开关
│           ├── SegmentedControl.java 自绘分段控制器
│           ├── AppleSlider.java  自绘滑条
│           ├── BatteryIconView.java 电池图标
│           ├── SparkView.java    平滑渐变电量曲线（自动量程）
│           └── SignalBarsView.java 信号格
├── core/                         Rust 版协议核心（协议参考实现 + 86 项测试，不打包进 APK）
├── test/java/.../CoreTests.java  Java 核心测试（85 项，含协议、能力矩阵、策略与电量时间戳，纯 JDK 运行）
├── build.sh                      一条命令出 APK（4 步，无 Gradle）
├── test.sh                       一条命令跑 Java + Rust 测试
├── LICENSE / LICENSE-APACHE-2.0.txt / NOTICE / LEGAL.md / AI_USAGE_POLICY.md
├── THIRD_PARTY_NOTICES.md / TRADEMARKS.md / PRIVACY.md / SECURITY.md / CONTRIBUTING.md
├── android/ shell/ web/          早期自写原型归档（不参与 1.0.0 构建）
└── dist/                        发布产物目录（按版本命名；保留 2.0.0~2.1.0 历史 APK，含 2.2.0 / 2.2.1 / 2.3.0 / 2.4.0 APK）
```

> 目录名 `podbridge/` 为历史本地路径；仓库已更名为 `shiliu-coder/tinglan`。

## 构建与测试

```bash
./build.sh        # aapt 资源 → javac → D8 → aapt 打包 → zipalign → apksigner
                  # 产物：dist/TingLan-v<versionName>.apk（版本取自 AndroidManifest.xml）
DEBUG=1 ./build.sh  # 可调试变体（dist/TingLan-v<versionName>-debug.apk）
./test.sh         # Java 核心 85 项 + Rust 参考核心 86+1 项
```

调试预览（仅 debug 构建，release 忽略）：

```bash
# 演示数据模式（已连接全套界面）
adb shell am start -n com.podbridge.app/.MainActivity --ez demo true
# 桌面组件预览 / 开盖弹窗预览
adb shell am start -n com.podbridge.app/.MainActivity --ez demo true --es preview widgets
adb shell am start -n com.podbridge.app/.MainActivity --es preview popup
# 小米 / Powerbeats BLE 心率 / 第三方 OPPO 演示页
adb shell am start -n com.podbridge.app/.MainActivity --es preview xiaomi
adb shell am start -n com.podbridge.app/.MainActivity --es preview blehr
adb shell am start -n com.podbridge.app/.MainActivity --es preview thirdparty
# Debug 自更新源覆盖（配合 adb reverse tcp:8765 tcp:8765）
adb shell am start -n com.podbridge.app/.MainActivity --es updateFeed http://127.0.0.1:8765/latest.json
# 悬浮灵动岛需要悬浮窗权限
adb shell appops set com.podbridge.app SYSTEM_ALERT_WINDOW allow
```

`build.sh` 环境变量（都有默认探测）：`JDK`、`ANDROID_SDK`、`ANDROID_JAR`、`AAPT_JAR`、
`BUILD_TOOLS`、`R8_JAR`、`KEYDIR`、`OUT_DIR`。

- D8 用 `r8.jar`（build-tools 30 自带的 d8 在 JDK 17 上会崩）：放到 `tools/r8.jar` 或设 `R8_JAR`。
- 签名密钥首次构建自动生成在 `~/.podbridge/release.jks`（密码在同目录 `release.pass`）；
  换机器构建要带上它，否则旧安装无法覆盖升级。

## 功能

| 功能 | 位置 |
| --- | --- |
| 电量（左/右/充电盒/单耳头戴、充电状态） | 设备页主卡、灵动岛、桌面组件、通知、开盖弹窗 |
| 降噪模式切换（关闭/降噪/通透/自适应）+ 按 bitmask 禁选项 | 设备页分段控制器、灵动岛、磁贴、通知操作、长按循环、桌面组件 |
| 自适应强度 / 提示音音量 / 入盒提示音音量滑条 | 设备页 / 设置页（自绘滑条） |
| 入耳检测：取下任一耳暂停，放回恢复；双耳都取下后不自动续播（可关，需通知使用权） | 事件 → `MediaKeys` |
| 对话感知：说话压低媒体音量，结束恢复 | 同上 |
| 耳机柄按键：单击播放/暂停、双击下一首、三击上一首、长按切模式（经通知使用权 + MediaController） | 同上 |
| 重命名（UTF-8，128 字节截断） | 设备页圆角对话框 |
| 机型/固件/序列号 + 完整 Information 字段 | 设备页“设备信息” |
| 开盖弹窗 + 精确电量（AES 解密 + IRK 校验地址后才显示；已存 IRK + 开启弹窗即监听，不要求 AACP 已连接；后台启动被拒时通知兜底） | `Proximity` + BLE 扫描 + `PopupActivity` |
| 控制项：单击/双击/长按功能、麦克风、入耳检测、对话感知、个性化音量、单耳降噪、睡眠检测、入盒提示音、助听增强、动态结束充电、语音唤醒、助听器录入/开启、听力保护+等级、自动接听、软件静音、自动连接、允许自动回连、Siri 多音调、高增益滑动、数码旋钮方向 | 设备页“功能开关”、设置页 |
| 心率监测：AirPods Pro 3 AACP/RTBuddy 实时 BPM、Powerbeats Pro 2 标准 BLE 心率 0x180D/0x2A37、60 秒曲线、最低/平均/最高、6 档区间、最大心率基准（本地内存不上传；最近 1 小时会话本地持久化 + 上次记录摘要 + SAF CSV 导出 + 通用 BLE 心率设备选择、Android 14+ 直接写入 Health Connect） | 设备页“心率监测” |
| 三频 EQ（低/中/高 0–100，仅设备上报 0x63 EQ 状态时显示）、音调增强（通话/媒体） | 设置页（草稿 + 应用） |
| 数据包日志 | 设置页圆角对话框 |
| HyperOS 4 权限引导（自启动 1624 / 后台弹出界面 1625 / 蓝牙自主重新配对 2297 仅入口）+ 悬浮窗/通知使用权（媒体控制）/通知权限/电池白名单/电话与通话权限实时状态 | 设置页 |
| 头部手势：来电时点头两下接听 / 摇头两下挂断 | `GestureDetector` + 通话状态监听 |
| 多副耳机档案：按蓝牙地址记住名称与 IRK/ENC_KEY | prefs `devices` |
| 电量历史（7 天，设备页近 6 小时平滑曲线） | prefs + `SparkView` |
| 低电量提醒（阈值可调，独立通知） | 设置页 + `PodNotify.alert` |
| 查找耳机：BLE 信号强度探测（5 格信号条 + 远近文字 + 失败原因提示） | 设备页 + BLE RSSI |
| 灵动岛悬浮胶囊（紧凑/展开/模式切换/自动收起） | `IslandOverlay` |
| Android Live Updates / promoted ongoing 通知（尽力而为，API 36+ 反射；未真机验证，失败退回普通常驻通知） | `PodNotify` |
| 桌面小组件 2×2 电量 / 4×2 设备卡 / 4×1 状态条 | `PodWidgets` + providers |
| 前台服务保活 + 通知“切换模式/断开”操作 + 开机自启重连 | `PodService` / `PodNotify` / `BootReceiver` |
| 断线自动重连（最多 3 次，退避 2–6 秒） | `PodRuntime` + `core/Policy` |
| 控制中心磁贴：切换降噪模式（AirPods 与小米模式均支持） | `PodTileService` |
| 小米/Redmi/POCO 耳机：RCSP RFCOMM + BLE GATT AF00 回退认证、三电量、降噪三档/等级、EQ 预设、查找响铃、佩戴状态、自动接听/双连接/低延迟/自适应音量/自动降噪/虚拟环绕、触控自定义、场景渲染、空间音频模式、通勤沉浸、自动接听延时、提示音音量、长按降噪循环、自适应音效/提示音/个性化降噪/可听度自适应/智能降噪、耳塞贴合度测试、空间音频位域 (29)、个性化 HRTF 开关 (85/87)、泳池长度 (84)、自定义均衡器 (55，解析设备报告+段滑块+读回) | 设备页“小米耳机（RCSP）”、`XiaomiClient`、`FitTone` |
| 固件更新识别：Apple 官方支持页 + 小米 MiBudsM8 固件表（可在线刷新，失败用内置基线） | 设备页“固件更新”、`core/Firmware` |
| AirPods ATT 高级音频（PSM 31）：响度保护、通透模式自定义、助听器微调、0x2A 听力图/听阈 8 段左右耳手动调整（需系统 Apple DID 支持；引导式听力测试未实现） | 设置页“AirPods 高级音频（ATT）”、`AttClient` |

## HyperOS 4 / Android 17 适配现状（含限制）

- **经典蓝牙安全 L2CAP（真实实现）**：Android 公共 API `BluetoothDevice.createL2capChannel /
  createInsecureL2capChannel` 只创建 LE CoC（`TYPE_L2CAP_LE`），不能用于 AirPods AACP。本应用通过
  HiddenApiBypass 6.2 豁免 `BluetoothSocket/BluetoothDevice` 的 hidden API 限制，枚举运行时构造器并用
  `TYPE_L2CAP=3`、`auth=true`、`encrypt=true`、PSM `0x1001`、Apple 服务 UUID 建立**经典 BR/EDR 安全通道**；
  失败时回退隐藏 `createL2capSocket(0x1001)`。0.2.5 已在用户真机（HyperOS 4 / Android 17 + AirPods Pro 3）
  验证可连通；若未来 ROM 收紧 hidden API，连接页会显示具体失败原因。连接超时 8 秒看门狗，失败即提示而不卡“连接中”。
- `minSdk 31`、`targetSdk 34`、编译基于本机已有 android-35 jar（不下载新 SDK；API 36+ 能力用反射 + SDK_INT 判断）。
- **通知**：Android 16+ promoted ongoing（自研反射 `Notification.ProgressStyle` + `android.requestPromotedOngoing`，
  `POST_PROMOTED_NOTIFICATIONS` 已声明）**属于尽力而为、尚未在 API 36 / HyperOS 4 真机验证**；反射失败或系统不支持时
  自动退回普通常驻通知（含“切换模式 / 断开”操作），不保证系统胶囊一定出现。
- 配置变化（uiMode 等）不重建 Activity，走 `onConfigurationChanged` 整套换色重建（保留滚动位置）。
- 权限引导按 MIUI 安全中心 `pId` 跳转（1624 自启动 / 1625 后台弹出界面 / 2297 蓝牙自主重新配对），失败逐级回退
  （通用权限页 → 应用详情页）；这三项无法通过公开 API 查询状态，仅提供入口，pId 在 HyperOS 4 真机上的对应关系未验证。
- 前台服务类型 `connectedDevice` + `FOREGROUND_SERVICE_CONNECTED_DEVICE`；
  连接期间应用在后台保持连接、弹窗 BLE 监听与自动重连；按返回键在连接期间只退到后台不销毁会话。断开后若系统回收进程，
  开盖 BLE 弹窗随之停止（需要应用进程存活）。
- 深色/浅色跟随系统（`values-night` + 系统栏图标适配），字体用系统字体（HyperOS 为 MiSans）。

## 已在模拟器验证（Android 15 / API 35，本机 nwsim35 AVD）

- Apple 风格三页（设备 / 设置 / 连接）浅色 + 深色渲染；大标题滚动折叠成紧凑标题；悬浮玻璃胶囊 Tab
- 自绘开关（原地切换）、分段控制器（点选切换 + 状态同步）、自绘滑条（拖动/草稿/切 Tab 保留/应用）
- 设置页权限中心状态（通知权限绿色“已开启”+ 按钮置灰等）、Connected 全部控制项、重命名圆角对话框
- 灵动岛：紧凑胶囊 → 点按展开 → 点“降噪”芯片同步切换页面分段控制器 → 6 秒自动收起；
  回到桌面持续显示；进入本应用自动隐藏；开关关闭后移除；系统 appops 授予悬浮窗权限
- 桌面组件：真实 Pin 到 Launcher3 桌面（4×2 设备卡），点击“切换模式”后桌面组件实时刷新为“关闭”；
  2×2 / 4×2 / 4×1 布局深浅色预览
- 开盖弹窗：顶部深色玻璃卡、三电量 + 充电图标（debug 预览）
- 切换深色模式时保留滚动位置、Tab 背景即时换色；release 构建忽略 `--ez demo true`（待复验）
- 核心测试：Java 49 项 + Rust 86+1 项全部通过
- 0.2.1 修复轮回归：Tab 滚动保留、断线状态查找耳机卡片、通知使用权实时状态、无崩溃
- 0.6.1 回归（模拟器）：设置页「电话状态与通话权限」状态行与授权按钮；demo（未上报 EQ）设置页不再显示均衡器卡片；连接页 Pro 3 配对指引为双击盒正面；心率演示开启/校准/实时正常；release 包忽略 `--ez demo true --es preview hr`；无崩溃
- 0.7.0 回归（模拟器）：`--ez demo true --es preview xiaomi` 小米设备页（三电量 88/86/54、佩戴状态、降噪三档切换、EQ 预设切换、查找响铃开关）；固件卡片在线刷新 Apple 官方支持页 + 小米 MiBudsM8 固件库成功并显示来源/上次检查时间/更新提示；AirPods 页面固件卡片显示当前 1.2.3 vs 官方 9B47；连接页列出小米演示设备并标注 RCSP；设置页在小米模式下隐藏 AirPods 专属分区；无崩溃
- 尚未在真机（HyperOS 4 + AirPods）上验证真实蓝牙连接、MediaController 媒体控制、HyperOS 桌面组件与超级岛/Live Updates

## 已知限制

- 官方小米超级岛需要企业主体 + 上架小米商店 + 审核，个人项目不可用；已用自研悬浮岛 + Live Updates 替代。
- Android 16+ Live Updates 反射路径在 API 35 模拟器上无法显示系统胶囊（低版本自动退回普通通知），需 HyperOS 4 真机验证。
- 连接与 BLE 扫描由前台服务保活；从“最近任务”里划掉应用后进程结束，连接断开（重开自动重连 / 开机自启）。
- 开盖弹窗依赖先连接过一次以取得 IRK / ENC_KEY；已保存 IRK 且开启弹窗后，即使 AACP 断开也会在应用进程存活期间监听 BLE 靠近广播；进程被系统回收后弹窗停止；后台 Activity 启动被系统拦截时降级为高优先级通知。
- 应用内配对的音频 profile 拉起（`connectAllEnabledProfiles` / A2DP/Headset hidden connect）依赖隐藏 API，零售 ROM 可能因权限拒绝；失败时仍会重试 3 次建立 AACP，但音频连接可能仍需在系统蓝牙里手动点一次。
- 媒体控制/入耳自动播放暂停需要“通知使用权”；未授权时旧媒体键注入在较新 Android 上通常被系统忽略。
- 自启动 / 后台弹出界面 / 蓝牙自主重新配对的 MIUI/HyperOS 页面 id 无法通过公开 API 查询状态，仅提供入口，真机页面映射未验证。
- 头部手势的头部追踪帧格式/检测阈值、开盖广播在 AirPods Pro 3 上的布局、各控制项语义与精准电量尚未逐项真机验证；心率协议来自公开逆向资料，真机实际 BPM/校准时长仍需验证。
- 小米/Redmi/POCO 兼容实现 RCSP over RFCOMM + 仅 BLE 型号的 GATT AF00/AF05/AF06 回退（含认证/电量/降噪/降噪等级/EQ/
  查找/自动接听/双连接/低延迟/自适应音量/自动降噪/虚拟环绕/触控自定义/场景渲染/通勤沉浸/空间音频模式/自动接听延时/提示音音量/
  长按降噪循环/自适应音效/提示音/个性化降噪/可听度自适应/智能降噪/耳塞贴合度测试/空间音频位域 (29)/个性化 HRTF 开关 (85/87)/泳池长度 (84)/自定义均衡器 (55)）；个性化空间音频测量与创建（配置项 79/52 需 LC3 解码与
  私有 nativeDetect 算法）、助眠/录音/翻译等联网或未公开配置未实现；
  部分机型固件会忽略未知配置或返回不支持，具体可用项以读回为准；**尚未在真实小米/Redmi 耳机上实测**（包括 GATT 回退与贴合度测试）。
- 固件更新为**只读升级助手**：依赖 Apple 官方 HTML 页面与第三方 MiBudsM8 固件表的页面结构；页面改版时解析可能失效并自动回退
  内置基线/缓存。社区目录/MD5 仅作版本对照，不代表厂商签名或授权；本应用不提供固件下载、不解压、不刷写 OTA，
  请使用官方 App（小米耳机 / 欢律 HeyMelody / 华为音频连接·智慧生活 / vivo 耳机）。调研见 `LEGAL.md`。
- 第三方耳机（OPPO / 一加 / realme / 华为 / 荣耀 / vivo / iQOO）仅支持系统音频 + 标准 BLE 0x180F/0x180A：
  若耳机未开放标准 BLE 服务（常见于部分型号/固件）则无法显示电量/设备信息；不实现私有 ANC/通透/EQ/多点协议。
  **尚未在 OPPO / 华为 / vivo 真机上实测**，`ThirdPartyClient` 的 GATT 读队列/CCCD/重连逻辑待真机验证。
- App 内更新要求 GitHub 仓库与 Release 公开（匿名 API 无 token）；从 GitHub 下载后仍需用户在系统安装器手动确认安装；
  首次需授予“安装未知应用”权限。未公开仓库时更新检查会提示未找到发布信息。
- 开发者模式诊断日志只覆盖本应用进程内事件、协议帧与崩溃记录，不读取系统 logcat（无 READ_LOGS 权限）。
- AirPods ATT 高级音频（响度保护、通透自定义、助听器微调、0x2A 听力图 8 段听阈）依赖 L2CAP PSM 31 与系统把手机识别为 Apple 设备（Apple DID /
  Android 17 系统支持）；普通未适配系统会拒绝通道，应用会显示原因并保留重试，不会伪造成功；已提供应用内 5 频听力自测/筛查生成 8 段听阈（非苹果官方引导式听力测试、非医疗校准诊断），苹果官方测试协议与医疗级校准未实现；需要
  系统级 DID 欺骗/Xposed 的路径未实现；未接入 CompanionDeviceManager 与 MediaSession。
- 心率监测支持两条通道：AirPods Pro 3 的 AACP/RTBuddy 通道与 Powerbeats Pro 2 的标准 BLE Heart Rate Service（`0x180D/0x2A37`，“Powerbeats HR”广播，需在耳机上开启心率共享）；两条通道的真实 BPM 上报、校准时长与多固件兼容仍需真机验证；已支持最近 1 小时会话本地持久化与 CSV（SAF）导出，并在 Android 14+ 直接写入平台 Health Connect（系统未提供 Health Connect 或 Android 13 及以下仅保留本地/CSV 导出）；已支持选择任意广播标准 0x180D 的 BLE 心率外设（含脱离耳机会话运行）；数据仅供运动参考，不能用于医疗诊断。

## 实现来源、原创性与开源协议（避免版权 / 开源协议风险）

> 法律评估、商标整改、Claude/Anthropic 禁令与残余风险说明见 `LEGAL.md`、`LICENSE`、`AI_USAGE_POLICY.md`、`TRADEMARKS.md`；
> 未来发展方向、竞品/技术路线图与版本规划见 `FUTURE_DIRECTIONS.md`。
> 1.0.0 的许可为 **TingLan Source-Available License 1.0（Apache-2.0 + Anthropic/Claude 禁止条款）**，不是 OSI 开源协议。

- 协议常量（帧头、opcode、控制项 id、消息布局、广播字段偏移、AES 标准）属于客观事实，
  来自公开协议文档、抓包观察与蓝牙规范（FIPS-197 / Core Spec）。
- 代码为独立设计编写（Java 协议核心、原生 UI 与自绘控件、Rust 参考核心），没有复制粘贴任何参考项目源码。
- 图标全部为原创矢量路径，不复制 SF Symbols；手势检测为自研简化状态机。
- 未引入任何 GPL/AGPL/无许可证项目（LibrePods / CAPod / PairFree / OpenFreebuds / Gadgetbridge / QuickBuds 等）的源码或资源；本项目不继承其许可。
- OPPO / 华为 / vivo 私有协议基于合规与稳定性理由不实现，仅使用标准 BLE 0x180F/0x180A 与系统音频 profile。
- 小米/Redmi RCSP 协议事实（帧格式、认证变换算法与常量/硬件向量、配置项语义）参考公开逆向文档
  `creeperkafasi/redmi-buds-linux`（MIT）与 `Omega-Destroyer/PairFree` 协议笔记；小米固件基线数据来自
  `BurgerZ/MiBudsM8` 公开固件表；AirPods 固件基线来自 Apple 官方支持页（2026-12-28）。Java 实现均为独立编写，未复制上述项目源码。
- AirPods ATT 高级音频属性（PSM 31、handles 0x18/0x1B/0x2A、通透/助听器 float 布局）参考 LibrePods 项目的公开逆向笔记与社区文档，Java 实现与 UI 为独立编写，未复制其 GPL 源码；
  Powerbeats Pro 2 心率采用 Bluetooth SIG 标准 Heart Rate Service/Measurement（0x180D/0x2A37）规范；小米 BLE GATT 回退（AF00/AF05/AF06、MTU 512 分片）事实参考 PairFree 协议笔记与公开社区讨论。
- 第三方库：`org.lsposed.hiddenapibypass:hiddenapibypass:6.2`（Apache-2.0，仅用于解除 `BluetoothSocket`/`BluetoothDevice`/`BluetoothAdapter`/`BluetoothA2dp`/`BluetoothHeadset` 的 hidden API 限制，见 `THIRD_PARTY_NOTICES.md`）。

## 版本

- **1.0.0** — 听澜 TingLan：品牌/仓库重命名（包名保留 `com.podbridge.app` 以无缝升级）；OPPO/华为/vivo 与第三方耳机标准 BLE 管理 + 厂商权限中心；GitHub Releases 自动检查/下载/校验/安装更新；固件功能深度调研并重构为只读升级助手（详情/区域/官方 App 跳转/检查清单，不下载不刷写）；Apple×极客风壳子（品牌徽标/协议胶囊/kicker/选中胶囊/遥测条）；开发者模式与脱敏诊断日志导出；安全加固（HTTPS-only、组件导出复核、组件动作 token、更新签名校验、隐私/安全文档）；Apache-2.0 + 禁止 Anthropic/Claude 生态的 TingLan Source-Available License 1.0 与完整法律合规文档；Java 66 项 + Rust 86+1。
- **0.9.14** — 小米充电盒提示音音量（115/116）：解析 115 四元组、3 类音量滑块、写 116 并读回 115 校验；ALL_CONFIG_IDS 32 项；Java 62 项 + Rust 86+1；模拟器验证，真机回归待硬件。
- **0.9.13** — 小米语音助手唤醒 (122) 与连续对话时长 (123：10/20/30 秒) 配置；ALL_CONFIG_IDS 31 项；Java 62 项 + Rust 86+1；模拟器验证，真机回归待硬件。
- **0.9.12** — BLE 心率细节：权限拒绝提示、连接无 0x180D 服务时在超时错误中附带拒绝原因、不支持文案补充通用 BLE 设备；Java 62 项 + Rust 86+1；真机回归待硬件。
- **0.9.11** — BLE 心率设备选择器在权限授予后自动续扫（pendingBleHrPicker），无需再次点击；Java 62 项 + Rust 86+1；模拟器验证授权→扫描→结果对话框，真机回归待硬件。
- **0.9.10** — 通用 BLE 心率设备选择：6 秒候选扫描（0x180D 或 Beats 名称）、选择/更换/清除并持久化、指定地址连接、通用心率监测脱离 AACP 会话运行与启动自启恢复；Java 62 项 + Rust 86+1；模拟器验证扫描对话框与无会话超时/重试/错误提示，真机回归待硬件。
- **0.9.9** — Health Connect 调用前增加 SDK>=34 外层隔离，避免旧系统加载 API 34 类；心率上次记录在缺少保存时间时不显示 1970 日期；Java 62 项 + Rust 86+1；模拟器复验，真机回归待硬件。
- **0.9.8** — 修复听力自测对话框在两次测试音间隔内可重复点击导致同一档提交两次的竞态（提交即锁定按钮/重播），移除死代码；Java 62 项 + Rust 86+1；模拟器双击验证只推进一档，真机回归待硬件。
- **0.9.7** — Android 14+ 直接写入平台 Health Connect（`HealthConnectManager`，无 AndroidX）：manifest 权限+隐私别名、运行时授权、最多 500 条/记录的 `HeartRateRecord` 分批 insertRecords、错误提示与 Toast/日志；API 35 模拟器实测授权→写入成功（records=1）；Java 62 项 + Rust 86+1；真机回归待硬件。
- **0.9.6** — 应用内听力自测（5 频 × 左右耳简化升降法 + AudioTrack 单耳纯音 + 8 段插值听力图），结果一键填入 ATT 0x2A 听力图草稿并随助听器微调写回；明确非苹果官方/非医疗诊断；Java 62 项 + Rust 86+1；模拟器验证，真机回归待硬件。
- **0.9.5** — 小米降噪等级补齐 4 档（降噪 均衡/轻度/深度/抗风噪 0/1/2/4；通透 标准/增强人声/增强环境音/增强人声+ 0/1/2/3）+ 修复直接切换降噪↔通透时等级控件不刷新（key 纳入实际 noiseMode）；Java 61 项 + Rust 86+1；模拟器验证，真机回归待硬件。
- **0.9.4** — 心率会话本地持久化（最近 3600 条/1 小时，重启恢复）+ 心率卡片上次记录摘要 + SAF CSV 导出（epoch_ms,time_iso,bpm，后台写入）；Java 61 项 + Rust 86+1；模拟器验证导出流程，真机回归待硬件。
- **0.9.3** — 小米自定义均衡器（配置项 55）：解析设备报告（频点/增益/maxDb/名称），按段生成滑块，应用写入原始频点+编码增益并读回比较，支持重置；ALL_CONFIG_IDS 29 项；Java 61 项 + Rust 86+1；模拟器回归通过，真机回归待硬件。
- **0.9.2** — 小米空间音频位域 (29，空间音频/头部追踪/音质偏好，保留虚拟环绕位)、个性化 HRTF 开关 (85/87)、泳池长度 (84)；ALL_CONFIG_IDS 扩至 28 项含基线回退；Java 61 项 + Rust 86+1；模拟器回归通过，真机回归待硬件。
- **0.9.1** — ATT 助听器新增 8 段听力图/听阈（250–8000 Hz，dB HL）左右耳滑块，随 0x2A 载荷写入并读回校验；诚实说明苹果引导式听力测试未实现；Java 61 项 + Rust 86+1；模拟器验证，真机回归待硬件。
- **0.9.0** — 小米扩展配置全量补齐：场景渲染 (54)、空间音频模式 (104)、通勤沉浸 (103，双耳校验)、自动接听延时 (13)、提示音音量滑块 (161)、长按降噪循环 (10，左右耳)、自适应音效/提示音/个性化降噪/可听度自适应/智能降噪开关；耳塞贴合度测试 (60/61/62 + 80 Hz 测试音 + 通知结果 + 超时/停止保护)；23 项批量读取带 11 项基线回退；Java 61 项 + Rust 86+1；模拟器回归通过，真机回归待硬件。
- **0.8.2** — 真机前第二轮静态审计修复：Powerbeats 旧 GATT 断连误杀扫描、型号识别与 InfoEvent 切换 BLE 路径；小米 GATT 1.6 秒 MTU 兜底与通知订阅竞态、RFCOMM watchdog 竞态、设备主动 NOTIFY_DEVICE_CONFIG 应答与状态刷新、设备端 AUTH_CHECK 补发 0x51；降噪等级按模式显示；Java 60 项 + Rust 86+1；模拟器复验，真机回归待硬件连接。
- **0.8.1** — 真机回归前修复：ATT 启动时机（InfoEvent 后置检查）、Powerbeats HR 扫描跳过无心率服务的 Beats BLE 接口；Java 60 项 + Rust 86+1；真机回归待硬件连接。
- **0.8.0** — 完整能力补齐：小米 BLE GATT AF00 回退、小米高级控制/降噪等级/触控自定义、AirPods ATT 响度保护/通透自定义/助听器微调、Powerbeats Pro 2 BLE 心率；Java 60 项 + Rust 86+1；模拟器验证，ATT/小米/Beats 真机待实测。
- **0.7.1** — 最终稳定版：全量回归修复（弹窗不透明、XiaomiClient 读线程竞态、小米低电量/扫描清理/固件刷新兜底、权限行去重、崩溃页状态栏）；Java 57 项 + Rust 86+1 测试；模拟器完整回归与 0.7.1 APK。
- **0.7.0** — 二期基线：小米/Redmi/POCO RCSP RFCOMM 兼容（认证/电量/降噪/EQ/查找）与设备页；Apple + 小米固件更新识别（官方页/MiBudsM8 表解析 + 内置基线 + 主动联网刷新）；56 项 Java 测试。
- **0.6.1** — 自查修复：入耳暂停策略对齐 Apple、Pro 3 配对指引、开盖弹窗扫描条件、EQ 按设备门控、Live Updates 诚实回退、低电量支持单耳/头戴、配对 3 次重试、权限/查找耳机错误反馈、心率长时会话。
- **0.6.0** — AirPods Pro 3 心率监测：AACP 1.3 服务初始化 + RTBuddy 流控制/心跳上报解析与校验、自动暂停/重试/传输恢复、设备页实时 BPM 曲线/统计/心率区间/最大心率设置、完整核心测试与模拟器验证。
- **0.5.0** — 应用内扫描/配对耳机（经典蓝牙发现 + createBond + 自动拉起音频与 AACP 连接）。
- **0.4.0** — 一期增强：背景切换（渐变/相册图片）、主题管理（深浅+6 主题色）、灵动岛媒体控制与低电量提示、全系列高级控制兼容、修复可选控制缺失 NPE。
- **0.3.0** — 功能扩展：外观切换、长按循环模式自定义、多设备/音频源卡片、连接页系统蓝牙状态、EQ 预设、日志复制。
- **0.2.5** — Pro 3 协议适配与自查修复：未知消息流切分、魔钥响应容错、PPE 布尔语义、连接页错误条/改名设备兜底。
- **0.2.4** — AirPods Pro 3 连接修复：经典蓝牙安全 L2CAP（auth+encrypt+Apple UUID，隐藏构造器 + HiddenApiBypass）、移除 Pro 3 会断流的 CAPABILITIES_REQUEST、连接页错误条。
- **0.2.3** — 真机启动闪退根因修复：电量历史不可变列表崩溃、前台服务 startForeground 竞态、L2CAP 流式重组、全链路异常兜底。
- **0.2.2** — 真机启动闪退加固：启动兜底诊断页、全局崩溃日志、TelephonyCallback、会话/解码/线程全链路 Throwable 防护。
- **0.2.1** — 代码审查修复轮：通知监听媒体控制、音量/重连/传输/查找耳机/组件/权限闭环修复。
- **0.2.0** — Apple 风格产品级重构：设计系统/自绘控件、三页重排、自研灵动岛、Live Updates 通知、三个桌面组件、HyperOS 权限中心与开机自连；APK 见 GitHub Releases `v0.2.0`。
- **0.1.0** — 首个可用版本（原生实现）。
