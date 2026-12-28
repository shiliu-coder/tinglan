## 2.0.2 可用性打磨记录（2026-12-29）

- **对比度**：`colors.xml` 浅色主题 `green` / `warn` / `danger` 改为深色文字色，新增 `greenFill` / `warnFill` / `dangerFill` 给开关、电池图标、圆环等填充元素；`Ui` 主题强调色重新按对比度取值，`Ui.onAccentColor()` 深色模式返回 `#111111`。`ConnectPage`、`SettingsPage` 的 `appVersion()` 兜底与 `AppUpdater` User-Agent 同步为 2.0.2。
- **布局健壮性**：`Ui.kv` 用 `Paint.measureText` 估算宽度，值超过 16 字符或超过可用宽度 92% 时改为上下堆叠（仅适配 `Page.addCard` 标准边距的全屏页面，多窗口不在范围内）；`BatteryRingView` 按宽度缩放数值/标签字号并支持 `-1` 未知电量；`SegmentedControl` 文本自适应 10–13sp、最小 40dp 高，通透模式四段标签压缩为“标准 / 人声 / 环境 / 人声+”；折叠卡标题最小高度 48dp；长设备名/标题单行省略。
- **整行触控**：`AppleSwitch.toggle()` 供行点击调用，`Ui.switchItem` 整行绑定 `clickable`（开关自身仍独立响应）；权限行、授权行、引导权限行整行可点；`SettingsPage.bind` 同步行 `enabled` 状态。
- **权限续接**：`Page.onPermissionResult()` 默认空实现，`MainActivity.onRequestPermissionsResult` 在刷新前调用 `rt.onPermissionsChanged()` 并转发给当前页；`HomePage` / `DevicePage` 记录 `findAfterPermission`，授权返回后若权限就绪自动开始查找；`ConnectPage` 记录 `scanAfterPermission`，授权返回后自动开始扫描。
- **查找状态**：`PodRuntime.clearFindState()` 在连接/断开入口清理 `finding`、`scanRssi`、`scanError` 与 demo 定时器；`connect()` 后调用 `updateScan()`。
- **设备页**：AirPods 卡片顺序调整为 降噪 → 查找 → 媒体 → 常用功能 → 听力保护（开关+上限合并）→ 更多功能（折叠）→ 头部手势；媒体卡新增 `mediaInfo` 播放标题（`bindMediaInfo` 只在 bind 时刷新，不轮询）；小米按 控制/音效/高级/信息 分栏，`TOGGLE_COMMON`/`TOGGLE_MORE`/`PPE_TOGGLE_DEF` 拆分，`addXiaomiAdvSwitch` 复用开关行；自定义 EQ 增加 `xmEqDirty`/`xmEqPending` 状态机（应用/重置防重复提交、15s 超时恢复设备值、设备快照推进/错误/目标值读回确认后结束 pending），设备切换或断开时 `resetXmEqState()`。
- **首页/设置**：`HomePage.buildToolGrid` 按品牌分支；`buildOptimizationCard` 改为可折叠并保留展开态；固件卡按钮并排；更新横幅在 `us.error` 非空时显示错误并提供“重试下载”；`SettingsPage` 把“权限与保活”移到“应用与系统”卡，新增蓝牙权限行并纳入摘要，耳机空态按小米/第三方给出说明与跳转，`bindUpdateCard` 进行中状态用 `Ui.accentColor`，`swDevMode` 同步从更新卡移到 `bind` 统一处理，均衡器预设回调去掉覆盖选中项的多余调用。
- **风险与未验证**：自定义 EQ 状态机依赖 `XiaomiState.updatedAt`/错误文案含“均衡”，真实设备链路未回归；整行开关点击与 Switch 自身点击是两条独立路径（子视图消费触摸，不会双触发）；模拟器验证见 README 2.0.2 节；release 2.0.2 已发布。

## 2.0.1 维护记录（2026-12-29）

