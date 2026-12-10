package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.PlayerService;
import app.y1deck.Prefs;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/** How the music plays on: shuffle, repeat, sleep timer and so on. Opened from Home and from the Deck menu. */
public final class PlaybackScreen extends ListScreen {
    public PlaybackScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Playback"; }

    /** What is on, for the line under Playback in a menu. */
    static String summary(Deck deck) {
        Prefs p = deck.prefs;
        StringBuilder s = new StringBuilder();
        if (p.shuffle()) s.append("Shuffle");
        if (p.repeat() != PlayerService.REPEAT_OFF) s.append(s.length() > 0 ? " · " : "").append(p.repeat() == PlayerService.REPEAT_LIST ? "Repeat list" : "Repeat track");
        int sleep = deck.player() == null ? 0 : deck.player().sleep();
        if (sleep > 0) s.append(s.length() > 0 ? " · " : "").append("Sleep ").append(deck.player().sleepLeftMin() >= 0 ? deck.player().sleepLeftMin() + " min" : "at end of track");
        return s.length() > 0 ? s.toString() : "Shuffle, repeat, sleep timer";
    }

    @Override protected List<Row> build() {
        Prefs p = deck.prefs;
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Value("Shuffle", () -> Prefs.OFF_ON, () -> p.shuffle() ? 1 : 0, v -> deck.shuffle(v == 1), null));
        rows.add(new Row.Value("Repeat", () -> Prefs.REPEAT_LABELS, p::repeat, v -> { p.repeat(v); if (deck.player() != null) deck.player().setRepeat(v); }, null));
        rows.add(new Row.Value("Sleep timer", this::sleepLabels, () -> deck.player() == null ? 0 : deck.player().sleep(), v -> { if (deck.player() != null) deck.player().setSleep(v); }, null));
        rows.add(new Row.Value("Next track", () -> Prefs.NEXT_LABELS, () -> p.autoNext() ? 1 : 0, v -> p.autoNext(v == 1), null));
        rows.add(new Row.Value("Start at", () -> Prefs.START_LABELS, p::startAt, p::startAt, null));
        rows.add(new Row.Value("Play on connect", () -> Prefs.OFF_ON, () -> p.playOnConnect() ? 1 : 0, v -> p.playOnConnect(v == 1), null));
        rows.add(new Row.Message("Next track: what happens when a track ends.\nStart at the first memory cue works like auto cue on a CDJ; tracks without one start at the beginning.\nPlay on connect starts the music when headphones are plugged in or Bluetooth ones connect."));
        return rows;
    }

    /** The timer that is running also says how long it has left. */
    private String[] sleepLabels() {
        String[] l = PlayerService.SLEEP_LABELS.clone();
        int left = deck.player() == null ? -1 : deck.player().sleepLeftMin();
        if (left >= 0 && left < PlayerService.SLEEP_MIN[deck.player().sleep()]) l[deck.player().sleep()] += ", " + left + " left";
        return l;
    }
}
