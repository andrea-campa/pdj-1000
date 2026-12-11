import app.ydj1000.export.Cue;
import app.ydj1000.export.SqlCipher;
import app.ydj1000.export.WriteBack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Runs the write-back on a copy of an export, with the sqlite3 command line standing in for
 * Android's SQLite:
 *   java WriteBackCheck <export root> <work dir> <path> <rating> <color> <comment> <new plays> [<ANLZ0000.DAT>]
 * With a DAT, adds a memory cue at 1000 ms and hot cues C to H (the player's colours) to the track's cues;
 * a hot cue already in one of those slots is given that slot's colour, as if recoloured on the player.
 */
public final class WriteBackCheck {
    public static void main(String[] a) throws Exception {
        WriteBack.TrackEdit e = new WriteBack.TrackEdit(a[2]);
        e.rating = Integer.valueOf(a[3]);
        e.color = Integer.valueOf(a[4]);
        e.comment = a[5];
        e.newPlays = Integer.parseInt(a[6]);
        if (a.length > 7) {
            e.analysis = new File(a[7]);
            e.cues = new ArrayList<Cue>(app.ydj1000.export.Analysis.read(e.analysis).cues);
            add(e.cues, new Cue(0, 1000, -1, "Y1 memory", Cue.DEFAULT_MEMORY));
            // hot cues C to H, one second apart, in the player's colours (Ui.CUE_COLORS)
            int[] colors = { 0xFF2EC4C9, 0xFF3D7FF2, 0xFF9D63F2, 0xFFF35FB0, 0xFFF59331, 0xFFEBCB2F };
            for (int slot = 3; slot <= 8; slot++) add(e.cues, new Cue(slot, 1000 * (slot - 1), -1, "Y1 hot " + (char) ('A' + slot - 1), colors[slot - 3]));
            e.bpm = 125;
        }
        final SqlCipher.Keys[] cache = new SqlCipher.Keys[1];
        WriteBack.KeyCache kc = new WriteBack.KeyCache() {
            public SqlCipher.Keys get(byte[] salt) { return cache[0] != null && Arrays.equals(cache[0].salt, salt) ? cache[0] : null; }
            public void put(SqlCipher.Keys k) { cache[0] = k; }
        };
        WriteBack.Result r = WriteBack.run(new File(a[0]), Arrays.asList(e), new File(a[1]), Cli::new, kc, s -> System.out.println("  " + s));
        System.out.printf("tracks %d, info %d, cues %d, plays %d, not in export %d%n", r.tracks, r.infoChanged, r.cuesChanged, r.plays, r.notInExport);
    }

    /** Adds a cue unless that hot cue slot is taken, or a memory cue is already at that time. */
    static void add(List<Cue> cues, Cue c) {
        for (Cue x : cues) {
            if (x.slot == c.slot && (c.slot > 0 || x.timeMs == c.timeMs)) {
                if (c.slot > 0) x.color = c.color;
                return;
            }
        }
        cues.add(c);
    }

    /** Collects statements and runs each through sqlite3 (values inlined as SQL literals). */
    static final class Cli implements WriteBack.Database {
        final File db;
        Cli(File db) { this.db = db; }
        public int update(String sql, Object... args) throws IOException {
            StringBuilder s = new StringBuilder();
            int n = 0;
            for (char c : sql.toCharArray()) {
                if (c != '?') { s.append(c); continue; }
                Object v = args[n++];
                s.append(v == null ? "NULL" : v instanceof Number ? v.toString() : "'" + v.toString().replace("'", "''") + "'");
            }
            String out = run(s + "; SELECT changes();");
            try { return Integer.parseInt(out.substring(out.lastIndexOf('\n') + 1)); }
            catch (NumberFormatException x) { throw new IOException("sqlite3: " + out); }
        }
        public long query(String sql, Object... args) throws IOException {
            StringBuilder s = new StringBuilder();
            int n = 0;
            for (char c : sql.toCharArray()) {
                if (c != '?') { s.append(c); continue; }
                Object v = args[n++];
                s.append(v == null ? "NULL" : v instanceof Number ? v.toString() : "'" + v.toString().replace("'", "''") + "'");
            }
            String out = run(s.toString());
            if (out.isEmpty()) return -1;
            try { return Long.parseLong(out.split("\n")[0]); }
            catch (NumberFormatException x) { throw new IOException("sqlite3: " + out); }
        }
        String run(String sql) throws IOException {
            Process p = new ProcessBuilder("sqlite3", db.getPath(), sql).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            try { p.waitFor(); } catch (InterruptedException x) { throw new IOException(x); }
            return out;
        }
        public void commit() {}
        public void close() {}
    }
}
