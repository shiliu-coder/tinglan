# Contributing / 贡献指南

Thanks for helping 听澜 TingLan.

## Before you contribute

1. Read `LICENSE` and `AI_USAGE_POLICY.md`. By submitting a contribution you
   agree to license it under the **TingLan Source-Available License 1.0**
   (Apache-2.0 + Anthropic/Claude Exclusion) and confirm you have the right to
   do so.
2. **Do not use Claude / Anthropic tools, models, agents, MCP servers or
   Claude-powered assistants to read, edit, review, or process this repository.**
   Contributions produced with such tools will be rejected. Other AI assistants
   are acceptable only when they do not route repository content to an Anthropic
   Entity.
3. Clean-room rule: do not copy code/assets from GPL/AGPL/BSD/unlicensed
   projects or from decompiled vendor apps. Protocol facts and official
   specifications are fine; cite the source in the PR/commit description. Add
   any new third-party dependency to `THIRD_PARTY_NOTICES.md` with its license.
4. Never commit secrets: signing keys, passwords, GitHub tokens, personal
   device serials/MAC addresses, `/Users/...` paths, or personal screenshots.

## Development checks

```bash
./test.sh            # Java protocol-core tests + Rust reference core tests
./build.sh           # release APK → dist/TingLan-v<version>.apk
DEBUG=1 ./build.sh   # debuggable variant with demo/preview extras
```

- Android app: native Java only (no Gradle/AndroidX/Kotlin), compileSdk 35 jar,
  minSdk 31, targetSdk 34. New UI must use `Ui` helpers and keep key/bind pages
  working (state diffed by `key()`, updated in place by `bind()`).
- Update any behavior covered by `test/java/.../CoreTests.java`; add pure-core
  tests for new protocol/version/JSON/brand logic.
- Update `README.md` and `LEGAL.md`/`PRIVACY.md`/`SECURITY.md` when permissions,
  network endpoints, storage, or exported components change.
- This project is Android-only from 2.0.0 onward: do not add a Flutter/Dart
  multi-platform app or revive the retired Flutter repository.

## Security

Report vulnerabilities privately via GitHub Security Advisories; see
`SECURITY.md`.
