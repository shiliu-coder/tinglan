# Security Policy / 安全说明

## Supported versions

| Version | Supported |
|---|---|
| 1.0.x | ✅ security fixes |
| < 1.0.0 | ❌ upgrade to 1.0.0 |

## Reporting a vulnerability

Please use GitHub **Private vulnerability reporting** (Security → Report a
vulnerability) on `shiliu-coder/tinglan`. Do not open a public issue with exploit
details. Include: affected version, Android/ROM version, steps to reproduce,
impact, and an optional diagnostic report generated from Settings → 开发者 →
导出诊断日志 (the report already masks addresses/serials and excludes keys).

## Security model (1.0.0)

- **No root, no Xposed, no hidden data collection.** Hidden API exemptions
  (`HiddenApiBypass` 6.2, Apache-2.0) are limited to Bluetooth classes used for
  classic L2CAP and audio-profile connect/disconnect/alias.
- **App self-update verification.** Update metadata comes only from the GitHub
  Releases API over HTTPS. The APK download host is restricted to
  `github.com` / `*.github.com` / `*.githubusercontent.com` (plus loopback in
  debuggable test builds). Before installation the app verifies:
  1. optional GitHub asset SHA-256 digest;
  2. APK package name equals `com.podbridge.app`;
  3. APK `versionCode` is greater than the installed version;
  4. APK signing certificate SHA-256 matches the certificate that signed the
     installed app (single-cert continuity, not a TOFU trust).
  The system package installer still requires explicit user confirmation; the
  app never attempts silent installation or requests device-admin privileges.
- **Network.** Release and production builds disallow cleartext traffic
  (`usesCleartextTraffic="false"` + `network_security_config.xml`, system trust
  anchors only). Loopback cleartext is permitted solely for debug-build update
  feed testing (`adb reverse` / emulator host `10.0.2.2`).
- **Local data.** `allowBackup="false"`; identity keys (IRK/ENC) stay in
  app-private SharedPreferences and are never logged, exported, or sent over
  the network. Diagnostic reports mask Bluetooth addresses and serial numbers
  and omit keys.
- **Exported components.** Only components that Android must bind/invoke from
  system UI are exported, each protected by the platform permission where
  applicable (notification listener, quick-settings tile, permission-usage
  activity-alias) or by system-only broadcast actions (boot/widget receivers,
  launcher activity). `PopupActivity` and `PodService` are not exported.
- **Firmware.** No automatic firmware flashing or vendor OTA writing is
  implemented. Firmware catalogs are informational; download links are opened
  explicitly by the user in the browser.
- **Third-party earbuds.** No authentication bypass or vendor-private protocol
  is implemented; only standard BLE GATT 0x180F / 0x180A and Android audio
  profiles are used.

## Hardening checklist for contributors

- Never commit signing keystores (`*.jks`), `release.pass`, tokens, or
  personal paths/serials. Build scripts read them from `~/.podbridge` or the
  environment.
- Keep all network fetches HTTPS-only with bounded response sizes/timeouts.
- Keep `android:allowBackup="false"`, `usesCleartextTraffic="false"`, and the
  network security config.
- Any new exported component must require a platform signature/permission.
- Any new storage of user data must not log secrets or identifiers.
- Do not paste code into, or request review from, Anthropic/Claude tools (see
  `LICENSE` Part B and `AI_USAGE_POLICY.md`).
