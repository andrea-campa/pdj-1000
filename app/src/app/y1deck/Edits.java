package app.y1deck;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.y1deck.export.Cue;
import app.y1deck.export.Library;
import app.y1deck.export.Track;
import app.y1deck.export.WriteBack;

/**
 * Edits made on the player: rating, colour, comment, cues, grid adjust and plays. They live
 * in the app's private storage, keyed by file path so they survive a new export, and
 * are laid over the export when it loads. The export is only written when the user
 * chooses "Save edits to the export" ({@link SendEdits}, {@link app.y1deck.export.WriteBack}).
 */
public final class Edits {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final AtomicFile file;
    private JSONObject root = new JSONObject();
    private static final long SAVE_DELAY_MS = 400;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Runnable save = this::flush;
    private boolean dirty;
    private Runnable onSaved;

    /** Called on the main thread after edits reach storage (for "Save automatically"). */
    void onSaved(Runnable r) { onSaved = r; }

    Edits(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "edits.json"));
        try {
            File base = file.getBaseFile();
            if (base.isFile() && base.length() < MAX_BYTES) root = new JSONObject(new String(file.readFully(), UTF8));
        } catch (IOException | JSONException e) {
            root = new JSONObject(); // unreadable edits are dropped rather than blocking the app
        }
    }

    public int count() { return root.length(); }

    /**
     * Applies stored rating, colour, comment and plays to the freshly read library. My Tags stored
     * by older versions are dropped: rekordbox does not import them, so the player no longer edits them.
     */
    public void apply(Library lib) {
        dropTags();
        for (Iterator<String> it = root.keys(); it.hasNext(); ) {
            String path = it.next();
            Track t = lib.trackAt(path);
            JSONObject e = root.optJSONObject(path);
            if (t == null || e == null) continue;
            if (e.has("rating")) t.rating = clamp(e.optInt("rating"), 0, 5);
            if (e.has("color")) t.color = clamp(e.optInt("color"), 0, 8);
            if (e.has("comment")) t.comment = e.optString("comment");
            if (e.has("plays")) t.playCount = Math.max(t.playCount, e.optInt("plays"));
        }
    }

    /** Removes My Tags edits stored by older versions, and entries left with nothing else. */
    private void dropTags() {
        List<String> paths = new ArrayList<String>();
        for (Iterator<String> it = root.keys(); it.hasNext(); ) paths.add(it.next());
        boolean changed = false;
        for (String path : paths) {
            JSONObject e = root.optJSONObject(path);
            if (e == null || !e.has("tags")) continue;
            e.remove("tags");
            if (e.length() == 0) root.remove(path);
            changed = true;
        }
        if (changed) write();
    }

    /** Records the track's current rating, colour and comment. */
    public void saveTrack(Track t) {
        try {
            JSONObject e = entry(t);
            e.put("rating", t.rating).put("color", t.color).put("comment", t.comment);
            write();
        } catch (JSONException ignored) {
            // values are primitives and strings: cannot fail
        }
    }

    /**
     * One more play of the track (only when "Count plays" is on): "plays" is the count shown,
     * "newPlays" the plays not yet written to the export.
     */
    public void countPlay(Track t) {
        try {
            t.playCount++;
            JSONObject e = entry(t);
            e.put("plays", t.playCount).put("newPlays", e.optInt("newPlays") + 1);
            write();
        } catch (JSONException ignored) {
            // cannot fail for an int
        }
    }

    /** Every stored edit of a track in the library, as WriteBack takes them. */
    public List<WriteBack.TrackEdit> forWriteBack(Library lib) {
        List<WriteBack.TrackEdit> out = new ArrayList<WriteBack.TrackEdit>();
        for (Iterator<String> it = root.keys(); it.hasNext(); ) {
            String path = it.next();
            Track t = lib.trackAt(path);
            JSONObject e = root.optJSONObject(path);
            if (t == null || e == null) continue;
            WriteBack.TrackEdit w = new WriteBack.TrackEdit(path);
            if (e.has("rating")) w.rating = t.rating;
            if (e.has("color")) w.color = t.color;
            if (e.has("comment")) w.comment = t.comment == null ? "" : t.comment;
            w.newPlays = Math.max(0, e.optInt("newPlays"));
            if (e.has("cues")) w.cues = cues(t);
            if (e.has("grid")) w.grid = e.optInt("grid");
            if (e.has("cues") || e.has("grid")) {
                w.analysis = lib.resolve(t.analyzePath);
                w.bpm = t.bpm();
            }
            out.add(w);
        }
        return out;
    }

    /** After a successful write-back: those plays are in the export now (plays counted meanwhile stay). */
    public void playsWritten(List<WriteBack.TrackEdit> written) {
        boolean changed = false;
        for (WriteBack.TrackEdit w : written) {
            JSONObject e = root.optJSONObject(w.path);
            if (e == null || w.newPlays <= 0) continue;
            try {
                int left = Math.max(0, e.optInt("newPlays") - w.newPlays);
                if (left == 0) e.remove("newPlays"); else e.put("newPlays", left);
                changed = true;
            } catch (JSONException ignored) {
                // cannot fail for an int
            }
        }
        if (changed) write();
    }

    /** Stored cues for a track, or null to use the analysis file's. */
    public List<Cue> cues(Track t) {
        JSONObject e = root.optJSONObject(t.filePath);
        JSONArray a = e == null ? null : e.optJSONArray("cues");
        if (a == null) return null;
        List<Cue> out = new ArrayList<Cue>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c == null) continue;
            Cue cue = new Cue(c.optInt("slot"), c.optInt("time"), c.optInt("loop", -1), c.optString("name"), c.optInt("color"));
            cue.active = c.optBoolean("active");
            out.add(cue);
        }
        return out;
    }

    /** Grid adjust set on the player, in ms, or null to use the analysis file's (design/index.html: tr.grid). */
    public Integer grid(Track t) {
        JSONObject e = root.optJSONObject(t.filePath);
        return e == null || !e.has("grid") ? null : e.optInt("grid");
    }

    public void saveGrid(Track t, int ms) {
        try {
            entry(t).put("grid", ms);
            write();
        } catch (JSONException ignored) {
            // cannot fail for an int
        }
    }

    public void saveCues(Track t, List<Cue> cues) {
        try {
            JSONArray a = new JSONArray();
            for (Cue c : cues) {
                JSONObject o = new JSONObject().put("slot", c.slot).put("time", c.timeMs).put("loop", c.loopMs).put("name", c.name).put("color", c.color);
                if (c.active) o.put("active", true);
                a.put(o);
            }
            entry(t).put("cues", a);
            write();
        } catch (JSONException ignored) {
            // cannot fail for these values
        }
    }

    private JSONObject entry(Track t) throws JSONException {
        JSONObject e = root.optJSONObject(t.filePath);
        if (e == null) {
            e = new JSONObject();
            root.put(t.filePath, e);
        }
        return e;
    }

    /**
     * Saves soon, off the main thread: changes within SAVE_DELAY_MS go out in one write, so
     * turning through ratings or colours never waits on the SD card.
     */
    private void write() {
        dirty = true;
        main.removeCallbacks(save);
        main.postDelayed(save, SAVE_DELAY_MS);
    }

    /** Writes pending edits now, in the background (called when the app is paused too). */
    public void flush() {
        main.removeCallbacks(save);
        if (!dirty) return;
        dirty = false;
        final byte[] bytes = root.toString().getBytes(UTF8); // made here, where the edits change
        writer.execute(() -> {
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(bytes);
                file.finishWrite(out);
                if (onSaved != null) main.post(onSaved);
            } catch (IOException e) {
                if (out != null) file.failWrite(out);
            }
        });
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
