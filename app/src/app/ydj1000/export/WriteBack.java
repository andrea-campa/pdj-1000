package app.ydj1000.export;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Writes the player's edits into the export so that rekordbox's own Update Collection
 * (right-click the device) takes them into the collection. Tested against rekordbox 7:
 *
 *  - rating, colour and comment: the track's row in exportLibrary.db (Device Library Plus),
 *    marked with hasModified = 1 and a higher informationUpdateCount;
 *  - plays: one row per play in the device history (history, history_content), the way a CDJ
 *    records them. rekordbox raises the play count for each and then empties the history on the
 *    card, so a play is counted once. It ignores djPlayCount;
 *  - cues: the cue lists in ANLZ0000.DAT/.EXT ({@link CueLists}), with a higher cueUpdateCount:
 *    memory cues, loops and hot cues A to H with their names; a hot cue colour comes in as the
 *    nearest of rekordbox's palette. rekordbox ignores a colour change alone on a hot cue it
 *    already has (same slot and time), so a recolour on the player stays on the player;
 *  - grid adjust: the offset in the beat grid of ANLZ0000.DAT where Pioneer's players keep it
 *    ({@link BeatGrid}), with a higher analysisDataUpdateCount. Not yet checked against rekordbox;
 *  - playlists: new playlists and tracks added to playlists, in the playlist and playlist_content
 *    tables, as rekordbox's own Devices tree writes them (a new playlist takes the largest id + 1
 *    and goes first in the top level; a track is appended). Tested by the user in rekordbox;
 *  - AutomaticSync="0" in playlists3*.sync, or rekordbox exports to the card as soon as it is
 *    plugged in and overwrites everything written here (only when a run changed something).
 *
 * A track's .DAT and .EXT are replaced together through {@link SafeReplace}: both are written in
 * full first, the originals are kept until the new files read back correctly, and an interrupted
 * write is undone the next time.
 *
 * export.pdb is not touched: rekordbox ignores it for this and rewrites it after updating.
 * My Tags are not written: rekordbox does not take them from a device.
 *
 * The database is decrypted into {@code work}, edited there through {@link Opener} (Android's
 * SQLite on the player, anything else in tests), encrypted again, checked, and only then put
 * in place of the original. Cue files are written last, so a failure part way leaves at worst
 * a counter that makes rekordbox read unchanged cues again.
 */
public final class WriteBack {
    private WriteBack() {}

    public interface Database {
        /** Runs an UPDATE or INSERT and returns the number of rows it changed. */
        int update(String sql, Object... args) throws IOException;
        /** Runs a query and returns the first column of its first row as a number, or -1 for no row. */
        long query(String sql, Object... args) throws IOException;
        /** Makes the transaction permanent; close() rolls it back if this was not called. */
        void commit() throws IOException;
        void close() throws IOException;
    }

    public interface Opener { Database open(File plain) throws IOException; }

    /** Keeps derived keys between runs: deriving them takes many seconds on the player. */
    public interface KeyCache {
        SqlCipher.Keys get(byte[] salt);
        void put(SqlCipher.Keys keys);
    }

    public interface Progress { void step(String text); }

    /** One track's edits. Null fields are left as they are in the export. */
    public static final class TrackEdit {
        public final String path;
        public Integer rating, color;
        /** Plays on the player not yet written to the export. */
        public int newPlays;
        public String comment;
        /** The full cue list wanted, or null to leave cues alone. */
        public List<Cue> cues;
        /** Grid adjust in ms ({@link BeatGrid}), or null to leave the beat grid alone. */
        public Integer grid;
        /** ANLZ0000.DAT of the track (needed for cues and the grid). */
        public File analysis;
        public float bpm;
        /** Set by the run: the track was in the export, and cues/grid were actually saved. */
        public boolean written, cuesSaved, gridSaved, cuesSkipped, gridSkipped;

