package app.ydj1000.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/**
 * Colours, type and drawing helpers. Every size is given in reference pixels of the
 * Y1's 480x360 screen and scaled by {@link #u}, so layouts match the design on any
 * density. Text uses Roboto Condensed, which Android 4.2 ships.
 */
public final class Ui {
    // rekordbox greys
    public static final int SCREEN = 0xFF161616, BAR = 0xFF262626, HEAD = 0xFF1D1D1D, RULE = 0xFF2B2B2B, WAVE_BG = 0xFF0E0E0E;
    public static final int FG = 0xFFF2F2F2, DIM = 0xFFCDD2D8, FAINT = 0xFFA9B0B9, OFF = 0xFF474747;
    public static final int ACCENT = 0xFF3D9BFF, SEL = 0xFF25405F, SEL_STRONG = 0xFF2F5685, OK = 0xFF52D37E, DANGER = 0xFFFF6B5E, INK = 0xFF0A0A0A;
    // surfaces and edges, so a grey has one name and one job
    public static final int SURFACE = 0xFF2A2A2A;    // artwork and media placeholders
    public static final int CONTROL = 0xFF2C2C2C;    // buttons, chips, wells
    public static final int EDGE = 0xFF3A3A3A;       // control outlines, meter tracks, panel edges
    public static final int EDGE_STRONG = 0xFF6E6E6E; // switch outline, the zero line
    public static final int GHOST = 0xFF5E5E5E;      // placeholder icons
    public static final int MUTED = 0xFF8E8E8E;      // free cue pad letters
    public static final int SCRIM = 0xF2101010;      // the quick menu over a page
    public static final int PANEL = 0xF7282828;      // toast, volume and jump panels
    public static final int PLATE = 0xC7000000;      // small label plates over the waveform

    /** rekordbox track colours, index 1..8 as stored in export.pdb. */
    public static final int[] TRACK_COLORS = { 0, 0xFFF35FB0, 0xFFEF4444, 0xFFF59331, 0xFFEBCB2F, 0xFF43C463, 0xFF2EC4C9, 0xFF3D7FF2, 0xFF9D63F2 };
    public static final String[] TRACK_COLOR_NAMES = { "None", "Pink", "Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple" };
    /** Hot cue colours offered when editing a cue. */
    public static final int[] CUE_COLORS = { 0xFF28E214, 0xFF2EC4C9, 0xFF3D7FF2, 0xFF9D63F2, 0xFFF35FB0, 0xFFF59331, 0xFFEBCB2F, 0xFFEF4444 };
    public static final String[] CUE_COLOR_NAMES = { "Green", "Aqua", "Blue", "Purple", "Pink", "Orange", "Yellow", "Red" };

    public static final float WIDTH = 480, STATUS = 36;

    public final float u;
    private final Typeface regular = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextCache cache = new TextCache();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    public Ui(float widthPx) {
        u = widthPx / WIDTH;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    public float px(float ref) { return ref * u; }

    public void rect(Canvas c, float l, float t, float r, float b, int color) {
        fill.setColor(color);
        c.drawRect(l, t, r, b, fill);
    }

    public void round(Canvas c, float l, float t, float r, float b, float radius, int color) {
        fill.setColor(color);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, fill);
    }

    public void dot(Canvas c, float cx, float cy, float radius, int color) {
        fill.setColor(color);
        c.drawCircle(cx, cy, radius, fill);
    }

    public void ring(Canvas c, float cx, float cy, float radius, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawCircle(cx, cy, radius - width / 2, stroke);
    }

    /** A ring with a lit quarter; turn, 0 to 1, is how far round it has come. */
    public void spinner(Canvas c, float cx, float cy, float radius, float width, float turn) {
        ring(c, cx, cy, radius, width, RULE);
        stroke.setColor(ACCENT);
        float r = radius - width / 2;
        rect.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(rect, turn * 360 - 90, 90, false, stroke);
    }

    private TextPaint paint(float sizeRef, boolean isBold, int color) {
        text.setTypeface(isBold ? bold : regular);
        text.setTextSize(px(sizeRef));
        text.setColor(color);
        return text;
    }

    public float measure(CharSequence s, float sizeRef, boolean isBold) {
        return cache.width(s.toString(), paint(sizeRef, isBold, FG), isBold);
    }

