package app.ydj1000.screens;

import android.os.SystemClock;

import java.util.List;

import app.ydj1000.Beats;
import app.ydj1000.Deck;
import app.ydj1000.PlayerService;
import app.ydj1000.export.Cue;
import app.ydj1000.export.Track;
import app.ydj1000.ui.Ui;

/**
 * Cues and loops on the waveform, after rekordbox's CUE/LOOP tab. Top row: the playhead and zoom
 * buttons, Memory (sets a memory cue, or keeps the running loop as a memory loop), Loop and its
 * size, and the bin (deletes the cue at the playhead; for five seconds after, it puts it back).
 * Second row: pads A–H (a set pad jumps to its cue, and a loop pad loops; a free one sets a hot
 * cue at the playhead, quantized, or keeps the running loop as a hot loop) and Q, which takes the
 * wheel to set quantize. Deck, "Cues & Loops".
 */
public final class CuePage extends WavePage {
    private static final String MEM = "mem", LOOP = "loop", SIZE = "size", DEL = "del", Q = "q";
    private static final int PADS = 8;
    private static final long UNDO_MS = 5000;
    // button texts made once, so drawing makes no garbage
    private static final String[] Q_LABELS = new String[Beats.QUANTIZE.length], SIZE_LABELS = new String[Beats.LOOPS.length];
    private static final String[] PAD = new String[PADS], PAD_LOOP = new String[PADS];
    static {
        for (int i = 0; i < Q_LABELS.length; i++) Q_LABELS[i] = i == 0 ? "Q OFF" : "Q " + shortLabel(Beats.QUANTIZE_LABELS[i]);
        for (int i = 0; i < SIZE_LABELS.length; i++) SIZE_LABELS[i] = shortLabel(Beats.LOOP_LABELS[i]) + (Beats.loopBeats(i) > 1 ? " BEATS" : " BEAT");
        for (int s = 0; s < PADS; s++) { PAD[s] = String.valueOf((char) ('A' + s)); PAD_LOOP[s] = PAD[s] + "∞"; }
    }

    private Cue undo;
    private Track undoFor;
    private long undoUntil;

    public CuePage(Deck deck) { this(deck, null); }

    /** Opens on a particular button, as holding Centre on a quick menu cue item does. */
    public CuePage(Deck deck, String initial) {
        super(deck);
        add(MEM, "MEMORY", null, 0, 96, 2, false);
        add(LOOP, "LOOP", null, 0, 70, 3, false);
        add(SIZE, "", null, 0, 76, 3, true);
        add(DEL, null, "trash", 0, 52, 5, false);
        for (int s = 0; s < PADS; s++) add("p" + (s + 1), PAD[s], null, 1, 44, 1, false);
        add(Q, "Q", null, 1, 62, 4, true);
        if (initial != null) {
            int i = toolIndex(initial);
            if (i >= 0) sel = i;
        }
    }

    @Override public String title() { return "Cues & Loops"; }

    /** "1/8 beat" → "1/8", "4 beats" → "4". */
    private static String shortLabel(String label) { return label.replace(" beats", "").replace(" beat", ""); }

    /** The hot cue slot of a pad (1 = A), or 0 for another button. */
    private static int slot(String id) { return id.length() == 2 && id.charAt(0) == 'p' ? id.charAt(1) - '0' : 0; }

    private Cue hot(int slot) {
        for (Cue c : deck.cues()) if (c.slot == slot) return c;
        return null;
    }

    private PlayerService player() { return deck.player(); }

    /** The cue at the playhead (within 50 ms), memory before hot; null when none. */
    private Cue atPlayhead() {
        int pos = deck.positionMs();
        Cue found = null;
        for (Cue c : deck.cues()) {
            if (Math.abs(c.timeMs - pos) >= 50) continue;
            if (found == null || (found.hot() && !c.hot())) found = c;
        }
        return found;
    }

    /** */
    static String name(Cue c) {
        boolean loop = c.loopMs >= 0;
        String n = !c.hot() ? (loop ? "Memory loop" : "Memory cue") : "Hot " + (loop ? "loop " : "cue ") + c.letter() + (c.name.isEmpty() ? "" : " · " + c.name);
        return c.active ? n + " (active)" : n;
    }

