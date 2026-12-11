package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Playlist;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/** A level of the rekordbox playlist tree, in rekordbox's order. */
public final class PlaylistScreen extends ListScreen {
    private final Playlist folder;

    public PlaylistScreen(Deck deck, Playlist folder) {
        super(deck);
        this.folder = folder;
    }

    @Override public String title() { return folder == null ? "Playlists" : folder.name; }

    @Override protected List<Row> build() {
        List<Playlist> items = folder == null ? deck.library().playlists : folder.children;
        List<Row> rows = new ArrayList<>();
        for (Playlist p : items) {
            rows.add(p.folder
                    ? new Row.Nav("folder", p.name, null, String.valueOf(p.children.size()), () -> deck.push(new PlaylistScreen(deck, p)))
                    : new Row.Nav(null, p.name, null, String.valueOf(p.tracks.size()), () -> deck.push(TrackListScreen.playlist(deck, p))));
        }
        if (rows.isEmpty()) rows.add(new Row.Message(folder == null ? "This export has no playlists." : "This folder is empty."));
        return rows;
    }
}
