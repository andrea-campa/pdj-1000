package app.ydj1000;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.util.Log;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

/**
 * Plays AIFF, which Android 4.2 can't read, behind the same calls as MediaPlayer. The samples are uncompressed, so they
 * go straight from the file to an AudioTrack as 16-bit. The MediaPlayer underneath plays nothing: it only lends its
 * audio session, which the equalizer hooks into.
 *
 * One thread owns the file and the AudioTrack. The other calls come from the main thread and only set what it does
 * next, under the lock. Each seek gets a new AudioTrack, because flush() resets the play position at no fixed moment.
 * Opening and releasing one is slow, so that happens outside the lock, which the main thread takes while it draws.
 */
final class AiffPlayer extends MediaPlayer {
    private static final String TAG = "YDJ1000";
    private static final int CHUNK = 2048; // frames per read, about 46 ms: how soon a seek is noticed
    private static final int MAX_RATE = 48000; // the most an AudioTrack takes on API 17

    private final Object lock = new Object();
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer.OnPreparedListener onPrepared;
    private MediaPlayer.OnCompletionListener onCompletion;
    private MediaPlayer.OnErrorListener onError;
    private MediaPlayer.OnSeekCompleteListener onSeek;
    private PowerManager.WakeLock wake;
    private String path;

    // the file, set before onPrepared
    private RandomAccessFile file;
    private int channels, rate, bytes;
    private boolean little, real; // little endian samples, floating point samples
    private long dataAt, frames;

    // under the lock
    private AudioTrack track;
    private boolean running, closed;
    private long seekTo = -1; // frame asked for and not reached yet
    private long base; // frame the track's own position counts from
    private long delay; // frames between the track's position and the headphones
    private float volume = 1f;

    static boolean plays(String path) {
        String p = path.toLowerCase(java.util.Locale.ROOT);
        return p.endsWith(".aiff") || p.endsWith(".aif") || p.endsWith(".aifc");
    }

    @Override public void setOnPreparedListener(MediaPlayer.OnPreparedListener l) { onPrepared = l; }
    @Override public void setOnCompletionListener(MediaPlayer.OnCompletionListener l) { onCompletion = l; }
    @Override public void setOnErrorListener(MediaPlayer.OnErrorListener l) { onError = l; }
    @Override public void setOnSeekCompleteListener(MediaPlayer.OnSeekCompleteListener l) { onSeek = l; }
    @Override public void setDataSource(String path) { this.path = path; }