        public TrackEdit(String path) { this.path = path; }
    }

    /** A playlist made on the player. {@code id} is set once it is in the export. */
    public static final class NewPlaylist {
        public final String key, name;
        public long id = -1;
        public NewPlaylist(String key, String name) { this.key = key; this.name = name; }
    }

    /**
     * A track added to a playlist: one of the export's ({@code exportId}, with its name to check it
     * is the same playlist in exportLibrary.db) or one made on the player ({@code newKey}).
     */
    public static final class PlaylistAdd {
        public final String path, newKey, name;
        public final int exportId;
        public boolean written;
        public PlaylistAdd(String path, int exportId, String newKey, String name) { this.path = path; this.exportId = exportId; this.newKey = newKey; this.name = name; }
    }

    public static final class PlaylistChanges {
        public final List<NewPlaylist> made = new ArrayList<NewPlaylist>();
        public final List<PlaylistAdd> adds = new ArrayList<PlaylistAdd>();
        public boolean isEmpty() { return made.isEmpty() && adds.isEmpty(); }
    }

    public static final class Result {
        public int tracks, infoChanged, cuesChanged, gridsChanged, plays, notInExport;
        /** Playlists made and tracks added; adds whose playlist or track is not in exportLibrary.db. */
        public int playlistsMade, playlistAdds, playlistMissing;
        /** Tracks whose cues could not be saved: their analysis files are missing, or there is no .EXT to hold the cue lists. */
        public int cuesSkipped;
    }

    /** One track's analysis files as they will be written. */
    private static final class AnlzPlan {
        final TrackEdit edit;
        final File dat, ext;
        byte[] newDat, newExt;
        boolean cues, grid;
        AnlzPlan(TrackEdit e, File dat, File ext) { edit = e; this.dat = dat; this.ext = ext; }
    }

    /**
     * Works out the new .DAT and .EXT for a track's cue and grid edits, reading only. Returns
     * null when neither file would change.
     */
    private static AnlzPlan plan(TrackEdit e, Result r) throws IOException {
        e.cuesSaved = e.gridSaved = e.cuesSkipped = e.gridSkipped = false;
        if (e.cues == null && e.grid == null) return null;
        if (e.analysis == null || !e.analysis.isFile()) {
            if (e.cues != null) { e.cuesSkipped = true; r.cuesSkipped++; }
            if (e.grid != null) e.gridSkipped = true;
            return null;
        }
        File ext = Analysis.sibling(e.analysis, "EXT");
        SafeReplace.recover(e.analysis);
        SafeReplace.recover(ext);
        AnlzPlan p = new AnlzPlan(e, e.analysis, ext);
        byte[] d0 = CueLists.readAll(p.dat), x0 = ext.isFile() ? CueLists.readAll(ext) : null;
        byte[] d = d0, x = x0;
        if (e.cues != null && x0 == null) { e.cuesSkipped = true; r.cuesSkipped++; }
        else if (e.cues != null) {
            byte[][] built = CueLists.build(d0, x0, CueLists.merge(CueLists.read(ext), e.cues, e.bpm));
            p.cues = !Arrays.equals(built[0], d0) || !Arrays.equals(built[1], x0);
            d = built[0];
            x = built[1];
        }
        if (e.grid != null && BeatGrid.offset(ByteBuffer.wrap(d)) != e.grid) {
            byte[] g = BeatGrid.withOffset(d, e.grid);
            if (g != null) { d = g; p.grid = true; }
            else e.gridSkipped = true;
        }
        // Nothing to write is fine: the export already has this cue list or offset.
        if (e.cues != null && !e.cuesSkipped) e.cuesSaved = true;
        if (e.grid != null && !e.gridSkipped) e.gridSaved = true;
        if (!p.cues && !p.grid) return null;
        p.newDat = d;
        p.newExt = x != x0 && !Arrays.equals(x, x0) ? x : null;
        return p;
    }

