package app.y1deck;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.EnumMap;
import java.util.Map;

import app.y1deck.export.SortKey;

/** Settings kept between launches. */
public final class Prefs {
    public static final int KEY_CAMELOT = 0, KEY_CLASSIC = 1;
    public static final int WAVE_COLOUR = 0, WAVE_BLUE = 1, WAVE_3BAND = 2;
    public static final String[] WAVE_LABELS = { "RGB", "Blue", "3-Band" };
    public static final int TIME_REMAINING = 0, TIME_ELAPSED = 1;
    public static final int[] ZOOM_BARS = { 2, 4, 8, 16, 32 };

    private final SharedPreferences sp;
    private final Map<Button, int[]> keys = new EnumMap<Button, int[]>(Button.class);

    Prefs(Context context) {
        sp = context.getSharedPreferences("deck", Context.MODE_PRIVATE);
        for (Button b : Button.values()) keys.put(b, parse(sp.getString("key." + b.name(), null), b.defaults));
    }

    public int keyNotation() { return sp.getInt("keyNotation", KEY_CAMELOT); }
    public void keyNotation(int v) { sp.edit().putInt("keyNotation", v).apply(); }
    public int waveform() { return sp.getInt("waveform", WAVE_COLOUR); }
    public void waveform(int v) { sp.edit().putInt("waveform", v).apply(); }
    public int timeMode() { return sp.getInt("timeMode", TIME_ELAPSED); }
    public void timeMode(int v) { sp.edit().putInt("timeMode", v).apply(); }
    /** Where the playhead sits on the detail waveform, as a fraction of its width (CDJ: centre or left). */
    public static final float[] PLAYHEAD = { 0.5f, 0.25f };
    public static final String[] PLAYHEAD_LABELS = { "Centre", "Left" };
    public int playhead() { return Math.max(0, Math.min(PLAYHEAD.length - 1, sp.getInt("playhead", 0))); }
    public void playhead(int v) { sp.edit().putInt("playhead", v).apply(); }

    /** Where a track starts when it loads (design/index.html: startPos). */
    public static final int START_BEGINNING = 0, START_MEMORY = 1;
    public static final String[] START_LABELS = { "Beginning", "First memory cue" };
    public int startAt() { return Math.max(0, Math.min(START_LABELS.length - 1, sp.getInt("startAt", START_BEGINNING))); }
    public void startAt(int v) { sp.edit().putInt("startAt", v).apply(); }

    /** Beat Lanes timing shift in ms, set on its start screen. */
    public int lanesOffset() { return Math.max(-200, Math.min(200, sp.getInt("lanesOffset", 0))); }
    public void lanesOffset(int v) { sp.edit().putInt("lanesOffset", v).apply(); }

    public int zoom() { return Math.max(0, Math.min(ZOOM_BARS.length - 1, sp.getInt("zoom", 1))); }
    public void zoom(int v) { sp.edit().putInt("zoom", v).apply(); }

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
