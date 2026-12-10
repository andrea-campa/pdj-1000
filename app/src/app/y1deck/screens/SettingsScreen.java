package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Eq;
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
        // most used first: sound, saving edits, the screen, buttons, the library, about
        rows.add(new Row.Section("Playback"));
        int maxVol = Math.max(1, deck.host.maxVolume());
        String[] vol = new String[maxVol + 1];
        for (int i = 0; i <= maxVol; i++) vol[i] = i == 0 ? "Off" : Math.round(i * 100f / maxVol) + "%";
        rows.add(new Row.Value("Volume", () -> vol, deck.host::volume, deck.host::volume, null));
        rows.add(new Row.Message("Or hold Play/Pause and turn the wheel, on any screen. The Y1 has no volume buttons."));
        Eq eq = p.eq();
        rows.add(new Row.Nav(null, "Bluetooth", app.y1deck.Bt.get(deck.host.context()).summary(), null, () -> deck.push(new BluetoothScreen(deck))));
        rows.add(new Row.Nav(null, "Equalizer", !eq.on ? "Off" : eq.parametric ? "Parametric" : Eq.PRESET_NAMES[eq.preset], null, () -> deck.push(new EqScreen(deck))));
        rows.add(new Row.Value("Repeat", () -> Prefs.REPEAT_LABELS, p::repeat, v -> { p.repeat(v); if (deck.player() != null) deck.player().setRepeat(v); }, null));
        rows.add(new Row.Value("Start at", () -> Prefs.START_LABELS, p::startAt, p::startAt, null));
        rows.add(new Row.Message("First memory cue starts each track there, like auto cue on a CDJ. Tracks without a memory cue start at the beginning."));
        rows.add(new Row.Value("Count plays", () -> Prefs.OFF_ON, () -> p.countPlays() ? 1 : 0, v -> p.countPlays(v == 1), null));
        rows.add(new Row.Message("On: a track that plays for 30 seconds counts as played. The count is saved to the export with the other edits."));
        rows.add(new Row.Section("Edits on this player"));
        rows.add(new Row.Field("Tracks", String.valueOf(deck.edits.count())));
        rows.add(new Row.Action(deck.sending ? "Saving edits…" : "Save edits to the export", null,
                deck.sending || deck.edits.count() == 0 ? Row.Action.DISABLED : Row.Action.NORMAL,
                () -> { if (!deck.sending && deck.edits.count() > 0) deck.host.sendEdits(); }));
        rows.add(new Row.Value("Save automatically", () -> Prefs.OFF_ON, () -> p.autoSend() ? 1 : 0, v -> { p.autoSend(v == 1); deck.host.autoSendChanged(); }, null));
        if (deck.sendStatus != null) rows.add(new Row.Message(deck.sendStatus));
        rows.add(new Row.Message("Writes rating, colour, comment, cues, beat grid adjustments and plays into the export; with Save automatically on, each change is saved a few seconds after you make it. Then put the card in the computer, right-click it in rekordbox and choose Update Collection. Automatic sync for the card is turned off, or rekordbox would overwrite the changes. Hot cue colours become the nearest of rekordbox's colours."));
        rows.add(new Row.Section("Display"));
        rows.add(new Row.Value("Brightness", () -> Prefs.BRIGHT_LABELS, p::brightness, v -> { p.brightness(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Value("Waveform", () -> Prefs.WAVE_LABELS, p::waveform, p::waveform, null));
        if (p.waveform() == Prefs.WAVE_3BAND) rows.add(new Row.Message("3-Band needs the .2EX files that rekordbox 6 and later put in the export. Tracks without them show RGB."));
        rows.add(new Row.Value("Key notation", () -> new String[] { "Camelot (8A)", "Classic (Am)" }, p::keyNotation, p::keyNotation, null));
        rows.add(new Row.Value("Time", () -> new String[] { "Remaining", "Elapsed" }, p::timeMode, p::timeMode, null));
        rows.add(new Row.Value("Playhead", () -> Prefs.PLAYHEAD_LABELS, p::playhead, p::playhead, null));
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
        rows.add(new Row.Section("About"));
        rows.add(new Row.Nav(null, "About this player", "Storage, memory, CPU, firmware", null, () -> deck.push(new AboutScreen(deck))));
        return rows;
    }
}