- `Ui.item` 启用态整行可点（禁用态 row disabled），避免大标题/说明不可点；按钮点击仍走自身 listener，不会重复触发（Android 子视图消费点击）。
- `Page.addCard` 返回卡片 view 供 `DevicePage` 捕获 `findCardView`；`setDeviceTab(0)` 在 `rt.isFinding()` 时 post 平滑滚动到查找卡片，普通进入仍回到顶部。
- `SettingsPage.key` 增加通知/电池权限与 `AppUpdater.State`（hasUpdate/readyToInstall/downloading/latestVersion），修复中心页摘要不随授权/更新状态刷新的问题；仅 hub 摘要需要结构重建，未引入额外页面重建开销。
- `MediaKeys.nowPlaying` 读取活动 MediaController 的标题/歌手，异常与无权限返回 null；首页仅在有通知使用权时展示，并在 bind 刷新。
- `PodTileService`：第三方耳机不再调用 `cycleListeningMode()`（第三方模式 no-op 但旧 UI 读取 AACP 状态会误导），改为打开听澜；仅 AirPods/小米显示可切换 Active 态。
- 使用指南/扫描错误文案随 2.0 导航命名更新。测试与模拟器验证见 README 2.0.1 节；release 2.0.1 已发布。

# 2.0.0 App 整体重构审查记录（2026-12-29）

范围：原生 Android 全部 UI 层 + `PodRuntime` 新增能力（后续仅维护 Android；Flutter 多端实验已停止并清理）。

## 架构与业务流程变化

- **导航**：`MainActivity` 4 Tab（首页/控制/设备/设置）；`Page.onBack()` 让设置子页拦截系统返回；`Host.openDeviceTab(index)` 与 `Host.openSettingsSubpage(id)` 提供跨页深链；首次启动由 `OnboardingActivity` 接管，完成后带 `tab` extra 回到 `MainActivity`。
- **首页**：`HomePage` 基于 `PodRuntime` 快照做结构 key 重建 + 就地 bind；包含活跃设备主卡、快捷降噪/媒体、固件卡、电量趋势、已配对设备切换、更新横幅、体验优化卡；`AppUpdater.Listener` 在页面销毁时注销。
- **设置中心**：`SettingsPage` 以 `settingsSubpage` 分派；所有原设置控件绑定逻辑保留在 `bind()` 统一处理，子页切换通过 `themeChanged()` 重建。
- **设备中心**：`ConnectPage` 条件渲染状态卡；设备/扫描结果统一 `deviceRow`；权限、蓝牙、配对超时/回调逻辑未改动；成功后跳转控制页（tab 1）。
- **数据**：`BatterySample` 增加可选 `address`，`batteryHistoryFor(addr, includeLegacy)` 按设备过滤；`recordBatteryValues` 去重逻辑包含地址；小米/第三方电量发布点写入历史；旧 JSON 无 `a` 字段兼容。
- **命名**：`renameXiaomi` 以 `xiaomi.name.<ADDRESS>` 持久化并尝试写入系统别名；`handleXiaomiReady` 优先使用自定义名称，避免被设备上报名称覆盖。
- **低电量**：`checkThirdPartyLowBattery` 复用 `lowBatteryThreshold()` 与 `PodNotify.alert`，连接/权限刷新时重置触发状态。
- **首启引导**：`OnboardingActivity` 不导出；权限请求使用独立 requestCode；`onBackPressed` 在引导内回退步骤；完成后写入 `onboarding.done`。

## 风险点与确认

- `Ui.clickable` 增加 `OnTouchListener` 做按压缩放并返回 false，不拦截点击与滚动；已验证首页/设置滚动正常。
- 首页主卡 `StageWavesView` 与 `BatteryRingView` 的 ValueAnimator 均在 `onDetachedFromWindow` 取消，避免页面销毁后泄漏；`BatteryRingView` 数值变化动画 520ms、充电状态变化时不延迟。
- `Page.applyCardBackground` 给卡片设置 0.9dp elevation；玻璃/实心背景均复用同一路径，折叠卡也复用。
- 背景样式兼容：原 `4 = 相册图片` 保持存储值不变，新 `5 = 极光`；UI 显示顺序把极光放前、相册图片映射到 index 5，避免旧用户自定义背景被改义。
- `MainActivity` 首启判断：仅 release 无 extra 且 `onboarding.done=false` 才强制引导；debug 的 preview/demo/tab/updateFeed/debugFrame 跳过；`--ez onboarding true` 强制进入；replay 不重置完成标记。
- 未验证边界：真机蓝牙链路、HyperOS 权限页跳转、系统安装器更新、通知使用权真实媒体会话（模拟器无真实蓝牙耳机与媒体会话）；以上仍沿用 1.0.x 已通过代码路径，但需真机回归确认。

