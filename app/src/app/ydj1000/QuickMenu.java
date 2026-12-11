package app.ydj1000;

import android.bluetooth.BluetoothDevice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.ydj1000.export.Cue;
import app.ydj1000.export.Playlist;
import app.ydj1000.screens.AddToPlaylistScreen;
import app.ydj1000.screens.BluetoothScreen;
import app.ydj1000.screens.CuePage;
import app.ydj1000.screens.EqScreen;
import app.ydj1000.screens.PlaybackScreen;
import app.ydj1000.screens.SettingsScreen;
import app.ydj1000.screens.TrackInfoScreen;
import app.ydj1000.screens.TrackListScreen;

/**
 * The quick menu: a ring of shortcuts over any screen, opened by holding Centre. The wheel goes round
 * it and Centre uses the item: switches and choices change in place and the ring stays, anything that
 * opens a page or acts once closes it. Holding Centre on an item instead opens the page where that item
 * is set. Which items it has, and their order, are set in Settings.
 */
public final class QuickMenu {
    public enum Item {
        BLUETOOTH("bt", "Bluetooth", "bt"),
        EARBUDS("earbuds", "Earbuds", "headphones"),
        EQ("eq", "Equalizer", "eq"),
        EQ_PRESET("eqPreset", "EQ preset", "now"),
        SHUFFLE("shuffle", "Shuffle", "shuffle"),
        REPEAT("repeat", "Repeat", "repeat"),
        SLEEP("sleep", "Sleep timer", "moon"),
        ADD_LAST("addLast", "Add to last playlist", "plus"),
        ADD_PICK("addPick", "Add to playlist", "list"),
        MIXES("mixes", "Mixes Well", "mix"),
        HOT_CUE("hotCue", "Add hot cue", "cue"),
        MEMORY_CUE("memoryCue", "Add memory cue", "memory"),
        RATING("rating", "Rating", "star"),
        BRIGHTNESS("brightness", "Brightness", "sun"),
        SCREEN_OFF("screenOff", "Screen off", "screen");

        public final String id, label, icon;
        Item(String id, String label, String icon) { this.id = id; this.label = label; this.icon = icon; }

        public static Item of(String id) {
            for (Item i : values()) if (i.id.equals(id)) return i;
            return null;
        }
    }

    /** What it has until it is changed in Settings. */
    public static final List<Item> DEFAULT = Arrays.asList(Item.BLUETOOTH, Item.EARBUDS, Item.EQ, Item.SHUFFLE, Item.ADD_LAST);

    private QuickMenu() {}

    /** The lines under the item's name in the middle of the ring ("\n" between them). */
    public static String state(Deck d, Item i) {
        Bt bt = Bt.get(d.host.context());
        PlayerService p = d.player();
        switch (i) {
            case BLUETOOTH: return bt.switching() ? (bt.on() ? "Turning off" : "Turning on") : bt.on() ? "On" : "Off";
            case EARBUDS: {
                BluetoothDevice e = bt.lastDevice();
                if (!bt.on()) return bt.connectingWhenOn() || bt.switching() ? "Turning Bluetooth on" + (e == null ? "" : "\n" + Bt.name(e))
                        : (e == null ? "Bluetooth off" : Bt.name(e) + "\nBluetooth off");
                return e == null ? "None paired" : Bt.name(e) + "\n" + bt.stateText(e);
            }
            case EQ: { Eq e = d.prefs.eq(); return !e.on ? "Off" : e.parametric ? "On · Parametric" : "On · " + Eq.PRESET_NAMES[e.preset]; }
            case EQ_PRESET: { Eq e = d.prefs.eq(); return !e.on ? "Off" : e.parametric ? "Parametric" : Eq.PRESET_NAMES[e.preset]; }
            case SHUFFLE: return d.prefs.shuffle() ? "On" : "Off";
            case REPEAT: return Prefs.REPEAT_LABELS[d.prefs.repeat()];
            case SLEEP: {
                if (p == null || p.sleep() == 0) return "Off";
                int left = p.sleepLeftMin();
                return left >= 0 ? left + " min left" : PlayerService.SLEEP_LABELS[p.sleep()];
            }
            case ADD_LAST: {
                Playlist last = d.edits.lastPlaylist(d.library());
                if (d.track() == null) return "Nothing loaded";
                if (last == null) return "Choose a playlist";
                return (last.tracks.contains(d.track()) ? "Added to " : "") + last.name;
            }
            case ADD_PICK: case MIXES: return d.track() == null ? "Nothing loaded" : "";
            case HOT_CUE: {
                if (d.track() == null) return "Nothing loaded";
                int slot = freeHotSlot(d);
                return slot == 0 ? "A to H are all set" : "In slot " + (char) ('A' + slot - 1);
            }
            case RATING: {
                if (d.track() == null) return "Nothing loaded";
                int r = d.track().rating;
                return r == 0 ? "No rating" : r == 1 ? "1 star" : r + " stars";
            }
            case BRIGHTNESS: return Prefs.BRIGHT_LABELS[d.prefs.brightness()];
            case MEMORY_CUE: return d.track() == null ? "Nothing loaded" : "At " + app.ydj1000.ui.Ui.time(Math.max(0, d.quantized(d.positionMs())), false);
            default: return "";
        }
    }

