package app.ydj1000.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers how wide texts are and what they look like. On the Y1 measuring and drawing one line of text takes up to
 * 1 ms, again for every frame, so a list of 15 texts could not scroll at the display's pace. A text drawn a few times
 * becomes an image of its shape, which is then drawn in any colour at almost no cost. Texts that keep changing, like
 * the running time, are drawn the ordinary way. Main thread only.
 */
final class TextCache {
    private static final int LINES = 240, BLOCKS = 40;
    private static final int DRAWS = 3; // drawn this often before an image is made
    private static final int EDGE = 2; // room for letters that reach outside their measured box
    private static final int MAX_SIZE = 1024; // px, safely below the largest image the display chip takes

    /** One line in one size and weight, or a wrapped block. */
    private static final class Shown {
        float width;
        int draws, top;
        Bitmap image;
        StaticLayout layout;
    }

    private static final class Key {
        String text;
        float size, width; // width: of a wrapped block
        boolean bold;
        int color;

        Key set(String text, float size, boolean bold, int color, float width) {
            this.text = text; this.size = size; this.bold = bold; this.color = color; this.width = width;
            return this;
        }
        @Override public int hashCode() { return ((text.hashCode() * 31 + Float.floatToIntBits(size)) * 31 + color) * 31 + (int) width + (bold ? 1 : 0); }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Key)) return false;
            Key k = (Key) o;
            return k.size == size && k.bold == bold && k.color == color && k.width == width && k.text.equals(text);
        }
    }

    /** Drops what was used longest ago. The images are left to the garbage collector: a frame may still show them. */
    private static final class Recent<K> extends LinkedHashMap<K, Shown> {
        private static final long serialVersionUID = 1;
        private final int max;
        Recent(int max) { super(64, 0.75f, true); this.max = max; }
        @Override protected boolean removeEldestEntry(Map.Entry<K, Shown> e) { return size() > max; }
    }

    private final Recent<Key> lines = new Recent<Key>(LINES), blocks = new Recent<Key>(BLOCKS);
    private final Recent<StaticLayout> byLayout = new Recent<StaticLayout>(BLOCKS);
    private final Key look = new Key();
    private final Paint tint = new Paint();

    private Shown line(String s, TextPaint p, boolean bold) {
        Shown e = lines.get(look.set(s, p.getTextSize(), bold, 0, 0));
        if (e == null) {
            e = new Shown();
            e.width = p.measureText(s);
            lines.put(new Key().set(s, p.getTextSize(), bold, 0, 0), e);
        }
        return e;
    }

    float width(String s, TextPaint p, boolean bold) { return line(s, p, bold).width; }

    void draw(Canvas c, String s, float left, float baseline, TextPaint p, boolean bold) {
        Shown e = line(s, p, bold);
        if (e.image == null) {
            if (++e.draws <= DRAWS || e.width > MAX_SIZE) { c.drawText(s, left, baseline, p); return; }
            Paint.FontMetricsInt m = p.getFontMetricsInt();
            e.top = m.top - EDGE;
            e.image = Bitmap.createBitmap((int) Math.ceil(e.width) + EDGE * 2, m.bottom - m.top + EDGE * 2, Bitmap.Config.ALPHA_8);
            int color = p.getColor();
            p.setColor(0xFFFFFFFF);
            new Canvas(e.image).drawText(s, EDGE, -e.top, p);
            p.setColor(color);
        }
        tint.setColor(p.getColor());
        c.drawBitmap(e.image, Math.round(left) - EDGE, Math.round(baseline) + e.top, tint);
    }

    /** Wrapped text, laid out once for each text, style and width. */
    StaticLayout wrap(String s, TextPaint p, boolean bold, int width) {
        Shown e = blocks.get(look.set(s, p.getTextSize(), bold, p.getColor(), width));
        if (e == null) {
            e = new Shown();
            e.layout = new StaticLayout(s, new TextPaint(p), width, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0, false);
            blocks.put(new Key().set(s, p.getTextSize(), bold, p.getColor(), width), e);
            byLayout.put(e.layout, e);
        }
        return e.layout;
    }

    void draw(Canvas c, StaticLayout layout, float x, float y) {
        Shown e = byLayout.get(layout);
        if (e != null && e.image == null && ++e.draws > DRAWS && layout.getWidth() <= MAX_SIZE && layout.getHeight() <= MAX_SIZE) {
            e.image = Bitmap.createBitmap(layout.getWidth() + EDGE * 2, Math.max(1, layout.getHeight()) + EDGE * 2, Bitmap.Config.ALPHA_8);
            Canvas to = new Canvas(e.image);
            to.translate(EDGE, EDGE);
            int color = layout.getPaint().getColor();
            layout.getPaint().setColor(0xFFFFFFFF);
            layout.draw(to);
            layout.getPaint().setColor(color);
        }
        if (e == null || e.image == null) {
            c.save();
            c.translate(x, y);
            layout.draw(c);
            c.restore();
            return;
        }
        tint.setColor(layout.getPaint().getColor());
        c.drawBitmap(e.image, Math.round(x) - EDGE, Math.round(y) - EDGE, tint);
    }
}
