package app.y1deck.screens;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Prefs;
import app.y1deck.export.Analysis;
import app.y1deck.export.Cue;
import app.y1deck.export.Track;
import app.y1deck.ui.Ui;

/**
 * The zoomable detail waveform around the playhead: beat grid (faint white beats, red bar lines),
 * cue flags, the active loop, the zoom level and a bar counter. Now Playing, the Cues page and
 * the Grid page draw it; each keeps its own, so the text it keeps between frames stays per screen.
 * Mock: drawDetail.
 */
final class DetailWave {
    private static final float FLAG = 13;
    /** The active loop: a tint over the looped part and lines at its ends (design/index.html: LOOP_COLOR). */
    static final int LOOP = 0xFFF59331, LOOP_TINT = 0x40F59331;

    private final Deck deck;
    // Text kept between frames, so drawing at 30 fps makes no garbage: on Android 4.2 the
    // collector's pauses would show as hitches in the waveform.
    private Analysis barsFor;
    private int[] barOf;
    private int barBeat = -2;
    private String barText;
    private final int[] peaks = new int[3];
    private final Path tri = new Path();
    private final Paint triPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    DetailWave(Deck deck) { this.deck = deck; }

    /** Zoom shared by every screen with this waveform (Prefs.zoom). Returns false at 1 beat or 32 bars. */
    static boolean zoom(Deck deck, int dirIn) {
        int z = Math.max(0, Math.min(Prefs.ZOOM_BARS.length - 1, deck.prefs.zoom() - dirIn));
        if (z == deck.prefs.zoom()) return false;
        deck.prefs.zoom(z);
        return true;
    }

    /** One wheel step of scrubbing: a beat on the beat grid, a bar spinning fast; half a second a step without a grid. */
    static boolean scrub(Deck deck, int dir) {
        Track t = deck.track();
        if (t == null) return false;
        int step = deck.accel() > 1 ? 4 : 1, pos = deck.positionMs();
        Analysis a = deck.analysis();
        if (a.beatMs.length == 0) {
            int to = Math.max(0, Math.min(deck.player().durationMs() - 50, pos + dir * step * 500));
            if (to == pos) return false;
            deck.player().seek(to);
            return true;
        }
        int i = Math.max(0, Math.min(a.beatMs.length - 1, nearestBeat(a.beatMs, pos) + dir * step));
        if (Math.abs(a.beatMs[i] - pos) < 5) return false; // first or last beat already
        deck.player().seek(a.beatMs[i]); // the bar counter on the waveform shows where it landed
        return true;
    }

    /** The time the waveform spans now, in ms. */
    static float window(Deck deck) {
        Track t = deck.track();
        float beat = 60000f / (t != null && t.bpm() > 0 ? t.bpm() : 120f);
        return Prefs.ZOOM_BARS[deck.prefs.zoom()] * 4 * beat;
    }

    /** Fine steps for the playhead button: a 200th of the waveform, 8 times that spinning fast (design/index.html: fineScrub). */
    static boolean fineScrub(Deck deck, int dir) {
        if (deck.track() == null) return false;
        int pos = deck.positionMs(), step = Math.max(1, Math.round(window(deck) / 200 * (deck.accel() > 1 ? 8 : 1)));
        int to = Math.max(0, Math.min(deck.player().durationMs() - 50, pos + dir * step));
        if (to == pos) return false;
        deck.player().seek(to);
        return true;
    }

