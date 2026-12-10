# Y1 Deck

A rekordbox player for the Innioasis Y1 (Android 4.2). It reads a rekordbox USB
export straight from the player's storage: playlists, the collection in the sort
orders the export switches on, My Tags, filters, track info and cues, and a
CDJ-style Now Playing screen with RGB, blue or 3-band waveforms. Edits made on the
player are kept in an overlay file; the export itself is never written.

## Layout

| Path | What |
|---|---|
| `app/` | The Android app (Java 8 language level, API 17, no Gradle) |
| `app/src/app/y1deck/export/` | rekordbox export readers (`export.pdb`, `exportExt.pdb`, ANLZ). Plain Java, runs on the Mac too |
| `app/test/ParserCheck.java` | Checks the readers against a real export on the Mac |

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
