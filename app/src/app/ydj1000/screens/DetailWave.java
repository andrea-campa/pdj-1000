package app.ydj1000.screens;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.Prefs;
import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Ui;

/**
 * The zoomable detail waveform around the playhead: beat grid (faint white beats, red bar lines),
 * cue flags, the active loop, the zoom level and a bar counter. Now Playing, the Cues page and
 * the Grid page draw it; each keeps its own, so the text it keeps between frames stays per screen.
 *
 */
final class DetailWave {
    private static final float FLAG = 19;
    /** The active loop: a tint over the looped part and lines at its ends. */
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

    // Gliding. A seek with the wheel, or a zoom, moves the view over a few frames instead of jumping: half the way
    // every GLIDE_HALF_MS. Every other jump snaps: cues (Prev/Next, the pads, the cue list), loops going back, a new track. Only the picture glides; time, bar counter and the
    // zoom label show the new value at once. Playing on moves the view as before, so the playhead never lags.
    private static final float GLIDE_HALF_MS = 35;
    /** Jumps further than this (another track, a far cue) do not glide. */
    private static final int GLIDE_MAX_MS = 20000;
    /** Smaller differences from where playing would be are the player's own jitter, not a seek. */
    private static final int GLIDE_MIN_MS = 40;
    private float glideOff, shownBars = -1;
    private int glideLast = -1, glideSeen;
    private long glideAt;
    /** Counts wheel seeks (scrub, fineScrub): only a jump made by one of these glides. */
    private static int wheelSeeks;

    /** The position to centre the view on: {@code pos} plus what is left of the last seek's glide. */
    private int glidePos(int pos) {
        long now = android.os.SystemClock.uptimeMillis();
        if (glideLast >= 0) {
            long dt = now - glideAt;
            int jump = pos - glideLast - (deck.playing() ? (int) dt : 0);
            boolean wheel = wheelSeeks != glideSeen;
            if (Math.abs(jump) > GLIDE_MIN_MS) glideOff = wheel ? glideOff - jump : 0; // anything else lands at once
            glideOff *= (float) Math.pow(0.5, dt / GLIDE_HALF_MS);
            if (Math.abs(glideOff) < 1 || Math.abs(glideOff) > GLIDE_MAX_MS) glideOff = 0;
        }
        glideLast = pos;
        glideAt = now;
        glideSeen = wheelSeeks;
        return pos + Math.round(glideOff);
    }

    /** The bars across the view, easing towards {@code target} on a log scale so each zoom step feels the same. */
    private float glideBars(float target, long dt) {
        if (shownBars <= 0) shownBars = target;
        double k = Math.pow(0.5, dt / GLIDE_HALF_MS);
        shownBars = (float) Math.exp(Math.log(target) + (Math.log(shownBars) - Math.log(target)) * k);
        if (Math.abs(shownBars / target - 1) < 0.01f) shownBars = target;
        return shownBars;
    }

    /** True while a seek or zoom is still gliding: the screen needs frames even when paused. */
    boolean gliding(int zoom) { return glideOff != 0 || shownBars > 0 && shownBars != Prefs.ZOOM_BARS[zoom]; }

    /** Zoom shared by every screen with this waveform (Prefs.zoom). Returns false at 1 beat or 32 bars. */
    static boolean zoom(Deck deck, int dirIn) {
        int z = Math.max(0, Math.min(Prefs.ZOOM_BARS.length - 1, deck.prefs.zoom() - dirIn));
        if (z == deck.prefs.zoom()) return false;
        deck.prefs.zoom(z);
        deck.redraw(); // paused, nothing else redraws the page, and the view stayed on the old zoom
        return true;
    }

    /** Beats a wheel click scrubs: 1, then 1 bar spinning fast, then 4 bars spinning on. */
    private static final int[] SCRUB_BEATS = { 1, 4, 16 };

    static boolean scrub(Deck deck, int dir) {
        Track t = deck.track();
        if (t == null) return false;
        int step = SCRUB_BEATS[deck.accel() - 1], pos = deck.positionMs();
        Analysis a = deck.analysis();
        if (a.beatMs.length == 0) {
            int to = Math.max(0, Math.min(deck.player().durationMs() - 50, pos + dir * step * 500));
            if (to == pos) return false;
            wheelSeeks++;
            deck.player().seek(to);
            return true;
        }
        int n = a.beatMs.length, target;
        if (dir > 0 && pos < a.beatMs[0]) target = 0; // before the first beat: forward goes to it
        else if (dir < 0 && pos > a.beatMs[n - 1]) target = n - 1; // past the last: back goes to it
        else target = nearestBeat(a.beatMs, pos) + dir * step;
        if (target < 0) {
            if (pos <= 0) return false; // already at the start
            if (pos < a.beatMs[0]) { // before the first beat: back to the track start
                wheelSeeks++;
                deck.player().seek(0);
                return true;
            }
            target = 0;
        } else if (target >= n) {
            if (pos >= a.beatMs[n - 1]) return false; // already at the end
            target = n - 1;
        }
        if (Math.abs(a.beatMs[target] - pos) < 5) return false;
        wheelSeeks++;
        deck.player().seek(a.beatMs[target]); // the bar counter on the waveform shows where it landed
        return true;
    }

    /** The time the waveform spans now, in ms. */
    static float window(Deck deck) {
        Track t = deck.track();
        float beat = 60000f / (t != null && t.bpm() > 0 ? t.bpm() : 120f);
        return Prefs.ZOOM_BARS[deck.prefs.zoom()] * 4 * beat;
    }

