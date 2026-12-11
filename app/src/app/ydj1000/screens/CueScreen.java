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
 * Jump to, rename, recolour or delete a cue of the loaded track. Jump is first, so Centre twice still jumps.
 * Only a hot cue made on the player can be recoloured: rekordbox ignores a new colour on one it has.
 */
public final class CueScreen extends ListScreen {
    private final Cue cue;
    private final Track track;
    private boolean confirmDelete;
    private static final String[] ACTIVE_LABELS = { "Off", "On: loops when reached" };

    public CueScreen(Deck deck, Cue cue) {
        super(deck);
        this.cue = cue;
        this.track = deck.track();
    }

    @Override public void onShow() { if (deck.track() != track) { deck.back(); return; } super.onShow(); }

    @Override public void trackChanged() { if (deck.track() != track) deck.back(); else refresh(); }

    @Override public String title() {
        boolean loop = cue.loopMs >= 0;
        return cue.hot() ? (loop ? "Hot loop " : "Hot cue ") + cue.letter() : loop ? "Memory loop" : "Memory cue";
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Action("Jump to " + Ui.time(cue.timeMs, true), null, Row.Action.NORMAL, () -> {
            deck.player().seek(cue.timeMs);
            deck.returnToPlayer();
        }));
        rows.add(new Row.Nav(null, "Name", cue.name.isEmpty() ? "No name" : cue.name, null,
                () -> deck.push(new TextEntryScreen(deck, "Cue name", cue.name, 24, s -> { cue.name = s; deck.cuesEdited(); }))));
        if (cue.loopMs >= 0) { // an active loop starts by itself when playing reaches it
            rows.add(new Row.Value("Active loop", () -> ACTIVE_LABELS, () -> cue.active ? 1 : 0, i -> { cue.active = i == 1; deck.cuesEdited(); }, null));
        }
        if (cue.hot() && deck.inExport(cue)) {
            rows.add(new Row.Field("Colour", "Set in rekordbox"));
        } else if (cue.hot()) {
            rows.add(new Row.Value("Colour", () -> Ui.CUE_COLOR_NAMES, this::colourIndex, i -> { cue.color = Ui.CUE_COLORS[i]; deck.cuesEdited(); },
                    i -> Ui.CUE_COLORS[i]));
        }
        rows.add(confirmDelete
                ? new Row.Action("Press Centre again to delete", null, Row.Action.DANGER, () -> {
                    deck.cues().remove(cue);
                    deck.cuesEdited();
                    deck.back();
                })
                : new Row.Action("Delete cue", null, Row.Action.DANGER, () -> { confirmDelete = true; refresh(); }));
        return rows;
    }

    /** The palette entry nearest the cue's colour (rekordbox has more colours than the palette). */
    private int colourIndex() {
        int best = 0;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < Ui.CUE_COLORS.length; i++) {
            int a = Ui.CUE_COLORS[i], b = cue.color;
            long dr = (a >> 16 & 255) - (b >> 16 & 255), dg = (a >> 8 & 255) - (b >> 8 & 255), db = (a & 255) - (b & 255);
            long d = dr * dr + dg * dg + db * db;
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }
}
