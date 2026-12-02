package app.y1deck;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import app.y1deck.export.Library;
import app.y1deck.export.Track;

/**
 * Playback, kept in a service so music continues with the screen off. Decoding is
 * done by Android's own MediaPlayer in native code; the service only holds a wake
 * lock while playing and does nothing at all while paused.
 */
public final class PlayerService extends Service implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener,
        MediaPlayer.OnErrorListener, MediaPlayer.OnSeekCompleteListener, AudioManager.OnAudioFocusChangeListener {

    public interface Listener {
        void onPlayerChanged();
        void onPlayerError(String message);
    }

    public final class Local extends Binder {
        public PlayerService service() { return PlayerService.this; }
    }

    /** Finds where a newly loaded track should start. Answers on the main thread, now or later. */
    public interface StartPoint { void find(Track t, StartFound done); }
    public interface StartFound { void found(int ms); }

    private static final int NOTIFICATION = 1;
    /** How long a track waits for its start point before playing from where it is. */
    private static final long START_WAIT_MS = 2000;
    private static final long POLL_MS = 500;

    private final Local binder = new Local();
    private MediaPlayer mp;
    private AudioManager audio;
    private Listener listener;
    private Library library;
    private List<Track> queue = new ArrayList<Track>();
    private int index = -1;
    private Track track;
    private boolean prepared, playing, wantPlay, seeking, foreground, noisyRegistered;
    private int startAt, pendingSeek = -1;
    private int basePos;
    private long baseTime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private StartPoint startPoint;
    private boolean startKnown = true;
    private int loadSeq;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (playing) toggle(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        audio.registerMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            KeyEvent e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (e != null) mediaKey(e.getKeyCode());
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        release();
        audio.unregisterMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
        audio.abandonAudioFocus(this);
        super.onDestroy();
    }

    public void setListener(Listener l) { listener = l; }
    public void setStartPoint(StartPoint s) { startPoint = s; }

    public void setLibrary(Library lib) {
        library = lib;
        if (track != null && lib.trackAt(track.filePath) == null) {
            release();
            track = null;
            queue = new ArrayList<Track>();
            index = -1;
        } else if (track != null) {
            List<Track> q = new ArrayList<Track>();
            for (Track t : queue) { Track n = lib.trackAt(t.filePath); if (n != null) q.add(n); }
            track = lib.trackAt(track.filePath);
            queue = q;
            index = Math.max(0, q.indexOf(track));
        }
        changed();
    }

    public Track track() { return track; }
    public boolean playing() { return playing || wantPlay && (!prepared || !startKnown); }
    public List<Track> queue() { return queue; }
    public int index() { return index; }

    public int durationMs() {
        if (prepared) return Math.max(0, mp.getDuration());
        return track == null ? 0 : track.durationSec * 1000;
    }

    /** Current position, interpolated between polls so drawing never waits on the player. */
    public int positionMs() {
        if (!prepared) return startAt;
        if (seeking) return pendingSeek >= 0 ? pendingSeek : basePos;
        long now = SystemClock.elapsedRealtime();
        if (playing && now - baseTime > POLL_MS) {
            basePos = mp.getCurrentPosition();
            baseTime = now;
        }
        return playing ? basePos + (int) (now - baseTime) : basePos;
    }

    public void play(List<Track> list, int at, int startMs) {
        if (list.isEmpty() || at < 0 || at >= list.size()) return;
        queue = new ArrayList<Track>(list);
        index = at;
        load(queue.get(at), startMs, true);
    }

    /** Moves through the queue. Returns false at either end. */
    public boolean skip(int dir) {
        int i = index + dir;
        if (i < 0 || i >= queue.size()) return false;
        index = i;
        load(queue.get(i), 0, playing());
        return true;
    }

    public void toggle() {
        if (track == null) return;
        if (!prepared) { wantPlay = !wantPlay; changed(); return; }
        if (!startKnown && wantPlay && !playing) { wantPlay = false; changed(); return; } // shown as playing while it waits
        if (playing) pauseNow(); else startNow();
    }

    public void seek(int ms) {
        if (track == null) return;
        int target = Math.max(0, Math.min(ms, durationMs() - 50));
        if (!prepared) { startAt = target; changed(); return; }
        if (seeking) { pendingSeek = target; return; }
        seeking = true;
        pendingSeek = target;
        mp.seekTo(target);
    }

    private void load(Track t, int startMs, boolean autoplay) {
        release();
        track = t;
        startAt = Math.max(0, startMs);
        wantPlay = autoplay;
        File f = library == null ? null : library.resolve(t.filePath);
        if (f == null || !f.isFile()) {
            fail("Can't find the file for " + t.title);
            return;
        }
        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnPreparedListener(this);
            mp.setOnCompletionListener(this);
            mp.setOnErrorListener(this);
            mp.setOnSeekCompleteListener(this);
            mp.setDataSource(f.getPath());
            mp.prepareAsync();
        } catch (Exception e) {
            fail("Can't play " + t.title);
            return;
        }
        // a track loaded from its start (not from a cue) may begin at its first memory cue instead
        final int seq = ++loadSeq;
        startKnown = startMs > 0 || startPoint == null;
        if (!startKnown) {
            main.postDelayed(() -> startFound(seq, 0), START_WAIT_MS);
            startPoint.find(t, ms -> startFound(seq, ms));
        }
        changed();
    }

    private void startFound(int seq, int ms) {
        if (seq != loadSeq || startKnown) return; // an older track, or already settled
        startKnown = true;
        if (ms > 0) {
            if (prepared) seek(ms); else startAt = ms;
        }
        if (prepared && wantPlay && !playing) startNow(); else changed();
    }

    @Override public void onPrepared(MediaPlayer p) {
        prepared = true;
        basePos = startAt;
        baseTime = SystemClock.elapsedRealtime();
        if (startAt > 0) { seeking = true; pendingSeek = startAt; p.seekTo(startAt); }
        if (wantPlay && startKnown) startNow(); else changed();
    }

    @Override public void onSeekComplete(MediaPlayer p) {
        int next = pendingSeek;
        basePos = p.getCurrentPosition();
        baseTime = SystemClock.elapsedRealtime();
        if (next >= 0 && Math.abs(next - basePos) > 30) { p.seekTo(next); pendingSeek = next; return; }
        pendingSeek = -1;
        seeking = false;
        changed();
    }

    @Override public void onCompletion(MediaPlayer p) {
        if (!skip(1)) {
            pauseNow();
            basePos = durationMs();
        }
    }

    @Override public boolean onError(MediaPlayer p, int what, int extra) {
        Track t = track;
        fail("Can't play " + (t == null ? "this file" : t.title));
        return true;
    }

    @Override public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (playing) pauseNow();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK && mp != null) {
            mp.setVolume(0.3f, 0.3f);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN && mp != null) {
            mp.setVolume(1f, 1f);
        }
    }

    /** Media keys while the screen is off: Play/Pause toggles, Next/Previous change track. */
    void mediaKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_HEADSETHOOK: toggle(); break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: if (!playing()) toggle(); break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: if (playing()) toggle(); break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: skip(1); break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: if (positionMs() > 3000) seek(0); else skip(-1); break;
            default: break;
        }
    }

    private void startNow() {
        if (audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        startKnown = true; // pressing Play while waiting keeps the position it has
        basePos = mp.getCurrentPosition();
        baseTime = SystemClock.elapsedRealtime();
        mp.start();
        playing = true;
        wantPlay = true;
        if (!noisyRegistered) {
            registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        }
        startService(new Intent(this, PlayerService.class));
        showNotification();
        changed();
    }

    private void pauseNow() {
        if (mp != null && prepared) {
            basePos = mp.getCurrentPosition();
            mp.pause();
        }
        playing = false;
        wantPlay = false;
        if (noisyRegistered) {
            unregisterReceiver(noisy);
            noisyRegistered = false;
        }
        if (foreground) {
            stopForeground(true);
            foreground = false;
        }
        changed();
    }

    private void showNotification() {
        Intent open = new Intent(this, DeckActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(track.title)
                .setContentText(track.artist)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, 0))
                .build();
        startForeground(NOTIFICATION, n);
        foreground = true;
    }

    private void release() {
        if (mp != null) {
            if (playing) pauseNow();
            mp.release();
            mp = null;
        }
        prepared = false;
        seeking = false;
        pendingSeek = -1;
    }

    private void fail(String message) {
        release();
        if (listener != null) listener.onPlayerError(message);
        changed();
    }

    private void changed() { if (listener != null) listener.onPlayerChanged(); }
}
