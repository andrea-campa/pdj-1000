package app.ydj1000;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Keys;
import app.ydj1000.export.Library;
import app.ydj1000.export.Track;
import app.ydj1000.screens.HomeScreen;
import app.ydj1000.screens.NowPlayingScreen;
import app.ydj1000.tools.ToolSound;
import app.ydj1000.ui.Row;
import app.ydj1000.ui.Screen;
import app.ydj1000.ui.Ui;

/**
 * The controller: screen stack, button meaning, transport and messages. Screens
 * describe what they show; everything they share lives here.
 */
public final class Deck {
    /** What screens may ask of the activity. */
    public interface Host {
        void startButtonSetup();
        void buttonsLearned(java.util.Map<Button, Integer> codes);
        void reread();
        String exportPath();
        /** Click or vibration for one wheel step, as set in Settings. */
        void tick();
        /** Plays the click as now set, cutting off any click still sounding (Settings preview). */
        void previewClick();
        /** Turns the screen off; music keeps playing and any button turns it back on. */
        void screenOff();
        /** Writes the edits into the export in the background, reporting through {@link #sendStatus}. */
        void sendEdits();
        /** "Save automatically" was turned on or off. */
        void autoSendChanged();
        /** The music volume (Android's music stream) and its top step. */
        int volume();
        int maxVolume();
        void volume(int v);
        /** Settings changed the brightness. */
        void brightnessChanged();
        /** Settings, Battery, Stay on when charging. */
        void stayOnChanged();
        /** The clock, its time zone or its format was set. */
        void clockChanged();
        /** For reading the player's state (About). */
        android.content.Context context();
    }

    /** Until when the volume bar shows (DeckView draws it). */
    long volumeUntil;
    private static final long VOLUME_SHOW_MS = 1200, VOLUME_OPEN_MS = 3000, PLAY_HOLD_MS = 450;
    // Play/Pause acts when it is let go. The touch ring follows one finger, so it sends no wheel steps while Play/Pause
    // is held (measured with getevent): holding it opens the volume bar instead, and the wheel then sets the volume until
    // the bar goes. Turning while it is held also works, for wheels that can do both.
    private boolean playHeld, playChord, volumeOpen;
    private final Runnable playHold = () -> {
        playChord = true; // letting go must not also pause
        volumeOpen = true;
        volumeUntil = SystemClock.uptimeMillis() + VOLUME_OPEN_MS;
        redraw();
    };

    /** Whether the wheel sets the volume now. */
    private boolean volumeOpen() { return volumeOpen && SystemClock.uptimeMillis() < volumeUntil; }

    private void closeVolume() {
        volumeOpen = false;
        volumeUntil = 0;
        redraw();
    }

    /** One step of the volume; false at an end. Shows the volume bar. */
    public boolean volumeStep(int dir) {
        int v = host.volume(), to = Math.max(0, Math.min(host.maxVolume(), v + dir));
        volumeUntil = SystemClock.uptimeMillis() + (volumeOpen ? VOLUME_OPEN_MS : VOLUME_SHOW_MS);
        redraw();
        if (to == v) return false;
        host.volume(to);
        return true;
    }

    void playDown() {
        playHeld = true;
        playChord = false;
        main.postDelayed(playHold, PLAY_HOLD_MS);
    }

    void playUp(boolean cancel) {
        main.removeCallbacks(playHold);
        if (!playHeld) return;
        boolean chord = playChord;
        playHeld = false;
        playChord = false;
        if (!chord && !cancel) press(Button.PLAY, false);
    }

    /** "Save edits to the export": what it is doing or how it ended (null before the first run), and whether it runs now. */
    public String sendStatus;
    public boolean sending;

    void sendProgress(String status, boolean stillSending) {
        sendStatus = status;
        sending = stillSending;
        if (top() instanceof app.ydj1000.ui.ListScreen) ((app.ydj1000.ui.ListScreen) top()).refresh();
        redraw();
    }

