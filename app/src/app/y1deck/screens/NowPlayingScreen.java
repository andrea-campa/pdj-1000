package app.y1deck.screens;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;

import java.util.List;

import app.y1deck.Deck;
import app.y1deck.Prefs;
import app.y1deck.export.Analysis;
import app.y1deck.export.Cue;
import app.y1deck.export.Track;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/**
 * The player: a header with the cover art, title, My Tags, time, BPM and key; the detail
 * waveform (zoomable, beat grid, cue flags); and a CDJ-style overview. The overview is drawn once into a bitmap per track;
 * each frame only redraws the detail and moves the playhead, about 30 times a second
 * while playing and not at all while paused.
 */
public final class NowPlayingScreen extends Screen {
    private static final float HEAD = 140, ART = 124, OVER = 58, FLAG = 13;
    private static final float OV_MEM = 8, OV_WAVE = 26, OV_TICK = 5;
    private static final int BLUE = 0xFF2E6BF6;

    // overview cache
    private Bitmap overview, overviewGrey;
    private String overviewKey;
    private final Rect src = new Rect(), dst = new Rect();
    // Text kept between frames, so drawing at 30 fps makes no garbage: on Android 4.2 the
    // collector's pauses would show as hitches in the waveform.
    private Analysis barsFor;
    private int[] barOf;
    private int barBeat = -2;
    private String barText;
    private Track infoFor;
    private int infoNotation = -1, infoTags, timeKey = Integer.MIN_VALUE;
    private String infoBpm, infoKey, timeText, tagMore;
    private int tagFit;
    private float tagMax = -1;

    public NowPlayingScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Now Playing"; }

    @Override public boolean animating() { return deck.playing(); }
    @Override public long frameMs() { return 33; }
    @Override public boolean zoomable() { return true; }

    @Override public boolean zoom(int dirIn) {
        int z = Math.max(0, Math.min(Prefs.ZOOM_BARS.length - 1, deck.prefs.zoom() - dirIn));
        if (z == deck.prefs.zoom()) return false;
        deck.prefs.zoom(z);
        return true;
    }

    @Override public void centre() {
        Track t = deck.track();
        if (t != null) deck.push(new TrackInfoScreen(deck, t));
    }