    public static File database(File root) { return new File(root, "PIONEER/rekordbox/exportLibrary.db"); }

    public static Result run(File root, List<TrackEdit> edits, File work, Opener opener, KeyCache cache, Progress progress)
            throws IOException, GeneralSecurityException {
        return run(root, edits, null, work, opener, cache, progress);
    }

    public static Result run(File root, List<TrackEdit> edits, PlaylistChanges playlists, File work, Opener opener, KeyCache cache, Progress progress)
            throws IOException, GeneralSecurityException {
        File db = database(root);
        if (!db.isFile()) {
            throw new IOException("This export has no Device Library Plus database. Export again from rekordbox 6.8 or later with Device Library Plus on.");
        }
        File wal = new File(db.getPath() + "-wal"), shm = new File(db.getPath() + "-shm");
        recoverDatabase(db, wal, false);
        if (!work.isDirectory() && !work.mkdirs()) throw new IOException("No room to work in");
        File plain = new File(work, "library.db"), verify = new File(work, "verify.db");
        clean(plain, verify);

        progress.step("Unlocking the export");
        byte[] salt = SqlCipher.salt(db);
        SqlCipher.Keys keys = cache.get(salt);
        if (keys == null) keys = SqlCipher.derive(salt, SqlCipher.passphrase());
        try {
            SqlCipher.decrypt(db, wal, plain, keys); // rekordbox leaves a fresh export mostly in the log
        } catch (GeneralSecurityException | IOException first) {
            // SQLCipher 3 and some rekordbox builds use 64,000 rounds instead of 256,000.
            boolean opened = false;
            for (int rounds : new int[] { 64000, 1 }) {
                try {
                    keys = SqlCipher.derive(salt, SqlCipher.passphrase(), rounds);
                    SqlCipher.decrypt(db, wal, plain, keys);
                    opened = true;
                    break;
                } catch (GeneralSecurityException | IOException ignored) {
                    // try the next one
                }
            }
            if (!opened) throw new IOException("Could not unlock the export database. Wrong key or an unsupported SQLCipher layout.");
        }
        cache.put(keys);

        // work out which analysis files change, before anything on the card does
        progress.step("Checking cues and beat grids");
        Result r = new Result();
        List<AnlzPlan> plans = new ArrayList<AnlzPlan>();
        for (TrackEdit e : edits) {
            AnlzPlan p = plan(e, r);
            if (p != null) plans.add(p);
        }

        progress.step("Writing track changes");
        byte[] modes = header(plain, 18, 2); // the journal mode, which an opener may change (Android's SQLite does)
        Database d = opener.open(plain);
        long history = -1, playNo = 0; // the history the plays go into, made when the first one comes
        boolean metadata = false; // a cue or grid list was part of this run, even if its files were already right
        try {
            for (TrackEdit e : edits) {
                e.written = false;
                String path = rowPath(d, e.path);
                if (path == null) { r.notInExport++; continue; }
                e.written = true;
                r.tracks++;
                boolean info = false;
                if (e.rating != null || e.color != null || e.comment != null) {
                    info |= d.update("UPDATE content SET rating = coalesce(?, rating), color_id = coalesce(?, color_id), djComment = coalesce(?, djComment),"
                            + " hasModified = 1, informationUpdateCount = coalesce(informationUpdateCount, 0) + 1"
                            + " WHERE path = ? AND (rating IS NOT coalesce(?, rating) OR color_id IS NOT coalesce(?, color_id) OR djComment IS NOT coalesce(?, djComment))",
                            e.rating, e.color, e.comment, path, e.rating, e.color, e.comment) > 0;
                }
                if (info) r.infoChanged++;
                if (e.newPlays > 0) {
                    long content = d.query("SELECT content_id FROM content WHERE path = ?", path);
                    if (history < 0) {
                        history = d.query("SELECT coalesce(max(history_id), 0) + 1 FROM history");
                        long seq = d.query("SELECT coalesce(max(sequenceNo), 0) + 1 FROM history");
                        d.update("INSERT INTO history (history_id, sequenceNo, name, attribute, history_id_parent) VALUES (?, ?, ?, 0, 0)",
                                history, seq, "YDJ-1000");
                        playNo = d.query("SELECT coalesce(max(sequenceNo), 0) FROM history_content WHERE history_id = ?", history);
                    }
                    for (int i = 0; i < e.newPlays; i++) {
                        d.update("INSERT INTO history_content (history_id, content_id, sequenceNo) VALUES (?, ?, ?)", history, content, ++playNo);
                    }
                    r.plays += e.newPlays;
                }
                if (e.cues != null && !e.cuesSkipped) {
                    metadata = true;
                    d.update("UPDATE content SET hasModified = 1, cueUpdateCount = coalesce(cueUpdateCount, 0) + 1 WHERE path = ?", path);
                }
                if (e.grid != null && !e.gridSkipped) { // the beat grid is analysis data, as a CDJ's grid adjust is
                    metadata = true;
                    d.update("UPDATE content SET hasModified = 1, analysisDataUpdateCount = coalesce(analysisDataUpdateCount, 0) + 1 WHERE path = ?", path);
                }
            }
            if (playlists != null && !playlists.isEmpty()) writePlaylists(d, playlists, r);
            d.commit();
        } finally {
            d.close();
        }
        File plainWal = new File(plain.getPath() + "-wal");
        if (plainWal.length() > 0) throw new IOException("The database was not written out fully");
        putHeader(plain, 18, modes);

        boolean wrote = metadata || r.infoChanged > 0 || r.plays > 0 || r.playlistsMade > 0 || r.playlistAdds > 0 || !plans.isEmpty();

        // The sync setting is a small file of its own. Do it before any data changes, so a
        // failure here leaves the card exactly as it was instead of failing after a commit.
        if (wrote) turnOffAutomaticSync(root); // a run that changed nothing leaves the card as it was

        // Write the analysis files before the database. If an ANLZ write fails, the database
        // has not been committed, so a retry cannot insert the plays twice. Cue and grid
        // writes are idempotent, so retrying after a database failure is harmless.
        for (int i = 0; i < plans.size(); i++) {
            progress.step("Writing analysis files " + (i + 1) + " of " + plans.size());
            AnlzPlan p = plans.get(i);
            List<File> files = new ArrayList<File>();
            List<byte[]> data = new ArrayList<byte[]>();
            files.add(p.dat);
            data.add(p.newDat);
            if (p.newExt != null) { files.add(p.ext); data.add(p.newExt); }
            SafeReplace.replaceAll(files, data);
            if (p.cues) r.cuesChanged++;
            if (p.grid) r.gridsChanged++;
        }

        if (wrote) {
            progress.step("Saving the export");
            File tmp = new File(db.getPath() + ".y1tmp");
            SqlCipher.encrypt(plain, tmp, keys);
            SqlCipher.decrypt(tmp, verify, keys); // every page must check out before it replaces the original
            replaceDatabase(tmp, db, wal, shm);
        }

        clean(plain, verify);
        return r;
    }

