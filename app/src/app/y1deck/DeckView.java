package app.y1deck;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.View;

import java.util.Calendar;

import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/**
 * The one view of the app. Draws the status bar, the top screen and any message,
 * and asks for frames only while something moves: a playing waveform, a scroll,
 * a transition or a message.
 */
final class DeckView extends View {
    private static final long TRANSITION_MS = 160;
    private static final long REFRESH_MS = 16; // the display draws 60 times a second
    private Deck deck;
    private Ui ui;
    private long transitionStart;
    private int transitionDir;
    private int battery = -1, batteryShown = -2;
    private long clockMinute = -1;
    private String clockText = "", batteryText = "";
    private long batteryRead;

    /** The clock, its zone or its format was set: make its text again. */
    void clockChanged() { clockMinute = -1; invalidate(); }

    DeckView(Context context) {
        super(context);
        setBackgroundColor(Ui.SCREEN);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    private boolean blank;

    void attach(Deck d) { deck = d; }

    /** Blank: draw nothing and request no frames while the backlight is off. */
    void setBlank(boolean on) {
        blank = on;
        invalidate();
    }

    void transition(int dir) {
        transitionDir = dir;
        transitionStart = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        ui = new Ui(w);
    }

    @Override protected void onDraw(Canvas c) {
        if (deck == null || ui == null) return;
        if (blank) {
            c.drawColor(0xFF000000);
            return;
        }
        Screen s = deck.top();
        if (s == null) return;
        float w = getWidth(), h = getHeight(), bar = ui.px(Ui.STATUS);
        long now = SystemClock.uptimeMillis();

        float t = Math.min(1, (now - transitionStart) / (float) TRANSITION_MS);
        boolean moving = t < 1;
        c.save();
        if (moving) {
            float ease = 1 - (1 - t) * (1 - t);
            c.translate(transitionDir * ui.px(28) * (1 - ease), 0);
        }
        s.draw(c, ui, bar, w, h - bar);
        c.restore();

        drawStatus(c, s, w, bar);
        boolean toast = now < deck.toastUntil;
        if (toast) drawToast(c, w, h);
        boolean vol = now < deck.volumeUntil;
        if (vol) drawVolume(c, w, bar, h);

        if (moving || toast || vol) postInvalidateOnAnimation();
        else if (s.animating()) {
            // from the start of this frame to the start of the next, so the time spent drawing counts too
            // and half a refresh early: a timer that ends just after a refresh waits for the next one
            if (s.frameMs() > 0) postInvalidateDelayed(Math.max(1, s.frameMs() - REFRESH_MS / 2 - (SystemClock.uptimeMillis() - now)));
            else postInvalidateOnAnimation();
        }
    }

    private void drawStatus(Canvas c, Screen s, float w, float bar) {
        ui.rect(c, 0, 0, w, bar, Ui.BAR);
        ui.rect(c, 0, bar - 1, w, bar, Ui.RULE);
        // right to left: clock, battery, play state
        // everything on the bar is as tall as the title: text in its size, symbols as tall as its capitals
        final float size = 23, sym = 16;
        float base = ui.baseline(0, bar, size), symTop = base - ui.px(sym), x = w - ui.px(10);
        long minute = System.currentTimeMillis() / 60000; // time zones are whole minutes, so minutes turn over together
        if (minute != clockMinute) { // made once a minute, not every frame
            clockMinute = minute;
            Calendar cal = Calendar.getInstance();
            boolean h24 = android.text.format.DateFormat.is24HourFormat(getContext());
            int hour = cal.get(h24 ? Calendar.HOUR_OF_DAY : Calendar.HOUR);
            clockText = String.format(java.util.Locale.ROOT, h24 ? "%02d:%02d" : "%d:%02d", !h24 && hour == 0 ? 12 : hour, cal.get(Calendar.MINUTE));
        }
        x -= ui.text(c, clockText, x, base, size, Ui.FG, true, 0, 1) + ui.px(10);
        int pct = battery();
        if (pct != batteryShown) { batteryShown = pct; batteryText = pct < 0 ? "" : pct + "%"; }
        if (deck.prefs.batteryPercent()) x -= ui.text(c, batteryText, x, base, size, Ui.DIM, false, 0, 1) + ui.px(6);
        float bw = ui.px(Ui.batteryWidth(sym));
        ui.battery(c, x - bw, symTop, sym, Math.max(0, pct), Ui.DIM);
        x -= bw + ui.px(9);
        if (deck.track() != null) {
            ui.transport(c, deck.playing(), x - ui.px(sym * 0.9f), symTop, sym, Ui.DIM);
            x -= ui.px(sym * 0.9f + 10);
        }
        ui.text(c, s.title(), ui.px(14), base, size, Ui.FG, true, x - ui.px(14), -1);
    }

    private void drawToast(Canvas c, float w, float h) {
        String text = deck.toastText;
        boolean chip = deck.toastChip != null;
        float pad = ui.px(14), chipSize = ui.px(28);
        float tw = 0, maxText = w - ui.px(48) - (chip ? chipSize + ui.px(8) : 0), size = ui.fit(text, 23, 18, true, maxText);
        tw = ui.measure(text, size, true);
        tw = Math.min(tw, maxText);
        float bw = tw + pad * 2 + (chip ? chipSize + ui.px(8) : 0), bh = ui.px(48);
        float left = (w - bw) / 2, top = h - bh - ui.px(14);
        ui.round(c, left - 1, top - 1, left + bw + 1, top + bh + 1, ui.px(6), 0xFF444444);
        ui.round(c, left, top, left + bw, top + bh, ui.px(6), 0xF7282828);
        float x = left + pad;
        if (chip) {
            ui.chip(c, deck.toastChip, x, top + (bh - chipSize) / 2, 28, deck.toastColor);
            x += chipSize + ui.px(8);
        }
        ui.text(c, text, x, ui.baseline(top, bh, size), size, Ui.FG, true, maxText, -1);
    }

    /** The volume bar, in the middle of the screen: opened by holding Play/Pause (Deck.playHold). */
    private void drawVolume(Canvas c, float w, float bar, float h) {
        int v = deck.host.volume(), max = Math.max(1, deck.host.maxVolume());
        float bw = ui.px(340), bh = ui.px(78), left = (w - bw) / 2, top = bar + (h - bar - bh) / 2, pad = ui.px(20);
        ui.round(c, left - 1, top - 1, left + bw + 1, top + bh + 1, ui.px(6), 0xFF444444);
        ui.round(c, left, top, left + bw, top + bh, ui.px(6), 0xF7282828);
        ui.icon(c, v > 0 ? "speaker" : "mute", left + pad, top + (bh - ui.px(26)) / 2, 26, Ui.FG);
        String label = v == 0 ? "Off" : Math.round(v * 100f / max) + "%";
        float lw = ui.px(58), tx = left + pad + ui.px(26 + 14), tr = left + bw - pad - lw - ui.px(14), ty = top + bh / 2 - ui.px(4);
        ui.round(c, tx, ty, tr, ty + ui.px(8), ui.px(4), 0xFF3A3A3A);
        if (v > 0) ui.round(c, tx, ty, tx + (tr - tx) * v / max, ty + ui.px(8), ui.px(4), Ui.FG);
        ui.text(c, label, left + bw - pad, ui.baseline(top, bh, 25), 25, Ui.FG, true, 0, 1);
    }

    /** Battery level, read at most once a minute from the sticky broadcast (no receiver kept). */
    private int battery() {
        long now = SystemClock.uptimeMillis();
        if (battery < 0 || now - batteryRead > 60_000) {
            Intent i = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                battery = level < 0 || scale <= 0 ? -1 : level * 100 / scale;
            }
            batteryRead = now;
        }
        return battery;
    }
}