## 验证

- Java 67 + Rust 86+1 通过；2.0.0 release APK 生成并通过签名校验。
- 模拟器（nwsim35 API 35）第一轮：全新安装三步引导（截图核对三页文案/布局）、引导完成跳转首页与设备页、首页未连接/连接三品牌、设备中心两种权限态、设置中心 + 外观/耳机/权限/关于子页、主题色切换实时预览、深色模式、小米重命名保存；logcat 无 `FATAL EXCEPTION` / `E TingLan`。
- 第二轮：2.0.0 release 覆盖安装后清除数据验证全新引导 → 前往设备页；首页 AirPods 媒体按钮（通知使用权授予后）+ 查找耳机跳转；无崩溃。

# 1.0.0 代码审查与业务流程分析

审查范围：`app/` 原生 Android 全部源码、`build.sh` / `test.sh`、清单与资源、1.0.0 新增文档；
重点覆盖多品牌路由、第三方 BLE、GitHub 自更新、固件只读助手、开发者诊断、UI 壳子与安全面。

## 1. 关键业务流程

### 1.1 AirPods（AACP / L2CAP）

`connect(address)` → `resolveXiaomi?` 否 → `resolveThirdPartyBrand?` 否 → AirPods 分支
（关闭第三方/小米会话，保存 `device.brand=airpods`）→ `L2capClient.open(PSM 0x1001)` →
`handleOpen` 创建 `Session`、启动序列 `scheduleStartup`（电量/入耳/已连接设备/音频源请求，30s 轮询）→
事件分发（入耳自动播放/暂停、柄键媒体、对话感知 ducking、头部手势、InfoEvent 后 Apple ATT / BLE HR 切换）→
断线 `handleClosed` 按自动重连开关最多 5 次退避重连；用户 `disconnect()` 取消重连与通知。
1.0.0 仅在此路径外围增加：诊断事件、重命名相关显示、统一品牌资源；核心协议逻辑保持不变，66 项 Java + 86+1 Rust 回归通过。

### 1.2 小米 / Redmi / POCO（RCSP）

`resolveXiaomi`（当前会话/偏好品牌/profile/远端名）→ `connectXiaomi`（关闭第三方通道、重置小米快照）→
`XiaomiClient`（RFCOMM，失败回退 BLE GATT AF00）→ `handleXiaomiReady` 应用目标信息 + 配置 →
`startXiaomiPoll` 定时刷新 → 高级配置写入采用“写后读回校验”，失败回退设备值并提示。
1.0.0 新增语义：固件目录展示只读对照（区域/版本/来源）；连接切换到第三方/AirPods 时清理小米轮询与通道；
演示数据仍覆盖全部高级配置项。

### 1.3 第三方耳机（OPPO / 一加 / realme / 华为 / 荣耀 / vivo / iQOO）

```
UI 连接 → connect(addr)
  → resolveThirdPartyBrand(addr)  // 当前会话品牌 / 偏好 KEY_BRAND / profiles / 远端名称
  → connectThirdParty(addr, brand)
      ├─ 清理小米/旧第三方/旧 L2CAP 会话（postSession teardownSession）
      ├─ 重置 ThirdPartyState（name/address/battery/model/...）
      ├─ KEY_ADDRESS + KEY_BRAND 持久化，rememberProfile，PodService 保活
      └─ thirdPartyClient.open(adapter, addr, listener)
            ├─ connectGatt(TRANSPORT_LE) + 发现 0x180F / 0x180A
            ├─ 通知订阅 CCCD（写失败/无 CCCD → 立即进入读队列；成功 → 700ms 兜底）
            ├─ 串行读取：0x2A19 电量 → 0x2A29 厂商 → 0x2A24 型号 → 0x2A26 固件 → 0x2A25 序列号
            └─ 通知变化更新电量
  回调全部 post 到主线程并按 connectGeneration 丢弃过期会话
      ├─ onGattState(true)  → connection=CONNECTED，保持服务
      ├─ onBattery/onInfo  → 更新快照、通知、组件
      ├─ onUnavailable      → CONNECTING 且系统音频未连：handleThirdPartyClosed；
      │                       系统音频已连：保持 CONNECTED，页面显示“标准 BLE 服务不可用”提示
      └─ onClosed           → 系统音频仍在：仅标记 BLE 断开；否则断开并走 autoReconnect 退避
```

