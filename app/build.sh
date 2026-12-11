#!/bin/bash
# Builds build/ydj1000.apk with the plain Android build tools (no Gradle).
# Signing password: $KS_PASS, or the macOS Keychain item "ydj1000-signing".
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-34/android.jar"
OUT="$HERE/build"
KS="$HERE/signing/ydj1000.keystore"

for tool in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
    [ -e "$tool" ] || { echo "Missing $tool. Install platforms;android-34 and build-tools;35.0.0 with sdkmanager."; exit 1; }
done

if [ -z "${KS_PASS:-}" ]; then
    KS_PASS="$(security find-generic-password -s ydj1000-signing -w 2>/dev/null || true)"
fi
[ -n "$KS_PASS" ] || { echo "No signing password. Set KS_PASS or add the Keychain item ydj1000-signing."; exit 1; }
export KS_PASS

if [ -d "$OUT" ]; then rm -r "$OUT"; fi
# A new version number for each build: once the app is built into the firmware, Android keeps an
# installed update only if its number is higher, and goes back to the built-in copy otherwise.
VERSION=$(date +%s)   # seconds, so two builds in one minute differ; still below the 2.1B limit
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/res"
cp -R "$HERE/res/." "$OUT/res/"

echo "Icon and resources"
# Generate the icons into build/res, never into the tracked source tree.
python3 "$HERE/tools/make_icon.py" "$OUT/res"
"$BT/aapt2" compile --dir "$OUT/res" -o "$OUT/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest "$HERE/AndroidManifest.xml" -o "$OUT/base.apk" "$OUT/res.zip" \
    --java "$OUT/gen" --min-sdk-version 17 --target-sdk-version 17 \
    --version-code "$VERSION" --replace-version

echo "Compile"
# relative paths: the project folder may contain spaces
(cd "$HERE" && find src build/gen -name '*.java' > build/sources.txt && \
    "${JAVAC:-javac}" --release 8 -encoding UTF-8 -Xlint:all -Xlint:-options -Xlint:-serial -cp "$JAR" -d build/classes @build/sources.txt)

echo "Dex for Android 4.2"
(cd "$OUT/classes" && find app -name '*.class' > ../classes.txt && \
    "$BT/d8" --release --min-api 17 --lib "$JAR" --output ../dex @../classes.txt)

echo "Package and sign"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f "$KS" ]; then
    mkdir -p "$(dirname "$KS")"
    echo "No signing key at $KS; creating a new one. An APK signed with it cannot update an install made with another key, and the helper/firmware certificate pins will need the new key." >&2
    # no redirect: keytool reports a bad password on stdout, and hiding it made the build fail silently
    keytool -genkeypair -keystore "$KS" -alias ydj1000 -keyalg RSA -keysize 3072 -validity 10000 \
        -storepass:env KS_PASS -keypass:env KS_PASS -dname "CN=YDJ-1000"
fi
chmod 600 "$KS" 2>/dev/null || true
"$BT/apksigner" sign --ks "$KS" --ks-key-alias ydj1000 --ks-pass env:KS_PASS --min-sdk-version 17 \
    --out "$OUT/ydj1000.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --min-sdk-version 17 "$OUT/ydj1000.apk"
echo "Built $OUT/ydj1000.apk ($(du -h "$OUT/ydj1000.apk" | cut -f1))"
