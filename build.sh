#!/usr/bin/env bash
# 听澜 TingLan · one-shot build: resources + Java -> DEX -> aapt -> zipalign -> apksigner.
# No Gradle / Kotlin / Android Studio. Uses the JDK 17, Android SDK (android-35 jar +
# android-30 jar + build-tools 30.0.3) and r8.jar already present on the machine.
# Override with env vars: JDK / ANDROID_SDK / ANDROID_JAR / AAPT_JAR / BUILD_TOOLS / R8_JAR / KEYDIR / OUT_DIR
# HIDDEN_API_AAR points at org.lsposed.hiddenapibypass:hiddenapibypass:6.2 (Apache-2.0) in ~/.m2.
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
HIDDEN_API_AAR="${HIDDEN_API_AAR:-$HOME/.m2/repository/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.aar}"
if [ ! -f "$HIDDEN_API_AAR" ]; then
  mkdir -p "$(dirname "$HIDDEN_API_AAR")"
  curl -fsSL -m 60 -o "$HIDDEN_API_AAR" \
    "https://repo1.maven.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.aar" || true
fi

for f in "$ANDROID_JAR" "$AAPT_JAR" "$BUILD_TOOLS/aapt" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" "${R8_JAR:-/nonexistent}" "$HIDDEN_API_AAR"; do
  if [ ! -e "$f" ]; then
    echo "缺少构建工具: $f（可用 ANDROID_JAR / AAPT_JAR / BUILD_TOOLS / R8_JAR 改道）" >&2; exit 1
  fi
done
export PATH="$JDK/bin:$BUILD_TOOLS:$PATH"

APP_DIR="$ROOT/app"
WORK="$ROOT/build"
OUT_DIR="${OUT_DIR:-$ROOT/dist}"
KEYDIR="${KEYDIR:-$HOME/.podbridge}"

VERSION="$(grep -oE 'android:versionName="[^"]+"' "$APP_DIR/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
# DEBUG=1 builds a debuggable variant (enables the demo-data preview via
# `adb shell am start -n com.podbridge.app/.MainActivity --ez demo true`).
DEBUG_FLAG=""
APK="TingLan-v${VERSION}.apk"
if [ "${DEBUG:-0}" = "1" ]; then
  DEBUG_FLAG="--debug-mode"
  APK="TingLan-v${VERSION}-debug.apk"
fi

rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen"

echo "▶ 1/4 Java → DEX"
(cd "$WORK" && unzip -o -q "$HIDDEN_API_AAR" classes.jar && mv classes.jar hiddenapi.jar)
aapt package -f -m -J "$WORK/gen" -M "$APP_DIR/AndroidManifest.xml" -S "$APP_DIR/res" -I "$AAPT_JAR"
SOURCES=()
while IFS= read -r f; do SOURCES+=("$f"); done < <(find "$APP_DIR/src" "$WORK/gen" -name '*.java' | LC_ALL=C sort)
"$JDK/bin/javac" -nowarn -source 8 -target 8 -encoding UTF-8 -cp "$ANDROID_JAR:$WORK/hiddenapi.jar" -XDignore.symbol.file -d "$WORK/classes" "${SOURCES[@]}" > "$WORK/javac.log" 2>&1 || { grep -vE "^Note" "$WORK/javac.log" >&2 || true; echo "javac failed"; exit 1; }
grep -vE "^Note" "$WORK/javac.log" >&2 || true
CLASSES=()
while IFS= read -r f; do CLASSES+=("$f"); done < <(find "$WORK/classes" -name '*.class' | LC_ALL=C sort)
"$JDK/bin/java" -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 31 --lib "$ANDROID_JAR" --output "$WORK/dex" "$WORK/hiddenapi.jar" "${CLASSES[@]}" 2>&1 | grep -v "^Warning" || true
if [ ! -f "$WORK/dex/classes.dex" ]; then echo "d8 failed"; exit 1; fi

echo "▶ 2/4 aapt package"
aapt package -f $DEBUG_FLAG -M "$APP_DIR/AndroidManifest.xml" -S "$APP_DIR/res" -I "$AAPT_JAR" -F "$WORK/base.apk"
(cd "$WORK/dex" && aapt add "$WORK/base.apk" classes.dex)

echo "▶ 3/4 zipalign"
zipalign -f -p 4 "$WORK/base.apk" "$WORK/aligned.apk"

echo "▶ 4/4 sign"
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

# 2.6.0: publish a checksum file next to the APK (shasum -a 256 format); upload it
# alongside the release asset so users can verify downloads out-of-band.
( cd "$OUT_DIR" && shasum -a 256 "$APK" > SHA256SUMS )

echo
echo "✔ $OUT"
apksigner verify --print-certs "$OUT" | head -3
aapt dump badging "$OUT" | grep -E "^package|sdkVersion|application-label|launchable" | head -5
ls -la "$OUT" "$OUT_DIR/SHA256SUMS"
cat "$OUT_DIR/SHA256SUMS"