    @Override public void setWakeMode(Context c, int mode) {
        wake = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).newWakeLock(mode, "YDJ-1000 AIFF");
        wake.setReferenceCounted(false);
    }

    @Override public void prepareAsync() { new Thread(this::run, "aiff").start(); }

    @Override public int getDuration() { return ms(frames); }

    @Override public int getCurrentPosition() {
        synchronized (lock) { return ms(seekTo >= 0 ? seekTo : heard()); }
    }

    @Override public boolean isPlaying() {
        synchronized (lock) { return running; }
    }

    @Override public void start() {
        synchronized (lock) {
            if (closed) return;
            running = true;
            if (wake != null) wake.acquire();
            if (track != null) track.play();
            lock.notifyAll();
        }
    }

    @Override public void pause() {
        synchronized (lock) { stopRunning(); }
    }

    @Override public void seekTo(int ms) {
        synchronized (lock) {
            seekTo = Math.max(0, Math.min(frames, (long) ms * rate / 1000));
            lock.notifyAll();
        }
    }

    @Override public void setVolume(float left, float right) {
        synchronized (lock) {
            volume = left;
            if (track != null) track.setStereoVolume(left, left);
        }
    }

    @Override public void release() {
        synchronized (lock) {
            stopRunning(); // silent at once; the thread frees the rest
            closed = true;
            lock.notifyAll();
        }
        super.release();
    }

    private int ms(long frame) { return rate == 0 ? 0 : (int) (frame * 1000 / rate); }

    /** Under the lock: the frame now in the headphones. */
    private long heard() {
        if (track == null) return base;
        long played = track.getPlaybackHeadPosition() & 0xffffffffL;
        return Math.min(frames, base + Math.max(0, played - delay));
    }

    /** Under the lock. */
    private void stopRunning() {
        running = false;
        if (track != null && !closed) track.pause();
        if (wake != null) wake.release();
    }

    /** Tells the listener on the main thread, unless this player has been released by then. */
    private void tell(Runnable r) {
        main.post(() -> {
            synchronized (lock) { if (closed) return; }
            r.run();
        });
    }

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        try {
            file = new RandomAccessFile(path, "r");
            readHeader();
            tell(() -> { if (onPrepared != null) onPrepared.onPrepared(this); });
            play();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "AIFF: " + path, e);
            synchronized (lock) { if (!closed) stopRunning(); }
            tell(() -> { if (onError != null) onError.onError(this, MEDIA_ERROR_UNKNOWN, 0); });
        } finally {
            AudioTrack last;
            synchronized (lock) { last = track; track = null; }
            if (last != null) last.release();
            try { if (file != null) file.close(); } catch (IOException ignored) {}
        }
    }

    private void play() throws IOException {
        byte[] in = new byte[CHUNK * channels * bytes];
        byte[] out = new byte[CHUNK * channels * 2];
        long at = 0; // the next frame to read; past the end it counts silence
        while (true) {
            AudioTrack t, old = null;
            boolean again = false;
            synchronized (lock) {
                while (!closed && !running && seekTo < 0) await();
                if (closed) return;
                if (seekTo >= 0) {
                    old = track;
                    track = null;
                    at = base = seekTo;
                    seekTo = -1;
                    tell(() -> { if (onSeek != null) onSeek.onSeekComplete(this); });
                    again = !running;
                } else if (track != null && at > frames && heard() >= frames) {
                    old = track;
                    track = null;
                    base = at = frames;
                    stopRunning();
                    tell(() -> { if (onCompletion != null) onCompletion.onCompletion(this); });
                    again = true;
                }
                t = track;
            }
            if (old != null) old.release();
            if (again) continue;
            if (t == null) {
                t = open();
                synchronized (lock) {
                    track = t;
                    t.setStereoVolume(volume, volume);
                    if (running && !closed) t.play();
                }
            }
            int n = (int) Math.max(0, Math.min(CHUNK, frames - at));
            if (n > 0) {
                file.seek(dataAt + at * channels * bytes);
                file.readFully(in, 0, n * channels * bytes);
                convert(in, out, n * channels);
            }
            // silence after the end keeps the last of the music moving out of the buffer
            java.util.Arrays.fill(out, n * channels * 2, out.length, (byte) 0);
            at += CHUNK;
            if (!write(t, out)) at = -1; // a seek: the loop sets the place again
        }
    }

    /** Writes all of it, waiting through pauses. False when a seek or release made it pointless. */
    private boolean write(AudioTrack t, byte[] out) {
        for (int done = 0; done < out.length; ) {
            synchronized (lock) {
                while (!closed && !running && seekTo < 0) await();
                if (closed || seekTo >= 0) return false;
            }
            int n = t.write(out, done, out.length - done); // returns early when paused
            if (n < 0) throw new IllegalStateException("AudioTrack write " + n);
            done += n;
            if (n == 0) android.os.SystemClock.sleep(5);
        }
        return true;
    }

    private void await() {
        try { lock.wait(); } catch (InterruptedException ignored) {}
    }

    private AudioTrack open() {
        int ch = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int frame = channels * 2;
        int min = AudioTrack.getMinBufferSize(rate, ch, AudioFormat.ENCODING_PCM_16BIT);
        int size = Math.max(min * 2, rate / 2 * frame); // half a second, for a slow card
        AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, ch, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM, getAudioSessionId());
        if (t.getState() != AudioTrack.STATE_INITIALIZED) {
            t.release();
            throw new IllegalStateException("no AudioTrack at " + rate + " Hz");
        }
        long wait = 0;
        try { // hidden on API 17: the whole delay in ms, with this buffer in it
            int all = (Integer) AudioTrack.class.getMethod("getLatency").invoke(t);
            wait = Math.max(0, Math.min(rate / 2, ((long) all * rate / 1000) - size / frame));
        } catch (Exception ignored) {}
        synchronized (lock) { delay = wait; }
        return t;
    }

    /** To 16-bit little endian: the top two bytes of each sample, or the rounded value of a floating point one. */
    private void convert(byte[] in, byte[] out, int samples) {
        if (real) {
            ByteBuffer b = ByteBuffer.wrap(in);
            for (int i = 0; i < samples; i++) {
                int v = Math.max(-32768, Math.min(32767, Math.round(b.getFloat(i * 4) * 32767)));
                out[i * 2] = (byte) v;
                out[i * 2 + 1] = (byte) (v >> 8);
            }
            return;
        }
        int high = little ? bytes - 1 : 0, low = little ? bytes - 2 : 1;
        for (int i = 0, p = 0; i < samples; i++, p += bytes) {
            out[i * 2] = in[p + low];
            out[i * 2 + 1] = in[p + high];
        }
    }

    private void readHeader() throws IOException {
        byte[] id = new byte[4];
        file.readFully(id);
        if (!name(id).equals("FORM")) throw new IOException("not an AIFF file");
        file.readInt();
        file.readFully(id);
        boolean packed = name(id).equals("AIFC");
        if (!packed && !name(id).equals("AIFF")) throw new IOException("not an AIFF file");
        long at = 12, length = file.length(), count = 0, size = 0;
        while (at + 8 <= length && (rate == 0 || dataAt == 0)) {
            file.seek(at);
            file.readFully(id);
            long n = file.readInt() & 0xffffffffL;
            if (name(id).equals("COMM")) {
                channels = file.readShort();
                count = file.readInt() & 0xffffffffL;
                bytes = (file.readShort() + 7) / 8;
                int exponent = (file.readShort() & 0x7fff) - 16383; // an 80-bit float
                long mantissa = file.readLong();
                rate = exponent < 0 || exponent > 30 ? 0 : (int) (mantissa >>> (63 - exponent));
                if (packed) {
                    file.readFully(id);
                    String type = name(id);
                    little = type.equals("sowt");
                    real = type.equalsIgnoreCase("fl32");
                    if (!little && !real && !type.equals("NONE") && !type.equals("twos")) throw new IOException("AIFF-C " + type);
                }
                if (rate == 0) throw new IOException("sample rate");
            } else if (name(id).equals("SSND")) {
                dataAt = at + 16 + (file.readInt() & 0xffffffffL);
                size = at + 8 + n - dataAt;
            }
            at += 8 + n + (n & 1);
        }
        if (dataAt == 0 || rate == 0 || rate > MAX_RATE || channels < 1 || channels > 2 || bytes < 2 || bytes > 4 || real && bytes != 4)
            throw new IOException(rate + " Hz, " + channels + " channels, " + bytes * 8 + "-bit");
        frames = Math.min(count, Math.max(0, Math.min(size, length - dataAt)) / (channels * bytes));
    }

    private static String name(byte[] id) { return new String(id, java.nio.charset.Charset.forName("US-ASCII")); }
}
