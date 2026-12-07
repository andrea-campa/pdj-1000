package app.y1deck.export;

/** A hot cue (slot 1 = A) or memory cue (slot 0), from an ANLZ cue list. */
public final class Cue implements Comparable<Cue> {
    /** rekordbox's default hot cue green and memory cue red. */
    public static final int DEFAULT_HOT = 0xFF28E214, DEFAULT_MEMORY = 0xFFE5383B;

    public final int slot;
    public int timeMs;
    public final int loopMs;
    public String name;
    /** ARGB. */
    public int color;
    /**
     * An active loop: it starts by itself when playing reaches it, as on a CDJ. The XDJ-RX3 marks
     * it with bit 0x1000 in the PCPT status (CueLists). design/index.html: cue.active.
     */
    public boolean active;

    public Cue(int slot, int timeMs, int loopMs, String name, int color) {
        this.slot = slot;
        this.timeMs = timeMs;
        this.loopMs = loopMs;
        this.name = name == null ? "" : name;
        this.color = color;
    }

    public boolean hot() { return slot > 0; }

    /** "A".."H" (and beyond for 16-pad banks), or "M" for a memory cue. */
    public String letter() { return hot() ? String.valueOf((char) ('A' + slot - 1)) : "M"; }

    @Override public int compareTo(Cue o) {
        return timeMs != o.timeMs ? (timeMs < o.timeMs ? -1 : 1) : (hot() == o.hot() ? 0 : hot() ? -1 : 1);
    }
}
