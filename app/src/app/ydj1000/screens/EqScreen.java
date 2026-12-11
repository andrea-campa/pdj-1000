package app.ydj1000.screens;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.Eq;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * Settings → Equalizer: a graph of the curve over two rows of buttons, laid out like the wave pages.
 * The wheel picks a button; Centre presses it, or gives it the wheel until Centre or Menu.
 *
 * Graphic: ON, GRAPHIC, a preset, FLAT; five fixed bands. Parametric: ON, PARAMETRIC, + (add a band),
 * the trash (pick a band, Centre deletes it; pressing again within 5 s brings it back), RESET; one to
 * seven bands, where Centre steps frequency → gain → width → shape and then lets go.
 *
 */
public final class EqScreen extends Screen {
    private static final float BTN_H = 46, ROW_GAP = 6, GAP = 4, GROUP_GAP = 12, CAPTION = 32;
    private static final long HINT_MS = 2500, UNDO_MS = 5000;
    private static final String[] PARAMS = { "FREQ", "GAIN", "WIDTH", "SHAPE" };
    private static final int DELETE = 0xFFF06A5A;

    /** A button: id ("on", "mode", "preset", "add", "del", "flat") or a band index, its row, width and group. */
    private static final class T {
        final String id; final int band, row, group; final float w; final boolean engage; final String icon;
        T(String id, int band, int row, float w, int group, boolean engage, String icon) {
            this.id = id; this.band = band; this.row = row; this.w = w; this.group = group; this.engage = engage; this.icon = icon;
        }
    }

