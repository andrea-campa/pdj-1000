package app.ydj1000;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The wheel click sounds, each made once from a formula (no sound files).
 *
 * The clicks are mixed into one stream, on a thread of its own, that runs while the wheel is in use and for a few
 * seconds after. Starting a track for every click made Android 4.2 set the output's route again each time and wait for
 * the mixer to answer; over Bluetooth that often took its full limit of 2 seconds. On the main thread it froze the
 * screen for as long, and the clicks came late and in clumps. Now only the first click of a spin can meet that wait,
 * and a click that would come too late is left out.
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

    private static final int BLOCK = 256; // frames mixed at a time, 6 ms
    private static final long LATE_MS = 120, IDLE_MS = 5000;

    /** A click asked for and not yet heard to its end. */
    private static final class Voice {
        final int sound;
        final float volume;
        final long asked = SystemClock.uptimeMillis();
        int at; // frames already mixed
        Voice(int sound, float volume) { this.sound = sound; this.volume = volume; }
    }

    private final List<Voice> asked = new ArrayList<Voice>(); // guarded by itself, as is running
    private boolean running;

    /** Plays sound {@code which} at {@code volume} (0..1). Returns at once. */
    void play(int which, float volume) {
        synchronized (asked) {
            asked.add(new Voice(Math.max(0, Math.min(NAMES.length - 1, which)), volume));
            if (!running) {
                running = true;
                new Thread(this::run, "click").start();
            }
            asked.notifyAll();
        }
    }

    void release() {
        synchronized (asked) {
            running = false;
            asked.clear();
            asked.notifyAll();
        }
    }

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioTrack track = null;
        try {
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(AudioManager.STREAM_SYSTEM, RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, BLOCK * 4), AudioTrack.MODE_STREAM);
            if (track.getState() == AudioTrack.STATE_INITIALIZED) mix(track);
        } catch (IllegalArgumentException e) {
            // no track to be had: no clicks
        } finally {
            if (track != null) track.release();
            synchronized (asked) { running = false; asked.clear(); } // a later click tries again
        }
    }

    private void mix(AudioTrack track) {
        float[][] sounds = new float[NAMES.length][];
        float[] sum = new float[BLOCK];
        short[] out = new short[BLOCK];
        List<Voice> voices = new ArrayList<Voice>();
        long last = 0;
        boolean open = false;
        while (true) {
            synchronized (asked) {
                if (open && asked.isEmpty() && voices.isEmpty() && SystemClock.uptimeMillis() - last > IDLE_MS) {
                    track.pause(); // lets the output and the Bluetooth link rest
                    track.flush();
                    open = false;
                }
                while (running && !open && asked.isEmpty()) {
                    try { asked.wait(); } catch (InterruptedException e) { return; }
                }
                if (!running) return;
            }
            if (!open) { // outside the lock: this is the call that can take 2 seconds
                track.play();
                open = true;
                last = SystemClock.uptimeMillis();
            }
            synchronized (asked) {
                long now = SystemClock.uptimeMillis();
                for (Voice v : asked) if (now - v.asked <= LATE_MS) { voices.add(v); last = now; }
                asked.clear();
            }
            Arrays.fill(sum, 0);
            for (int k = voices.size() - 1; k >= 0; k--) {
                Voice v = voices.get(k);
                if (sounds[v.sound] == null) sounds[v.sound] = samples(v.sound);
                float[] s = sounds[v.sound];
                int n = Math.min(BLOCK, s.length - v.at);
                for (int i = 0; i < n; i++) sum[i] += s[v.at + i] * v.volume;
                v.at += n;
                if (v.at >= s.length) voices.remove(k);
            }
            for (int i = 0; i < BLOCK; i++) out[i] = (short) Math.round(Math.max(-1, Math.min(1, sum[i])) * 32767);
            if (track.write(out, 0, BLOCK) < 0) return;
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
            seed = seed * 1103515245 + 12345;
            double noise = ((seed >>> 16) & 0x7FFF) / 16383.5 - 1;
            low += r[10] * (noise - low);                            // one-pole low-pass
            double tap = r[8] * low * Math.exp(-t / r[9]);
            out[i] = (float) ((body + knock + tap) * Math.min(1, t / 0.0004));
            peak = Math.max(peak, Math.abs(out[i]));
        }
        for (int i = 0; i < n; i++) out[i] *= 0.9f / peak;
        return out;
    }
}
