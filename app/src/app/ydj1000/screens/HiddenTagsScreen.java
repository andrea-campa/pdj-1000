package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.ydj1000.Deck;
import app.ydj1000.export.Library;
import app.ydj1000.export.Tag;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Settings → Hide My Tags: which tags should not show on tracks, such as ones used only for housekeeping in
 * rekordbox. First the categories, then the tags of one, as a flat list is a long way to turn.
 */
public final class HiddenTagsScreen extends ListScreen {
    private final Tag category; // null: the list of categories

    public HiddenTagsScreen(Deck deck, Tag category) {
        super(deck);
        this.category = category;
    }

    @Override public String title() { return category == null ? "Hide My Tags" : category.name; }

    /** The line under the row in Settings. Counts only tags this export has. */
    static String summary(Deck deck, Library lib) {
        int n = 0;
        for (Tag c : lib.tagCategories) n += hidden(deck, c);
        return n == 0 ? "None hidden" : n + " hidden";
    }

    private static int hidden(Deck deck, Tag category) {
        int n = 0;
        for (Tag t : category.tags) if (deck.prefs.hiddenTags().contains(t.name)) n++;
        return n;
    }

    private void hide(List<Tag> tags, boolean on) {
        Set<String> now = new HashSet<>(deck.prefs.hiddenTags());
        for (Tag t : tags) if (on) now.add(t.name); else now.remove(t.name);
        deck.prefs.hiddenTags(now);
        refresh();
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (category != null) {
            boolean all = hidden(deck, category) == category.tags.size();
            rows.add(new Row.Toggle("Hide all", all, () -> hide(category.tags, !all)));
            for (Tag t : category.tags) {
                boolean on = deck.prefs.hiddenTags().contains(t.name);
                rows.add(new Row.Toggle(t.name, on, () -> hide(java.util.Collections.singletonList(t), !on)));
            }
            return rows;
        }
        Library lib = deck.library();
        if (lib != null) for (Tag c : lib.tagCategories) {
            if (c.tags.isEmpty()) continue;
            int n = hidden(deck, c);
            rows.add(new Row.Nav(null, c.name, n == 0 ? "None hidden" : n == c.tags.size() ? "All hidden" : n + " of " + c.tags.size() + " hidden", null,
                    () -> deck.push(new HiddenTagsScreen(deck, c))));
        }
        rows.add(new Row.Message("Hidden tags don't show on Now Playing and in Track Info. You can still filter by them, and nothing changes in rekordbox."));
        if (!deck.prefs.hiddenTags().isEmpty()) rows.add(new Row.Action("Show all tags", null, Row.Action.NORMAL, () -> {
            deck.prefs.hiddenTags(new HashSet<>());
            refresh();
        }));
        return rows;
    }
}
