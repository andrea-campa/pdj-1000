#!/bin/bash
# Builds build/ydj1000helper.apk, signed with Android's public platform test key, which the Y1's firmware uses.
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
# Android's public test key; the same files CI fetches. A different key would sign a helper
# that has no system permissions on the Y1.
SUMS="1ad8ef556870edb70f69a9d3c112544c07de5162ba440d84d33f8bb0c5962875  platform.pk8
9837de028f460c35cc8d3fa45f14eecce30f6fbfe4b93d399aef1acb80c20d14  platform.x509.pem"
if command -v sha256sum >/dev/null; then echo "$SUMS" | (cd "$KEY" && sha256sum -c -) >/dev/null 2>&1 || { echo "$KEY does not contain Android's platform test key."; exit 1; };
else echo "$SUMS" | (cd "$KEY" && shasum -a 256 -c -) >/dev/null 2>&1 || { echo "$KEY does not contain Android's platform test key."; exit 1; }; fi

if [ -d "$OUT" ]; then rm -r "$OUT"; fi
# A new version number for each build: once the app is built into the firmware, Android keeps an
# installed update only if its number is higher, and goes back to the built-in copy otherwise.
VERSION=$(date +%s)   # seconds, so two builds in one minute differ
mkdir -p "$OUT/classes" "$OUT/dex"
"$BT/aapt2" link -I "$JAR" --manifest "$HERE/AndroidManifest.xml" -o "$OUT/unsigned.apk" --min-sdk-version 17 --target-sdk-version 17 \
    --version-code "$VERSION" --replace-version
(cd "$HERE" && find src -name '*.java' > build/sources.txt && \
    "${JAVAC:-javac}" --release 8 -encoding UTF-8 -Xlint:all -Xlint:-options -cp "$JAR" -d build/classes @build/sources.txt)
(cd "$OUT/classes" && find app -name '*.class' > ../classes.txt && \
    "$BT/d8" --release --min-api 17 --lib "$JAR" --output ../dex @../classes.txt)
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --key "$KEY/platform.pk8" --cert "$KEY/platform.x509.pem" --min-sdk-version 17 --out "$OUT/ydj1000helper.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --min-sdk-version 17 "$OUT/ydj1000helper.apk"
echo "Built $OUT/ydj1000helper.apk"
