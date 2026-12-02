package app.y1deck.tools;

import android.graphics.Canvas;
import android.os.SystemClock;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.export.Track;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/** Tap Centre on the beat to measure a tempo. Same rules as VIEWS.tap in design/index.html. */
public final class TapTempoScreen extends Screen {
    static final long RESET_MS = 2000;
    static final int KEEP = 16;
    private final long[] taps = new long[KEEP];
    private int n;

    public TapTempoScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Tap Tempo"; }
    @Override public boolean instantButtons() { return true; }
    @Override public boolean animating() { return n > 0 && !idle(); }
    @Override public long frameMs() { return 250; } // only to notice the 2 s pause

    /** BPM from the first and last of up to 16 taps (mock: tapBpm). */
    static float bpm(long[] t, int n) { return n < 2 ? 0 : 60000f * (n - 1) / (t[n - 1] - t[0]); }

    private boolean idle() { return n > 0 && SystemClock.uptimeMillis() - taps[n - 1] > RESET_MS; }

    @Override public void centre() {
        long now = deck.inputTime(); // the press itself, so a busy moment does not bend the tempo (mock: inputAt)
        if (n > 0 && now - taps[n - 1] > RESET_MS) n = 0;
        if (n == KEEP) { System.arraycopy(taps, 1, taps, 0, KEEP - 1); n--; }
        taps[n++] = now;
        deck.redraw();
    }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.PREV) { n = 0; deck.redraw(); return true; }
        return b == Button.NEXT;
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        float bpm = bpm(taps, n);
        Track t = deck.track();
        String sub = n == 0 ? "Tap Centre on the beat" : n == 1 ? "Keep tapping" : idle() ? n + " taps · the next tap starts over" : n + " taps";
        String cmp = bpm > 0 && t != null && t.bpm() > 0 ? "Loaded track " + ToolDraw.one(t.bpm()) + " · " + ToolDraw.signed((bpm / t.bpm() - 1) * 100, 1) + "%" : "";
        float body = h - ui.px(ToolDraw.HINT);
        ToolDraw.column(c, ui, top, w, body, ToolDraw.big(bpm > 0 ? ToolDraw.one(bpm) : "—"), ToolDraw.unit("BPM"), ToolDraw.line(sub), ToolDraw.dim(cmp));
        ToolDraw.hint(c, ui, top, w, h, "Centre taps · ◀ starts over");
    }
}
