#!/bin/bash
# Manual APK build (no Gradle daemon needed). Android Studio users can
# instead open this folder and run the app / Build > Build APK(s).
set -e
cd "$(dirname "$0")"
export JAVA_HOME="$HOME/workspace/android-toolchain/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$HOME/workspace/android-toolchain/sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
KOTLINC="$HOME/workspace/android-toolchain/kotlinc/bin/kotlinc"
OUT="build-manual"
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/dex" "$OUT/classes"

sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.npro.youtubedownloader">|' \
  app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"

"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/compiled.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 20 --version-name 7.13 \
  "$OUT/compiled.zip"

javac -encoding UTF-8 -source 17 -target 17 -cp "$ANDROID_JAR" \
  -d "$OUT/classes" $(find "$OUT/gen" -name '*.java')

"$KOTLINC" -jvm-target 17 -cp "$ANDROID_JAR:$OUT/classes" \
  -d "$OUT/classes.jar" -include-runtime \
  $(find app/src/main/java -name '*.kt')

"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  "$OUT/classes.jar" $(find "$OUT/classes" -name '*.class')

(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
RELEASE_KS="$HOME/workspace/npro-android-release-key/npro-release.keystore"
if [ -f "$RELEASE_KS" ]; then
  KS="$RELEASE_KS"
  KS_PASS="$(cat "$HOME/workspace/npro-android-release-key/keystore-password.txt")"
else
  KS="$HOME/workspace/android-toolchain/apk-build/debug.keystore"
  KS_PASS="android"
fi
"$BT/apksigner" sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --ks-key-alias npro \
  --out "$HOME/workspace/NPRO-v7.13.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$HOME/workspace/NPRO-v7.13.apk" | head -5
"$BT/aapt" dump badging "$HOME/workspace/NPRO-v7.13.apk" | head -8
ls -la "$HOME/workspace/NPRO-v7.13.apk"
