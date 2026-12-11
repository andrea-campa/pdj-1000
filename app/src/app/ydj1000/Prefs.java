package app.ydj1000;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.EnumMap;
import java.util.Map;

import app.ydj1000.export.SortKey;

/** Settings kept between launches. */
public final class Prefs {
    public static final int KEY_CAMELOT = 0, KEY_CLASSIC = 1;
    public static final int WAVE_COLOUR = 0, WAVE_BLUE = 1, WAVE_3BAND = 2;
    public static final String[] WAVE_LABELS = { "RGB", "Blue", "3-Band" };
    public static final int TIME_REMAINING = 0, TIME_ELAPSED = 1;
    /** Detail waveform zoom, bars across the screen: 1 beat to 32 bars. */
    public static final float[] ZOOM_BARS = { 0.25f, 0.5f, 1, 2, 4, 8, 16, 32 };
    /** The zoom shown in the waveform's corner. */
    public static final String[] ZOOM_LABELS = { "1 BEAT", "2 BEATS", "1 BAR", "2 BARS", "4 BARS", "8 BARS", "16 BARS", "32 BARS" };
    public static final int ZOOM_DEFAULT = 4;

    private final SharedPreferences sp;
    private final Map<Button, int[]> keys = new EnumMap<Button, int[]>(Button.class);

    Prefs(Context context) {
        sp = context.getSharedPreferences("deck", Context.MODE_PRIVATE);
        loadKeys();
    }

    private void loadKeys() {
        for (Button b : Button.values()) keys.put(b, parse(sp.getString("key." + b.name(), null), b.defaults));
    }

    // ------------------------------------------------------------------ reset, backup and restore

    /** Kept in the same file but not settings: the play log, plays not yet in the edits, and the export's keys. */
    private static boolean setting(String key) { return !key.equals("history") && !key.equals("pendingPlays") && !key.equals("exportKeys"); }

    /** Back to the defaults. The button setup stays: without it the buttons might not work at all. */
    public void reset() {
        SharedPreferences.Editor ed = sp.edit();
        for (String k : sp.getAll().keySet()) if (setting(k) && !k.startsWith("key.")) ed.remove(k);
        ed.apply();
    }

    public synchronized void clearHistory() { sp.edit().remove("history").apply(); }

    private static final String BACKUP_KIND = "YDJ-1000 settings";
    /** Backups made under the app's earlier names (Y1 Deck, then PDJ-1000 until December 2026) still restore. */
    private static final String[] OLD_KINDS = { "PDJ-1000 settings", "Y1 Deck settings" };

