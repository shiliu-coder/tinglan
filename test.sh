#!/usr/bin/env bash
# One-command check: Rust unit tests → wasm build → wasm e2e → jsdom UI smoke.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
echo "▶ cargo test"
(cd "$ROOT/core" && cargo test --offline --quiet)
echo "▶ wasm build"
(cd "$ROOT/core" && cargo build --release --target wasm32-unknown-unknown --offline --quiet)
cp "$ROOT/core/target/wasm32-unknown-unknown/release/podcore.wasm" "$ROOT/web/core.wasm"
echo "▶ wasm e2e (node)"
node "$ROOT/test/wasm-test.mjs"
echo "▶ UI smoke (jsdom)"
node "$ROOT/test/ui-test.mjs"
echo "all checks passed"
