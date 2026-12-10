package app.y1deck;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.BatteryManager;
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
import java.util.List;
import java.util.Map;

import app.y1deck.export.ExportReader;
import app.y1deck.export.IndexCache;
import app.y1deck.export.Library;
import app.y1deck.export.WriteBack;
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
    private boolean loading, manual;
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
        deck.edits.onSaved(this::autoSend);
        view.attach(deck);
        setContentView(view);
        view.requestFocus();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        setBlank(false); // the brightness set in Settings
        startService(new Intent(this, PlayerService.class));
        bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
        deck.reset(new MessageScreen(deck, MessageScreen.LOADING, null));
    }

    @Override protected void onResume() {
        super.onResume();
        if (blank) setBlank(false); // the system screen came back on (power button)
        main.post(minuteTick);
        IntentFilter power = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        power.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(powerChange, power);
        stayOnChanged();
        view.clockChanged(); // it may have been set in another app
        reloadIfChanged();
    }

    @Override protected void onPause() {
        main.removeCallbacks(minuteTick);
        unregisterReceiver(powerChange);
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
        else if (!first && !manual) deck.toast("New export found. Reading it."); // a press of Read the export again makes no popup
        manual = false;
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

    @Override public void sendEdits() { startSend(false); }

    @Override public void autoSendChanged() { if (deck.prefs.autoSend()) autoSend(); }

    /** How long after the last saved change "Save automatically" writes the export, so a run of edits goes out once. */
    private static final long AUTO_SEND_MS = 3000;
    private boolean sendAgain;
    private final Runnable autoRun = () -> startSend(true);

    /** Edits reached storage: with "Save automatically" on, write them into the export soon. */
    private void autoSend() {
        if (!deck.prefs.autoSend() || deck.edits.count() == 0) return;
        main.removeCallbacks(autoRun);
        main.postDelayed(autoRun, AUTO_SEND_MS);
    }

    private void startSend(final boolean auto) {
        final Library lib = deck.library();
        if (lib == null) return;
        if (deck.sending) { sendAgain = true; return; } // changes made during a run go out right after it
        deck.edits.flush();
        final List<WriteBack.TrackEdit> list = deck.edits.forWriteBack(lib);
        deck.sendProgress("Starting", true);
        new Thread(() -> {
            String status;
            boolean failed = false;
            try {
                WriteBack.Result r = SendEdits.run(this, lib, list, deck.prefs, text -> main.post(() -> deck.sendProgress(text, true)));
                main.post(() -> deck.edits.playsWritten(list));
                if (auto) {
                    status = "Saved to the export at " + android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date())
                            + ". Put the card in the computer and choose Update Collection in rekordbox.";
                } else {
                    status = r.infoChanged == 0 && r.cuesChanged == 0 && r.gridsChanged == 0 && r.plays == 0
                            ? "Nothing new to save. The export already has these edits."
                            : "Saved: " + plural(r.infoChanged, "track") + " with new details, " + plural(r.cuesChanged, "track") + " with new cues"
                              + (r.gridsChanged > 0 ? ", " + plural(r.gridsChanged, "beat grid") : "")
                              + (r.plays > 0 ? ", " + plural(r.plays, "play") : "") + "."
                              + " Now put the card in the computer and choose Update Collection in rekordbox.";
                }
                if (r.notInExport > 0) status += " " + plural(r.notInExport, "edited track") + " not in this export.";
                if (r.cuesSkipped > 0) status += " Cues of " + plural(r.cuesSkipped, "track") + " not saved: the export has no .EXT analysis file for them. Analyse them in rekordbox 6 or later and export again.";
            } catch (Exception e) {
                status = "Not saved: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                failed = true;
            }
            final String done = status;
            final boolean toast = auto && failed;
            main.post(() -> {
                deck.sendProgress(done, false);
                if (toast) deck.toast("Edits not saved to the export");
                if (sendAgain) {
                    sendAgain = false;
                    autoSend();
                }
            });
        }, "send-edits").start();
    }

    private static String plural(int n, String what) { return n + " " + what + (n == 1 ? "" : "s"); }

    @Override public void reread() {
        manual = loadedStamp != null;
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
            clicks.play(deck.prefs.clickSound(), deck.prefs.clickLevel());
        } else {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) v.vibrate(VIBRATION_MS[mode]);
        }
    }

    /** Not throttled: a changed sound or volume is always heard. */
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
        lp.screenBrightness = on ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF : Prefs.BRIGHT_LEVELS[deck.prefs.brightness()];
        getWindow().setAttributes(lp);
        view.setBlank(on);
        stayOnChanged();
    }

    private final BroadcastReceiver powerChange = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            stayOn(Intent.ACTION_POWER_CONNECTED.equals(i.getAction()));
        }
    };

    /** Stay on when charging: the window keeps the screen on while plugged in, unless it was turned off with Centre. */
    @Override public void stayOnChanged() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        stayOn(b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
    }

    private void stayOn(boolean plugged) {
        if (plugged && !blank && deck.prefs.stayOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public void clockChanged() { view.clockChanged(); }

    /** Settings, Brightness: set for this window only, so the Y1's other screens keep theirs. */
    @Override public android.content.Context context() { return this; }

    @Override public void brightnessChanged() { if (!blank) setBlank(false); }

    private AudioManager audio() { return (AudioManager) getSystemService(AUDIO_SERVICE); }
    @Override public int volume() { return audio().getStreamVolume(AudioManager.STREAM_MUSIC); }
    @Override public int maxVolume() { return audio().getStreamMaxVolume(AudioManager.STREAM_MUSIC); }
    @Override public void volume(int v) { audio().setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); } // no system panel: the app draws its own bar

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
        } else if (b == Button.PLAY && !deck.instantButtons()) { // acts on release: held with the wheel it sets the volume
            if (first) deck.playDown();
            else if (!down) deck.playUp(false);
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
            deck.playUp(true);
            for (Runnable r : holds.values()) main.removeCallbacks(r);
            holds.clear();
            held.clear();
        }
    }

    // ------------------------------------------------------------------ player events

    @Override public void onPlayerChanged() {
        deck.takePlays();
        deck.redraw();
    }
    @Override public void onPlayerError(String message) { deck.toast(message); }
}