    private static final int FOLDER = 1;

    /**
     * New playlists first (largest id + 1, first in the top level, the others moved down one), then
     * the added tracks, each appended to its playlist unless it is in it already. A playlist made
     * here before, in a run whose result was not recorded, is found by its name and reused.
     */
    private static void writePlaylists(Database d, PlaylistChanges c, Result r) throws IOException {
        for (NewPlaylist n : c.made) {
            if (n.id > 0 && d.query("SELECT playlist_id FROM playlist WHERE playlist_id = ?", n.id) > 0) continue;
            long id = d.query("SELECT playlist_id FROM playlist WHERE name = ? AND coalesce(playlist_id_parent, 0) = 0 AND coalesce(attribute, 0) != ? ORDER BY playlist_id DESC", n.name, FOLDER);
            if (id <= 0) {
                id = d.query("SELECT coalesce(max(playlist_id), 0) + 1 FROM playlist");
                d.update("UPDATE playlist SET sequenceNo = sequenceNo + 1 WHERE coalesce(playlist_id_parent, 0) = 0");
                d.update("INSERT INTO playlist (playlist_id, sequenceNo, name, image_id, attribute, playlist_id_parent) VALUES (?, 0, ?, NULL, 0, 0)", id, n.name);
                r.playlistsMade++;
            }
            n.id = id;
        }
        for (PlaylistAdd a : c.adds) {
            long list = -1;
            if (a.newKey != null) {
                for (NewPlaylist n : c.made) if (n.key.equals(a.newKey)) list = n.id;
            } else {
                list = d.query("SELECT playlist_id FROM playlist WHERE playlist_id = ? AND name = ?", a.exportId, a.name);
                if (list <= 0 && d.query("SELECT count(*) FROM playlist WHERE name = ? AND coalesce(attribute, 0) != ?", a.name, FOLDER) == 1)
                    list = d.query("SELECT playlist_id FROM playlist WHERE name = ? AND coalesce(attribute, 0) != ?", a.name, FOLDER);
            }
            String path = rowPath(d, a.path);
            if (list <= 0 || path == null) { r.playlistMissing++; continue; }
            long content = d.query("SELECT content_id FROM content WHERE path = ?", path);
            if (d.query("SELECT count(*) FROM playlist_content WHERE playlist_id = ? AND content_id = ?", list, content) == 0) {
                d.update("INSERT INTO playlist_content (playlist_id, content_id, sequenceNo) SELECT ?, ?, coalesce(max(sequenceNo), 0) + 1 FROM playlist_content WHERE playlist_id = ?",
                        list, content, list);
                r.playlistAdds++;
            }
            a.written = true;
        }
    }

