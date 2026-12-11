package app.ydj1000.screens;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.Prefs;
import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * A page laid out like rekordbox's CUE/LOOP and GRID tabs: the zoomable detail waveform, a strip
 * with the whole track, a row or two of buttons and a caption line.
 *
 * The wheel picks a button, as in every list; a fast spin jumps to the next group. Centre presses
 * it. Some buttons take the wheel instead (the playhead and zoom buttons first on every page)
 * until Centre or Menu; meanwhile the waveform has a blue edge and says what the wheel moves.
 * Prev picks the playhead button and Next the zoom button, both with the wheel taken at once, from
 * any button; the same one again goes back to the button picked before the first of them, with the
 * wheel if it had it. Held, they change track. Centre held with Prev/Next zooms; holding Centre
 * and turning the wheel does not, because the ring sends no steps while a ring button is held.
 *
 * The caption explains a button for a moment after it is picked or takes the wheel, then says
 * what is going on.
 */
abstract class WavePage extends Screen {
    private static final float BTN_H = 46, GAP = 4, ROW_GAP = 6, GROUP_GAP = 12, CAPTION = 32, RADIUS = 3, STRIP = 24, ICON = 26;
    /** How long the caption explains a button. */
    private static final long HINT_MS = 2500;
    static final String JOG = "jog", ZOOM = "zoom";

    /** One button: what it is, its text or icon, its row, width and group, and whether it takes the wheel. */
    static final class Tool {
        final String id, label, icon;
        final int row, group;
        final float width;
        final boolean engage;
        Tool(String id, String label, String icon, int row, float width, int group, boolean engage) {
            this.id = id; this.label = label; this.icon = icon; this.row = row; this.width = width; this.group = group; this.engage = engage;
        }
    }

    protected final List<Tool> tools = new ArrayList<>();
    protected final DetailWave wave;
    private final Overview strip = new Overview();
    private final Rect src = new Rect(), dst = new Rect();
    private final Path tri = new Path();
    private final Paint triPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected int sel;
    /** True while the selected button has the wheel. */
    protected boolean engaged;
    private long hintAt;
    private int zoomWas = -1;
    /** The button selected before Prev or Next picked the playhead or zoom; -1 when they have not. */
    private int back = -1;
    /** True when that button had the wheel: going back gives it the wheel again. */
    private boolean backEngaged;
    private int rows = 1;
    private int timeKey = Integer.MIN_VALUE;
    private String timeText, capText;
    private long capAt;

    WavePage(Deck deck) {
        super(deck);
        wave = new DetailWave(deck);
        add(JOG, null, "playhead", 0, 56, 0, true);
        add(ZOOM, null, "zoom", 0, 56, 0, true);
    }

    @Override public void onShow() { hintAt = SystemClock.uptimeMillis(); capAt = 0; }

    protected void add(String id, String label, String icon, int row, float width, int group, boolean engage) {
        tools.add(new Tool(id, label, icon, row, width, group, engage));
        rows = Math.max(rows, row + 1);
    }

    protected final String selected() { return tools.get(sel).id; }

    /** Centre on a button that does not take the wheel. */
    protected abstract void run(String id);

    /** What the playhead and zoom buttons do; the page's own caption for the others. */
    private String toolCaption(String id) {
        if (id.equals(JOG)) return engaged ? "Turn to move the playhead" + (fine() ? " in fine steps" : " by beats") + " · Centre when done" : "Centre or Prev, then turn the wheel to move the playhead";
        if (id.equals(ZOOM)) {
            String z = Prefs.ZOOM_LABELS[deck.prefs.zoom()].toLowerCase(java.util.Locale.ROOT);
            return engaged ? "Turn to zoom: " + z + " · Centre when done" : "Zoom " + z + " · Centre or Next, then turn to change it";
        }
        return caption(id);
    }

    /** What a button does, shown for a moment after it is picked (not the playhead and zoom buttons). */
    protected abstract String caption(String id);

    /** What is going on, shown when no button is being explained. */
    protected abstract String status();

    /** The text on a button now (used when it has no icon). */
    protected String label(String id) { return tool(id).label; }

    /** The icon on a button now; null shows its text. */
    protected String icon(String id) { return tool(id).icon; }

    /** Fill of a button; 0 for the plain grey. */
    protected int fill(String id) { return 0; }

    /** True when the button can do nothing now (drawn faint). */
    protected boolean off(String id) { return false; }

    /** True for a free hot cue pad: drawn as an outline. */
    protected boolean free(String id) { return false; }

