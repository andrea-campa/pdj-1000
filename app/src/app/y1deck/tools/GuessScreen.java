package app.y1deck.tools;

import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import app.y1deck.Button;
import app.y1deck.Deck;
import app.y1deck.PlayerService;
import app.y1deck.export.Library;
import app.y1deck.export.Track;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * Five seconds from 30–70% into a random track; pick its title from four. No track comes back
 * within five rounds. Same rules as VIEWS.guess in design/index.html.
 */
public final class GuessScreen extends ListScreen {
    static final int CLIP_MS = 5000, RECENT = 5;
    private final Random random = new Random();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable stopClip = this::stopClip;
    private final ArrayDeque<Track> recent = new ArrayDeque<>();
    private int round, score, streak, startMs;
    private Track target, answer;
    private List<Track> opts;
    private MediaPlayer clip;

    public GuessScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Guess the Track"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        Library lib = deck.library();
        if (lib == null || lib.tracks.size() < 4) {
            rows.add(new Row.Message("Needs at least four tracks in the export."));
            return rows;
        }
        if (opts == null) newRound(lib);
        rows.add(new Row.Header("Round " + round, "Score " + score + " · Streak " + streak));
        rows.add(new Row.Message(answer == null ? "Listen…" : answer == target ? "Right!" : "It was " + target.title + "."));
        for (Track t : opts) {
            String mark = answer == null ? null : t == target ? "✓" : t == answer ? "✗" : null;
            rows.add(new Row.Nav(null, t.title, t.artist, mark, () -> pick(t)));
        }
        rows.add(new Row.Message(answer == null ? "Centre answers · ◀ plays the clip again" : "Centre plays the next round"));
        return rows;
    }

    private void newRound(Library lib) {
        List<Track> pool = new ArrayList<>(lib.tracks);
        pool.removeAll(recent);
        if (pool.isEmpty()) pool = new ArrayList<>(lib.tracks);
        target = pool.get(random.nextInt(pool.size()));
        recent.addLast(target);
        while (recent.size() > RECENT) recent.removeFirst();
        List<Track> others = new ArrayList<>(lib.tracks);
        others.remove(target);
        Collections.shuffle(others, random);
        opts = new ArrayList<>(others.subList(0, 3));
        opts.add(target);
        Collections.shuffle(opts, random);
        answer = null;
        round++;
        startMs = (int) (target.durationSec * 1000L * (0.3 + random.nextDouble() * 0.4));
        playClip();
    }

    private void pick(Track t) {
        if (answer != null) { opts = null; refresh(); return; }
        answer = t;
        stopClip();
        if (t == target) { score++; streak++; } else streak = 0;
        refresh();
    }

    @Override public boolean press(Button b, boolean longPress) {
        if (b == Button.PREV || b == Button.NEXT) {
            if (b == Button.PREV && !longPress && answer == null && target != null) playClip();
            return true;
        }
        return super.press(b, longPress);
    }

    @Override public void onHide() { stopClip(); }

    private void playClip() {
        stopClip();
        PlayerService p = deck.player();
        if (p != null && p.playing()) p.toggle(); // the clip is not mixed with the music
        Library lib = deck.library();
        File f = lib == null ? null : lib.resolve(target.filePath);
        if (f == null || !f.isFile()) { deck.toast("Can't find this track's file"); return; }
        try {
            final MediaPlayer mp = new MediaPlayer();
            clip = mp;
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(f.getPath());
            mp.setOnPreparedListener(x -> {
                if (clip != mp) return;
                mp.seekTo(startMs);
                mp.start();
                main.postDelayed(stopClip, CLIP_MS);
            });
            mp.setOnErrorListener((x, what, extra) -> { stopClip(); return true; });
            mp.prepareAsync();
        } catch (Exception e) {
            stopClip();
            deck.toast("Can't play this clip");
        }
    }

    private void stopClip() {
        main.removeCallbacks(stopClip);
        if (clip != null) {
            clip.release();
            clip = null;
        }
    }
}
