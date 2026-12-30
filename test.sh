#!/usr/bin/env bash
# One-command check: Java protocol-core tests (desktop) + Rust reference-core tests.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"

default_jdk() {
  local d
  for d in \
    "$HOME/local/toolchain/jdk-17.0.21.1+2/Contents/Home" \
    "$HOME/local/toolchain/jdk-17.0.21.1+2" \
    "$HOME/tools/jdk17" \
    "/usr/lib/jvm/java-17-openjdk-arm64"; do
    if [ -x "$d/bin/javac" ]; then echo "$d"; return 0; fi
  done
  return 0
}
JDK="${JDK:-$(default_jdk)}"
if [ -z "${JDK:-}" ] || [ ! -x "$JDK/bin/javac" ]; then
  echo "找不到 JDK 17：设置 JDK=<jdk 根目录>" >&2; exit 1
fi

echo "▶ Java protocol core tests"
rm -rf "$ROOT/build/core-test"
mkdir -p "$ROOT/build/core-test"
"$JDK/bin/javac" -encoding UTF-8 -d "$ROOT/build/core-test" \
  "$ROOT"/app/src/com/podbridge/app/core/*.java \
  "$ROOT"/test/java/com/podbridge/app/core/CoreTests.java
"$JDK/bin/java" -cp "$ROOT/build/core-test" com.podbridge.app.core.CoreTests

# 2.6.1: optional pure-Java random-byte tester for the protocol parsers
# (fixed seed, reproducible). Enable with FUZZ=1; override rounds with FUZZ_ROUNDS.
if [ "${FUZZ:-0}" = "1" ]; then
  echo "▶ Java fuzz tester (FUZZ=1, ${FUZZ_ROUNDS:-2000} rounds/target)"
  "$JDK/bin/javac" -encoding UTF-8 -d "$ROOT/build/core-test" \
    "$ROOT"/app/src/com/podbridge/app/core/*.java \
    "$ROOT"/test/java/com/podbridge/app/core/FuzzTests.java
  "$JDK/bin/java" -cp "$ROOT/build/core-test" com.podbridge.app.core.FuzzTests "${FUZZ_ROUNDS:-2000}"
fi

if command -v cargo >/dev/null 2>&1; then
  echo "▶ Rust reference core tests (core/)"
  (cd "$ROOT/core" && cargo test --offline --quiet)
fi

echo "all checks passed"
