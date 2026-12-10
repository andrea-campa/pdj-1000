package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Cue;
import app.y1deck.export.Tag;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;
import app.y1deck.ui.Ui;

/** The loaded track: what you can change first, then cues, then the analysis data. */
public final class TrackInfoScreen extends ListScreen {
    static final String[] RATINGS = { "No rating", "★", "★★", "★★★", "★★★★", "★★★★★" };
    private final Track t;

    public TrackInfoScreen(Deck deck, Track track) {
        super(deck);
        t = track;
    }

    @Override public String title() { return "Track Info"; }

    @Override public void onShow() { if (deck.track() != t) { deck.back(); return; } super.onShow(); }

    @Override public void trackChanged() { if (deck.track() != t) deck.back(); else refresh(); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Hero(t, deck.artSource));
        rows.add(new Row.Section("Your tags"));
        rows.add(new Row.Value("Rating", () -> RATINGS, () -> t.rating, v -> { t.rating = v; deck.trackEdited(t); }, null));
        rows.add(new Row.Value("Colour", () -> Ui.TRACK_COLOR_NAMES, () -> t.color, v -> { t.color = v; deck.trackEdited(t); }, i -> Ui.TRACK_COLORS[i]));
        rows.add(new Row.Field("My Tags", tagNames(deck.shownTags(t), t))); // read-only: rekordbox does not import My Tags from a device
        rows.add(new Row.Nav(null, "Comment", t.comment.isEmpty() ? "None" : t.comment, null,
                () -> deck.push(new TextEntryScreen(deck, "Comment", t.comment, 120, s -> { t.comment = s; deck.trackEdited(t); }))));

        if (t == deck.track()) {
            List<Cue> cues = deck.cues();
            rows.add(new Row.Section("Cues · " + cues.size()));
            rows.add(new Row.Nav(null, "Add a cue", "At the playhead, quantized as set", null, () -> deck.push(new AddCueScreen(deck))));
            for (Cue c : cues) rows.add(new Row.CueItem(c, () -> deck.push(new CueScreen(deck, c))));
        }

        rows.add(new Row.Section("From the analysis"));
        rows.add(new Row.Field("Album", t.album));
        rows.add(new Row.Field("Genre", t.genre));
        rows.add(new Row.Field("Label", t.label));
        rows.add(new Row.Field("BPM", String.format(java.util.Locale.ROOT, "%.2f", t.bpm())));
        rows.add(new Row.Field("Key", deck.keyLabel(t.key)));
        rows.add(new Row.Field("Length", Ui.time(t.durationSec * 1000, false)));
        rows.add(new Row.Field("Format", t.format()));
        rows.add(new Row.Field("Added", t.dateAdded));
        rows.add(new Row.Field("Plays", String.valueOf(t.playCount)));
        return rows;
    }

    private static String tagNames(List<Tag> shown, Track t) {
        if (shown.isEmpty()) return t.tags.isEmpty() ? "None" : "Hidden";
        StringBuilder s = new StringBuilder();
        for (Tag tag : shown) s.append(s.length() == 0 ? "" : " · ").append(tag.name);
        return s.toString();
    }
}
