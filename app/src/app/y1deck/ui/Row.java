package app.y1deck.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.StaticLayout;

import app.y1deck.export.Cue;
import app.y1deck.export.Track;

/**
 * A list row. Every list in the app is built from these few kinds, so selection,
 * editing and scrolling behave the same everywhere. Sizes are reference pixels.
 */
public abstract class Row {
    public interface IntGet { int get(); }
    public interface IntSet { void set(int value); }
    public interface Labels { String[] get(); }
    public interface Swatch { int color(int index); }
    public interface ArtSource { Bitmap art(Track t, float sizePx); }

    protected static final float PAD = 14, PAD_R = 16;

    public abstract float height(Ui ui, float width);
    public boolean selectable() { return true; }
    public boolean editable() { return false; }
    /** False for rows that paint their own background and need no rule below. */
    public boolean ruled() { return true; }
    public void select() {}
    /** Returns false when the value is already at that end. */
    public boolean step(int dir) { return false; }
    public abstract void draw(Canvas c, Ui ui, float y, float w, float h, boolean selected, boolean editing);

    // ---------------------------------------------------------------- non-selectable

    public static final class Section extends Row {
        private final String label;
        public Section(String label) { this.label = label.toUpperCase(java.util.Locale.ROOT); }
        @Override public float height(Ui ui, float w) { return ui.px(36); }
        @Override public boolean selectable() { return false; }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            ui.text(c, label, ui.px(PAD), y + h - ui.px(9), 14, Ui.FAINT, true, w - ui.px(PAD + PAD_R), -1);
        }
    }

    public static final class Header extends Row {
        private final String left, right;
        public Header(String left, String right) { this.left = left.toUpperCase(java.util.Locale.ROOT); this.right = right.toUpperCase(java.util.Locale.ROOT); }
        @Override public float height(Ui ui, float w) { return ui.px(30); }
        @Override public boolean selectable() { return false; }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            ui.rect(c, 0, y, w, y + h, Ui.HEAD);
            float base = ui.baseline(y, h, 14);
            float rw = ui.text(c, right, w - ui.px(PAD_R), base, 14, Ui.FAINT, true, 0, 1);
            ui.text(c, left, ui.px(PAD), base, 14, Ui.FAINT, true, w - rw - ui.px(PAD + PAD_R + 12), -1);
        }
    }

    public static final class Message extends Row {
        private final String text;
        private StaticLayout layout;
        public Message(String text) { this.text = text; }
        @Override public float height(Ui ui, float w) {
            layout = ui.wrap(text, 19, Ui.DIM, false, w - ui.px(PAD + PAD_R));
            return layout.getHeight() + ui.px(44);
        }
        @Override public boolean selectable() { return false; }
        @Override public boolean ruled() { return false; }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            if (layout != null) ui.draw(c, layout, ui.px(PAD), y + ui.px(22));
        }
    }

    // ---------------------------------------------------------------- selectable

    /** Opens something: label, optional second line, optional detail on the right, chevron. */
    public static final class Nav extends Row {
        private final String icon, label, sub, detail;
        private final Runnable go;
        public Nav(String icon, String label, String sub, String detail, Runnable go) {
            this.icon = icon; this.label = label; this.sub = sub; this.detail = detail; this.go = go;
        }
        @Override public float height(Ui ui, float w) { return ui.px(sub == null ? 60 : 66); }
        @Override public void select() { go.run(); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float x = ui.px(PAD);
            if (icon != null) {
                ui.icon(c, icon, x, y + (h - ui.px(22)) / 2, 22, s ? Ui.FG : Ui.DIM);
                x += ui.px(34);
            }
            float right = w - ui.px(PAD_R);
            ui.icon(c, "chev", right - ui.px(14), y + (h - ui.px(14)) / 2, 14, Ui.FAINT);
            right -= ui.px(24);
            if (detail != null && !detail.isEmpty()) right -= ui.text(c, detail, right, ui.baseline(y, h, 19), 19, Ui.DIM, false, 0, 1) + ui.px(12);
            if (sub == null) {
                ui.text(c, label, x, ui.baseline(y, h, 23), 23, Ui.FG, true, right - x, -1);
            } else {
                ui.text(c, label, x, y + ui.px(30), 23, Ui.FG, true, right - x, -1);
                ui.text(c, sub, x, y + ui.px(52), 17, Ui.DIM, false, right - x, -1);
            }
        }
    }

    /** Artwork, title, artist with the track colour, BPM and key (green when it mixes with the loaded track). */
    public static final class TrackItem extends Row {
        private final Track track;
        private final boolean loaded, playing, keyMixes;
        private final String key;
        private final ArtSource art;
        private final Runnable go;
        public TrackItem(Track track, String key, boolean keyMixes, boolean loaded, boolean playing, ArtSource art, Runnable go) {
            this.track = track; this.key = key; this.keyMixes = keyMixes; this.loaded = loaded; this.playing = playing; this.art = art; this.go = go;
        }
        public Track track() { return track; }
        @Override public float height(Ui ui, float w) { return ui.px(70); }
        @Override public void select() { go.run(); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float size = ui.px(52), x = ui.px(PAD), top = y + (h - size) / 2;
            drawArt(c, ui, art.art(track, size), x, top, size);
            x += size + ui.px(12);
            float right = w - ui.px(PAD_R);
            float bpmW = ui.text(c, String.valueOf(Math.round(track.bpm())), right, y + ui.px(32), 21, Ui.FG, true, 0, 1);
            float keyW = ui.text(c, key, right, y + ui.px(55), 19, keyMixes ? Ui.OK : Ui.DIM, true, 0, 1);
            right -= Math.max(bpmW, keyW) + ui.px(12);
            float titleW = right - x - (loaded ? ui.px(16) : 0);
            float drawn = ui.text(c, track.title, x, y + ui.px(32), 23, Ui.FG, true, titleW, -1);
            if (loaded) ui.transport(c, playing, x + drawn + ui.px(6), y + ui.px(17), 12, Ui.ACCENT);
            float ax = x;
            if (track.color > 0) {
                ui.dot(c, x + ui.px(5), y + ui.px(49), ui.px(5), Ui.TRACK_COLORS[track.color]);
                ax += ui.px(16);
            }
            ui.text(c, track.artist, ax, y + ui.px(55), 17, Ui.DIM, false, right - ax, -1);
        }
    }

    /** A value picked from a list: Centre to edit, turn to change, Centre or Menu to finish. */
    public static final class Value extends Row {
        private final String label;
        private final Labels labels;
        private final IntGet get;
        private final IntSet set;
        private final Swatch swatch;
        public Value(String label, Labels labels, IntGet get, IntSet set, Swatch swatch) {
            this.label = label; this.labels = labels; this.get = get; this.set = set; this.swatch = swatch;
        }
        @Override public float height(Ui ui, float w) { return ui.px(60); }
        @Override public boolean editable() { return true; }
        @Override public boolean step(int dir) {
            int n = labels.get().length, now = get.get(), next = Math.max(0, Math.min(n - 1, now + dir));
            if (next == now) return false;
            set.set(next);
            return true;
        }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            String[] all = labels.get();
            int i = Math.max(0, Math.min(all.length - 1, get.get()));
            float base = ui.baseline(y, h, 20), right = w - ui.px(PAD_R);
            if (e && i < all.length - 1) right -= ui.text(c, "›", right, base, 22, Ui.ACCENT, true, 0, 1) + ui.px(7);
            float vw = ui.text(c, all[i], right, base, 20, e ? Ui.FG : Ui.DIM, false, w * 0.55f, 1);
            right -= vw;
            int sw = swatch == null ? 0 : swatch.color(i);
            if (sw != 0) { right -= ui.px(13); ui.dot(c, right, y + h / 2, ui.px(7), sw); right -= ui.px(10); }
            if (e && i > 0) right -= ui.text(c, "‹", right - ui.px(7), base, 22, Ui.ACCENT, true, 0, 1) + ui.px(14);
            ui.text(c, label, ui.px(PAD), base, 23, Ui.FG, true, right - ui.px(PAD + 12), -1);
        }
    }

    public static final class Toggle extends Row {
        private final String label;
        private final boolean on;
        private final Runnable toggle;
        public Toggle(String label, boolean on, Runnable toggle) { this.label = label; this.on = on; this.toggle = toggle; }
        @Override public float height(Ui ui, float w) { return ui.px(60); }
        @Override public void select() { toggle.run(); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float box = ui.px(26), x = w - ui.px(PAD_R) - box, top = y + (h - box) / 2;
            if (on) {
                ui.round(c, x, top, x + box, top + box, ui.px(2), Ui.ACCENT);
                ui.icon(c, "check", x + ui.px(4), top + ui.px(4), 18, Ui.FG);
            } else {
                ui.round(c, x, top, x + box, top + box, ui.px(2), 0xFF575757);
                ui.round(c, x + ui.px(2), top + ui.px(2), x + box - ui.px(2), top + box - ui.px(2), ui.px(1), s ? Ui.SEL : Ui.SCREEN);
            }
            ui.text(c, label, ui.px(PAD), ui.baseline(y, h, 23), 23, Ui.FG, true, x - ui.px(PAD + 12), -1);
        }
    }

    public static final class Action extends Row {
        public static final int NORMAL = 0, DISABLED = 1, DANGER = 2;
        private final String label, detail;
        private final int style;
        private final Runnable run;
        public Action(String label, String detail, int style, Runnable run) { this.label = label; this.detail = detail; this.style = style; this.run = run; }
        @Override public float height(Ui ui, float w) { return ui.px(60); }
        @Override public void select() { run.run(); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float base = ui.baseline(y, h, 23), right = w - ui.px(PAD_R);
            if (detail != null) right -= ui.text(c, detail, right, base, 19, Ui.DIM, false, 0, 1) + ui.px(12);
            int color = style == DISABLED ? Ui.FAINT : style == DANGER ? Ui.DANGER : Ui.ACCENT;
            ui.text(c, label, ui.px(PAD), base, 23, color, true, right - ui.px(PAD), -1);
        }
    }

    /** A read-only label/value pair. Long values wrap. */
    public static final class Field extends Row {
        private final String label, value;
        private StaticLayout layout;
        public Field(String label, String value) { this.label = label; this.value = value == null || value.isEmpty() ? "None" : value; }
        @Override public float height(Ui ui, float w) {
            float vw = w - ui.px(PAD + 92 + PAD_R);
            if (ui.measure(value, 20, false) <= vw) { layout = null; return ui.px(54); }
            layout = ui.wrap(value, 19, Ui.FG, false, vw);
            return layout.getHeight() + ui.px(24);
        }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float vx = ui.px(PAD + 92);
            if (layout == null) {
                float base = ui.baseline(y, h, 20);
                ui.text(c, label, ui.px(PAD), base, 16, Ui.FAINT, false, ui.px(86), -1);
                ui.text(c, value, vx, base, 20, Ui.FG, false, w - vx - ui.px(PAD_R), -1);
            } else {
                ui.text(c, label, ui.px(PAD), y + ui.px(30), 16, Ui.FAINT, false, ui.px(86), -1);
                ui.draw(c, layout, vx, y + ui.px(12));
            }
        }
    }

    /** A label, a bar and its text: storage, CPU and memory on About (design/index.html: meter). Red when {@code low}. */
    public static final class Meter extends Row {
        private final String label, value;
        private final float used;
        private final boolean low;
        public Meter(String label, float used, String value, boolean low) { this.label = label; this.used = Math.max(0, Math.min(1, used)); this.value = value; this.low = low; }
        @Override public float height(Ui ui, float w) { return ui.px(54); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float vx = ui.px(PAD + 92), base = ui.baseline(y, h, 20), bw = ui.px(120), by = y + h / 2 - ui.px(4);
            ui.text(c, label, ui.px(PAD), base, 16, Ui.FAINT, false, ui.px(86), -1);
            ui.round(c, vx, by, vx + bw, by + ui.px(8), ui.px(4), 0xFF3A3A3A);
            if (used > 0) ui.round(c, vx, by, vx + Math.max(ui.px(8), bw * used), by + ui.px(8), ui.px(4), low ? 0xFFF06A5A : Ui.ACCENT);
            ui.text(c, value, vx + bw + ui.px(8), base, 20, Ui.FG, false, w - vx - bw - ui.px(8 + PAD_R), -1);
        }
    }

    /** Track Info header: large artwork, title, artist, rating. */
    public static final class Hero extends Row {
        private final Track track;
        private final ArtSource art;
        public Hero(Track track, ArtSource art) { this.track = track; this.art = art; }
        @Override public float height(Ui ui, float w) { return ui.px(110); }
        @Override public boolean selectable() { return false; }
        @Override public boolean ruled() { return false; }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            ui.rect(c, 0, y, w, y + h, Ui.HEAD);
            ui.rect(c, 0, y + h - 1, w, y + h, Ui.RULE);
            float size = ui.px(84), x = ui.px(PAD);
            drawArt(c, ui, art.art(track, size), x, y + ui.px(13), size);
            x += size + ui.px(14);
            float max = w - x - ui.px(PAD_R);
            ui.text(c, track.title, x, y + ui.px(42), 26, Ui.FG, true, max, -1);
            ui.text(c, track.artist, x, y + ui.px(68), 19, Ui.DIM, false, max, -1);
            ui.stars(c, track.rating, x, y + ui.px(94), 18);
        }
    }

    public static final class CueItem extends Row {
        private final Cue cue;
        private final Runnable go;
        public CueItem(Cue cue, Runnable go) { this.cue = cue; this.go = go; }
        @Override public float height(Ui ui, float w) { return ui.px(60); }
        @Override public void select() { go.run(); }
        @Override public void draw(Canvas c, Ui ui, float y, float w, float h, boolean s, boolean e) {
            float size = ui.px(26), x = ui.px(PAD);
            ui.chip(c, cue.letter(), x, y + (h - size) / 2, 26, cue.color);
            float base = ui.baseline(y, h, 22), right = w - ui.px(PAD_R);
            right -= ui.text(c, Ui.time(cue.timeMs, true), right, base, 20, Ui.DIM, false, 0, 1) + ui.px(12);
            String label = (cue.hot() ? "Hot cue " + cue.letter() : "Memory") + (cue.name.isEmpty() ? "" : " · " + cue.name);
            ui.text(c, label, x + size + ui.px(12), base, 22, Ui.FG, true, right - x - size - ui.px(12), -1);
        }
    }

    // ---------------------------------------------------------------- shared

    private static final Paint ART = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final Rect SRC = new Rect();
    private static final RectF DST = new RectF();

    /** Artwork, or the music-note placeholder players show for tracks without one. */
    static void drawArt(Canvas c, Ui ui, Bitmap bmp, float x, float y, float size) {
        if (bmp == null) {
            ui.round(c, x, y, x + size, y + size, ui.px(2), 0xFF2A2A2A);
            ui.icon(c, "note", x + size * 0.25f, y + size * 0.25f, size * 0.5f / ui.u, 0xFF5E5E5E);
            return;
        }
        SRC.set(0, 0, bmp.getWidth(), bmp.getHeight());
        DST.set(x, y, x + size, y + size);
        c.drawBitmap(bmp, SRC, DST, ART);
    }
}