其它入口：`rename` → `renameThirdParty`（尝试 `HiddenApi.setAlias`，失败提示仅应用内生效）；
`disconnect` 关闭 GATT 并保留品牌偏好（自动重连可恢复）；`apply/toggle/request/setEq/setTone` 在第三方模式下全部 no-op，
避免 UI 误触写入不存在的私有协议；`updateScan` 在第三方模式下停止 AirPods 扫描；通知/桌面组件展示单电量快照；
诊断报告脱敏地址/序列号。私有 ANC/EQ/多点未实现（原因见 `LEGAL.md` §4）。

### 1.4 GitHub 自更新

```
MainActivity.onCreate/onResume/onNewIntent
  → AppUpdater.onAppStart()
      ├─ 若已有 hasUpdate 且允许网络策略 → startDownloadAsync(false)
      └─ 30 分钟内未检查且开启自动检查 → checkNow(false)
手动「检查更新」→ checkNow(true)
  → GET api.github.com/repos/shiliu-coder/tinglan/releases/latest (HTTPS, 512KB 上限, 9s/12s 超时)
  → UpdateFeed.parseRelease → 点分数字比较 (忽略 debug APK)
  → 有新版本且允许下载（手动无视 Wi-Fi 限制；自动遵循仅 Wi-Fi）→ startDownloadAsync
      → 单线程下载 .part，进度只读限频 publish，超 200MB 中止
      → 计算 SHA-256（期望值来自 GitHub asset digest，若提供）
      → rename 为 tinglan-update.apk
      → verifyApk：包名 == com.podbridge.app；versionCode > 当前；签名证书 SHA-256 与已安装一致
      → ready=true（仅此时 UI 显示「安装更新」）
「安装更新」→ installReady()
  → canRequestPackageInstalls? 否 → 打开“安装未知应用”设置
  → 再次 verifyApk → ACTION_VIEW(content://com.podbridge.app.updatefile/tinglan-update.apk,
     application/vnd.android.package-archive, FLAG_GRANT_READ_URI_PERMISSION)
  → 系统 PackageInstaller 确认界面 → 用户点“更新”才真正安装
```

安全边界：`UpdateFileProvider` `exported=false` + `grantUriPermissions=true`，只允许固定文件名且仅 `r` 模式；
下载源默认只允许 `https://github.com` / `*.github.com` / `*.githubusercontent.com`（debug 额外允许回环/10.0.2.2 明文用于测试）；
不读取/不内嵌 token；失败时清理 `.part` 会话临时文件；服务端 digest 与签名双重校验。

### 1.5 固件只读升级助手

`checkFirmwareUpdates`（用户主动）→ Apple 支持页 HTML + MiBudsM8 README → `Firmware.parseAppleSupport` /
`parseXiaomiReadme`（校验 VID/PID/版本，解析区域与 MD5，链接仅做相对路径解析且拒绝 `..`）→ 持久化缓存 →
`Firmware.checkApple/checkXiaomi` 与内置基线回退。
UI：设备页固件卡片显示状态/当前/目录/来源/上次检查；「固件详情」仅展示版本、区域与来源说明；
「升级指引」展示通用检查清单 + 品牌官方通道；「打开官方 App / 打开小米耳机」按包名列表尝试启动；
AirPods 提供 Apple 官方支持页；第三方设备页内嵌同一检查清单并可跳转官方 App。
不下载、不保存、不解压、不写入固件；不暴露 MiBudsM8 固件下载链接/复制按钮。

### 1.6 开发者模式与诊断

