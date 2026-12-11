package app.ydj1000.export;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Replaces a track's analysis files (.DAT and .EXT) as one step, so a failure part way never
 * leaves one file new and the other old, and never loses a file:
 *
 *  1. every new file is written in full next to its original as NAME.y1new and synced;
 *  2. each original is renamed to NAME.y1bak and the new file takes its name;
 *  3. every file is read back and compared with what was meant to be written;
 *  4. only then are the .y1bak copies removed.
 *
 * If step 2 or 3 fails, the originals are put back. If the player dies between 2 and 4, the
 * next write finds the .y1bak copies and puts them back first ({@link #recover}); the edits
 * are still on the player and are written again.
 */
public final class SafeReplace {
    private SafeReplace() {}

    public static void replaceAll(List<File> files, List<byte[]> data) throws IOException {
        int n = files.size();
        for (File f : files) recover(f);
        File[] fresh = new File[n], bak = new File[n];
        for (int i = 0; i < n; i++) {
            fresh[i] = sibling(files.get(i), ".y1new");
            bak[i] = sibling(files.get(i), ".y1bak");
            bak[i].delete();
            write(fresh[i], data.get(i));
        }
        boolean[] swapped = new boolean[n];
        try {
            for (int i = 0; i < n; i++) {
                File f = files.get(i);
                if (!f.renameTo(bak[i])) throw new IOException("Could not set " + f.getName() + " aside");
                swapped[i] = true;
                if (!fresh[i].renameTo(f)) throw new IOException("Could not put the new " + f.getName() + " in place");
            }
            for (int i = 0; i < n; i++) {
                if (!Arrays.equals(CueLists.readAll(files.get(i)), data.get(i))) throw new IOException(files.get(i).getName() + " did not read back as written");
            }
        } catch (IOException e) {
            for (int i = 0; i < n; i++) {
                fresh[i].delete();
                if (swapped[i]) restore(files.get(i), bak[i]);
            }
            throw e;
        }
        for (int i = 0; i < n; i++) bak[i].delete();
    }

    /** Puts an original left as NAME.y1bak by an interrupted write back in place, and drops a stray NAME.y1new. */
    public static void recover(File f) throws IOException {
        sibling(f, ".y1new").delete();
        File bak = sibling(f, ".y1bak");
        if (bak.isFile()) restore(f, bak);
    }

    private static void restore(File f, File bak) throws IOException {
        if (!bak.isFile()) return;
        if (f.exists() && !f.delete()) throw new IOException("Could not remove the half-written " + f.getName());
        if (!bak.renameTo(f)) throw new IOException("Could not put " + f.getName() + " back; the original is " + bak.getName());
    }

    private static File sibling(File f, String suffix) { return new File(f.getParentFile(), f.getName() + suffix); }

    private static void write(File f, byte[] data) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(data);
            o.getFD().sync();
        } finally {
            o.close();
        }
    }
}