    /** The largest size from {@code sizeRef} down to {@code minRef} at which the text fits; at minRef it may still not. */
    public float fit(CharSequence s, float sizeRef, float minRef, boolean isBold, float maxWidth) {
        float size = sizeRef;
        while (size > minRef && measure(s, size, isBold) > maxWidth) size = Math.max(minRef, size - 1);
        return size;
    }

    /** One line of text, ellipsized to maxWidth (0 = no limit). align: -1 left, 0 centre, 1 right of x. Returns drawn width. */
    public float text(Canvas c, CharSequence s, float x, float baseline, float sizeRef, int color, boolean isBold, float maxWidth, int align) {
        if (s == null || s.length() == 0) return 0;
        TextPaint p = paint(sizeRef, isBold, color);
        String fitted = s.toString();
        float w = cache.width(fitted, p, isBold);
        if (maxWidth > 0 && w > maxWidth) {
            fitted = fitted(s, p, sizeRef, isBold, maxWidth).toString();
            w = cache.width(fitted, p, isBold);
        }
        float left = align < 0 ? x : align == 0 ? x - w / 2 : x - w;
        cache.draw(c, fitted, left, baseline, p, isBold);
        return w;
    }

    // Shortened text is remembered, so a long title drawn every frame is cut only once.
    private static final int FIT_SLOTS = 16;
    private final CharSequence[] fitIn = new CharSequence[FIT_SLOTS], fitOut = new CharSequence[FIT_SLOTS];
    private final float[] fitKey = new float[FIT_SLOTS];
    private int fitNext;

    private CharSequence fitted(CharSequence s, TextPaint p, float sizeRef, boolean bold, float maxWidth) {
        float key = maxWidth * 1000 + sizeRef * 2 + (bold ? 1 : 0);
        for (int i = 0; i < FIT_SLOTS; i++) if (fitIn[i] == s && fitKey[i] == key) return fitOut[i];
        CharSequence out = TextUtils.ellipsize(s, p, maxWidth, TextUtils.TruncateAt.END);
        fitIn[fitNext] = s; fitKey[fitNext] = key; fitOut[fitNext] = out;
        fitNext = (fitNext + 1) % FIT_SLOTS;
        return out;
    }

    /** Wrapped text; draw it with {@link #draw(Canvas, StaticLayout, float, float)}. */
    public StaticLayout wrap(CharSequence s, float sizeRef, int color, boolean isBold, float width) {
        return cache.wrap(s.toString(), paint(sizeRef, isBold, color), isBold, (int) Math.max(1, width));
    }

    public void draw(Canvas c, StaticLayout layout, float x, float y) {
        cache.draw(c, layout, x, y);
    }

    /** Baseline that vertically centres text of this size in a band. */
    public float baseline(float top, float height, float sizeRef) {
        Paint.FontMetrics m = paint(sizeRef, false, FG).getFontMetrics();
        return top + height / 2 - (m.ascent + m.descent) / 2;
    }

