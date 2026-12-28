# 听澜 TingLan 未来发展方向调研（2026-12-28）

> 目标：从“能连上、功能多”的耳机管理工具，演进为 **本地优先、跨品牌、可审计的 Android/多端耳机控制中心**。
> 本文是产品与技术方向的独立调研产物，配套 `CODE_REVIEW.md`（1.0.0 审查）与 `LEGAL.md`（合规边界）。

## 1. 用户与场景定位

- **核心人群**：Android（HyperOS / ColorOS / HarmonyOS / OriginOS）用户中同时持有 AirPods / Beats、小米/Redmi、OPPO/一加/realme、华为/荣耀、vivo/iQOO 耳机的人；他们常见痛点是官方 App 分散、部分品牌无 Android 管理端、系统只显示总电量、固件版本不透明。
- **差异化定位**：一个免 root、隐私本地化、无广告无账号的“耳机控制中心 + 诊断工具 + 固件升级助手”；不追逐厂商私有云服务（录音转写、翻译、云查找等需账号/联网功能不做）。
- **非目标**：不实现厂商私有 ANC/EQ 逆向写入、不刷写固件、不绕过认证/加密、不做云账号与数据上传。

## 2. 竞品与生态事实（用于差异化，不复制代码）

| 类型 | 代表 | 优势 | 局限/空白 |
|---|---|---|---|
| Apple 生态 | iOS 原生 | 系统级深度集成（弹窗/空间音频/固件） | Android 不可用 |
| 开源逆向项目 | LibrePods / CAPod / LibrePods Android | 协议覆盖深、社区活跃 | 多为 GPL/AGPL、需 root/Xposed 或特定 ROM，普通用户门槛高 |
| 综合开源 | Gadgetbridge | 多品牌、本地优先 | UI 偏工具化，耳机专属体验与固件/诊断较弱 |
| 品牌官方 App | 小米耳机 / 欢律 HeyMelody / 华为音频连接 / vivo 耳机 | 私有协议完整、官方固件 OTA | 跨品牌不统一、部分需账号/商店/系统绑定、广告或权限较多 |
| 第三方控制 | QuickBuds / EncoDeck / vivo-buds-web 等 | 证明免 root SPP/BLE 可行 | 单品牌/单型号、无统一诊断/更新/安全校验 |

**结论**：听澜的可持续差异化在“**跨品牌统一壳子 + 本地隐私 + 安全更新 + 清晰边界**”，而不是继续扩张高法律/稳定性风险的私有协议逆向。

## 3. 技术演进方向

### 3.1 连接与协议层（原生 Android 优先）

1. **标准 BLE 能力增强（低风险、跨品牌）**
   - 除 0x180F/0x180A 外，读取可选特征：Software Revision `0x2A28`、PnP ID `0x2A50`、System ID `0x2A23`、Battery Level Status `0x2BED`（若存在），并在第三方页展示能力探测结果。
   - **Fast Pair 电池**：被动扫描 Fast Pair `0xFE2C` 服务数据（Battery Notification / SASS 公开规范），在耳机开放时补充左/右/盒电量与音频切换状态；仅解析公开广播，不绕过账号绑定。
   - **LE Audio 观测**：Android 13+ `BluetoothLeAudio` / `BluetoothAdapter.isLeAudioSupported()` 读取连接状态与群组信息（只读展示，不尝试隐藏连接 API）。
   - **Android 17 CompanionDeviceManager**：若目标系统开放 `BluetoothDevice.connect()/disconnect()` + CDM 关联，可提供免隐藏 API 的音频 profile 管理路径，降低对 HiddenApiBypass 的依赖。
2. **AirPods / 小米协议维护**
   - 保留 AACP/RCSP 现有能力；按固件版本建立能力探测与回退（已实现读回校验）；针对 Pro 3 等新固件升级抓包回归；保持协议核心纯 Java 可单测 + Rust 参考核心对拍。
   - 固件升级只做“官方目录版本对照 + 官方 App 跳转 + 升级检查清单 + 更新后版本确认”，不内置刷写。
3. **弹窗/灵动岛/组件**
   - 开盖弹窗继续走 BLE 近场广播；评估 CompanionDevicePresence 作为无 IRK 设备的补充（需系统支持）。
   - Android 16+ Live Updates 真机验证；桌面组件增加“一键切换降噪/查看固件”深链；Quick Settings Tile 增加长按跳转。

### 3.2 多端与 Flutter 架构

- **Flutter 定位**：统一 UI/设计系统与纯 Dart 业务规则（品牌、版本、固件目录、诊断脱敏、更新元数据），通过 **MethodChannel/FFI 桥接原生协议核心**；Android 直接复用 `PodRuntime`/BLE 服务，桌面端使用 CoreBluetooth / WinRT / BlueZ 插件或平台通道，Web 保持无蓝牙的管理/诊断/演示模式（浏览器无经典 L2CAP/RFCOMM）。
- **打包与发布**：GitHub Actions 六平台矩阵产出 APK、未签名 iOS（后续接入签名）、Web、macOS、Windows、Linux 产物；版本号与原生仓同步；更新元数据继续由 GitHub Releases 提供。
- **代码共享**：把 `Brands` / `UpdateFeed` / `Firmware` / `Diag` 的规则表作为单一事实源（生成或镜像到 Java/Dart/Rust），避免三端版本漂移。

### 3.3 智能与本地模型（可选、隐私优先）