    /** True when the item is a switch that is on now: its icon shows it. */
    public static boolean on(Deck d, Item i) {
        Bt bt = Bt.get(d.host.context());
        switch (i) {
            case BLUETOOTH: return bt.on();
            case EARBUDS: { BluetoothDevice e = bt.lastDevice(); return e != null && bt.connected(e); }
            case EQ: case EQ_PRESET: return d.prefs.eq().on;
            case SHUFFLE: return d.prefs.shuffle();
            case REPEAT: return d.prefs.repeat() != PlayerService.REPEAT_OFF;
            case SLEEP: return d.player() != null && d.player().sleep() > 0;
            case RATING: return d.track() != null && d.track().rating > 0;
            default: return false;
        }
    }

    /** The icon, which for Repeat shows which repeat. */
    public static String icon(Deck d, Item i) {
        return i == Item.REPEAT && d.prefs.repeat() == PlayerService.REPEAT_TRACK ? "repeat1" : i.icon;
    }

    /** Uses the item. Returns true when the ring stays open. */
    static boolean use(Deck d, Item i) {
        Bt bt = Bt.get(d.host.context());
        PlayerService p = d.player();
        switch (i) {
            case BLUETOOTH:
                if (!bt.available()) { d.toast("This player has no Bluetooth"); return true; }
                if (!bt.switching()) bt.setOn(!bt.on());
                return true;
            case EARBUDS:
                if (!bt.available()) { d.toast("This player has no Bluetooth"); return true; }
                if (!bt.toggleLast(() -> d.toast("Couldn't connect, try again"), () -> d.toast("Bluetooth is on: pair earbuds in Settings, Bluetooth")))
                    d.toast("Pair earbuds in Settings, Bluetooth");
                return true;
            case EQ: {
                Eq e = d.prefs.eq();
                e.on = !e.on;
                d.prefs.eq(e);
                if (p != null) p.applyEq();
                return true;
            }
            case EQ_PRESET: {
                Eq e = d.prefs.eq();
                if (e.on && !e.parametric) e.preset = (e.preset + 1) % Eq.PRESET_NAMES.length;
                e.on = true;
                e.parametric = false;
                d.prefs.eq(e);
                if (p != null) p.applyEq();
                return true;
            }
            case SHUFFLE: d.shuffle(!d.prefs.shuffle()); return true;
            case REPEAT: {
                int r = (d.prefs.repeat() + 1) % Prefs.REPEAT_LABELS.length;
                d.prefs.repeat(r);
                if (p != null) p.setRepeat(r);
                return true;
            }
            case SLEEP:
                if (p != null) p.setSleep((p.sleep() + 1) % PlayerService.SLEEP_LABELS.length);
                return true;
            case ADD_LAST: {
                if (d.track() == null || d.library() == null) { d.toast("Pick a track to play"); return true; }
                Playlist last = d.edits.lastPlaylist(d.library());
                if (last == null) { d.push(new AddToPlaylistScreen(d, d.track())); return false; }
                d.toast(d.edits.addToPlaylist(last, d.track()) ? "Added to " + last.name : "Already in " + last.name);
                return false;
            }
            case ADD_PICK:
                if (d.track() == null || d.library() == null) { d.toast("Pick a track to play"); return true; }
                d.push(new AddToPlaylistScreen(d, d.track()));
                return false;
            case MIXES:
                if (d.track() == null || d.library() == null) { d.toast("Pick a track to play"); return true; }
                d.push(TrackListScreen.mixes(d));
                return false;
            case HOT_CUE: {
                if (d.track() == null || p == null) { d.toast("Pick a track to play"); return true; }
                if (!d.canEditCues()) { d.toast("Reading the cues, try again in a moment"); return true; }
                int slot = freeHotSlot(d);
                if (slot == 0) { d.toast("Hot cues A to H are all set"); return true; }
                int color = app.ydj1000.ui.Ui.CUE_COLORS[(slot - 1) % app.ydj1000.ui.Ui.CUE_COLORS.length];
                // a running loop becomes a hot loop, as on the Cues page
                Cue c = p.looping() ? new Cue(slot, p.loopIn(), p.loopOut(), "", color)
                        : new Cue(slot, Math.max(0, d.quantized(d.positionMs())), -1, "", color);
                d.cues().add(c);
                d.cuesEdited();
                d.toast("Hot cue " + (char) ('A' + slot - 1) + " at " + app.ydj1000.ui.Ui.time(c.timeMs, false));
                return false;
            }
            case MEMORY_CUE: {
                if (d.track() == null || p == null) { d.toast("Pick a track to play"); return true; }
                if (!d.canEditCues()) { d.toast("Reading the cues, try again in a moment"); return true; }
                if (p.looping()) { d.saveLoop(); return false; }
                int at = Math.max(0, d.quantized(d.positionMs()));
                List<Cue> cues = d.cues();
                for (Cue c : cues) if (!c.hot() && Math.abs(c.timeMs - at) < 50) { d.toast("There is a memory cue here already"); return true; }
                cues.add(new Cue(0, at, -1, "", Cue.DEFAULT_MEMORY));
                d.cuesEdited();
                d.toast("Memory cue at " + app.ydj1000.ui.Ui.time(at, false));
                return false;
            }
            case RATING: {
                if (d.track() == null) { d.toast("Pick a track to play"); return true; }
                d.beforeMetadataEdit(d.track());
                d.track().rating = (d.track().rating + 1) % 6; // 1 to 5 stars, then none again
                d.trackEdited(d.track());
                return true;
            }
            case BRIGHTNESS: {
                // 20, 40, 60, 80, 100%, then 20% again; a level set in between goes to the next step up
                int b = d.prefs.brightness(), next = b % 2 == 1 ? b + 2 : b + 1; // odd indexes are 20, 40 .. 100%
                if (next >= Prefs.BRIGHT_LEVELS.length) next = 1;
                d.prefs.brightness(next);
                d.host.brightnessChanged();
                return true;
            }
            case SCREEN_OFF: d.host.screenOff(); return false;
            default: return false;
        }
    }

