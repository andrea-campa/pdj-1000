package app.ydj1000.screens;

import android.graphics.Canvas;
import android.text.StaticLayout;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * Typing on a click wheel: turn to pick a character, Centre types it, Prev deletes, Next adds a
 * space, Play/Pause is Done. Held Prev clears everything; held Next jumps to the next group of
 * characters (letters, capitals, digits, symbols, then Done). "Done" saves; Menu leaves without
 * saving.
 *
 * A search ({@link #search}) hands the text on instead, and the saver puts its result screen in
 * this one's place. Search ignores case, so its wheel has capitals only; and like a car satnav it
 * skips characters that would leave no track or album matching, and counts the matching tracks as
 * you type.
 */
public final class TextEntryScreen extends Screen {
    public interface Saver { void save(String text); }

    private static final String SYMBOLS = ".,-!?'&()/:#";
    private static final String[] CHARS = chars(false), SEARCH_CHARS = chars(true);

    /** Done, ⌫ and Space, then (outside search) a–z, then A–Z, 0–9 and the symbols. */
    private static String[] chars(boolean search) {
        String set = (search ? "" : "abcdefghijklmnopqrstuvwxyz") + "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789" + SYMBOLS;
        String[] out = new String[set.length() + 3];
        out[0] = "Done";
        out[1] = "⌫";
        out[2] = "Space";
        for (int i = 0; i < set.length(); i++) out[i + 3] = String.valueOf(set.charAt(i));
        return out;
    }

    /** The group of set[i], for held Next: 0 Done/⌫/Space, 1 a–z, 2 A–Z, 3 digits, 4 symbols. */
    private int group(int i) {
        if (i < 3) return 0;
        char c = set[i].charAt(0);
        return c >= 'a' && c <= 'z' ? 1 : c >= 'A' && c <= 'Z' ? 2 : c >= '0' && c <= '9' ? 3 : 4;
    }

    private final String title, initial;
    private final int max;
    private final Saver saver;
    private final boolean search;
    private final StringBuilder text;
    private final String[] set;
    /** Search: index into set of each ASCII character, or -1. */
    private final int[] index = new int[128];
    /** Search: the upper-cased fields of each track (title, artist, file name), then each album name. */
    private String[][] fields;
    private int trackFields;
    /** Search: which characters still lead to a match; null when every one does (or none would). */
    private boolean[] alive;
    /** Search: tracks matching the text so far; -1 while it is empty. */
    private int matches = -1;
    private int at = 3;

    public TextEntryScreen(Deck deck, String title, String initial, int max, Saver saver) {
        this(deck, title, initial, max, saver, false);
    }

    /** Text for a search: Done passes it to {@code then}, which replaces this screen (deck.replaceTop). */
    public static TextEntryScreen search(Deck deck, String initial, Saver then) {
        return new TextEntryScreen(deck, "Search", initial, 40, then, true);
    }

    private TextEntryScreen(Deck deck, String title, String initial, int max, Saver saver, boolean search) {
        super(deck);
        this.search = search;
        this.title = title;
        this.initial = initial == null ? "" : initial;
        this.max = max;
        this.saver = saver;
        this.text = new StringBuilder(this.initial);
        this.set = search ? SEARCH_CHARS : CHARS;
        if (search) {
            java.util.Arrays.fill(index, -1);
            for (int i = 3; i < set.length; i++) index[set[i].charAt(0)] = i;
            List<String[]> f = new ArrayList<>();
            for (Track t : deck.library().tracks) {
                f.add(new String[] { SearchScreen.shape(t.title == null ? "" : t.title), SearchScreen.shape(t.artist == null ? "" : t.artist), SearchScreen.shape(SearchScreen.fileName(t)) });
            }
            trackFields = f.size();
            for (String album : BrowseScreen.names(deck, BrowseScreen.ALBUM).keySet()) f.add(new String[] { SearchScreen.shape(album) });
            fields = f.toArray(new String[0][]);
            refresh();
        }
    }

    @Override public String title() { return title; }

    private boolean alive(int i) { return alive == null || alive[i]; }

    private int wrap(int i) { return ((i % set.length) + set.length) % set.length; }

    /** The next character that still leads somewhere, one step in direction d. */
    private int step(int i, int d) {
        for (int n = 0; n < set.length; n++) { i = wrap(i + d); if (alive(i)) return i; }
        return i;
    }

    /**
     * Search: works out which next characters leave some track or album matching (as SearchScreen
     * matches) and how many tracks match now. One pass over the library per edit, not per turn.
     *
     */
    private void refresh() {
        if (!search) return;
        String s = text.toString();
        String[] w = SearchScreen.words(s);
        boolean open = s.isEmpty() || s.charAt(s.length() - 1) == ' ';
        String last = open || w.length == 0 ? "" : w[w.length - 1];
        int whole = open ? w.length : w.length - 1; // words already finished: each must be found
        boolean[] a = new boolean[set.length];
        boolean any = false;
        int m = 0;
        for (int k = 0; k < fields.length; k++) {
            String[] f = fields[k];
            if (!has(f, w, whole) || !(last.isEmpty() || found(f, last))) continue;
            any = true; // something still matches, even if nothing can follow
            if (k < trackFields && w.length > 0) m++;
            for (String field : f) {
                for (int from = field.indexOf(last); from >= 0 && from + last.length() < field.length(); from = field.indexOf(last, from + 1)) {
                    char c = field.charAt(from + last.length());
                    int ci = c < 128 ? index[c] : -1;
                    if (ci >= 0) a[ci] = true;
                }
            }
        }
        matches = w.length == 0 ? -1 : m;
        if (any) { a[0] = a[1] = a[2] = true; alive = a; } else alive = null; // nothing would match: skip nothing, so you are never stuck
        if (!alive(at)) at = step(at, 1);
    }

    private static boolean has(String[] f, String[] w, int n) {
        for (int i = 0; i < n; i++) if (!found(f, w[i])) return false;
        return true;
    }

    private static boolean found(String[] f, String word) {
        for (String field : f) if (field.contains(word)) return true;
        return false;
    }

    @Override public boolean wheel(int dir) {
        int d = dir > 0 ? 1 : -1, n = Math.abs(dir) * deck.accel();
        for (int i = 0; i < n; i++) at = step(at, d); // the alphabet goes round, so there is no end
        deck.redraw();
        return true;
    }

    @Override public void centre() { type(set[at]); }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.PREV) {
            if (longPress) { text.setLength(0); at = 3; refresh(); deck.redraw(); } // held: clear it all, back to the first letter
            else type("⌫");
            return true;
        }
        if (b == Button.NEXT) {
            if (longPress) { // held: the start of the next group of characters
                int g = group(at), i = at;
                for (int n = 0; n < set.length; n++) { i = wrap(i + 1); if (group(i) != g && alive(i)) break; }
                at = i;
                deck.redraw();
            } else type("Space");
            return true;
        }
        if (b == Button.PLAY) { type("Done"); return true; }
        if (b == Button.MENU && !longPress) {
            deck.back(); // Menu leaves without saving; no popup says so
            return true;
        }
        return false;
    }

    private void type(String ch) {
        switch (ch) {
            case "Done":
                if (search) {
                    if (text.toString().trim().isEmpty()) { deck.toast("Type something to search for"); return; }
                    saver.save(text.toString().trim());
                    return;
                }
                saver.save(text.toString().trim());
                deck.back();
                return;
            case "⌫":
                if (text.length() > 0) text.setLength(text.length() - 1);
                break;
            default:
                if (text.length() >= max) { deck.toast(max + " characters at most"); return; }
                text.append(ch.equals("Space") ? " " : ch);
        }
        refresh();
        deck.redraw();
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        float hint = ui.px(40), strip = ui.px(84), boxH = h - hint - strip;
        ui.rect(c, 0, top, w, top + boxH, Ui.HEAD);
        boolean empty = text.length() == 0;
        StaticLayout layout = ui.wrap(empty ? "Turn the wheel to pick a letter" : text + "|", 28, empty ? Ui.FAINT : Ui.FG, false, w - ui.px(32));
        c.save();
        c.clipRect(0, top, w, top + boxH);
        ui.draw(c, layout, ui.px(16), top + ui.px(14) - Math.max(0, layout.getHeight() - (boxH - ui.px(28))));
        c.restore();

        float sy = top + boxH;
        ui.rect(c, 0, sy, w, sy + 1, Ui.RULE);
        float cx = w / 2, cy = sy + strip / 2, cell = ui.px(52);
        // Show each letter once: with a narrow search a carousel of seven cells used to repeat Done and Space.
        int aliveTotal = 0;
        for (int i = 0; i < set.length; i++) if (alive(i)) aliveTotal++;
        int[] left = new int[3], right = new int[3];
        int ln = 0, rn = 0, cur = at;
        while (ln + rn + 1 < aliveTotal && ln < 3) {
            cur = step(cur, -1);
            if (cur == at || holds(left, ln, cur) || holds(right, rn, cur)) break;
            left[ln++] = cur;
        }
        cur = at;
        while (ln + rn + 1 < aliveTotal && rn < 3) {
            cur = step(cur, 1);
            if (cur == at || holds(left, ln, cur) || holds(right, rn, cur)) break;
            right[rn++] = cur;
        }
        for (int j = ln - 1; j >= 0; j--) cell(c, ui, left[j], cx, cy, cell, -(j + 1), false);
        for (int j = rn - 1; j >= 0; j--) cell(c, ui, right[j], cx, cy, cell, j + 1, false);
        cell(c, ui, at, cx, cy, cell, 0, true);
        float hy = sy + strip;
        ui.rect(c, 0, hy, w, hy + 1, Ui.RULE);
        float base = ui.baseline(hy, hint, 18);
        String count = matches >= 0 ? (matches == 0 ? "No tracks" : matches + (matches == 1 ? " track" : " tracks")) : text.length() + "/" + max;
        float cw = ui.text(c, count, w - ui.px(14), base, 18, matches >= 0 ? Ui.DIM : Ui.FAINT, false, 0, 1);
        String keys = search ? "Centre types · ◀ delete · ▶ space · Play searches" : "Centre types · ◀ delete · ▶ space · Play saves";
        ui.text(c, keys, ui.px(14), base, ui.fit(keys, 18, 16, false, w - cw - ui.px(40)), Ui.FAINT, false, w - cw - ui.px(40), -1);
    }

    private static boolean holds(int[] a, int n, int v) {
        for (int i = 0; i < n; i++) if (a[i] == v) return true;
        return false;
    }

    /** One cell of the character strip. The delete cell is drawn, not typed: the font has no backspace glyph. */
    private void cell(Canvas c, Ui ui, int i, float cx, float cy, float cell, int d, boolean on) {
        String ch = set[i];
        boolean word = ch.length() > 1;
        float x = cx + d * cell + (d == 0 ? 0 : Math.signum(d) * ui.px(6));
        if (on) ui.round(c, x - ui.px(word ? 36 : 29), cy - ui.px(32), x + ui.px(word ? 36 : 29), cy + ui.px(32), ui.px(2), Ui.SEL_STRONG);
        if (ch.equals("⌫")) {
            float size = on ? 34 : 28;
            ui.icon(c, "back", x - ui.px(size) / 2, cy - ui.px(size) / 2, size, on ? Ui.FG : Ui.DIM);
        } else {
            float size = word ? (on ? 23 : 18) : (on ? 40 : 31);
            ui.text(c, ch, x, ui.baseline(cy - ui.px(32), ui.px(64), size), size, on ? Ui.FG : Ui.DIM, true, word ? cell * (on ? 1.4f : 0.95f) : 0, 0);
        }
    }
}
