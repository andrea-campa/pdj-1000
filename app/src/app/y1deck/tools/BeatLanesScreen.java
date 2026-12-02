package app.y1deck.tools;

import android.graphics.Canvas;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.PlayerService;
import app.y1deck.export.Analysis;
import app.y1deck.export.Track;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/**
 * A rhythm game on the loaded track: notes fall in three lanes (Prev, Centre, Next) and
 * wheel notes span all three. The chart comes from the track's beat grid and waveform.
 * Same rules, timing windows and score as VIEWS.lanes in design/index.html.
 */
public final class BeatLanesScreen extends Screen {
    static final int BARS = 32, LEAD_MS = 2000, PERFECT_MS = 45, GOOD_MS = 90;
    static final float LOOK_MS = 1400;
    static final int[] LANE_COLORS = { 0xFF2053D9, 0xFFF2AA3C, 0xFFE8E8E8 };
    private static final int READY = 0, PLAY = 1, DONE = 2;

    static final class Note { final int ms, lane; boolean done, miss; Note(int ms, int lane) { this.ms = ms; this.lane = lane; } }

    private int phase = READY, score, combo, best;
    private final int[] counts = new int[3];
    private List<Note> notes = new ArrayList<>();
    private Track track;
    private String flash, scoreText = "0", comboText = "", leftText = "";
    private int scoreShown = -1, comboShown = -1, left, leftShown = -1;
    private int flashLane;
    private long flashAt;

    public BeatLanesScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Beat Lanes"; }
    @Override public boolean instantButtons() { return true; }
    @Override public boolean animating() { return phase == PLAY; }

    static int mult(int combo) { return Math.min(4, 1 + combo / 10); }

    /**
     * One note per beat for 32 bars from the first downbeat at least 2 s in. The lane follows the
     * waveform's strongest band on the beat (low: Prev, mid: Centre, high: Next); the last beat of
     * every 8 bars is a wheel note; never three in a row on one lane. Mock: lanesChart().
     */
    static List<Note> chart(Analysis a, int durMs) {
        List<Note> out = new ArrayList<>();
        int[] g = a.beatMs;
        int b0 = 0;
        while (b0 < g.length && (g[b0] < LEAD_MS || a.beatInBar[b0] != 1)) b0++;
        int last = -1, run = 0;
        float[] lmh = new float[3];
        for (int k = 0; k < BARS * 4 && b0 + k < g.length; k++) {
            int t = g[b0 + k];
            if (t > durMs - 1000) break;
            if (k % 32 == 31) { out.add(new Note(t, 3)); last = -1; run = 0; continue; }
            levels(a, t, lmh);
            if (Math.max(lmh[0], Math.max(lmh[1], lmh[2])) < 0.08f) continue; // nothing playing: no note
            int lane = lmh[0] >= lmh[1] && lmh[0] >= lmh[2] ? 0 : lmh[1] >= lmh[2] ? 1 : 2;
            if (lane == last) { if (++run >= 2) { lane = (lane + 1 + (k >> 2) % 2) % 3; run = 0; } } else run = 0;
            last = lane;
            out.add(new Note(t, lane));
        }
        return out;
    }

    /** Loudest low, mid and high (0..1) within two columns of the time: 3-band, else RGB colour, else height alone. */
    static void levels(Analysis a, int ms, float[] out) {
        int i0 = ms * Analysis.COLUMNS_PER_SECOND / 1000;
        out[0] = out[1] = out[2] = 0;
        int cols = a.bandColumns();
        if (cols > 0) {
            for (int i = Math.max(0, i0 - 2); i <= Math.min(cols - 1, i0 + 2); i++) {
                out[0] = Math.max(out[0], (a.bands[i * 3 + 2] & 255) / (float) a.bandsMax);
                out[1] = Math.max(out[1], (a.bands[i * 3] & 255) / (float) a.bandsMax);
                out[2] = Math.max(out[2], (a.bands[i * 3 + 1] & 255) / (float) a.bandsMax);
            }
        } else if (a.colour != null) {
            for (int i = Math.max(0, i0 - 2); i <= Math.min(a.colour.length - 1, i0 + 2); i++) {
                short wd = a.colour[i];
                float hgt = ((wd >> 2) & 31) / 31f;
                out[0] = Math.max(out[0], ((wd >> 13) & 7) / 7f * hgt);
                out[1] = Math.max(out[1], ((wd >> 10) & 7) / 7f * hgt);
                out[2] = Math.max(out[2], ((wd >> 7) & 7) / 7f * hgt);
            }
        } else if (a.mono != null) {
            for (int i = Math.max(0, i0 - 2); i <= Math.min(a.mono.length - 1, i0 + 2); i++) out[0] = Math.max(out[0], (a.mono[i] & 31) / 31f);
        } else {
            out[0] = out[1] = out[2] = 0.5f;
        }
    }

