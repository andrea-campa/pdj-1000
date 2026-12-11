package app.ydj1000.screens;

import app.ydj1000.ClickSound;
import app.ydj1000.Deck;
import app.ydj1000.export.Analysis;
import app.ydj1000.export.BeatGrid;
import app.ydj1000.export.Track;
import app.ydj1000.tools.ToolSound;
import app.ydj1000.ui.Ui;

/**
 * The beat grid on the waveform, after rekordbox's GRID tab, with only what goes back to
 * rekordbox: the position of the whole grid, which the XDJ-RX3 saves at PQTZ+0x12 (BeatGrid).
 *
 * SET HERE moves the nearest beat line onto the playhead; pressed again without moving, it reads
 * MAKE IT BAR 1 and moves the nearest bar line there. CLICK ticks on every grid beat while the
 * track plays, louder on bar 1 (sound only). GRID takes the wheel (1 ms a step, 10 ms spinning
 * fast) and zooms to 1 beat meanwhile; the half-beat buttons move it 30000 / BPM ms, as the RX3's
 * touch back and forward do; RESET goes back to rekordbox's grid. rekordbox's tempo, ×2, ½ and
 * tap are left out: a deck cannot write them, so Update Collection would not import them.
 * Deck, "Beat Grid".
 */
public final class GridPage extends WavePage {
    private static final String SET = "set", CLICK = "click", MOVE = "move", EARLIER = "earlier", LATER = "later", RESET = "reset";
    /** How far ahead clicks are handed to the sound thread, in ms: more than its buffer, less than a beat. */
    private static final int CLICK_AHEAD = 150;
    private int shownOffset = Integer.MIN_VALUE;
    private String shownLabel;
    /** Where SET HERE last put a beat; pressed again there it makes that beat bar 1. */
    private int setAt = -1;
    private boolean clicks;
    /** The next beat (index into the grid) to click, or -1 to find it again. */
    private int clickNext = -1;
    private float[] tick, accent;

    public GridPage(Deck deck) {
        super(deck);
        add(SET, "| SET HERE", null, 0, 156, 2, false);
        add(CLICK, "CLICK", null, 0, 96, 3, false);
        add(MOVE, "◀|||▶  GRID", null, 1, 116, 1, true);
        add(EARLIER, "◀ ½", null, 1, 56, 1, false);
        add(LATER, "½ ▶", null, 1, 56, 1, false);
        add(RESET, "RESET", null, 1, 74, 1, false);
    }

    @Override public String title() { return "Beat Grid"; }

    /** Opens on the grid button, not the playhead: this page is for the grid. */
    @Override public void onShow() {
        super.onShow();
        int move = toolIndex(MOVE);
        if (move >= 0) sel = move;
    }

    private boolean hasGrid() { return deck.analysis().beatMs.length > 0; }

    private int offset() { return deck.analysis().gridOffset; }

    private boolean armed() { return setAt >= 0 && Math.abs(deck.positionMs() - setAt) <= 5; }

    @Override protected boolean closeIn(String id) { return id.equals(MOVE); }

    @Override protected String waveLabel() {
        if (!hasGrid()) return "NO BEAT GRID";
        int o = offset();
        if (o != shownOffset) { shownOffset = o; shownLabel = "GRID " + DeckScreen.gridLabel(o).toUpperCase(java.util.Locale.ROOT); }
        return shownLabel;
    }

    @Override protected String label(String id) { return id.equals(SET) && armed() ? "▌ MAKE IT BAR 1" : super.label(id); }

    @Override protected int fill(String id) { return id.equals(CLICK) && clicks ? Ui.ACCENT : 0; }

    @Override protected boolean off(String id) {
        if (id.equals(JOG) || id.equals(ZOOM)) return false;
        return !hasGrid() || (id.equals(RESET) && offset() == 0);
    }

    @Override protected String status() {
        Analysis a = deck.analysis();
        if (!hasGrid()) return "This track has no beat grid in the analysis";
        int pos = deck.positionMs(), ms = pos - a.beatMs[DetailWave.nearestBeat(a.beatMs, pos)];
        String bar = wave.barCounter(a, pos);
        String near = ms == 0 ? "on a beat line" : "nearest beat line " + Math.abs(ms) + " ms " + (ms > 0 ? "before" : "after") + " the playhead";
        return bar + " · " + near + (clicks && !deck.playing() ? " · clicks sound while playing" : "");
    }

