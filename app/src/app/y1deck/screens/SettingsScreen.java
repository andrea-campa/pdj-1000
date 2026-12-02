package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Prefs;
import app.y1deck.export.Library;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

public final class SettingsScreen extends ListScreen {
    public SettingsScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Settings"; }

    @Override protected List<Row> build() {
        Prefs p = deck.prefs;
        Library lib = deck.library();
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Section("Display"));
        rows.add(new Row.Value("Key notation", () -> new String[] { "Camelot (8A)", "Classic (Am)" }, p::keyNotation, p::keyNotation, null));
        rows.add(new Row.Value("Waveform", () -> Prefs.WAVE_LABELS, p::waveform, p::waveform, null));
        if (p.waveform() == Prefs.WAVE_3BAND) rows.add(new Row.Message("3-Band needs the .2EX files that rekordbox 6 and later put in the export. Tracks without them show RGB."));
        rows.add(new Row.Value("Playhead", () -> Prefs.PLAYHEAD_LABELS, p::playhead, p::playhead, null));
        rows.add(new Row.Value("Time", () -> new String[] { "Remaining", "Elapsed" }, p::timeMode, p::timeMode, null));
        rows.add(new Row.Section("Playback"));
        rows.add(new Row.Value("Start at", () -> Prefs.START_LABELS, p::startAt, p::startAt, null));
        rows.add(new Row.Message("First memory cue starts each track there, like auto cue on a CDJ. Tracks without a memory cue start at the beginning."));
        rows.add(new Row.Section("Buttons"));
        rows.add(new Row.Value("Wheel click", () -> Prefs.CLICK_LABELS, p::wheelClick, v -> { p.wheelClick(v); deck.host.previewClick(); }, null));
        if (p.wheelClick() == Prefs.CLICK_SOUND) {
            rows.add(new Row.Value("Click sound", () -> Prefs.CLICK_SOUNDS, p::clickSound, v -> { p.clickSound(v); deck.host.previewClick(); }, null));
            rows.add(new Row.Value("Click volume", () -> Prefs.VOLUME_LABELS, p::clickVolume, v -> { p.clickVolume(v); deck.host.previewClick(); }, null));
        }
        rows.add(new Row.Message("Hold Centre to turn the screen off; music keeps playing. Any button turns it back on."));
        rows.add(new Row.Nav(null, "Set up buttons", "Only if a button does the wrong thing", null, deck.host::startButtonSetup));
        rows.add(new Row.Section("Library"));
        rows.add(new Row.Field("Export", deck.host.exportPath()));
        rows.add(new Row.Field("Tracks", lib == null ? "" : String.valueOf(lib.tracks.size())));
        rows.add(new Row.Action("Read the export again", null, Row.Action.NORMAL, deck.host::reread));
        rows.add(new Row.Section("Edits on this player"));
        rows.add(new Row.Field("Tracks", String.valueOf(deck.edits.count())));
        rows.add(new Row.Message("Rating, colour, comment, My Tags and cue changes are kept on the player. They are not written to the export, so rekordbox does not see them yet."));
        rows.add(new Row.Section("About"));
        rows.add(new Row.Field("Version", "Y1 Deck 0.1"));
        return rows;
    }
}
