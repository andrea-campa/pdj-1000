package app.ydj1000.ui;

import android.graphics.Canvas;

import app.ydj1000.Button;
import app.ydj1000.Deck;

/** One screen of the stack. The Deck draws the status bar; a screen draws the body below it. */
public abstract class Screen {
    protected final Deck deck;

    protected Screen(Deck deck) { this.deck = deck; }

    public abstract String title();

    /** Called each time the screen comes to the top, including on the way back. */
    public void onShow() {}

    /** Called when another screen covers this one or it is closed (stop sounds here). */
    public void onHide() {}

    /** The loaded track changed while this screen was on the stack. */
    public void trackChanged() {}

    /**
     * True when Centre, Prev and Next should act the moment they are pressed, not on release,
     * for screens that time presses (taps, the rhythm game). Holding Centre then does not open
     * the quick menu.
     */
    public boolean instantButtons() { return false; }

    public abstract void draw(Canvas c, Ui ui, float top, float width, float height);

    /** One wheel step. Returns false when nothing could move (an end), so the wheel stays silent. */
    public boolean wheel(int dir) { return false; }

    /** A short Centre press (Centre acts on release so it can also start a chord). */
    public void centre() {}

    /** Return true to take a button over; false lets the Deck apply the global meaning. */
    public boolean press(Button b, boolean longPress) { return false; }

    /** True while the screen needs frames (scrolling, playing waveform). */
    public boolean animating() { return false; }

    /** Time between frames while animating; 0 follows the display. */
    public long frameMs() { return 0; }

    /** True when Centre + Prev/Next/wheel should zoom this screen. */
    public boolean zoomable() { return false; }

    /** False on pages that must not open the quick menu, such as the power spinner or a loading screen. */
    public boolean quickMenu() { return true; }

    /** True when the wheel should make no click now (scrubbing or zooming the waveform, as on an iPod). */
    public boolean quietWheel() { return false; }

    /** Returns false at the widest or closest zoom. */
    public boolean zoom(int dirIn) { return false; }
}
