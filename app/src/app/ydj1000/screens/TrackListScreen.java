package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Keys;
import app.ydj1000.export.Library;
import app.ydj1000.export.Playlist;
import app.ydj1000.export.SortKey;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * A list of tracks with a Sort row on top. The orders offered are the ones switched
 * on in the export's device settings, in rekordbox's order; the last one used is
 * remembered for playlists and for the whole collection separately.
 */
public final class TrackListScreen extends ListScreen {
    private final String title, scope, defaultLabel, emptyText;
    /** Whether the list's own order (DEFAULT) is by title, so it can jump by letter. */
    private final boolean defaultByTitle;
    private final List<Track> source;
    private List<Track> sorted;
    private SortKey sortedBy;
    /** On the first show, select the first track, not the editable Sort row above it. */
    private boolean firstShow = true;
    private int firstTrackRow = -1;

    private TrackListScreen(Deck deck, String title, List<Track> source, String scope, String defaultLabel, String emptyText) {
        super(deck);
        this.defaultByTitle = scope.equals("all");
        this.title = title;
        this.source = source;
        this.scope = scope;
        this.defaultLabel = defaultLabel;
        this.emptyText = emptyText;
    }

    public static TrackListScreen playlist(Deck deck, Playlist p) {
        return new TrackListScreen(deck, p.name, p.tracks, "playlist", "Playlist order", "This playlist is empty. Add tracks in rekordbox and export again.");
    }

    public static TrackListScreen collection(Deck deck) {
        return new TrackListScreen(deck, "All Tracks", deck.library().tracksByTitle(), "all", "Default", "This export has no tracks.");
    }

    /** An artist's, album's, genre's or key's tracks (Browse, Search): title order first. */
    public static TrackListScreen browsed(Deck deck, String title, List<Track> tracks) {
        List<Track> byTitle = new ArrayList<>(tracks);
        java.util.Collections.sort(byTitle, SortKey.TITLE.comparator());
        return new TrackListScreen(deck, title, byTitle, "all", "Title", "No tracks.");
    }

    /** A history: the order the tracks were played in first (History). */
    public static TrackListScreen history(Deck deck, String title, List<Track> tracks) {
        return new TrackListScreen(deck, title, tracks, "history", "Play order", "Nothing was played.");
    }

    public static TrackListScreen filtered(Deck deck, List<Track> tracks) {
        return new TrackListScreen(deck, "Filtered", tracks, "all", "Default", "No tracks match the filter.");
    }

    /** Tracks whose key mixes with the loaded track and whose BPM is within 6% of it, closest BPM first. */
    public static TrackListScreen mixes(Deck deck) {
        return new TrackListScreen(deck, "Mixes Well", mixesWell(deck), "mix", "Closest BPM", "Nothing in this export mixes with the loaded track.");
    }

    // the last answer, so Home can show the count without going through the export each time
    private static Track mixesFor;
    private static Library mixesIn;
    private static List<Track> mixesList;

    public static List<Track> mixesWell(Deck deck) {
        final Track cur = deck.track();
        if (cur == mixesFor && deck.library() == mixesIn && mixesList != null) return mixesList;
        List<Track> out = new ArrayList<>();
        mixesFor = cur;
        mixesIn = deck.library();
        mixesList = out;
        if (cur == null || deck.library() == null || cur.bpm() <= 0) return out;
        int key = Keys.code(cur.key);
        for (Track t : deck.library().tracks) {
            if (t == cur || t.bpm() <= 0 || !Keys.compatible(key, Keys.code(t.key))) continue;
            if (Math.abs(t.bpm() - cur.bpm()) / cur.bpm() <= 0.06f) out.add(t);
        }
        java.util.Collections.sort(out, (a, b) -> {
            int d = Float.compare(Math.abs(a.bpm() - cur.bpm()), Math.abs(b.bpm() - cur.bpm()));
            return d != 0 ? d : a.title.compareToIgnoreCase(b.title);
        });
        return out;
    }

    @Override public String title() { return title; }

    @Override public void onShow() {
        super.onShow();
        if (firstShow) {
            firstShow = false;
            select(firstTrackRow);
        }
    }

    /**
     * Fast spins jump by: first letter (title, artist, album), whole BPM, or key, as the list is
     * sorted; other orders do not jump.
     */
    @Override protected String group(Row row) {
        if (!(row instanceof Row.TrackItem)) return null;
        Track t = ((Row.TrackItem) row).track();
        switch (sortedBy) {
            case DEFAULT: return defaultByTitle ? initial(t.title) : null;
            case TITLE: return initial(t.title);
            case ARTIST: return initial(t.artist);
            case ALBUM: return initial(t.album);
            case BPM: return String.valueOf((int) Math.floor(t.bpm()));
            case KEY: return deck.keyLabel(t.key);
            default: return null;
        }
    }

    /** "A".."Z" (accented letters as themselves), "#" for anything else. */
    static String initial(String s) {
        if (s == null || s.isEmpty()) return "#";
        char c = s.charAt(0);
        return Character.isLetter(c) ? String.valueOf(Character.toUpperCase(c)) : "#";
    }

    private SortKey current() {
        SortKey k = deck.prefs.sort(scope);
        return deck.library().sortKeys.contains(k) ? k : SortKey.DEFAULT;
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (source.isEmpty()) {
            rows.add(new Row.Message(emptyText));
            return rows;
        }
        SortKey key = current();
        // Rebuild every time: source can be a live playlist, and rating, colour or play count
        // can change while the screen is on the stack.
        sorted = Library.sorted(source, key);
        sortedBy = key;
        List<SortKey> keys = deck.library().sortKeys;
        String[] labels = new String[keys.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = keys.get(i) == SortKey.DEFAULT ? defaultLabel : keys.get(i).label;
        rows.add(new Row.Value("Sort", () -> labels, () -> keys.indexOf(current()), i -> deck.prefs.sort(scope, keys.get(i)), null));

        int seconds = 0;
        for (Track t : sorted) seconds += t.durationSec;
        rows.add(new Row.Header(sorted.size() + (sorted.size() == 1 ? " track · " : " tracks · ") + Math.round(seconds / 60f) + " min", "BPM · Key"));
        Track loaded = deck.track();
        boolean playing = deck.playing();
        boolean compact = deck.prefs.compactLists();
        List<Track> queue = sorted;
        firstTrackRow = rows.size();
        for (Track t : sorted) {
            rows.add(new Row.TrackItem(t, deck.keyLabel(t.key), deck.keyMixes(t.key), t == loaded, playing, compact, deck.artSource,
                    () -> deck.playFrom(queue, t, title)));
        }
        return rows;
    }
}
