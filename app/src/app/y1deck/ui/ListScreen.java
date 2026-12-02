package app.y1deck.ui;

import android.graphics.Canvas;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Button;
import app.y1deck.Deck;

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

    protected ListScreen(Deck deck) { super(deck); }

    protected abstract List<Row> build();

    @Override public void onShow() { refresh(); }

    public void refresh() {
        rows = build();
        laidOutFor = -1;
        if (sel < 0 || sel >= rows.size() || !rows.get(sel).selectable()) sel = firstSelectable(Math.max(0, sel));
        if (editing >= rows.size() || editing >= 0 && !rows.get(editing).editable()) editing = -1;
        deck.redraw();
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

    @Override public void centre() {
        if (sel < 0) return;
        if (editing >= 0) { editing = -1; refresh(); return; }
        Row row = rows.get(sel);
        if (row.editable()) { editing = sel; deck.redraw(); }
        else row.select();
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

    @Override public boolean animating() { return Math.abs(target - scroll) > 0.5f; }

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
        c.restore();
    }

    /** Keeps the selected row clear of the edges; the first selectable row scrolls fully to the top. */
    private float scrollTarget(Ui ui, float height, float total) {
        float t = target;
        if (sel >= 0) {
            float pad = ui.px(30), rt = tops[sel], rb = tops[sel + 1];
            if (sel == firstSelectable(0)) t = 0;
            else if (rt - pad < t) t = rt - pad;
            else if (rb + pad > t + height) t = rb + pad - height;
        }
        return Math.max(0, Math.min(t, Math.max(0, total - height)));
    }
}