    @Override protected String caption(String id) {
        if (!hasGrid()) return "This track has no beat grid in the analysis";
        switch (id) {
            case SET: return armed() ? "Centre again makes this beat bar 1, the red line" : "Puts the nearest beat line on the playhead · twice: bar 1";
            case CLICK: return clicks ? "Clicks on every beat, bar 1 louder · Centre turns them off"
                    : "Click on every beat, to hear if the grid is early or late";
            case MOVE: return engaged ? "Turn to move the grid, faster for 10 ms · Centre when done" : "Centre, then turn to move the grid (zooms to 1 beat)";
            case EARLIER: return "Move the grid half a beat earlier";
            case LATER: return "Move the grid half a beat later";
            default: return offset() == 0 ? "The grid is where rekordbox put it" : "Back to rekordbox's grid";
        }
    }

    private int half() {
        Track t = deck.track();
        return (int) Math.round(30000.0 / (t != null && t.bpm() > 0 ? t.bpm() : 120));
    }

    @Override protected void run(String id) {
        if (!hasGrid()) { deck.toast("No beat grid in the analysis"); return; }
        if (id.equals(CLICK)) { clicks(!clicks); return; }
        if (id.equals(SET)) {
            if (armed()) { gridHere(true); setAt = -1; }
            else setAt = gridHere(false) ? deck.positionMs() : -1;
            return;
        }
        setAt = -1;
        switch (id) {
            case EARLIER: deck.setGrid(offset() - half()); break;
            case LATER: deck.setGrid(offset() + half()); break;
            case RESET: deck.setGrid(0); break;
            default: break;
        }
    }

    /**
     * Moves the grid so that its nearest beat, or its nearest bar line, sits on the playhead: still
     * only the grid offset, which a deck saves. False when that is further than a deck can move it.
     *
     */
    private boolean gridHere(boolean bar) {
        Analysis a = deck.analysis();
        int pos = deck.positionMs(), i = DetailWave.nearestBeat(a.beatMs, pos);
        if (bar) { // the nearest downbeat, at most two beats either way
            int best = -1;
            for (int k = Math.max(0, i - 3); k <= Math.min(a.beatMs.length - 1, i + 3); k++) {
                if (a.beatInBar[k] == 1 && (best < 0 || Math.abs(a.beatMs[k] - pos) < Math.abs(a.beatMs[best] - pos))) best = k;
            }
            if (best >= 0) i = best;
        }
        int ms = offset() + (pos - a.beatMs[i]), limit = BeatGrid.limit(deck.track().bpm());
        if (Math.abs(ms) > limit) { deck.toast("Further than a deck can move the grid (±" + limit + " ms). Reset first."); return false; }
        deck.setGrid(ms);
        return true;
    }

    @Override protected boolean wheelEngaged(String id, int dir) { return deck.setGrid(offset() + dir * (deck.accel() > 1 ? 10 : 1)); }

    // ---------------------------------------------------------------- beat clicks

    private void clicks(boolean on) {
        clicks = on;
        clickNext = -1;
        if (on) {
            if (tick == null) { tick = ClickSound.samples(1); accent = ClickSound.samples(2); }
            deck.sound.start();
        } else {
            deck.sound.stop();
        }
    }

    @Override public void onHide() {
        super.onHide();
        if (clicks) clicks(false); // they stop when you leave the page
    }

    @Override public boolean animating() { return super.animating() || clicks; }

    /**
     * Hands the beats of the next 150 ms to the sound thread, each at the frame it should be heard:
     * the frame heard now plus the time to the beat.
     */
    @Override protected void frame() {
        if (!clicks) return;
        ToolSound sound = deck.sound;
        Analysis a = deck.analysis();
        if (!deck.playing() || !sound.running() || a.beatMs.length == 0) { clickNext = -1; return; }
        int pos = deck.positionMs();
        int first = DetailWave.nearestBeat(a.beatMs, pos);
        if (a.beatMs[first] < pos) first++;
        if (clickNext < 0 || clickNext < first - 1 || clickNext > first + 2) clickNext = first; // after a seek or a loop jump
        long heard = sound.heard();
        while (clickNext < a.beatMs.length && a.beatMs[clickNext] <= pos + CLICK_AHEAD) {
            int ahead = a.beatMs[clickNext] - pos;
            if (ahead >= -20) sound.playAt(a.beatInBar[clickNext] == 1 ? accent : tick, heard + (long) Math.max(0, ahead) * ToolSound.RATE / 1000);
            clickNext++;
        }
    }
}
