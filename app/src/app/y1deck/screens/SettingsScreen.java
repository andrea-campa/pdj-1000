package app.y1deck.screens;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import app.y1deck.Bt;
import app.y1deck.Deck;
import app.y1deck.Eq;
import app.y1deck.Helper;
import app.y1deck.Prefs;
import app.y1deck.export.Library;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

public final class SettingsScreen extends ListScreen {
    // The first page has what is changed most (volume, Bluetooth, equalizer) and one row for each page of the rest.
    private static final int TOP = 0, EDITS = 1, DISPLAY = 2, BUTTONS = 3, BATTERY = 4, LIBRARY = 5, PLAYER = 6, BACKUP = 7, QUICK = 8;
    private static final String[] TITLES = { "Settings", "Edits", "Display", "Buttons", "Battery", "Library", "This player", "Backup and reset", "Quick menu" };
    private final int page, initialRow;

    public SettingsScreen(Deck deck) { this(deck, TOP, -1); }

    private SettingsScreen(Deck deck, int page) { this(deck, page, -1); }

    private SettingsScreen(Deck deck, int page, int initialRow) { super(deck); this.page = page; this.initialRow = initialRow; }

    /** The page with Brightness and Screen off after: opened by holding Centre on those quick menu items. */
    public static SettingsScreen display(Deck deck) { return new SettingsScreen(deck, DISPLAY, 0); }

    /** The same page, with Brightness (0) or Screen off after (1) selected. */
    public static SettingsScreen display(Deck deck, int row) { return new SettingsScreen(deck, DISPLAY, row); }

    @Override public void onShow() { super.onShow(); if (initialRow >= 0) select(initialRow); }

    @Override public String title() { return TITLES[page]; }

    private void open(int p) { deck.push(new SettingsScreen(deck, p)); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        switch (page) {
            case EDITS: edits(rows); break;
            case DISPLAY: display(rows); break;
            case BUTTONS: buttons(rows); break;
            case BATTERY: battery(rows); break;
            case LIBRARY: library(rows); break;
            case PLAYER: player(rows); break;
            case BACKUP: backup(rows); break;
            case QUICK: quick(rows); break;
            default: top(rows);
        }
        return rows;
    }

    private void top(List<Row> rows) {
        Prefs p = deck.prefs;
        Context ctx = deck.host.context();
        int maxVol = Math.max(1, deck.host.maxVolume());
        String[] vol = new String[maxVol + 1];
        for (int i = 0; i <= maxVol; i++) vol[i] = i == 0 ? "Off" : Math.round(i * 100f / maxVol) + "%";
        rows.add(new Row.Value("Volume", () -> vol, deck.host::volume, deck.host::volume, null));
        Eq eq = p.eq();
        rows.add(new Row.Nav(null, "Bluetooth", Bt.get(ctx).summary(), null, () -> deck.push(new BluetoothScreen(deck))));
        rows.add(new Row.Nav(null, "Equalizer", !eq.on ? "Off" : eq.parametric ? "Parametric" : Eq.PRESET_NAMES[eq.preset], null, () -> deck.push(new EqScreen(deck))));
        rows.add(new Row.Section("More settings"));
        rows.add(new Row.Nav(null, "Playback", PlaybackScreen.summary(deck), null, () -> deck.push(new PlaybackScreen(deck))));
        int n = deck.edits.count();
        rows.add(new Row.Nav(null, "Edits", (n == 0 ? "None yet" : n == 1 ? "1 edit" : n + " edits") + (p.autoSend() ? " · Save automatically" : ""), null, () -> open(EDITS)));
        rows.add(new Row.Nav(null, "Display", "Brightness " + Prefs.BRIGHT_LABELS[p.brightness()] + " · " + Prefs.WAVE_LABELS[p.waveform()] + " waveform", null, () -> open(DISPLAY)));
        rows.add(new Row.Nav(null, "Buttons", "Previous and Next: " + Prefs.SKIP_LABELS[p.skipTracks() ? 1 : 0].toLowerCase(Locale.ROOT) + " · " + Prefs.CLICK_LABELS[p.wheelClick()], null, () -> open(BUTTONS)));
        int q = app.y1deck.QuickMenu.items(p).size();
        rows.add(new Row.Nav(null, "Quick menu", "Hold Centre · " + (q == 1 ? "1 item" : q + " items"), null, () -> open(QUICK)));
        String dim = p.dimAfter() == 0 ? "No dimming" : "Dim after " + Prefs.DIM_LABELS[p.dimAfter()];
        String off = p.autoOff() == 0 ? "never turns off" : "turns off after " + Prefs.AUTO_OFF_LABELS[p.autoOff()];
        rows.add(new Row.Nav(null, "Battery", dim + " · " + off, null, () -> open(BATTERY)));
        Library lib = deck.library();
        rows.add(new Row.Nav(null, "Library", lib == null ? "No export" : lib.tracks.size() + " tracks", null, () -> open(LIBRARY)));
        rows.add(new Row.Nav(null, "This player", "Date, Android settings, turn off", null, () -> open(PLAYER)));
        File backup = savedBackup();
        rows.add(new Row.Nav(null, "Backup and reset", backup != null && backup.isFile() ? "Backed up " + DAY.format(new java.util.Date(backup.lastModified())) : "Not backed up", null, () -> open(BACKUP)));
        rows.add(new Row.Nav(null, "About", "Storage, memory, CPU, firmware", null, () -> deck.push(new AboutScreen(deck))));
    }