- **本地诊断助手**：开发者诊断日志只在本机生成；可选用本机小模型对脱敏事件做“故障归类建议”（如 L2CAP 拒绝/GATT 服务缺失/固件不匹配），默认关闭、不联网、不把日志发给任何云端（含 Anthropic/Claude，受 `LICENSE` Part B 限制）。
- **自适应降噪/音效建议**：仅基于用户主动选择的场景偏好给出一键预设，不采集麦克风/环境音频。
- **多语言与可访问性**：中英双语、TalkBack/VoiceOver 语义、超大字体与横屏适配。

### 3.4 健康与自动化（合规前提）

- **听力筛查**：保持非医疗定位；增加左右耳结果对比、导出报告与 ATT 听力图草稿回填（已有 8 段）；明确不替代医院/苹果官方测试。
- **心率**：扩展 BLE 0x180D 通用传感器兼容列表、区间统计、CSV/Health Connect 批量导出；不做医疗诊断。
- **自动化**：开放 Android 快捷方式/Intent（如“切换降噪”“连接上次设备”），便于 Tasker/MacroDroid 集成；提供 Widget 深链与 QR/文本导入导出配置（不含密钥）。

### 3.5 安全、隐私与供应链

- 更新链路：继续 HTTPS 白名单 + 应用内流式下载 + SHA-256 + 包名/versionCode/签名证书校验；后续增加 GitHub Actions 构建的 **可复现构建 + 签名分离 + SBOM**，Release 附 `SHA256SUMS` 与构建证明（attestation）。
- 模糊测试：对协议解析器（Java/Rust）与 Dart 解析器（版本/固件/JSON）接入 OSS-Fuzz 风格本地 fuzz 语料；每次发布跑完整单测 + 模拟器回归。
- 威胁模型：根目录 `SECURITY.md` 维护；每个版本做一次导出组件/权限/网络端点审计；诊断日志强制脱敏。
- 许可证与合规：继续保持 `TingLan Source-Available License 1.0`（Apache-2.0 + 禁止 Anthropic/Claude 读取/训练/使用）；公开仓库仅作为分发渠道，严格保密需求走私有仓 + 书面许可。

## 4. 优先级路线图

### v1.1（近期，低风险高收益）
- 第三方耳机页增加媒体控制（播放/暂停/上一首/下一首，经 MediaController/通知使用权）、A2DP 播放状态与标准 BLE 扩展特征（0x2A28/0x2BED/0x2A50）。
- Fast Pair 0xFE2C 电量被动解析（有则展示、无则静默）。
- 开发者诊断：一键生成“问题摘要”（连接失败阶段、错误码、固件版本对比），支持保存到文件（SAF）。
- Flutter：接入 MethodChannel 占位与平台能力探测；CI 六平台产物稳定化（签名为可选 Secrets）；Web 部署 GitHub Pages 预览。

### v1.2（中期）
- Android 17 CDM 关联/断开路径与隐藏 API 回退；LE Audio 只读展示。
- 桌面端 BLE 只读电量/设备信息（CoreBluetooth/WinRT/BlueZ 之一先落地）；Flutter 多端复用诊断/固件/更新。
- 设备配置导出/导入（品牌、偏好、固件缓存），不包含密钥/序列号。
- 自动化 Intent/Shortcuts 与 Wear OS 轻量伴侣原型。

### v2.0（长期）
- 统一协议能力矩阵与插件化品牌适配（每个品牌独立模块 + 明确合规审查）；若获得厂商授权 SDK，再接入官方固件 OTA/私有控制。
- 本地模型诊断摘要（可选模块、完全离线）。
- 多语言正式发布、可复现构建与供应链证明、硬件回归实验室矩阵（各品牌真机 + 多种 ROM）。

## 5. 衡量指标

- **质量**：连接成功率（真机矩阵）、崩溃率、CI 六平台通过率、单测数量（当前 Java 66 + Rust 86+1 + Flutter 7）、fuzz 无崩溃时长。
- **体验**：首次连接步数、开盖弹窗延迟、耗电（前台服务唤醒次数）、包体大小。
- **合规**：第三方许可清单 100% 覆盖、无密钥/隐私泄漏、每次发布附 SHA-256 与安全说明。

## 6. 本轮（1.0.0）已落地的自迭代

- 建立多品牌识别与第三方 BLE 管理（OPPO/华为/vivo 等），补齐 ColorOS/HarmonyOS/OriginOS 权限引导。
- 自更新闭环 + 安全校验 + 只读固件升级助手 + 开发者诊断 + Apple×极客 UI 壳子 + 完整法律/隐私/安全文档。
- 独立 Flutter 多端工程、响应式壳子与纯 Dart 核心、六平台 CI、Web 实测渲染。
- 后续迭代按上述 P0/P1 顺序推进，每一步以真机/模拟器/CI 证据为准，不以文档替代实现。

### 3.6 与小米 Watch S3（Vela QuickApp）的衔接

- 调研结论：Watch S3 运行 Vela OS，固件签名且无公开自定义 ROM 生态，不建议替换 OS；官方 QuickApp（`.ux` → `.rpk`，`aiot-toolkit`，设计宽度 466）可开发表盘/控制面板/小工具，手机↔手表通过 `@system.interconnect`（RPK 与手机端证书需匹配）。
- 1.0.2 已落地的最小前置铺垫：`DeviceProfiles` 分类与手表/手环识别、防误连耳机协议、连接页“预留”条目与设备中枢提示；未引入任何手表 UI 或额外依赖。
- 后续验证顺序：Vela QuickApp 最小包 + 模拟器 + S3 实机；确认可用的 `@system` API 白名单与手机侧互联证书/权限；若互联受限，降级为手表本地工具/健康展示 + 手机标准 BLE 数据入口；不刷固件、不绕过签名。
