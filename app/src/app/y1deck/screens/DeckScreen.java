package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * Centre on Now Playing opens this menu for the loaded track: Cues & Loops, Beat Grid and Track
 * Info, and Playback. Menu on one of those pages comes back here.
 */
public final class DeckScreen extends ListScreen {
    public DeckScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Deck"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        Track t = deck.track();
        if (t == null) {
            rows.add(new Row.Message("Nothing loaded. Pick a track from a playlist."));
            return rows;
        }
        if (deck.library() != null) {
            app.y1deck.export.Playlist last = deck.edits.lastPlaylist(deck.library());
            rows.add(new Row.Nav(null, "Add to playlist", last == null ? null : last.name, null, () -> deck.push(new AddToPlaylistScreen(deck, t))));
        }
        if (deck.library() != null) rows.add(new Row.Nav(null, "Mixes Well", "Key fits, BPM within 6%", String.valueOf(TrackListScreen.mixesWell(deck).size()), () -> deck.push(TrackListScreen.mixes(deck))));
        rows.add(new Row.Nav(null, "Cues & Loops", "Hot cues, memory cues and loops", String.valueOf(deck.cues().size()), () -> deck.push(new CuePage(deck))));
        boolean grid = deck.analysis().beatMs.length > 0;
        rows.add(grid
                ? new Row.Nav(null, "Beat Grid", "Move the grid on the waveform", gridLabel(deck.analysis().gridOffset), () -> deck.push(new GridPage(deck)))
                : new Row.Field("Beat Grid", "None in the analysis"));
        rows.add(new Row.Nav(null, "Track Info", "Rating, colour, comment and cues", null, () -> deck.push(new TrackInfoScreen(deck, t))));
        rows.add(new Row.Nav(null, "Playback", PlaybackScreen.summary(deck), null, () -> deck.push(new PlaybackScreen(deck))));
        return rows;
    }

    /** "+12 ms", "−8 ms" or "0 ms". */
    static String gridLabel(int ms) { return (ms > 0 ? "+" : ms < 0 ? "−" : "") + Math.abs(ms) + " ms"; }
}
