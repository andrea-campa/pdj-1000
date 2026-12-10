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
  `adb install -r app/build/pdj1000.apk` and drive the player with `app/tools/y1.sh`:
  - `app/tools/y1.sh keys "d2 c"` turns the wheel twice and presses Centre
  - `app/tools/y1.sh shot /tmp/s.png` takes a screenshot
  - plain `adb shell input keyevent` works too, but is much slower.

  Injected keys arrive about 100 ms apart, slower than a real spin.
- **The export is the user's data.** Edits go to the overlay (`Edits.java`), and the export
  is written only by "Save edits to the export" (`export/WriteBack.java`). Offer only edits
  that rekordbox's Update Collection imports, and check any new kind of edit against
  rekordbox before adding it.
- **No root.** The helper gets its permissions from the platform test key, nothing more.
- **App-bar icons are drawn** as paths in `ui/Ui.java`. Typographic glyphs such as stars,
  chevrons and arrows are text and may use the font's characters.

## Checks

Run `app/build.sh` and `app/test/run.sh` before opening a pull request; CI runs both. The
checks that need a real rekordbox export (`ParserCheck`, `GridCheck`, `CueListsCheck`,
`WriteBackCheck`, `CardTest`) say in their header how to run them.

## Pull requests

Keep each one to one change, say what you tested on the player, and add a line to the
Unreleased section of [CHANGELOG.md](CHANGELOG.md).