    private static final long CENTRE_HOLD_MS = 600;
    private final Runnable centreHold = this::centreHeldAlone;

    public final Host host;
    public final Prefs prefs;
    public final Edits edits;
    public final Filter filter = new Filter();
    /** Sound for the tools (metronome, beatmatch); started and stopped by them. */
    public final ToolSound sound = new ToolSound();
    final ArtCache art;
    private final DeckView view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Screen> stack = new ArrayList<Screen>();
    private Library library;
    private PlayerService player;

    // the loaded track's analysis, read in the background
    private Track analysed;
    private Analysis analysis = Analysis.EMPTY;
    private List<Cue> cues = new ArrayList<Cue>();
    /** False from the moment a track starts loading its analysis until analysed() has run. */
    private boolean cuesReady;

    // input state
    private boolean centreHeld, centreChord;
    private final long[] ticks = new long[8];
    private int tickN;
    private long lastTick, fastSince;

    // messages
    String toastText;
    int toastColor;
    String toastChip;
    long toastUntil;

    Deck(Host host, DeckView view, Prefs prefs, Edits edits) {
        this.host = host;
        this.view = view;
        this.prefs = prefs;
        this.edits = edits;
        this.art = new ArtCache(new Runnable() { @Override public void run() { redraw(); } });
    }

    // ------------------------------------------------------------------ state

    public Library library() { return library; }
    public PlayerService player() { return player; }
    public Track track() { return player == null ? null : player.track(); }
    public boolean playing() { return player != null && player.playing(); }
    public int positionMs() { return player == null ? 0 : player.positionMs(); }

    void setPlayer(PlayerService p) {
        player = p;
        p.setStartPoint(this::findStart);
        p.setRepeat(prefs.repeat());
        p.setShuffle(prefs.shuffle());
        if (library != null) {
            p.setLibrary(library); // may bring back the last queue and track (PlayerService.restore)
            if (p.track() != null && stack.size() == 1 && top() instanceof HomeScreen) push(new NowPlayingScreen(this));
        }
        redraw();
    }

    void setLibrary(Library lib) {
        library = lib;
        edits.apply(lib);
        takePlays();
        art.clear();
        analysed = null;
        cuesReady = false;
        if (player != null) player.setLibrary(lib);
    }

    /** Settings, Shuffle: now and for the lists played next. */
    public void shuffle(boolean on) {
        prefs.shuffle(on);
        if (player != null) player.setShuffle(on);
    }

    /** Plays the whole collection in a random order, with Shuffle on. */
    public void shuffleAll() {
        if (player == null || library == null || library.tracks.isEmpty()) return;
        shuffle(true);
        List<Track> all = new ArrayList<>(library.tracks);
        playFrom(all, all.get((int) (Math.random() * all.size())), null);
    }

    /** All settings may have changed (reset or restored): use them now. */
    public void settingsReplaced() {
        if (player != null) {
            player.setRepeat(prefs.repeat());
            player.setShuffle(prefs.shuffle());
            player.applyEq();
        }
        host.brightnessChanged();
        host.stayOnChanged();
        host.autoSendChanged();
        redraw();
    }

    /** Adds plays the player service counted (Prefs.pendingPlays) to the edits. */
    void takePlays() {
        if (library == null) return;
        String pending = prefs.takePendingPlays();
        if (pending.isEmpty()) return;
        for (String path : pending.split("\n")) {
            Track t = library.trackAt(path);
            if (t != null) edits.countPlay(t);
        }
    }

    /** Artwork for rows; null until decoded. */
    public final Row.ArtSource artSource = new Row.ArtSource() {
        @Override public Bitmap art(Track t, float sizePx) { return art.get(library, t, sizePx); }
    };

    public String keyLabel(String key) {
        int code = Keys.code(key);
        if (code == 0) return key;
        return prefs.keyNotation() == Prefs.KEY_CAMELOT ? Keys.camelot(code) : Keys.classic(code);
    }

