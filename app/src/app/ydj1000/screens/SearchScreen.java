package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.ydj1000.Deck;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Search results, matched as the XDJ-RX3 matches: the text is split at
 * spaces and every word must be found in the track's title, artist or file name without its
 * extension. Letters a–z match either case; nothing else is folded, so "é" finds only "é".
 * Artists and albums whose names hold every word come first, then the tracks.
 */
public final class SearchScreen extends ListScreen {
    private final String query;
    /** The section each result row belongs to, so a fast spin jumps between Tracks, Artists and Albums. */
    private final Map<Row, String> groups = new IdentityHashMap<>();

    public SearchScreen(Deck deck, String query) {
        super(deck);
        this.query = query;
    }

    @Override public String title() { return "“" + query + "”"; }

    /** Upper-cases a–z only, as the RX3's shape() does. */
    static String shape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }

    static String[] words(String query) {
        List<String> out = new ArrayList<>();
        for (String w : shape(query).split(" ")) if (!w.isEmpty()) out.add(w);
        return out.toArray(new String[0]);
    }

    private static boolean all(String[] words, String... fields) {
        for (String w : words) {
            boolean found = false;
            for (String f : fields) if (f != null && shape(f).contains(w)) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    static String fileName(Track t) {
        String p = t.filePath;
        String name = p.substring(p.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** The tracks that match, in title order. */
    static List<Track> tracks(Deck deck, String query) {
        String[] w = words(query);
        List<Track> out = new ArrayList<>();
        if (w.length == 0) return out;
        for (Track t : deck.library().tracks) if (all(w, t.title, t.artist, fileName(t))) out.add(t);
        java.util.Collections.sort(out, app.ydj1000.export.SortKey.TITLE.comparator());
        return out;
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        groups.clear();
        rows.add(new Row.Action("Search again", null, Row.Action.NORMAL,
                () -> deck.replaceTop(TextEntryScreen.search(deck, query, q -> deck.replaceTop(new SearchScreen(deck, q))))));
        String[] w = words(query);
        // the tracks first: a search is usually for a track, not for an artist
        List<Track> list = tracks(deck, query);
        rows.add(new Row.Header(list.size() + (list.size() == 1 ? " track" : " tracks"), "BPM · Key"));
        if (list.isEmpty()) rows.add(new Row.Message("No track has every word in its title, artist or file name."));
        Track loaded = deck.track();
        boolean compact = deck.prefs.compactLists();
        for (Track t : list) {
            Row r = new Row.TrackItem(t, deck.keyLabel(t.key), deck.keyMixes(t.key), t == loaded, deck.playing(), compact, deck.artSource,
                    () -> deck.playFrom(list, t, "search"));
            groups.put(r, "TRACKS");
            rows.add(r);
        }
        int[] kinds = { BrowseScreen.ARTIST, BrowseScreen.ALBUM };
        String[] labels = { "Artists", "Albums" };
        for (int k = 0; k < kinds.length; k++) {
            List<Row> found = new ArrayList<>();
            for (Map.Entry<String, List<Track>> e : BrowseScreen.names(deck, kinds[k]).entrySet()) {
                if (!all(w, e.getKey())) continue;
                final String name = e.getKey();
                final List<Track> tracks = e.getValue();
                Row r = new Row.Nav(null, name, null, String.valueOf(tracks.size()), () -> deck.push(TrackListScreen.browsed(deck, name, tracks)));
                groups.put(r, labels[k].toUpperCase(Locale.ROOT));
                found.add(r);
            }
            if (found.isEmpty()) continue;
            rows.add(new Row.Section(labels[k]));
            rows.addAll(found);
        }
        return rows;
    }

    /** Fast spins jump by section: TRACKS, then ARTISTS, then ALBUMS. */
    @Override protected String group(Row row) { return groups.get(row); }
}
