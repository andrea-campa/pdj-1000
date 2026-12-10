# Contributing

Thanks for helping. PDJ-1000 runs on one specific, old device, so a few rules matter more
than usual.

## Setup

See [Building](README.md#building) in the README. No Gradle and no IDE project: the build
scripts call the Android build tools directly.

## Rules for changes

- **Android 4.2 (API 17).** No Java 8+ library APIs (lambdas are fine, d8 desugars them),
  and check every new framework call against API 17.
- **Test on a Y1.** There is no emulator setup or web mock. Install with
  `adb install -r app/build/pdj1000.apk` and drive the player over adb:
  - the wheel: `adb shell input keyevent KEYCODE_DPAD_DOWN` (or `UP`)
  - Centre: `KEYCODE_DPAD_CENTER`, Menu: `KEYCODE_BACK`
  - a screenshot: `adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png`

  Injected keys arrive about 100 ms apart, slower than a real spin.
- **The export is the user's data.** Edits go to the overlay (`Edits.java`), and the export
  is written only by "Save edits to the export" (`export/WriteBack.java`). Offer only edits
  that rekordbox's Update Collection imports, and check any new kind of edit against
  rekordbox before adding it.
- **No root.** The helper gets its permissions from the platform test key, nothing more.
- **Icons are drawn**, as paths in `ui/Ui.java`, not with Unicode symbols.

## Checks

Run `app/build.sh` and `app/test/run.sh` before opening a pull request; CI runs both. The
checks that need a real rekordbox export (`ParserCheck`, `GridCheck`, `CueListsCheck`,
`WriteBackCheck`, `CardTest`) say in their header how to run them.

## Pull requests

Keep each one to one change, say what you tested on the player, and add a line to the
Unreleased section of [CHANGELOG.md](CHANGELOG.md).