    /** The settings as text, each with its type ({@link #restore} reads it). */
    public String backup() throws JSONException {
        JSONObject all = new JSONObject();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            Object v = e.getValue();
            String type = v instanceof Integer ? "int" : v instanceof Boolean ? "bool" : v instanceof String ? "text" : null;
            if (type != null && setting(e.getKey())) all.put(e.getKey(), new JSONObject().put(type, v));
        }
        return new JSONObject().put("kind", BACKUP_KIND).put("settings", all).toString(1);
    }

    /** Replaces the settings with a backup's; nothing changes when the text is not a whole backup. */
    public void restore(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        String kind = o.optString("kind");
        if (!BACKUP_KIND.equals(kind) && !java.util.Arrays.asList(OLD_KINDS).contains(kind)) throw new JSONException("Not a YDJ-1000 backup");
        JSONObject all = o.getJSONObject("settings");
        SharedPreferences.Editor ed = sp.edit();
        for (String k : sp.getAll().keySet()) if (setting(k)) ed.remove(k);
        for (java.util.Iterator<?> i = all.keys(); i.hasNext(); ) {
            String k = (String) i.next();
            JSONObject v = all.getJSONObject(k);
            if (!setting(k)) continue;
            if (v.has("int")) ed.putInt(k, v.getInt("int"));
            else if (v.has("bool")) ed.putBoolean(k, v.getBoolean("bool"));
            else ed.putString(k, v.getString("text"));
        }
        ed.commit();
        loadKeys();
    }

    // ------------------------------------------------------------------ settings

    /** Plays the list in a random order. */
    public boolean shuffle() { return sp.getBoolean("shuffle", false); }
    public void shuffle(boolean v) { sp.edit().putBoolean("shuffle", v).apply(); }

    /** At the end of a track: play the next one, or load it and wait for Play. */
    public boolean autoNext() { return sp.getBoolean("autoNext", true); }
    public void autoNext(boolean v) { sp.edit().putBoolean("autoNext", v).apply(); }

    /** What a press of Previous or Next does; holding it does the other. */
    public static final String[] SKIP_LABELS = { "Cues", "Tracks" };
    public boolean skipTracks() { return sp.getBoolean("skipTracks", false); }
    public void skipTracks(boolean v) { sp.edit().putBoolean("skipTracks", v).apply(); }

    public boolean playOnConnect() { return sp.getBoolean("playOnConnect", false); }
    public void playOnConnect(boolean v) { sp.edit().putBoolean("playOnConnect", v).apply(); }

    /** Bluetooth turns off while wired headphones are plugged in, and back on when they come out. */
    public boolean btOffWired() { return sp.getBoolean("btOffWired", true); }
    public void btOffWired(boolean v) { sp.edit().putBoolean("btOffWired", v).apply(); }

    /** Bluetooth turns off after this long on with nothing connected. */
    public static final String[] BT_IDLE_LABELS = { "Off", "5 min", "10 min", "30 min" };
    public static final int[] BT_IDLE_MIN = { 0, 5, 10, 30 };
    public int btIdle() { return Math.max(0, Math.min(BT_IDLE_MIN.length - 1, sp.getInt("btIdle", 2))); }
    public void btIdle(int v) { sp.edit().putInt("btIdle", v).apply(); }

    /** The Y1 turns off after this long paused, unplugged and untouched. */
    public static final String[] AUTO_OFF_LABELS = { "Off", "15 min", "30 min", "1 hour" };
    public static final int[] AUTO_OFF_MIN = { 0, 15, 30, 60 };
    public int autoOff() { return Math.max(0, Math.min(AUTO_OFF_MIN.length - 1, sp.getInt("autoOff", 2))); }
    public void autoOff(int v) { sp.edit().putInt("autoOff", v).apply(); }

    /** The screen dims to 10% after this long without a button or the wheel. */
    public static final String[] DIM_LABELS = { "Off", "10 sec", "30 sec", "1 min" };
    public static final int[] DIM_MS = { 0, 10_000, 30_000, 60_000 };
    public int dimAfter() { return Math.max(0, Math.min(DIM_MS.length - 1, sp.getInt("dimAfter", 1))); }
    public void dimAfter(int v) { sp.edit().putInt("dimAfter", v).apply(); }

    /** For the top bar, which asks in every frame: without reading the whole equalizer. */
    public boolean eqOn() { return sp.getBoolean("eqOn", false); }

    /** The quick menu's item ids in order, comma-separated; null until changed (QuickMenu.DEFAULT). */
    public String quickMenu() { return sp.getString("quickMenu", null); }
    public void quickMenu(String ids) { sp.edit().putString("quickMenu", ids).apply(); }

    public boolean stayOn() { return sp.getBoolean("stayOn", false); }
    public void stayOn(boolean v) { sp.edit().putBoolean("stayOn", v).apply(); }

    public boolean batteryPercent() { return sp.getBoolean("batteryPercent", true); }
    private String hiddenText = "";
    private java.util.Set<String> hidden = java.util.Collections.emptySet();

    /** My Tags not shown on tracks, by name, so they stay hidden in a new export. The same set until it changes. */
    public java.util.Set<String> hiddenTags() {
        String s = sp.getString("hiddenTags", "");
        if (!s.equals(hiddenText)) {
            java.util.Set<String> names = new java.util.HashSet<String>(java.util.Arrays.asList(s.split("\n")));
            names.remove("");
            hidden = java.util.Collections.unmodifiableSet(names);
            hiddenText = s;
        }
        return hidden;
    }
    public void hiddenTags(java.util.Set<String> names) { sp.edit().putString("hiddenTags", android.text.TextUtils.join("\n", names)).apply(); }

    public void batteryPercent(boolean v) { sp.edit().putBoolean("batteryPercent", v).apply(); }

    /** Smaller track rows in every track list. */
    public boolean compactLists() { return sp.getBoolean("compactLists", false); }
    public void compactLists(boolean v) { sp.edit().putBoolean("compactLists", v).apply(); }

    public int keyNotation() { return sp.getInt("keyNotation", KEY_CAMELOT); }
    public void keyNotation(int v) { sp.edit().putInt("keyNotation", v).apply(); }
    public int waveform() { return sp.getInt("waveform", WAVE_COLOUR); }
    public void waveform(int v) { sp.edit().putInt("waveform", v).apply(); }
    public int timeMode() { return sp.getInt("timeMode", TIME_ELAPSED); }
    public void timeMode(int v) { sp.edit().putInt("timeMode", v).apply(); }
    /** Where the playhead sits on the detail waveform, as a fraction of its width (CDJ: centre or left). */
    public static final float[] PLAYHEAD = { 0.5f, 0.25f };
    public static final String[] PLAYHEAD_LABELS = { "Centred", "Left" };
    public int playhead() { return Math.max(0, Math.min(PLAYHEAD.length - 1, sp.getInt("playhead", 0))); }
    public void playhead(int v) { sp.edit().putInt("playhead", v).apply(); }

    /** Where a track starts when it loads. */
    public static final int START_BEGINNING = 0, START_MEMORY = 1;
    public static final String[] START_LABELS = { "Beginning", "First memory cue" };
    public int startAt() { return Math.max(0, Math.min(START_LABELS.length - 1, sp.getInt("startAt", START_BEGINNING))); }
    public void startAt(int v) { sp.edit().putInt("startAt", v).apply(); }

    /** What happens when a track ends: PlayerService.REPEAT_*. */
    public static final String[] REPEAT_LABELS = { "Off", "Whole list", "This track" };
    public int repeat() { return Math.max(0, Math.min(REPEAT_LABELS.length - 1, sp.getInt("repeat", PlayerService.REPEAT_OFF))); }
    public void repeat(int v) { sp.edit().putInt("repeat", v).apply(); }

    /**
     * Whether a track that plays for PLAY_COUNT_MS counts as played. The count goes back to rekordbox with the other edits.
     */
    public boolean countPlays() { return sp.getBoolean("countPlays", false); }
    public void countPlays(boolean v) { sp.edit().putBoolean("countPlays", v).apply(); }

    /** Tracks that reached the play-count mark, kept until Deck adds them to the edits (PlayerService writes, Deck reads). */
    public String pendingPlays() { return sp.getString("pendingPlays", ""); }
    public synchronized void addPendingPlay(String path) { sp.edit().putString("pendingPlays", pendingPlays() + path + "\n").apply(); }
    public synchronized String takePendingPlays() {
        String s = pendingPlays();
        if (!s.isEmpty()) sp.edit().remove("pendingPlays").apply();
        return s;
    }

    /** Quantize and loop size: indexes into Beats.QUANTIZE and LOOPS. */
    public int quantize() { return Math.max(0, Math.min(Beats.QUANTIZE.length - 1, sp.getInt("quantize", Beats.QUANTIZE_DEFAULT))); }
    public void quantize(int v) { sp.edit().putInt("quantize", v).apply(); }
    /** The step Quantize goes back to when Q turns it on again. */
    public double quantizeBeats() { return Beats.QUANTIZE[quantize()]; }
    public int loopSize() { return Math.max(0, Math.min(Beats.LOOPS.length - 1, sp.getInt("loopSize", Beats.LOOP_DEFAULT))); }
    public void loopSize(int v) { sp.edit().putInt("loopSize", v).apply(); }

    /**
     * Tracks played on this player, newest last: one "time-in-ms TAB path" line each, at most
     * HISTORY_MAX (PlayerService writes when a track reaches the play mark; History reads).
     */
    private static final int HISTORY_MAX = 1000;
    public String history() { return sp.getString("history", ""); }
    public synchronized void addHistory(long when, String path) {
        String s = history() + when + "\t" + path + "\n";
        int lines = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            if (s.charAt(i) == '\n' && ++lines > HISTORY_MAX) { s = s.substring(i + 1); break; }
        }
        sp.edit().putString("history", s).apply();
    }

    /** "Save automatically": write each change into the export soon after it is made. */
    public boolean autoSend() { return sp.getBoolean("autoSend", false); }
    public void autoSend(boolean v) { sp.edit().putBoolean("autoSend", v).apply(); }

    /** SQLCipher keys for the export's database, kept because deriving them takes a while on the player. */
    public String exportKeys() { return sp.getString("exportKeys", null); }
    public void exportKeys(String v) { sp.edit().putString("exportKeys", v).apply(); }

    /** Beat Lanes timing shift in ms, set on its start screen. */
    public int lanesOffset() { return Math.max(-200, Math.min(200, sp.getInt("lanesOffset", 0))); }
    public void lanesOffset(int v) { sp.edit().putInt("lanesOffset", v).apply(); }

    // "zoom2": the steps now start at 1 beat, so the index saved under "zoom" would land on the wrong step
    public int zoom() { return Math.max(0, Math.min(ZOOM_BARS.length - 1, sp.getInt("zoom2", ZOOM_DEFAULT))); }
    public void zoom(int v) { sp.edit().putInt("zoom2", v).apply(); }

    /** Screen brightness for the app's window, 10% to 100%. */
    public static final float[] BRIGHT_LEVELS = { 0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1f };
    public static final String[] BRIGHT_LABELS = { "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%" };
    public int brightness() { return Math.max(0, Math.min(BRIGHT_LEVELS.length - 1, sp.getInt("brightness", 6))); }
    public void brightness(int v) { sp.edit().putInt("brightness", v).apply(); }

    /** The equalizer as last set (Eq.load reads it fresh, so the player service sees changes made on screen). */
    public Eq eq() { return Eq.load(sp); }
    public void eq(Eq e) { e.save(sp); }

    /** The sort order last used for playlists or for the whole collection. */
    public SortKey sort(String scope) {
        try {
            return SortKey.valueOf(sp.getString("sort." + scope, SortKey.DEFAULT.name()));
        } catch (IllegalArgumentException e) {
            return SortKey.DEFAULT;
        }
    }
    public void sort(String scope, SortKey k) { sp.edit().putString("sort." + scope, k.name()).apply(); }

    public static final int CLICK_OFF = 0, CLICK_SOUND = 1, CLICK_LIGHT = 2, CLICK_STRONG = 3;
    public static final String[] CLICK_LABELS = { "Off", "Sound", "Light vibration", "Strong vibration" };

    /** Feedback on each wheel step. */
    public int wheelClick() { return sp.getInt("wheelClick", CLICK_LIGHT); }
    public void wheelClick(int v) { sp.edit().putInt("wheelClick", v).apply(); }

    /** Which click sound (index into ClickSound.NAMES) and how loud, for the Sound setting. */
    public static final String[] CLICK_SOUNDS = ClickSound.NAMES;
    public static final String[] VOLUME_LABELS = { "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%" };
    public int clickSound() { return Math.max(0, Math.min(ClickSound.NAMES.length - 1, sp.getInt("clickSound", 0))); }
    public void clickSound(int v) { sp.edit().putInt("clickSound", v).apply(); }
    public int clickVolume() { return Math.max(0, Math.min(VOLUME_LABELS.length - 1, sp.getInt("clickVolume", 5))); }
    public void clickVolume(int v) { sp.edit().putInt("clickVolume", v).apply(); }
    public float clickLevel() { return (clickVolume() + 1) / 10f; }

    /** The button a key code means, or null. */
    public Button button(int keyCode) {
        for (Map.Entry<Button, int[]> e : keys.entrySet()) for (int k : e.getValue()) if (k == keyCode) return e.getKey();
        return null;
    }

    /** Saves the codes learned in button setup. A button left out keeps its defaults. */
    public void learned(Map<Button, Integer> codes) {
        SharedPreferences.Editor ed = sp.edit();
        for (Button b : Button.values()) {
            Integer code = codes.get(b);
            int[] value = code == null ? b.defaults : new int[] { code };
            keys.put(b, value);
            ed.putString("key." + b.name(), join(value));
        }
        ed.apply();
    }

    private static int[] parse(String s, int[] fallback) {
        if (s == null || s.isEmpty()) return fallback;
        try {
            String[] parts = s.split(",");
            int[] out = new int[parts.length];
            for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i].trim());
            return out;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String join(int[] codes) {
        StringBuilder s = new StringBuilder();
        for (int c : codes) s.append(s.length() == 0 ? "" : ",").append(c);
        return s.toString();
    }
}
