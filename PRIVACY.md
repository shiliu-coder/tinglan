# Privacy Policy / 隐私说明

听澜 TingLan is designed to work locally. **No analytics, advertising, accounts,
or telemetry uploads are built in.** The developer does not receive any data
from your device.

## Data stored on your device only

- Paired headset names/addresses, AACP identity keys (IRK / ENC), and connection
  preferences (SharedPreferences `podbridge`).
- Battery history samples (up to 7 days / 500 samples, paired with readback time
  and source), Xiaomi/Redmi device settings snapshots, AirPods profile data,
  heart-rate session samples (up to the last hour persisted), hearing screening
  records (max 10, local only; non-medical), firmware timeline metadata (short
  device hash + version + time, max 10), Xiaomi firmware files you explicitly
  download or pick (kept in app cache for the update, verified by MD5 when the
  catalog has one, removed after a successful update or manual removal), and
  optional CSV/JSON exports/backups you explicitly create. Backup JSON excludes
  IRK/ENC keys, Bluetooth addresses and update/widget tokens, and is not encrypted
  — store it securely.
- Crash stack traces (`crash.txt` in app internal storage and app external files
  dir) for diagnosing startup/runtime errors.
- In-memory developer diagnostic ring buffer (last 240 events) and packet log
  (last ~300 hex frames). Not persisted; cleared when the process ends.

## Network access

The app only connects to the internet for user-facing features:

1. **App updates (GitHub Releases)** — `https://api.github.com/repos/shiliu-coder/tinglan/releases/latest`
   and the release APK asset URL on `github.com` / `*.githubusercontent.com`.
   GitHub may see your IP address and user agent (`TingLan/2.4.0`). No account
   token is embedded in the app. You can disable auto-check and auto-download in
   Settings, and the **Offline mode** switch in Settings → Data & network blocks
   update checks/downloads (pausing an active download) and firmware-catalog
   refreshes. External browser/official-app links remain user-initiated and leave
   TingLan to access the network.
2. **Firmware catalog refresh** — only when you tap “检查固件更新” and Offline mode is off:
   `https://support.apple.com/en-us/106340` (Apple) and
   `https://raw.githubusercontent.com/BurgerZ/MiBudsM8/master/firmwares/README.md`
   (MiBudsM8). No device identifiers are sent.
3. **Xiaomi firmware package download (experimental)** — only when you explicitly
   tap “下载固件” on the Xiaomi device page: the HTTPS link from the catalog entry
   (typically under `raw.githubusercontent.com/BurgerZ/MiBudsM8`) is fetched into
   app cache (64 MB cap), MD5-checked when available, and never uploaded anywhere.
   Offline mode blocks this request. A locally picked firmware file is read only
   from the URI you choose.
4. **Opening official links / vendor apps** — only when you choose to open a
   firmware guide, privacy link or official App; TingLan shows a note that you
   are leaving the app and going online.

All other Bluetooth work (AACP/L2CAP, RCSP RFCOMM/GATT, BLE battery/device info,
heart rate) happens directly between your phone and your paired earbuds. No
vendor cloud login is used and no audio is recorded or transmitted.

## Permissions and why they are needed

| Permission | Purpose |
|---|---|
| `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `ACCESS_FINE_LOCATION` | Connect to paired earbuds, discover/pair new ones, BLE proximity popup / find signal / heart-rate sensor scan (Android requires location for BLE scan). |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Optional firmware catalog, GitHub release check/download. |
| `REQUEST_INSTALL_PACKAGES` | Hand a downloaded and signature-verified update APK to the system package installer. Android always shows its own confirmation dialog. |
| `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Ongoing connection notification, low-battery alerts, Live Updates where supported. |
| `RECEIVE_BOOT_COMPLETED` | Optional auto-connect after reboot. |
| `SYSTEM_ALERT_WINDOW` | Optional floating “island” capsule overlay; never drawn unless enabled. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Keeps background connection alive on aggressive ROMs; optional. |
| `READ_PHONE_STATE`, `ANSWER_PHONE_CALLS` | Optional head-gesture call answering/declining. |
| `health.WRITE_HEART_RATE` | Optional export of heart-rate samples to Health Connect on Android 14+, only after you initiate sync and grant permission. |
| `MODIFY_AUDIO_SETTINGS` | Hearing screening test tone playback and media routing helpers. |

## Diagnostics you choose to share

Developer mode can generate a diagnostic report and open the system share sheet
or copy it to the clipboard. The report masks Bluetooth addresses (middle
octets) and serial numbers (middle characters), and never includes IRK/ENC
keys, signing keys, or tokens. It does include app/device model, Android/ROM
version, runtime state, recent events, crash trace, and recent protocol frames.
Nothing is sent by the app; you decide whether to share the text.

## Data deletion

Uninstalling the app removes its preferences, databases, and app-specific files.
You can also clear battery history and headphone profiles (or hearing records)
inside Settings with confirmation; exported CSV/JSON files remain wherever you
saved them until you delete them. Backup import only merges safe settings, local records
and battery history — it never changes pairing keys or Bluetooth addresses. System
Bluetooth bonds and Health Connect records are managed by Android/Health Connect
and are not deleted by uninstalling this app.

## Contact

Please report privacy or security issues through GitHub’s private vulnerability
reporting on the repository rather than a public issue (see `SECURITY.md`).
