package app.ydj1000.screens;

import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

import java.util.EnumMap;
import java.util.Map;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * Learns what each Y1 button sends, one prompt at a time. Every key goes here while
 * the screen is open, so it works whatever the codes are. A step left alone for
 * 12 seconds is skipped and keeps the usual Android codes.
 */
public final class ButtonSetupScreen extends Screen {
    private static final long SKIP_MS = 12_000;
    private final Map<Button, Integer> codes = new EnumMap<>(Button.class);
    private final Button[] steps = Button.values();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable skip = this::advance;
    private int step;

    public ButtonSetupScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Button setup"; }

    @Override public void onShow() {
        main.removeCallbacks(skip);
        main.postDelayed(skip, SKIP_MS);
    }

    /** Receives every key while this screen is on top. */
    public void learn(int code) {
        if (step >= steps.length) return;
        for (Map.Entry<Button, Integer> e : codes.entrySet()) {
            if (e.getValue() == code) {
                deck.toast("That button is already set for " + label(e.getKey()));
                return;
            }
        }
        codes.put(steps[step], code);
        advance(); // the screen moves on to the next button: no popup
    }

    private void advance() {
        main.removeCallbacks(skip);
        step++;
        if (step >= steps.length) {
            deck.host.buttonsLearned(codes);
            return;
        }
        main.postDelayed(skip, SKIP_MS);
        deck.redraw();
    }

    private static String label(Button b) {
        switch (b) {
            case WHEEL_CW: return "Wheel clockwise";
            case WHEEL_CCW: return "Wheel anticlockwise";
            case CENTRE: return "Centre";
            case MENU: return "Menu";
            case PREV: return "Previous";
            case NEXT: return "Next";
            default: return "Play/Pause";
        }
    }

    private static String name(int code) {
        if (code == Button.SCROLL_DOWN) return "scroll down";
        if (code == Button.SCROLL_UP) return "scroll up";
        return KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    @Override public void draw(Canvas c, Ui ui, float top, float w, float h) {
        float x = ui.px(16), y = top + ui.px(8);
        ui.text(c, "Step " + Math.min(step + 1, steps.length) + " of " + steps.length, x, y + ui.px(16), 19, Ui.FAINT, true, 0, -1);
        y += ui.px(24);
        String prompt = step < steps.length ? steps[step].prompt : "Saving";
        ui.text(c, prompt, x, y + ui.px(28), ui.fit(prompt, 30, 23, true, w - 2 * x), Ui.FG, true, w - 2 * x, -1);
        y += ui.px(40);
        ui.text(c, "Left alone for 12 seconds, a step is skipped.", x, y + ui.px(16), 20, Ui.DIM, false, w - 2 * x, -1);
        y += ui.px(28);
        float rowH = (top + h - y) / steps.length;
        for (int i = 0; i < steps.length; i++) {
            float ry = y + i * rowH;
            boolean done = codes.containsKey(steps[i]), now = i == step;
            if (now) ui.rect(c, 0, ry, w, ry + rowH, Ui.SEL);
            float base = ui.baseline(ry, rowH, 21);
            ui.text(c, label(steps[i]), x, base, 21, now ? Ui.FG : Ui.DIM, now, w / 2, -1);
            String state = done ? name(codes.get(steps[i])) : i < step ? "Skipped" : "";
            ui.text(c, state, w - x, base, 21, done ? Ui.OK : Ui.FAINT, false, w / 2 - x, 1);
        }
    }
}
