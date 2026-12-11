package app.ydj1000;

import android.os.Environment;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

import app.ydj1000.export.ExportReader;

/** Finds the storage root holding PIONEER/rekordbox/export.pdb (internal storage or SD card). */
final class ExportLocator {
    private ExportLocator() {}

    static File find() {
        Set<File> roots = new LinkedHashSet<File>();
        roots.add(Environment.getExternalStorageDirectory());
        addPaths(roots, System.getenv("EXTERNAL_STORAGE"));
        addPaths(roots, System.getenv("SECONDARY_STORAGE"));
        for (String parent : new String[] { "/storage", "/mnt", "/mnt/media_rw" }) {
            File[] kids = new File(parent).listFiles();
            if (kids != null) for (File k : kids) roots.add(k);
        }
        File best = null;
        long newest = -1;
        for (File r : roots) {
            if (r == null) continue;
            File db = ExportReader.databaseIn(r);
            if (db.isFile() && db.canRead() && db.lastModified() > newest) {
                best = r;
                newest = db.lastModified();
            }
        }
        return best;
    }

    /** Identifies one export: changes whenever rekordbox writes a new one. */
    static String stamp(File root) {
        File db = ExportReader.databaseIn(root), ext = new File(root, "PIONEER/rekordbox/exportExt.pdb");
        return db.length() + ":" + db.lastModified() + ":" + ext.length() + ":" + ext.lastModified() + ":" + root.getPath();
    }

    private static void addPaths(Set<File> roots, String paths) {
        if (paths == null) return;
        for (String p : paths.split(":")) if (!p.isEmpty()) roots.add(new File(p));
    }
}
