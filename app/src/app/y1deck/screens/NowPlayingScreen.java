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
 * Centre opens Deck. The detail waveform is {@link DetailWave}, shared with the Cues and Grid pages.
 */
public final class NowPlayingScreen extends Screen {
    private static final float HEAD = 152, ART = 124, OVER = 64, FLAG = 19;
    private static final float OV_MEM = 8, OV_WAVE = 26, OV_TICK = 5;
    private static final int BLUE = 0xFF2E6BF6;
    private final DetailWave wave;

    private final Overview ov = new Overview();
    private final Rect src = new Rect(), dst = new Rect();
    // Text kept between frames, so drawing at 30 fps makes no garbage: on Android 4.2 the
    // collector's pauses would show as hitches in the waveform.
    private Track infoFor;
    private int infoNotation = -1, moreN, timeKey = Integer.MIN_VALUE;
    private String infoBpm, infoKey, timeText, tagMore;
    private Track tagsFor;
    private java.util.Set<String> tagsHidden;
    private java.util.List<app.y1deck.export.Tag> tags;

    public NowPlayingScreen(Deck deck) {
        super(deck);
        wave = new DetailWave(deck);
    }

    @Override public String title() { return "Now Playing"; }

    @Override public boolean animating() { return deck.playing() || wave.gliding(DetailWave.PLAYER_ZOOM); }
    @Override public long frameMs() { return 33; }
    @Override public boolean quietWheel() { return true; }

    @Override public void centre() {
        if (deck.track() != null) deck.push(new DeckScreen(deck));
    }

    /** The wheel scrubs by beats on the beat grid; spinning fast moves a bar, then 4 bars, a click. */
    @Override public boolean wheel(int dir) { return DetailWave.scrub(deck, dir); }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        Track t = deck.track();
        if (t == null) {
            ui.text(c, "Nothing loaded. Pick a track from a playlist.", w / 2, top + h / 2, 23, Ui.DIM, false, w - ui.px(40), 0);
            return;
        }
        Analysis a = deck.analysis();
        int pos = deck.positionMs(), dur = Math.max(1, deck.player().durationMs());
        float headB = top + ui.px(HEAD), overT = top + h - ui.px(OVER);

