package app.ydj1000.ui;

import android.graphics.Canvas;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Button;
import app.ydj1000.Deck;

/**
 * A screen made of {@link Row}s: the wheel moves the selection, Centre selects or
 * starts editing a value row, Menu stops editing. Rows are rebuilt on every
 * {@link #refresh()}, so a screen only describes what it shows.
 */
public abstract class ListScreen extends Screen {
    private List<Row> rows = new ArrayList<Row>();
    private float[] tops = new float[1];
    private float laidOutFor = -1;
    private int sel = -1, editing = -1;
    private float scroll, target;

    /** Lists with at least this many grouped rows jump a group at a time when the wheel spins fast. */
    private static final int JUMP_MIN = 12;
    private static final long JUMP_SHOW_MS = 700;
    private int grouped;
    private String jumpLabel;
    private long jumpUntil;

    protected ListScreen(Deck deck) { super(deck); }

    protected abstract List<Row> build();

    @Override public void onShow() { refresh(); }

    /** A list is rebuilt from the live deck, so a new track is enough to make it current. */
    @Override public void trackChanged() { refresh(); }

    public void refresh() {
        rows = build();
        laidOutFor = -1;
        grouped = 0;
        for (Row r : rows) if (group(r) != null) grouped++;
        if (sel < 0 || sel >= rows.size() || !rows.get(sel).selectable()) sel = firstSelectable(Math.max(0, sel));
        if (editing >= rows.size() || editing >= 0 && !rows.get(editing).editable()) editing = -1;
        deck.redraw();
    }

    /** The selected row, or -1. */
    protected int selected() { return sel; }

    /** Selects row {@code i} (after a refresh), for a list that opens on a row other than the first. */
    protected void select(int i) {
        if (i >= 0 && i < rows.size() && rows.get(i).selectable()) { sel = i; deck.redraw(); }
    }

    private int lastSelectable() {
        for (int i = rows.size() - 1; i >= 0; i--) if (rows.get(i).selectable()) return i;
        return -1;
    }

    private int firstSelectable(int from) {
        for (int i = from; i < rows.size(); i++) if (rows.get(i).selectable()) return i;
        for (int i = Math.min(from, rows.size()) - 1; i >= 0; i--) if (rows.get(i).selectable()) return i;
        return -1;
    }

    @Override public boolean wheel(int dir) {
        if (editing >= 0) {
            if (!rows.get(editing).step(dir)) return false;
            refresh();
            return true;
        }
        int steps = deck.accel(), moved = sel;
        String g = steps > 1 && grouped >= JUMP_MIN && sel >= 0 ? group(rows.get(sel)) : null;
        if (g != null) return jump(dir, g);
        for (int s = 0; s < steps; s++) {
            int i = moved + dir;
            while (i >= 0 && i < rows.size() && !rows.get(i).selectable()) i += dir;
            if (i < 0 || i >= rows.size()) break;
            moved = i;
        }
        if (moved == sel) return false;
        sel = moved;
        deck.redraw();
        return true;
    }

    /**
     * The group a row belongs to for fast jumps (the title's first letter, a BPM, a key), or null
     * when the row is in none. Rows of one group must be next to each other.
     */
    protected String group(Row row) { return null; }

    /**
     * A fast spin moves to the first row of the next group, or back to the start of this group
     * and then the one before, and shows the group in a large label.
     */
    private boolean jump(int dir, String g) {
        int to = sel;
        if (dir > 0) {
            for (int i = sel + 1; i < rows.size(); i++) {
                String gi = group(rows.get(i));
                if (gi != null && !gi.equals(g)) { to = i; break; }
            }
        } else {
            int start = groupStart(sel);
            to = start < sel ? start : start > 0 && groupStart(start - 1) >= 0 ? groupStart(start - 1) : start;
        }
        if (to == sel) return false;
        sel = to;
        jumpLabel = group(rows.get(sel));
        jumpUntil = SystemClock.uptimeMillis() + JUMP_SHOW_MS;
        deck.redraw();
        return true;
    }