`setDeveloperMode(true)` → prefs + `notifyChanged` → `SettingsPage.key` 变化重建开发者卡片，`MainActivity.refreshChrome`
显示等宽遥测条（AirPods AACP / 小米 RCSP / 第三方 GATT / DEMO / 心率 / 固件 / 链路）。
关键事件写入内存环形缓冲（240 条，`PodRuntime.diag`）；`Diag.collect` 汇总应用/设备/ROM、运行状态、
AirPods/Xiaomi/第三方/ATT/心率/固件/更新状态、最近事件、崩溃日志、最近 300 条协议帧；地址/序列号中间位脱敏，
不包含 IRK/ENC/签名密钥/token；导出到剪贴板并拉起系统分享面板。

## 2. 审查中发现并修复的问题

| # | 位置 | 问题 | 处理 |
|---|---|---|---|
| 1 | `ThirdPartyClient.onServicesDiscovered` | CCCD `writeDescriptor` 返回 false 时 `descriptorDone=true` 但读队列未启动，电池/设备信息永远不读 | 区分 `cccdWriteStarted`，失败/无 CCCD 立即 `queueAndRead`；成功 700ms 兜底 |
| 2 | `AppUpdater`（初版 DownloadManager） | 模拟器/离线网络未标记 VALIDATED 时 DownloadManager 永久 pending；进度/校验不可控 | 改为应用内单线程 HTTPS 流式下载 + `UpdateFileProvider`；实测下载→校验→系统安装器→安装 1.0.1 成功 |
| 3 | `AppUpdater.downloadNow` | 手动下载在移动网络下被“仅 Wi-Fi”阻止 | 手动显式下载允许移动网络；自动检查仍遵守仅 Wi-Fi；Wi-Fi 恢复后 `onAppStart` 自动续下 |
| 4 | `AppUpdater.installReady` | 安装前文件可能被替换/过期 | 安装前再次执行 `verifyApk`；新版本检查时清理旧的 ready 文件；启动时清理已安装版本的过期 ready 状态 |
| 5 | `BaseWidgetProvider` | widget provider 因系统要求导出，第三方 App 可伪造 `WIDGET_CYCLE/REFRESH` 广播 | 每安装生成 128-bit 随机 token，PendingIntent 附带，接收端常量时间比较校验 |
| 6 | 固件详情 UI（初版） | 展示/复制/打开 MiBudsM8 社区固件下载链接与 MD5，存在安全误导（社区 MD5 ≠ 厂商签名）与版权/合规风险 | 调研后改为只读助手：移除链接/复制/下载，仅展示版本/区域/对照说明；官方 App 跳转 |
| 7 | `DevicePage` 第三方页 | `tpGuide` 只引用短说明且无跳转；固件/升级流程不完整 | 复用完整检查清单与官方 App 跳转按钮；小米固件卡片增加“打开小米耳机” |
| 8 | `SettingsPage` 开发者/更新卡片监听 | 页面销毁时需注销 `AppUpdater.Listener` 避免泄漏 | `onDestroy` 移除监听 |
| 9 | `SettingsPage.key` | 第三方连接/开发者模式切换未进入结构 key，页面可能不重建 | key 增加 dev 标记与 third-party 分支；连接状态下不渲染 AirPods 专属分区 |
| 10 | `PodRuntime.diagReport` | 直接输出 infoFields 会包含序列号 | 序列号与地址统一脱敏；更新/固件/心率/ATT 状态纳入报告 |
| 11 | `ThirdPartyClient` 回调 | Android 13+ 4 参回调与旧 3 参回调并存，担心重复处理 | 4 参/3 参分别直接处理且不调用 super，避免双回调；编译/逻辑复核通过 |
| 12 | `AppUpdater` 旧 `State.downloadId` | 移除 DownloadManager 后字段冗余 | 清理 State 与 prefs 旧字段引用；Diag/Settings 仅使用仍存在字段 |

## 3. 业务流程一致性检查

- 连接互斥：AirPods / 小米 / 第三方 / Demo 四种模式切换时会关闭其余通道、清理轮询/定时器/扫描并自增 `connectGeneration`；
  旧回调按代次丢弃。`clearDemo` / `disconnect` / `connectXiaomi` / `connectThirdParty` 路径复查通过。
