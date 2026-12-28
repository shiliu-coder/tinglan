# Third-Party Notices

听澜 TingLan bundles or references the following third-party works. No GPL /
AGPL / unlicensed source code is copied into this repository; protocol facts
and public firmware indexes are cited for provenance and attribution.

## Bundled libraries

### AndroidHiddenApiBypass (`org.lsposed.hiddenapibypass:hiddenapibypass:6.2`)

- Copyright 2021-2025 LSPosed
- License: Apache License 2.0 (full text in `LICENSE-APACHE-2.0.txt`)
- Source: https://github.com/LSPosed/AndroidHiddenApiBypass
- Used only to exempt Bluetooth classes (`BluetoothSocket`, `BluetoothDevice`,
  `BluetoothAdapter`, `BluetoothA2dp`, `BluetoothHeadset`) from non-SDK
  interface restrictions so a secure classic (BR/EDR) L2CAP channel can be
  opened to AirPods, audio profiles can be requested after in-app pairing, and
  third-party earbuds can receive a system Bluetooth alias. The library is
  fetched from the global Maven cache (`~/.m2/repository`) at build time and
  is not modified.

## Protocol facts and public data (no source code copied)

- Bluetooth SIG specifications: Generic Access Profile, Battery Service
  (`0x180F` / `0x2A19`), Device Information Service (`0x180A` / `0x2A24` /
  `0x2A25` / `0x2A26` / `0x2A29`), Heart Rate Service (`0x180D` / `0x2A37`),
  and standard cryptographic algorithms (AES / FIPS-197).
- Apple "About firmware updates for AirPods" official support page
  (https://support.apple.com/en-us/106340) and public Apple Accessory Protocol
  observations. Apple firmware baseline data is factual version information
  retrieved 2026-12-28; not affiliated with Apple.
- Xiaomi / Redmi / POCO RCSP protocol facts from publicly available
  community reverse-engineering notes, including `creeperkafasi/redmi-buds-linux`
  (MIT) and `Omega-Destroyer/PairFree` protocol notes (GPL-3.0-or-later; notes
  only, no code copied). Java implementation is independently written.
- MiBudsM8 firmware index (`BurgerZ/MiBudsM8`, `firmwares/README.md`) provides
  public firmware version / region / MD5 / download-link facts used by the
  optional online firmware catalog and bundled baseline snapshot.
- AirPods ATT advanced-audio observations (PSM 31, handles `0x18`/`0x1B`/`0x2A`,
  transparency / hearing-aid float layouts) reference public community notes
  about LibrePods (GPL-3.0; notes only, no code or assets copied). The Java
  implementation and UI are original.
- OPPO / OnePlus / realme, HUAWEI / HONOR, vivo / iQOO: this app intentionally
  does NOT implement vendor-private ANC/EQ/multipoint protocols derived from
  decompiled vendor apps or GPL/AGPL/unlicensed community projects. It only
  uses public Android audio-profile APIs and the standard BLE Battery/Device
  Information services. Official update guidance points to each vendor's
  official app.

## Trademarks

All product names, logos, and brands are property of their respective owners
and are used only for identification and compatibility. See `TRADEMARKS.md`.