    /** Fine steps for the playhead button: a 200th of the waveform, 8 times that spinning fast. */
    static boolean fineScrub(Deck deck, int dir) {
        if (deck.track() == null) return false;
        int pos = deck.positionMs(), step = Math.max(1, Math.round(window(deck) / 200 * (deck.accel() > 1 ? 8 : 1)));
        int to = Math.max(0, Math.min(deck.player().durationMs() - 50, pos + dir * step));
        if (to == pos) return false;
        wheelSeeks++;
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
     * or null without a grid.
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

    /** Now Playing always shows 2 bars; only Cues & Loops and Beat Grid zoom. */
    static final int PLAYER_ZOOM = 3;

    /**
     * Draws the waveform. {@code zoom} indexes Prefs.ZOOM_BARS: PLAYER_ZOOM on Now Playing, the zoom
     * setting on the wave pages. {@code label}, when not null, takes the bar counter's place bottom
     * left; {@code showZoom} puts the zoom label bottom right, and without it the rating goes there.
     */
    void draw(Canvas c, Ui ui, Track t, Analysis a, int pos, int zoom, float left, float top, float w, float h, String label, int labelColor, boolean showZoom) {
        ui.rect(c, left, top, left + w, top + h, Ui.WAVE_BG);
        boolean three = deck.prefs.waveform() == Prefs.WAVE_3BAND && a.bands != null;
        int cols = three ? a.bandColumns() : a.detailColumns();
        float flag = ui.px(21), waveTop = top + flag, mid = waveTop + (h - flag) / 2, half = (h - flag) / 2 - ui.px(3);
        float beat = 60000f / (t.bpm() > 0 ? t.bpm() : 120f);
        long dt = glideAt == 0 ? 0 : android.os.SystemClock.uptimeMillis() - glideAt;
        float bars = Prefs.ZOOM_BARS[zoom], shown = glideBars(bars, dt);
        float at = Prefs.PLAYHEAD[deck.prefs.playhead()];
        float win = shown * 4 * beat, msPerPx = win / w, t0 = glidePos(pos) - win * at;
        if (cols == 0) {
            if (a != Analysis.EMPTY || deck.analysis() != Analysis.EMPTY) ui.text(c, "No waveform for this track", left + w / 2, mid, 22, Ui.FAINT, false, 0, 0);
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
                int best = -1, bestH = -1, lit = -1;
                for (int i = Math.max(0, from); i < Math.min(cols, to); i++) {
                    int hgt = NowPlayingScreen.height(a, i);
                    if (hgt > bestH) { bestH = hgt; best = i; }
                    if (lit < 0 && NowPlayingScreen.lit(a, i)) lit = i;
                }
                if (best < 0) continue;
                // rekordbox stores quiet stretches with height 0 but a colour; CDJs still draw them as a thin line,
                // and anything with a height gets at least that much
                if (bestH <= 0) { if (lit < 0) continue; best = lit; }
                float amp = Math.max(ui.px(1), bestH / 31f * half);
                ui.rect(c, left + x, mid - amp, left + x + 1, mid + amp, colour ? NowPlayingScreen.colourOf(a.colour[best]) : NowPlayingScreen.blueOf(a, best));
            }
        }
        // beat grid: faint white on beats, red on downbeats (hidden beats past 8 bars); from 1 bar in,
        // 2 px lines with ticks top and bottom, as rekordbox marks its grid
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
            plate(c, ui, "LOOP", left + w - ui.px(4), top + ui.px(23), LOOP, 1);
        }
        if (showZoom) plate(c, ui, Prefs.ZOOM_LABELS[zoom], left + w - ui.px(4), top + h - ui.px(4), Ui.DIM, 1);
        else if (t.rating > 0) rating(c, ui, t.rating, left + w - ui.px(4), top + h - ui.px(4));
        if (label == null) { label = barCounter(a, pos); labelColor = Ui.DIM; }
        if (label != null) plate(c, ui, label, left + ui.px(4), top + h - ui.px(4), labelColor, -1);
        float px = left + w * at;
        ui.rect(c, px - ui.px(1), top, px + ui.px(1), top + h, Ui.FG);
    }

    /** A small label on a dark plate, so it stays readable on any waveform colour. align: -1 x is its left edge, 1 its right. */
    private static void plate(Canvas c, Ui ui, String s, float x, float bottom, int color, int align) {
        float tw = ui.measure(s, 17, true) + ui.px(10), h = ui.px(21), l = align < 0 ? x : x - tw;
        ui.round(c, l, bottom - h, l + tw, bottom, ui.px(2), Ui.PLATE);
        ui.text(c, s, l + ui.px(5), ui.baseline(bottom - h, h, 17), 17, color, true, 0, -1);
    }

    /** The rating as five stars on the same kind of plate, where the pages that zoom show the zoom. */
    private static void rating(Canvas c, Ui ui, int rating, float right, float bottom) {
        float size = 17, step = ui.measure("★", size, false) + ui.px(2), h = ui.px(21);
        float tw = 5 * step + ui.px(10), l = right - tw;
        ui.round(c, l, bottom - h, l + tw, bottom, ui.px(2), Ui.PLATE);
        ui.stars(c, rating, l + ui.px(5), ui.baseline(bottom - h, h, size), size);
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
