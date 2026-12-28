#!/usr/bin/env bash
# PodBridge · one-shot build: Rust → WASM → aapt/javac/d8 → zipalign → apksigner.
# Same no-Gradle flow as the Qidian shell. Uses only tools already installed here:
#   JDK 17, Android SDK (android-35 jar + android-30 jar + build-tools 30.0.3),
#   Rust wasm32-unknown-unknown target, and an r8.jar (build-tools 30's bundled
#   d8 crashes on JDK 17, so D8 comes from r8; put it in tools/r8.jar or set R8_JAR).
# Override with env vars: JDK / ANDROID_SDK / ANDROID_JAR / AAPT_JAR / BUILD_TOOLS / R8_JAR / KEYDIR / OUT_DIR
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
SDK="${ANDROID_SDK:-$HOME/local/toolchain/android-sdk}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-35/android.jar}"
AAPT_JAR="${AAPT_JAR:-$SDK/platforms/android-30/android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:-$SDK/build-tools/30.0.3}"

if [ -z "${R8_JAR:-}" ] && [ -f "$ROOT/tools/r8.jar" ]; then
  R8_JAR="$ROOT/tools/r8.jar"
fi
for f in "$ANDROID_JAR" "$AAPT_JAR" "$BUILD_TOOLS/aapt" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" "${R8_JAR:-/nonexistent}"; do
  if [ ! -e "$f" ]; then
    echo "缺少构建工具: $f（可用 ANDROID_JAR / AAPT_JAR / BUILD_TOOLS / R8_JAR 改道）" >&2; exit 1
  fi
done
export PATH="$JDK/bin:$BUILD_TOOLS:$PATH"

SHELL_DIR="$ROOT/shell"
WEB="$ROOT/web"
WORK="$ROOT/build"
OUT_DIR="${OUT_DIR:-$ROOT/dist}"
KEYDIR="${KEYDIR:-$HOME/.podbridge}"

VERSION="$(grep -oE 'android:versionName="[^"]+"' "$SHELL_DIR/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
APK="PodBridge-v${VERSION}.apk"

rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen"

echo "▶ 1/5 Rust → WASM (web/core.wasm)"
(cd "$ROOT/core" && cargo build --release --target wasm32-unknown-unknown --offline --quiet)
cp "$ROOT/core/target/wasm32-unknown-unknown/release/podcore.wasm" "$WEB/core.wasm"

echo "▶ 2/5 Java → DEX"
aapt package -f -m -J "$WORK/gen" -M "$SHELL_DIR/AndroidManifest.xml" -S "$SHELL_DIR/res" -I "$AAPT_JAR"
SOURCES=()
while IFS= read -r f; do SOURCES+=("$f"); done < <(find "$SHELL_DIR/src" "$WORK/gen" -name '*.java' | LC_ALL=C sort)
"$JDK/bin/javac" -nowarn -source 8 -target 8 -encoding UTF-8 -cp "$ANDROID_JAR" -XDignore.symbol.file -d "$WORK/classes" "${SOURCES[@]}" > "$WORK/javac.log" 2>&1 || { grep -vE "^Note" "$WORK/javac.log" >&2 || true; echo "javac failed"; exit 1; }
grep -vE "^Note" "$WORK/javac.log" >&2 || true
CLASSES=()
while IFS= read -r f; do CLASSES+=("$f"); done < <(find "$WORK/classes" -name '*.class' | LC_ALL=C sort)
"$JDK/bin/java" -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" --output "$WORK/dex" "${CLASSES[@]}" 2>&1 | grep -v "^Warning" || true
if [ ! -f "$WORK/dex/classes.dex" ]; then echo "d8 failed"; exit 1; fi

echo "▶ 3/5 aapt package (assets straight from web/)"
for f in $(grep -oE '(src|href)="[^"]+"' "$WEB/index.html" | sed -E 's/^(src|href)="//; s/"$//' | grep -vE '^(https?:|data:|#)'); do
  if [ ! -f "$WEB/$f" ]; then echo "index.html 引用的资源不存在：web/${f}" >&2; exit 1; fi
done
aapt package -f -M "$SHELL_DIR/AndroidManifest.xml" -S "$SHELL_DIR/res" -A "$WEB" -I "$AAPT_JAR" -F "$WORK/base.apk"
(cd "$WORK/dex" && aapt add "$WORK/base.apk" classes.dex)

echo "▶ 4/5 zipalign"
zipalign -f -p 4 "$WORK/base.apk" "$WORK/aligned.apk"

echo "▶ 5/5 sign"
KEY="$KEYDIR/release.jks"
PASS_FILE="$KEYDIR/release.pass"
mkdir -p "$KEYDIR"
if [ ! -f "$KEY" ]; then
  PASS="$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  echo "$PASS" > "$PASS_FILE"; chmod 600 "$PASS_FILE"
  "$JDK/bin/keytool" -genkeypair -keystore "$KEY" -storepass "$PASS" -alias podbridge -keypass "$PASS" \
    -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=PodBridge, OU=Personal, O=PodBridge, C=CN" >/dev/null 2>&1
  chmod 600 "$KEY"
fi
PASS="$(cat "$PASS_FILE")"
mkdir -p "$OUT_DIR"
OUT="$OUT_DIR/$APK"
apksigner sign --ks "$KEY" --ks-pass "pass:$PASS" --ks-key-alias podbridge --key-pass "pass:$PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$WORK/signed.apk" "$WORK/aligned.apk"
cp "$WORK/signed.apk" "$OUT"

echo
echo "✔ $OUT"
apksigner verify --print-certs "$OUT" | head -3
aapt dump badging "$OUT" | grep -E "^package|sdkVersion|application-label|launchable" | head -5
ls -la "$OUT"