- 状态持久化：`KEY_ADDRESS/KEY_NAME/KEY_BRAND/profiles` 在重连、开机、覆盖升级后保持一致；包名与签名不变使 0.9.x→1.0.0 可覆盖安装。
- 通知/桌面组件/灵动岛：Xiaomi、第三方、AirPods 三分支均生成快照；第三方单电量写入 `single`，通知显示“电量 N%”。
- 权限降级：第三方仅需蓝牙连接/扫描；未开放标准 BLE 服务时保留系统音频连接并显示说明；`REQUEST_INSTALL_PACKAGES` 仅自更新使用。
- 本地化/命名：所有用户可见文本统一“听澜 / TingLan”，包名/内部类名保留并在 `TRADEMARKS.md`/README 说明。

## 4. 测试与模拟器证据

- `./test.sh`：Java **66** 项 + Rust **86+1** 项全部通过（Firmware 新增链接/区域/MD5/路径穿越拒绝、Brands、MiniJson、UpdateFeed）。
- 模拟器（Android 15 / API 35，`nwsim35`，debug）：
  - `--es preview thirdparty`：顶栏 `◆ 听澜` / `BLE·GATT` / `已连接`；OPPO Enco X3 76% 电量、设备信息、固件只读清单；
  - 开发者模式：遥测条 `LINK:UP · GATT/OPPO · BAT:76% · FW:1.0.0.120 · DEV:ON`；诊断弹窗显示脱敏地址 `DE***PO` / 序列号 `DE***01` / `AA:BB:**:**:**:FF`，无密钥；
  - `--es preview xiaomi`：RCSP 遥测、三电量、固件卡片三按钮、固件详情弹窗无下载链接；
  - `--es demo true`：DEMO/AACP 遥测与演示设备页正常；
  - 自更新：本地 mock feed v1.0.1 → 下载完成 `update.ready=true` → “安装更新”拉起 `PackageInstallerActivity` 显示“听澜 / 是否更新此应用” → 点 UPDATE 后 `versionCode=101 / versionName=1.0.1`；篡改 SHA feed（v1.0.2）→ `update.ready=false`。
- 全流程 logcat 无 `FATAL EXCEPTION`，应用无 `crash.txt`。

## 5. 剩余风险与后续

1. 无真机：AirPods Pro 3 / 小米 / OPPO / 华为 / vivo 的真实 L2CAP/RCSP/GATT 会话、第三方 BLE 服务开放度、
   `hidden setAlias` 与真机系统安装器仍需实体设备回归（与 0.9.x 相同阻塞）。
2. 第三方私有协议（ANC/EQ/多点/佩戴）未实现是合规/稳定决策；若未来获得厂商授权 SDK 或明确许可，可作为独立插件加入。
3. 自更新依赖 GitHub 公开仓库与匿名 API 限流（60 次/小时/IP）；如仓库转私有需改用公开 Release 镜像或授权分发方案。
4. 公开仓库无法从技术上阻止 Claude/Anthropic 抓取，仅能依靠 `LICENSE` Part B 合同/版权约束；严格隔离需私有仓库 + 书面许可（见 `LEGAL.md`）。
5. （历史）Flutter 多端实验已停止并清理：本地 SDK/工程/缓存已移除，GitHub 实验仓库转私有并归档；后续仅维护 Android 原生版本。

## 6. 1.0.1 布局/交互审查与修复（仅 Android）

**评审发现的不合理点**
1. 底部 Tab 顺序为「设备 / 设置 / 连接」，中间是设置、连接在最右，不符合“连接设备 → 控制 → 设置”的操作路径。
2. AirPods 设备页把心率（即使未启用也完整展开）放在第二位，固件与设备信息被推到下半屏；底部「本应用行为」与设置页重复。
3. 小米设备页平铺 20+ 张卡片：自定义 EQ、空间音频、通话提示音、触控、贴合度等低频设置与核心降噪/电量混在一起，滚动成本很高。
4. 第三方页把完整升级检查清单直接铺在页面中部，`固件与升级` 过于冗长；缺少媒体控制入口。
5. 连接页把权限、蓝牙状态、已配对列表、说明、添加新耳机揉在两张卡片里，配对指引位于扫描按钮之前，主操作不突出；设置页权限引导（最多 5 行 + 提示）占据首屏，真正的常用设置被压到下方。
6. 折叠卡片初版把 `content` 设为 GONE 但保留 Card padding，出现空白圆角条。