    private int now() { return deck.positionMs() + deck.prefs.lanesOffset(); }

    /** Song time when the button was pressed: the event's own time, not when the app handled it (mock: hitPos). */
    private int pressedAt() { return now() - (deck.playing() ? deck.inputLagMs() : 0); }

    @Override public boolean wheel(int dir) {
        if (phase == READY) {
            int o = Math.max(-200, Math.min(200, deck.prefs.lanesOffset() + dir * 10));
            if (o == deck.prefs.lanesOffset()) return false;
            deck.prefs.lanesOffset(o);
            deck.redraw();
            return true;
        }
        if (phase == PLAY) { hit(3); return true; }
        return false;
    }

    @Override public void centre() { if (phase == PLAY) hit(1); else start(); }

    @Override public boolean press(Button b, boolean longPress) {
        if (b != Button.PREV && b != Button.NEXT) return false;
        if (phase == PLAY && !longPress) hit(b == Button.PREV ? 0 : 2);
        return true;
    }

    @Override public void onHide() {
        if (phase == PLAY) { pause(); phase = READY; }
    }

    private void pause() {
        PlayerService p = deck.player();
        if (p != null && p.playing()) p.toggle();
    }

    private void start() {
        Track t = deck.track();
        PlayerService p = deck.player();
        List<Note> chart = t == null ? new ArrayList<Note>() : chart(deck.analysis(), p == null ? 0 : p.durationMs());
        if (chart.size() < 8 || p == null) { deck.toast("Pick a track with a beat grid"); return; }
        track = t;
        notes = chart;
        left = chart.size();
        phase = PLAY;
        score = combo = best = 0;
        counts[0] = counts[1] = counts[2] = 0;
        flash = null;
        p.seek(Math.max(0, chart.get(0).ms - LEAD_MS));
        if (!p.playing()) p.toggle();
        deck.redraw();
    }

    private void judge(Note n, int dt) {
        int kind = Math.abs(dt) <= PERFECT_MS ? 0 : 1;
        n.done = true;
        left--;
        counts[kind]++;
        combo++;
        best = Math.max(best, combo);
        score += (kind == 0 ? 100 : 50) * mult(combo);
        show(kind == 0 ? "PERFECT" : "GOOD", n.lane);
    }

    private void hit(int lane) {
        int now = pressedAt();
        for (int ni = 0; ni < notes.size(); ni++) { Note n = notes.get(ni);
            if (!n.done && n.lane == lane && Math.abs(n.ms - now) <= GOOD_MS) { judge(n, n.ms - now); deck.redraw(); return; }
        }
        if (lane != 3) { combo = 0; show("OFF BEAT", lane); }
        deck.redraw();
    }

    private void show(String text, int lane) { flash = text; flashLane = lane; flashAt = SystemClock.uptimeMillis(); }

