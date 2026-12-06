#!/bin/sh
# Builds the signed APK, commits + tags the version and publishes it as a GitHub release (APK + icon.png).
# The app's update card picks the APK up from the latest release.
#   sh scripts/release.sh 2026120602 "Was ist neu …"
set -e
cd "$(dirname "$0")/.."
CODE="$1"; NOTES="${2:-}"
[ -n "$CODE" ] || { echo "Aufruf: sh scripts/release.sh <versionCode yyyymmddNN> [\"Notizen\"]"; exit 1; }
REPO=rolfwalker71-commits/AndroidNetworkscan

sh scripts/build-apk.sh "$CODE"
NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
TAG="v$NAME-$CODE"
APK="apk/Netzwerkscan-$NAME-$CODE.apk"

git add -A
git diff --cached --quiet || git commit -m "Release $NAME ($CODE)"
git tag -a "$TAG" -m "Netzwerkscan $NAME ($CODE)"
git push origin HEAD "$TAG"

[ -n "$NOTES" ] || NOTES="Netzwerkscan $NAME, Build $CODE. Installation: APK herunterladen und öffnen. Bestehende Installationen aktualisieren sich in der App über die Update-Karte."
# App icon as icon.png so the download page (repohub) shows it.
gh release create "$TAG" "$APK" icon.png -R "$REPO" --title "Netzwerkscan $NAME ($CODE)" --notes "$NOTES"
echo "Release $TAG veröffentlicht."
