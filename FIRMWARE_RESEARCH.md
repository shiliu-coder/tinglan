# 耳机固件更新深度调研与实现边界（2026-12-28）

> 用户要求：固件功能不能只有“检查更新”，要调研后迭代出真正的更新能力。
> **2026-12-28 用户确认**：曾接受「只读升级助手」边界。
> **2026-12-29 用户变更要求**：取消固件只读限制，支持固件更新；下方历史调研保留，最新实验性实现与风险边界见第 6 节。
>
> 结论先说：**没有厂商授权、可恢复、可公开验证的 rootless Android 刷写路径**；1.0.0 将固件功能迭代为
> **只读 Firmware Update Assistant（升级助手）**，覆盖版本识别、官方目录对照、升级前检查清单、官方 App 跳转与升级后复检，
> 刻意不实现第三方固件刷写。若未来获得厂商 SDK/书面授权，可在独立品牌插件中接入官方 OTA。

## 1. 品牌固件 OTA 可行性矩阵

| 品牌 | OTA 协议/传输 | 固件包与公开来源 | Rootless 第三方安全刷写？ |
|---|---|---|---|
| Apple AirPods / Beats | 控制走 AACP（Classic L2CAP PSM 0x1001），固件使用 Apple 签名的 UARP；无用户 DFU 模式 | 官方 CDN `updates.cdn-apple.com` 上的 ZIP（BuildManifest/Restore.plist/Info.plist/firmware.uarp）；无 Android 官方手动安装通道 | **否**。部分更新需 Apple TSS/Rap ticket，第三方工具曾出现变砖报告；安卓无公开 UARP 刷写路径 |
| Xiaomi / Redmi / POCO | 杰理 RCSP `0xE1–0xE7`（读偏移/资格校验/进入升级/分包/查询/重启）+ 小米 `AUTH_CHECK 0x50` / `AUTH_SEND_CALC_RESULT 0x51` 认证；官方还要求签名与防回滚 | 无公开厂商门户；MiBudsM8 社区表汇总 `m8_ota_image_v*.bin`、区域/型号/MD5/网盘或仓库链接 | **否**。MiBudsM8 自称非官方，区域切换常不可逆、错误固件可永久损坏设备；社区 MD5 只证明与表一致，不等于厂商签名 |
| OPPO / 一加 / realme | OPO v1 OPPO SPP（0x0105 查版本）；Enco Free4 有实验性 OTA 序列 0x0304 verify/0x0306 commit；也有 BLE GATT 079A 路径 | 无公开 `.bin` 下载；区域固件 API 需 App 内嵌签名密钥；Free4 实验容器有 CRC32 但提交成功可能只写入备份分区 | **否**。型号/区域绑定、防降级、无恢复路径；认证/签名接口属逆向所得 |
| HUAWEI / HONOR | 华为 SPP 框架 `5A len service cmd TLVs CRC16/XMODEM`；service `0x09` 为固件更新服务但命令表未公开 | 固件经 AI Life / 音频连接插件从云端下发缓存到私有目录；无公开包规范 | **否**。服务 0x09 未公开，社区明确列为“不要发送”；华为官方不支持单耳更新且不可回滚 |
| vivo / iQOO | 高通 GAIA/vivo 0x001B SPP 或 BES TOTA/VIPC BLE；TWS 5i VIPC 命令使用 AES-128-CBC（密钥未知） | `VIVDIF01` 容器（头+分块 LZMA+CRC32），服务端主要提供 diff 补丁 | **否**。加密 VIPC 密钥未恢复、TOTA 无响应、需签名写入；社区重实现（REA-vivo-TWS）主动移除 OTA 以避免刷写风险 |

## 2. 为什么不做“应用内一键刷写”

1. **技术安全**：官方 OTA 依赖电量、双耳入盒、前台不断连、型号/区域/颜色匹配、签名校验与防回滚；失败后普通用户没有恢复手段（需售后/UART/厂商工具）。小米官方明确不支持降级；OPPO 提交成功可能只写备份分区；华为不支持回滚。
2. **完整性不可验证**：Xiaomi 2024 IoT 安全基线要求公钥签名与双分区；MiBudsM8 的 MD5 是社区表值，不能证明文件由厂商签名；第三方镜像/改包风险高。
3. **法律与合规**：固件是厂商版权资产，重新分发或内置下载存在版权风险；绕过签名/AUTH/加密可能触发反规避条款（如 17 U.S.C. §1201）；欧盟产品责任规则对“实质性修改产品”的主体有更高责任；Google Play 政策禁止下载可执行代码/绕过安全保护。
4. **参考项目许可**：OTA 相关社区实现多为 GPL-3.0/AGPL-3.0 或无许可证；复制会引入 copyleft/授权风险。本项目坚持 clean-room，仅使用公开协议事实。
5. **AirPods 特例**：安卓没有官方固件刷写通道；UARP/TSS 路径不可靠且可能导致设备不可用。正确做法是引导至 iPhone/iPad/Mac/Apple 支持页。

