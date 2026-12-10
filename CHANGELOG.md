# Changelog

All notable changes are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- Holding Centre on a quick menu item opens the page where that item is set: Bluetooth, EQ,
  Playback, Display, Cues & Loops, Track Info or the playlist and Mixes Well lists

### Changed
- Playback (shuffle, repeat, sleep timer, next track, start at, play on connect) is opened from
  Settings only; the Deck menu no longer carries a Playback row
- "Add to playlist" is "Playlists": a playlist that already has the track says so, and Centre on
  it takes the track out again while that add is still only on the player
- Now Playing shows the loaded track's rating in the waveform's bottom right, where the zoom label
  used to be
- The Now Playing header's cover sits in it with a 10 px margin all round, and My Tags are bigger
- The screen title in the top bar is inset as far from the left as the clock is from the right
- Holding Centre and turning the wheel does nothing any more: a ring button held means the ring
  sends no steps. Centre with Prev/Next still zooms on the Cues and Grid pages

### Fixed
- Rating, colour or comment put back to the value the export has no longer counts as an edit, so
  the pencil in the top bar goes and nothing is written for it
- Shuffle selects the track that was picked, not the one at the old list position
- Cue edits wait until the analysis is read, so a quick edit cannot replace the export's cues
- Add a cue and the Cues & Loops undo stay with the track that was open
- Saved edits leave the overlay and become the new baseline, so the pencil goes and later changes
  are still written
- The database is replaced through a recoverable backup, analysis files are written before the
  database commit, and a retry cannot insert the same plays twice
- A failed load no longer leaves the player showing that it is playing
- Lists and track-bound screens refresh or close when the track or export changes
- Now Playing reserves room for three My Tags instead of drawing them over the artist
- The helper checks the caller's signing certificate, not only its package name
- Firmware checks survive `python -O`, reject duplicate and path-escaping zip entries, and verify
  both APKs before embedding them

## [0.1.0] - 2026-12-10

First public version.

### Added
- rekordbox USB export player for the Innioasis Y1: playlists, collection sort orders,
  Browse, Search, filters, My Tags and Mixes Well
- CDJ-style Now Playing with RGB, blue and 3-band waveforms, hot and memory cues, loops,
  quantize, grid adjust, EQ and AIFF playback
- Edits saved back to the export for rekordbox's Update Collection: rating, colour, comment,
  cues, grid adjust, plays, playlist additions and new playlists
- Quick menu on a held Centre, with items chosen and ordered in Settings
- Battery saving: dimming, Bluetooth off with wired headphones or when unused, auto power-off
- PDJ-1000 Helper system app for the clock, Bluetooth pairing, turning off and restarting
- Firmware builder that starts the Y1 straight into PDJ-1000
- Tools and games for DJs

[Unreleased]: https://github.com/andrea-campa/pdj-1000/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/andrea-campa/pdj-1000/releases/tag/v0.1.0
