package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Library;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

public final class HomeScreen extends ListScreen {
    public HomeScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Y1 Deck"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        Library lib = deck.library();
        Track t = deck.track();
        rows.add(new Row.Nav("now", "Now Playing", t == null ? "Nothing loaded" : t.title + " · " + t.artist, null, () -> {
            if (deck.track() == null) deck.toast("Pick a track to play");
            else deck.push(new NowPlayingScreen(deck));
        }));
        rows.add(new Row.Nav("repeat", "Playback", PlaybackScreen.summary(deck), null, () -> deck.push(new PlaybackScreen(deck))));
        // most used first: the player, then ways to find a track, then setup and extras
        if (lib == null) {
            rows.add(new Row.Message("No rekordbox export loaded yet."));
        } else {
            rows.add(new Row.Nav("list", "Playlists", null, null, () -> deck.push(new PlaylistScreen(deck, null))));
            rows.add(new Row.Nav("search", "Search", "Title, artist or file name", null,
                    () -> deck.push(TextEntryScreen.search(deck, "", q -> deck.replaceTop(new SearchScreen(deck, q))))));
            rows.add(new Row.Nav("note", "All Tracks", null, String.valueOf(lib.tracks.size()), () -> deck.push(TrackListScreen.collection(deck))));
            rows.add(new Row.Nav("shuffle", "Shuffle All", "Every track, in a random order", null, deck::shuffleAll));
            if (t != null) {
                int n = TrackListScreen.mixesWell(deck).size();
                rows.add(new Row.Nav("mix", "Mixes Well", "Key fits, BPM within 6%", String.valueOf(n), () -> deck.push(TrackListScreen.mixes(deck))));
            }
            rows.add(new Row.Nav("browse", "Browse", "Artists, albums, genres, keys, history", null, () -> deck.push(new BrowseScreen(deck, BrowseScreen.MENU))));
            int active = deck.filter.active();
            rows.add(new Row.Nav("filter", "Filter", null, active > 0 ? active + " on" : null, () -> deck.push(new FilterScreen(deck))));
            if (!lib.tagCategories.isEmpty()) {
                int on = deck.filter.tags.size();
                rows.add(new Row.Nav("tag", "My Tags", null, on > 0 ? on + " on" : null, () -> deck.push(new TagFilterScreen(deck))));
            }
        }
        rows.add(new Row.Nav("bt", "Bluetooth", app.y1deck.Bt.get(deck.host.context()).summary(), null, () -> deck.push(new BluetoothScreen(deck))));
        rows.add(new Row.Nav("gear", "Settings", null, null, () -> deck.push(new SettingsScreen(deck))));
        rows.add(new Row.Nav("tools", "Tools", null, null, () -> deck.push(new app.y1deck.tools.ToolsScreen(deck, false))));
        rows.add(new Row.Nav("games", "Games", null, null, () -> deck.push(new app.y1deck.tools.ToolsScreen(deck, true))));
        return rows;
    }
}