## 3. 1.0.0 已实现的“升级助手”闭环

- **版本识别**：AirPods 通过 AACP InfoEvent 上报固件；小米通过 RCSP GET_TARGET_INFO；第三方通过标准 BLE DIS `0x2A26`（未开放则明确提示无法读取）。
- **目录对照**：Apple 官方支持页 HTML（`support.apple.com/en-us/106340`，在线刷新 + 内置基线）；小米 MiBudsM8 README 表格（在线刷新 + 53 条内置基线）；解析版本、区域、MD5、链接但**UI 不展示/不复制/不打开下载链接**，只做版本/区域对照。
- **固件详情**：显示当前版本、目录最新版本、来源（内置基线/在线目录/BLE）、区域列表与说明；无下载按钮。
- **升级指引/清单**：型号与区域核对；电量 ≥50% 且最好充满；双耳入盒；官方 App 前台、屏幕常亮、勿断蓝牙/清后台；第三方耳机先断开本应用连接；说明官方 App 通常不可回滚。
- **官方入口**：按品牌尝试拉起官方 App：小米 `com.mi.earphone`；OPPO 欢律 `com.heytap.headset` / `com.oplus.melody`；华为音频连接/智慧生活 `com.huawei.smartaudio` / `com.huawei.smarthome`；vivo 耳机 `com.vivo.vivotws`；未安装时给出官方名称提示；AirPods 提供 Apple 官方支持页链接。
- **升级后验证**：重新连接后回到设备页点击“检查固件更新”确认版本是否变化；结果与来源可见。
- **第三方设备页**：内嵌同一升级清单与“打开官方 App”按钮；第三方版本来自标准 BLE `0x2A26`。

## 4. 未来若要做“真正刷写”的前提

- 获得厂商官方 SDK/授权与可验证的签名校验链；或厂商开放公开 OTA 接口与明确恢复模式；
- 按型号/区域/固件版本建立双分区/防回滚/电量/温度检查与失败恢复流程；
- 独立法律评估与用户明确风险确认（不得默认开启）；固件下载与分发遵守厂商授权；
- 在获得以上条件前，保持“只读升级助手”是负责任且符合 `LICENSE` / `LEGAL.md` 的边界。

## 5. 生态入口（仅站外官方通道，供用户手动查找）

- Apple 支持页：https://support.apple.com/en-us/106340
- 小米耳机 App（应用商店搜索“小米耳机”，包名 `com.mi.earphone`）
- 欢律 HeyMelody（包名 `com.heytap.headset` / `com.oplus.melody`）
- 华为音频连接 / 智慧生活（包名 `com.huawei.smartaudio` / `com.huawei.smarthome`）
- vivo 耳机（包名 `com.vivo.vivotws`）


## 6. 2026-12-29 范围变更：小米实验性 RCSP OTA

用户明确要求取消只读限制并支持固件更新。实现边界调整为：

- **仅小米 / Redmi / POCO** 提供应用内更新：设备页可点击「下载固件」（在线目录 HTTPS 链接 + MD5）或「选择文件」（SAF 本机 `.bin`，与目录 MD5 比对）；满足连接、电量（≥30% 或充电中）、文件与二次风险确认后，通过现有 RCSP 通道执行设备驱动式 OTA：E1 文件标识 → E2 资格询问 → E3 进入升级 → 设备 E8/E5 拉取分块 → E6 校验 → E7 重启。
- **仍保留安全门禁**：不内置固件二进制；不自动下载/自动刷写；64 MB 文件上限；下载离线中止；MD5 不匹配拒绝直接下载；未匹配目录 MD5 的本机文件明确警示；更新中禁止切换/断开；失败尽力发送 E4 退出升级。
- **未验证风险**：目前无实体小米耳机，Xiaomi OTA 的 app id、设备驱动细节与不同固件包格式仍需真机逐型号验证；失败可能导致耳机长时间停留在升级模式或不可用，通常需要官方 App/售后恢复。AirPods/Beats/OPPO/华为/vivo 仍不提供应用内刷写，保持版本对照 + 官方 App/系统升级指引。
- **协议依据**：公开 JieLi RCSP 文档（OpenRCSP-SDK `PROTOCOL.md` §16、jl_bt_ota 命令定义）与 MiBudsM8 索引；clean-room 实现，未复制 GPL 代码，不绕过签名/认证。
