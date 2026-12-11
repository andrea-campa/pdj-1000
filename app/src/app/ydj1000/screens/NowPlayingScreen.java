package app.ydj1000.screens;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;

import java.util.List;

import app.ydj1000.Deck;
import app.ydj1000.Prefs;
import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * The player: a header with the cover art, title, My Tags, time, BPM and key; the detail
 * waveform (zoomable, beat grid, cue flags); and a CDJ-style overview. The overview is drawn once into a bitmap per track;
 * each frame only redraws the detail and moves the playhead, about 30 times a second
 * while playing and not at all while paused.
 * Centre opens Deck. The detail waveform is {@link DetailWave}, shared with the Cues and Grid pages.
 */
public final class NowPlayingScreen extends Screen {
    private static final float HEAD = 152, OVER = 64, FLAG = 19;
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
    private java.util.List<app.ydj1000.export.Tag> tags;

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
        wave.draw(c, ui, t, a, pos, DetailWave.PLAYER_ZOOM, 0, headB, w, overT - headB, null, 0, false);
        ui.rect(c, 0, overT, w, overT + 1, Ui.RULE);
        drawOverview(c, ui, a, pos, dur, overT, w);
    }

    /**
     * Big header, like the artwork panel in rekordbox's player: the cover with an even margin all
     * round it (ArtCache picks the larger _m file at this size), then title, artist with the colour
     * dot, and a row of time, BPM and key with My Tags beside them.
     */
    private void drawHead(Canvas c, Ui ui, Track t, int pos, int dur, float top, float w) {
        float hh = ui.px(HEAD), pad = ui.px(10);
        ui.rect(c, 0, top, w, top + hh, Ui.HEAD);
        float size = hh - 2 * pad, x = pad, y = top + pad;
        Bitmap art = deck.artSource.art(t, size);
        if (art != null) {
            src.set(0, 0, art.getWidth(), art.getHeight());
            dst.set((int) x, (int) y, (int) (x + size), (int) (y + size));
            c.drawBitmap(art, src, dst, null);
        } else {
            ui.round(c, x, y, x + size, y + size, ui.px(2), Ui.SURFACE);
            ui.icon(c, "note", x + size / 2 - ui.px(23), y + size / 2 - ui.px(23), 46, Ui.GHOST);
        }
        // after the cover, so the line between the header and the waveform runs its whole width
        ui.rect(c, 0, top + hh - 1, w, top + hh, Ui.RULE);
        x += size + ui.px(10);
        float x0 = x, max = w - x - ui.px(10);
        int notation = deck.prefs.keyNotation();
        if (t != infoFor || notation != infoNotation) {
            infoFor = t;
            infoNotation = notation;
            infoKey = deck.keyLabel(t.key);
            infoBpm = String.format(java.util.Locale.ROOT, "%.1f", t.bpm());
        }
        float label = top + ui.px(106), value = top + ui.px(138), gap = ui.px(11);
        boolean remain = deck.prefs.timeMode() == Prefs.TIME_REMAINING, ten = dur >= 600_000;
        float timeW = Math.max(ui.measure("ELAPSED", 17, true), ui.measure(remain ? (ten ? "-00:00.0" : "-0:00.0") : ten ? "00:00.0" : "0:00.0", VALUE, true));
        float bpmW = Math.max(ui.measure("BPM", 17, true), ui.measure(infoBpm, VALUE, true));
        float keyW = Math.max(ui.measure("KEY", 17, true), ui.measure(infoKey, VALUE, true));
        float valueEnd = x0 + timeW + gap + bpmW + gap + keyW + gap;
        // Three chips stack up to the artist's baseline. Keep the text out of their column then.
        boolean tallTags = tagList(t).size() >= CHIPS;
        float titleMax = tallTags ? Math.max(ui.px(30), Math.min(max, valueEnd - ui.px(8) - x0)) : max;
        ui.text(c, t.title, x0, top + ui.px(36), ui.fit(t.title, 33, 25, true, titleMax), Ui.FG, true, titleMax, -1);
        float ax = x0;
        if (t.color > 0) {
            ui.dot(c, x0 + ui.px(5), top + ui.px(59), ui.px(6), Ui.TRACK_COLORS[t.color]);
            ax += ui.px(18);
        }
        ui.text(c, t.artist, ax, top + ui.px(67), ui.fit(t.artist, 26, 21, false, titleMax - (ax - x0)), Ui.DIM, false, titleMax - (ax - x0), -1);

        ui.text(c, remain ? "REMAIN" : "ELAPSED", x0, label, 17, Ui.FAINT, true, 0, -1);
        int shown = (remain ? dur - pos : pos) / 100, key2 = remain ? -1 - shown : shown;
        if (key2 != timeKey) { timeKey = key2; timeText = remain ? "-" + Ui.time(dur - pos, true) : Ui.time(pos, true); }
        ui.text(c, timeText, x0, value, VALUE, Ui.FG, true, 0, -1);
        // as wide as this track's longest time, so nothing beside it moves while it runs
        float vx = x0 + timeW + gap;
        ui.text(c, "BPM", vx, label, 17, Ui.FAINT, true, 0, -1);
        ui.text(c, infoBpm, vx, value, VALUE, Ui.FG, true, 0, -1);
        vx += bpmW + gap;
        ui.text(c, "KEY", vx, label, 17, Ui.FAINT, true, 0, -1);
        ui.text(c, infoKey, vx, value, VALUE, Ui.FG, true, 0, -1);
        drawTags(c, ui, t, valueEnd, top + ui.px(HEAD - 10), w - ui.px(10) - valueEnd);
    }

    private static final float VALUE = 31, CHIP_H = 23, CHIP_PAD = 7, CHIP_GAP = 3, CHIP_TEXT = 19;
    private static final int CHIPS = 3;

    /**
     * My Tags as grey chips, so they never read as another line of title or artist: stacked up from
     * {@code bottom}, at most three. With more tags, the last one says how many are left.
     */
    private java.util.List<app.ydj1000.export.Tag> tagList(Track t) {
        if (t != tagsFor || deck.prefs.hiddenTags() != tagsHidden) { tagsFor = t; tagsHidden = deck.prefs.hiddenTags(); tags = deck.shownTags(t); }
        return tags;
    }

    private void drawTags(Canvas c, Ui ui, Track t, float x, float bottom, float max) {
        if (max <= 2 * ui.px(CHIP_PAD)) return; // the key columns left no room
        int n = tagList(t).size(), shown = n > CHIPS ? CHIPS - 1 : n, rows = Math.min(n, CHIPS);
        if (n - shown != moreN) { moreN = n - shown; tagMore = "+" + moreN; }
        float h = ui.px(CHIP_H), y = bottom - rows * h - (rows - 1) * ui.px(CHIP_GAP), pad = ui.px(CHIP_PAD);
        for (int i = 0; i < rows; i++) {
            String name = i < shown ? tags.get(i).name : tagMore;
            float size = ui.fit(name, CHIP_TEXT, 15, true, max - 2 * pad), tw = Math.min(ui.measure(name, size, true), max - 2 * pad);
            ui.round(c, x, y, x + tw + 2 * pad, y + h, ui.px(2), Ui.CONTROL);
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
