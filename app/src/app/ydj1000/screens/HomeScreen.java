package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Library;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

public final class HomeScreen extends ListScreen {
    public HomeScreen(Deck deck) { super(deck); }

    @Override public String title() { return "YDJ-1000"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        Library lib = deck.library();
        Track t = deck.track();
        // the player, then ways to find a track, then extras; Settings last
        rows.add(new Row.Nav("now", "Now Playing", t == null ? "Nothing loaded" : t.title + " · " + t.artist, null, () -> {
            if (deck.track() == null) deck.toast("Pick a track to play");
            else deck.push(new NowPlayingScreen(deck));
        }));
        if (lib == null) {
            rows.add(new Row.Message("No rekordbox export loaded yet."));
        } else {
            rows.add(new Row.Nav("list", "Playlists", null, null, () -> deck.push(new PlaylistScreen(deck, null))));
            rows.add(new Row.Nav("search", "Search", null, null, () -> deck.push(TextEntryScreen.search(deck, "", q -> deck.replaceTop(new SearchScreen(deck, q))))));
            rows.add(new Row.Nav("browse", "Browse", null, null, () -> deck.push(new BrowseScreen(deck, BrowseScreen.MENU))));
            rows.add(new Row.Nav("note", "All Tracks", null, String.valueOf(lib.tracks.size()), () -> deck.push(TrackListScreen.collection(deck))));
            rows.add(new Row.Nav("shuffle", "Shuffle All", null, null, deck::shuffleAll));
            int active = deck.filter.active();
            rows.add(new Row.Nav("filter", "Filter", null, active > 0 ? active + " on" : null, () -> deck.push(new FilterScreen(deck))));
        }
        rows.add(new Row.Nav("tools", "Tools and Games", null, null, () -> deck.push(new app.ydj1000.tools.ToolsScreen(deck))));
        rows.add(new Row.Nav("gear", "Settings", null, null, () -> deck.push(new SettingsScreen(deck)))); // last: a fast spin down lands on it
        return rows;
    }
}
