package app.y1deck.screens;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Cue;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;
import app.y1deck.ui.Ui;

/**
 * Sets a memory cue or hot cue A–H on the loaded track, at the playhead snapped as Quantize
 * is set (DeckScreen; 1 beat unless changed). The time is taken when the screen opens, so a playing track does not move
 * it while you choose. A hot cue slot already in use is replaced. Mock: VIEWS.addCue.
 */
public final class AddCueScreen extends ListScreen {
    private static final int HOT_SLOTS = 8;
    private final int timeMs;

    public AddCueScreen(Deck deck) {
        super(deck);
        timeMs = Math.max(0, deck.quantized(deck.positionMs())); // design/index.html: quantize
    }

    @Override public String title() { return "Add cue at " + Ui.time(timeMs, true); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        List<Cue> cues = deck.cues();
        rows.add(new Row.Action("Memory cue", null, Row.Action.NORMAL, this::addMemory));
        rows.add(new Row.Section("Hot cues"));
        for (int slot = 1; slot <= HOT_SLOTS; slot++) {
            Cue used = null;
            for (Cue c : cues) if (c.slot == slot) used = c;
            String letter = String.valueOf((char) ('A' + slot - 1));
            String detail = used == null ? "Free" : "Replaces " + (used.name.isEmpty() ? Ui.time(used.timeMs, false) : used.name);
            final int s = slot;
            rows.add(new Row.Action("Hot cue " + letter, detail, Row.Action.NORMAL, () -> addHot(s)));
        }
        return rows;
    }

    private void addMemory() {
        List<Cue> cues = deck.cues();
        for (Cue c : cues) {
            if (!c.hot() && Math.abs(c.timeMs - timeMs) < 50) { deck.toast("There is a memory cue here already"); return; }
        }
        cues.add(new Cue(0, timeMs, -1, "", Cue.DEFAULT_MEMORY));
        done();
    }

    private void addHot(int slot) {
        List<Cue> cues = deck.cues();
        for (int i = cues.size() - 1; i >= 0; i--) if (cues.get(i).slot == slot) cues.remove(i);
        int color = Ui.CUE_COLORS[(slot - 1) % Ui.CUE_COLORS.length];
        Cue c = new Cue(slot, timeMs, -1, "", color);
        cues.add(c);
        done();
    }

    /** Back to Track Info, where the new cue is listed: no popup. */
    private void done() {
        deck.cuesEdited();
        deck.back();
    }
}
