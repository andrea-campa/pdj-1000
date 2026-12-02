package app.y1deck.tools;

import android.graphics.Canvas;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.export.Track;
import app.y1deck.ui.Screen;
import app.y1deck.ui.Ui;

/** A click at any tempo, accent on the first beat of the bar. Same as VIEWS.metro in design/index.html. */
public final class MetronomeScreen extends Screen {
    private int bpm;
    private ToolSound.Pulse pulse;
    private final ToolSound.At at = new ToolSound.At();

    public MetronomeScreen(Deck deck) {
        super(deck);
        bpm = trackBpm(120);
    }

    private int trackBpm(int fallback) {
        Track t = deck.track();
        return t != null && t.bpm() > 0 ? Math.max(40, Math.min(240, Math.round(t.bpm()))) : fallback;
    }

    @Override public String title() { return "Metronome"; }
    @Override public boolean animating() { return pulse != null; }
    @Override public long frameMs() { return 33; }

    @Override public boolean wheel(int dir) {
        int b = Math.max(40, Math.min(240, bpm + dir * deck.accel()));
        if (b == bpm) return false;
        bpm = b;
        if (pulse != null) pulse.bpm = b;
        deck.redraw();
        return true;
    }

    @Override public void centre() {
        if (pulse != null) stopClick();
        else {
            deck.sound.start();
            pulse = new ToolSound.Pulse(bpm, ToolSound.click(1), ToolSound.click(2), 4, 0, 0.8f, 0.08);
            deck.sound.add(pulse);
        }
        deck.redraw();
    }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.NEXT) {
            bpm = trackBpm(bpm);
            if (pulse != null) pulse.bpm = bpm;
            deck.redraw();
            return true;
        }
        return b == Button.PREV;
    }

    @Override public void onHide() { stopClick(); }

    private void stopClick() {
        if (pulse == null) return;
        deck.sound.remove(pulse);
        deck.sound.stop();
        pulse = null;
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        int lit = -1;
        if (pulse != null) {
            deck.sound.at(pulse, at);
            if (at.count >= 0 && at.frac < 0.5) lit = (int) (at.count % 4);
        }
        ToolDraw.column(c, ui, top, w, h - ui.px(ToolDraw.HINT), ToolDraw.big(String.valueOf(bpm)), ToolDraw.unit("BPM"),
                ToolDraw.lamps(lit), ToolDraw.line(pulse != null ? "Playing · first beat of the bar is accented" : "Stopped"));
        ToolDraw.hint(c, ui, top, w, h, "Wheel tempo · Centre start/stop · ▶ loaded track");
    }
}
