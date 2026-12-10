# Y1 Deck

A rekordbox player for the Innioasis Y1 (Android 4.2). It reads a rekordbox USB
export straight from the player's storage: playlists, the collection in the sort
orders the export switches on, My Tags, filters, track info and cues, and a
CDJ-style Now Playing screen with RGB, blue or 3-band waveforms. Edits made on the
player are kept in an overlay file, and go into the export only with "Save edits to
the export" or "Save automatically" in Settings, for rekordbox to import.

## Layout

| Path | What |
|---|---|
| `app/` | The Android app (Java 8 language level, API 17, no Gradle) |
| `app/src/app/y1deck/export/` | rekordbox export readers (`export.pdb`, `exportExt.pdb`, ANLZ). Plain Java, runs on the Mac too |
| `app/src/app/y1deck/AiffPlayer.java` | Plays AIFF, which Android 4.2 can't |
| `app/test/ParserCheck.java` | Checks the readers against a real export on the Mac |
| `helper/` | Y1 Wheel, a small second app: the wheel in Android's own settings, and setting the clock |

## Audio formats

Tested on the Y1 with generated files, 2026-12-10:

| Format | Plays |
|---|---|
| MP3, AAC | Yes |
| AIFF, AIFF-C (uncompressed) | 16-bit, 24-bit and 32-bit float, up to 48 kHz |
| WAV | 16-bit and 24-bit, up to 96 kHz. Not 32-bit float |
| FLAC | 16-bit and 24-bit, up to 48 kHz. Not 88.2 or 96 kHz |
| Apple Lossless (ALAC) | No |

## Testing on the player

There is no web mock: interface changes are checked on the Y1 itself over adb.

```bash
cd app && ./build.sh && adb install -r build/y1deck.apk
```

The wheel is `adb shell input keyevent KEYCODE_DPAD_DOWN` (or `UP`), Centre is
`KEYCODE_DPAD_CENTER` and Menu is `KEYCODE_BACK`. For a screenshot:

```bash
adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png
```

## Build

Needs the Android command-line tools with platform `android-34` and build-tools
`35.0.0`, and a JDK.

```bash
cd app && ./build.sh
```

The script writes `app/build/y1deck.apk`. It signs with `app/signing/y1deck.keystore`
(created on first build, not tracked) using the password from the `KS_PASS`
environment variable or the macOS Keychain item `y1deck-signing`.

Install on the Y1 with USB debugging on:

```bash
adb install -r app/build/y1deck.apk
```

## Y1 Wheel (helper)

Android's settings screens don't react to the Y1's wheel, and an ordinary app can't
set the clock. Y1 Wheel does both for Y1 Deck, and takes calls from no other app. It
needs no root: the Y1's firmware is signed with Android's public test key, so an app
signed with that key gets system permissions.

Download `platform.pk8` and `platform.x509.pem` into `helper/signing/` (not tracked):

```bash
cd helper/signing && for f in platform.pk8 platform.x509.pem; do curl -s "https://android.googlesource.com/platform/build/+/refs/heads/main/target/product/security/$f?format=TEXT" | base64 -d > $f; done
```

Then build and install it:

```bash
cd helper && ./build.sh && adb install -r build/y1wheel.apk
```