    private Eq e;
    private final String initial;
    private int sel, param, focus, pick;
    private boolean engaged;
    private long hintAt;
    private Eq.Band undoBand;
    private int undoAt;
    private long undoUntil;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), area = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float gradTop = -1, gradBottom = -1;

    public EqScreen(Deck deck) { this(deck, null); }

    /** Opens on a particular button id, as holding Centre on an EQ quick menu item does. */
    public EqScreen(Deck deck, String initial) {
        super(deck);
        this.initial = initial;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(Ui.ACCENT);
        dash.setStyle(Paint.Style.STROKE);
        dash.setColor(Ui.DIM);
    }

    @Override public String title() { return "Equalizer"; }

    @Override public void onShow() {
        e = deck.prefs.eq();
        hintAt = SystemClock.uptimeMillis();
        if (initial != null) {
            java.util.List<T> t = tools();
            for (int i = 0; i < t.size(); i++) if (initial.equals(t.get(i).id)) { sel = i; break; }
            if (initial.equals("preset") && e.parametric) { // no preset button in parametric mode: go to the mode switch
                for (int i = 0; i < t.size(); i++) if ("mode".equals(t.get(i).id)) { sel = i; break; }
            }
        }
    }

    @Override public void onHide() { engaged = false; }

    private List<T> tools() {
        List<T> t = new ArrayList<>();
        t.add(new T("on", -1, 0, 70, 0, false, null));
        t.add(new T("mode", -1, 0, 128, 1, false, null));
        if (e.parametric) { t.add(new T("add", -1, 0, 52, 2, false, "plus")); t.add(new T("del", -1, 0, 52, 2, true, "trash")); }
        else t.add(new T("preset", -1, 0, 150, 2, true, null));
        t.add(new T("flat", -1, 0, 70, 3, false, null));
        int n = e.parametric ? e.para.size() : Eq.BANDS.length;
        for (int i = 0; i < n; i++) t.add(new T("band", i, 1, e.parametric ? 60 : 84, 4, true, null));
        return t;
    }

    private int indexOfBand(List<T> t, int band) {
        for (int i = 0; i < t.size(); i++) if (t.get(i).band == band) return i;
        return 0;
    }

    private void changed() {
        deck.prefs.eq(e);
        if (deck.player() != null) deck.player().applyEq();
        deck.redraw();
    }

    private boolean undoing() { return undoBand != null && SystemClock.uptimeMillis() < undoUntil; }

    @Override public boolean animating() { return SystemClock.uptimeMillis() - hintAt < HINT_MS || undoBand != null; }
    @Override public long frameMs() { return 100; }

    @Override public boolean wheel(int dir) {
        List<T> tools = tools();
        T t = tools.get(sel);
        boolean fast = deck.accel() > 1;
        if (engaged) {
            if (t.id.equals("del")) { // picks a band, changes nothing yet
                int p = Math.max(0, Math.min(e.para.size() - 1, pick + dir));
                if (p == pick) return false;
                pick = p; deck.redraw(); return true;
            }
            if (t.id.equals("preset")) {
                int p = Math.max(0, Math.min(Eq.CUSTOM, e.preset + dir));
                if (p == e.preset) return false;
                e.preset = p;
            } else if (e.parametric) {
                Eq.Band b = e.para.get(t.band);
                int f = b.f, g = b.g, sh = b.shape; float w = b.w;
                if (param == 0) b.f = (int) Math.max(20, Math.min(20000, Math.round(b.f * Math.pow(2, dir * (fast ? 4 : 1) / 6.0))));
                else if (param == 1) b.g = Math.max(-Eq.MAX_DB, Math.min(Eq.MAX_DB, b.g + dir * (fast ? 3 : 1)));
                else if (param == 2) b.w = Math.max(0.2f, Math.min(4f, Math.round((b.w + dir * (fast ? 0.5f : 0.1f)) * 10) / 10f));
                else b.shape = Math.max(0, Math.min(Eq.SHAPES.length - 1, b.shape + dir));
                if (b.f == f && b.g == g && b.w == w && b.shape == sh) return false;
            } else {
                if (e.preset != Eq.CUSTOM) { System.arraycopy(e.gains(), 0, e.custom, 0, Eq.BANDS.length); e.preset = Eq.CUSTOM; } // a band touched: your own curve from the preset
                int db = Math.max(-Eq.MAX_DB, Math.min(Eq.MAX_DB, e.custom[t.band] + dir * (fast ? 3 : 1)));
                if (db == e.custom[t.band]) return false;
                e.custom[t.band] = db;
            }
            e.on = true;
            changed();
            return true;
        }
        int to = sel, n = tools.size();
        if (fast) {
            int g = tools.get(sel).group;
            if (dir > 0) { while (to < n - 1 && tools.get(to).group == g) to++; }
            else { while (to > 0 && tools.get(to - 1).group == g) to--; if (to == sel && to > 0) to--; }
        } else to = Math.max(0, Math.min(n - 1, sel + dir));
        if (to == sel) return false;
        sel = to;
        if (tools.get(sel).band >= 0) focus = tools.get(sel).band;
        hintAt = SystemClock.uptimeMillis();
        deck.redraw();
        return true;
    }

    @Override public void centre() {
        List<T> tools = tools();
        T t = tools.get(sel);
        long now = SystemClock.uptimeMillis();
        if (engaged && t.id.equals("del")) { // deletes the picked band
            undoAt = pick; undoBand = e.para.remove(pick); undoUntil = now + UNDO_MS;
            focus = Math.min(pick, e.para.size() - 1);
            engaged = false; hintAt = now;
            changed();
            return;
        }
        if (engaged) {
            if (e.parametric && t.band >= 0 && param < PARAMS.length - 1) { param++; hintAt = now; deck.redraw(); return; }
            release();
            return;
        }
        if (t.engage && !(t.id.equals("del") && (undoing() || e.para.size() < 2))) {
            engaged = true; param = 0; hintAt = now;
            if (t.id.equals("del")) pick = Math.max(0, Math.min(e.para.size() - 1, focus));
            deck.redraw();
            return;
        }
        hintAt = 0;
        switch (t.id) {
            case "on": e.on = !e.on; break;
            case "mode": e.parametric = !e.parametric; e.on = true; sel = 1; hintAt = now; break;
            case "flat":
                if (e.parametric) { e.resetPara(); focus = 0; undoBand = null; }
                else { java.util.Arrays.fill(e.custom, 0); e.preset = 0; }
                break;
            case "add": // a new band, straight onto its frequency
                if (e.para.size() >= Eq.PARA_MAX) break;
                e.para.add(new Eq.Band(e.addAt(), 0, 1, Eq.BELL));
                e.on = true; undoBand = null;
                focus = e.para.size() - 1; sel = indexOfBand(tools(), focus); engaged = true; param = 0; hintAt = now;
                break;
            case "del": // undo, while the trash shows it
                if (undoing()) { e.para.add(Math.min(undoAt, e.para.size()), undoBand); focus = undoAt; undoBand = null; hintAt = now; }
                break;
            default: break;
        }
        changed();
    }

    /** Letting go of a parametric band sorts the bands by frequency, keeping the cursor on the same band. */
    private void release() {
        T t = tools().get(sel);
        engaged = false; param = 0; hintAt = 0;
        if (e.parametric && t.band >= 0) {
            Eq.Band b = e.para.get(t.band);
            e.sortPara();
            focus = e.para.indexOf(b);
            sel = indexOfBand(tools(), focus);
            changed();
        }
        deck.redraw();
    }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.MENU && !longPress && engaged) { release(); return true; }
        return false;
    }

    private String caption(T t) {
        switch (t.id) {
            case "on": return e.on ? "Centre turns the equalizer off" : "Centre turns the equalizer on";
            case "mode": return e.parametric ? "Parametric: place each band yourself · Centre for graphic" : "Graphic: five fixed bands · Centre for parametric";
            case "preset": return engaged ? "Turn to pick a preset: " + Eq.PRESET_NAMES[e.preset] + " · Centre when done" : "Centre, then turn to pick a preset";
            case "flat": return e.parametric ? "Centre starts again from one band at 0 dB" : "Centre sets every band back to 0 dB";
            case "add": return e.para.size() >= Eq.PARA_MAX ? "All " + Eq.PARA_MAX + " bands are in use" : "Centre adds band " + (e.para.size() + 1) + " of " + Eq.PARA_MAX + " and gives it the wheel";
            case "del":
                if (engaged) return "Band " + (pick + 1) + ", " + Eq.hz(e.para.get(pick).f) + " Hz · Centre deletes it · Menu keeps it";
                return undoing() ? "Band deleted · Centre brings it back" : e.para.size() > 1 ? "Centre, then turn to pick the band to delete" : "One band is left; RESET puts it back to 0 dB";
            default: break;
        }
        if (e.parametric) {
            Eq.Band b = e.para.get(t.band);
            String n = "Band " + (t.band + 1);
            if (!engaged) return "Centre, then turn: frequency, gain, width and shape of band " + (t.band + 1);
            switch (param) {
                case 0: return n + ": turn to set the frequency, " + Eq.hz(b.f) + " Hz · Centre for gain";
                case 1: return n + ": turn to set the gain, " + Eq.sign(b.g) + " dB · Centre for width";
                case 2: return n + ": turn to set the width, " + String.format(java.util.Locale.ROOT, "%.1f", b.w) + " octaves · Centre for shape";
                default: return n + ": turn to set the shape, " + Eq.SHAPES[b.shape].toLowerCase(java.util.Locale.ROOT) + " · Centre when done";
            }
        }
        int db = e.gains()[t.band];
        return engaged ? "Turn to boost or cut " + Eq.HZ[t.band] + " Hz: " + Eq.sign(db) + " dB · Centre when done" : "Centre, then turn to boost or cut " + Eq.HZ[t.band] + " Hz";
    }

    private String status() {
        if (!e.on) return "Off: the music plays as it was mastered";
        if (e.parametric) { // the two biggest moves
            List<Eq.Band> big = new ArrayList<>();
            for (Eq.Band b : e.para) if (b.g != 0) big.add(b);
            java.util.Collections.sort(big, (a, b) -> Math.abs(b.g) - Math.abs(a.g));
            if (big.isEmpty()) return "On: flat";
            StringBuilder s = new StringBuilder("On: ");
            for (int i = 0; i < Math.min(2, big.size()); i++) s.append(i > 0 ? ", " : "").append(Eq.sign(big.get(i).g)).append(" dB at ").append(Eq.hz(big.get(i).f)).append(" Hz");
            return s.toString();
        }
        int[] g = e.gains();
        float lo = (g[0] + g[1]) / 2f, hi = (g[3] + g[4]) / 2f;
        List<String> parts = new ArrayList<>();
        if (lo >= 1.5f) parts.add("more bass"); else if (lo <= -1.5f) parts.add("less bass");
        if (g[2] >= 1.5f) parts.add("forward mids"); else if (g[2] <= -1.5f) parts.add("scooped mids");
        if (hi >= 1.5f) parts.add("more treble"); else if (hi <= -1.5f) parts.add("less treble");
        return "On: " + (parts.isEmpty() ? "flat" : android.text.TextUtils.join(", ", parts));
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        if (e == null) e = deck.prefs.eq();
        long now = SystemClock.uptimeMillis();
        if (undoBand != null && now >= undoUntil) undoBand = null;
        List<T> tools = tools();
        sel = Math.min(sel, tools.size() - 1);
        T t = tools.get(sel);
        boolean picking = engaged && t.id.equals("del");
        float barH = ui.px(ROW_GAP + 2 * (BTN_H + ROW_GAP) + CAPTION), gB = top + h - barH;
        drawGraph(c, ui, t, picking, top, w, gB);
        ui.rect(c, 0, gB, w, top + h, Ui.HEAD);
        ui.rect(c, 0, gB, w, gB + 1, Ui.RULE);
        for (int r = 0; r < 2; r++) drawRow(c, ui, tools, r, gB + ui.px(ROW_GAP + r * (BTN_H + ROW_GAP)), w, picking);
        boolean hint = now - hintAt < HINT_MS;
        String right = !e.on ? "" : e.parametric ? "Parametric" : Eq.PRESET_NAMES[e.preset];
        WavePage.caption(c, ui, hint ? caption(t) : status(), hint, engaged && hint, right, top + h - ui.px(10), w);
    }

    private void drawGraph(Canvas c, Ui ui, T t, boolean picking, float top, float w, float bottom) {
        float L = ui.px(46), R = ui.px(16), T0 = top + ui.px(20), B = ui.px(26), gw = w - L - R, gh = bottom - T0 - B, mid = T0 + gh / 2;
        ui.rect(c, 0, top, w, bottom, Ui.WAVE_BG);
        for (int db = 12; db >= -12; db -= 6) {
            float y = y(db, mid, gh);
            ui.rect(c, L, Math.round(y), L + gw, Math.round(y) + 1, db == 0 ? Ui.EDGE_STRONG : Ui.RULE);
            ui.text(c, db == 0 ? "0" : Eq.sign(db), L - ui.px(8), y + ui.px(6), 17, Ui.FAINT, false, 0, 1);
        }
        int[] fs = { 100, 1000, 10000 };
        String[] fl = { "100", "1K", "10K" };
        for (int i = 0; i < 3; i++) {
            float x = x(fs[i], L, gw);
            ui.rect(c, Math.round(x), T0, Math.round(x) + 1, T0 + gh, Ui.RULE);
            ui.text(c, fl[i], x, bottom - ui.px(6), 17, Ui.FAINT, false, 0, 0);
        }
        int alpha = e.on ? 255 : 77;
        int focusBand = e.parametric ? (t.band >= 0 ? t.band : picking ? pick : -1) : t.band;
        if (e.parametric && focusBand >= 0) { // the band's width as a lighter column
            Eq.Band b = e.para.get(focusBand);
            float a = x(Math.max(20, b.f / Math.pow(2, b.w / 2)), L, gw), z = x(Math.min(20000, b.f * Math.pow(2, b.w / 2)), L, gw);
            ui.rect(c, a, T0, z, T0 + gh, picking ? 0x24F06A5A : engaged ? 0x1F3D9BFF : 0x0DFFFFFF);
        }
        // the curve, filled to 0 dB
        path.reset();
        path.moveTo(L, mid);
        float step = ui.px(2);
        for (float px = 0; px <= gw; px += step) path.lineTo(L + px, y(target(20 * Math.pow(1000, px / gw)), mid, gh));
        path.lineTo(L + gw, mid);
        path.close();
        if (gradTop != T0 || gradBottom != T0 + gh) {
            gradTop = T0; gradBottom = T0 + gh;
            area.setShader(new LinearGradient(0, T0, 0, T0 + gh, new int[] { 0x6B3D9BFF, 0x0F3D9BFF, 0x6B3D9BFF }, new float[] { 0, 0.5f, 1 }, Shader.TileMode.CLAMP));
        }
        area.setAlpha(alpha);
        c.drawPath(path, area);
        path.reset();
        for (float px = 0; px <= gw; px += step) {
            float y = y(target(20 * Math.pow(1000, px / gw)), mid, gh);
            if (px == 0) path.moveTo(L, y); else path.lineTo(L + px, y);
        }
        line.setStrokeWidth(ui.px(2.5f));
        line.setAlpha(alpha);
        c.drawPath(path, line);
        if (e.parametric) { // what the player's fixed bands make of it
            path.reset();
            for (float px = 0; px <= gw; px += step) {
                float y = y(e.played(20 * Math.pow(1000, px / gw)), mid, gh);
                if (px == 0) path.moveTo(L, y); else path.lineTo(L + px, y);
            }
            dash.setStrokeWidth(ui.px(1.5f));
            dash.setPathEffect(new DashPathEffect(new float[] { ui.px(5), ui.px(4) }, 0));
            dash.setAlpha(alpha);
            c.drawPath(path, dash);
        }
        int n = e.parametric ? e.para.size() : Eq.BANDS.length;
        int[] g = e.gains();
        for (int i = 0; i < n; i++) {
            int f = e.parametric ? e.para.get(i).f : Eq.BANDS[i], db = e.parametric ? e.para.get(i).g : g[i];
            float hx = x(f, L, gw), hy = y(db, mid, gh);
            boolean mine = focusBand == i, eng = mine && engaged;
            int hot = eng ? (picking ? DELETE : Ui.ACCENT) : 0, r = (int) ui.px(mine ? 10 : 8);
            int fill = hot != 0 ? hot : mine ? Ui.FG : Ui.INK, ring = hot != 0 ? hot : Ui.FG;
            ui.dot(c, hx, hy, r, dim(fill));
            ui.ring(c, hx, hy, r + ui.px(1), ui.px(2), dim(ring));
            if (e.parametric) ui.text(c, String.valueOf(i + 1), hx, hy + ui.px(5), 14, dim(mine || eng ? Ui.INK : Ui.FG), true, 0, 0);
            float ly = db >= 0 ? hy - ui.px(14) : hy + ui.px(28);
            ui.text(c, Eq.sign(db), hx, ly, 19, dim(mine ? Ui.FG : Ui.DIM), mine, 0, 0);
        }
        String taken = !engaged ? null : t.id.equals("preset") ? "PRESET" : picking ? "DELETE A BAND" : e.parametric ? "BAND " + (t.band + 1) + " " + PARAMS[param] : Eq.HZ[t.band] + " HZ";
        ui.text(c, taken != null ? "WHEEL: " + taken : e.parametric ? "dB · - - - what the Y1 plays" : "dB", w - R, top + ui.px(18), 17, taken != null ? Ui.ACCENT : Ui.FAINT, true, 0, 1);
        if (!e.on) ui.text(c, "EQ OFF", L + gw / 2, mid - ui.px(37), 27, Ui.FG, true, 0, 0);
        if (taken != null) { // a blue edge all round the graph, not a side bar
            float ed = ui.px(2);
            ui.rect(c, 0, top, w, top + ed, Ui.ACCENT);
            ui.rect(c, 0, bottom - ed, w, bottom, Ui.ACCENT);
            ui.rect(c, 0, top, ed, bottom, Ui.ACCENT);
            ui.rect(c, w - ed, top, w, bottom, Ui.ACCENT);
        }
    }

    private int dim(int color) { return e.on ? color : (color & 0x00FFFFFF) | 0x4D000000; }

    private double target(double f) { return e.parametric ? Eq.paraCurve(e.para, f) : Eq.curve(e.gains(), f); }

    private static float x(double f, float L, float gw) { return (float) (L + Math.log10(f / 20) / 3 * gw); }

    private static float y(double db, float mid, float gh) {
        double d = Math.max(-Eq.MAX_DB - 1, Math.min(Eq.MAX_DB + 1, db));
        return (float) (mid - d / Eq.MAX_DB * (gh / 2));
    }

    private void drawRow(Canvas c, Ui ui, List<T> tools, int row, float y, float w, boolean picking) {
        float total = 0;
        T prev = null;
        for (T tl : tools) {
            if (tl.row != row) continue;
            total += (prev == null ? 0 : ui.px(prev.group != tl.group ? GROUP_GAP : GAP)) + ui.px(tl.w);
            prev = tl;
        }
        float x = (w - total) / 2;
        prev = null;
        for (int i = 0; i < tools.size(); i++) {
            T tl = tools.get(i);
            if (tl.row != row) continue;
            if (prev != null) x += ui.px(prev.group != tl.group ? GROUP_GAP : GAP);
            prev = tl;
            boolean isSel = i == sel, eng = engaged && isSel;
            int f = eng ? (picking ? DELETE : Ui.ACCENT) : picking && tl.band == pick ? DELETE : tl.id.equals("on") && e.on ? Ui.ACCENT : 0;
            boolean off = (tl.id.equals("add") && e.para.size() >= Eq.PARA_MAX) || (tl.id.equals("del") && !undoing() && e.para.size() < 2);
            String ic = tl.id.equals("del") && undoing() ? "undo" : tl.icon;
            WavePage.button(c, ui, x, y, ui.px(tl.w), ic == null ? label(tl, eng) : null, ic, isSel, eng, f, off, false);
            x += ui.px(tl.w);
        }
    }

    private String label(T tl, boolean eng) {
        switch (tl.id) {
            case "on": return e.on ? "ON" : "OFF";
            case "mode": return e.parametric ? "PARAMETRIC" : "GRAPHIC";
            case "preset": return Eq.PRESET_NAMES[e.preset].toUpperCase(java.util.Locale.ROOT);
            case "flat": return e.parametric ? "RESET" : "FLAT";
            default: break;
        }
        if (!e.parametric) return Eq.HZ[tl.band];
        Eq.Band b = e.para.get(tl.band);
        if (!eng) return Eq.hz(b.f);
        switch (param) {
            case 0: return Eq.hz(b.f) + " HZ";
            case 1: return Eq.sign(b.g) + " DB";
            case 2: return String.format(java.util.Locale.ROOT, "%.1f OCT", b.w);
            default: return Eq.SHAPE_SHORT[b.shape];
        }
    }
}
