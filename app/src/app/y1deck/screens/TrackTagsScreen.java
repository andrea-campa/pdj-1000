package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Tag;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/** Ticks the My Tags of one track. Each tick is saved at once. */
public final class TrackTagsScreen extends ListScreen {
    private final Track t;

    public TrackTagsScreen(Deck deck, Track track) {
        super(deck);
        t = track;
    }

    @Override public String title() { return "My Tags"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        for (Tag category : deck.library().tagCategories) {
            rows.add(new Row.Section(category.name));
            for (Tag tag : category.tags) {
                rows.add(new Row.Toggle(tag.name, t.hasTag(tag), () -> {
                    if (!t.tags.remove(tag)) t.tags.add(tag);
                    deck.trackEdited(t);
                    refresh();
                }));
            }
        }
        if (rows.isEmpty()) rows.add(new Row.Message("This export has no My Tags. Set them up in rekordbox and export again."));
        return rows;
    }
}
