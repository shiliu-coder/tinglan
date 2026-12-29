# 法律、版权与开源合规评估（1.0.0 整改记录）

> 本文是项目自查与整改记录，不构成律师法律意见。正式公开分发/商业化前，建议就具体司法辖区咨询知识产权律师。
>
> **范围变更（2026-12-29，用户明确要求）**：① 取消固件只读限制：小米 / Redmi / POCO 提供实验性 RCSP OTA（用户主动下载或选择固件、MD5 校验、二次风险确认后写入；不内置固件二进制，不绕过厂商签名）；AirPods / Beats / OPPO / 华为 / vivo 仍不提供应用内刷写；② OPPO/华为/vivo 仅标准 BLE + 系统音频管理，不做私有 ANC/EQ/多点协议。

## 1. 版权与代码来源

| 项目 | 现状 | 整改/结论 |
|---|---|---|
| 应用源码（Java / Rust / 资源） | 独立编写；协议常量、帧格式、opcode、BLE UUID/属性等为公开事实与规范 | 未复制 LibrePods、PairFree、OpenFreebuds、Gadgetbridge、QuickBuds、EncoDeck、HyperEars 等 GPL/AGPL 项目源码；README 与 THIRD_PARTY_NOTICES 已列明“仅参考公开协议笔记/事实” |
| 图标与 UI 素材 | 全部为原创 Android vector path / 自绘控件，不使用 SF Symbols、厂商 Logo、耳机产品图 | 无第三方美术素材 |
| 第三方库 | `org.lsposed.hiddenapibypass:hiddenapibypass:6.2`（Apache-2.0） | 保留版权声明与 Apache-2.0 全文（`LICENSE-APACHE-2.0.txt`），`THIRD_PARTY_NOTICES.md` 说明用途与来源；不修改库 |
| 小米固件表 / Apple 固件页 | 仅使用版本号、区域、MD5、链接等事实数据并注明来源 | 不打包固件二进制；Apple 页面仅在线解析；MiBudsM8 索引注明出处；用户可离线基线回退 |
| 旧版原型目录 `android/`、`shell/`、`web/` | 早期自写脚手架，无第三方代码 | 保留作历史归档，不在 1.0.0 构建中使用；不引入额外许可义务 |
| Git 历史敏感信息 | 已扫描无 token / 私钥 / 签名库 / 个人路径提交 | 签名文件（`~/.podbridge/release.jks`、`release.pass`）永不入库；`.gitignore` 已忽略 `dist/`、`build/`、`tools/` |

## 2. 开源协议选择与“禁止 Claude 读取”的冲突

**结论：标准 OSI 开源协议无法同时满足“禁止 Claude/Anthropic 生态读取”的要求。**

- Apache-2.0、MIT 等 OSI 协议不允许按实体/用途歧视（field-of-use / entity 限制）；若在 Apache-2.0 之外附加“禁止 Anthropic 读取”条款，该协议就不再是 OSI 认可的开源协议，只能称为 **source-available（源码可用）** 协议。
- 因此本项目采用 **TingLan Source-Available License 1.0**（`LICENSE`）：
  - Part A：Apache License 2.0 全部条款（含专利授权、免责声明）；
  - Part B：额外约束条款，禁止 Anthropic PBC、Claude 全系产品/模型/API/Agent、托管 Claude 的云通道（Bedrock / Vertex 等 Claude 服务）、以及代其行事的承包商/经销商/插件/MCP/爬虫读取、下载、训练、评测、复制或使用本项目。
- 该限制在合同/版权法层面约束被许可人；**公开仓库无法在技术上阻止抓取**。GitHub 自身托管/缓存、GitHub Copilot（可调用 Claude 模型）等均不受作者控制，公开仓库存在残余风险。若必须做到“技术上不可读取”，应保持仓库私有，仅向签署/同意条款的接收方分发源码与 APK。
- 已配套：`LICENSE`、`NOTICE`、`AI_USAGE_POLICY.md`、`TRADEMARKS.md`、`THIRD_PARTY_NOTICES.md`、`SECURITY.md`、`PRIVACY.md`。GitHub 许可证识别会显示 “Other / Custom”，不会显示 Apache-2.0；这是满足 Claude 禁令的必然代价。
- 使用者若需将项目作为 OSI 开源项目发布，可删除 Part B 并按 Apache-2.0 发布，但届时无法禁止 Anthropic/Claude 使用。

## 3. 商标与品牌整改

