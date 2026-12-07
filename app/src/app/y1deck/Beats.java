package app.y1deck;

import app.y1deck.export.Analysis;

/**
 * Positions in beats on a track's beat grid, for quantize, beat jump and loops, with the sizes
 * the XDJ-RX3 offers. Times between beats are in proportion to the beat they fall
 * in; before the first and after the last beat the edge beats' length carries on. Without a
 * grid the tempo stands in (120 BPM without one). design/index.html: toBeats, fromBeats,
 * quantize, and the same tables.
 */
public final class Beats {
    private Beats() {}

    /** Quantize: off, or the fraction of a beat positions snap to (RX3: 1/8, 1/4, 1/2, 1 beat). */
    public static final double[] QUANTIZE = { 0, 0.125, 0.25, 0.5, 1 };
    public static final String[] QUANTIZE_LABELS = { "Off", "1/8 beat", "1/4 beat", "1/2 beat", "1 beat" };
    public static final int QUANTIZE_DEFAULT = 4;

    /**
     * Loop sizes as numerator and denominator, the pair PCP2 stores for a loop. The RX3 goes down
     * to 1/32; here 1/8 is the shortest, as Android's player cannot seek fast enough for less.
     */
    public static final int[][] LOOPS = { { 1, 8 }, { 1, 4 }, { 1, 2 }, { 1, 1 }, { 2, 1 }, { 4, 1 }, { 8, 1 }, { 16, 1 } };
    public static final String[] LOOP_LABELS = { "1/8 beat", "1/4 beat", "1/2 beat", "1 beat", "2 beats", "4 beats", "8 beats", "16 beats" };
    public static final int LOOP_DEFAULT = 5;

    public static double loopBeats(int i) { return LOOPS[i][0] / (double) LOOPS[i][1]; }

    private static double beatLen(float bpm) { return 60000.0 / (bpm > 0 ? bpm : 120); }

    /** Where {@code ms} falls in beats: 0 on the first beat, 1.5 halfway between the second and third. */
    public static double toBeats(Analysis a, float bpm, int ms) {
        int[] g = a.beatMs;
        int n = g.length;
        if (n == 0) return ms / beatLen(bpm);
        if (n == 1) return (ms - g[0]) / beatLen(bpm);
        if (ms < g[0]) return (ms - g[0]) / (double) (g[1] - g[0]);
        if (ms >= g[n - 1]) return n - 1 + (ms - g[n - 1]) / (double) (g[n - 1] - g[n - 2]);
        int lo = 0, hi = n - 1; // g[lo] <= ms < g[hi]
        while (hi - lo > 1) { int m = (lo + hi) >>> 1; if (g[m] <= ms) lo = m; else hi = m; }
        return lo + (ms - g[lo]) / (double) (g[hi] - g[lo]);
    }

    /** The time at a position in beats: the inverse of {@link #toBeats}. */
    public static int fromBeats(Analysis a, float bpm, double beats) {
        int[] g = a.beatMs;
        int n = g.length;
        if (n == 0) return (int) Math.round(beats * beatLen(bpm));
        if (n == 1) return (int) Math.round(g[0] + beats * beatLen(bpm));
        if (beats < 0) return (int) Math.round(g[0] + beats * (g[1] - g[0]));
        if (beats >= n - 1) return (int) Math.round(g[n - 1] + (beats - (n - 1)) * (g[n - 1] - g[n - 2]));
        int i = (int) Math.floor(beats);
        return (int) Math.round(g[i] + (beats - i) * (g[i + 1] - g[i]));
    }

    /** {@code ms} snapped to the nearest step of {@code q} beats; unchanged when quantize is off. */
    public static int quantize(Analysis a, float bpm, int ms, double q) {
        if (q <= 0) return ms;
        return fromBeats(a, bpm, Math.round(toBeats(a, bpm, ms) / q) * q);
    }
}