    /**
     * The track's path as the database spells it, or null if it has no row. export.pdb and
     * exportLibrary.db may store accented names in different Unicode forms, so both are tried.
     */
    private static String rowPath(Database d, String path) throws IOException {
        for (String p : new String[] { path, Normalizer.normalize(path, Normalizer.Form.NFC), Normalizer.normalize(path, Normalizer.Form.NFD) }) {
            if (d.update("UPDATE content SET path = path WHERE path = ?", p) > 0) return p;
        }
        return null;
    }

    private static final java.util.regex.Pattern AUTO_SYNC = java.util.regex.Pattern.compile("(AutomaticSync\\s*=\\s*)([\"'])([^\"']*)\\2");

    /** Sets AutomaticSync="0" in the card's sync settings (rekordbox otherwise overwrites the card on insert). */
    static void turnOffAutomaticSync(File root) throws IOException {
        Charset utf8 = Charset.forName("UTF-8");
        for (String name : new String[] { "playlists3.sync", "playlists3Plus.sync" }) {
            File f = new File(root, "PIONEER/rekordbox/" + name);
            if (!f.isFile() || f.length() > 1 << 20) continue;
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            try {
                int n = 0;
                while (n < b.length) {
                    int got = in.read(b, n, b.length - n);
                    if (got < 0) break;
                    n += got;
                }
            } finally {
                in.close();
            }
            String s = new String(b, utf8);
            // the attribute as written, whatever its spacing, quotes or value; anything but 0 is turned off
            java.util.regex.Matcher m = AUTO_SYNC.matcher(s);
            StringBuffer fixed = new StringBuffer();
            boolean changed = false;
            while (m.find()) {
                boolean on = !m.group(3).trim().equals("0");
                changed |= on;
                m.appendReplacement(fixed, java.util.regex.Matcher.quoteReplacement(on ? m.group(1) + m.group(2) + "0" + m.group(2) : m.group()));
            }
            m.appendTail(fixed);
            if (!changed) continue;
            File tmp = new File(f.getPath() + ".y1tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(fixed.toString().getBytes(utf8));
                out.getFD().sync();
            } finally {
                out.close();
            }
            replace(tmp, f);
        }
    }

