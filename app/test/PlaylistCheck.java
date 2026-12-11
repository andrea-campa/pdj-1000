import app.ydj1000.export.WriteBack;

import java.io.File;
import java.lang.reflect.Method;

/**
 * Runs WriteBack's playlist writing on a small database made with the rekordbox schema (sqlite3
 * standing in for Android's SQLite):  java PlaylistCheck <work dir>
 * Checks the playlist tables after a first and a second run (the second must change nothing), and
 * exits with 1 when anything differs.
 */
public final class PlaylistCheck {
    public static void main(String[] a) throws Exception {
        File db = new File(a[0], "playlists.db");
        db.delete();
        WriteBackCheck.Cli d = new WriteBackCheck.Cli(db);
        d.run("CREATE TABLE content(content_id integer primary key, path varchar);"
                + "CREATE TABLE playlist(playlist_id integer primary key, sequenceNo integer, name varchar, image_id integer, attribute integer, playlist_id_parent integer);"
                + "CREATE TABLE playlist_content(playlist_id integer, content_id integer, sequenceNo integer);"
                + "INSERT INTO content VALUES (1, '/Contents/a.mp3'), (2, '/Contents/b.mp3'), (3, '/Contents/c.mp3');"
                + "INSERT INTO playlist VALUES (1, 0, 'Folder', NULL, 1, 0), (2, 0, 'Warm-up', NULL, 0, 1), (3, 1, 'Peak', NULL, 0, 0);"
                + "INSERT INTO playlist_content VALUES (2, 1, 1), (2, 2, 2);");
        for (int run = 1; run <= 2; run++) {
            WriteBack.PlaylistChanges c = new WriteBack.PlaylistChanges();
            WriteBack.NewPlaylist n = new WriteBack.NewPlaylist("p1", "Y1 picks");
            c.made.add(n);
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/c.mp3", 2, null, "Warm-up")); // existing playlist, new track
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/a.mp3", 2, null, "Warm-up")); // already in it
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/b.mp3", 0, "p1", "Y1 picks")); // the new one
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/a.mp3", 0, "p1", "Y1 picks"));
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/x.mp3", 3, null, "Peak")); // track not in the export
            c.adds.add(new WriteBack.PlaylistAdd("/Contents/a.mp3", 9, null, "Gone")); // playlist not in the export
            WriteBack.Result r = new WriteBack.Result();
            Method m = WriteBack.class.getDeclaredMethod("writePlaylists", WriteBack.Database.class, WriteBack.PlaylistChanges.class, WriteBack.Result.class);
            m.setAccessible(true);
            m.invoke(null, d, c, r);
            String lists = d.run("SELECT playlist_id, sequenceNo, name, attribute, playlist_id_parent FROM playlist ORDER BY playlist_id;");
            String content = d.run("SELECT playlist_id, content_id, sequenceNo FROM playlist_content ORDER BY playlist_id, sequenceNo;");
            System.out.println("run " + run + ": made " + r.playlistsMade + ", added " + r.playlistAdds + ", missing " + r.playlistMissing + ", new id " + n.id);
            // as rekordbox does it: the new list gets the next id at the top, the others move down one,
            // and adds go at the end; the second run finds everything done and changes nothing
            check("made", r.playlistsMade == (run == 1 ? 1 : 0));
            check("added", r.playlistAdds == (run == 1 ? 3 : 0));
            check("missing", r.playlistMissing == 2);
            check("new id", n.id == 4);
            check("playlists", lists.equals("1|1|Folder|1|0\n2|0|Warm-up|0|1\n3|2|Peak|0|0\n4|0|Y1 picks|0|0"));
            check("contents", content.equals("2|1|1\n2|2|2\n2|3|3\n4|2|1\n4|1|2"));
        }
        System.out.println(failures == 0 ? "PlaylistCheck: all passed" : "PlaylistCheck: " + failures + " failed");
        if (failures > 0) System.exit(1);
    }

    private static int failures;

    private static void check(String what, boolean ok) {
        if (!ok) { failures++; System.out.println("  FAILED: " + what); }
    }
}
