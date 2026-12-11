package app.ydj1000.tools;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import app.ydj1000.ClickSound;

/**
 * Sound for the tools: beats on a steady clock (the metronome and the beatmatch decks)
 * mixed into one streaming AudioTrack, so they keep time with each other. Started by a
 * tool when it opens and stopped when it closes.
 *
 */
public final class ToolSound {
    public static final int RATE = 44100;
    private static final int BLOCK = 512;

    /** A sound repeated every beat. Fields the screen changes are read by the sound thread. */
    public static final class Pulse {
        public volatile double bpm;
        final float[] beat, accent;
        final int perBar;
        final float left, right;
        /** Seconds to move the next beat by (a nudge); taken up by the sound thread. */
        volatile double shift;
        final double delay;
        double next = -1;
        long count;
        /** The last few beats scheduled: frame and beat number, written by the sound thread. */
        final long[] histFrame = new long[8], histCount = new long[8];
        volatile int hist;

        public Pulse(double bpm, float[] beat, float[] accent, int perBar, float pan, float gain, double delaySec) {
            this.bpm = bpm;
            this.beat = beat;
            this.accent = accent;
            this.perBar = perBar;
            this.left = gain * Math.min(1, 1 - pan);
            this.right = gain * Math.min(1, 1 + pan);
            this.delay = delaySec;
        }

        public void nudge(double seconds) { shift += seconds; }
    }

    /** Where a pulse is at the moment the listener hears: beat number (-1 before the first), start frame, fraction. */
    public static final class At {
        public long count = -1, frame;
        public double frac;
    }

    private final List<Pulse> pulses = new CopyOnWriteArrayList<Pulse>();
    private final List<float[]> pending = new CopyOnWriteArrayList<float[]>();
    /** Sounds for a set frame of the stream (the Beat Grid page's clicks). */
    private static final class Timed { final float[] s; final long frame; Timed(float[] s, long frame) { this.s = s; this.frame = frame; } }
    private final List<Timed> timed = new CopyOnWriteArrayList<Timed>();
    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    private volatile long written;
    /** A new value for every start; an older audio thread ends instead of touching the new track. */
    private volatile int generation;

    public synchronized void start() {
        if (running) return;
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, BLOCK * 4 * 4), AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) { track.release(); track = null; return; }
        } catch (IllegalArgumentException e) {
            if (track != null) track.release();
            track = null;
            return;
        }
        written = 0;
        running = true;
        final int gen = ++generation;
        final AudioTrack created = track;
        track.play();
        thread = new Thread(() -> run(gen, created), "tool-sound");
        thread.start();
    }

    /** Signals the audio thread and returns at once; the thread releases its own AudioTrack. */
    public synchronized void stop() {
        running = false;
        generation++;
        pulses.clear();
        pending.clear();
        timed.clear();
        thread = null;
        AudioTrack t = track;
        if (t != null) try { t.pause(); } catch (RuntimeException ignored) { /* already released */ } // unblocks a waiting write
    }

    public void add(Pulse p) { pulses.add(p); }
    public void remove(Pulse p) { if (p != null) pulses.remove(p); }

    /** A one-off sound, as soon as possible. */
    public void play(float[] samples) { pending.add(samples); }

    /** A sound heard when {@link #heard()} reaches {@code frame}; one too late for that plays at once. */
    public void playAt(float[] samples, long frame) { timed.add(new Timed(samples, frame)); }

    public boolean running() { return running; }

    /** Frames the listener has heard so far. */
    public long heard() {
        AudioTrack t = track;
        if (t == null) return 0;
        try { return t.getPlaybackHeadPosition() & 0xFFFFFFFFL; } catch (IllegalStateException e) { return 0; }
    }

    public At at(Pulse p, At out) {
        long now = heard();
        out.count = -1;
        int n = Math.min(p.hist, p.histFrame.length);
        for (int k = 0; k < n; k++) {
            int i = (p.hist - n + k) % p.histFrame.length;
            if (p.histFrame[i] <= now) { out.count = p.histCount[i]; out.frame = p.histFrame[i]; }
        }
        out.frac = out.count < 0 ? 0 : (now - out.frame) / (double) RATE * p.bpm / 60;
        return out;
    }

    // ---------------------------------------------------------------- sound thread

    private static final class Voice {
        final float[] s; final float l, r; long start;
        Voice(float[] s, float l, float r, long start) { this.s = s; this.l = l; this.r = r; this.start = start; }
    }

    private void run(int gen, AudioTrack mine) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        short[] out = new short[BLOCK * 2];
        float[] mix = new float[BLOCK * 2];
        List<Voice> voices = new ArrayList<Voice>();
        try {
        while (running && generation == gen) {
            long from = written, to = from + BLOCK;
            for (Pulse p : pulses) {
                if (p.next < 0) p.next = from + p.delay * RATE;
                if (p.shift != 0) { p.next += p.shift * RATE; p.shift = 0; }
                while (p.next < to) {
                    long f = (long) p.next;
                    voices.add(new Voice(p.count % p.perBar == 0 ? p.accent : p.beat, p.left, p.right, Math.max(from, f)));
                    int i = p.hist % p.histFrame.length;
                    p.histFrame[i] = f;
                    p.histCount[i] = p.count;
                    p.hist = p.hist + 1;
                    p.count++;
                    p.next += 60.0 / p.bpm * RATE;
                }
            }
            for (float[] s : pending) { voices.add(new Voice(s, 0.8f, 0.8f, from)); pending.remove(s); }
            for (Timed t : timed) if (t.frame < to) { voices.add(new Voice(t.s, 0.8f, 0.8f, Math.max(from, t.frame))); timed.remove(t); }

            java.util.Arrays.fill(mix, 0);
            for (int v = voices.size() - 1; v >= 0; v--) {
                Voice vo = voices.get(v);
                int off = (int) (vo.start - from), i0 = Math.max(0, off);
                for (int i = i0; i < BLOCK; i++) {
                    int si = i - off;
                    if (si >= vo.s.length) break;
                    mix[i * 2] += vo.s[si] * vo.l;
                    mix[i * 2 + 1] += vo.s[si] * vo.r;
                }
                if (to - vo.start >= vo.s.length) voices.remove(v);
            }
            for (int i = 0; i < mix.length; i++) out[i] = (short) Math.round(Math.max(-1, Math.min(1, mix[i])) * 32767);
            if (mine == null || mine.write(out, 0, out.length) < 0) break;
            if (generation == gen) written = to;
        }
        } finally {
            if (mine != null) {
                try { mine.pause(); mine.flush(); } catch (RuntimeException ignored) { /* already gone */ }
                try { mine.release(); } catch (RuntimeException ignored) { /* already released */ }
            }
            synchronized (this) {
                if (track == mine) track = null;
                if (thread == Thread.currentThread()) thread = null;
            }
        }
    }

    // ---------------------------------------------------------------- sounds

    /** The wheel click sounds (ClickSound), for the metronome. */
    public static float[] click(int which) { return ClickSound.samples(which); }

    /** A kick: a sine falling from base+100 Hz to base. */
    public static float[] kick(double base) {
        int n = (int) Math.round(RATE * 0.22);
        float[] out = new float[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            phase += 2 * Math.PI * (base + 100 * Math.exp(-t / 0.025)) / RATE;
            out[i] = (float) (0.9 * Math.sin(phase) * Math.exp(-t / 0.09) * Math.min(1, t / 0.0005));
        }
        return out;
    }
}
