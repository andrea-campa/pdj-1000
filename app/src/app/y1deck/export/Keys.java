package app.y1deck.export;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Musical keys as rekordbox writes them ("Am", "F#m", or "8A" when the export
 * uses alphanumeric notation), converted to a Camelot code: number * 2 + (major ? 1 : 0),
 * with 0 for an unknown key.
 */
public final class Keys {
    private Keys() {}

    private static final String[][] MINOR = { { "Abm", "G#m" }, { "Ebm", "D#m" }, { "Bbm", "A#m" }, { "Fm" }, { "Cm" }, { "Gm" },
            { "Dm" }, { "Am" }, { "Em" }, { "Bm" }, { "F#m", "Gbm" }, { "Dbm", "C#m" } };
    private static final String[][] MAJOR = { { "B", "Cb" }, { "F#", "Gb" }, { "Db", "C#" }, { "Ab", "G#" }, { "Eb", "D#" }, { "Bb", "A#" },
            { "F" }, { "C" }, { "G" }, { "D" }, { "A" }, { "E" } };
    private static final Map<String, Integer> CODES = new HashMap<String, Integer>();

    static {
        for (int n = 1; n <= 12; n++) {
            for (String k : MINOR[n - 1]) CODES.put(k.toLowerCase(Locale.ROOT), n * 2);
            for (String k : MAJOR[n - 1]) CODES.put(k.toLowerCase(Locale.ROOT), n * 2 + 1);
            CODES.put(n + "a", n * 2);
            CODES.put(n + "b", n * 2 + 1);
        }
    }

    public static int code(String key) {
        if (key == null) return 0;
        Integer c = CODES.get(key.trim().replace("♯", "#").replace("♭", "b").toLowerCase(Locale.ROOT));
        return c == null ? 0 : c;
    }

    public static String camelot(int code) {
        return code == 0 ? "" : (code / 2) + ((code & 1) == 1 ? "B" : "A");
    }

    public static String classic(int code) {
        return code == 0 ? "" : ((code & 1) == 1 ? MAJOR : MINOR)[code / 2 - 1][0];
    }

    /** The key moved by whole semitones: 7 steps round the Camelot wheel each. Mock: shiftKey(). */
    public static int shift(int code, int semitones) {
        if (code == 0) return 0;
        int n = ((code / 2 - 1 + 7 * semitones) % 12 + 12) % 12 + 1;
        return n * 2 + (code & 1);
    }

    /** Same key, the relative major/minor, or one step round the Camelot wheel. */
    public static boolean compatible(int a, int b) {
        if (a == 0 || b == 0) return false;
        int na = a / 2, nb = b / 2;
        if (na == nb) return true;
        int d = (na - nb + 12) % 12;
        return (a & 1) == (b & 1) && (d == 1 || d == 11);
    }
}