    private static byte[] header(File f, int at, int n) throws IOException {
        byte[] b = new byte[n];
        RandomAccessFile r = new RandomAccessFile(f, "r");
        try {
            r.seek(at);
            r.readFully(b);
        } finally {
            r.close();
        }
        return b;
    }

    private static void putHeader(File f, int at, byte[] b) throws IOException {
        RandomAccessFile r = new RandomAccessFile(f, "rw");
        try {
            r.seek(at);
            r.write(b);
        } finally {
            r.close();
        }
    }

    static void replace(File tmp, File target) throws IOException {
        if (tmp.renameTo(target)) return;
        // FAT on older kernels will not rename over an existing file
        if (!target.delete() || !tmp.renameTo(target)) throw new IOException("Could not replace " + target.getName());
    }

    /**
     * Installs a verified new database with a recoverable rename sequence. The database and
     * its log are set aside first; if anything fails they are put back. A crash leaves either
     * the old pair, the new database with the old pair beside it, or the .y1bak pair and a
     * missing database, and recoverDatabase() finishes the job on the next run.
     */
    private static void replaceDatabase(File tmp, File db, File wal, File shm) throws IOException {
        recoverDatabase(db, wal, true); // keep the freshly written .y1tmp
        File bak = new File(db.getPath() + ".y1bak"), walBak = new File(wal.getPath() + ".y1bak");
        if (!db.renameTo(bak)) throw new IOException("Could not set " + db.getName() + " aside");
        if (wal.isFile() && !wal.renameTo(walBak)) {
            restore(db, bak);
            throw new IOException("Could not set the old database log aside");
        }
        if (!tmp.renameTo(db)) {
            restore(db, bak);
            if (walBak.isFile()) walBak.renameTo(wal);
            throw new IOException("Could not put the new database in place");
        }
        if (shm.exists() && !shm.delete()) {
            db.delete();
            restore(db, bak);
            if (walBak.isFile()) walBak.renameTo(wal);
            throw new IOException("Could not remove the old database memory file");
        }
        walBak.delete();
        bak.delete();
    }

    /** Puts the old database back if a replacement was interrupted before the new one was in place. */
    private static void recoverDatabase(File db, File wal, boolean keepTmp) throws IOException {
        File bak = new File(db.getPath() + ".y1bak"), walBak = new File(wal.getPath() + ".y1bak");
        File tmp = new File(db.getPath() + ".y1tmp");
        if (!db.isFile() && bak.isFile()) {
            if (!bak.renameTo(db)) throw new IOException("Could not put " + db.getName() + " back from its backup");
            if (walBak.isFile() && !walBak.renameTo(wal)) throw new IOException("Could not put the old database log back");
        }
        if (db.isFile()) {
            // A database is present: either the old one was never moved or the new one was
            // installed. In both cases the set-aside pair is stale. Do not delete the new
            // .y1tmp while replaceDatabase is about to use it.
            if (!keepTmp) tmp.delete();
            bak.delete();
            walBak.delete();
        }
    }

    private static void restore(File db, File bak) throws IOException {
        if (!bak.isFile()) return;
        if (db.exists() && !db.delete()) throw new IOException("Could not remove the half-written " + db.getName());
        if (!bak.renameTo(db)) throw new IOException("Could not put " + db.getName() + " back; it is " + bak.getName());
    }

    private static void clean(File... files) {
        for (File f : files) {
            f.delete();
            new File(f.getPath() + "-wal").delete();
            new File(f.getPath() + "-shm").delete();
            new File(f.getPath() + "-journal").delete();
        }
    }
}