    /** The first row of the group row {@code i} is in; -1 when it is in none. */
    private int groupStart(int i) {
        String g = group(rows.get(i));
        if (g == null) return -1;
        while (i > 0 && g.equals(group(rows.get(i - 1)))) i--;
        return i;
    }

    @Override public void centre() {
        if (sel < 0) return;
        if (editing >= 0) { editing = -1; refresh(); return; }
        Row row = rows.get(sel);
        if (row.editable()) { editing = sel; deck.redraw(); }
        else {
            row.select();
            // a switch changed in place: rebuild so its check box and any dependent row show the new state
            if (row instanceof Row.Toggle) refresh();
        }
    }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.MENU && !longPress && editing >= 0) {
            editing = -1;
            refresh();
            return true;
        }
        return false;
    }

    protected boolean editing() { return editing >= 0; }

    @Override public boolean animating() { return Math.abs(target - scroll) > 0.5f || SystemClock.uptimeMillis() < jumpUntil; }

    @Override public void draw(Canvas c, Ui ui, float top, float width, float height) {
        int n = rows.size();
        if (laidOutFor != width || tops.length != n + 1) {
            tops = new float[n + 1];
            for (int i = 0; i < n; i++) tops[i + 1] = tops[i] + rows.get(i).height(ui, width);
            laidOutFor = width;
        }
        float total = tops[n];
        target = scrollTarget(ui, height, total);
        scroll += (target - scroll) * 0.4f;
        if (Math.abs(target - scroll) < 0.5f) scroll = target;

        c.save();
        c.clipRect(0, top, width, top + height);
        for (int i = 0; i < n; i++) {
            float y = top + tops[i] - scroll, h = tops[i + 1] - tops[i];
            if (y + h < top) continue;
            if (y > top + height) break;
            Row row = rows.get(i);
            boolean selected = i == sel;
            if (selected) ui.rect(c, 0, y, width, y + h, i == editing ? Ui.SEL_STRONG : Ui.SEL);
            row.draw(c, ui, y, width, h, selected, i == editing);
            if (row.ruled()) ui.rect(c, 0, y + h - 1, width, y + h, Ui.RULE);
        }
        if (total > height + 1) {
            float th = Math.max(ui.px(24), height * height / total);
            float ty = top + (scroll / (total - height)) * (height - th);
            ui.round(c, width - ui.px(6), ty, width - ui.px(2), ty + th, ui.px(2), 0x4DFFFFFF);
        }
        if (jumpLabel != null && SystemClock.uptimeMillis() < jumpUntil) {
            float size = 64, bw = Math.max(ui.px(120), ui.measure(jumpLabel, size, true) + ui.px(48)), bh = ui.px(120);
            float l = (width - bw) / 2, t = top + (height - bh) / 2;
            ui.round(c, l - 1, t - 1, l + bw + 1, t + bh + 1, ui.px(6), Ui.EDGE);
            ui.round(c, l, t, l + bw, t + bh, ui.px(6), Ui.PANEL);
            ui.text(c, jumpLabel, width / 2, ui.baseline(t, bh, size), size, Ui.FG, true, 0, 0);
        }
        c.restore();
    }

    /**
     * Keeps the selected row clear of the edges. The first selectable row scrolls fully to the top
     * and the last fully to the bottom, so notes above or below them are never left cut off at an
     * edge where the wheel cannot reach them.
     */
    private float scrollTarget(Ui ui, float height, float total) {
        float t = target;
        if (sel >= 0) {
            float pad = ui.px(30), rt = tops[sel], rb = tops[sel + 1];
            if (sel == firstSelectable(0)) t = 0;
            else if (sel == lastSelectable()) t = total - height;
            else if (rt - pad < t) t = rt - pad;
            else if (rb + pad > t + height) t = rb + pad - height;
        }
        return Math.max(0, Math.min(t, Math.max(0, total - height)));
    }
}
