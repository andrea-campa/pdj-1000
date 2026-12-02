package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Filter;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;
import app.y1deck.ui.Ui;

/** BPM, key, rating, colour and My Tags. BPM and key follow the loaded track. */
public final class FilterScreen extends ListScreen {
    public FilterScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Filter"; }

    @Override protected List<Row> build() {
        Filter f = deck.filter;
        Track ref = deck.track();
        String[] colours = Ui.TRACK_COLOR_NAMES.clone();
        colours[0] = "Any";
        List<Row> rows = new ArrayList<>();
        rows.add(FilterRows.results(deck));
        rows.add(FilterRows.value("BPM", f.bpmLabels(ref), () -> f.bpm, v -> f.bpm = v, null));
        rows.add(FilterRows.value("Key", f.keyLabels(ref, ref == null ? "" : deck.keyLabel(ref.key)), () -> f.key, v -> f.key = v, null));
        rows.add(FilterRows.value("Rating", Filter.RATINGS, () -> f.rating, v -> f.rating = v, null));
        rows.add(FilterRows.value("Colour", colours, () -> f.color, v -> f.color = v, i -> Ui.TRACK_COLORS[i]));
        if (!deck.library().tagCategories.isEmpty()) {
            rows.add(new Row.Nav(null, "My Tags", null, f.tags.isEmpty() ? "None" : f.tags.size() + " ticked", () -> deck.push(new TagFilterScreen(deck))));
        }
        if (f.active() > 0) {
            rows.add(new Row.Action("Clear all filters", null, Row.Action.NORMAL, () -> {
                f.clear();
                refresh();
                deck.toast("Filters cleared");
            }));
        }
        return rows;
    }
}
