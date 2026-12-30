# 构建可复现性与模糊测试调研结论（v2.6.0）

> 调研日期：2026-12-30。本文只记录结论与证据，不引入新工具、不改构建管线行为（除 SHA256SUMS 生成外）。

## 一、可复现构建（reproducible build）

**结论：当前 `build.sh` 管线在本机已经是位级可复现的，无需额外改造。**

### 实证

同一棵源码树（未做任何改动）连续构建两次，输出到不同目录：

```
9ccd42648f34994ed570a8a97b5d23db96104c6145bf75132fbb74465ac51d25  TingLan-v2.5.2.apk（第一次）
9ccd42648f34994ed570a8a97b5d23db96104c6145bf75132fbb74465ac51d25  TingLan-v2.5.2.apk（第二次）
```

`cmp` 逐字节一致。用 `unzip -l` 检查，APK 内全部条目的时间戳均为 `01-01-1980`（epoch 归一化），
即 aapt / zipalign 不携带构建时刻的 DOS 时间——这是可复现的关键前提，且已由工具链天然满足。

### 可复现性的依赖条件（换环境时逐条核对）

| 条件 | 当前值 | 破坏方式 |
| --- | --- | --- |
| JDK | 17.0.21.1+2（`~/local/toolchain`，javac `-source 8 -target 8`） | 换 JDK 版本可能改变 class 元数据 |
| 平台 jar | android-35（javac）+ android-30（aapt） | 换 SDK 版本改变资源/类引用 |
| build-tools | 30.0.3（aapt / zipalign / apksigner） | 换版本改变打包细节 |
| D8 | `tools/r8.jar` 固定副本 | 换 r8 版本改变 dex 输出 |
| 签名密钥 | `~/.podbridge/release.jks`（固定别名 podbridge） | 换密钥必然改变签名块 |
| 源文件排序 | `find … | LC_ALL=C sort`（已固定 locale） | 依赖环境 locale 会引入不确定性 |
| zip 时间戳 | 工具链归一化为 epoch | 若改用普通 `zip` 命令会带入 mtime |

### 对外验证通道（本版新增）

- `build.sh` 现在在输出目录生成 `SHA256SUMS`（`shasum -a 256` 标准格式，只含 APK 一行），
  随 GitHub Release 作为第二资产上传；用户可用 `shasum -a 256 -c SHA256SUMS` 自行核验。
- 应用内自更新（`AppUpdater` / `UpdateFeed`）本就校验 GitHub 资产 digest，且 `pickApk`
  只挑选 `.apk` 资产，新增 `SHA256SUMS` 资产不影响更新校验逻辑。
- 注意：可复现 ≠ 与历史 Release 相同。v2.4.x–v2.5.x 各版 APK 大小相同（491,555 B）但
  sha256 不同，是因为源码逐版变化；同一版源码在本机重复构建才应逐字节一致（已实证）。

## 二、模糊测试（fuzz）

**结论：本版不实现 fuzz；推荐方案是仓库内纯 Java 随机字节测试器（零新增依赖），列为后续小版本候选。**

现状核查：`cargo-fuzz` 与 Jazzer 均未安装（`command -v` 为空），按"禁止重复安装/不随手装新工具"
的铁律，本版不引入任何 fuzz 框架。

### 候选方案对比

1. **仓库内纯 Java 随机测试器（推荐）**：约百行代码，向纯 Java 协议核心
   （`HeartRate.Connection.process`、`FastPair` 解析、`ThirdPartyInfo.parseBatteryLevelStatus`、
   `HearingLog.decode`、`Automation`、`XiaomiOta` 帧）灌入随机/变异/截断字节，断言：
   不抛未捕获异常、不死循环（看门狗限时）、不变量保持（bpm 范围、电量范围、长度边界）。
   零依赖、可挂进 `test.sh`（如 `FUZZ=1` 或轮数参数），与现有 CoreTests 风格一致。
2. **Jazzer（覆盖率引导）**：需要 Java agent 与外部依赖下载，违背"不新增安装"约束；
   收益（覆盖率反馈）对本项目这种小型解析面而言有限。
3. **cargo-fuzz（Rust 参考核心）**：需要 nightly + libfuzzer 工具链安装；且 Rust core 只是
   参考实现， fuzz 它不能直接保护 Java 生产代码。

### 建议

未来单独一个小版本落地方案 1：随机种子固定可重放、每轮解码结果做不变量断言、
失败时打印十六进制输入便于回归。不在 v2.6.0 范围内，避免扩大本版改动面。

**后续（v2.6.1，已完成）**：方案 1 已落地为 `test/java/com/podbridge/app/core/FuzzTests.java`
（固定种子 `0x5a2bed26`，`FUZZ=1 ./test.sh` 启用，`FUZZ_ROUNDS=N` 覆盖轮数），覆盖本节列出的
全部六个目标；100,000 轮/目标压测零违例。

## 三、v2.6.0 其余改动备忘

- **Widget 深链参数化**：`PodWidgets.widgetRootRoute(kind)` —— 2×2 电量与 4×2 设备卡点击
  根区域进「控制」页（电量详情与聆听模式所在），4×1 状态条仍进「首页」；
  `BaseWidgetProvider.openHome` 重构为 `openRoute(context, route)`，模式切换不可用时的
  兜底跳转同样落到「控制」页。所有 route 仍经 `MainActivity.normalizeRoute` 校验，
  未知值一律回首页，不会把用户 stranded。
- **build.sh SHA256SUMS**：见上文"对外验证通道"。