package app.ydj1000.screens;

import android.graphics.Canvas;
import android.os.SystemClock;
import android.text.StaticLayout;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/** Full-screen states: reading the export, no export found, or an export that could not be read. */
public final class MessageScreen extends Screen {
    public static final int LOADING = 0, NO_EXPORT = 1, ERROR = 2;
    private final int kind;
    private final String detail;

    public MessageScreen(Deck deck, int kind, String detail) {
        super(deck);
        this.kind = kind;
        this.detail = detail;
    }

    @Override public String title() { return "YDJ-1000"; }

    @Override public void centre() { if (kind != LOADING) deck.host.reread(); }

    @Override public boolean animating() { return kind == LOADING; }

    /** While reading there is nothing to go back to yet, so Menu waits. */
    @Override public boolean press(Button b, boolean longPress) { return kind == LOADING && b == Button.MENU; }

    @Override public boolean quickMenu() { return false; }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        String heading, body;
        switch (kind) {
            case LOADING:
                heading = "Reading your rekordbox export";
                body = "Playlists, My Tags and sort orders.";
                break;
            case NO_EXPORT:
                heading = "No rekordbox export on this player";
                body = "1. Connect the Y1 to your computer.\n2. In rekordbox, export a playlist to the Y1.\n3. Eject it. Press Centre to look again.";
                break;
            default:
                heading = "This export could not be read";
                body = (detail == null ? "" : detail + "\n") + "Export again from rekordbox, then press Centre to try again.";
        }
        float x = ui.px(24), width = w - ui.px(48);
        StaticLayout hl = ui.wrap(heading, 31, Ui.FG, true, width);
        StaticLayout bl = ui.wrap(body, 23, kind == NO_EXPORT ? Ui.FG : Ui.DIM, false, width);
        float total = ui.px(42) + hl.getHeight() + ui.px(12) + bl.getHeight() + (kind == LOADING ? ui.px(30) : 0);
        float y = top + (h - total) / 2;
        ui.icon(c, "usb", x, y, 30, Ui.ACCENT);
        y += ui.px(42);
        ui.draw(c, hl, x, y);
        y += hl.getHeight() + ui.px(12);
        ui.draw(c, bl, x, y);
        if (kind == LOADING) {
            y += bl.getHeight() + ui.px(20);
            ui.round(c, x, y, x + width, y + ui.px(8), ui.px(4), Ui.CONTROL);
            float phase = (SystemClock.uptimeMillis() % 1400) / 1400f, seg = width * 0.3f;
            float l = x + (width + seg) * phase - seg;
            ui.round(c, Math.max(x, l), y, Math.min(x + width, l + seg), y + ui.px(8), ui.px(4), Ui.ACCENT);
        }
    }
}