    public boolean keyMixes(String key) {
        Track t = track();
        return t != null && Keys.compatible(Keys.code(key), Keys.code(t.key));
    }

    /** Where a track starts when it loads: 0, or its first memory cue (Settings, Start at). */
    private void findStart(Track t, PlayerService.StartFound done) {
        Library lib = library;
        if (prefs.startAt() != Prefs.START_MEMORY || lib == null) { done.found(0); return; }
        List<Cue> stored = edits.cues(t);
        if (stored != null) { done.found(firstMemory(stored)); return; }
        worker.execute(() -> {
            int ms;
            try {
                ms = firstMemory(Analysis.read(lib.resolve(t.analyzePath)).cues);
            } catch (RuntimeException e) {
                ms = 0;
            }
            final int start = ms;
            main.post(() -> done.found(start));
        });
    }

    private static int firstMemory(List<Cue> cues) {
        int best = -1;
        for (Cue c : cues) if (!c.hot() && (best < 0 || c.timeMs < best)) best = c.timeMs;
        return Math.max(0, best);
    }

    /** The loaded track's analysis; EMPTY until read. Reading starts on first request. */
    public Analysis analysis() {
        Track t = track();
        if (t != analysed) {
            analysed = t;
            analysis = Analysis.EMPTY;
            cues = new ArrayList<Cue>();
            cuesReady = t == null;
            if (t != null && library != null) {
                Library lib = library;
                worker.execute(() -> {
                    Analysis read;
                    try {
                        read = Analysis.read(lib.resolve(t.analyzePath));
                    } catch (RuntimeException e) {
                        read = Analysis.EMPTY; // a damaged file must not leave cue editing blocked forever
                    }
                    final Analysis a = read;
                    main.post(() -> analysed(t, a));
                });
            }
        }
        return analysis;
    }

    private void analysed(Track t, Analysis a) {
        if (analysed != t) return; // a newer track was loaded meanwhile
        Integer grid = edits.grid(t);
        analysis = grid != null ? a.withGrid(grid) : a;
        List<Cue> stored = edits.cues(t);
        cues = stored != null ? stored : new ArrayList<>(a.cues);
        cuesReady = true;
        armLoops();
        redraw();
    }

    /** True once the loaded track's analysis has been read, so its cue list is complete. */
    public boolean canEditCues() { return cuesReady && track() != null; }

    /** Tells the player which loops of the loaded track are active (Cue.active). */
    private void armLoops() {
        Track t = track();
        if (player == null || t == null) return;
        int n = 0;
        for (Cue c : cues) if (c.active && c.loopMs > c.timeMs) n++;
        int[] in = new int[n], out = new int[n];
        n = 0;
        for (Cue c : cues) if (c.active && c.loopMs > c.timeMs) { in[n] = c.timeMs; out[n] = c.loopMs; n++; }
        player.setArmed(t, in, out);
    }

    /** Cues of the loaded track, with on-player edits applied, in time order. */
    public List<Cue> cues() {
        analysis();
        return cues;
    }

    /**
     * Whether the cue is in the export's analysis files as the track was loaded, so rekordbox has
     * it: rekordbox ignores a new colour on such a hot cue, so the player does not offer one.
     */
    public boolean inExport(Cue c) {
        for (Cue x : analysis().cues) if (x.slot == c.slot && x.timeMs == c.timeMs && x.loopMs == c.loopMs) return true;
        return false;
    }

    public void cuesEdited() {
        if (!cuesReady) { toast("Reading the cues, try again in a moment"); return; } // a partial list must never be saved
        java.util.Collections.sort(cues);
        Track t = track();
        if (t != null) edits.saveCues(t, cues);
        armLoops();
        redraw();
    }

    // ------------------------------------------------------------------ deck: grid, quantize, beat jump, loops

