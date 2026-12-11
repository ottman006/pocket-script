#!/bin/bash
# Builds Pocket Script for Google Play: a signed .aab (upload to Play) and a matching signed .apk (to test).
#
# Needs: JDK 17+, Android build-tools 36.x, the Android 36 platform (android.jar), bundletool-all.jar.
# Set these to match your machine:
#   ANDROID_BUILD_TOOLS  folder with aapt2, d8, zipalign, apksigner
#   ANDROID_JAR          path to platforms/android-36/android.jar
#   BUNDLETOOL           path to bundletool-all.jar
#   KEYSTORE             path to pocketscript-release.jks (key alias: pocketscript)
#   KEYSTORE_PASSWORD    the keystore password
set -e
cd "$(dirname "$0")"
BT=${ANDROID_BUILD_TOOLS:?set ANDROID_BUILD_TOOLS}
AJ=${ANDROID_JAR:?set ANDROID_JAR}
BUNDLETOOL=${BUNDLETOOL:?set BUNDLETOOL}
KS=${KEYSTORE:-pocketscript-release.jks}
PW=${KEYSTORE_PASSWORD:?set KEYSTORE_PASSWORD}
VER=$(grep -o 'versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)

rm -rf build && mkdir -p build/gen build/obj build/dex build/module/manifest build/module/dex

# Resources
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/res.apk -I "$AJ" --manifest AndroidManifest.xml --java build/gen build/res.zip --auto-add-overlay
"$BT/aapt2" link --proto-format -o build/proto.zip -I "$AJ" --manifest AndroidManifest.xml build/res.zip --auto-add-overlay

# Code: the app plus the QR-code parts of ZXing (third_party/zxing, Apache 2.0)
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$AJ" -d build/obj \
  $(find src build/gen third_party/zxing -name '*.java')
(cd build/obj && jar cf ../classes.jar .)
"$BT/d8" --release --min-api 23 --lib "$AJ" --output build/dex build/classes.jar

# APK for testing
cp build/res.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:"$PW" --key-pass pass:"$PW" --out "PocketScript-$VER.apk" build/aligned.apk

# AAB for Google Play
(mkdir -p build/protox && cd build/protox && unzip -q ../proto.zip)
mv build/protox/AndroidManifest.xml build/module/manifest/
cp -r build/protox/* build/module/
cp build/dex/classes.dex build/module/dex/
(cd build/module && zip -q -r ../base.zip .)
rm -f "PocketScript-$VER.aab"
java -jar "$BUNDLETOOL" build-bundle --modules=build/base.zip --output="PocketScript-$VER.aab"
jarsigner -keystore "$KS" -storepass "$PW" -sigalg SHA256withRSA -digestalg SHA-256 "PocketScript-$VER.aab" pocketscript >/dev/null

echo "Built PocketScript-$VER.apk and PocketScript-$VER.aab"