    /** True when the playhead button moves in fine steps rather than by beats. */
    protected boolean fine() { return true; }

    /** True when taking the wheel with this button zooms to 1 beat until it is given back. */
    protected boolean closeIn(String id) { return false; }

    /** The wheel while a button other than the playhead and zoom has it. */
    protected boolean wheelEngaged(String id, int dir) { return false; }

    /** The waveform's bottom-left label; null shows the bar counter. */
    protected String waveLabel() { return null; }

    /** True while something on the page changes by itself (the undo on the Cues page). */
    protected boolean busy() { return false; }

    /** Called before each frame is drawn. */
    protected void frame() {}

    /** The caption is worked out again on the next frame (after an edit). */
    protected final void recaption() { capAt = 0; }

    private Tool tool(String id) {
        for (Tool t : tools) if (t.id.equals(id)) return t;
        throw new IllegalArgumentException(id);
    }

    /** The position of a button id in this page, or -1. */
    protected final int toolIndex(String id) {
        for (int i = 0; i < tools.size(); i++) if (tools.get(i).id.equals(id)) return i;
        return -1;
    }

    /** What the waveform's corner says while a button has the wheel. */
    private static String wheelLabel(String id) {
        switch (id) {
            case JOG: return "WHEEL: PLAYHEAD";
            case ZOOM: return "WHEEL: ZOOM";
            case "size": return "WHEEL: LOOP SIZE";
            case "q": return "WHEEL: QUANTIZE";
            case "move": return "WHEEL: GRID";
            default: return null;
        }
    }

    private boolean hinting() { return SystemClock.uptimeMillis() - hintAt < HINT_MS; }

    @Override public boolean animating() { return deck.playing() || hinting() || busy() || wave.gliding(deck.prefs.zoom()); }
    @Override public long frameMs() { return 33; }
    @Override public boolean zoomable() { return true; }
    @Override public boolean zoom(int dirIn) { return DetailWave.zoom(deck, dirIn); }
    /** Quiet while it moves the playhead or zooms, as on Now Playing; it clicks when it picks a button or changes a value. */
    @Override public boolean quietWheel() { return engaged && (selected().equals(JOG) || selected().equals(ZOOM)); }

    @Override public boolean wheel(int dir) {
        if (deck.track() == null) return false;
        capAt = 0;
        String id = selected();
        if (engaged) {
            if (id.equals(JOG)) return fine() ? DetailWave.fineScrub(deck, dir) : DetailWave.scrub(deck, dir);
            if (id.equals(ZOOM)) return DetailWave.zoom(deck, -dir);
            return wheelEngaged(id, dir);
        }
        int to = sel, n = tools.size();
        if (deck.accel() > 1) { // a fast spin jumps to the next or previous group of buttons
            int g = tools.get(sel).group;
            if (dir > 0) { while (to < n - 1 && tools.get(to).group == g) to++; }
            else {
                while (to > 0 && tools.get(to - 1).group == g) to--;
                if (to == sel && to > 0) { to--; while (to > 0 && tools.get(to - 1).group == tools.get(to).group) to--; }
            }
        } else to = Math.max(0, Math.min(n - 1, sel + dir));
        if (to == sel) return false;
        sel = to;
        hintAt = SystemClock.uptimeMillis();
        deck.redraw();
        return true;
    }

    @Override public void centre() {
        if (deck.track() == null) return;
        capAt = 0;
        if (engaged) { back = -1; release(); return; }
        Tool t = tools.get(sel);
        if (t.engage) engage();
        else {
            run(t.id);
            hintAt = 0; // the caption shows the result
        }
        deck.redraw();
    }

    /** The selected button takes the wheel. */
    private void engage() {
        engaged = true;
        hintAt = SystemClock.uptimeMillis();
        if (closeIn(selected()) && deck.prefs.zoom() > 0) { zoomWas = deck.prefs.zoom(); deck.prefs.zoom(0); } // grid work: straight to 1 beat
    }

    private void release() {
        engaged = false;
        hintAt = 0;
        capAt = 0;
        if (zoomWas >= 0) { if (deck.prefs.zoom() == 0) deck.prefs.zoom(zoomWas); zoomWas = -1; } // back to your zoom, unless you changed it meanwhile
        deck.redraw();
    }

    @Override public void onHide() { back = -1; if (engaged) release(); }

    @Override public boolean press(Button b, boolean longPress) {
        capAt = 0;
        if (b == Button.MENU && !longPress && engaged) { back = -1; release(); return true; }
        if ((b == Button.PREV || b == Button.NEXT) && !longPress && deck.track() != null) {
            take(b == Button.PREV ? JOG : ZOOM);
            return true;
        }
        return false; // held Prev and Next change track
    }

