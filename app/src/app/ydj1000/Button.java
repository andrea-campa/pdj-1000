package app.ydj1000;

import android.view.KeyEvent;

/**
 * The Y1's controls and the key codes they send. Depending on the unit, the wheel
 * sends DPAD_UP/DOWN or DPAD_LEFT/RIGHT, so both pairs mean the wheel; Previous and
 * Next are the media keys (as handled by the community y1_launcher).
 */
public enum Button {
    WHEEL_CW("Turn the wheel clockwise one step", KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT),
    WHEEL_CCW("Turn the wheel anticlockwise one step", KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT),
    CENTRE("Press the centre button", KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER),
    MENU("Press Menu", KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU),
    PREV("Press Previous", KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND),
    NEXT("Press Next", KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
    PLAY("Press Play/Pause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP);

    /** Pseudo key codes for a wheel that reports as scroll motion instead of keys. */
    public static final int SCROLL_DOWN = -1, SCROLL_UP = -2;

    public final String prompt;
    final int[] defaults;

    Button(String prompt, int... defaults) {
        this.prompt = prompt;
        this.defaults = defaults;
    }

    public boolean wheel() { return this == WHEEL_CW || this == WHEEL_CCW; }

    /** Buttons whose hold has its own meaning (and so act on release). */
    public boolean holdable() { return this == MENU || this == PREV || this == NEXT; }
}