    /** Line icons on a 16x16 grid, drawn at sizeRef. */
    @SuppressWarnings("fallthrough") // repeat1 has a tick and then the repeat arrows
    public void icon(Canvas c, String name, float x, float y, float sizeRef, int color) {
        float s = px(sizeRef) / 16f;
        stroke.setColor(color);
        stroke.setStrokeWidth(1.7f * s);
        path.reset();
        switch (name) {
            case "now": line(0.5f, 8, 3, 8); line(5, 5, 5, 11); line(8, 2, 8, 14); line(11, 5, 11, 11); line(14, 7, 14, 9); break;
            case "list": line(2, 4, 14, 4); line(2, 8, 14, 8); line(2, 12, 9, 12); break;
            case "note": path.moveTo(6, 12); path.lineTo(6, 3); path.lineTo(14, 1.5f); path.lineTo(14, 10.5f);
                path.addCircle(4, 12, 2, Path.Direction.CW); path.addCircle(12, 10.5f, 2, Path.Direction.CW); break;
            case "tag": path.moveTo(2, 2); path.lineTo(8, 2); path.lineTo(14, 8); path.lineTo(8, 14); path.lineTo(2, 8); path.close();
                path.addCircle(5.5f, 5.5f, 1, Path.Direction.CW); break;
            case "filter": path.moveTo(2, 3); path.lineTo(14, 3); path.lineTo(9.5f, 8.5f); path.lineTo(9.5f, 13); path.lineTo(6.5f, 14.5f); path.lineTo(6.5f, 8.5f); path.close(); break;
            case "gear": line(2, 4, 14, 4); line(2, 8, 14, 8); line(2, 12, 14, 12);
                path.addCircle(5, 4, 1.6f, Path.Direction.CW); path.addCircle(10.5f, 8, 1.6f, Path.Direction.CW); path.addCircle(7, 12, 1.6f, Path.Direction.CW); break;
            case "eq": line(4, 2, 4, 14); line(8, 2, 8, 14); line(12, 2, 12, 14); // three sliders
                path.addCircle(4, 10, 1.6f, Path.Direction.CW); path.addCircle(8, 5, 1.6f, Path.Direction.CW); path.addCircle(12, 9, 1.6f, Path.Direction.CW); break;
            case "cue": path.addRoundRect(new android.graphics.RectF(2, 2, 14, 14), 2.5f, 2.5f, Path.Direction.CW);
                line(5, 8, 11, 8); line(8, 5, 8, 11); break; // a hot cue pad with a plus
            case "back": path.moveTo(5.5f, 3); path.lineTo(2, 8); path.lineTo(5.5f, 13); path.lineTo(14, 13); path.lineTo(14, 3); path.close();
                line(8, 6, 11.5f, 9.5f); line(11.5f, 6, 8, 9.5f); break; // backspace
            case "memory": path.moveTo(4, 1.8f); path.lineTo(12, 1.8f); path.lineTo(12, 14.2f); path.lineTo(8, 10.8f); path.lineTo(4, 14.2f); path.close(); break; // a bookmark
            case "star": { // five points, drawn as one outline
                for (int k = 0; k < 10; k++) {
                    double a = -Math.PI / 2 + k * Math.PI / 5;
                    float r = k % 2 == 0 ? 7 : 3, px = 8 + (float) Math.cos(a) * r, py = 8.6f + (float) Math.sin(a) * r;
                    if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close(); break;
            }
            case "sun": path.addCircle(8, 8, 3, Path.Direction.CW);
                for (int k = 0; k < 8; k++) {
                    double a = k * Math.PI / 4;
                    float cx = (float) Math.cos(a), sy = (float) Math.sin(a);
                    line(8 + cx * 5, 8 + sy * 5, 8 + cx * 7, 8 + sy * 7);
                }
                break;
            case "screen": path.addRoundRect(new android.graphics.RectF(1.5f, 2.5f, 14.5f, 11.5f), 1.5f, 1.5f, Path.Direction.CW); line(5.5f, 14, 10.5f, 14); break;
            case "folder": path.moveTo(2, 4); path.lineTo(6, 4); path.lineTo(7.5f, 5.5f); path.lineTo(14, 5.5f); path.lineTo(14, 13); path.lineTo(2, 13); path.close(); break;
            case "tools": path.addRect(2.5f, 2.5f, 7, 7, Path.Direction.CW); path.addRect(9, 2.5f, 13.5f, 7, Path.Direction.CW);
                path.addRect(2.5f, 9, 7, 13.5f, Path.Direction.CW); path.addRect(9, 9, 13.5f, 13.5f, Path.Direction.CW); break;
            case "games": path.addRoundRect(new android.graphics.RectF(1.5f, 4.5f, 14.5f, 11.5f), 3, 3, Path.Direction.CW);
                line(4.5f, 8, 7, 8); line(5.75f, 6.75f, 5.75f, 9.25f); path.addCircle(11, 7, 0.6f, Path.Direction.CW); path.addCircle(12, 9, 0.6f, Path.Direction.CW); break;
            case "mix": path.addCircle(6, 8, 4.5f, Path.Direction.CW); path.addCircle(10, 8, 4.5f, Path.Direction.CW); break;
            case "search": path.addCircle(6.5f, 6.5f, 4.5f, Path.Direction.CW); line(10, 10, 14, 14); break;
            case "browse": path.addRect(2, 2.5f, 6, 6.5f, Path.Direction.CW); line(8.5f, 4.5f, 14, 4.5f);
                path.addRect(2, 9.5f, 6, 13.5f, Path.Direction.CW); line(8.5f, 11.5f, 14, 11.5f); break;
            // the wave pages
            case "playhead": line(8, 3, 8, 14); path.moveTo(5.5f, 1.5f); path.lineTo(10.5f, 1.5f); path.lineTo(8, 4); path.close();
                line(5, 8.5f, 1.5f, 8.5f); path.moveTo(3, 7); path.lineTo(1.5f, 8.5f); path.lineTo(3, 10);
                line(11, 8.5f, 14.5f, 8.5f); path.moveTo(13, 7); path.lineTo(14.5f, 8.5f); path.lineTo(13, 10); break;
            case "zoom": path.addCircle(6.5f, 6.5f, 4.5f, Path.Direction.CW); line(10, 10, 14, 14); line(4.5f, 6.5f, 8.5f, 6.5f); line(6.5f, 4.5f, 6.5f, 8.5f); break;
            case "trash": line(2.5f, 4, 13.5f, 4); path.moveTo(6, 4); path.lineTo(6, 2.5f); path.lineTo(10, 2.5f); path.lineTo(10, 4);
                path.moveTo(4, 4); path.lineTo(4.7f, 13.5f); path.lineTo(11.3f, 13.5f); path.lineTo(12, 4); line(6.8f, 6.5f, 6.8f, 11); line(9.2f, 6.5f, 9.2f, 11); break;
            case "undo": path.moveTo(5, 3.5f); path.lineTo(2, 6.5f); path.lineTo(5, 9.5f); path.moveTo(2.5f, 6.5f); path.lineTo(9.5f, 6.5f);
                path.arcTo(new android.graphics.RectF(6, 6.5f, 13, 13.5f), -90, 180); path.lineTo(6, 13.5f); break;
            // volume bar and the equalizer
            case "speaker": path.moveTo(2, 6); path.lineTo(5, 6); path.lineTo(9, 3); path.lineTo(9, 13); path.lineTo(5, 10); path.lineTo(2, 10); path.close();
                path.arcTo(new android.graphics.RectF(7.5f, 4.5f, 14.5f, 11.5f), -60, 120, true); path.arcTo(new android.graphics.RectF(6.8f, 2, 18.8f, 14), -48, 96, true); break;
            case "mute": path.moveTo(2, 6); path.lineTo(5, 6); path.lineTo(9, 3); path.lineTo(9, 13); path.lineTo(5, 10); path.lineTo(2, 10); path.close();
                line(11, 6, 15, 10); line(15, 6, 11, 10); break;
            case "plus": line(8, 3, 8, 13); line(3, 8, 13, 8); break;
            case "shuffle": path.moveTo(2, 4.5f); path.lineTo(4.5f, 4.5f); path.lineTo(10, 11.5f); path.lineTo(14, 11.5f);
                path.moveTo(2, 11.5f); path.lineTo(4.5f, 11.5f); path.lineTo(10, 4.5f); path.lineTo(14, 4.5f);
                path.moveTo(12, 2.5f); path.lineTo(14, 4.5f); path.lineTo(12, 6.5f); path.moveTo(12, 9.5f); path.lineTo(14, 11.5f); path.lineTo(12, 13.5f); break;
            // fall through: the arrows of repeat
            case "repeat1": line(8, 6.9f, 8, 9.1f);
            case "repeat": path.moveTo(2, 8); path.lineTo(2, 4.5f); path.lineTo(13, 4.5f); path.moveTo(11, 2.5f); path.lineTo(13, 4.5f); path.lineTo(11, 6.5f);
                path.moveTo(14, 8); path.lineTo(14, 11.5f); path.lineTo(3, 11.5f); path.moveTo(5, 9.5f); path.lineTo(3, 11.5f); path.lineTo(5, 13.5f); break;
            case "chev": path.moveTo(6, 3); path.lineTo(11, 8); path.lineTo(6, 13); break;
            case "check": path.moveTo(3.5f, 8.5f); path.lineTo(6.5f, 11.5f); path.lineTo(12.5f, 4.5f); break;
            case "bt": path.moveTo(4.5f, 5); path.lineTo(11.5f, 11); path.lineTo(8, 14); path.lineTo(8, 2); path.lineTo(11.5f, 5); path.lineTo(4.5f, 11); break;
            case "moon": path.arcTo(new android.graphics.RectF(2, 2, 14, 14), 18, 234, true);
                path.arcTo(new android.graphics.RectF(5.52f, -0.72f, 16.72f, 10.48f), 207.4f, -144.8f); path.close(); break;
            case "pencil": path.moveTo(2, 14); path.lineTo(3, 10.2f); path.lineTo(10.7f, 2.5f); path.lineTo(13.5f, 5.3f); path.lineTo(5.8f, 13); path.close(); break;
            case "headphones": path.moveTo(1.7f, 11); path.lineTo(1.7f, 8); path.arcTo(new android.graphics.RectF(1.7f, 1.7f, 14.3f, 14.3f), 180, 180); path.lineTo(14.3f, 11);
                path.addRoundRect(new android.graphics.RectF(1.7f, 9.3f, 4.6f, 14.6f), 1, 1, Path.Direction.CW);
                path.addRoundRect(new android.graphics.RectF(11.4f, 9.3f, 14.3f, 14.6f), 1, 1, Path.Direction.CW); break;
            case "usb": line(8, 1.5f, 8, 11.5f); path.moveTo(5, 4.5f); path.lineTo(8, 1.5f); path.lineTo(11, 4.5f);
                path.moveTo(4, 8); path.lineTo(4, 10); path.lineTo(8, 12); path.lineTo(12, 10); path.lineTo(12, 7.5f); path.addCircle(8, 13.5f, 1.4f, Path.Direction.CW); break;
            default: return;
        }
        c.save();
        c.translate(x, y);
        c.scale(s, s);
        stroke.setStrokeWidth(1.7f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private void line(float x1, float y1, float x2, float y2) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
    }

    /** Play / pause glyph for the status bar and track rows. */
    public void transport(Canvas c, boolean playing, float x, float y, float hRef, int color) {
        float h = px(hRef), w = h * 0.9f;
        fill.setColor(color);
        if (playing) {
            path.reset();
            path.moveTo(x, y);
            path.lineTo(x + w, y + h / 2);
            path.lineTo(x, y + h);
            path.close();
            c.drawPath(path, fill);
        } else {
            c.drawRect(x, y, x + w * 0.33f, y + h, fill);
            c.drawRect(x + w * 0.66f, y, x + w, y + h, fill);
        }
    }

    /** Reference width of a battery with a body {@code hRef} tall, with its tip. */
    public static float batteryWidth(float hRef) { return hRef * 1.7f + 3; }

    public void battery(Canvas c, float x, float y, float hRef, int percent, int color) {
        float w = px(hRef * 1.7f), h = px(hRef);
        stroke.setColor(color);
        stroke.setStrokeWidth(px(1.5f));
        rect.set(x, y, x + w, y + h);
        c.drawRoundRect(rect, px(2), px(2), stroke);
        rect(c, x + px(3), y + px(3), x + px(3) + (w - px(6)) * Math.max(0, Math.min(100, percent)) / 100f, y + h - px(3), color);
        rect(c, x + w + px(1), y + h * 0.3f, x + w + px(3), y + h * 0.7f, color);
    }

    /** The charging bolt over a battery, with a dark edge so it shows on a full and on an empty one. */
    public void bolt(Canvas c, float cx, float cy, float hRef) {
        float s = px(hRef) / 16f;
        path.reset();
        path.moveTo(cx + 1.8f * s, cy - 7.5f * s);
        path.lineTo(cx - 4.2f * s, cy + 1.2f * s);
        path.lineTo(cx - 0.6f * s, cy + 1.2f * s);
        path.lineTo(cx - 1.8f * s, cy + 7.5f * s);
        path.lineTo(cx + 4.2f * s, cy - 1.2f * s);
        path.lineTo(cx + 0.6f * s, cy - 1.2f * s);
        path.close();
        stroke.setColor(BAR);
        stroke.setStrokeWidth(px(3));
        c.drawPath(path, stroke);
        fill.setColor(FG);
        c.drawPath(path, fill);
    }

    /** Lettered square used for cue chips. */
    public void chip(Canvas c, String letter, float x, float y, float sizeRef, int color) {
        float s = px(sizeRef);
        round(c, x, y, x + s, y + s, px(2), color);
        text(c, letter, x + s / 2, baseline(y, s, sizeRef * 0.8f), sizeRef * 0.8f, INK, true, 0, 0);
    }

    /** "★★★☆☆" drawn as filled and empty stars. */
    public void stars(Canvas c, int rating, float x, float baseline, float sizeRef) {
        float step = measure("★", sizeRef, false) + px(2);
        for (int i = 0; i < 5; i++) text(c, "★", x + i * step, baseline, sizeRef, i < rating ? FG : OFF, false, 0, -1);
    }

    public static String time(int ms, boolean tenths) {
        int t = Math.max(0, ms);
        int s = t / 1000;
        String base = (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
        return tenths ? base + "." + (t / 100 % 10) : base;
    }
}
