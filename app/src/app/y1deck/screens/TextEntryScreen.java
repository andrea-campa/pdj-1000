package app.y1deck.screens;

import android.graphics.Canvas;
import android.text.StaticLayout;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/**
 * Typing on a click wheel: turn to pick a character, Centre types it, Prev deletes,
 * Next adds a space. "Done" saves; Menu leaves without saving. A search ({@link #search}) hands
 * the text on instead, and the saver puts its result screen in this one's place.
 */
public final class TextEntryScreen extends Screen {
    public interface Saver { void save(String text); }

    private static final String[] CHARS;
    static {
        String set = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,-!?'&()/:#";
        CHARS = new String[set.length() + 3];
        CHARS[0] = "Done";
        CHARS[1] = "⌫";
        CHARS[2] = "Space";
        for (int i = 0; i < set.length(); i++) CHARS[i + 3] = String.valueOf(set.charAt(i));
    }

    private final String title, initial;
    private final int max;
    private final Saver saver;
    private final boolean search;
    private final StringBuilder text;
    private int at = 3;

    public TextEntryScreen(Deck deck, String title, String initial, int max, Saver saver) {
        this(deck, title, initial, max, saver, false);
    }

    /** Text for a search: Done passes it to {@code then}, which replaces this screen (deck.replaceTop). Mock: v.opens. */
    public static TextEntryScreen search(Deck deck, String initial, Saver then) {
        return new TextEntryScreen(deck, "Search", initial, 40, then, true);
    }

    private TextEntryScreen(Deck deck, String title, String initial, int max, Saver saver, boolean search) {
        super(deck);
        this.search = search;
        this.title = title;
        this.initial = initial == null ? "" : initial;
        this.max = max;
        this.saver = saver;
        this.text = new StringBuilder(this.initial);
    }

    @Override public String title() { return title; }

    @Override public boolean wheel(int dir) {
        at = wrap(at + dir * deck.accel()); // the alphabet goes round, so there is no end
        deck.redraw();
        return true;
    }

    @Override public void centre() { type(CHARS[at]); }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.PREV || b == Button.NEXT) {
            if (!longPress) type(b == Button.PREV ? "⌫" : "Space");
            return true;
        }
        if (b == Button.MENU && !longPress) {
            deck.back(); // Menu leaves without saving; no popup says so
            return true;
        }
        return false;
    }

    private void type(String ch) {
        switch (ch) {
            case "Done":
                if (search) {
                    if (text.toString().trim().isEmpty()) { deck.toast("Type something to search for"); return; }
                    saver.save(text.toString().trim());
                    return;
                }
                saver.save(text.toString().trim());
                deck.back();
                return;
            case "⌫":
                if (text.length() > 0) text.setLength(text.length() - 1);
                break;
            default:
                if (text.length() >= max) { deck.toast(max + " characters at most"); return; }
                text.append(ch.equals("Space") ? " " : ch);
        }
        deck.redraw();
    }

    private static int wrap(int i) { return ((i % CHARS.length) + CHARS.length) % CHARS.length; }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        float hint = ui.px(34), strip = ui.px(76), boxH = h - hint - strip;
        ui.rect(c, 0, top, w, top + boxH, Ui.HEAD);
        boolean empty = text.length() == 0;
        StaticLayout layout = ui.wrap(empty ? "Turn the wheel to pick a letter" : text + "|", 23, empty ? Ui.FAINT : Ui.FG, false, w - ui.px(32));
        c.save();
        c.clipRect(0, top, w, top + boxH);
        ui.draw(c, layout, ui.px(16), top + ui.px(14) - Math.max(0, layout.getHeight() - (boxH - ui.px(28))));
        c.restore();

        float sy = top + boxH;
        ui.rect(c, 0, sy, w, sy + 1, Ui.RULE);
        float cx = w / 2, cy = sy + strip / 2, cell = ui.px(52);
        for (int d = -3; d <= 3; d++) {
            String ch = CHARS[wrap(at + d)];
            boolean word = ch.length() > 1, on = d == 0;
            float x = cx + d * cell + (d == 0 ? 0 : Math.signum(d) * ui.px(6));
            if (on) ui.round(c, x - ui.px(word ? 36 : 29), cy - ui.px(32), x + ui.px(word ? 36 : 29), cy + ui.px(32), ui.px(2), Ui.SEL_STRONG);
            float size = word ? (on ? 20 : 15) : (on ? 32 : 25);
            ui.text(c, ch, x, ui.baseline(cy - ui.px(32), ui.px(64), size), size, on ? Ui.FG : Ui.DIM, true, word ? cell * (on ? 1.4f : 0.95f) : 0, 0);
        }
        float hy = sy + strip;
        ui.rect(c, 0, hy, w, hy + 1, Ui.RULE);
        float base = ui.baseline(hy, hint, 14);
        float cw = ui.text(c, text.length() + "/" + max, w - ui.px(14), base, 14, Ui.FAINT, false, 0, 1);
        ui.text(c, "Centre types · ◀ delete · ▶ space · Menu cancels", ui.px(14), base, 14, Ui.FAINT, false, w - cw - ui.px(40), -1);
    }
}