    /**
     * Holding Centre on the ring opens the page where the item is set, or where the thing it does is
     * done. Nothing is opened for an item that needs a loaded track when there is none.
     */
    static void settings(Deck d, Item i) {
        switch (i) {
            case BLUETOOTH: case EARBUDS: d.push(new BluetoothScreen(d)); return;
            case EQ: d.push(new EqScreen(d, "on")); return;
            case EQ_PRESET: d.push(new EqScreen(d, "preset")); return;
            case SHUFFLE: d.push(new PlaybackScreen(d, 0)); return;
            case REPEAT: d.push(new PlaybackScreen(d, 1)); return;
            case SLEEP: d.push(new PlaybackScreen(d, 2)); return;
            case BRIGHTNESS: d.push(SettingsScreen.display(d, 0)); return;
            case SCREEN_OFF: d.push(SettingsScreen.battery(d, 2)); return;
            case HOT_CUE:
                if (d.track() == null) { d.toast("Pick a track to play"); return; }
                int slot = freeHotSlot(d);
                d.push(new CuePage(d, slot > 0 ? "p" + slot : "mem")); return;
            case MEMORY_CUE:
                if (d.track() == null) { d.toast("Pick a track to play"); return; }
                d.push(new CuePage(d, "mem")); return;
            case RATING:
                if (d.track() == null) { d.toast("Pick a track to play"); return; }
                d.push(new TrackInfoScreen(d, d.track())); return;
            case ADD_LAST: case ADD_PICK:
                if (d.track() == null || d.library() == null) { d.toast("Pick a track to play"); return; }
                d.push(new AddToPlaylistScreen(d, d.track())); return;
            case MIXES:
                if (d.track() == null || d.library() == null) { d.toast("Pick a track to play"); return; }
                d.push(TrackListScreen.mixes(d)); return;
            default: return;
        }
    }

    /** The first hot cue slot (1 = A to 8 = H) the loaded track has free, or 0 when all are set. */
    private static int freeHotSlot(Deck d) {
        boolean[] used = new boolean[9];
        for (Cue c : d.cues()) if (c.slot >= 1 && c.slot <= 8) used[c.slot] = true;
        for (int s = 1; s <= 8; s++) if (!used[s]) return s;
        return 0;
    }

    /** The items in the order set, from the saved ids. */
    public static List<Item> items(Prefs p) {
        List<Item> out = new ArrayList<>();
        String s = p.quickMenu();
        if (s == null) return new ArrayList<>(DEFAULT);
        for (String id : s.split(",")) {
            Item i = Item.of(id.trim());
            if (i != null && !out.contains(i)) out.add(i);
        }
        return out;
    }

    public static void save(Prefs p, List<Item> items) {
        StringBuilder s = new StringBuilder();
        for (Item i : items) s.append(s.length() == 0 ? "" : ",").append(i.id);
        p.quickMenu(s.toString());
    }
}
