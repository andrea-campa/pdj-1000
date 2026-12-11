package app.ydj1000.screens;

import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Row;

/** Rows shared by the My Tags and Filter screens, which edit the same filter. */
final class FilterRows {
    private FilterRows() {}

    /** "Show 12 tracks", always first so the result is one press away. */
    static Row results(Deck deck) {
        List<Track> hits = deck.filter.apply(deck.library().tracks, deck.track());
        int n = hits.size();
        return new Row.Action(n == 0 ? "No tracks match" : "Show " + n + (n == 1 ? " track" : " tracks"), null,
                n == 0 ? Row.Action.DISABLED : Row.Action.NORMAL, () -> {
            if (hits.isEmpty()) deck.toast("Loosen a filter to see tracks");
            else deck.push(TrackListScreen.filtered(deck, hits));
        });
    }

    static Row value(String label, String[] labels, Row.IntGet get, Row.IntSet set, Row.Swatch swatch) {
        return new Row.Value(label, () -> labels, get, set, swatch);
    }
}