    /** "memory cue", "B" or "B∞": the next cue in the caption. */
    private static String shortName(Cue c) {
        if (!c.hot()) return c.loopMs >= 0 ? "memory loop" : "memory cue";
        return c.loopMs >= 0 ? c.letter() + "∞" : c.letter();
    }

    /** "3 beats", "8 bars". */
    private static String distance(double beats) {
        long b = Math.round(beats);
        return b < 8 ? b + (b == 1 ? " beat" : " beats") : Math.round(b / 4.0) + " bars";
    }

    private double beatsBetween(int from, int to) {
        Track t = deck.track();
        return Beats.toBeats(deck.analysis(), t.bpm(), to) - Beats.toBeats(deck.analysis(), t.bpm(), from);
    }

    @Override protected boolean fine() { return deck.prefs.quantize() == 0; }

    @Override protected boolean busy() { return undo != null; }

    @Override public void trackChanged() { undo = null; undoFor = null; recaption(); deck.redraw(); }

    @Override protected void frame() {
        if (undo != null && (SystemClock.uptimeMillis() > undoUntil || deck.track() != undoFor)) { undo = null; undoFor = null; recaption(); }
    }

    @Override protected String label(String id) {
        int s = slot(id);
        if (s > 0) { Cue c = hot(s); return c != null && c.loopMs >= 0 ? PAD_LOOP[s - 1] : PAD[s - 1]; }
        if (id.equals(Q)) return Q_LABELS[deck.prefs.quantize()];
        if (id.equals(SIZE)) return SIZE_LABELS[deck.prefs.loopSize()];
        return super.label(id);
    }

    @Override protected String icon(String id) { return id.equals(DEL) && undo != null ? "undo" : super.icon(id); }

    @Override protected int fill(String id) {
        int s = slot(id);
        if (s > 0) { Cue c = hot(s); return c != null ? c.color : 0; }
        if (id.equals(LOOP) && player().looping()) return DetailWave.LOOP;
        if (id.equals(Q) && deck.prefs.quantize() > 0) return Ui.ACCENT;
        return 0;
    }

    @Override protected boolean free(String id) { int s = slot(id); return s > 0 && hot(s) == null; }

    @Override protected boolean off(String id) { return id.equals(DEL) && undo == null && atPlayhead() == null; }

    @Override protected String status() {
        if (undo != null) return "Deleted " + name(undo) + " · the bin puts it back";
        int pos = deck.positionMs();
        StringBuilder sb = new StringBuilder();
        if (player().looping()) sb.append("Looping ").append(distance(beatsBetween(player().loopIn(), player().loopOut())));
        else { Cue at = atPlayhead(); if (at != null) sb.append("On ").append(name(at)); }
        Cue next = null;
        for (Cue c : deck.cues()) if (c.timeMs > pos + 50 && (next == null || c.timeMs < next.timeMs)) next = c;
        if (sb.length() > 0) sb.append(" · ");
        if (next != null) sb.append(sb.length() > 0 ? "next: " : "Next: ").append(shortName(next)).append(" in ").append(distance(beatsBetween(pos, next.timeMs)));
        else sb.append(sb.length() > 0 ? "no cues after here" : "No cues after here");
        return sb.toString();
    }

