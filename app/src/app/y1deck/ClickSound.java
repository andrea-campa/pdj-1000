package app.y1deck;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * The wheel click sounds, each made once from a formula (no sound files) and replayed
 * from memory.
 *
 * The web mock (design/index.html, CLICK_SOUNDS and clickSamples) has the same table
 * and the same formula. Change both together.
 */
public final class ClickSound {
    static final int RATE = 44100;

    /** Names in the order of the Click sound setting. */
    public static final String[] NAMES = { "Thock", "Click", "Clack", "Wood", "Pop" };

    /**
     * One row per sound: seconds, body start Hz, body end Hz, sweep time, body decay,
     * knock Hz, knock level, knock decay, tap level, tap decay, tap brightness (0..1).
     */
    private static final double[][] RECIPES = {
        { .070,  280,  110, .008, .018,  420, .35, .006, .50, .0025, .25 }, // low, damped mechanical key
        { .030, 2200, 1800, .002, .004, 4000, .30, .002, .80, .0015, .90 }, // crisp, like a classic click wheel
        { .050,  900,  500, .004, .008, 2600, .50, .003, .90, .0020, .60 }, // bright, snappy switch
        { .090,  820,  780, .010, .030, 1640, .25, .012, .20, .0010, .30 }, // hollow woodblock
        { .050,  200,  600, .010, .012,    0,   0,    1,   0,     1,   0 }, // soft rising bubble
    };

    private AudioTrack track;
    private int loaded = -1;

    /** Plays sound {@code which} at {@code volume} (0..1). False when it could not be prepared. */
    boolean play(int which, float volume) {
        which = Math.max(0, Math.min(NAMES.length - 1, which));
        if (which != loaded) load(which);
        if (track == null) return false;
        track.stop();
        track.setStereoVolume(volume, volume);
        track.reloadStaticData();
        track.play();
        return true;
    }

    void release() {
        if (track != null) track.release();
        track = null;
        loaded = -1;
    }

    private void load(int which) {
        release();
        short[] pcm = toPcm(samples(which));
        try {
            AudioTrack t = new AudioTrack(AudioManager.STREAM_SYSTEM, RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, pcm.length * 2, AudioTrack.MODE_STATIC);
            if (t.write(pcm, 0, pcm.length) == pcm.length && t.getState() == AudioTrack.STATE_INITIALIZED) {
                track = t;
                loaded = which;
            } else {
                t.release();
            }
        } catch (IllegalArgumentException e) {
            track = null;
        }
    }

    /**
     * Samples in -1..1, peak 0.9: a sine body gliding from the start to the end pitch,
     * a knock (a second, short sine), and a tap of low-passed noise at the front.
     */
    public static float[] samples(int which) {
        double[] r = RECIPES[which];
        int n = (int) Math.round(RATE * r[0]);
        float[] out = new float[n];
        double phase = 0, low = 0;
        int seed = 1;
        float peak = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            phase += 2 * Math.PI * (r[2] + (r[1] - r[2]) * Math.exp(-t / r[3])) / RATE;
            double body = Math.sin(phase) * Math.exp(-t / r[4]);
            double knock = r[6] * Math.sin(2 * Math.PI * r[5] * t) * Math.exp(-t / r[7]);
            seed = seed * 1103515245 + 12345;                       // same LCG as the mock
            double noise = ((seed >>> 16) & 0x7FFF) / 16383.5 - 1;
            low += r[10] * (noise - low);                            // one-pole low-pass
            double tap = r[8] * low * Math.exp(-t / r[9]);
            out[i] = (float) ((body + knock + tap) * Math.min(1, t / 0.0004));
            peak = Math.max(peak, Math.abs(out[i]));
        }
        for (int i = 0; i < n; i++) out[i] *= 0.9f / peak;
        return out;
    }

    private static short[] toPcm(float[] s) {
        short[] pcm = new short[s.length];
        for (int i = 0; i < s.length; i++) pcm[i] = (short) Math.round(s[i] * 32767);
        return pcm;
    }
}
