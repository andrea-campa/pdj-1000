package app.ydj1000.screens;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;
import app.ydj1000.ui.Ui;

/**
 * Sets a memory cue or hot cue A–H on the loaded track, at the playhead snapped as Quantize
 * is set (DeckScreen; 1 beat unless changed). The time is taken when the screen opens, so a playing track does not move
 * it while you choose. A hot cue slot already in use is replaced.
 */
public final class AddCueScreen extends ListScreen {
    private static final int HOT_SLOTS = 8;
    private final Track track;
    private final int timeMs;

    public AddCueScreen(Deck deck) {
        super(deck);
        track = deck.track();
        timeMs = Math.max(0, deck.quantized(deck.positionMs()));
    }

    /** The track changed under the screen: the time is no longer this track's. */
    private boolean ready() {
        if (deck.track() == track && deck.canEditCues()) return true;
        deck.toast(deck.track() == track ? "Reading the cues, try again in a moment" : "The track changed");
        deck.back();
        return false;
    }

    @Override public String title() { return "Add cue at " + Ui.time(timeMs, true); }

    @Override public void onShow() { if (deck.track() != track) { deck.back(); return; } super.onShow(); }

    @Override public void trackChanged() { if (deck.track() != track) deck.back(); }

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
        if (!ready()) return;
        List<Cue> cues = deck.cues();
        for (Cue c : cues) {
            if (!c.hot() && Math.abs(c.timeMs - timeMs) < 50) { deck.toast("There is a memory cue here already"); return; }
        }
        cues.add(new Cue(0, timeMs, -1, "", Cue.DEFAULT_MEMORY));
        done();
    }

    private void addHot(int slot) {
        if (!ready()) return;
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
