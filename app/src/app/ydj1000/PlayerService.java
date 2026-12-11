package app.ydj1000;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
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

import app.ydj1000.export.Library;
import app.ydj1000.export.Track;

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
    private static final String ACTION_TOGGLE = "app.ydj1000.TOGGLE", ACTION_NEXT = "app.ydj1000.NEXT";
    /** How long a track waits for its start point before playing from where it is. */
    private static final long START_WAIT_MS = 2000;
    private static final long POLL_MS = 500;

    private final Local binder = new Local();
    private MediaPlayer mp;
    /** The equalizer on this player's audio session (Eq), made with each MediaPlayer. */
    private android.media.audiofx.Equalizer fx;
    private AudioManager audio;
    private Listener listener;
    private Library library;
    private List<Track> queue = new ArrayList<Track>();
    private int index = -1;
    private Track track;
    private boolean prepared, playing, wantPlay, seeking, foreground, noisyRegistered;
    private int startAt, pendingSeek = -1;
    /** The target of the seek the player is working on now; a finished seek only follows up when a newer target is waiting. */
    private int issuedSeek = -1;
    private int basePos;
    private long baseTime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private StartPoint startPoint;
    private boolean startKnown = true;
    private int loadSeq;
    /** Paused for a call or alarm (transient focus loss): play again when focus comes back. */
    private boolean resumeOnFocus;
    private int repeat = REPEAT_OFF;
    public static final int REPEAT_OFF = 0, REPEAT_LIST = 1, REPEAT_TRACK = 2;

    // The queue and place, kept so a restart picks up where it was.
    // The queue can be thousands of paths, so it is written only when it changes; the place often.
    private static final long SAVE_PLACE_MS = 10_000;
    /** Shuffle: {@link #queue} is the order played; this is the list's own order, put back when Shuffle goes off. */
    private boolean shuffle;
    private List<Track> ordered = new ArrayList<Track>();
    private SharedPreferences resumeQueue, resumePlace;
    private boolean restored;
    private final Runnable savePlaceLater = new Runnable() {
        @Override public void run() {
            savePlace();
            if (playing) main.postDelayed(this, SAVE_PLACE_MS);
        }
    };

    // Play counting: a track counts once per
    // load after this much actual playing, wherever in the track and however often paused.
    static final long PLAY_COUNT_MS = 30_000;
    private long playedMs, playingSince;
    private boolean counted;
    private Prefs prefs;
    private final Runnable countPlay = new Runnable() {
        @Override public void run() {
            if (!playing || counted || track == null) return;
            long ms = playedMs + SystemClock.elapsedRealtime() - playingSince;
            if (ms < PLAY_COUNT_MS) { main.postDelayed(this, PLAY_COUNT_MS - ms); return; }
            counted = true;
            prefs.addHistory(System.currentTimeMillis(), track.filePath); // History, whether or not plays are counted
            if (prefs.countPlays()) {
                prefs.addPendingPlay(track.filePath);
                changed();
            }
        }
    };

    // The active loop: when the playhead reaches loopOut it goes back
    // to loopIn. MediaPlayer cannot loop a part of a file, so a timer seeks back just before the end.
    private static final int LOOP_LEAD_MS = 8;
    private int loopIn = -1, loopOut = -1;
    private final Runnable loopCheck = new Runnable() {
        @Override public void run() {
            if (!playing || loopOut < 0) return;
            if (positionMs() >= loopOut - LOOP_LEAD_MS) seekNow(loopIn);
            scheduleLoop();
        }
    };

    private void scheduleLoop() {
        main.removeCallbacks(loopCheck);
        if (!playing || loopOut < 0) return;
        main.postDelayed(loopCheck, Math.max(4, loopOut - LOOP_LEAD_MS - positionMs()));
    }

    /** Loops from {@code inMs} to {@code outMs}; a playhead past the end goes back to the start. */
    public void setLoop(int inMs, int outMs) {
        if (track == null || outMs <= inMs) return;
        loopIn = inMs;
        loopOut = outMs;
        int pos = positionMs();
        if (pos >= outMs || pos < inMs - 50) seekNow(inMs);
        scheduleLoop();
        changed();
    }

    public void clearLoop() {
        if (loopOut < 0) return;
        loopIn = loopOut = -1;
        main.removeCallbacks(loopCheck);
        changed();
    }

    // Active loops: a saved loop marked active starts by itself
    // when playing goes through its start, as on a CDJ. A jump onto it does not start it.
    private Track armedFor;
    private int[] armedIn = new int[0], armedOut = new int[0];
    private int armedFrom = -1;
    private final Runnable armedCheck = this::checkArmed;

    /** The active loops of {@code t}, as starts and ends; ignored once another track is loaded. */
    public void setArmed(Track t, int[] in, int[] out) {
        armedFor = t;
        armedIn = in;
        armedOut = out;
        armedFrom = positionMs();
        scheduleArmed();
    }

    private void scheduleArmed() {
        main.removeCallbacks(armedCheck);
        if (playing && armedFor == track && armedIn.length > 0) main.postDelayed(armedCheck, 4);
    }

    private void checkArmed() {
        if (!playing || armedFor != track || armedIn.length == 0) return;
        int pos = positionMs(), next = 500;
        if (loopOut < 0 && !seeking && armedFrom >= 0 && pos - armedFrom < 500) {
            for (int i = 0; i < armedIn.length; i++) {
                if (armedFrom < armedIn[i] && armedIn[i] <= pos) { setLoop(armedIn[i], armedOut[i]); break; }
            }
        }
        armedFrom = pos;
        for (int in : armedIn) if (in > pos) next = Math.min(next, in - pos);
        main.postDelayed(armedCheck, Math.max(4, next));
    }

    public boolean looping() { return loopOut >= 0; }
    public int loopIn() { return loopIn; }
    public int loopOut() { return loopOut; }

    /** Sleep timer: an index into SLEEP_LABELS, 0 for off. It is not kept after a restart. */
    public static final String[] SLEEP_LABELS = { "Off", "15 min", "30 min", "60 min", "90 min", "End of track" };
    public static final int[] SLEEP_MIN = { 0, 15, 30, 60, 90, 0 };
    private static final int SLEEP_TRACK_END = 5;
    private int sleep;
    private long sleepAt;
    private final Runnable sleepNow = new Runnable() {
        @Override public void run() {
            sleep = 0;
            if (playing()) toggle(); else changed();
        }
    };

    public int sleep() { return sleep; }

    public void setSleep(int i) {
        main.removeCallbacks(sleepNow);
        sleep = i;
        sleepAt = SystemClock.elapsedRealtime() + SLEEP_MIN[i] * 60_000L;
        if (SLEEP_MIN[i] > 0) main.postDelayed(sleepNow, SLEEP_MIN[i] * 60_000L);
    }

    /** Minutes left, rounded up; -1 without a timed sleep. */
    public int sleepLeftMin() { return SLEEP_MIN[sleep] == 0 ? -1 : (int) Math.max(0, (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000); }

    // Play on connect: wired headphones plugged in, or Bluetooth ones connected, start the loaded track.
    // Bluetooth needs a moment before sound goes there, and the Y1 must not fall asleep meanwhile.
    private final Runnable connectedPlay = () -> { if (prefs.playOnConnect() && track != null && !playing()) toggle(); };
    private final BroadcastReceiver connected = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (isInitialStickyBroadcast() || !prefs.playOnConnect()) return; // plugged in already when the app started
            boolean wired = Intent.ACTION_HEADSET_PLUG.equals(i.getAction());
            boolean on = wired ? i.getIntExtra("state", 0) == 1
                    : i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED;
            main.removeCallbacks(connectedPlay);
            if (!on) return;
            long wait = wired ? 500 : 1500;
            ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YDJ1000:connect").acquire(wait + 2000);
            main.postDelayed(connectedPlay, wait);
        }
    };

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (playing) toggle(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        prefs = new Prefs(this);
        resumeQueue = getSharedPreferences("resume_queue", MODE_PRIVATE);
        resumePlace = getSharedPreferences("resume_place", MODE_PRIVATE);
        IntentFilter f = new IntentFilter(Intent.ACTION_HEADSET_PLUG);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        registerReceiver(connected, f);
        audio.registerMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
        instance = this;
        AutoOff.arm(this); // nothing plays yet
    }

    /** For AutoOff, which may be woken while the player runs. */
    static PlayerService instance;

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_TOGGLE.equals(intent.getAction())) toggle();
        else if (intent != null && ACTION_NEXT.equals(intent.getAction())) skip(1);
        else if (intent != null && Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            KeyEvent e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (e != null) mediaKey(e.getKeyCode());
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        instance = null;
        unregisterReceiver(connected);
        main.removeCallbacks(connectedPlay);
        main.removeCallbacks(sleepNow);
        savePlace();
        main.removeCallbacks(savePlaceLater);
        release();
        audio.unregisterMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
        audio.abandonAudioFocus(this);
        super.onDestroy();
    }

    public void setListener(Listener l) { listener = l; }
    public void setStartPoint(StartPoint s) { startPoint = s; }

    public void setLibrary(Library lib) {
        library = lib;
        if (track == null && !restored) {
            restored = true;
            restore(lib);
            return;
        }
        if (track != null && lib.trackAt(track.filePath) == null) {
            release();
            loopIn = loopOut = -1;
            main.removeCallbacks(loopCheck);
            main.removeCallbacks(armedCheck);
            armedFor = null;
            armedIn = new int[0];
            armedOut = new int[0];
            track = null;
            queue = new ArrayList<Track>();
            ordered = queue;
            index = -1;
        } else if (track != null) {
            List<Track> q = now(lib, queue);
            ordered = now(lib, ordered);
            track = lib.trackAt(track.filePath);
            queue = q;
            index = Math.max(0, q.indexOf(track));
        }
        changed();
    }

    /** The same tracks in a newly read export, without those it no longer has. */
    private static List<Track> now(Library lib, List<Track> list) {
        List<Track> q = new ArrayList<Track>();
        for (Track t : list) { Track n = lib.trackAt(t.filePath); if (n != null) q.add(n); }
        return q;
    }

    /** The player for this file: Android's own, or ours for AIFF. */
    public static MediaPlayer mediaPlayer(File f) { return AiffPlayer.plays(f.getPath()) ? new AiffPlayer() : new MediaPlayer(); }

    public Track track() { return track; }
    public boolean playing() { return mp != null && (playing || wantPlay && (!prepared || !startKnown)); }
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
        ordered = new ArrayList<Track>(list);
        queue = ordered;
        index = at;
        if (shuffle) mixQueue(); // the selected track is first now, and index is 0
        saveQueue();
        load(queue.get(index), startMs, true);
    }

    /** Settings, Repeat: what happens at the end of a track. */
    public void setRepeat(int r) { repeat = r; }

    /** Settings, Shuffle. The track playing goes on; only what comes after it changes. */
    public void setShuffle(boolean on) {
        if (on == shuffle) return;
        shuffle = on;
        if (track == null || queue.isEmpty()) return;
        if (on) {
            mixQueue();
        } else {
            queue = ordered;
            index = Math.max(0, queue.indexOf(track));
        }
        saveQueue();
        savePlace();
    }

    /** The current track first, then the rest of the list in a random order. */
    private void mixQueue() {
        List<Track> q = new ArrayList<Track>(queue);
        Track first = q.remove(index);
        java.util.Collections.shuffle(q);
        q.add(0, first);
        queue = q;
        index = 0;
    }

    /** Moves through the queue. Returns false at either end; with Repeat on the whole list it wraps round. */
    public boolean skip(int dir) { return skip(dir, playing()); }

    private boolean skip(int dir, boolean play) {
        int i = index + dir, n = queue.size();
        if (i < 0 || i >= n) {
            if (repeat != REPEAT_LIST || n == 0) return false;
            i = (i + n) % n;
        }
        index = i;
        load(queue.get(i), 0, play);
        return true;
    }

    /** Writes the queue (file paths, one per line) on a background thread of SharedPreferences. */
    private void saveQueue() {
        resumeQueue.edit().putString("paths", paths(queue)).putString("ordered", shuffle ? paths(ordered) : "").apply();
    }

    private static String paths(List<Track> list) {
        StringBuilder b = new StringBuilder();
        for (Track t : list) b.append(t.filePath).append('\n');
        return b.toString();
    }

    private static List<Track> tracks(Library lib, String paths) {
        List<Track> q = new ArrayList<Track>();
        for (String p : paths.split("\n")) {
            Track n = p.isEmpty() ? null : lib.trackAt(p);
            if (n != null) q.add(n);
        }
        return q;
    }

    /** Writes which track of the queue is loaded and where it is. Cheap: two numbers. */
    private void savePlace() {
        if (resumePlace == null) return;
        if (track == null) { resumePlace.edit().clear().apply(); return; }
        resumePlace.edit().putInt("index", index).putString("path", track.filePath).putInt("ms", positionMs()).apply();
    }

    /** Loads the saved queue and track, paused where it was. Tracks no longer in the export are left out. */
    private void restore(Library lib) {
        String path = resumePlace.getString("path", null);
        Track t = path == null ? null : lib.trackAt(path);
        if (t == null) { changed(); return; }
        List<Track> q = tracks(lib, resumeQueue.getString("paths", ""));
        shuffle = prefs.shuffle();
        ordered = tracks(lib, resumeQueue.getString("ordered", ""));
        int at = resumePlace.getInt("index", -1);
        if (at < 0 || at >= q.size() || q.get(at) != t) at = q.indexOf(t);
        if (at < 0) { q.clear(); q.add(t); at = 0; }
        queue = q;
        if (!shuffle || !ordered.contains(t)) ordered = q;
        index = at;
        // at least 1 ms, so the start point (first memory cue) does not move a track that was resumed
        load(t, Math.max(1, resumePlace.getInt("ms", 0)), false);
    }

    public void toggle() {
        if (track == null || mp == null) return; // a failed load has no player to start
        if (!prepared) { wantPlay = !wantPlay; changed(); return; }
        if (!startKnown && wantPlay && !playing) { wantPlay = false; changed(); return; } // shown as playing while it waits
        if (playing) pauseNow(); else startNow();
    }

    /** A seek from the user: one outside the active loop leaves the loop. */
    public void seek(int ms) {
        if (loopOut >= 0 && (ms < loopIn - 50 || ms >= loopOut)) clearLoop();
        seekNow(ms);
    }

    private void seekNow(int ms) {
        if (track == null) return;
        int target = Math.max(0, Math.min(ms, durationMs() - 50));
        armedFrom = target; // a jump onto an active loop does not start it
        if (!prepared) { startAt = target; changed(); return; }
        if (seeking) { pendingSeek = target; return; }
        seeking = true;
        pendingSeek = issuedSeek = target;
        mp.seekTo(target);
    }

    private void load(Track t, int startMs, boolean autoplay) {
        release();
        loopIn = loopOut = -1;
        main.removeCallbacks(loopCheck);
        main.removeCallbacks(armedCheck);
        track = t;
        playedMs = 0;
        counted = false;
        startAt = Math.max(0, startMs);
        wantPlay = autoplay;
        File f = library == null ? null : library.resolve(t.filePath);
        if (f == null || !f.isFile()) {
            fail("Can't find the file for " + t.title);
            return;
        }
        try {
            mp = mediaPlayer(f);
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnPreparedListener(this);
            mp.setOnCompletionListener(this);
            mp.setOnErrorListener(this);
            mp.setOnSeekCompleteListener(this);
            mp.setDataSource(f.getPath());
            mp.prepareAsync();
            startEq();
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
        savePlace();
        changed();
    }

    private void startFound(int seq, int ms) {
        if (seq != loadSeq || startKnown) return; // an older track, or already settled
        startKnown = true;
        if (ms > 0) {
            if (prepared) seekNow(ms); else startAt = ms;
        }
        if (prepared && wantPlay && !playing) startNow(); else changed();
    }

    @Override public void onPrepared(MediaPlayer p) {
        prepared = true;
        basePos = startAt;
        baseTime = SystemClock.elapsedRealtime();
        if (startAt > 0) { seeking = true; pendingSeek = issuedSeek = startAt; p.seekTo(startAt); }
        if (wantPlay && startKnown) startNow(); else changed();
    }

    @Override public void onSeekComplete(MediaPlayer p) {
        int next = pendingSeek;
        // Paused, the position is the one asked for, not where the decoder landed: MP3 seeks land on frames about 26 ms
        // apart, so at the closest zoom (2 ms a wheel step) each step landed back where it started and the wheel did
        // nothing. Playing, the player's own position is read as before.
        basePos = !playing && issuedSeek >= 0 ? issuedSeek : p.getCurrentPosition();
        baseTime = SystemClock.elapsedRealtime();
        // Seek again only for a newer target asked for meanwhile (fast scrubbing). Comparing with where the player
        // landed instead looped forever: MP3 seeks land on frame positions and the position moves on while playing,
        // so the same seek was sent again every 60 ms and the music stuttered and never played on.
        if (next >= 0 && next != issuedSeek) { issuedSeek = next; p.seekTo(next); return; }
        pendingSeek = -1;
        seeking = false;
        armedFrom = basePos;
        scheduleLoop();
        changed();
    }

    @Override public void onCompletion(MediaPlayer p) {
        boolean stop = sleep == SLEEP_TRACK_END;
        if (stop) sleep = 0;
        if (repeat == REPEAT_TRACK) { load(track, 0, !stop); return; }
        if (!skip(1, !stop && prefs.autoNext())) {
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
            boolean was = playing;
            if (playing) pauseNow();
            resumeOnFocus = was && change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT; // set after pauseNow, which clears it
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK && mp != null) {
            mp.setVolume(0.3f, 0.3f);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (mp != null) mp.setVolume(1f, 1f);
            if (resumeOnFocus && mp != null && prepared && !playing) startNow();
            resumeOnFocus = false;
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
        resumeOnFocus = false;
        main.removeCallbacks(savePlaceLater);
        main.postDelayed(savePlaceLater, SAVE_PLACE_MS);
        playingSince = baseTime;
        main.removeCallbacks(countPlay);
        if (!counted) main.postDelayed(countPlay, Math.max(0, PLAY_COUNT_MS - playedMs));
        scheduleLoop();
        armedFrom = basePos;
        scheduleArmed();
        if (!noisyRegistered) {
            registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        }
        startService(new Intent(this, PlayerService.class));
        showNotification();
        AutoOff.cancel(this);
        changed();
    }

    private void pauseNow() {
        if (mp != null && prepared) {
            basePos = mp.getCurrentPosition();
            mp.pause();
        }
        if (playing) playedMs += SystemClock.elapsedRealtime() - playingSince;
        main.removeCallbacks(countPlay);
        main.removeCallbacks(loopCheck);
        main.removeCallbacks(armedCheck);
        playing = false;
        wantPlay = false;
        resumeOnFocus = false; // a pause the user made, or a permanent loss, is not undone by focus
        main.removeCallbacks(savePlaceLater);
        savePlace();
        if (noisyRegistered) {
            unregisterReceiver(noisy);
            noisyRegistered = false;
        }
        if (foreground) {
            stopForeground(true);
            foreground = false;
        }
        AutoOff.arm(this);
        changed();
    }

    private void showNotification() {
        Intent open = new Intent(this, DeckActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent toggle = PendingIntent.getService(this, 1,
                new Intent(this, PlayerService.class).setAction(ACTION_TOGGLE), flags);
        PendingIntent next = PendingIntent.getService(this, 2,
                new Intent(this, PlayerService.class).setAction(ACTION_NEXT), flags);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(track.title)
                .setContentText(track.artist)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, 0))
                .addAction(android.R.drawable.ic_media_pause, "Pause", toggle)
                .addAction(android.R.drawable.ic_media_next, "Next", next)
                .build();
        startForeground(NOTIFICATION, n);
        foreground = true;
    }

    private void startEq() {
        try {
            fx = new android.media.audiofx.Equalizer(0, mp.getAudioSessionId());
            applyEq();
        } catch (RuntimeException e) {
            fx = null; // the firmware has no equalizer for this session: music plays as it is
        }
    }

    /** Sets the equalizer as saved in Prefs; the Equalizer screen calls it after each change. */
    public void applyEq() {
        if (fx != null) prefs.eq().apply(fx);
    }

    private void release() {
        if (fx != null) {
            try { fx.release(); } catch (RuntimeException ignored) {}
            fx = null;
        }
        if (mp != null) {
            if (playing) pauseNow();
            mp.release();
            mp = null;
        }
        prepared = false;
        seeking = false;
        pendingSeek = issuedSeek = -1;
    }

    private void fail(String message) {
        release();
        // Nothing is playing: do not leave the status bar showing a play symbol, and do not
        // make the first Play/Pause press look as if it did nothing.
        playing = false;
        wantPlay = false;
        prepared = false;
        startKnown = true;
        loopIn = loopOut = -1;
        main.removeCallbacks(loopCheck);
        main.removeCallbacks(armedCheck);
        armedFor = null;
        armedIn = new int[0];
        armedOut = new int[0];
        if (listener != null) listener.onPlayerError(message);
        changed();
    }

    private void changed() { if (listener != null) listener.onPlayerChanged(); }
}