    private void edits(List<Row> rows) {
        Prefs p = deck.prefs;
        rows.add(new Row.Action(deck.sending ? "Saving edits…" : "Save edits to the export", null,
                deck.sending || deck.edits.count() == 0 ? Row.Action.DISABLED : Row.Action.NORMAL,
                () -> { if (!deck.sending && deck.edits.count() > 0) deck.host.sendEdits(); }));
        rows.add(new Row.Value("Save automatically", () -> Prefs.OFF_ON, () -> p.autoSend() ? 1 : 0, v -> { p.autoSend(v == 1); deck.host.autoSendChanged(); }, null));
        rows.add(new Row.Field("Edits", String.valueOf(deck.edits.count())));
        if (deck.sendStatus != null) rows.add(new Row.Message(deck.sendStatus));
        rows.add(new Row.Value("Count plays", () -> Prefs.OFF_ON, () -> p.countPlays() ? 1 : 0, v -> p.countPlays(v == 1), null));
        rows.add(new Row.Message("To bring the edits into rekordbox: right-click the card in rekordbox and choose Update Collection."));
    }

    private void display(List<Row> rows) {
        Prefs p = deck.prefs;
        Library lib = deck.library();
        rows.add(new Row.Value("Brightness", () -> Prefs.BRIGHT_LABELS, p::brightness, v -> { p.brightness(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Value("Screen off after", () -> OFF_LABELS, this::screenOff, this::screenOff, null));
        rows.add(new Row.Value("Stay on when charging", () -> Prefs.OFF_ON, () -> p.stayOn() ? 1 : 0, v -> { p.stayOn(v == 1); deck.host.stayOnChanged(); }, null));
        rows.add(new Row.Section("Player"));
        rows.add(new Row.Value("Waveform", () -> Prefs.WAVE_LABELS, p::waveform, p::waveform, null));
        if (p.waveform() == Prefs.WAVE_3BAND) rows.add(new Row.Message("3-Band needs rekordbox 6 or later. Other tracks show RGB."));
        rows.add(new Row.Value("Playhead", () -> Prefs.PLAYHEAD_LABELS, p::playhead, p::playhead, null));
        rows.add(new Row.Value("Time", () -> new String[] { "Remaining", "Elapsed" }, p::timeMode, p::timeMode, null));
        rows.add(new Row.Value("Key notation", () -> new String[] { "Camelot (8A)", "Classic (Am)" }, p::keyNotation, p::keyNotation, null));
        if (lib != null && !lib.tagCategories.isEmpty())
            rows.add(new Row.Nav(null, "Hide My Tags", HiddenTagsScreen.summary(deck, lib), null, () -> deck.push(new HiddenTagsScreen(deck, null))));
        rows.add(new Row.Section("Top bar"));
        rows.add(new Row.Value("Battery percentage", () -> Prefs.OFF_ON, () -> p.batteryPercent() ? 1 : 0, v -> p.batteryPercent(v == 1), null));
    }

    private void buttons(List<Row> rows) {
        Prefs p = deck.prefs;
        rows.add(new Row.Value("Previous and Next", () -> Prefs.SKIP_LABELS, () -> p.skipTracks() ? 1 : 0, v -> p.skipTracks(v == 1), null));
        rows.add(new Row.Message(p.skipTracks() ? "Press for the next track, hold for the next cue." : "Press for the next cue, hold for the next track."));
        rows.add(new Row.Value("Wheel click", () -> Prefs.CLICK_LABELS, p::wheelClick, v -> { p.wheelClick(v); deck.host.previewClick(); }, null));
        if (p.wheelClick() == Prefs.CLICK_SOUND) {
            rows.add(new Row.Value("Click sound", () -> Prefs.CLICK_SOUNDS, p::clickSound, v -> { p.clickSound(v); deck.host.previewClick(); }, null));
            rows.add(new Row.Value("Click volume", () -> Prefs.VOLUME_LABELS, p::clickVolume, v -> { p.clickVolume(v); deck.host.previewClick(); }, null));
        }
        rows.add(new Row.Nav(null, "Set up buttons", "Only if a button does the wrong thing", null, deck.host::startButtonSetup));
    }

    private void battery(List<Row> rows) {
        Prefs p = deck.prefs;
        Context ctx = deck.host.context();
        Bt bt = Bt.get(ctx);
        rows.add(new Row.Value("Dim after", () -> Prefs.DIM_LABELS, p::dimAfter, v -> { p.dimAfter(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Value("Turn off when paused", () -> Prefs.AUTO_OFF_LABELS, p::autoOff, v -> { p.autoOff(v); app.y1deck.AutoOff.arm(ctx); }, null));
        if (p.autoOff() > 0 && !Helper.installed(ctx)) rows.add(new Row.Message("Turning off needs the PDJ-1000 Helper app."));
        rows.add(new Row.Section("Bluetooth"));
        rows.add(new Row.Value("Off when unused", () -> Prefs.BT_IDLE_LABELS, p::btIdle, v -> { p.btIdle(v); bt.idleSettingChanged(); }, null));
        rows.add(new Row.Value("Off with wired headphones", () -> Prefs.OFF_ON, () -> p.btOffWired() ? 1 : 0, v -> { p.btOffWired(v == 1); bt.wiredSettingChanged(); }, null));
    }

    // Quick menu: the items it has in their order, then the others. Centre adds or removes one (added at the end);
    // Previous and Next move the selected one up or down among those it has.
    private final List<app.y1deck.QuickMenu.Item> quickRows = new ArrayList<>();

    private void quick(List<Row> rows) {
        List<app.y1deck.QuickMenu.Item> on = app.y1deck.QuickMenu.items(deck.prefs);
        quickRows.clear();
        quickRows.addAll(on);
        for (app.y1deck.QuickMenu.Item i : app.y1deck.QuickMenu.Item.values()) if (!on.contains(i)) quickRows.add(i);
        for (app.y1deck.QuickMenu.Item i : quickRows) {
            rows.add(new Row.Toggle(i.label, on.contains(i), () -> {
                List<app.y1deck.QuickMenu.Item> now = app.y1deck.QuickMenu.items(deck.prefs);
                if (!now.remove(i)) now.add(i);
                app.y1deck.QuickMenu.save(deck.prefs, now);
                refresh();
                select(quickRows.indexOf(i));
            }));
        }
        rows.add(new Row.Message("Hold Centre to open it. Centre adds or removes an item; Previous and Next move it."));
    }

    @Override public boolean press(app.y1deck.Button b, boolean longPress) {
        if (page != QUICK || (b != app.y1deck.Button.PREV && b != app.y1deck.Button.NEXT)) return super.press(b, longPress);
        int at = selected();
        List<app.y1deck.QuickMenu.Item> on = app.y1deck.QuickMenu.items(deck.prefs);
        if (at < 0 || at >= on.size()) return true; // only items in the menu have an order
        int to = at + (b == app.y1deck.Button.NEXT ? 1 : -1);
        if (to < 0 || to >= on.size()) return true;
        java.util.Collections.swap(on, at, to);
        app.y1deck.QuickMenu.save(deck.prefs, on);
        refresh();
        select(to);
        return true;
    }

    private void library(List<Row> rows) {
        Library lib = deck.library();
        rows.add(new Row.Field("Export", deck.host.exportPath()));
        rows.add(new Row.Field("Tracks", lib == null ? "" : String.valueOf(lib.tracks.size())));
        rows.add(new Row.Action("Read the export again", null, Row.Action.NORMAL, deck.host::reread));
    }

    private void player(List<Row> rows) {
        Context ctx = deck.host.context();
        rows.add(new Row.Nav(null, "Date and time", DATE.format(new java.util.Date()), null, () -> deck.push(new DateTimeScreen(deck))));
        rows.add(new Row.Nav(null, "Android settings", Helper.installed(ctx) ? "Menu brings you back here" : "The wheel needs the PDJ-1000 Helper app", null,
                () -> { if (!Helper.androidSettings(ctx)) deck.toast("Can't open Android's settings"); }));
        rows.add(new Row.Action("Turn off", null, Row.Action.NORMAL, () -> deck.push(new ConfirmScreen(deck, "Turn off",
                "Stops the music and turns the Y1 off.", "Turn off", () -> power("off")))));
        rows.add(new Row.Action("Restart", null, Row.Action.NORMAL, () -> deck.push(new ConfirmScreen(deck, "Restart",
                "Stops the music and restarts the Y1. It takes about a minute.", "Restart", () -> power("restart")))));
    }

    private void backup(List<Row> rows) {
        Prefs p = deck.prefs;
        File backup = savedBackup();
        boolean saved = backup != null && backup.isFile();
        rows.add(new Row.Action("Back up settings", saved ? DAY.format(new java.util.Date(backup.lastModified())) : null,
                backup == null ? Row.Action.DISABLED : Row.Action.NORMAL, this::backUp));
        rows.add(new Row.Action("Restore settings", null, saved ? Row.Action.NORMAL : Row.Action.DISABLED, () -> {
            if (saved) deck.push(new ConfirmScreen(deck, "Restore settings", "Replaces PDJ-1000's settings with the ones in the backup.", "Restore settings", this::restore));
        }));
        rows.add(new Row.Message("The backup is " + BACKUP_NAME + " on the card."));
        rows.add(new Row.Section("Reset"));
        rows.add(new Row.Action("Reset settings", null, Row.Action.DANGER, () -> deck.push(new ConfirmScreen(deck, "Reset settings",
                "Puts PDJ-1000's settings back to their defaults. Your edits, History, the export and the button setup stay.", "Reset settings",
                () -> { p.reset(); deck.settingsReplaced(); deck.toast("Settings reset"); }))));
        rows.add(new Row.Action("Clear History", null, Row.Action.DANGER, () -> deck.push(new ConfirmScreen(deck, "Clear History",
                "Empties the list of tracks played on this player. Plays already saved to the export stay there.", "Clear History",
                () -> { p.clearHistory(); deck.toast("History cleared"); }))));
    }

    private static final java.text.SimpleDateFormat DAY = new java.text.SimpleDateFormat("d MMM yyyy", Locale.ENGLISH),
            DATE = new java.text.SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH);
    private final Handler main = new Handler(Looper.getMainLooper());

    /** "off" or "restart", see Helper. */
    private void power(String what) {
        android.content.Context ctx = deck.host.context();
        if (!Helper.installed(ctx)) { deck.toast("Needs the PDJ-1000 Helper app"); return; }
        deck.edits.flush();
        deck.push(new PowerScreen(deck, what));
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

    private static final String BACKUP_NAME = "PDJ-1000 settings.json", OLD_BACKUP_NAME = "Y1 Deck settings.json";

    /** Next to the export on the card; null without one. */
    private File backupFile() { return deck.library() == null ? null : new File(deck.library().root, BACKUP_NAME); }

    /** The backup to restore: one made under the app's old name counts until there is a new one. */
    private File savedBackup() {
        File f = backupFile();
        if (f == null || f.isFile()) return f;
        File old = new File(f.getParentFile(), OLD_BACKUP_NAME);
        return old.isFile() ? old : f;
    }

    private void backUp() {
        final File f = backupFile();
        if (f == null) return;
        final byte[] data;
        try {
            data = deck.prefs.backup().getBytes("UTF-8");
        } catch (Exception e) {
            deck.toast("Settings not backed up");
            return;
        }
        final File part = new File(f.getPath() + ".part");
        new Thread(() -> {
            boolean ok = true;
            try {
                try (FileOutputStream out = new FileOutputStream(part)) {
                    out.write(data);
                    out.getFD().sync();
                }
                if (!part.renameTo(f)) throw new IOException("rename failed");
            } catch (Exception e) {
                part.delete();
                ok = false;
            }
            final boolean done = ok;
            main.post(() -> {
                deck.toast(done ? "Settings backed up" : "Settings not backed up");
                refresh();
            });
        }, "backup").start();
    }

    private void restore() {
        final File f = savedBackup();
        if (f == null) return;
        new Thread(() -> {
            String text = null;
            try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
                byte[] b = new byte[(int) Math.min(f.length(), 1 << 20)];
                in.readFully(b);
                text = new String(b, "UTF-8");
            } catch (Exception ignored) {
                // the toast below is enough
            }
            final String data = text;
            main.post(() -> {
                if (data == null) { deck.toast("The backup could not be read"); return; }
                try {
                    deck.prefs.restore(data);
                    deck.settingsReplaced();
                    deck.toast("Settings restored");
                } catch (Exception e) {
                    deck.toast("The backup could not be read");
                }
            });
        }, "restore").start();
    }
}
