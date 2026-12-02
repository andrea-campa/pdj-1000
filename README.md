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
| `design/index.html` | The interactive web mock of the whole interface |

## The web mock and the app stay in step

`design/index.html` is the design, and the app follows it. **Every change to the
interface goes into both, in the same commit**: screens, rows, wording, settings,
button behaviour, colours, waveform drawing and the wheel click. Anything the mock
can't show (button setup, real files) still gets its row or a note there, so the
mock lists everything the app has.

Code that has to match exactly is computed from the same numbers on both sides and
says so in a comment. For example, the wheel-click sound is `ClickSound.samples()` in
the app and `clickSamples()` in the mock.

Open the mock:

```bash
python3 -m http.server 8765 --directory design
```

Then go to <http://localhost:8765>. Click the player once, then use ↑ ↓ for the
wheel, Enter for Centre, Esc for Menu, ← → for Prev and Next, and Space for
Play/Pause.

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