**已修复**
- Tab 顺序与 kicker、权限刷新索引统一改为 设备(0) / 连接(1) / 设置(2)；`DevicePage` 所有 `switchTab` 目标由 2 → 1。
- AirPods 页重排并在设备卡提供「刷新状态」；移除重复「本应用行为」卡；心率改为可折叠（默认随启用状态）。
- 小米页分组折叠并保留展开状态；主卡片顺序为 电量/降噪/均衡/常用开关/固件/高级折叠区/查找。
- 第三方页新增媒体控制（MediaKeys 经 PodRuntime 暴露）；固件提示改紧凑卡片 + 弹窗详情/升级指引。
- 连接页拆为 4 张职责单一卡片，扫描按钮置顶；设置页权限块后移，调试日志统一到开发者卡片。
- `Page.addCollapsibleCard` 改为折叠整张 Card（无残留空白条），展开状态 Map 持久化于页面实例。

**验证**：`./test.sh` 通过；模拟器截图核对 AirPods/小米/第三方/连接/设置新布局，验证小米折叠展开、第三方页媒体按钮无崩溃；版本 1.0.1（versionCode 101）release 构建并发布。

## 7. 1.0.2 耳机模块细化与设备中枢铺垫审查

- **需求聚焦**：只迭代蓝牙耳机管理；手表/手环仅做分类、隔离和占位，不增加新页面，避免 1.0.1 清理后的信息架构再次膨胀。
- **防误连**：`DeviceProfiles.kindOf` 让 watch/band 优先于品牌匹配；`resolveXiaomi` / `resolveThirdPartyBrand` / `connect` 三处拦截，防止 “Xiaomi Watch S3 / HUAWEI WATCH / Mi Band” 被当成小米/华为耳机走 RCSP/标准 BLE 路径；`bondedDevices` 同步清空其耳机标记。
- **第三方 BLE 扩展**：新增 0x2A28/0x2A23/0x2A50 可选读取，保持原 CCCD/超时/代次逻辑；`reading` 改 volatile 支撑 60s 周期刷新；轮询在 gatt 连接/电量回调时确保启动，在关闭/断开/切换/清空演示时停止，避免切换小米/AirPods 后残留回调。
- **测试**：DeviceProfiles 单测覆盖耳机/手表/手环/自有硬件/未知与提示文案；Java 67 + Rust 86+1 通过；模拟器验证扩展字段与页面无崩溃。

## 8. 1.0.3 功能板块二次重构审查

- **问题**：1.0.2 的 AirPods 页仍有 10+ 卡片长滚动；小米页虽有折叠但首次打开仍纵向堆叠；设置页把外观、行为、耳机控制（10+ 卡）、权限、更新、开发者、关于串在一条长页里，分类边界不清；断开连接时设备页仍渲染空电量/空心率卡片。
- **重构**：设备页固定概要卡 + 页内分栏（AirPods 控制/健康/信息，小米 控制/音效/高级/信息，第三方 控制/信息），切换用 `themeChanged()` 重建并回顶；设备模式切换（`lastDeviceContext`）自动归零分栏；未连接早退只留引导卡；小米新增设备信息卡，移除嵌套折叠（改由分栏承载）。
- **设置页**：顶部 通用/耳机/权限 分段；耳机分类仅 AirPods 连接时出现，未连接自动回通用；各分类字段独立重建、`bind` 全量空值保护；`settingsCategory` 纳入结构 key。
- **细节**：顶栏状态胶囊带电量的展示；连接页系统与协议卡默认折叠；所有品牌动态字段在折叠/非当前分栏时保持 `bind` 安全（字段为 null 时已有判空或 Map 为空）。
- **验证**：Java 67 + Rust 86+1；模拟器逐分栏截图与切换、设置分类切换、第三方/连接页无崩溃；1.0.3 release 发布。
