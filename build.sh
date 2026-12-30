#!/usr/bin/env bash
# 随机数字键盘：aapt2 + javac + d8 + zipalign + apksigner 手动构建
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK_PLATFORM="${SDK_PLATFORM:-/root/android-tools/android-34-ext12}"
ANDROID_JAR="$SDK_PLATFORM/android.jar"
R8_JAR="${R8_JAR:-/root/android-tools/r8.jar}"
OUT="$ROOT/build"
APK="$OUT/randkb-debug.apk"

rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/res" \
       "$OUT/base.apk" "$OUT/aligned.apk" "$APK" "$APK.idsig"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "[1/7] aapt2 compile"
aapt2 compile --dir "$ROOT/res" -o "$OUT/res/res.zip"

echo "[2/7] aapt2 link + R.java"
aapt2 link -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --auto-add-overlay \
  -A "$ROOT/assets" \
  --java "$OUT/gen" \
  "$OUT/res/res.zip"

echo "[3/7] javac"
javac -source 11 -target 11 -Xlint:-options \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  $(find "$ROOT/src" "$OUT/gen" -name '*.java')

echo "[4/7] d8"
java -cp "$R8_JAR" com.android.tools.r8.D8 \
  --lib "$ANDROID_JAR" --min-api 26 \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "[5/7] package + zipalign"
(cd "$OUT/dex" && zip -q "$OUT/base.apk" classes.dex)
zipalign -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "[6/7] sign"
KS="$OUT/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi
apksigner sign --ks "$KS" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android \
  --out "$APK" "$OUT/aligned.apk"

echo "[7/7] verify"
apksigner verify "$APK"
echo "APK: $APK"
