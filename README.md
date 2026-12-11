# YDJ-1000

[![CI](https://github.com/andrea-campa/ydj-1000/actions/workflows/ci.yml/badge.svg)](https://github.com/andrea-campa/ydj-1000/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A rekordbox player for the [Innioasis Y1](https://innioasis.com), a small Android 4.2 music
player with a click wheel. YDJ-1000 reads a rekordbox USB export straight from the player's
storage and plays it like a CDJ: waveforms, cues, beat grids, playlists and My Tags, all
driven by the wheel. Edits made on the player go back into the export, so rekordbox's
Update Collection picks them up.

> YDJ-1000 is an independent project. It is not made, endorsed or supported by AlphaTheta
> (Pioneer DJ) or Innioasis. rekordbox, CDJ and XDJ are trademarks of AlphaTheta Corporation.

## Features

**Library**
- Playlists and folders, the collection in the sort orders the export switches on, Browse
  (artists, albums, genres, keys and history), Search and Shuffle All
- Filters by rating, colour, key, BPM and My Tags
- Mixes Well: tracks in a compatible key within a few percent of the BPM

**Playing**
- CDJ-style Now Playing with RGB, blue or 3-band waveforms, a zoomed detail wave and the
  overview, bar counter, key, BPM and rating
- Hot cues A to H, memory cues, loops and active loops, quantize and grid adjust
- Shuffle, repeat, sleep timer, an EQ with presets or a seven-band parametric curve, and
  AIFF playback, which Android 4.2 lacks
- A quick menu on a held Centre: a ring of shortcuts (Bluetooth, earbuds, EQ, shuffle, cues,
  rating, brightness, add to playlist and more) that you choose and order in Settings. Holding
  Centre on an item opens the page where that item is set

**Edits that go back to rekordbox**
- Rating, colour, comment, hot and memory cues, grid adjust, play counts and history,
  tracks added to playlists and new playlists
- Kept in an overlay on the player until "Save edits to the export" (or Save automatically)
  writes them, the way a CDJ does; nothing else on the card is changed

**The player**
- Bluetooth earbuds: pairing, connecting, and the last pair in one press
- Battery: dims after a few seconds, turns Bluetooth off while wired headphones are in or
  when unused, and turns the player off after a long pause
- Tools and games for DJs: tap tempo, metronome, beatmatch trainer, pitch and key, and more

## Audio formats

Tested on the Y1:

| Format | Plays |
|---|---|
| MP3, AAC | Yes |
| AIFF, AIFF-C (uncompressed) | 16-bit, 24-bit and 32-bit float, up to 48 kHz |
| WAV | 16-bit and 24-bit, up to 96 kHz. Not 32-bit float |
| FLAC | 16-bit and 24-bit, up to 48 kHz. Not 88.2 or 96 kHz |
| Apple Lossless (ALAC) | No |

## Project layout

| Path | What |
|---|---|
| `app/` | The Android app: Java 8 language level, API 17, built without Gradle |
| `app/src/app/ydj1000/export/` | rekordbox export readers and writers (`export.pdb`, `exportExt.pdb`, `exportLibrary.db`, ANLZ). Plain Java, runs on a computer too |
| `app/test/` | Checks: `run.sh` runs the ones that need no export; the others run against a real export |
| `helper/` | YDJ-1000 Helper, a small system app for what an ordinary app can't do: the clock, Bluetooth pairing, turning off and restarting |
| `firmware/` | Builds a Y1 firmware with both apps built in, which starts straight into YDJ-1000 |

## Building

You need a JDK (11 or newer), Python 3.8 or newer, and the Android command-line tools with
platform `android-34` and build-tools `35.0.0`. The firmware builder also needs Pillow 9.1 or
newer. Set `ANDROID_HOME` if the SDK is not in the Homebrew
location.

### The app

```bash
app/build.sh
```

This writes `app/build/ydj1000.apk`, signed with `app/signing/ydj1000.keystore`. The keystore
is made on the first build and never committed. Its password comes from the `KS_PASS`
environment variable or, on a Mac, the Keychain item `ydj1000-signing`.

Install it on a Y1 with USB debugging on:

```bash
adb install -r app/build/ydj1000.apk
```

### The helper

The Y1's firmware is signed with Android's public platform test key, so an app signed with
that key gets system permissions without root. The helper pins the release certificate of
`app.ydj1000`; a CI build signed with a throwaway key will not be allowed to call it. If you
sign the app with another key, update `CLIENT_CERT` in the helper and the app certificate in
`firmware/build.py`. Download the key into `helper/signing/` (it is not committed), then
build:

```bash
mkdir -p helper/signing && for f in platform.pk8 platform.x509.pem; do curl -s "https://android.googlesource.com/platform/build/+/refs/heads/main/target/product/security/$f?format=TEXT" | base64 -d > "helper/signing/$f"; done
```

```bash
helper/build.sh && adb install -r helper/build/ydj1000helper.apk
```

The build refuses a key that is not Android's public test key.

### Checks

```bash
app/test/run.sh
```

Needs `sqlite3`. CI runs the same build and checks on every push to `main` and on pull requests,
including the firmware safety checks in `firmware/test_build.py`.

## Firmware with YDJ-1000 built in

`firmware/build.py` turns the stock Y1 3.1.2 `rom.zip` (from Innioasis, not included here)
into one that:

- starts straight into YDJ-1000, with both apps built in and its own start-up animation
- keeps the stock player and a few unused apps installed but turned off
- turns Android's own click sounds off
- keeps adb on

Only the boot image and the start-up pictures change. The system partition and the
preloader stay stock, and a package with any other preloader is refused, because older ones
don't start every Y1. Build both apps first, then, with Pillow installed:

```bash
python3 firmware/build.py <stock rom.zip> <out folder>
```

Flash the new `ydj1000-<date>_rom.zip` with the Innioasis Updater (Install from a file).
Keep its name: the Updater recognises files by name and may flash an older file of the same
name it still has unpacked. Flashing can erase the player's storage, so save your edits to
the export and back up the settings first.

Newer builds of the apps install over the built-in copies with `adb install -r`. The stock
player can be turned back on over USB, and off again with `0`:

```bash
adb shell setprop debug.y1stock 1
```

**Flashing firmware is at your own risk.** Never flash a preloader from firmware older than
3.1.2: it can stop the Y1 from starting.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## License

[MIT](LICENSE)