    /**
     * Prev and Next: select the playhead or zoom button with the wheel already taken. The same one
     * again gives the wheel back and selects the button picked before the first Prev or Next, which
     * takes the wheel again if it had it then (GRID closes in to 1 beat again).
     */
    private void take(String id) {
        if (engaged && selected().equals(id)) {
            release();
            if (back >= 0) { sel = back; if (backEngaged) engage(); }
            back = -1;
            hintAt = SystemClock.uptimeMillis();
            deck.redraw();
            return;
        }
        if (back < 0) { back = sel; backEngaged = engaged; }
        if (engaged) release();
        sel = tools.indexOf(tool(id));
        engaged = true;
        hintAt = SystemClock.uptimeMillis();
        deck.redraw();
    }

    private float barHeight(Ui ui) { return ui.px(ROW_GAP + rows * (BTN_H + ROW_GAP) + CAPTION); }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        Track t = deck.track();
        if (t == null) {
            ui.text(c, "Nothing loaded. Pick a track from a playlist.", w / 2, top + h / 2, 23, Ui.DIM, false, w - ui.px(40), 0);
            return;
        }
        frame();
        Analysis a = deck.analysis();
        int pos = deck.positionMs(), dur = Math.max(1, deck.player().durationMs());
        float barT = top + h - barHeight(ui), waveB = barT - ui.px(STRIP);
        String taken = engaged ? wheelLabel(selected()) : null;
        wave.draw(c, ui, t, a, pos, deck.prefs.zoom(), 0, top, w, waveB - top, taken != null ? taken : waveLabel(), Ui.ACCENT, true);
        if (taken != null) { // a blue edge all round the waveform, not a side bar
            float e = ui.px(2);
            ui.rect(c, 0, top, w, top + e, Ui.ACCENT);
            ui.rect(c, 0, waveB - e, w, waveB, Ui.ACCENT);
            ui.rect(c, 0, top, e, waveB, Ui.ACCENT);
            ui.rect(c, w - e, top, w, waveB, Ui.ACCENT);
        }
        drawStrip(c, ui, a, pos, dur, waveB, w);
        ui.rect(c, 0, barT, w, top + h, Ui.HEAD);
        ui.rect(c, 0, barT, w, barT + 1, Ui.RULE);
        for (int r = 0; r < rows; r++) drawRow(c, ui, r, barT + ui.px(ROW_GAP + r * (BTN_H + ROW_GAP)), w);
        float base = top + h - ui.px(10);
        int key = pos / 100;
        if (key != timeKey) { timeKey = key; timeText = Ui.time(pos, true); }
        long now = SystemClock.uptimeMillis();
        boolean hint = hinting();
        if (capText == null || now - capAt > 100) { capText = hint ? toolCaption(selected()) : status(); capAt = now; } // ten times a second, not every frame
        caption(c, ui, capText, hint, engaged && hint, timeText, base, w);
    }

    /** The line under the buttons. A hint is long, so it gets the whole width, without the text on the right. Shared with the Equalizer screen. */
    static void caption(Canvas c, Ui ui, String text, boolean hint, boolean accent, String right, float base, float w) {
        float max = w - ui.px(24);
        if (!hint && !right.isEmpty()) max -= ui.text(c, right, w - ui.px(12), base, 20, Ui.FG, true, 0, 1) + ui.px(12);
        ui.text(c, text, ui.px(12), base, ui.fit(text, 20, 17, false, max), accent ? Ui.ACCENT : Ui.DIM, false, max, -1);
    }

    /** The whole track: played part grey, the part the waveform shows lighter, cues, loop, playhead. */
    private void drawStrip(Canvas c, Ui ui, Analysis a, int pos, int dur, float top, float w) {
        float h = ui.px(STRIP), left = ui.px(10), sw = w - 2 * left, wy = top + ui.px(3), wh = h - ui.px(6);
        ui.rect(c, 0, top, w, top + h, Ui.WAVE_BG);
        ui.rect(c, 0, top, w, top + 1, Ui.RULE);
        strip.build(deck, a, (int) sw, (int) wh);
        float x = left + sw * Math.min(1, pos / (float) dur);
        Bitmap col = strip.colour, grey = strip.grey;
        if (col != null) {
            c.drawBitmap(col, left, wy, null);
            int played = (int) (x - left);
            if (played > 0) {
                src.set(0, 0, Math.min(played, grey.getWidth()), grey.getHeight());
                dst.set((int) left, (int) wy, (int) left + src.width(), (int) wy + src.height());
                c.drawBitmap(grey, src, dst, null);
            }
        }
        float win = DetailWave.window(deck), at = Prefs.PLAYHEAD[deck.prefs.playhead()];
        float ax = left + sw * ((pos - win * at) / dur), bx = left + sw * ((pos + win * (1 - at)) / dur);
        ui.rect(c, Math.max(left, ax), top + 1, Math.max(ax + ui.px(3), bx), top + h, 0x29FFFFFF);
        if (deck.player().looping()) {
            float lx = left + sw * (deck.player().loopIn() / (float) dur), rx = left + sw * (deck.player().loopOut() / (float) dur);
            ui.rect(c, lx, wy, Math.max(lx + ui.px(2), rx), wy + wh, 0x99F59331);
        }
        List<Cue> cues = deck.cues();
        for (int i = 0; i < cues.size(); i++) { // index loop: no iterator per frame
            Cue cue = cues.get(i);
            float cx = left + sw * (cue.timeMs / (float) dur);
            if (cue.hot()) { ui.rect(c, cx - ui.px(1), top + h - ui.px(6), cx + ui.px(2), top + h, cue.color); continue; }
            float s = ui.px(3.5f);
            tri.reset(); tri.moveTo(cx - s, top + 1); tri.lineTo(cx + s, top + 1); tri.lineTo(cx, top + 1 + ui.px(5)); tri.close();
            triPaint.setColor(cue.color);
            c.drawPath(tri, triPaint);
        }
        ui.rect(c, x - ui.px(1), top + 1, x + ui.px(1), top + h, Ui.FG);
    }

    private void drawRow(Canvas c, Ui ui, int row, float y, float w) {
        float total = 0;
        Tool prev = null;
        for (Tool tl : tools) {
            if (tl.row != row) continue;
            total += (prev == null ? 0 : ui.px(prev.group != tl.group ? GROUP_GAP : GAP)) + ui.px(tl.width);
            prev = tl;
        }
        float x = (w - total) / 2;
        prev = null;
        for (int i = 0; i < tools.size(); i++) {
            Tool tl = tools.get(i);
            if (tl.row != row) continue;
            if (prev != null) x += ui.px(prev.group != tl.group ? GROUP_GAP : GAP);
            prev = tl;
            float bw = ui.px(tl.width);
            boolean isSel = i == sel, eng = engaged && isSel;
            int f = eng ? Ui.ACCENT : fill(tl.id);
            button(c, ui, x, y, bw, icon(tl.id) == null ? label(tl.id) : null, icon(tl.id), isSel, eng, f, off(tl.id), f == 0 && free(tl.id));
            x += bw;
        }
    }

    /**
     * One page button: grey, or a fill; a ring all round when selected (blue while it has the wheel), never a side bar;
     * a free pad is an outline. Shared with the Equalizer screen.
     */
    static void button(Canvas c, Ui ui, float x, float y, float bw, String label, String ic, boolean isSel, boolean eng, int f, boolean off, boolean isFree) {
        float bh = ui.px(BTN_H), r = ui.px(RADIUS);
        if (isSel) ui.round(c, x - ui.px(2), y - ui.px(2), x + bw + ui.px(2), y + bh + ui.px(2), r + ui.px(2), eng ? Ui.ACCENT : Ui.FG);
        if (isFree && !isSel) {
            ui.round(c, x, y, x + bw, y + bh, r, Ui.EDGE);
            ui.round(c, x + ui.px(1.5f), y + ui.px(1.5f), x + bw - ui.px(1.5f), y + bh - ui.px(1.5f), Math.max(0, r - ui.px(1.5f)), Ui.HEAD);
        } else {
            ui.round(c, x, y, x + bw, y + bh, r, f != 0 ? f : isSel ? Ui.SEL_STRONG : Ui.CONTROL);
        }
        int color = f != 0 ? Ui.INK : isFree ? Ui.MUTED : off ? Ui.OFF : Ui.FG;
        if (ic != null) ui.icon(c, ic, x + (bw - ui.px(ICON)) / 2, y + (bh - ui.px(ICON)) / 2, ICON, color);
        else {
            float size = ui.fit(label, 22, 15, !isFree, bw - ui.px(8));
            ui.text(c, label, x + bw / 2, ui.baseline(y, bh, size), size, color, !isFree, bw - ui.px(6), 0);
        }
    }
}