    private void tick() {
        if (deck.track() != track) { phase = READY; return; }
        int now = now();
        for (int ni = 0; ni < notes.size(); ni++) { Note n = notes.get(ni);
            if (!n.done && n.ms < now - GOOD_MS) { n.done = true; n.miss = true; left--; counts[2]++; combo = 0; show("MISS", n.lane); }
        }
        if (now > notes.get(notes.size() - 1).ms + 1500) { phase = DONE; pause(); }
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        if (phase == PLAY) tick();
        ui.rect(c, 0, top, w, top + h, Ui.WAVE_BG);
        if (phase != PLAY) { drawCard(c, ui, top, w, h); return; }
        float hud = ui.px(36), hitY = top + ui.px(278), laneW = ui.px(130), x0 = (w - laneW * 3) / 2;
        int now = now();
        for (int i = 0; i < 3; i++) ui.rect(c, x0 + i * laneW, top + hud, x0 + (i + 1) * laneW, top + h, i % 2 == 1 ? 0xFF141414 : 0xFF111111);
        ui.rect(c, x0, hitY - ui.px(1), x0 + laneW * 3, hitY + ui.px(1), Ui.FG);
        float span = hitY - (top + hud), nh = ui.px(9);
        for (int ni = 0; ni < notes.size(); ni++) { Note n = notes.get(ni);
            if (n.done && !n.miss) continue;
            float y = hitY - (n.ms - now) / LOOK_MS * span;
            if (y < top + hud - ui.px(20) || y > top + h + ui.px(20)) continue;
            if (n.lane == 3) {
                ui.rect(c, x0, y - nh, x0 + laneW * 3, y + nh, n.miss ? 0x403D9BFF : Ui.ACCENT);
                ui.text(c, "TURN", w / 2, y + ui.px(5), 14, n.miss ? 0x40061020 : 0xFF06101C, true, 0, 0);
            } else {
                int col = LANE_COLORS[n.lane];
                ui.rect(c, x0 + n.lane * laneW + ui.px(10), y - nh, x0 + (n.lane + 1) * laneW - ui.px(10), y + nh, n.miss ? (col & 0x00FFFFFF) | 0x40000000 : col);
            }
        }
        String[] marks = { "◀", "●", "▶" };
        for (int i = 0; i < 3; i++) ui.text(c, marks[i], x0 + i * laneW + laneW / 2, hitY + ui.px(33), 20, LANE_COLORS[i], true, 0, 0);
        ui.rect(c, 0, top, w, top + hud, Ui.HEAD);
        ui.rect(c, 0, top + hud - 1, w, top + hud, Ui.RULE);
        float base = ui.baseline(top, hud, 20);
        // text remade only when its number changes, so a frame makes no garbage
        if (score != scoreShown) { scoreShown = score; scoreText = String.valueOf(score); }
        if (combo != comboShown) { comboShown = combo; comboText = combo >= 10 ? combo + " combo ×" + mult(combo) : combo > 0 ? combo + " combo" : ""; }
        if (left != leftShown) { leftShown = left; leftText = left + " to go"; }
        ui.text(c, scoreText, ui.px(14), ui.baseline(top, hud, 22), 22, Ui.FG, true, 0, -1);
        ui.text(c, comboText, w / 2, ui.baseline(top, hud, 18), 18, Ui.DIM, true, 0, 0);
        ui.text(c, leftText, w - ui.px(14), base, 16, Ui.FAINT, false, 0, 1);
        if (flash != null && SystemClock.uptimeMillis() - flashAt < 450) {
            float fx = flashLane == 3 ? w / 2 : x0 + flashLane * laneW + laneW / 2;
            int col = flash.equals("PERFECT") ? Ui.OK : flash.equals("GOOD") ? Ui.FG : Ui.DANGER;
            ui.text(c, flash, fx, hitY - ui.px(20), 18, col, true, 0, 0);
        }
    }

    private void drawCard(Canvas c, Ui ui, float top, float w, float h) {
        float body = h - ui.px(ToolDraw.HINT);
        if (phase == DONE) {
            int total = counts[0] + counts[1] + counts[2], acc = total == 0 ? 0 : Math.round((counts[0] + counts[1] * 0.5f) / total * 100);
            ToolDraw.column(c, ui, top, w, body, ToolDraw.big(String.valueOf(score)), ToolDraw.dim(acc + "% · best combo " + best),
                    ToolDraw.dim("Perfect " + counts[0] + "   Good " + counts[1] + "   Miss " + counts[2]));
            ToolDraw.hint(c, ui, top, w, h, "Centre plays again · Menu leaves");
        } else {
            Track t = deck.track();
            int o = deck.prefs.lanesOffset();
            ToolDraw.column(c, ui, top, w, body,
                    new ToolDraw.Item(t == null ? "Nothing loaded" : t.title, 26, 34, Ui.FG, true, -2),
                    new ToolDraw.Item(BARS + " bars · ◀ low · Centre mid · ▶ high · wheel on the blue bars", 17, 30, Ui.DIM, false, -2),
                    new ToolDraw.Item("Timing " + (o > 0 ? "+" : "") + o + " ms", 22, 34, Ui.FG, true, -2),
                    new ToolDraw.Item("Turn the wheel if your hits land early or late", 16, 22, Ui.FAINT, false, -2));
            ToolDraw.hint(c, ui, top, w, h, "Centre starts the loaded track");
        }
    }
}
