package app.y1deck.screens;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Eq;
import app.y1deck.Helper;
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
        rows.add(new Row.Section("Sound"));
        int maxVol = Math.max(1, deck.host.maxVolume());
        String[] vol = new String[maxVol + 1];
        for (int i = 0; i <= maxVol; i++) vol[i] = i == 0 ? "Off" : Math.round(i * 100f / maxVol) + "%";
        rows.add(new Row.Value("Volume", () -> vol, deck.host::volume, deck.host::volume, null));
        rows.add(new Row.Message("On any screen: hold Play/Pause until the volume bar shows, let go, then turn the wheel. Wired and Bluetooth headphones each keep their own volume."));
        Eq eq = p.eq();
        rows.add(new Row.Nav(null, "Bluetooth", app.y1deck.Bt.get(deck.host.context()).summary(), null, () -> deck.push(new BluetoothScreen(deck))));
        rows.add(new Row.Nav(null, "Equalizer", !eq.on ? "Off" : eq.parametric ? "Parametric" : Eq.PRESET_NAMES[eq.preset], null, () -> deck.push(new EqScreen(deck))));
        rows.add(new Row.Section("Edits on this player"));
        rows.add(new Row.Value("Count plays", () -> Prefs.OFF_ON, () -> p.countPlays() ? 1 : 0, v -> p.countPlays(v == 1), null));
        rows.add(new Row.Message("On: a track that plays for 30 seconds counts as played. The count is saved to the export with the other edits."));
        rows.add(new Row.Field("Tracks", String.valueOf(deck.edits.count())));
        rows.add(new Row.Action(deck.sending ? "Saving edits…" : "Save edits to the export", null,
                deck.sending || deck.edits.count() == 0 ? Row.Action.DISABLED : Row.Action.NORMAL,
                () -> { if (!deck.sending && deck.edits.count() > 0) deck.host.sendEdits(); }));
        rows.add(new Row.Value("Save automatically", () -> Prefs.OFF_ON, () -> p.autoSend() ? 1 : 0, v -> { p.autoSend(v == 1); deck.host.autoSendChanged(); }, null));
        if (deck.sendStatus != null) rows.add(new Row.Message(deck.sendStatus));
        rows.add(new Row.Message("Writes rating, colour, comment, cues, beat grid adjustments and plays into the export; with Save automatically on, each change is saved a few seconds after you make it. Then put the card in the computer, right-click it in rekordbox and choose Update Collection. Automatic sync for the card is turned off, or rekordbox would overwrite the changes. Hot cue colours become the nearest of rekordbox's colours."));
        rows.add(new Row.Section("Display"));
        rows.add(new Row.Value("Brightness", () -> Prefs.BRIGHT_LABELS, p::brightness, v -> { p.brightness(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Value("Screen off after", () -> OFF_LABELS, this::screenOff, this::screenOff, null));
        rows.add(new Row.Value("Stay on when charging", () -> Prefs.OFF_ON, () -> p.stayOn() ? 1 : 0, v -> { p.stayOn(v == 1); deck.host.stayOnChanged(); }, null));
        rows.add(new Row.Message("Screen off after is the Y1's own setting, for every app."));
        rows.add(new Row.Value("Battery percentage", () -> Prefs.OFF_ON, () -> p.batteryPercent() ? 1 : 0, v -> p.batteryPercent(v == 1), null));
        rows.add(new Row.Value("Waveform", () -> Prefs.WAVE_LABELS, p::waveform, p::waveform, null));
        if (p.waveform() == Prefs.WAVE_3BAND) rows.add(new Row.Message("3-Band needs the .2EX files that rekordbox 6 and later put in the export. Tracks without them show RGB."));
        rows.add(new Row.Value("Key notation", () -> new String[] { "Camelot (8A)", "Classic (Am)" }, p::keyNotation, p::keyNotation, null));
        rows.add(new Row.Value("Time", () -> new String[] { "Remaining", "Elapsed" }, p::timeMode, p::timeMode, null));
        rows.add(new Row.Value("Playhead", () -> Prefs.PLAYHEAD_LABELS, p::playhead, p::playhead, null));
        rows.add(new Row.Section("Buttons"));
        rows.add(new Row.Value("Previous and Next", () -> Prefs.SKIP_LABELS, () -> p.skipTracks() ? 1 : 0, v -> p.skipTracks(v == 1), null));
        rows.add(new Row.Message(p.skipTracks() ? "A press changes track. Hold to jump between cues." : "A press jumps between cues. Hold to change track."));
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
        rows.add(new Row.Section("This player"));
        android.content.Context ctx = deck.host.context();
        rows.add(new Row.Nav(null, "Date and time", new java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(new java.util.Date()), null, () -> deck.push(new DateTimeScreen(deck))));
        rows.add(new Row.Nav(null, "Android settings", Helper.installed(ctx) ? "Menu brings you back here" : "The wheel needs the Y1 Wheel helper app", null,
                () -> { if (!Helper.androidSettings(ctx)) deck.toast("Can't open Android's settings"); }));
        rows.add(new Row.Section("Reset and backup"));
        File backup = backupFile();
        boolean saved = backup != null && backup.isFile();
        rows.add(new Row.Action("Back up settings", saved ? new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(new java.util.Date(backup.lastModified())) : null,
                backup == null ? Row.Action.DISABLED : Row.Action.NORMAL, this::backUp));
        rows.add(new Row.Action("Restore settings", null, saved ? Row.Action.NORMAL : Row.Action.DISABLED, () -> {
            if (saved) deck.push(new ConfirmScreen(deck, "Restore settings", "Replaces Y1 Deck's settings with the ones in the backup.", "Restore settings", this::restore));
        }));
        rows.add(new Row.Message("The backup is a small file on the card, " + BACKUP_NAME + ". It brings your settings back after a reinstall."));
        rows.add(new Row.Action("Reset settings", null, Row.Action.DANGER, () -> deck.push(new ConfirmScreen(deck, "Reset settings",
                "Puts Y1 Deck's settings back to their defaults. Your edits, History, the export and the button setup stay.", "Reset settings",
                () -> { p.reset(); deck.settingsReplaced(); deck.toast("Settings reset"); }))));
        rows.add(new Row.Action("Clear History", null, Row.Action.DANGER, () -> deck.push(new ConfirmScreen(deck, "Clear History",
                "Empties the list of tracks played on this player. Plays already saved to the export stay there.", "Clear History",
                () -> { p.clearHistory(); deck.toast("History cleared"); }))));
        rows.add(new Row.Section("About"));
        rows.add(new Row.Nav(null, "About this player", "Storage, memory, CPU, firmware", null, () -> deck.push(new AboutScreen(deck))));
        return rows;
    }

    // Android's screen timeout. Never is the longest it can hold, about 24 days.
    private static final String[] OFF_LABELS = { "15 sec", "30 sec", "1 min", "5 min", "Never" };
    private static final int[] OFF_MS = { 15_000, 30_000, 60_000, 300_000, Integer.MAX_VALUE };

    /** The setting nearest above the timeout set now, which another app may have chosen. */
    private int screenOff() {
        int ms = android.provider.Settings.System.getInt(deck.host.context().getContentResolver(), android.provider.Settings.System.SCREEN_OFF_TIMEOUT, 30_000);
        for (int i = 0; i < OFF_MS.length; i++) if (ms <= OFF_MS[i]) return i;
        return OFF_MS.length - 1;
    }

    private void screenOff(int i) {
        android.provider.Settings.System.putInt(deck.host.context().getContentResolver(), android.provider.Settings.System.SCREEN_OFF_TIMEOUT, OFF_MS[i]);
    }

    private static final String BACKUP_NAME = "Y1 Deck settings.json";

    /** Next to the export on the card; null without one. */
    private File backupFile() { return deck.library() == null ? null : new File(deck.library().root, BACKUP_NAME); }

    private void backUp() {
        File f = backupFile();
        if (f == null) return;
        File part = new File(f.getPath() + ".part");
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(deck.prefs.backup().getBytes("UTF-8"));
                out.getFD().sync();
            }
            if (!part.renameTo(f)) throw new IOException("rename failed");
            deck.toast("Settings backed up");
        } catch (Exception e) {
            part.delete();
            deck.toast("Settings not backed up");
        }
        refresh();
    }

    private void restore() {
        File f = backupFile();
        if (f == null) return;
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] b = new byte[(int) Math.min(f.length(), 1 << 20)];
            in.readFully(b);
            deck.prefs.restore(new String(b, "UTF-8"));
            deck.settingsReplaced();
            deck.toast("Settings restored");
        } catch (Exception e) {
            deck.toast("The backup could not be read");
        }
    }
}
