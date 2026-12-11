package app.ydj1000.screens;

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

import app.ydj1000.Bt;
import app.ydj1000.Deck;
import app.ydj1000.Eq;
import app.ydj1000.Helper;
import app.ydj1000.Prefs;
import app.ydj1000.export.Library;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

public final class SettingsScreen extends ListScreen {
    // The first page has what is changed most (volume, Bluetooth, equalizer) and one row for each page of the rest.
    private static final int TOP = 0, EDITS = 1, DISPLAY = 2, BUTTONS = 3, BATTERY = 4, LIBRARY = 5, PLAYER = 6, BACKUP = 7, QUICK = 8;
    private static final String[] TITLES = { "Settings", "Edits", "Display", "Buttons", "Battery", "Library", "This player", "Backup and reset", "Quick menu" };
    private final int page, initialRow;

    public SettingsScreen(Deck deck) { this(deck, TOP, -1); }

    private SettingsScreen(Deck deck, int page) { this(deck, page, -1); }

    private SettingsScreen(Deck deck, int page, int initialRow) { super(deck); this.page = page; this.initialRow = initialRow; }

    /** The Display page, opened on Brightness as holding Centre on that quick menu item does. */
    public static SettingsScreen display(Deck deck) { return new SettingsScreen(deck, DISPLAY, 0); }

