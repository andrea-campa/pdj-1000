package app.ydj1000;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import app.ydj1000.export.Library;
import app.ydj1000.export.SqlCipher;
import app.ydj1000.export.WriteBack;

/**
 * "Save edits to the export": writes the player's edits into the export with {@link WriteBack},
 * using Android's own SQLite on the decrypted database. Runs on a background thread.
 */
final class SendEdits {
    private SendEdits() {}

    /** {@code list} comes from {@link Edits#forWriteBack}, taken on the main thread. */
    static WriteBack.Result run(Context context, Library lib, List<WriteBack.TrackEdit> list, WriteBack.PlaylistChanges playlists, final Prefs prefs, WriteBack.Progress progress) throws Exception {
        WriteBack.KeyCache cache = new WriteBack.KeyCache() {
            @Override public SqlCipher.Keys get(byte[] salt) {
                SqlCipher.Keys k = SqlCipher.Keys.decode(prefs.exportKeys());
                return k != null && Arrays.equals(k.salt, salt) ? k : null;
            }
            @Override public void put(SqlCipher.Keys keys) { prefs.exportKeys(keys.encode()); }
        };
        File work = new File(context.getCacheDir(), "writeback");
        try {
            return WriteBack.run(lib.root, list, playlists, work, AndroidDb::new, cache, progress);
        } finally {
            // Never leave a decrypted copy of the library in the cache, whatever happened.
            File[] left = work.listFiles();
            if (left != null) for (File f : left) f.delete();
        }
    }

    private static final class AndroidDb implements WriteBack.Database {
        private final SQLiteDatabase db;

        AndroidDb(File plain) throws IOException {
            try {
                // NO_LOCALIZED_COLLATORS: otherwise Android adds its android_metadata table to rekordbox's file
                db = SQLiteDatabase.openDatabase(plain.getPath(), null, SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
                db.beginTransaction();
            } catch (RuntimeException e) {
                throw new IOException("Could not open the export's database: " + e.getMessage());
            }
        }

        @Override public int update(String sql, Object... args) throws IOException {
            SQLiteStatement st = db.compileStatement(sql);
            try {
                bind(st, args);
                return st.executeUpdateDelete();
            } catch (RuntimeException e) {
                throw new IOException("The export's database refused a change: " + e.getMessage());
            } finally {
                st.close();
            }
        }

        @Override public long query(String sql, Object... args) throws IOException {
            SQLiteStatement st = db.compileStatement(sql);
            try {
                bind(st, args);
                return st.simpleQueryForLong();
            } catch (android.database.sqlite.SQLiteDoneException e) {
                return -1; // no row
            } catch (RuntimeException e) {
                throw new IOException("The export's database refused a question: " + e.getMessage());
            } finally {
                st.close();
            }
        }

        private static void bind(SQLiteStatement st, Object[] args) {
            for (int i = 0; i < args.length; i++) {
                Object a = args[i];
                if (a == null) st.bindNull(i + 1);
                else if (a instanceof Number) st.bindLong(i + 1, ((Number) a).longValue());
                else st.bindString(i + 1, a.toString());
            }
        }

        @Override public void commit() {
            db.setTransactionSuccessful();
        }

        @Override public void close() {
            try {
                db.endTransaction(); // no commit(): an error path rolls back
            } finally {
                db.close();
            }
        }
    }
}