        drawHead(c, ui, t, pos, dur, top, w);
        wave.draw(c, ui, t, a, pos, DetailWave.PLAYER_ZOOM, 0, headB, w, overT - headB, null, 0);
        ui.rect(c, 0, overT, w, overT + 1, Ui.RULE);
        drawOverview(c, ui, a, pos, dur, overT, w);
    }

    /**
     * Big header, like the artwork panel in rekordbox's player: the cover at 124 px on
     * the left (ArtCache picks the larger _m file at this size), then title, artist with
     * the colour dot, and a row of time, BPM and key with My Tags stacked beside them.
     */
    private void drawHead(Canvas c, Ui ui, Track t, int pos, int dur, float top, float w) {
        float hh = ui.px(HEAD);
        ui.rect(c, 0, top, w, top + hh, Ui.HEAD);
        ui.rect(c, 0, top + hh - 1, w, top + hh, Ui.RULE);
        float size = ui.px(ART), x = ui.px(8), y = top + ui.px(14);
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
        ui.text(c, t.title, x, top + ui.px(36), ui.fit(t.title, 33, 25, true, max), Ui.FG, true, max, -1);
        float ax = x;
        if (t.color > 0) {
            ui.dot(c, x + ui.px(5), top + ui.px(59), ui.px(6), Ui.TRACK_COLORS[t.color]);
            ax += ui.px(18);
        }
        ui.text(c, t.artist, ax, top + ui.px(67), ui.fit(t.artist, 26, 21, false, max - (ax - x)), Ui.DIM, false, max - (ax - x), -1);

        int notation = deck.prefs.keyNotation();
        if (t != infoFor || notation != infoNotation) {
            infoFor = t;
            infoNotation = notation;
            infoKey = deck.keyLabel(t.key);
            infoBpm = String.format(java.util.Locale.ROOT, "%.1f", t.bpm());
        }
        float right = x + max, label = top + ui.px(106), value = top + ui.px(138), gap = ui.px(13);
        boolean remain = deck.prefs.timeMode() == Prefs.TIME_REMAINING, ten = dur >= 600_000;
        ui.text(c, remain ? "REMAIN" : "ELAPSED", x, label, 17, Ui.FAINT, true, 0, -1);
        int shown = (remain ? dur - pos : pos) / 100, key2 = remain ? -1 - shown : shown;
        if (key2 != timeKey) { timeKey = key2; timeText = remain ? "-" + Ui.time(dur - pos, true) : Ui.time(pos, true); }
        ui.text(c, timeText, x, value, VALUE, Ui.FG, true, 0, -1);
        // as wide as this track's longest time, so nothing beside it moves while it runs
        x += Math.max(ui.measure("ELAPSED", 17, true), ui.measure(remain ? (ten ? "-00:00.0" : "-0:00.0") : ten ? "00:00.0" : "0:00.0", VALUE, true)) + gap;
        ui.text(c, "BPM", x, label, 17, Ui.FAINT, true, 0, -1);
        ui.text(c, infoBpm, x, value, VALUE, Ui.FG, true, 0, -1);
        x += Math.max(ui.measure("BPM", 17, true), ui.measure(infoBpm, VALUE, true)) + gap;
        ui.text(c, "KEY", x, label, 17, Ui.FAINT, true, 0, -1);
        ui.text(c, infoKey, x, value, VALUE, Ui.FG, true, 0, -1);
        x += Math.max(ui.measure("KEY", 17, true), ui.measure(infoKey, VALUE, true)) + gap;
        drawTags(c, ui, t, x, top + ui.px(HEAD - 10), right - x);
    }

    private static final float VALUE = 31, CHIP_H = 21, CHIP_PAD = 6, CHIP_GAP = 3, CHIP_TEXT = 17;
    private static final int CHIPS = 3;

    /**
     * My Tags as grey chips, so they never read as another line of title or artist: stacked up from
     * {@code bottom}, at most three. With more tags, the last one says how many are left.
     */
    private void drawTags(Canvas c, Ui ui, Track t, float x, float bottom, float max) {
        if (t != tagsFor || deck.prefs.hiddenTags() != tagsHidden) { tagsFor = t; tagsHidden = deck.prefs.hiddenTags(); tags = deck.shownTags(t); }
        int n = tags.size(), shown = n > CHIPS ? CHIPS - 1 : n, rows = Math.min(n, CHIPS);
        if (n - shown != moreN) { moreN = n - shown; tagMore = "+" + moreN; }
        float h = ui.px(CHIP_H), y = bottom - rows * h - (rows - 1) * ui.px(CHIP_GAP), pad = ui.px(CHIP_PAD);
        for (int i = 0; i < rows; i++) {
            String name = i < shown ? tags.get(i).name : tagMore;
            float size = ui.fit(name, CHIP_TEXT, 14, true, max - 2 * pad), tw = Math.min(ui.measure(name, size, true), max - 2 * pad);
            ui.round(c, x, y, x + tw + 2 * pad, y + h, ui.px(2), 0xFF333333);
            ui.text(c, name, x + pad, ui.baseline(y, h, size), size, Ui.FG, true, max - 2 * pad, -1);
            y += h + ui.px(CHIP_GAP);
        }
    }

    // 3-band colours, as on rekordbox and CDJ-3000: low blue behind, mid amber, high white in front
    static final int LOW = 0xFF2053D9, MID = 0xFFF2AA3C, HIGH = 0xFFFFFFFF;
    private final int[] peaks = new int[3];

    /** Loudest mid, high and low over columns [from, to) of a PWV6/PWV7 array. */
    static void bandPeaks(byte[] v, int from, int to, int[] out) {
        out[0] = out[1] = out[2] = 0;
        for (int i = from; i < to; i++) {
            int e = i * 3;
            out[0] = Math.max(out[0], v[e] & 255);
            out[1] = Math.max(out[1], v[e + 1] & 255);
            out[2] = Math.max(out[2], v[e + 2] & 255);
        }
    }

    static void bandColumn(Canvas c, Ui ui, float x, float mid, float scale, int[] p) {
        float lo = p[2] * scale, md = p[0] * scale, hi = p[1] * scale;
        if (lo > 0) ui.rect(c, x, mid - lo, x + 1, mid + lo, LOW);
        if (md > 0) ui.rect(c, x, mid - md, x + 1, mid + md, MID);
        if (hi > 0) ui.rect(c, x, mid - hi, x + 1, mid + hi, HIGH);
    }

    /** True when the column holds any sound: a colour or brightness even where the height is 0. */
    static boolean lit(Analysis a, int i) {
        return a.colour != null ? (a.colour[i] & 0xFF80) != 0 : (a.mono[i] & 0xFF) != 0;
    }

    static int height(Analysis a, int i) {
        return a.colour != null ? (a.colour[i] >> 2) & 31 : a.mono[i] & 31;
    }

    /** PWV5 rrrgggbbbhhhhh00, channels scaled up from 3 bits as CDJs do. */
    static int colourOf(short word) {
        int r = (word >> 13) & 7, g = (word >> 10) & 7, b = (word >> 7) & 7;
        return 0xFF000000 | (r * 255 / 7) << 16 | (g * 255 / 7) << 8 | (b * 255 / 7);
    }

    /** Blue waveform, whiter where the mono detail says the column is bright. */
    static int blueOf(Analysis a, int i) {
        int white = a.mono != null && i < a.mono.length ? (a.mono[i] >> 5) & 7 : 2;
        return mix(BLUE, 0xFFFFFFFF, white / 7f * 0.65f);
    }

    static int mix(int a, int b, float t) {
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
        ov.build(deck, a, (int) ow, (int) waveH);
        Bitmap overview = ov.colour, overviewGrey = ov.grey;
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
        if (deck.player().looping()) {
            float lx = left + ow * (deck.player().loopIn() / (float) dur), rx = left + ow * (deck.player().loopOut() / (float) dur);
            ui.rect(c, lx, waveY, Math.max(lx + ui.px(2), rx), waveY + waveH, 0x80F59331);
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

}
