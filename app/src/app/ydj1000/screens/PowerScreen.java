package app.ydj1000.screens;

import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.Helper;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/** A spinner from the moment Turn off or Restart is chosen until the screen goes dark. The buttons do nothing meanwhile. */
public final class PowerScreen extends Screen {
    /** Android stops its apps and the card first, which takes a few seconds. After this long it is not going to happen. */
    private static final int GIVE_UP_MS = 45_000;
    private static final int TURN_MS = 1000;

    private final String what;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable giveUp = this::failed;

    /** what: "off" or "restart", see Helper. */
    public PowerScreen(Deck deck, String what) {
        super(deck);
        this.what = what;
    }

    @Override public String title() { return "YDJ-1000"; }

    @Override public void onShow() {
        main.postDelayed(giveUp, GIVE_UP_MS);
        android.content.Context ctx = deck.host.context();
        // not on this thread: the helper may have to start, and the spinner would stand still
        new Thread(() -> { if (!Helper.call(ctx, what, null)) main.post(giveUp); }, "power").start();
    }

    @Override public void onHide() { main.removeCallbacks(giveUp); }

    private void failed() {
        if (deck.top() != this) return;
        deck.back();
        deck.toast("The Y1 did not react");
    }

    @Override public boolean press(Button b, boolean longPress) { return true; }

    @Override public boolean quickMenu() { return false; }

    @Override public boolean animating() { return true; }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        float radius = ui.px(34), text = ui.px(64), y = top + (h - 2 * radius - text) / 2;
        ui.spinner(c, w / 2, y + radius, radius, ui.px(7), (SystemClock.uptimeMillis() % TURN_MS) / (float) TURN_MS);
        ui.text(c, what.equals("off") ? "Turning off…" : "Restarting…", w / 2, ui.baseline(y + 2 * radius + ui.px(16), text - ui.px(16), 28), 28, Ui.FG, true, w - ui.px(48), 0);
    }
}