    static int nearestBeat(int[] beats, int ms) {
        int lo = 0, hi = beats.length - 1;
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (beats[m] < ms) lo = m + 1; else hi = m;
        }
        return lo > 0 && ms - beats[lo - 1] < beats[lo] - ms ? lo - 1 : lo;
    }

    /**
     * "BAR 12.3": the bar and beat the playhead is in, counting downbeats from the grid,
     * or null without a grid. Same label as barCounter() in design/index.html.
     */
    String barCounter(Analysis a, int pos) {
        int[] g = a.beatMs;
        if (g.length == 0) return null;
        if (barsFor != a) { // bar numbers counted once per track, not every frame
            barsFor = a;
            barOf = new int[g.length];
            int bar = 0;
            for (int i = 0; i < g.length; i++) { if (a.beatInBar[i] == 1 || bar == 0) bar++; barOf[i] = bar; }
            barBeat = -2;
        }
        int lo = 0, hi = g.length;
        while (lo < hi) { int m = (lo + hi) >>> 1; if (g[m] <= pos + 20) lo = m + 1; else hi = m; } // 20 ms so a seek onto a beat reads that beat
        int i = lo - 1;
        if (i != barBeat) {
            barBeat = i;
            barText = i < 0 ? "BAR 1.1" : "BAR " + barOf[i] + "." + Math.max(1, (int) a.beatInBar[i]);
        }
        return barText;
    }

    /** Draws the waveform; {@code label}, when not null, takes the bar counter's place bottom left. */
    void draw(Canvas c, Ui ui, Track t, Analysis a, int pos, float left, float top, float w, float h, String label, int labelColor) {
        ui.rect(c, left, top, left + w, top + h, Ui.WAVE_BG);
        boolean three = deck.prefs.waveform() == Prefs.WAVE_3BAND && a.bands != null;
        int cols = three ? a.bandColumns() : a.detailColumns();
        float flag = ui.px(15), waveTop = top + flag, mid = waveTop + (h - flag) / 2, half = (h - flag) / 2 - ui.px(3);
        float beat = 60000f / (t.bpm() > 0 ? t.bpm() : 120f);
        int zoom = deck.prefs.zoom();
        float bars = Prefs.ZOOM_BARS[zoom];
        float at = Prefs.PLAYHEAD[deck.prefs.playhead()];
        float win = bars * 4 * beat, msPerPx = win / w, t0 = pos - win * at;
        if (cols == 0) {
            if (a != Analysis.EMPTY || deck.analysis() != Analysis.EMPTY) ui.text(c, "No waveform for this track", left + w / 2, mid, 17, Ui.FAINT, false, 0, 0);
        } else {
            ui.rect(c, left, mid, left + w, mid + 1, 0x0DFFFFFF);
            boolean colour = deck.prefs.waveform() == Prefs.WAVE_COLOUR && a.colour != null;
            float colsPerPx = msPerPx * Analysis.COLUMNS_PER_SECOND / 1000f;
            for (int x = 0; x < (int) w; x++) {
                int from = (int) ((t0 + x * msPerPx) * Analysis.COLUMNS_PER_SECOND / 1000f);
                int to = Math.max(from + 1, (int) (from + colsPerPx));
                if (to <= 0 || from >= cols) continue;
                if (three) {
                    NowPlayingScreen.bandPeaks(a.bands, Math.max(0, from), Math.min(cols, to), peaks);
                    NowPlayingScreen.bandColumn(c, ui, left + x, mid, half / a.bandsMax, peaks);
                    continue;
                }
                int best = -1, bestH = -1;
                for (int i = Math.max(0, from); i < Math.min(cols, to); i++) {
                    int hgt = NowPlayingScreen.height(a, i);
                    if (hgt > bestH) { bestH = hgt; best = i; }
                }
                if (best < 0 || bestH <= 0) continue;
                float amp = bestH / 31f * half;
                ui.rect(c, left + x, mid - amp, left + x + 1, mid + amp, colour ? NowPlayingScreen.colourOf(a.colour[best]) : NowPlayingScreen.blueOf(a, best));
            }
        }
        // beat grid: faint white on beats, red on downbeats (hidden beats past 8 bars); from 1 bar in,
        // 2 px lines with ticks top and bottom, as rekordbox marks its grid (design/index.html: drawDetail, close)
        boolean beats = bars <= 8, close = bars <= 1;
        int[] grid = a.beatMs;
        for (int i = grid.length == 0 ? 0 : Math.max(0, nearestBeat(grid, (int) t0) - 1); i < grid.length && grid[i] <= t0 + win; i++) {
            if (grid[i] < t0) continue;
            boolean down = a.beatInBar[i] == 1;
            if (!down && !beats) continue;
            float x = left + (grid[i] - t0) / msPerPx;
            if (close) {
                int col = down ? 0xFFFF483C : 0xBFFFFFFF;
                float t2 = ui.px(1), tk = ui.px(4), tl = ui.px(5);
                ui.rect(c, x - t2, waveTop, x + t2, top + h, col);
                triPaint.setColor(col);
                tri.reset(); tri.moveTo(x - tk, waveTop); tri.lineTo(x + tk, waveTop); tri.lineTo(x, waveTop + tl); tri.close(); c.drawPath(tri, triPaint);
                tri.reset(); tri.moveTo(x - tk, top + h); tri.lineTo(x + tk, top + h); tri.lineTo(x, top + h - tl); tri.close(); c.drawPath(tri, triPaint);
                continue;
            }
            ui.rect(c, x, waveTop, x + Math.max(1, ui.px(1)), top + h, down ? 0xBFFF483C : 0x29FFFFFF);
        }
        List<Cue> cueList = deck.cues();
        for (int ci = 0; ci < cueList.size(); ci++) { // index loop: no iterator per frame
            Cue cue = cueList.get(ci);
            if (cue.timeMs < t0 - 2000 || cue.timeMs > t0 + win + 1000) continue;
            float x = left + (cue.timeMs - t0) / msPerPx;
            cueMark(c, ui, cue, x, waveTop, top + h, cue.hot() ? top : top + h - ui.px(FLAG) - 1);
        }
        if (deck.player().looping()) {
            float lx = left + (deck.player().loopIn() - t0) / msPerPx, rx = left + (deck.player().loopOut() - t0) / msPerPx;
            if (rx > left && lx < left + w) {
                ui.rect(c, Math.max(left, lx), waveTop, Math.min(left + w, rx), top + h, LOOP_TINT);
                ui.rect(c, lx, waveTop, lx + ui.px(2), top + h, LOOP);
                ui.rect(c, rx - ui.px(2), waveTop, rx, top + h, LOOP);
            }
            ui.text(c, "LOOP", left + w - ui.px(6), top + ui.px(12), 12, LOOP, true, 0, 1);
        }
        ui.text(c, Prefs.ZOOM_LABELS[zoom], left + w - ui.px(6), top + h - ui.px(5), 12, 0x8CFFFFFF, true, 0, 1);
        if (label == null) { label = barCounter(a, pos); labelColor = 0x8CFFFFFF; }
        if (label != null) ui.text(c, label, left + ui.px(6), top + h - ui.px(5), 12, labelColor, true, 0, -1);
        float px = left + w * at;
        ui.rect(c, px - ui.px(1), top, px + ui.px(1), top + h, Ui.FG);
    }

    private void cueMark(Canvas c, Ui ui, Cue cue, float x, float lineTop, float lineBottom, float flagY) {
        ui.rect(c, x, lineTop, x + Math.max(1, ui.px(1)), lineBottom, (cue.color & 0x00FFFFFF) | 0x99000000);
        if (cue.hot()) ui.chip(c, cue.letter(), x, flagY, FLAG, cue.color);
        else {
            tri.reset();
            float s = ui.px(FLAG);
            tri.moveTo(x - s * 0.4f, flagY + s);
            tri.lineTo(x + s * 0.45f, flagY + s);
            tri.lineTo(x, flagY + s * 0.4f);
            tri.close();
            triPaint.setColor(cue.color);
            c.drawPath(tri, triPaint);
        }
    }
}
