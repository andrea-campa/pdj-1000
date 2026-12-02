package app.y1deck;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.util.EnumMap;
import java.util.Map;

import app.y1deck.export.ExportReader;
import app.y1deck.export.IndexCache;
import app.y1deck.export.Library;
import app.y1deck.screens.ButtonSetupScreen;
import app.y1deck.screens.MessageScreen;
import app.y1deck.screens.NowPlayingScreen;

/**
 * Hosts the Deck. Turns key events into button presses (short, held, chords),
 * keeps the player service bound, and reads the export, again whenever it changes.
 */
public final class DeckActivity extends Activity implements PlayerService.Listener, Deck.Host {
    private static final long HOLD_MS = 450;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Button, Runnable> holds = new EnumMap<Button, Runnable>(Button.class);
    private final Map<Button, Boolean> held = new EnumMap<Button, Boolean>(Button.class);
    private DeckView view;
    private Deck deck;
    private PlayerService player;
    private String loadedStamp;
    private boolean loading;
    private ButtonSetupScreen setup;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            player = ((PlayerService.Local) binder).service();
            player.setListener(DeckActivity.this);
            deck.setPlayer(player);
        }
        @Override public void onServiceDisconnected(ComponentName name) { player = null; }
    };

    private final Runnable minuteTick = new Runnable() {
        @Override public void run() {
            deck.redraw(); // keeps the status bar clock current
            main.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        view = new DeckView(this);
        deck = new Deck(this, view, new Prefs(this), new Edits(this));
        view.attach(deck);
        setContentView(view);
        view.requestFocus();
        startService(new Intent(this, PlayerService.class));
        bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
        deck.reset(new MessageScreen(deck, MessageScreen.LOADING, null));
    }

    @Override protected void onResume() {
        super.onResume();
        if (blank) setBlank(false); // the system screen came back on (power button)
        main.post(minuteTick);
        reloadIfChanged();
    }

    @Override protected void onPause() {
        main.removeCallbacks(minuteTick);
        deck.edits.flush();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (player != null) player.setListener(null);
        unbindService(connection);
        deck.shutdown();
        clicks.release();
        super.onDestroy();
    }

    /** Reads the export on first start and again when rekordbox has written a new one. */
    public void reloadIfChanged() {
        if (loading) return;
        final File root = ExportLocator.find();
        if (root == null) {
            loadedStamp = null;
            deck.reset(new MessageScreen(deck, MessageScreen.NO_EXPORT, null));
            return;
        }
        final String stamp = ExportLocator.stamp(root);
        if (stamp.equals(loadedStamp)) return;
        final boolean first = loadedStamp == null;
        final File index = new File(getCacheDir(), "index.bin");
        final boolean saved = IndexCache.matches(index, stamp); // reads only the header
        loading = true;
        if (first && !saved) deck.reset(new MessageScreen(deck, MessageScreen.LOADING, null));
        else if (!first) deck.toast("New export found. Reading it.");
        new Thread(() -> {
            Library lib = null;
            String error = null;
            try {
                // the saved index when it is for this export; else read the export and save one
                lib = saved ? IndexCache.read(index, stamp, root) : null;
                if (lib == null) {
                    lib = ExportReader.read(root);
                    IndexCache.write(index, stamp, lib); // before edits are applied on the main thread
                }
            } catch (Exception | OutOfMemoryError e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            Library done = lib;
            String problem = error;
            main.post(() -> loaded(done, problem, stamp, first));
        }, "export-reader").start();
    }

    private void loaded(Library lib, String error, String stamp, boolean first) {
        loading = false;
        if (lib == null) {
            deck.reset(new MessageScreen(deck, MessageScreen.ERROR, error));
            return;
        }
        loadedStamp = stamp;
        deck.setLibrary(lib);
        if (first) {
            deck.reset(deck.track() != null ? new NowPlayingScreen(deck) : null);
        } else {
            deck.redraw();
            deck.toast(lib.tracks.size() + " tracks ready");
        }
    }

    @Override public void reread() {
        loadedStamp = loadedStamp == null ? null : "";
        reloadIfChanged();
    }

    // ------------------------------------------------------------------ click and screen off

    private static final long[] VIBRATION_MS = { 0, 0, 10, 25 };
    private final ClickSound clicks = new ClickSound(); // a sound is made on first use only
    private long lastTick;
    private boolean blank;
    private int swallowUp = -1;

    @Override public void tick() {
        int mode = deck.prefs.wheelClick();
        long now = SystemClock.uptimeMillis();
        if (mode == Prefs.CLICK_OFF || now - lastTick < 30) return; // fast spins stay quiet
        lastTick = now;
        if (mode == Prefs.CLICK_SOUND) {
            if (!clicks.play(deck.prefs.clickSound(), deck.prefs.clickLevel()))
                ((AudioManager) getSystemService(AUDIO_SERVICE)).playSoundEffect(AudioManager.FX_KEY_CLICK, 0.5f);
        } else {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) v.vibrate(VIBRATION_MS[mode]);
        }
    }

    /** Not throttled; ClickSound.play stops the click still sounding, so the old and new never overlap. */
    @Override public void previewClick() {
        lastTick = 0;
        tick();
    }

    /**
     * Asks the system to sleep (allowed only on firmware that grants it), else turns the
     * backlight off through the window, which needs no permission. Never uses root.
     */
    @Override public void screenOff() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            PowerManager.class.getMethod("goToSleep", long.class).invoke(pm, SystemClock.uptimeMillis());
            return;
        } catch (Exception refused) {
            // not permitted for normal apps on most firmware: fall back to the backlight
        }
        setBlank(true);
    }

    private void setBlank(boolean on) {
        blank = on;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = on ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
        view.setBlank(on);
    }

    /** While blank, the first press of any button only turns the screen back on. */
    private boolean wakeFrom(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_POWER) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            setBlank(false);
            swallowUp = code;
        }
        return true;
    }

    @Override public String exportPath() {
        Library lib = deck.library();
        return lib == null ? "" : lib.root.getPath();
    }

    /** Called by button setup when it has learned the buttons. */
    @Override public void buttonsLearned(Map<Button, Integer> codes) {
        deck.prefs.learned(codes);
        setup = null;
        deck.reset(null);
        deck.toast("Buttons saved");
    }

    @Override public void startButtonSetup() {
        setup = new ButtonSetupScreen(deck);
        deck.push(setup);
    }

    // ------------------------------------------------------------------ input

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (blank && wakeFrom(e)) return true;
        if (code == swallowUp) {
            if (e.getAction() == KeyEvent.ACTION_UP) swallowUp = -1;
            return true; // the rest of the press that woke the screen
        }
        if (setup != null && deck.top() == setup) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_POWER) return super.dispatchKeyEvent(e);
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) setup.learn(code);
            return true;
        }
        Button b = deck.prefs.button(code);
        if (b == null) return super.dispatchKeyEvent(e);
        deck.input(e.getEventTime());
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        if (b.wheel()) {
            if (down) deck.wheel(b == Button.WHEEL_CW ? 1 : -1);
        } else if (b == Button.CENTRE) {
            if (first) deck.centreDown();
            else if (!down) deck.centreUp(false);
        } else if (b.holdable() && b != Button.MENU && deck.instantButtons()) {
            if (first) deck.press(b, false); // a tool that times presses: act now, no hold
        } else if (b.holdable()) {
            if (first) startHold(b);
            else if (!down) endHold(b);
        } else if (first) {
            deck.press(b, false);
        }
        return true;
    }

    private void startHold(final Button b) {
        held.put(b, false);
        Runnable r = new Runnable() {
            @Override public void run() {
                held.put(b, true);
                deck.press(b, true);
            }
        };
        holds.put(b, r);
        main.postDelayed(r, HOLD_MS);
    }

    private void endHold(Button b) {
        Runnable r = holds.remove(b);
        if (r == null) return;
        main.removeCallbacks(r);
        if (!Boolean.TRUE.equals(held.remove(b))) deck.press(b, false);
    }

    /** A wheel that reports as scroll motion rather than keys. */
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_CLASS_POINTER) != 0 && e.getAction() == MotionEvent.ACTION_SCROLL) {
            float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v != 0) {
                int code = v < 0 ? Button.SCROLL_DOWN : Button.SCROLL_UP;
                if (setup != null && deck.top() == setup) { setup.learn(code); return true; }
                Button b = deck.prefs.button(code);
                deck.input(e.getEventTime());
                if (b != null && b.wheel()) { deck.wheel(b == Button.WHEEL_CW ? 1 : -1); return true; }
            }
        }
        return super.dispatchGenericMotionEvent(e);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            deck.centreUp(true);
            for (Runnable r : holds.values()) main.removeCallbacks(r);
            holds.clear();
            held.clear();
        }
    }

    // ------------------------------------------------------------------ player events

    @Override public void onPlayerChanged() { deck.redraw(); }
    @Override public void onPlayerError(String message) { deck.toast(message); }
}
