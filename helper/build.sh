#!/bin/bash
# Builds build/pdj1000helper.apk, signed with Android's public platform test key, which the Y1's firmware uses.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-34/android.jar"
OUT="$HERE/build"
KEY="$HERE/signing"

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
    [ -e "$f" ] || { echo "Missing $f. Install platforms;android-34 and build-tools;35.0.0 with sdkmanager."; exit 1; }
done
for f in platform.pk8 platform.x509.pem; do
    [ -e "$KEY/$f" ] || { echo "Missing $KEY/$f. The README says where to get it."; exit 1; }
done

if [ -d "$OUT" ]; then rm -r "$OUT"; fi
# A new version number for each build: once the app is built into the firmware, Android keeps an
# installed update only if its number is higher, and goes back to the built-in copy otherwise.
VERSION=$(( $(date +%s) / 60 ))
mkdir -p "$OUT/classes" "$OUT/dex"
"$BT/aapt2" link -I "$JAR" --manifest "$HERE/AndroidManifest.xml" -o "$OUT/unsigned.apk" --min-sdk-version 17 --target-sdk-version 17 \
    --version-code "$VERSION" --replace-version
(cd "$HERE" && find src -name '*.java' > build/sources.txt && \
    "${JAVAC:-javac}" --release 8 -encoding UTF-8 -Xlint:all -Xlint:-options -cp "$JAR" -d build/classes @build/sources.txt)
(cd "$OUT/classes" && find app -name '*.class' > ../classes.txt && \
    "$BT/d8" --release --min-api 17 --lib "$JAR" --output ../dex @../classes.txt)
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --key "$KEY/platform.pk8" --cert "$KEY/platform.x509.pem" --min-sdk-version 17 --out "$OUT/pdj1000helper.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --min-sdk-version 17 "$OUT/pdj1000helper.apk"
echo "Built $OUT/pdj1000helper.apk"
