package app.ydj1000.tools;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/** Tools and Games, one page from Home. */
public final class ToolsScreen extends ListScreen {
    public ToolsScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Tools and Games"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Section("Tools"));
        rows.add(new Row.Nav(null, "Tap Tempo", "Tap Centre on the beat", null, () -> deck.push(new TapTempoScreen(deck))));
        rows.add(new Row.Nav(null, "Pitch Calculator", "The pitch that matches two tempos", null, () -> deck.push(new PitchScreen(deck))));
        rows.add(new Row.Nav(null, "Metronome", "A click at any tempo", null, () -> deck.push(new MetronomeScreen(deck))));
        rows.add(new Row.Section("Games"));
        rows.add(new Row.Nav(null, "Beatmatch Trainer", "Match a second kick by ear", null, () -> deck.push(new BeatmatchScreen(deck))));
        rows.add(new Row.Nav(null, "Beat Lanes", "Hit the beats of the loaded track", null, () -> deck.push(new BeatLanesScreen(deck))));
        rows.add(new Row.Nav(null, "Guess the Track", "Name it from five seconds", null, () -> deck.push(new GuessScreen(deck))));
        return rows;
    }
}
