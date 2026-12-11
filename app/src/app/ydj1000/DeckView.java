package app.ydj1000;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.View;

import java.util.Calendar;

import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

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

    private static final long BLINK_MS = 500;
    private Bt bt;
    private final Runnable blink = this::invalidate;

    void attach(Deck d) {
        deck = d;
        bt = Bt.get(getContext());
        bt.listenBar(this::invalidate);
    }

    /** Frames while dimmed: 20 a second instead of the playing waveform's 30. */
    private static final long DIM_FRAME_MS = 50;
    private boolean dimmed;

    void setDimmed(boolean on) { dimmed = on; }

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
        if (deck.quick != null) drawQuick(c, w, bar, h);
        boolean toast = now < deck.toastUntil;
        if (toast) drawToast(c, w, h);
        boolean vol = now < deck.volumeUntil;
        if (vol) drawVolume(c, w, bar, h);

        if (moving || toast || vol) postInvalidateOnAnimation();
        else if (s.animating()) {
            // from the start of this frame to the start of the next, so the time spent drawing counts too
            // and half a refresh early: a timer that ends just after a refresh waits for the next one
            long frame = dimmed ? Math.max(s.frameMs(), DIM_FRAME_MS) : s.frameMs(); // nobody reads a dimmed screen closely
            if (frame > 0) postInvalidateDelayed(Math.max(1, frame - REFRESH_MS / 2 - (SystemClock.uptimeMillis() - now)));
            else postInvalidateOnAnimation();
        } else if (bt.status() == Bt.BUSY) {
            removeCallbacks(blink); // one at a time, however often the screen was drawn in between
            postDelayed(blink, BLINK_MS - now % BLINK_MS);
        }
    }

    private void drawStatus(Canvas c, Screen s, float w, float bar) {
        ui.rect(c, 0, 0, w, bar, Ui.BAR);
        ui.rect(c, 0, bar - 1, w, bar, Ui.RULE);
        // right to left: clock, battery, Bluetooth, play state, then what is on at the moment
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
        boolean low = pct >= 0 && pct <= LOW_BATTERY && !plugged;
        if (pct != batteryShown) { batteryShown = pct; batteryText = pct < 0 ? "" : pct + "%"; }
        if (deck.prefs.batteryPercent()) x -= ui.text(c, batteryText, x, base, size, low ? Ui.DANGER : Ui.DIM, false, 0, 1) + ui.px(6);
        float bw = ui.px(Ui.batteryWidth(sym));
        ui.battery(c, x - bw, symTop, sym, Math.max(0, pct), low ? Ui.DANGER : Ui.DIM);
        if (plugged) ui.bolt(c, x - bw + ui.px(sym * 0.85f), symTop + ui.px(sym / 2), sym);
        x -= bw + ui.px(9);
        int b = bt.status();
        if (b == Bt.CONNECTED) {
            ui.icon(c, "headphones", x - ui.px(sym), symTop - ui.px(0.5f), sym, Ui.DIM);
            x -= ui.px(sym + 10);
        } else if (b != Bt.OFF) { // steady: on, blinking: busy
            boolean dim = b == Bt.BUSY && SystemClock.uptimeMillis() / BLINK_MS % 2 == 1;
            float iw = ui.px(sym * 0.64f), in = sym * 1.17f; // the symbol fills only the middle of its icon
            ui.icon(c, "bt", x - iw - ui.px(in * 0.228f), symTop - ui.px(in * 0.072f), in, dim ? Ui.OFF : Ui.DIM);
            x -= iw + ui.px(10);
        }
        if (deck.track() != null && deck.playing()) { // only while playing: a pause glyph here read like a button
            ui.transport(c, true, x - ui.px(sym * 0.9f), symTop, sym, Ui.ACCENT);
            x -= ui.px(sym * 0.9f + 10);
        }
        x = drawExtras(c, s, x, base, symTop, size, sym);
        ui.text(c, s.title(), ui.px(10), base, size, Ui.FG, true, x - ui.px(10), -1);
    }

    /** The title keeps at least this much of the bar; a longer one is cut before the symbols are. */
    private static final float TITLE_MAX = 150;
    private int volume, sleepShown = -1;
    private long volumeRead;
    private String sleepText = "";

    /** Only what is on, most important first: when there is no room left beside the title, the rest is left out. Returns the new right edge. */
    private float drawExtras(Canvas c, Screen s, float x, float base, float symTop, float size, float sym) {
        float left = ui.px(10 + 12) + Math.min(ui.measure(s.title(), size, true), ui.px(TITLE_MAX)), step = ui.px(sym + 10);
        long now = SystemClock.uptimeMillis();
        if (!s.animating() || now - volumeRead > 500) { // a call into the system, so not for every frame of a playing waveform
            volume = deck.host.volume();
            volumeRead = now;
        }
        if (volume == 0) {
            if (x - step < left) return x;
            x = extra(c, "mute", x, symTop, sym);
        }
        PlayerService p = deck.player();
        if (p != null && p.sleep() > 0) { // "End of track" has no minutes: the moon alone
            int min = p.sleepLeftMin();
            if (min != sleepShown) { sleepShown = min; sleepText = min < 0 ? "" : min + "m"; }
            float tw = min < 0 ? 0 : ui.measure(sleepText, size, false) + ui.px(4);
            if (x - step - tw < left) return x;
            if (min >= 0) ui.text(c, sleepText, x, base, size, Ui.DIM, false, 0, 1);
            x = extra(c, "moon", x - tw, symTop, sym);
        }
        if (deck.edits.count() > 0) {
            if (x - step < left) return x;
            x = extra(c, "pencil", x, symTop, sym);
        }
        if (deck.prefs.eqOn()) {
            if (x - step < left) return x;
            x = extra(c, "eq", x, symTop, sym);
        }
        int repeat = deck.prefs.repeat();
        if (repeat != PlayerService.REPEAT_OFF) {
            if (x - step < left) return x;
            x = extra(c, repeat == PlayerService.REPEAT_TRACK ? "repeat1" : "repeat", x, symTop, sym);
        }
        if (deck.prefs.shuffle()) {
            if (x - step < left) return x;
            x = extra(c, "shuffle", x, symTop, sym);
        }
        return x;
    }

    private float extra(Canvas c, String icon, float x, float symTop, float sym) {
        ui.icon(c, icon, x - ui.px(sym * 1.1f), symTop - ui.px(sym * 0.1f), sym * 1.2f, Ui.DIM); // the drawings leave a margin
        return x - ui.px(sym + 10);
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
        ui.round(c, left - 1, top - 1, left + bw + 1, top + bh + 1, ui.px(6), Ui.EDGE);
        ui.round(c, left, top, left + bw, top + bh, ui.px(6), Ui.PANEL);
        float x = left + pad;
        if (chip) {
            ui.chip(c, deck.toastChip, x, top + (bh - chipSize) / 2, 28, deck.toastColor);
            x += chipSize + ui.px(8);
        }
        ui.text(c, text, x, ui.baseline(top, bh, size), size, Ui.FG, true, maxText, -1);
    }

    /**
     * The quick menu: the items round a ring over the dimmed screen, the first at the top and on clockwise,
     * so the wheel goes round them as it turns. The selected one is filled, a switch that is on has its
     * icon in the accent colour, and the middle names the selected item and its state.
     */
    private void drawQuick(Canvas c, float w, float bar, float h) {
        java.util.List<QuickMenu.Item> items = deck.quick;
        int n = items.size(), selected = deck.quickSel;
        ui.rect(c, 0, bar, w, h, Ui.SCRIM);
        float cx = w / 2, cy = bar + (h - bar) / 2, radius = Math.min(w, h - bar) * 0.36f;
        float chip = Math.min(ui.px(30), (float) (Math.PI * radius / Math.max(n, 3)) - ui.px(3)), icon = 22;
        ui.ring(c, cx, cy, radius, ui.px(2), Ui.CONTROL);
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + 2 * Math.PI * i / n;
            float x = cx + (float) Math.cos(a) * radius, y = cy + (float) Math.sin(a) * radius;
            boolean sel = i == selected, on = QuickMenu.on(deck, items.get(i));
            ui.dot(c, x, y, sel ? chip * 1.15f : chip, sel ? Ui.SEL_STRONG : Ui.BAR);
            if (sel) ui.ring(c, x, y, chip * 1.15f, ui.px(2), Ui.ACCENT);
            float is = sel ? icon * 1.15f : icon;
            ui.icon(c, QuickMenu.icon(deck, items.get(i)), x - ui.px(is) / 2, y - ui.px(is) / 2, is, on ? Ui.ACCENT : sel ? Ui.FG : Ui.DIM);
        }
        QuickMenu.Item item = items.get(selected);
        float inner = 2 * (radius - chip * 1.3f);
        String[] lines = QuickMenu.state(deck, item).isEmpty() ? new String[0] : QuickMenu.state(deck, item).split("\n");
        float size = ui.fit(item.label, 26, 18, true, inner), step = ui.px(26);
        float y = cy + ui.px(9) - lines.length * step / 2; // the name and its lines, centred together
        ui.text(c, item.label, cx, y, size, Ui.FG, true, inner, 0);
        for (String line : lines) {
            y += step;
            ui.text(c, line, cx, y, ui.fit(line, 21, 16, false, inner), Ui.DIM, false, inner, 0);
        }
    }

    /** The volume bar, in the middle of the screen: opened by holding Play/Pause (Deck.playHold). */
    private void drawVolume(Canvas c, float w, float bar, float h) {
        int v = deck.host.volume(), max = Math.max(1, deck.host.maxVolume());
        float bw = ui.px(340), bh = ui.px(78), left = (w - bw) / 2, top = bar + (h - bar - bh) / 2, pad = ui.px(20);
        ui.round(c, left - 1, top - 1, left + bw + 1, top + bh + 1, ui.px(6), Ui.EDGE);
        ui.round(c, left, top, left + bw, top + bh, ui.px(6), Ui.PANEL);
        ui.icon(c, v > 0 ? "speaker" : "mute", left + pad, top + (bh - ui.px(26)) / 2, 26, Ui.FG);
        String label = v == 0 ? "Off" : Math.round(v * 100f / max) + "%";
        float lw = ui.px(58), tx = left + pad + ui.px(26 + 14), tr = left + bw - pad - lw - ui.px(14), ty = top + bh / 2 - ui.px(4);
        ui.round(c, tx, ty, tr, ty + ui.px(8), ui.px(4), Ui.EDGE);
        if (v > 0) ui.round(c, tx, ty, tx + (tr - tx) * v / max, ty + ui.px(8), ui.px(4), Ui.FG);
        ui.text(c, label, left + bw - pad, ui.baseline(top, bh, 25), 25, Ui.FG, true, 0, 1);
    }

    private static final int LOW_BATTERY = 15;
    private boolean plugged;

    /** The cable was plugged in or pulled. The level follows a moment later, so it is read again soon. */
    void powerChanged(boolean on) {
        plugged = on;
        batteryRead = SystemClock.uptimeMillis() - 58_000;
        invalidate();
    }

    /** Read the battery again at the next frame: it may be long ago. */
    void batteryChanged() { battery = -1; invalidate(); }

    /** Battery level, read at most once a minute from the sticky broadcast (no receiver kept). */
    private int battery() {
        long now = SystemClock.uptimeMillis();
        if (battery < 0 || now - batteryRead > 60_000) {
            Intent i = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                battery = level < 0 || scale <= 0 ? -1 : level * 100 / scale;
                plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            }
            batteryRead = now;
        }
        return battery;
    }
}
