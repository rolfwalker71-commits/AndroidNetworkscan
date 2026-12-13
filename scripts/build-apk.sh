#!/bin/sh
# Builds the signed release APK into apk/ (Netzwerkscan-<Version>-<Build>.apk).
#   sh scripts/build-apk.sh              → uses versionCode from app/build.gradle.kts
#   sh scripts/build-apk.sh 2026120602   → sets versionCode first
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || echo "/c/Program Files/Android/Android Studio/jbr")}"

if [ -n "$1" ]; then
  sed -i.bak "s/versionCode = [0-9]*/versionCode = $1/" app/build.gradle.kts && rm app/build.gradle.kts.bak
fi
[ -f keystore.properties ] || { echo "keystore.properties fehlt (Signierschlüssel)"; exit 1; }

./gradlew --console=plain -q assembleRelease

NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)
mkdir -p apk && rm -f apk/*.apk
OUT="apk/Netzwerkscan-$NAME-$CODE.apk"
cp app/build/outputs/apk/release/app-release.apk "$OUT"
echo "APK: $(pwd)/$OUT ($(du -h "$OUT" | cut -f1))"