    /**
     * Grid adjust: moves the loaded track's beat grid by {@code ms} in all, within one bar and
     * 100 ms either way, as the XDJ-RX3 allows. Kept with the edits and saved into the analysis
     * file as the deck does (BeatGrid). Returns false when nothing changed.
     */
    public boolean setGrid(int ms) {
        Track t = track();
        Analysis a = analysis();
        if (t == null || a.beatMs.length == 0) return false;
        int limit = app.ydj1000.export.BeatGrid.limit(t.bpm());
        ms = Math.max(-limit, Math.min(limit, ms));
        if (ms == a.gridOffset) return false;
        analysis = a.withGrid(ms);
        edits.saveGrid(t, ms);
        redraw();
        return true;
    }

    /** A position snapped as Quantize is set (off: unchanged). */
    public int quantized(int ms) {
        Track t = track();
        return t == null ? ms : Beats.quantize(analysis(), t.bpm(), ms, prefs.quantizeBeats());
    }

    /** The loop end for a loop of the set size from {@code in}. */
    private int loopEnd(int in) {
        Track t = track();
        return Beats.fromBeats(analysis(), t.bpm(), Beats.toBeats(analysis(), t.bpm(), in) + Beats.loopBeats(prefs.loopSize()));
    }

    /** Starts a loop of the set size at the playhead, quantized as set. */
    public void startLoop() {
        Track t = track();
        if (t == null || player == null) return;
        int in = quantized(player.positionMs()), out = loopEnd(in);
        if (out > player.durationMs() - 50) { toast("Too close to the end for a loop of " + Beats.LOOP_LABELS[prefs.loopSize()]); return; }
        player.setLoop(in, out); // the waveform shows it: no popup
    }

    /** A new loop size; an active loop keeps its start and takes the new length. */
    public void loopSize(int i) {
        prefs.loopSize(i);
        if (player != null && player.looping() && track() != null) {
            int in = player.loopIn(), out = loopEnd(in);
            if (out <= player.durationMs() - 50) player.setLoop(in, out);
        }
    }

    public void exitLoop() { if (player != null) player.clearLoop(); }

    /** Keeps the active loop as a memory loop, which rekordbox imports. */
    public void saveLoop() {
        if (player == null || !player.looping()) return;
        if (!canEditCues()) { toast("Reading the cues, try again in a moment"); return; }
        int in = player.loopIn(), out = player.loopOut();
        for (Cue c : cues()) if (!c.hot() && c.timeMs == in && c.loopMs == out) { toast("This loop is saved already"); return; }
        cues().add(new Cue(0, in, out, "", Cue.DEFAULT_MEMORY));
        cuesEdited();
    }

    /** The track's My Tags without the ones hidden in Settings. */
    public List<app.ydj1000.export.Tag> shownTags(Track t) {
        List<app.ydj1000.export.Tag> out = new ArrayList<>();
        for (app.ydj1000.export.Tag tag : t.tags) if (!prefs.hiddenTags().contains(tag.name)) out.add(tag);
        return out;
    }

    public void trackEdited(Track t) {
        edits.saveTrack(t);
        redraw();
    }

    // The last rating, colour or comment change, so it can be put back before it settles.
    private static final long METADATA_UNDO_MS = 5000;
    private Track undoEditTrack;
    private int undoEditRating, undoEditColor;
    private String undoEditComment;
    private long undoEditUntil;

    /** Call before changing a track's rating, colour or comment. Keeps the last five seconds undoable. */
    public void beforeMetadataEdit(Track t) {
        if (t == null) return;
        long now = SystemClock.uptimeMillis();
        if (undoEditTrack != t || now >= undoEditUntil) {
            undoEditTrack = t;
            undoEditRating = t.rating;
            undoEditColor = t.color;
            undoEditComment = t.comment;
        }
        undoEditUntil = now + METADATA_UNDO_MS;
    }

    public boolean undoPending(Track t) {
        return t != null && t == undoEditTrack && SystemClock.uptimeMillis() < undoEditUntil;
    }

    public long undoUntil() { return undoEditUntil; }
    public int undoRating() { return undoEditRating; }
    public int undoColor() { return undoEditColor; }
    public String undoComment() { return undoEditComment == null ? "" : undoEditComment; }