    /** The same page, with Brightness selected. */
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
        int q = app.ydj1000.QuickMenu.items(p).size();
        rows.add(new Row.Nav(null, "Quick menu", "Hold Centre · " + (q == 1 ? "1 item" : q + " items"), null, () -> open(QUICK)));
        String dim = p.dimAfter() == 0 ? "No dimming" : "Dim after " + Prefs.DIM_LABELS[p.dimAfter()];
        String off = p.autoOff() == 0 ? "never turns off" : "turns off after " + Prefs.AUTO_OFF_LABELS[p.autoOff()];
        rows.add(new Row.Nav(null, "Battery", dim + " · " + off, null, () -> open(BATTERY)));
        Library lib = deck.library();
        rows.add(new Row.Nav(null, "Library", lib == null ? "No export" : lib.tracks.size() + " tracks", null, () -> open(LIBRARY)));
        rows.add(new Row.Nav(null, "This player", "Date, Android settings, turn off", null, () -> open(PLAYER)));
        rows.add(new Row.Nav(null, "Tips and gestures", "The wheel, the quick menu, editing and saving", null, () -> deck.push(new TipsScreen(deck))));
        File backup = savedBackup();
        rows.add(new Row.Nav(null, "Backup and reset", backup != null && backup.isFile() ? "Backed up " + DAY.format(new java.util.Date(backup.lastModified())) : "Not backed up", null, () -> open(BACKUP)));
        rows.add(new Row.Nav(null, "About", "Storage, memory, CPU, firmware", null, () -> deck.push(new AboutScreen(deck))));
    }

    private void edits(List<Row> rows) {
        Prefs p = deck.prefs;
        rows.add(new Row.Action(deck.sending ? "Saving edits…" : "Save edits to the export", null,
                deck.sending || deck.edits.count() == 0 ? Row.Action.DISABLED : Row.Action.NORMAL,
                () -> { if (!deck.sending && deck.edits.count() > 0) deck.host.sendEdits(); }));
        rows.add(new Row.Toggle("Save automatically", p.autoSend(), () -> { p.autoSend(!p.autoSend()); deck.host.autoSendChanged(); }));
        rows.add(new Row.Field("Edits", String.valueOf(deck.edits.count())));
        if (deck.sendStatus != null) rows.add(new Row.Message(deck.sendStatus));
        rows.add(new Row.Toggle("Count plays", p.countPlays(), () -> p.countPlays(!p.countPlays())));
        rows.add(new Row.Message("To bring the edits into rekordbox: right-click the card in rekordbox and choose Update Collection."));
    }

    private void display(List<Row> rows) {
        Prefs p = deck.prefs;
        Library lib = deck.library();
        rows.add(new Row.Value("Brightness", () -> Prefs.BRIGHT_LABELS, p::brightness, v -> { p.brightness(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Section("Player"));
        rows.add(new Row.Value("Waveform", () -> Prefs.WAVE_LABELS, p::waveform, p::waveform, null));
        if (p.waveform() == Prefs.WAVE_3BAND) rows.add(new Row.Message("3-Band needs rekordbox 6 or later. Other tracks show RGB."));
        rows.add(new Row.Value("Wave position", () -> Prefs.PLAYHEAD_LABELS, p::playhead, p::playhead, null));
        rows.add(new Row.Value("Time", () -> new String[] { "Remaining", "Elapsed" }, p::timeMode, p::timeMode, null));
        rows.add(new Row.Value("Key notation", () -> new String[] { "Camelot (8A)", "Classic (Am)" }, p::keyNotation, p::keyNotation, null));
        if (lib != null && !lib.tagCategories.isEmpty())
            rows.add(new Row.Nav(null, "Hide My Tags", HiddenTagsScreen.summary(deck, lib), null, () -> deck.push(new HiddenTagsScreen(deck, null))));
        rows.add(new Row.Section("Lists"));
        rows.add(new Row.Toggle("Compact track lists", p.compactLists(), () -> p.compactLists(!p.compactLists())));
        rows.add(new Row.Section("Top bar"));
        rows.add(new Row.Toggle("Battery percentage", p.batteryPercent(), () -> p.batteryPercent(!p.batteryPercent())));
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
        // the screen and the player are separate: say so before the numbers
        rows.add(new Row.Message("The screen dims, then turns off. The player powers off only after a pause."));
        rows.add(new Row.Value("Dim screen after", () -> Prefs.DIM_LABELS, p::dimAfter, v -> { p.dimAfter(v); deck.host.brightnessChanged(); }, null));
        rows.add(new Row.Value("Turn screen off after", () -> OFF_LABELS, this::screenOff, this::screenOff, null));
        rows.add(new Row.Value("Power off when paused", () -> Prefs.AUTO_OFF_LABELS, p::autoOff, v -> { p.autoOff(v); app.ydj1000.AutoOff.arm(ctx); }, null));
        rows.add(new Row.Toggle("Stay on when charging", p.stayOn(), () -> { p.stayOn(!p.stayOn()); deck.host.stayOnChanged(); }));
        if (p.autoOff() > 0 && !Helper.installed(ctx)) rows.add(new Row.Message("Powering off needs the YDJ-1000 Helper app."));
        rows.add(new Row.Section("Bluetooth"));
        rows.add(new Row.Value("Off when unused", () -> Prefs.BT_IDLE_LABELS, p::btIdle, v -> { p.btIdle(v); bt.idleSettingChanged(); }, null));
        rows.add(new Row.Toggle("Off with wired headphones", p.btOffWired(), () -> { p.btOffWired(!p.btOffWired()); bt.wiredSettingChanged(); }));
    }

    /** Open the Battery page on one of its rows, as holding Centre on Screen off in the quick menu does. */
    public static SettingsScreen battery(Deck deck, int row) { return new SettingsScreen(deck, BATTERY, row); }

    // Quick menu: the ring's items first and numbered in ring order, then the ones it does not have.
    // Centre adds or removes one and the row stays where it is (only its check box and number change),
    // so the list never jumps under the wheel; the sections are sorted again when the page is opened
    // or an item is moved. Previous and Next move a ring item. The row list also carries the hint and
    // section rows, so rowItems maps each row back to its item (null on those rows).
    private final List<app.ydj1000.QuickMenu.Item> rowItems = new ArrayList<>();
    /** The order the rows are shown in, fixed while items are added and removed; null to sort again. */
    private List<app.ydj1000.QuickMenu.Item> shownRing, shownRest;

    private void quick(List<Row> rows) {
        List<app.ydj1000.QuickMenu.Item> on = app.ydj1000.QuickMenu.items(deck.prefs);
        if (shownRing == null) {
            shownRing = new ArrayList<>(on);
            shownRest = new ArrayList<>();
            for (app.ydj1000.QuickMenu.Item i : app.ydj1000.QuickMenu.Item.values()) if (!on.contains(i)) shownRest.add(i);
        }
        rowItems.clear();
        rows.add(new Row.Message("Centre adds or removes a ring item. Previous and Next move it in this order."));
        rowItems.add(null);
        quickSection(rows, "In the ring", shownRing, on);
        quickSection(rows, "Add an item", shownRest, on);
    }

    private void quickSection(List<Row> rows, String title, List<app.ydj1000.QuickMenu.Item> items, List<app.ydj1000.QuickMenu.Item> on) {
        if (items.isEmpty()) return;
        rows.add(new Row.Section(title));
        rowItems.add(null);
        for (final app.ydj1000.QuickMenu.Item i : items) {
            int n = on.indexOf(i);
            rows.add(new Row.Toggle(n >= 0 ? String.valueOf(n + 1) : "", i.label, n >= 0, () -> toggleQuick(i)));
            rowItems.add(i);
        }
    }

    /** Centre on a quick menu item: take it out of the ring, or add it at the end. The row stays put. */
    private void toggleQuick(app.ydj1000.QuickMenu.Item item) {
        List<app.ydj1000.QuickMenu.Item> now = app.ydj1000.QuickMenu.items(deck.prefs);
        if (!now.remove(item)) now.add(item);
        app.ydj1000.QuickMenu.save(deck.prefs, now);
        // ListScreen.centre refreshes a Toggle after it runs, keeping the selected row and the scroll
    }

    /** The row a quick menu item is on now, or -1 when it is not in the list. */
    private int rowOf(app.ydj1000.QuickMenu.Item item) {
        for (int i = 0; i < rowItems.size(); i++) if (rowItems.get(i) == item) return i;
        return -1;
    }

    @Override public boolean press(app.ydj1000.Button b, boolean longPress) {
        if (page != QUICK || (b != app.ydj1000.Button.PREV && b != app.ydj1000.Button.NEXT)) return super.press(b, longPress);
        int at = selected();
        if (at < 0 || at >= rowItems.size()) return true;
        app.ydj1000.QuickMenu.Item item = rowItems.get(at);
        if (item == null) return true;
        List<app.ydj1000.QuickMenu.Item> on = app.ydj1000.QuickMenu.items(deck.prefs);
        int from = on.indexOf(item);
        if (from < 0) { deck.toast("Add it to the ring first"); return true; } // only an item in the ring has an order
        int to = from + (b == app.ydj1000.Button.NEXT ? 1 : -1);
        if (to < 0 || to >= on.size()) return true;
        java.util.Collections.swap(on, from, to);
        app.ydj1000.QuickMenu.save(deck.prefs, on);
        shownRing = null; // moving sorts the sections again, so the ring rows show the new order
        refresh();
        int row = rowOf(item);
        if (row >= 0) select(row);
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
        rows.add(new Row.Nav(null, "Android settings", Helper.installed(ctx) ? "Menu brings you back here" : "The wheel needs the YDJ-1000 Helper app", null,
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
            if (saved) deck.push(new ConfirmScreen(deck, "Restore settings", "Replaces YDJ-1000's settings with the ones in the backup.", "Restore settings", this::restore));
        }));
        rows.add(new Row.Message("The backup is " + BACKUP_NAME + " on the card."));
        rows.add(new Row.Section("Reset"));
        rows.add(new Row.Action("Reset settings", null, Row.Action.DANGER, () -> deck.push(new ConfirmScreen(deck, "Reset settings",
                "Puts YDJ-1000's settings back to their defaults. Your edits, History, the export and the button setup stay.", "Reset settings",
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
        if (!Helper.installed(ctx)) { deck.toast("Needs the YDJ-1000 Helper app"); return; }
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

    private static final String BACKUP_NAME = "YDJ-1000 settings.json";
    /** Backups made under the app's earlier names, newest name first. */
    private static final String[] OLD_BACKUP_NAMES = { "PDJ-1000 settings.json", "Y1 Deck settings.json" };

    /** Next to the export on the card; null without one. */
    private File backupFile() { return deck.library() == null ? null : new File(deck.library().root, BACKUP_NAME); }

    /** The backup to restore: one made under an old name of the app counts until there is a new one. */
    private File savedBackup() {
        File f = backupFile();
        if (f == null || f.isFile()) return f;
        for (String name : OLD_BACKUP_NAMES) {
            File old = new File(f.getParentFile(), name);
            if (old.isFile()) return old;
        }
        return f;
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
