package app.y1deck.screens;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.y1deck.Deck;
import app.y1deck.export.Keys;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * Browse the collection by artist, album, genre or key, as a CDJ's browser does, and History.
 * With a category it lists that category's names, each opening its tracks; spinning fast
 * jumps by first letter. Mock: VIEWS.browse.
 */
public final class BrowseScreen extends ListScreen {
    public static final int MENU = -1, ARTIST = 0, ALBUM = 1, GENRE = 2, KEY = 3;
    private static final String[] NAMES = { "Artists", "Albums", "Genres", "Keys" };
    private final int kind;
    private final Map<Row, String> groups = new IdentityHashMap<>();

    public BrowseScreen(Deck deck, int kind) {
        super(deck);
        this.kind = kind;
    }

    @Override public String title() { return kind == MENU ? "Browse" : NAMES[kind]; }

    static String value(Deck deck, Track t, int kind) {
        switch (kind) {
            case ARTIST: return t.artist;
            case ALBUM: return t.album;
            case GENRE: return t.genre;
            default: return deck.keyLabel(t.key);
        }
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        groups.clear();
        if (kind == MENU) {
            for (int k = ARTIST; k <= KEY; k++) {
                final int kk = k;
                rows.add(new Row.Nav(null, NAMES[k], null, String.valueOf(names(deck, k).size()), () -> deck.push(new BrowseScreen(deck, kk))));
            }
            rows.add(new Row.Nav(null, "History", "Played on this player, and from rekordbox", null, () -> deck.push(new HistoryScreen(deck, null))));
            return rows;
        }
        Map<String, List<Track>> byName = names(deck, kind);
        if (byName.isEmpty()) rows.add(new Row.Message("No " + NAMES[kind].toLowerCase(java.util.Locale.ROOT) + " in this export."));
        for (Map.Entry<String, List<Track>> e : byName.entrySet()) {
            final String name = e.getKey();
            final List<Track> tracks = e.getValue();
            Row r = new Row.Nav(null, name, null, String.valueOf(tracks.size()), () -> deck.push(TrackListScreen.browsed(deck, name, tracks)));
            groups.put(r, kind == KEY ? name : TrackListScreen.initial(name));
            rows.add(r);
        }
        return rows;
    }

    @Override protected String group(Row row) { return groups.get(row); }

    /** Names in order (keys by Camelot number, the rest alphabetically), each with its tracks; empty names left out. */
    static Map<String, List<Track>> names(Deck deck, final int kind) {
        Map<String, List<Track>> out = new java.util.HashMap<>();
        for (Track t : deck.library().tracks) {
            String v = value(deck, t, kind);
            if (v == null || v.trim().isEmpty() || (kind == KEY && Keys.code(t.key) == 0)) continue;
            List<Track> list = out.get(v);
            if (list == null) out.put(v, list = new ArrayList<>());
            list.add(t);
        }
        List<String> keys = new ArrayList<>(out.keySet());
        if (kind == KEY) {
            final Map<String, Integer> code = new java.util.HashMap<>();
            for (Map.Entry<String, List<Track>> e : out.entrySet()) code.put(e.getKey(), Keys.code(e.getValue().get(0).key));
            Collections.sort(keys, (a, b) -> code.get(a) - code.get(b));
        } else {
            Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
        }
        Map<String, List<Track>> sorted = new LinkedHashMap<>();
        for (String k : keys) sorted.put(k, out.get(k));
        return sorted;
    }
}
