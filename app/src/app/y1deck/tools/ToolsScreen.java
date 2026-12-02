package app.y1deck.tools;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/** The Tools menu, or the Games menu. Same rows as VIEWS.tools and VIEWS.games in design/index.html. */
public final class ToolsScreen extends ListScreen {
    private final boolean games;

    public ToolsScreen(Deck deck, boolean games) {
        super(deck);
        this.games = games;
    }

    @Override public String title() { return games ? "Games" : "Tools"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (games) {
            rows.add(new Row.Nav(null, "Beatmatch Trainer", "Match a second kick by ear", null, () -> deck.push(new BeatmatchScreen(deck))));
            rows.add(new Row.Nav(null, "Beat Lanes", "Hit the beats of the loaded track", null, () -> deck.push(new BeatLanesScreen(deck))));
            rows.add(new Row.Nav(null, "Guess the Track", "Name it from five seconds", null, () -> deck.push(new GuessScreen(deck))));
        } else {
            rows.add(new Row.Nav(null, "Tap Tempo", "Tap Centre on the beat", null, () -> deck.push(new TapTempoScreen(deck))));
            rows.add(new Row.Nav(null, "Pitch Calculator", "The pitch that matches two tempos", null, () -> deck.push(new PitchScreen(deck))));
            rows.add(new Row.Nav(null, "Metronome", "A click at any tempo", null, () -> deck.push(new MetronomeScreen(deck))));
        }
        return rows;
    }
}