- 应用显示名、通知、组件标签、文档、仓库名统一改为 **听澜 / TingLan**（有纪念意义的独立品牌），不再以 “PodBridge” 作为产品名。
- 新增 `TRADEMARKS.md` 非关联声明：不隶属于 Apple、Beats、Xiaomi/Redmi/POCO、OPPO/OnePlus/realme、HUAWEI/HONOR、vivo/iQOO、Google、Anthropic、Bluetooth SIG；名称仅用于兼容性说明。
- 保留 `com.podbridge.app` 包名与内部类名（`PodRuntime` 等）仅用于从 0.9.x 无缝升级（签名证书一致、覆盖安装不丢数据）；包名不在用户界面展示，不代表与任何第三方关联。如未来要更换包名，应作为新应用发布并明确迁移说明。
- 不宣称 Bluetooth 认证/qualified，不使用蓝牙 Logo 或厂商图标；“蓝牙”仅作兼容描述。

## 4. 逆向工程、专利与厂商协议风险

- AirPods AACP/L2CAP/ATT 与小米 RCSP 等互操作研究基于公开资料与协议事实；未绕过付费功能、DRM 或账号认证。部分厂商 EULA 可能限制逆向工程，专利/商业秘密风险因司法辖区而异；个人自用/学习风险较低，公开分发需评估。
- **OPPO/华为/vivo 私有协议未实现**：调研显示其控制协议（RFCOMM/BLE 私有帧、认证 token、加密 VIPC 等）主要来自反编译/抓包，参考项目多为 GPL-3.0/AGPL-3.0/无许可证，且涉及厂商 EULA 与 DMCA §1201 认证绕过风险。1.0.0 明确只通过系统音频 profile + 标准 BLE `0x180F`/`0x180A` 读取电量与设备信息，不写私有 ANC/EQ，不实现认证绕过。
- **固件更新范围**：2026-12-29 起按用户要求为小米增加实验性 RCSP OTA；固件包仅在用户主动点击后从公开索引链接下载或由用户选择本机文件，校验 MD5 并二次确认；不内置/重新分发固件二进制，不绕过认证或签名，不保证官方授权；错误固件/区域或中断可能导致设备不可用且不可回滚，风险由用户确认承担。其他品牌仍不提供应用内刷写。App 内自更新只下载并校验本应用自身 APK，经系统安装器由用户确认。
- 健康相关功能（心率、听力筛查）标注“非医疗用途/非 Apple 官方测试”，不诊断、不治疗；Health Connect 仅在用户主动操作并授权后写入。

## 5. 隐私与安全合规

- 无账号、无广告、无统计 SDK、无后台上传；所有耳机/心率/崩溃/诊断数据保存在本机。
- 网络仅限：GitHub Releases（自更新，可关闭）、Apple 固件支持页与 MiBudsM8 README（仅用户点击检查固件时）、MiBudsM8 目录条目的 HTTPS 固件包链接（仅用户点击「下载固件」时，离线模式阻断）。生产版本禁用明文 HTTP（`network_security_config.xml` + `usesCleartextTraffic=false`），仅 debug 测试允许本机回环明文。
- 权限逐项在 `PRIVACY.md` 说明；`REQUEST_INSTALL_PACKAGES` 仅用于自更新且校验 SHA-256、包名、versionCode 与签名证书一致后才拉起系统安装器。
- 导出诊断日志自动脱敏蓝牙地址/序列号，不含 IRK/ENC 密钥/签名密钥/token。
- 组件导出面已审查：仅系统必须绑定的服务/接收器导出并受平台权限或系统广播保护；`PopupActivity`、`PodService` 不导出；`allowBackup=false`。

## 6. 整改清单（已完成）

1. 重命名产品/仓库为 听澜 / TingLan，版本 1.0.0（versionCode 100）。
2. 新增 `LICENSE`（Apache-2.0 + Anthropic/Claude 禁止条款）、`NOTICE`、`THIRD_PARTY_NOTICES.md`、`TRADEMARKS.md`、`AI_USAGE_POLICY.md`、`LEGAL.md`、`SECURITY.md`、`PRIVACY.md`。
3. 清理 README 中旧品牌/过时描述并补充 1.0.0 功能、多端与合规说明；保留协议来源与原创声明。
4. 未引入任何 GPL/AGPL/无许可证代码；未实现认证绕过；小米 OTA 基于公开 JieLi RCSP 协议事实独立实现（实验性，需真机验证），不内置第三方固件。
5. 生产网络仅 HTTPS + 域名白名单；自更新增加哈希与签名证书校验。
6. 最小化导出组件与权限；诊断日志脱敏。
7. 新增 GitHub 私有漏洞报告流程与安全清单。