    @Override protected String caption(String id) {
        String here = deck.prefs.quantize() > 0 ? "here, quantized" : "at the playhead";
        boolean looping = player().looping();
        String size = Beats.LOOP_LABELS[deck.prefs.loopSize()];
        int s = slot(id);
        if (s > 0) {
            Cue c = hot(s);
            if (c != null) return name(c) + " · Centre " + (c.loopMs >= 0 ? "jumps and loops" : "jumps to " + Ui.time(c.timeMs, true));
            return "Hot cue " + PAD[s - 1] + " is free · Centre " + (looping ? "saves the loop here" : "sets it " + here);
        }
        switch (id) {
            case DEL: {
                if (undo != null) return "Centre puts back " + name(undo);
                Cue c = atPlayhead();
                return c == null ? "No cue at the playhead: move the playhead onto one" : "Delete " + name(c) + " at the playhead";
            }
            case MEM: return looping ? "Save this loop as a memory loop" : "Set a memory cue " + here;
            case LOOP: return looping ? "Exit the loop" : "Loop " + size + " from " + here;
            case SIZE: return engaged ? "Turn to set the loop size: 1/8 to 16 beats · Centre when done"
                    : "Loop size " + size + (looping ? ", the running loop too" : "") + " · Centre, then turn to change it";
            default: {
                int q = deck.prefs.quantize();
                return engaged ? "Turn to set quantize: off, 1/8 to 1 beat · Centre when done"
                        : "Quantize " + (q > 0 ? Beats.QUANTIZE_LABELS[q] : "off") + " · Centre, then turn to change it";
            }
        }
    }

    @Override protected void run(String id) {
        int s = slot(id);
        if (s > 0) { pad(s); return; }
        switch (id) {
            case MEM: memory(); break;
            case LOOP: if (player().looping()) deck.exitLoop(); else deck.startLoop(); break;
            case DEL: delete(); break;
            default: break;
        }
    }

    @Override protected boolean wheelEngaged(String id, int dir) {
        if (id.equals(SIZE)) {
            int i = Math.max(0, Math.min(Beats.LOOPS.length - 1, deck.prefs.loopSize() + dir));
            if (i == deck.prefs.loopSize()) return false;
            deck.loopSize(i);
            return true;
        }
        int q = Math.max(0, Math.min(Beats.QUANTIZE.length - 1, deck.prefs.quantize() + dir));
        if (q == deck.prefs.quantize()) return false;
        deck.prefs.quantize(q);
        return true;
    }

    /** A set pad jumps to its cue (a loop pad loops); a free one sets a hot cue, or keeps the running loop as a hot loop. */
    private void pad(int slot) {
        if (!deck.canEditCues()) { deck.toast("Reading the cues, try again in a moment"); return; }
        Cue c = hot(slot);
        if (c != null) {
            player().seek(c.timeMs);
            if (c.loopMs > c.timeMs) player().setLoop(c.timeMs, c.loopMs);
            return;
        }
        int color = Ui.CUE_COLORS[(slot - 1) % Ui.CUE_COLORS.length];
        c = player().looping() ? new Cue(slot, player().loopIn(), player().loopOut(), "", color)
                : new Cue(slot, Math.max(0, deck.quantized(deck.positionMs())), -1, "", color);
        deck.cues().add(c);
        deck.cuesEdited(); // the pad fills with its colour: no popup
    }

    private void memory() {
        if (!deck.canEditCues()) { deck.toast("Reading the cues, try again in a moment"); return; }
        if (player().looping()) { deck.saveLoop(); return; }
        int at = Math.max(0, deck.quantized(deck.positionMs()));
        List<Cue> cues = deck.cues();
        for (Cue c : cues) if (!c.hot() && Math.abs(c.timeMs - at) < 50) { deck.toast("There is a memory cue here already"); return; }
        cues.add(new Cue(0, at, -1, "", Cue.DEFAULT_MEMORY));
        deck.cuesEdited();
    }

    /** Deletes at once; for a few seconds the bin puts it back, in place of asking first. */
    private void delete() {
        if (undo != null) {
            if (deck.track() != undoFor || !deck.canEditCues()) {
                undo = null;
                undoFor = null;
                deck.toast("That cue was for another track");
                recaption();
                return;
            }
            deck.cues().add(undo);
            undo = null;
            undoFor = null;
            deck.cuesEdited();
            return;
        }
        if (!deck.canEditCues()) { deck.toast("Reading the cues, try again in a moment"); return; }
        Cue c = atPlayhead();
        if (c == null) { deck.toast("Move the playhead onto a cue to delete it"); return; }
        deck.cues().remove(c);
        deck.cuesEdited();
        undo = c;
        undoFor = deck.track();
        undoUntil = SystemClock.uptimeMillis() + UNDO_MS;
    }
}
