package app.y1deck.tools;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Deck;
import app.y1deck.export.Keys;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/** The pitch that turns one tempo into another. Same rows and numbers as VIEWS.pitch in design/index.html. */
public final class PitchScreen extends ListScreen {
    /** 60 to 200 BPM in halves (mock: PITCH_BPMS). */
    private static final String[] LABELS = new String[281];
    static { for (int i = 0; i < LABELS.length; i++) LABELS[i] = ToolDraw.one(bpmAt(i)) + " BPM"; }
    private static float bpmAt(int i) { return 60 + i * 0.5f; }
    private static int index(float bpm) { return Math.max(0, Math.min(LABELS.length - 1, Math.round((bpm - 60) * 2))); }

    private int from, to;

    public PitchScreen(Deck deck) {
        super(deck);
        Track t = deck.track();
        from = index(t != null && t.bpm() > 0 ? t.bpm() : 120);
        to = index(128);
    }

    @Override public String title() { return "Pitch Calculator"; }

    static String range(double pct) {
        double a = Math.abs(pct);
        return a <= 6 ? "Fits ±6%" : a <= 10 ? "Needs ±10%" : a <= 16 ? "Needs ±16%" : "Wider than ±16%";
    }

    @Override protected List<Row> build() {
        float a = bpmAt(from), b = bpmAt(to);
        double pct = (b / a - 1) * 100, semis = 12 * Math.log(b / (double) a) / Math.log(2);
        Track t = deck.track();
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Value("From", () -> LABELS, () -> from, v -> from = v, null));
        rows.add(new Row.Value("To", () -> LABELS, () -> to, v -> to = v, null));
        if (t != null && t.bpm() > 0)
            rows.add(new Row.Action("From the loaded track", ToolDraw.one(t.bpm()) + " BPM", Row.Action.NORMAL, () -> { from = index(t.bpm()); refresh(); }));
        rows.add(new Row.Section("Result"));
        rows.add(new Row.Field("Pitch", ToolDraw.signed(pct, 2) + "%"));
        rows.add(new Row.Field("Range", range(pct)));
        rows.add(new Row.Field("Key shift", ToolDraw.signed(semis, 2) + " semitones"));
        int code = t == null ? 0 : Keys.code(t.key);
        if (code != 0)
            rows.add(new Row.Field("Loaded key", deck.keyLabel(t.key) + " → " + deck.keyLabel(Keys.camelot(Keys.shift(code, (int) Math.round(semis))))));
        rows.add(new Row.Message("With Master Tempo off the key moves with the pitch: about 6% is a semitone. The loaded key is shown at that pitch."));
        return rows;
    }
}