    /** The wheel scrubs by beats on the beat grid; spinning fast moves by bars. */
    @Override public boolean wheel(int dir) {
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

    /**
     * "BAR 12.3": the bar and beat the playhead is in, counting downbeats from the grid,
     * or null without a grid. Same label as barCounter() in design/index.html.
     */
    private String barCounter(Analysis a, int pos) {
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

    static int nearestBeat(int[] beats, int ms) {
        int lo = 0, hi = beats.length - 1;
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (beats[m] < ms) lo = m + 1; else hi = m;
        }
        return lo > 0 && ms - beats[lo - 1] < beats[lo] - ms ? lo - 1 : lo;
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        Track t = deck.track();
        if (t == null) {
            ui.text(c, "Nothing loaded. Pick a track from a playlist.", w / 2, top + h / 2, 19, Ui.DIM, false, w - ui.px(40), 0);
            return;
        }
        Analysis a = deck.analysis();
        int pos = deck.positionMs(), dur = Math.max(1, deck.player().durationMs());
        float headB = top + ui.px(HEAD), overT = top + h - ui.px(OVER);

        drawHead(c, ui, t, pos, dur, top, w);
        drawDetail(c, ui, t, a, pos, 0, headB, w, overT - headB);
        ui.rect(c, 0, overT, w, overT + 1, Ui.RULE);
        drawOverview(c, ui, a, pos, dur, overT, w);
    }

    /**
     * Big header, like the artwork panel in rekordbox's player: the cover at 124 px on
     * the left (ArtCache picks the larger _m file at this size), then title, artist with
     * the colour dot, My Tags, and time, BPM and key. Same layout as .np-head in
     * design/index.html.
     */
    private void drawHead(Canvas c, Ui ui, Track t, int pos, int dur, float top, float w) {
        float hh = ui.px(HEAD);
        ui.rect(c, 0, top, w, top + hh, Ui.HEAD);
        ui.rect(c, 0, top + hh - 1, w, top + hh, Ui.RULE);
        float size = ui.px(ART), x = ui.px(8), y = top + ui.px(8);
        Bitmap art = deck.artSource.art(t, size);
        if (art != null) {
            src.set(0, 0, art.getWidth(), art.getHeight());
            dst.set((int) x, (int) y, (int) (x + size), (int) (y + size));
            c.drawBitmap(art, src, dst, null);
        } else {
            ui.round(c, x, y, x + size, y + size, ui.px(2), 0xFF2A2A2A);
            ui.icon(c, "note", x + size / 2 - ui.px(23), y + size / 2 - ui.px(23), 46, 0xFF5E5E5E);
        }
        x += size + ui.px(12);
        float max = w - x - ui.px(16);
        ui.text(c, t.title, x, top + ui.px(30), 22, Ui.FG, true, max, -1);
        float ax = x;
        if (t.color > 0) {
            ui.dot(c, x + ui.px(5), top + ui.px(46), ui.px(5), Ui.TRACK_COLORS[t.color]);
            ax += ui.px(16);
        }
        ui.text(c, t.artist, ax, top + ui.px(52), 18, Ui.DIM, false, max - (ax - x), -1);

        int notation = deck.prefs.keyNotation(), tagsHash = 1;
        for (int i = 0; i < t.tags.size(); i++) tagsHash = 31 * tagsHash + System.identityHashCode(t.tags.get(i));
        if (t != infoFor || notation != infoNotation || tagsHash != infoTags || max != tagMax) {
            infoFor = t;
            infoNotation = notation;
            infoTags = tagsHash;
            tagMax = max;
            infoKey = deck.keyLabel(t.key);
            infoBpm = String.format(java.util.Locale.ROOT, "%.1f", t.bpm());
            layoutTags(ui, t, max);
        }
        drawTags(c, ui, t, x, top + ui.px(59));

        float label = top + ui.px(96), value = top + ui.px(129);
        boolean remain = deck.prefs.timeMode() == Prefs.TIME_REMAINING;
        ui.text(c, remain ? "REMAIN" : "ELAPSED", x, label, 13, Ui.FAINT, true, 0, -1);
        int shown = (remain ? dur - pos : pos) / 100, key2 = remain ? -1 - shown : shown;
        if (key2 != timeKey) { timeKey = key2; timeText = remain ? "-" + Ui.time(dur - pos, true) : Ui.time(pos, true); }
        ui.text(c, timeText, x, value, 30, Ui.FG, true, 0, -1);
        x += ui.px(134 + 16);
        ui.text(c, "BPM", x, label, 13, Ui.FAINT, true, 0, -1);
        ui.text(c, infoBpm, x, value, 28, Ui.FG, true, 0, -1);
        x += Math.max(ui.measure("BPM", 13, true), ui.measure(infoBpm, 28, true)) + ui.px(16);
        ui.text(c, "KEY", x, label, 13, Ui.FAINT, true, 0, -1);
        ui.text(c, infoKey, x, value, 28, Ui.FG, true, 0, -1);
    }

    private static final float CHIP_H = 20, CHIP_PAD = 6, CHIP_GAP = 4, CHIP_TEXT = 14;

    private float chipW(Ui ui, String name) { return ui.measure(name, CHIP_TEXT, true) + 2 * ui.px(CHIP_PAD); }

    /**
     * How many My Tag chips fit in the width; the rest become "+N", dropping the last
     * first. Worked out once per track, not every frame. Same rule as fitTags() in
     * design/index.html.
     */
    private void layoutTags(Ui ui, Track t, float max) {
        int n = t.tags.size();
        tagFit = n;
        tagMore = null;
        float used = 0;
        for (int i = 0; i < n; i++) used += (i > 0 ? ui.px(CHIP_GAP) : 0) + chipW(ui, t.tags.get(i).name);
        while (tagFit > 0 && used > max) {
            tagFit--;
            used -= chipW(ui, t.tags.get(tagFit).name) + (tagFit > 0 ? ui.px(CHIP_GAP) : 0);
            tagMore = "+" + (n - tagFit);
            float moreW = ui.measure(tagMore, CHIP_TEXT, true) + (tagFit > 0 ? ui.px(CHIP_GAP) : 0);
            if (used + moreW <= max) break;
        }
    }

    /** My Tags as grey chips, so they never read as another line of title or artist. */
    private void drawTags(Canvas c, Ui ui, Track t, float x, float y) {
        float h = ui.px(CHIP_H), base = y + ui.px(16);
        if (t.tags.isEmpty()) { ui.text(c, "No My Tags", x, base, CHIP_TEXT, Ui.FAINT, true, 0, -1); return; }
        for (int i = 0; i < tagFit; i++) {
            String name = t.tags.get(i).name;
            float cw = chipW(ui, name);
            ui.round(c, x, y, x + cw, y + h, ui.px(2), 0xFF333333);
            ui.text(c, name, x + ui.px(CHIP_PAD), base, CHIP_TEXT, Ui.FG, true, 0, -1);
            x += cw + ui.px(CHIP_GAP);
        }
        if (tagMore != null) ui.text(c, tagMore, x, base, CHIP_TEXT, Ui.FAINT, true, 0, -1);
    }

    private void drawDetail(Canvas c, Ui ui, Track t, Analysis a, int pos, float left, float top, float w, float h) {
        ui.rect(c, left, top, left + w, top + h, Ui.WAVE_BG);
        boolean three = deck.prefs.waveform() == Prefs.WAVE_3BAND && a.bands != null;
        int cols = three ? a.bandColumns() : a.detailColumns();
        float flag = ui.px(15), waveTop = top + flag, mid = waveTop + (h - flag) / 2, half = (h - flag) / 2 - ui.px(3);
        float beat = 60000f / (t.bpm() > 0 ? t.bpm() : 120f);
        int bars = Prefs.ZOOM_BARS[deck.prefs.zoom()];
        float at = Prefs.PLAYHEAD[deck.prefs.playhead()];
        float win = bars * 4 * beat, msPerPx = win / w, t0 = pos - win * at;
        if (cols == 0) {
            if (a != Analysis.EMPTY || deck.analysis() != Analysis.EMPTY) ui.text(c, "No waveform for this track", w / 2, mid, 17, Ui.FAINT, false, 0, 0);
        } else {
            ui.rect(c, left, mid, left + w, mid + 1, 0x0DFFFFFF);
            boolean colour = deck.prefs.waveform() == Prefs.WAVE_COLOUR && a.colour != null;
            float colsPerPx = msPerPx * Analysis.COLUMNS_PER_SECOND / 1000f;
            for (int x = 0; x < (int) w; x++) {
                int from = (int) ((t0 + x * msPerPx) * Analysis.COLUMNS_PER_SECOND / 1000f);
                int to = Math.max(from + 1, (int) (from + colsPerPx));
                if (to <= 0 || from >= cols) continue;
                if (three) {
                    bandPeaks(a.bands, Math.max(0, from), Math.min(cols, to), peaks);
                    bandColumn(c, ui, left + x, mid, half / a.bandsMax, peaks);
                    continue;
                }
                int best = -1, bestH = -1;
                for (int i = Math.max(0, from); i < Math.min(cols, to); i++) {
                    int hgt = height(a, i);
                    if (hgt > bestH) { bestH = hgt; best = i; }
                }
                if (best < 0 || bestH <= 0) continue;
                float amp = bestH / 31f * half;
                ui.rect(c, left + x, mid - amp, left + x + 1, mid + amp, colour ? colourOf(a.colour[best]) : blueOf(a, best));
            }
        }
        // beat grid: faint white on beats, red on downbeats (hidden beats past 8 bars)
        boolean beats = bars <= 8;
        int[] grid = a.beatMs;
        for (int i = grid.length == 0 ? 0 : Math.max(0, nearestBeat(grid, (int) t0) - 1); i < grid.length && grid[i] <= t0 + win; i++) {
            if (grid[i] < t0) continue;
            boolean down = a.beatInBar[i] == 1;
            if (!down && !beats) continue;
            float x = left + (grid[i] - t0) / msPerPx;
            ui.rect(c, x, waveTop, x + Math.max(1, ui.px(1)), top + h, down ? 0xBFFF483C : 0x29FFFFFF);
        }
        List<Cue> cueList = deck.cues();
        for (int ci = 0; ci < cueList.size(); ci++) { // index loop: no iterator per frame
            Cue cue = cueList.get(ci);
            if (cue.timeMs < t0 - 2000 || cue.timeMs > t0 + win + 1000) continue;
            float x = left + (cue.timeMs - t0) / msPerPx;
            cueMark(c, ui, cue, x, waveTop, top + h, cue.hot() ? top : top + h - ui.px(FLAG) - 1);
        }
        ui.text(c, bars + " BARS", left + w - ui.px(6), top + h - ui.px(5), 12, 0x8CFFFFFF, true, 0, 1);
        String counter = barCounter(a, pos);
        if (counter != null) ui.text(c, counter, left + ui.px(6), top + h - ui.px(5), 12, 0x8CFFFFFF, true, 0, -1);
        float px = left + w * at;
        ui.rect(c, px - ui.px(1), top, px + ui.px(1), top + h, Ui.FG);
    }

    // 3-band colours, as on rekordbox and CDJ-3000: low blue behind, mid amber, high white in front
    private static final int LOW = 0xFF2053D9, MID = 0xFFF2AA3C, HIGH = 0xFFFFFFFF;
    private final int[] peaks = new int[3];

    /** Loudest mid, high and low over columns [from, to) of a PWV6/PWV7 array. */
    private static void bandPeaks(byte[] v, int from, int to, int[] out) {
        out[0] = out[1] = out[2] = 0;
        for (int i = from; i < to; i++) {
            int e = i * 3;
            out[0] = Math.max(out[0], v[e] & 255);
            out[1] = Math.max(out[1], v[e + 1] & 255);
            out[2] = Math.max(out[2], v[e + 2] & 255);
        }
    }

    private static void bandColumn(Canvas c, Ui ui, float x, float mid, float scale, int[] p) {
        float lo = p[2] * scale, md = p[0] * scale, hi = p[1] * scale;
        if (lo > 0) ui.rect(c, x, mid - lo, x + 1, mid + lo, LOW);
        if (md > 0) ui.rect(c, x, mid - md, x + 1, mid + md, MID);
        if (hi > 0) ui.rect(c, x, mid - hi, x + 1, mid + hi, HIGH);
    }

    private static int height(Analysis a, int i) {
        return a.colour != null ? (a.colour[i] >> 2) & 31 : a.mono[i] & 31;
    }

    /** PWV5 rrrgggbbbhhhhh00, channels scaled up from 3 bits as CDJs do. */
    private static int colourOf(short word) {
        int r = (word >> 13) & 7, g = (word >> 10) & 7, b = (word >> 7) & 7;
        return 0xFF000000 | (r * 255 / 7) << 16 | (g * 255 / 7) << 8 | (b * 255 / 7);
    }

    /** Blue waveform, whiter where the mono detail says the column is bright. */
    private static int blueOf(Analysis a, int i) {
        int white = a.mono != null && i < a.mono.length ? (a.mono[i] >> 5) & 7 : 2;
        return mix(BLUE, 0xFFFFFFFF, white / 7f * 0.65f);
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    /** CDJ layout: memory cues as red triangles above, waveform, a tick each minute, lettered hot cues below. */
    private void drawOverview(Canvas c, Ui ui, Analysis a, int pos, int dur, float top, float w) {
        ui.rect(c, 0, top, w, top + ui.px(OVER), Ui.WAVE_BG);
        float left = ui.px(10), ow = w - 2 * left, y0 = top + ui.px(6);
        float waveY = y0 + ui.px(OV_MEM), waveH = ui.px(OV_WAVE), tickY = waveY + waveH, hotY = tickY + ui.px(OV_TICK);
        buildOverview(a, (int) ow, (int) waveH);
        float playX = left + ow * Math.min(1, pos / (float) dur);
        if (overview != null) {
            c.drawBitmap(overview, left, waveY, null);
            int played = (int) (playX - left);
            if (played > 0) {
                src.set(0, 0, Math.min(played, overviewGrey.getWidth()), overviewGrey.getHeight());
                dst.set((int) left, (int) waveY, (int) left + src.width(), (int) waveY + src.height());
                c.drawBitmap(overviewGrey, src, dst, null);
            }
        }
        for (int m = 1; m * 60000 < dur; m++) {
            float x = left + ow * (m * 60000f / dur);
            ui.rect(c, x, tickY + ui.px(1), x + Math.max(1, ui.px(1)), tickY + ui.px(4), 0x66FFFFFF);
        }
        List<Cue> cueList = deck.cues();
        for (int ci = 0; ci < cueList.size(); ci++) { // index loop: no iterator per frame
            Cue cue = cueList.get(ci);
            float x = left + ow * (cue.timeMs / (float) dur);
            if (cue.hot()) {
                float s = ui.px(FLAG), fx = Math.max(left, Math.min(left + ow - s, x - s / 2));
                ui.chip(c, cue.letter(), fx, hotY, FLAG, cue.color);
            } else {
                triangle(c, ui, x, y0, ui.px(OV_MEM) - 1, cue.color);
            }
        }
        ui.rect(c, playX - ui.px(1), waveY, playX + ui.px(1), waveY + waveH + ui.px(2), Ui.FG);
        triangle(c, ui, playX, y0, ui.px(OV_MEM) - 1, Ui.FG);
    }

    private final android.graphics.Path tri = new android.graphics.Path();
    private final android.graphics.Paint triPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    private void triangle(Canvas c, Ui ui, float x, float top, float h, int color) {
        tri.reset();
        tri.moveTo(x - h * 0.65f, top);
        tri.lineTo(x + h * 0.65f, top);
        tri.lineTo(x, top + h);
        tri.close();
        triPaint.setColor(color);
        c.drawPath(tri, triPaint);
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

    /** Downsamples the detail (or the 400-column preview) into colour and grey bitmaps, once per track and size. */
    private void buildOverview(Analysis a, int w, int h) {
        Track t = deck.track();
        String key = (t == null ? "" : t.filePath) + "|" + deck.prefs.waveform() + "|" + w + "x" + h + "|" + System.identityHashCode(a);
        if (key.equals(overviewKey)) return;
        overviewKey = key;
        overview = overviewGrey = null;
        int cols = a.detailColumns(), pre = a.preview == null ? 0 : a.preview.length;
        if ((cols == 0 && pre == 0 && a.bandPreview == null) || w <= 0 || h <= 0) return;
        int[] colourPx = new int[w * h], greyPx = new int[w * h];
        if (deck.prefs.waveform() == Prefs.WAVE_3BAND && a.bandPreview != null) {
            bandOverview(a, w, h, colourPx, greyPx);
            overview = Bitmap.createBitmap(colourPx, w, h, Bitmap.Config.ARGB_8888);
            overviewGrey = Bitmap.createBitmap(greyPx, w, h, Bitmap.Config.ARGB_8888);
            return;
        }
        if (cols == 0 && pre == 0) return;
        boolean colour = deck.prefs.waveform() == Prefs.WAVE_COLOUR && a.colour != null;
        for (int x = 0; x < w; x++) {
            float hgt;
            int col;
            if (cols > 0) {
                int from = (int) ((long) x * cols / w), to = Math.max(from + 1, (int) ((long) (x + 1) * cols / w));
                long sum = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int i = from; i < Math.min(to, cols); i++, n++) {
                    int hh = height(a, i);
                    sum += hh;
                    if (colour) {
                        int cc = colourOf(a.colour[i]);
                        r += ((cc >> 16) & 255) * hh; g += ((cc >> 8) & 255) * hh; b += (cc & 255) * hh;
                    }
                }
                hgt = n == 0 ? 0 : Math.min(1f, sum / (float) n / 31f * 1.35f);
                col = colour && sum > 0 ? 0xFF000000 | (int) (r / sum) << 16 | (int) (g / sum) << 8 | (int) (b / sum) : blueOf(a, Math.min(cols - 1, from));
            } else {
                int v = a.preview[Math.min(pre - 1, x * pre / w)] & 255;
                hgt = (v & 31) / 31f;
                col = mix(BLUE, 0xFFFFFFFF, ((v >> 5) & 7) / 7f * 0.65f);
            }
            int half = Math.round(hgt * (h / 2f)), mid = h / 2;
            for (int y = Math.max(0, mid - half); y < Math.min(h, mid + Math.max(1, half)); y++) {
                colourPx[y * w + x] = col;
                greyPx[y * w + x] = 0xFF4E4E4E;
            }
        }
        overview = Bitmap.createBitmap(colourPx, w, h, Bitmap.Config.ARGB_8888);
        overviewGrey = Bitmap.createBitmap(greyPx, w, h, Bitmap.Config.ARGB_8888);
    }

    /** PWV6 into the overview bitmaps: each band a centred bar, low outermost. */
    private void bandOverview(Analysis a, int w, int h, int[] colourPx, int[] greyPx) {
        int n = a.bandPreview.length / 3, mid = h / 2;
        float scale = (h / 2f) / a.bandPreviewMax;
        for (int x = 0; x < w; x++) {
            int from = (int) ((long) x * n / w), to = Math.max(from + 1, (int) ((long) (x + 1) * n / w));
            bandPeaks(a.bandPreview, from, Math.min(n, to), peaks);
            int[] heights = { peaks[2], peaks[0], peaks[1] }, colours = { LOW, MID, HIGH };
            for (int k = 0; k < 3; k++) {
                int half = Math.round(heights[k] * scale);
                if (half <= 0) continue;
                for (int y = Math.max(0, mid - half); y < Math.min(h, mid + half); y++) {
                    colourPx[y * w + x] = colours[k];
                    greyPx[y * w + x] = 0xFF4E4E4E;
                }
            }
        }
    }
}
