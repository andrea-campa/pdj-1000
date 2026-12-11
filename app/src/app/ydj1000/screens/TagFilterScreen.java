package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.Filter;
import app.ydj1000.export.Tag;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/** Tick My Tags to filter the collection; shares its filter with the Filter screen. */
public final class TagFilterScreen extends ListScreen {
    public TagFilterScreen(Deck deck) { super(deck); }

    @Override public String title() { return "My Tags"; }

    @Override protected List<Row> build() {
        Filter f = deck.filter;
        List<Row> rows = new ArrayList<>();
        rows.add(FilterRows.results(deck));
        rows.add(FilterRows.value("Match", Filter.MATCH, () -> f.match, v -> f.match = v, null));
        for (Tag category : deck.library().tagCategories) {
            rows.add(new Row.Section(category.name));
            for (Tag t : category.tags) {
                rows.add(new Row.Toggle(t.name, f.tags.contains(t.id), () -> {
                    if (!f.tags.remove(t.id)) f.tags.add(t.id);
                    refresh();
                }));
            }
        }
        if (!f.tags.isEmpty()) {
            rows.add(new Row.Action("Clear ticked tags", null, Row.Action.NORMAL, () -> {
                f.tags.clear();
                refresh();
            }));
        }
        return rows;
    }
}
