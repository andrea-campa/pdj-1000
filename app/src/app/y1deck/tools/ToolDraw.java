package app.y1deck.tools;

import android.graphics.Canvas;
import android.text.StaticLayout;

import java.util.Locale;

import app.y1deck.ui.Ui;

/**
 * The tools' shared layout: a column of big number, unit and lines centred in the body,
 * an optional head bar and a hint bar at the bottom.
 */
final class ToolDraw {
    private ToolDraw() {}

    static final float HINT = 42, HEAD = 42;
    private static final float GAP = 6, LAMP_W = 56, LAMP_H = 16, LAMP_GAP = 10;

    /** One line of the column. lamps >= -1 draws four beat lamps instead of text (-1: none lit). */
    static final class Item {
        final String text; final float size, height; final int color; final boolean bold; final int lamps;
        Item(String text, float size, float height, int color, boolean bold, int lamps) {
            this.text = text; this.size = size; this.height = height; this.color = color; this.bold = bold; this.lamps = lamps;
        }
    }

    static Item big(String s) { return new Item(s, 84, 86, Ui.FG, true, -2); }
    static Item unit(String s) { return new Item(s.toUpperCase(Locale.ROOT), 20, 28, Ui.FAINT, true, -2); }
    static Item line(String s) { return new Item(s, 24, 30, Ui.FG, false, -2); }
    static Item dim(String s) { return new Item(s, 24, 30, Ui.DIM, false, -2); }
    static Item lamps(int lit) { return new Item(null, 0, LAMP_H + 12, 0, false, lit); }

    /** Draws the items centred in the area; empty text lines are skipped. */
    static void column(Canvas c, Ui ui, float top, float w, float h, Item... items) {
        float total = 0;
        int n = 0;
        for (Item it : items) if (it.lamps >= -1 || it.text != null && !it.text.isEmpty()) { total += ui.px(it.height); n++; }
        total += ui.px(GAP) * Math.max(0, n - 1);
        float y = top + (h - total) / 2;
        for (Item it : items) {
            if (it.lamps < -1 && (it.text == null || it.text.isEmpty())) continue;
            float ih = ui.px(it.height);
            if (it.lamps >= -1) lampsAt(c, ui, w / 2, y + ih / 2, it.lamps);
            else {
                float size = ui.fit(it.text, it.size, Math.min(it.size, 18), it.bold, w - ui.px(32));
                ui.text(c, it.text, w / 2, ui.baseline(y, ih, size), size, it.color, it.bold, w - ui.px(32), 0);
            }
            y += ih + ui.px(GAP);
        }
    }

    /** Four beat lamps centred on (cx, cy); the first is the accent. */
    static void lampsAt(Canvas c, Ui ui, float cx, float cy, int lit) {
        float lw = ui.px(LAMP_W), lh = ui.px(LAMP_H), g = ui.px(LAMP_GAP), x = cx - (lw * 4 + g * 3) / 2;
        for (int i = 0; i < 4; i++) {
            int col = i != lit ? 0xFF333333 : i == 0 ? Ui.ACCENT : Ui.FG;
            ui.round(c, x, cy - lh / 2, x + lw, cy + lh / 2, ui.px(2), col);
            x += lw + g;
        }
    }

    static float lampsWidth(Ui ui) { return ui.px(LAMP_W * 4 + LAMP_GAP * 3); }

    static void head(Canvas c, Ui ui, float top, float w, String left, String right) {
        float hh = ui.px(HEAD);
        ui.rect(c, 0, top, w, top + hh, Ui.HEAD);
        ui.rect(c, 0, top + hh - 1, w, top + hh, Ui.RULE);
        float base = ui.baseline(top, hh, 21);
        float rw = right.isEmpty() ? 0 : ui.text(c, right, w - ui.px(14), base, 21, Ui.DIM, true, 0, 1);
        ui.text(c, left, ui.px(14), base, 21, Ui.DIM, true, w - rw - ui.px(40), -1);
    }

    static void hint(Canvas c, Ui ui, float top, float w, float h, String hint) {
        float y = top + h - ui.px(HINT);
        ui.rect(c, 0, y, w, y + 1, Ui.RULE);
        float size = ui.fit(hint, 20, 17, false, w - ui.px(28));
        ui.text(c, hint, ui.px(14), ui.baseline(y, ui.px(HINT), size), size, Ui.FAINT, false, w - ui.px(28), -1);
    }

    /** A paragraph centred in the area. */
    static void paragraph(Canvas c, Ui ui, float top, float w, float h, String text) {
        StaticLayout l = ui.wrap(text, 24, Ui.DIM, false, w - ui.px(48));
        ui.draw(c, l, ui.px(24), top + (h - l.getHeight()) / 2);
    }

    /** +1.25 or −1.25 (with a real minus sign). */
    static String signed(double x, int decimals) {
        return (x >= 0 ? "+" : "−") + String.format(Locale.ROOT, "%." + decimals + "f", Math.abs(x));
    }

    static String one(double x) { return String.format(Locale.ROOT, "%.1f", x); }
}
