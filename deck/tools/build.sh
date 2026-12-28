#!/usr/bin/env bash
# Plain aapt2 + javac + R8 + zipalign + apksigner pipeline. No Gradle, no AndroidX.
# Fonts in assets/ are stored uncompressed (-0 ttf) so Typeface can map them instead of copying.
# Usage: tools/build.sh <sdk_root> <keystore> <store_password_file> <out_apk>
# VISOR_NET=1 (the default, the full build) keeps the notification system's manifest block: INTERNET, WAKE_LOCK, TURN_SCREEN_ON
# and the notification listener with the LAN receiver. VISOR_NET=0 (a cut down build) removes that block, so the app has no
# INTERNET permission and the receiver cannot open a socket.
# 2.44: VISOR_NET=1 also builds the AirPlay receiver's native library (native/build-native.sh, needs the NDK in the SDK:
# sdkmanager "ndk;27.3.13750724") and stores it uncompressed in the APK. VISOR_NET=0 has no library and no AirPlay classes.
# 2.52: VISOR_NET=0 also leaves out CAST CHECK, its test clips in assets/castcheck, CastPacer and CastLast.
# 2.50: VISOR_NET=0 also leaves out every Zip*.java (PUT /zip, a pack zip sent by Visor Link).
# 2.53: VISOR_NET=0 also leaves out every TvAdb*.java (one tap for the phone's ADB terminal).
# 2.54: VISOR_NET=0 also leaves out every PhoneMusic*.java (music from the phone and its routes).
# 2.55: VISOR_NET=0 also leaves out every Spot*.java (Spotify) and assets/spotify.
# 2.57: VISOR_NET=0 also leaves out every Knock*.java (the knock to a paired phone).
# 2.61: VISOR_NET=0 also leaves out every Ancs*.java (the iPhone alerts test).
# 2.62: VISOR_NET=0 also leaves out every Vmk*.java (the phone as mouse and keyboard).
# 2.63: VISOR_NET=0 also leaves out every Ptv*.java (play on TV).
# 2.64: the iPhone and iPad alerts themselves are Ancs*.java too, so the line for 2.61 covers them (IosDoors then finds nothing).
# 2.65: VISOR_NET=0 also leaves out every TvStep*.java (TV STEPS).
# 2.30: VISOR_NET=0 also leaves the adb client out of the dex: every AdbC*.java and AdbBridgeReal.java is not compiled,
# so the VISOR_NET=0 build holds no adb client and no code that opens a socket to adbd (AdbBridgeLoader keeps the stub).
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
SDK="$1"; KS="$2"; PWFILE="$3"; OUT="$4"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
R8JAR="$SDK/cmdline-tools/latest/lib/r8.jar"
B="$HERE/build"
rm -rf "$B"; mkdir -p "$B/gen" "$B/classes" "$B/dex"
MANIFEST="$HERE/AndroidManifest.xml"
NETFILTER=()
if [ "${VISOR_NET:-1}" = "0" ]; then
  NETFILTER=(! -name 'AdbC*.java' ! -name 'AdbBridgeReal.java' ! -name 'AirNative.java' ! -name 'AirPlay*.java' ! -name 'MirrorActivity.java' ! -name 'MirrorSource.java' ! -name 'CastTurn.java' ! -name 'CastBridge.java' ! -name 'CastLook.java' ! -name 'Mice*.java' ! -name 'H264Sps.java' ! -name 'CastCheck*.java' ! -name 'CastPacer.java' ! -name 'CastLast.java' ! -name 'Zip*.java' ! -name 'TvAdb*.java' ! -name 'PhoneMusic*.java' ! -name 'Spot*.java' ! -name 'Knock*.java' ! -name 'Ancs*.java' ! -name 'Vmk*.java' ! -name 'Ptv*.java' ! -name 'TvStep*.java')
  MANIFEST="$B/AndroidManifest.xml"
  sed '/VISOR_NET:BEGIN/,/VISOR_NET:END/d' "$HERE/AndroidManifest.xml" > "$MANIFEST"
  echo "VISOR_NET=0: built without the notification system manifest block, the adb client classes, casting, zips and music from the phone"
fi

ASSETS="$HERE/assets"
RES="$HERE/res"
if [ "${VISOR_NET:-1}" = "0" ]; then
  # 2.48: the VISOR_NET=0 build's overlay service must not be able to take screenshots, nor say it does
  cp -R "$HERE/res" "$B/res"; RES="$B/res"
  cp -R "$HERE/assets" "$B/assets"; ASSETS="$B/assets"; rm -rf "$B/assets/castcheck" "$B/assets/spotify"
  sed -i '/android:canTakeScreenshot=/d' "$RES/xml/ps_service.xml"
  sed -i 's/ With UNDIM ON MOVEMENT[^<]*keeps no picture\.//' "$RES/values/strings.xml"
  sed -i 's/ While your phone is the keyboard[^<]*what is in it\.//' "$RES/values/strings.xml"
fi
"$BT/aapt2" compile --dir "$RES" -o "$B/res.zip"
"$BT/aapt2" link -o "$B/base.apk" -I "$JAR" \
  --manifest "$MANIFEST" \
  --min-sdk-version 28 --target-sdk-version 34 \
  --version-code 81 --version-name 2.67 \
  -A "$ASSETS" -0 ttf \
  --java "$B/gen" --proguard "$B/aapt-rules.pro" \
  "$B/res.zip"

javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -Xlint:all,-options -Werror \
  -d "$B/classes" $(find "$HERE/src" "$B/gen" -name '*.java' ${NETFILTER[@]+"${NETFILTER[@]}"})
(cd "$B/classes" && jar cf "$B/classes.jar" .)

java -cp "$R8JAR" com.android.tools.r8.R8 --release --min-api 28 \
  --lib "$JAR" --pg-conf "$HERE/proguard-rules.pro" --pg-conf "$B/aapt-rules.pro" \
  --pg-map-output "$B/mapping.txt" --output "$B/dex" "$B/classes.jar"

cp "$B/base.apk" "$B/unsigned.apk"
# Dex stays uncompressed so ART can map it in place (less RAM and storage on minSdk 28+).
(cd "$B/dex" && zip -q -0 -X "$B/unsigned.apk" classes.dex)
if [ "${VISOR_NET:-1}" != "0" ]; then
  # 32 bit ARM only: it runs on 32 and 64 bit boxes alike, and a second copy would only add size
  "$HERE/native/build-native.sh" "$SDK" "$B/native/lib/armeabi-v7a/libdeckair.so"
  (cd "$B/native" && zip -q -0 -X "$B/unsigned.apk" lib/armeabi-v7a/libdeckair.so)
fi
"$BT/zipalign" -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "file:$PWFILE" \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --min-sdk-version 28 --out "$OUT" "$B/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT"
ls -l "$OUT"
