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
import app.y1deck.export.Playlist;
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

    /** Edited tracks, plus tracks added to playlists. */
    public int count() {
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        JSONArray adds = pl == null ? null : pl.optJSONArray("adds");
        return root.length() - (pl == null ? 0 : 1) + (adds == null ? 0 : adds.length());
    }

    // ------------------------------------------------------------------ playlists
    //
    // Under one key that is never a path: {"made": {"n1": {"name": "...", "id": 123}}, "adds": [{"to": "e:5" or "n:n1",
    // "name": "Warm-up", "path": "/Contents/...", "done": true}], "last": "e:5", "next": 2}. "id" is the playlist's id in
    // the export once saved; "done" marks adds already in the export. They stay laid over the playlists read from
    // export.pdb, which the player does not rewrite, until a new export from rekordbox has them.

    private static final String PLAYLISTS = "#playlists";
    /** Playlists made on the player by key, as laid over the library. */
    private final java.util.Map<String, Playlist> made = new java.util.HashMap<String, Playlist>();

    private JSONObject playlists() throws JSONException {
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        if (pl == null) { pl = new JSONObject(); root.put(PLAYLISTS, pl); }
        if (pl.optJSONObject("made") == null) pl.put("made", new JSONObject());
        if (pl.optJSONArray("adds") == null) pl.put("adds", new JSONArray());
        return pl;
    }

    /** "e:<id>" for a playlist of the export, "n:<key>" for one made here. */
    public String key(Playlist p) {
        for (java.util.Map.Entry<String, Playlist> e : made.entrySet()) if (e.getValue() == p) return "n:" + e.getKey();
        return "e:" + p.id;
    }

    /** The playlist tracks were last added to, or null. */
    public Playlist lastPlaylist(Library lib) {
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        return pl == null ? null : resolve(lib, pl.optString("last", null));
    }

    private Playlist resolve(Library lib, String key) {
        if (key == null || lib == null) return null;
        if (key.startsWith("n:")) return made.get(key.substring(2));
        try { return key.startsWith("e:") ? lib.playlist(Integer.parseInt(key.substring(2))) : null; } catch (NumberFormatException e) { return null; }
    }

    /** Adds the track to the playlist here and for the next save; false when it is in it already. */
    public boolean addToPlaylist(Playlist p, Track t) {
        if (p.tracks.contains(t)) return false;
        try {
            JSONObject pl = playlists();
            String key = key(p);
            pl.getJSONArray("adds").put(new JSONObject().put("to", key).put("name", p.name).put("path", t.filePath));
            pl.put("last", key);
            p.tracks.add(t);
            write();
        } catch (JSONException e) {
            return false;
        }
        return true;
    }

    /** A new, empty playlist, first in the top level. */
    public Playlist newPlaylist(Library lib, String name) {
        try {
            JSONObject pl = playlists();
            int n = pl.optInt("next", 1);
            pl.put("next", n + 1);
            String key = "p" + n;
            pl.getJSONObject("made").put(key, new JSONObject().put("name", name));
            Playlist p = Playlist.made(-n, name);
            made.put(key, p);
            lib.addPlaylist(p);
            write();
            return p;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Lays the playlists made here and the added tracks over a freshly read library. */
    private void applyPlaylists(Library lib) {
        made.clear();
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        if (pl == null) return;
        JSONObject m = pl.optJSONObject("made");
        if (m != null) {
            for (Iterator<String> it = m.keys(); it.hasNext(); ) {
                String key = it.next();
                JSONObject o = m.optJSONObject(key);
                if (o == null) continue;
                String name = o.optString("name");
                Playlist inExport = o.has("id") ? lib.playlist(o.optInt("id")) : null;
                if (inExport != null && inExport.name.equals(name)) { made.put(key, inExport); continue; } // a new export has it
                Playlist p = Playlist.made(-1 - made.size(), name);
                made.put(key, p);
                lib.addPlaylist(p);
            }
        }
        JSONArray adds = pl.optJSONArray("adds");
        for (int i = 0; adds != null && i < adds.length(); i++) {
            JSONObject a = adds.optJSONObject(i);
            if (a == null) continue;
            Playlist p = resolve(lib, a.optString("to"));
            Track t = lib.trackAt(a.optString("path"));
            if (p != null && t != null && !p.tracks.contains(t)) p.tracks.add(t);
        }
    }

    /** The playlist changes not yet in the export. */
    public WriteBack.PlaylistChanges playlistsForWriteBack() {
        WriteBack.PlaylistChanges c = new WriteBack.PlaylistChanges();
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        if (pl == null) return c;
        JSONObject m = pl.optJSONObject("made");
        for (Iterator<String> it = m == null ? null : m.keys(); it != null && it.hasNext(); ) {
            String key = it.next();
            JSONObject o = m.optJSONObject(key);
            if (o == null) continue;
            WriteBack.NewPlaylist n = new WriteBack.NewPlaylist(key, o.optString("name"));
            n.id = o.optLong("id", -1);
            c.made.add(n); // saved ones too: adds to them need their id, and the write skips them
        }
        JSONArray adds = pl.optJSONArray("adds");
        for (int i = 0; adds != null && i < adds.length(); i++) {
            JSONObject a = adds.optJSONObject(i);
            if (a == null || a.optBoolean("done")) continue;
            String to = a.optString("to");
            int id = 0;
            try { if (to.startsWith("e:")) id = Integer.parseInt(to.substring(2)); } catch (NumberFormatException ignored) {}
            c.adds.add(new WriteBack.PlaylistAdd(a.optString("path"), id, to.startsWith("n:") ? to.substring(2) : null, a.optString("name")));
        }
        if (c.adds.isEmpty()) {
            boolean unsaved = false;
            for (WriteBack.NewPlaylist n : c.made) unsaved |= n.id <= 0;
            if (!unsaved) c.made.clear();
        }
        return c;
    }

    /** After a successful write-back: playlists made here have their export ids, and those adds are done. */
    public void playlistsWritten(WriteBack.PlaylistChanges c) {
        JSONObject pl = root.optJSONObject(PLAYLISTS);
        if (pl == null || c.isEmpty()) return;
        try {
            JSONObject m = pl.optJSONObject("made");
            for (WriteBack.NewPlaylist n : c.made) {
                JSONObject o = m == null ? null : m.optJSONObject(n.key);
                if (o != null && n.id > 0) o.put("id", n.id);
            }
            JSONArray adds = pl.optJSONArray("adds");
            for (WriteBack.PlaylistAdd w : c.adds) {
                if (!w.written) continue;
                String to = w.newKey != null ? "n:" + w.newKey : "e:" + w.exportId;
                for (int i = 0; adds != null && i < adds.length(); i++) {
                    JSONObject a = adds.optJSONObject(i);
                    if (a != null && !a.optBoolean("done") && to.equals(a.optString("to")) && w.path.equals(a.optString("path"))) { a.put("done", true); break; }
                }
            }
            write();
        } catch (JSONException ignored) {
            // values are primitives: cannot fail
        }
    }

    /**
     * Applies stored rating, colour, comment and plays to the freshly read library. My Tags stored
     * by older versions are dropped: rekordbox does not import them, so the player no longer edits them.
     */
    public void apply(Library lib) {
        dropTags();
        applyPlaylists(lib);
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

    /** Grid adjust set on the player, in ms, or null to use the analysis file's. */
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