    /** Put the rating, colour and comment back to what they were before the recent change. */
    public void undoMetadataEdit() {
        if (!undoPending(undoEditTrack)) {
            undoEditTrack = null;
            undoEditUntil = 0;
            toast("Nothing to undo");
            return;
        }
        Track t = undoEditTrack;
        t.rating = undoEditRating;
        t.color = undoEditColor;
        t.comment = undoEditComment;
        undoEditTrack = null;
        undoEditUntil = 0;
        trackEdited(t);
        toast("Change undone");
    }

    // ------------------------------------------------------------------ navigation

    public Screen top() { return stack.isEmpty() ? null : stack.get(stack.size() - 1); }

    /** The loaded track changed: let the screen on top close or rebuild itself. */
    public void trackChanged() {
        Screen s = top();
        if (s != null) s.trackChanged();
    }

    public void push(Screen s) {
        Screen was = top();
        if (was != null) was.onHide();
        stack.add(s);
        s.onShow();
        view.transition(1);
    }

    public void back() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1).onHide();
            top().onShow();
            view.transition(-1);
        }
    }

    public void home() {
        if (stack.size() <= 1) return;
        while (stack.size() > 1) stack.remove(stack.size() - 1).onHide();
        top().onShow();
        view.transition(-1);
    }

    /** Pops back to Now Playing, adding it if it is not on the stack. */
    public void returnToPlayer() {
        Screen was = top();
        if (was != null && !(was instanceof NowPlayingScreen)) was.onHide();
        while (stack.size() > 1 && !(top() instanceof NowPlayingScreen)) stack.remove(stack.size() - 1).onHide();
        if (!(top() instanceof NowPlayingScreen)) stack.add(new NowPlayingScreen(this));
        top().onShow();
        view.transition(-1);
    }

    void reset(Screen s) {
        for (Screen old : stack) old.onHide(); // tools stop their sound here
        stack.clear();
        closeQuick();
        main.removeCallbacks(centreHold);
        main.removeCallbacks(playHold);
        main.removeCallbacks(pace);
        centreHeld = false;
        centreChord = false;
        playHeld = false;
        playChord = false;
        volumeOpen = false;
        paceSteps = 0;
        stack.add(new HomeScreen(this));
        if (s != null) stack.add(s);
        top().onShow();
        redraw();
    }

    public void replaceTop(Screen s) {
        if (!stack.isEmpty()) stack.remove(stack.size() - 1).onHide();
        push(s);
    }

    public void redraw() { view.postInvalidateOnAnimation(); }

    public void toast(String text) { toast(text, null, 0); }

    public void toast(String text, String chip, int chipColor) {
        toastText = text;
        toastChip = chip;
        toastColor = chipColor;
        toastUntil = SystemClock.uptimeMillis() + 1400;
        redraw();
    }

    // ------------------------------------------------------------------ input

    /**
     * The Y1's touch ring sends a fast spin in bursts, 3 or 4 steps 30 to 90 ms apart and then a 160 to 340 ms
     * pause (measured with getevent), so speed is judged over a window, not step by step.
     */
    private static final long SPIN_GAP_MS = 400, RATE_WINDOW_MS = 500, LONG_SPIN_MS = 1000;
    private static final int FAST_STEPS = 4;

    /**
     * Fast turns move further: 1, 2 or 3. A spin is fast once 4 steps fall within half a second; it stays
     * fast until the wheel stops for 400 ms, and after a second of fast spinning it goes to 3
     *.
     */
    public int accel() { return stepAccel; }

    /** The speed of the step being handled, measured when it arrived (spreading steps out must not change it). */
    private int stepAccel = 1;

    private int measureAccel() {
        long now = inputTime(); // when the wheel actually moved: a busy frame must not break up a fast spin
        if (now - lastTick > SPIN_GAP_MS) fastSince = 0;
        lastTick = now;
        ticks[tickN++ % ticks.length] = now;
        int recent = 0;
        for (long t : ticks) if (t != 0 && now - t <= RATE_WINDOW_MS) recent++;
        if (recent >= FAST_STEPS && fastSince == 0) fastSince = now;
        if (fastSince == 0) return 1;
        return now - fastSince >= LONG_SPIN_MS ? 3 : 2;
    }

    // Smoothing. The touch ring sends a spin in bursts with pauses between,
    // so steps that arrive in a burst are handed out evenly at the spin's own rate instead: lists, scrubbing and the
    // volume move steadily. Nothing is invented: each step counts once, so stopping never overshoots. A step after a
    // still wheel goes through at once, turning back drops what was still waiting, and so does reaching an end.
    private static final long PACE_MIN_MS = 20, PACE_MAX_MS = 120;
    /** Never more than this many steps behind the finger: past it, waiting steps go out twice as fast. */
    private static final int PACE_MAX_BEHIND = 6;
    private int paceSteps, paceDir, paceAccel = 1;
    private long paceMs = PACE_MAX_MS, lastPaced;

    void wheel(int dir) {
        int a = measureAccel(); // also records the step for paceMs
        long now = inputTime();
        int recent = 0;
        for (long t : ticks) if (t != 0 && now - t <= RATE_WINDOW_MS) recent++;
        paceMs = Math.max(PACE_MIN_MS, Math.min(PACE_MAX_MS, RATE_WINDOW_MS / Math.max(1, recent)));
        if (paceSteps > 0 && dir != paceDir) paceSteps = 0; // turned back: answer at once
        paceDir = dir;
        paceAccel = a;
        paceSteps++;
        main.removeCallbacks(pace);
        pace.run();
    }

    private final Runnable pace = new Runnable() {
        @Override public void run() {
            if (paceSteps == 0) return;
            long now = SystemClock.uptimeMillis(), every = paceSteps > PACE_MAX_BEHIND ? paceMs / 2 : paceMs;
            if (now - lastPaced >= every) {
                lastPaced = now;
                paceSteps--;
                stepAccel = paceAccel;
                if (!wheelNow(paceDir)) paceSteps = 0; // at an end: drop the rest of the spin
                now = lastPaced;
            }
            if (paceSteps > 0) main.postDelayed(this, Math.max(1, every - (SystemClock.uptimeMillis() - now)));
        }
    };

    /** One step, as the screen sees it. False when nothing moved. */
    private boolean wheelNow(int dir) {
        Screen s = top();
        if (s == null) return false;
        // click only when something moved: at the end of a list or a setting the wheel goes quiet.
        // Scrubbing and zooming on the player make no click, as on an iPod
        boolean moved;
        boolean quiet;
        if (quick != null) { quickSel = (quickSel + dir + quick.size()) % quick.size(); redraw(); moved = true; quiet = false; }
        else if (playHeld || volumeOpen()) { playChord = playHeld; main.removeCallbacks(playHold); moved = volumeStep(dir); quiet = false; }
        else if (centreHeld) { chord(); moved = false; quiet = true; } // held Centre and the wheel: nothing, as on the ring
        else { moved = s.wheel(dir); quiet = s.quietWheel(); }
        if (moved && !quiet) host.tick();
        return moved;
    }

    /** Centre acts on release: held alone it opens the quick menu, held with Prev/Next it zooms. */
    void centreDown() {
        if (volumeOpen()) { closeVolume(); return; }
        if (quick != null) { // used when let go; held, the page where the item is set opens
            quickPress = true;
            main.postDelayed(quickHold, CENTRE_HOLD_MS);
            return;
        }
        Screen s = top();
        if (s != null && !s.quickMenu()) { s.centre(); return; } // no hold, and no ring over a spinner
        if (s != null && s.instantButtons()) { s.centre(); return; } // acts on press; no hold
        centreHeld = true;
        centreChord = false;
        main.postDelayed(centreHold, CENTRE_HOLD_MS);
    }

    /** Held alone it opens the quick menu (Screen off is one of its items). */
    private void centreHeldAlone() {
        centreChord = true; // the release must not also act as a press
        List<QuickMenu.Item> items = QuickMenu.items(prefs);
        if (items.isEmpty()) { toast("The quick menu is empty: add items in Settings"); return; }
        quick = items;
        quickSel = Math.max(0, Math.min(quickSel, items.size() - 1));
        host.tick();
        redraw();
    }

    // ------------------------------------------------------------------ test keys

    // Keys sent from the Mac in one broadcast (app/tools/y1.sh), for testing. They go straight to the
    // handlers below, one step per short tick, so they are never read as a fast spin and need no pacing
    // over adb. Steps, space separated: d, u (wheel, with a count: d12), c (Centre), ring (hold Centre),
    // hc (hold Centre on the open ring), m (Menu), hm (hold Menu: Home), p, n, hp, hn (Previous, Next),
    // play, w<ms> (wait).
    private static final long KEY_STEP_MS = 30, KEY_ACT_MS = 120;

    void runKeys(String steps) {
        final List<String> queue = new ArrayList<>();
        for (String step : steps.trim().split("[\\s,]+")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([du])(\\d*)").matcher(step);
            if (m.matches()) {
                int n = m.group(2).isEmpty() ? 1 : Integer.parseInt(m.group(2));
                for (int i = 0; i < Math.min(n, 500); i++) queue.add(m.group(1));
            } else if (!step.isEmpty()) queue.add(step);
        }
        main.post(new Runnable() {
            @Override public void run() {
                if (queue.isEmpty()) return;
                String k = queue.remove(0);
                long next = KEY_ACT_MS;
                switch (k) {
                    case "d": case "u": stepAccel = 1; wheelNow(k.equals("d") ? 1 : -1); next = KEY_STEP_MS; break;
                    case "c": centreDown(); centreUp(false); break;
                    case "ring": case "hc": centreDown(); next = CENTRE_HOLD_MS + 50; queue.add(0, "up"); break;
                    case "up": centreUp(false); break;
                    case "m": press(Button.MENU, false); break;
                    case "hm": press(Button.MENU, true); break;
                    case "p": press(Button.PREV, false); break;
                    case "n": press(Button.NEXT, false); break;
                    case "hp": press(Button.PREV, true); break;
                    case "hn": press(Button.NEXT, true); break;
                    case "play": press(Button.PLAY, false); break;
                    default:
                        if (k.matches("w\\d+")) next = Math.min(10000, Long.parseLong(k.substring(1)));
                        else android.util.Log.w("YDJ1000", "test keys: unknown step " + k);
                }
                if (!queue.isEmpty()) main.postDelayed(this, next);
            }
        });
    }

    // ------------------------------------------------------------------ quick menu

    /** The open quick menu's items, or null when it is closed (DeckView draws it). */
    public List<QuickMenu.Item> quick;
    /** The selected item; kept between openings, so the item used last is where the ring opens. */
    public int quickSel;
    private boolean quickPress;

    /** Held Centre on the open ring: the page where the item is set, and the release then does nothing. */
    private final Runnable quickHold = new Runnable() {
        @Override public void run() {
            if (quick == null || !quickPress) return;
            quickPress = false;
            QuickMenu.Item i = quick.get(quickSel);
            closeQuick();
            QuickMenu.settings(Deck.this, i);
        }
    };

    private void closeQuick() { quick = null; quickPress = false; main.removeCallbacks(quickHold); redraw(); }

    /** Centre on the open ring: uses the item. */
    private void useQuick() {
        QuickMenu.Item i = quick.get(quickSel);
        boolean stay = QuickMenu.use(this, i);
        if (!stay) closeQuick();
        else redraw();
    }

    private void chord() {
        centreChord = true;
        main.removeCallbacks(centreHold);
    }

    void centreUp(boolean cancel) {
        if (quickPress) {
            quickPress = false;
            main.removeCallbacks(quickHold);
            if (!cancel && quick != null) useQuick();
            return;
        }
        if (!centreHeld) return; // an instant press, already handled
        main.removeCallbacks(centreHold);
        boolean chord = centreChord;
        centreHeld = false;
        centreChord = false;
        Screen s = top();
        if (!chord && !cancel && s != null) s.centre();
    }

    /** A press of Menu, Prev, Next or Play (long = held past the hold time). */
    void press(Button b, boolean longPress) {
        Screen s = top();
        if (s == null) return;
        if (volumeOpen()) {
            closeVolume();
            if (b == Button.MENU) return; // only closes the bar
        }
        if (quick != null) { closeQuick(); return; } // any other button only closes the ring
        if (centreHeld && s.zoomable() && (b == Button.PREV || b == Button.NEXT)) {
            chord();
            s.zoom(b == Button.NEXT ? 1 : -1);
            return;
        }
        if (s.press(b, longPress)) return;
        switch (b) {
            case MENU: if (longPress) home(); else back(); break;
            case PLAY: playPause(); break;
            case PREV: case NEXT:
                int dir = b == Button.NEXT ? 1 : -1;
                if (longPress == prefs.skipTracks()) cueJump(dir);
                else if (!longPress && dir < 0 && positionMs() > 3000 && player != null) player.seek(0); // as on other players: first back to the start
                else trackSkip(dir);
                break;
            default: break;
        }
    }

    // ------------------------------------------------------------------ transport

    public void playFrom(List<Track> list, Track t, String from) {
        if (player == null) return;
        player.play(list, list.indexOf(t), 0);
        push(new NowPlayingScreen(this));
    }

    /** The player and the Cues and Beat Grid pages show play state, cue, track and zoom, so button presses there make no popup and the wheel no click. */
    private boolean onPlayer() { Screen s = top(); return s instanceof NowPlayingScreen || s instanceof app.ydj1000.screens.CuePage || s instanceof app.ydj1000.screens.GridPage; }

    /** A popup for a transport button, left out on the player screen. */
    public void transportToast(String text, String chip, int chipColor) {
        if (!onPlayer()) toast(text, chip, chipColor);
    }

    public void playPause() {
        if (player == null || player.track() == null) { toast("Pick a track to play"); return; }
        player.toggle(); // the status bar shows play or pause
    }

    public void trackSkip(int dir) {
        if (player == null || player.track() == null) return;
        if (!player.skip(dir)) transportToast(dir > 0 ? "End of the list" : "Start of the list", null, 0);
    }

    /** Jumps to the previous or next cue (hot or memory). Prev within 0.6 s of a cue goes to the one before. */
    public void cueJump(int dir) {
        if (player == null || player.track() == null) return;
        int pos = player.positionMs();
        Cue target = null;
        List<Cue> list = cues();
        if (dir > 0) {
            for (Cue c : list) if (c.timeMs > pos + 50) { target = c; break; }
        } else {
            for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).timeMs < pos - 600) { target = list.get(i); break; }
        }
        if (target != null) {
            player.seek(target.timeMs);
        } else if (dir < 0) {
            player.seek(0);
        } else {
            transportToast("No more cues in this track", null, 0);
        }
    }

    void shutdown() {
        worker.shutdownNow();
        sound.stop();
    }

    private long inputAt;

    /** The time of the key or wheel event being handled (its own timestamp, uptime ms). */
    void input(long eventTime) { inputAt = eventTime; }

    /** When the button being handled was pressed, from the event itself, not when the app got to it. */
    public long inputTime() { return inputAt == 0 ? SystemClock.uptimeMillis() : inputAt; }

    /** How long ago that was, 0–250 ms: what a busy main thread added before the press was handled. */
    public int inputLagMs() { return (int) Math.max(0, Math.min(250, SystemClock.uptimeMillis() - inputTime())); }

    /** Whether Prev and Next should act on press on the screen showing now. */
    boolean instantButtons() { Screen s = top(); return s != null && s.instantButtons(); }
}
