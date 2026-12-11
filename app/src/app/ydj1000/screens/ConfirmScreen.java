package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Asks before something that cannot be undone. Cancel comes first, so a second press of Centre changes nothing.
 * What runs may open a page of its own, which then stays in front.
 */
public final class ConfirmScreen extends ListScreen {
    private final String title, text, action;
    private final Runnable run;

    public ConfirmScreen(Deck deck, String title, String text, String action, Runnable run) {
        super(deck);
        this.title = title;
        this.text = text;
        this.action = action;
        this.run = run;
    }

    @Override public String title() { return title; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Message(text));
        rows.add(new Row.Action("Cancel", null, Row.Action.NORMAL, deck::back));
        rows.add(new Row.Action(action, null, Row.Action.DANGER, () -> { run.run(); if (deck.top() == this) deck.back(); }));
        return rows;
    }
}
