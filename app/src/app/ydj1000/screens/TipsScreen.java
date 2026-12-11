package app.ydj1000.screens;

import android.graphics.Canvas;
import android.text.StaticLayout;

import app.ydj1000.Deck;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * How to drive the player without the README: the wheel, the ring, the wave pages, text entry,
 * saving edits and a button that does the wrong thing. One scrolling column.
 */
public final class TipsScreen extends Screen {
    private static final String[][] TIPS = {
        { "Turn and press", "Turn the wheel to move the highlight. Centre opens, plays or starts an edit. Menu goes back." },
        { "The quick menu", "Hold Centre for the ring. Turn to an item and press Centre to use it. Hold Centre on an item to open the page where it is set." },
        { "Home", "Hold Menu to go back to Home from anywhere. On Home, Menu has nowhere back to go." },
        { "Volume", "Hold Play/Pause and turn the wheel. A short press of Play/Pause plays or pauses." },
        { "The wave pages", "On Cues and Grid, Centre or Previous gives the wheel to the playhead, and Next gives it to the zoom. Hold Previous or Next to change track. Centre with Previous or Next zooms." },
        { "Text entry", "Centre types the highlighted character. Previous deletes, Next adds a space, Play finishes. Hold Previous to clear the text; hold Next to jump to the next group of characters." },
        { "Saving edits", "The pencil in the top bar means edits are waiting on the player. Save them in Settings, Edits, Save edits to the export, or turn on Save automatically." },
        { "Lists", "A fast spin jumps by letter, BPM or key. Centre on a track loads and plays it." },
        { "Screen and power", "The screen dims, then turns off. The player powers off after a pause. Both are in Settings, Battery." },
        { "If a button is wrong", "Settings, Buttons, Set up buttons learns what this Y1 sends, one prompt at a time. A step left alone for 12 seconds is skipped." },
    };

    private float scroll, target, maxScroll;
    private Ui ui;

    public TipsScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Tips"; }

    @Override public boolean wheel(int dir) {
        if (ui == null || maxScroll <= 0) return false;
        float step = ui.px(40) * Math.max(1, deck.accel());
        float to = Math.max(0, Math.min(maxScroll, target + dir * step));
        if (to == target) return false;
        target = to;
        deck.redraw();
        return true;
    }

    @Override public boolean animating() { return Math.abs(target - scroll) > 0.5f; }

    @Override public long frameMs() { return 16; }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        this.ui = ui;
        float x = ui.px(20), width = w - ui.px(40), footer = ui.px(30), bottom = top + h - footer;
        float total = total(ui, width);
        maxScroll = Math.max(0, total - (bottom - top));
        if (target > maxScroll) target = maxScroll;
        scroll += (target - scroll) * 0.35f;
        if (Math.abs(target - scroll) < 0.5f) scroll = target;

        c.save();
        c.clipRect(0, top, w, bottom);
        float y = top + ui.px(18) - scroll;
        for (String[] tip : TIPS) {
            StaticLayout head = ui.wrap(tip[0], 23, Ui.FG, true, width);
            ui.draw(c, head, x, y);
            y += head.getHeight() + ui.px(7);
            StaticLayout body = ui.wrap(tip[1], 21, Ui.DIM, false, width);
            ui.draw(c, body, x, y);
            y += body.getHeight() + ui.px(20);
        }
        c.restore();

        if (maxScroll > 0) {
            float track = bottom - top, th = Math.max(ui.px(24), track * track / total);
            float ty = top + (scroll / maxScroll) * (track - th);
            ui.round(c, w - ui.px(6), ty, w - ui.px(2), ty + th, ui.px(2), 0x4DFFFFFF);
        }
        ui.rect(c, 0, bottom, w, bottom + 1, Ui.RULE);
        ui.rect(c, 0, bottom + 1, w, top + h, Ui.BAR);
        ui.text(c, "Turn to scroll · Menu back", x, ui.baseline(bottom + 1, footer - 1, 17), 17, Ui.FAINT, false, 0, -1);
    }

    private static float total(Ui ui, float width) {
        float y = ui.px(18);
        for (String[] tip : TIPS) {
            StaticLayout head = ui.wrap(tip[0], 23, Ui.FG, true, width);
            StaticLayout body = ui.wrap(tip[1], 21, Ui.DIM, false, width);
            y += head.getHeight() + ui.px(7) + body.getHeight() + ui.px(20);
        }
        return y;
    }
}
