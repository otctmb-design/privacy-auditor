#!/bin/sh
# Builds the Privacy Auditor APK with Ubuntu's Android tools (no Gradle needed).
#   apt install aapt dalvik-exchange android-sdk-build-tools apksigner zipalign default-jdk
# Android 14 APIs come from Robolectric's android-all jar (Maven Central):
#   https://repo1.maven.org/maven2/org/robolectric/android-all/14-robolectric-10818077/android-all-14-robolectric-10818077.jar
# Usage: ./build.sh [path-to-android-all.jar] [output.apk]
set -e
cd "$(dirname "$0")"
SRC=$(pwd)
JAR=${1:-/tmp/aall/android-all-14.jar}
OUT=${2:-$SRC/PrivacyAuditor.apk}
BT=/usr/lib/android-sdk/build-tools/debian
B=${BUILD_DIR:-/tmp/auditor-build}
rm -rf "$B" && mkdir -p "$B/gen" "$B/classes"
aapt package -f -m -J "$B/gen" -M AndroidManifest.xml -S res -I "$JAR" -F "$B/unsigned.apk"
javac -nowarn -Xlint:-options -encoding UTF-8 --release 8 -classpath "$JAR" -d "$B/classes" \
  $(find src "$B/gen" -name '*.java')
"$BT/dx" --dex --min-sdk-version=26 --output="$B/classes.dex" "$B/classes"
(cd "$B" && aapt add unsigned.apk classes.dex)
zipalign -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias auditor -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Privacy Auditor"
fi
apksigner sign --v2-signing-enabled true --v3-signing-enabled true --ks debug.keystore \
  --ks-pass pass:android --key-pass pass:android --out "$OUT" "$B/aligned.apk"
apksigner verify "$OUT"
echo "Built $OUT"
