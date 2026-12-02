package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Library;
import app.y1deck.export.Playlist;
import app.y1deck.export.SortKey;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * A list of tracks with a Sort row on top. The orders offered are the ones switched
 * on in the export's device settings, in rekordbox's order; the last one used is
 * remembered for playlists and for the whole collection separately.
 */
public final class TrackListScreen extends ListScreen {
    private final String title, scope, defaultLabel, emptyText;
    private final List<Track> source;
    private List<Track> sorted;
    private SortKey sortedBy;

    private TrackListScreen(Deck deck, String title, List<Track> source, String scope, String defaultLabel, String emptyText) {
        super(deck);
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

    public static TrackListScreen filtered(Deck deck, List<Track> tracks) {
        return new TrackListScreen(deck, "Filtered", tracks, "all", "Default", "No tracks match the filter.");
    }

    @Override public String title() { return title; }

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
        if (key != sortedBy) {
            sorted = Library.sorted(source, key);
            sortedBy = key;
        }
        List<SortKey> keys = deck.library().sortKeys;
        String[] labels = new String[keys.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = keys.get(i) == SortKey.DEFAULT ? defaultLabel : keys.get(i).label;
        rows.add(new Row.Value("Sort", () -> labels, () -> keys.indexOf(current()), i -> deck.prefs.sort(scope, keys.get(i)), null));

        int seconds = 0;
        for (Track t : sorted) seconds += t.durationSec;
        rows.add(new Row.Header(sorted.size() + " tracks · " + Math.round(seconds / 60f) + " min", "BPM · Key"));
        Track loaded = deck.track();
        boolean playing = deck.playing();
        List<Track> queue = sorted;
        for (Track t : sorted) {
            rows.add(new Row.TrackItem(t, deck.keyLabel(t.key), deck.keyMixes(t.key), t == loaded, playing, deck.artSource,
                    () -> deck.playFrom(queue, t, title)));
        }
        return rows;
    }
}
