package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Library;
import app.ydj1000.export.Playlist;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Deck menu, Playlists: every playlist in the tree's order, opening on the one a track was last
 * added to, so adding to the same playlist again is Centre twice. A playlist that has the track
 * says so, and Centre on it takes the track out again while the add is still only on the player.
 * New playlist makes one first in the top level, as rekordbox does, and adds the track to it.
 * Saved to the export with the other edits.
 */
public final class AddToPlaylistScreen extends ListScreen {
    private final Track track;
    private boolean placed;

    public AddToPlaylistScreen(Deck deck, Track track) {
        super(deck);
        this.track = track;
    }

    @Override public String title() { return "Playlists"; }

    private final List<Playlist> lists = new ArrayList<>();

    @Override public void onShow() {
        if (deck.track() != track) { deck.back(); return; }
        super.onShow();
        if (placed) return;
        placed = true;
        int i = lists.indexOf(deck.edits.lastPlaylist(deck.library()));
        if (i >= 0) select(i + 1); // after New playlist
    }

    @Override public void trackChanged() { if (deck.track() != track) deck.back(); else refresh(); }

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
            final boolean in = p.tracks.contains(track);
            final boolean removable = deck.edits.canRemoveFromPlaylist(p, track);
            rows.add(new Row.Nav(null, p.name, in && removable ? "Centre takes it out" : folder, in ? "Added" : String.valueOf(p.tracks.size()),
                    () -> {
                        if (removable) remove(p);
                        else if (!in) add(p);
                        else deck.toast(p.name + " has it in the export: remove it in rekordbox");
                    }));
        }
    }

    private void add(Playlist p) {
        if (!deck.edits.addToPlaylist(p, track)) { deck.toast("Already in " + p.name); return; }
        deck.toast("Added to " + p.name);
        deck.back();
    }

    /** Only an add made here can be taken back; a playlist the export has is rekordbox's. */
    private void remove(Playlist p) {
        if (!deck.edits.removeFromPlaylist(p, track)) { deck.toast(p.name + " has it in the export: remove it in rekordbox"); return; }
        deck.toast("Removed from " + p.name);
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
