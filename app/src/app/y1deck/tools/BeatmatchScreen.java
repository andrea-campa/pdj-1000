package app.y1deck.tools;

import android.graphics.Canvas;

import java.util.Random;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/**
 * Ear training for beatmatching: deck 1 plays a kick in the left ear, deck 2 a higher one in
 * the right ear, 1–5% off and out of phase. Same rules and score as VIEWS.match in design/index.html.
 */
public final class BeatmatchScreen extends Screen {
    private static float[] kickLow, kickHigh;
    private final Random random = new Random();
    private final ToolSound.At atA = new ToolSound.At(), atB = new ToolSound.At();
    private ToolSound.Pulse a, b;
    private int round, total;
    private boolean done;
    private int resultScore, resultMs;
    private double resultBpm, resultTarget;

    public BeatmatchScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Beatmatch Trainer"; }
    @Override public boolean animating() { return a != null; }
    @Override public long frameMs() { return 33; }

    /** 100, less 40 per BPM off and 1 per 2 ms out of phase (mock: matchScore). */
    static int score(double bpmErr, int ms) { return Math.max(0, (int) Math.round(100 - bpmErr * 40 - Math.abs(ms) / 2.0)); }
    static String grade(int s) { return s >= 90 ? "Locked" : s >= 70 ? "Close" : s >= 40 ? "Drifting" : "Train wreck"; }

    @Override public boolean wheel(int dir) {
        if (b == null || done) return false;
        double nb = Math.max(60, Math.min(200, Math.round((b.bpm + dir * 0.1 * deck.accel()) * 10) / 10.0));
        if (nb == b.bpm) return false;
        b.bpm = nb;
        return true;
    }

    @Override public void centre() {
        if (b != null && !done) lockIn(); else newRound();
        deck.redraw();
    }

    @Override public boolean press(Button bt, boolean longPress) {
        if (bt != Button.PREV && bt != Button.NEXT) return false;
        if (!longPress && b != null && !done) b.nudge(bt == Button.NEXT ? -0.015 : 0.015);
        return true;
    }

    @Override public void onHide() { stopDecks(); done = false; }

    private void newRound() {
        stopDecks();
        if (kickLow == null) { kickLow = ToolSound.kick(48); kickHigh = ToolSound.kick(64); }
        int bpmA = 118 + random.nextInt(15);
        double off = (1 + random.nextDouble() * 4) / 100 * (random.nextBoolean() ? 1 : -1);
        double bpmB = Math.round(bpmA * (1 + off) * 10) / 10.0;
        round++;
        done = false;
        deck.sound.start();
        a = new ToolSound.Pulse(bpmA, kickLow, kickLow, 4, -0.6f, 0.9f, 0.08);
        b = new ToolSound.Pulse(bpmB, kickHigh, kickHigh, 4, 0.6f, 0.9f, 0.08 + random.nextDouble() * 60 / bpmB);
        deck.sound.add(a);
        deck.sound.add(b);
    }

    private void lockIn() {
        deck.sound.at(a, atA);
        deck.sound.at(b, atB);
        double p = 60 / a.bpm * ToolSound.RATE, d = ((atB.frame - atA.frame) % p + p) % p;
        if (d > p / 2) d -= p;
        resultMs = (int) Math.round(d / ToolSound.RATE * 1000);
        resultBpm = b.bpm;
        resultTarget = a.bpm;
        resultScore = score(Math.abs(b.bpm - a.bpm), resultMs);
        total += resultScore;
        done = true;
        stopDecks();
    }

    private void stopDecks() {
        if (a == null) return;
        deck.sound.remove(a);
        deck.sound.remove(b);
        deck.sound.stop();
        a = b = null;
    }

    private int lit(ToolSound.Pulse p, ToolSound.At at) {
        if (p == null) return -1;
        deck.sound.at(p, at);
        return at.count >= 0 && at.frac < 0.5 ? (int) (at.count % 4) : -1;
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        ToolDraw.head(c, ui, top, w, round > 0 ? "Round " + round : "Beatmatch Trainer", round > 0 ? "Total " + total : "");
        float mt = top + ui.px(ToolDraw.HEAD), mh = h - ui.px(ToolDraw.HEAD) - ui.px(ToolDraw.HINT);
        String hint;
        if (round == 0) {
            ToolDraw.paragraph(c, ui, mt, w, mh, "Two kicks play, one in each ear. Turn the wheel to bring deck 2 to deck 1's tempo, nudge it into phase with ◀ ▶, then press Centre.");
            hint = "Centre starts · use earphones";
        } else if (done) {
            ToolDraw.column(c, ui, mt, w, mh, ToolDraw.big(String.valueOf(resultScore)), ToolDraw.unit(grade(resultScore)),
                    ToolDraw.line("Deck 2 " + ToolDraw.one(resultBpm) + " · deck 1 " + ToolDraw.one(resultTarget) + " BPM"),
                    ToolDraw.dim(resultMs == 0 ? "Right on the beat" : Math.abs(resultMs) + " ms " + (resultMs > 0 ? "late" : "early")));
            hint = "Centre plays the next round";
        } else {
            float label = ui.px(120), gap = ui.px(16), lw = ToolDraw.lampsWidth(ui), x = (w - label - gap - lw) / 2, cy = mt + mh / 2;
            String[] names = { "Deck 1 · left", "Deck 2 · right" };
            int[] lits = { lit(a, atA), lit(b, atB) };
            for (int i = 0; i < 2; i++) {
                float y = cy + (i == 0 ? -1 : 1) * ui.px(24);
                ui.text(c, names[i], x, y + ui.px(6), 16, Ui.DIM, true, label, -1);
                ToolDraw.lampsAt(c, ui, x + label + gap + lw / 2, y, lits[i]);
            }
            hint = "Wheel deck 2 tempo · ◀ ▶ nudge · Centre locks in";
        }
        ToolDraw.hint(c, ui, top, w, h, hint);
    }
}
