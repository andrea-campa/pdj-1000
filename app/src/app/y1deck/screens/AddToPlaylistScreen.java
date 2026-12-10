package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Library;
import app.y1deck.export.Playlist;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * Deck menu, Add to playlist: every playlist in the tree's order, opening on the one a track was
 * last added to, so adding to the same playlist again is Centre twice. New playlist makes one first
 * in the top level, as rekordbox does, and adds the track to it. Saved to the export with the other edits.
 */
public final class AddToPlaylistScreen extends ListScreen {
    private final Track track;
    private boolean placed;

    public AddToPlaylistScreen(Deck deck, Track track) {
        super(deck);
        this.track = track;
    }

    @Override public String title() { return "Add to playlist"; }

    private final List<Playlist> lists = new ArrayList<>();

    @Override public void onShow() {
        super.onShow();
        if (placed) return;
        placed = true;
        int i = lists.indexOf(deck.edits.lastPlaylist(deck.library()));
        if (i >= 0) select(i + 1); // after New playlist
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        lists.clear();
        Library lib = deck.library();
        rows.add(new Row.Action("New playlist", null, Row.Action.NORMAL, this::newPlaylist));
        if (lib != null) walk(lib.playlists, null, rows);
        return rows;
    }

    /** Lists in tree order; a list inside a folder shows the folder under its name. */
    private void walk(List<Playlist> level, String folder, List<Row> rows) {
        for (Playlist p : level) {
            if (p.folder) { walk(p.children, folder == null ? p.name : folder + " / " + p.name, rows); continue; }
            lists.add(p);
            boolean in = p.tracks.contains(track);
            rows.add(new Row.Nav(null, p.name, folder, in ? "Added" : String.valueOf(p.tracks.size()), () -> add(p)));
        }
    }

    private void add(Playlist p) {
        if (!deck.edits.addToPlaylist(p, track)) { deck.toast("Already in " + p.name); return; }
        deck.toast("Added to " + p.name);
        deck.back();
    }

    private void newPlaylist() {
        deck.push(new TextEntryScreen(deck, "New playlist", "", 40, name -> {
            String n = name.trim();
            if (n.isEmpty()) return;
            for (Playlist p : lists) if (p.name.equalsIgnoreCase(n)) { deck.toast("There is already a playlist called " + p.name); return; }
            Playlist p = deck.edits.newPlaylist(deck.library(), n);
            if (p == null) return;
            deck.edits.addToPlaylist(p, track);
            deck.toast("Added to " + n);
            deck.back(); // closes the text entry; it then closes itself again, which leaves this list too
        }));
    }
}
