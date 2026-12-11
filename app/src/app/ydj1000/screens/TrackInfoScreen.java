package app.ydj1000.screens;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Tag;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;
import app.ydj1000.ui.Ui;

/** The loaded track: what you can change first, then cues, then the analysis data. */
public final class TrackInfoScreen extends ListScreen {
    static final String[] RATINGS = { "No rating", "★", "★★", "★★★", "★★★★", "★★★★★" };
    private final Track t;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::refresh;
    /** True while the Undo row is in the list. */
    private boolean undoShown;

    public TrackInfoScreen(Deck deck, Track track) {
        super(deck);
        t = track;
    }

    @Override public String title() { return "Track Info"; }

    @Override public void onShow() { if (deck.track() != t) { deck.back(); return; } super.onShow(); }

    @Override public void onHide() { main.removeCallbacks(expire); super.onHide(); }

    /**
     * The Undo row sits above the edit rows. Keep the selection on the row that was selected before it
     * appeared or went away, so a wheel step does not jump to Undo.
     */
    @Override public void refresh() {
        boolean had = undoShown;
        int at = selected();
        super.refresh();
        if (!had && undoShown && at >= 1) select(at + 1);
        else if (had && !undoShown && at > 1) select(at - 1);
        if (deck.undoPending(t)) {
            main.removeCallbacks(expire);
            main.postDelayed(expire, Math.max(60, deck.undoUntil() - SystemClock.uptimeMillis() + 60));
        }
    }

    @Override public void trackChanged() { if (deck.track() != t) deck.back(); else refresh(); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Hero(t, deck.artSource));
        // Add Undo when the edit is finished, so it cannot shift the row being edited; keep it while editing
        // if it was already showing, so the index of the edited row does not change under the editor.
        boolean pending = deck.undoPending(t);
        undoShown = (undoShown && editing()) || (pending && !editing());
        if (undoShown) rows.add(new Row.Action("Undo", undoDetail(), Row.Action.NORMAL, () -> { deck.undoMetadataEdit(); refresh(); }));
        rows.add(new Row.Section("Your edits"));
        rows.add(new Row.Value("Rating", () -> RATINGS, () -> t.rating, v -> {
            deck.beforeMetadataEdit(t);
            t.rating = v;
            deck.trackEdited(t);
        }, null));
        rows.add(new Row.Value("Colour", () -> Ui.TRACK_COLOR_NAMES, () -> t.color, v -> {
            deck.beforeMetadataEdit(t);
            t.color = v;
            deck.trackEdited(t);
        }, i -> Ui.TRACK_COLORS[i]));
        rows.add(new Row.Nav(null, "Comment", t.comment.isEmpty() ? "None" : t.comment, null,
                () -> deck.push(new TextEntryScreen(deck, "Comment", t.comment, 120, s -> {
                    deck.beforeMetadataEdit(t);
                    t.comment = s;
                    deck.trackEdited(t);
                }))));
        rows.add(new Row.Section("My tags"));
        rows.add(new Row.Field("Tags", tagNames(deck.shownTags(t), t))); // read-only: rekordbox does not import My Tags from a device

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

    /** What the Undo row says it will put back. */
    private String undoDetail() {
        if (t.rating != deck.undoRating()) return "Rating was " + RATINGS[Math.max(0, Math.min(RATINGS.length - 1, deck.undoRating()))];
        if (t.color != deck.undoColor()) return "Colour was " + Ui.TRACK_COLOR_NAMES[Math.max(0, Math.min(Ui.TRACK_COLOR_NAMES.length - 1, deck.undoColor()))];
        String c = deck.undoComment();
        if (!t.comment.equals(c)) {
            if (c.isEmpty()) return "Comment was empty";
            return "Comment was " + (c.length() > 18 ? c.substring(0, 18) + "..." : c);
        }
        return "Put the last change back";
    }

    private static String tagNames(List<Tag> shown, Track t) {
        if (shown.isEmpty()) return t.tags.isEmpty() ? "None" : "Hidden";
        StringBuilder s = new StringBuilder();
        for (Tag tag : shown) s.append(s.length() == 0 ? "" : " · ").append(tag.name);
        return s.toString();
    }
}
