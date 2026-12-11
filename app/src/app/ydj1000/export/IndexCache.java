package app.ydj1000.export;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The app's own index of an export: the Library as read from export.pdb and exportExt.pdb,
 * saved in a compact file so a cold start skips parsing the export again. It holds the
 * export's own values, never the on-player edits (those are applied after loading).
 * The stamp names the export it came from; any other stamp, version or damage means
 * it is ignored and the export is read again.
 */
public final class IndexCache {
    private IndexCache() {}

    private static final int MAGIC = 0x59314458, VERSION = 1; // "Y1DX"

    /** True when the file holds the index of the export with this stamp. Reads only the header. */
    public static boolean matches(File file, String stamp) {
        if (!file.isFile()) return false;
        DataInputStream in = null;
        try {
            in = new DataInputStream(new FileInputStream(file));
            return in.readInt() == MAGIC && in.readInt() == VERSION && in.readUTF().equals(stamp);
        } catch (IOException e) {
            return false;
        } finally {
            close(in);
        }
    }

    /** The saved library, or null when there is none for this stamp or it cannot be read. */
    public static Library read(File file, String stamp, File root) {
        if (!file.isFile()) return null;
        DataInputStream in = null;
        try {
            in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 64 * 1024));
            if (in.readInt() != MAGIC || in.readInt() != VERSION || !in.readUTF().equals(stamp)) return null;

            Map<Integer, Tag> tagsById = new HashMap<Integer, Tag>();
            List<Tag> categories = new ArrayList<Tag>();
            for (int c = in.readInt(); c > 0; c--) {
                Tag cat = new Tag(in.readInt(), in.readUTF(), in.readInt());
                categories.add(cat);
                for (int n = in.readInt(); n > 0; n--) {
                    Tag t = new Tag(in.readInt(), in.readUTF(), in.readInt());
                    t.category = cat;
                    cat.tags.add(t);
                    tagsById.put(t.id, t);
                }
            }

            int count = in.readInt();
            List<Track> tracks = new ArrayList<Track>(count);
            Map<Integer, Track> byId = new HashMap<Integer, Track>(count * 2);
            for (int i = 0; i < count; i++) {
                Track t = new Track(in.readInt(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(),
                        in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                        in.readInt(), in.readInt(), in.readInt(), in.readByte(), in.readByte(), in.readUTF());
                for (int n = in.readInt(); n > 0; n--) {
                    Tag tag = tagsById.get(in.readInt());
                    if (tag != null) t.tags.add(tag);
                }
                tracks.add(t);
                byId.put(t.id, t);
            }

            List<Playlist> playlists = new ArrayList<Playlist>();
            for (int n = in.readInt(); n > 0; n--) playlists.add(readPlaylist(in, byId));

            List<SortKey> keys = new ArrayList<SortKey>();
            for (int n = in.readInt(); n > 0; n--) {
                try { keys.add(SortKey.valueOf(in.readUTF())); } catch (IllegalArgumentException ignored) { /* a sort this version lacks */ }
            }
            if (keys.isEmpty()) keys.add(SortKey.DEFAULT);
            if (in.readInt() != MAGIC) return null; // cut short
            return new Library(root, tracks, playlists, categories, keys);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return null;
        } finally {
            close(in);
        }
    }

    /** Saves the library (as read from the export, before edits). Failure only means the next start reads the export. */
    public static void write(File file, String stamp, Library lib) {
        File tmp = new File(file.getPath() + ".tmp");
        DataOutputStream out = null;
        try {
            out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024));
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(stamp);
            out.writeInt(lib.tagCategories.size());
            for (Tag c : lib.tagCategories) {
                writeTag(out, c);
                out.writeInt(c.tags.size());
                for (Tag t : c.tags) writeTag(out, t);
            }
            out.writeInt(lib.tracks.size());
            for (Track t : lib.tracks) {
                out.writeInt(t.id);
                for (String s : new String[] { t.title, t.artist, t.album, t.genre, t.label, t.key, t.filePath, t.analyzePath, t.artworkPath, t.dateAdded }) str(out, s);
                for (int v : new int[] { t.tempo, t.durationSec, t.bitrate, t.sampleRate, t.sampleDepth, t.year, t.playCount }) out.writeInt(v);
                out.writeByte(t.rating);
                out.writeByte(t.color);
                str(out, t.comment);
                out.writeInt(t.tags.size());
                for (Tag tag : t.tags) out.writeInt(tag.id);
            }
            out.writeInt(lib.playlists.size());
            for (Playlist p : lib.playlists) writePlaylist(out, p);
            out.writeInt(lib.sortKeys.size());
            for (SortKey k : lib.sortKeys) out.writeUTF(k.name());
            out.writeInt(MAGIC);
            out.close();
            out = null;
            if (!tmp.renameTo(file)) tmp.delete();
        } catch (IOException | RuntimeException e) {
            close(out);
            tmp.delete();
        }
    }

    private static void writeTag(DataOutputStream out, Tag t) throws IOException {
        out.writeInt(t.id);
        str(out, t.name);
        out.writeInt(t.position);
    }

    private static void writePlaylist(DataOutputStream out, Playlist p) throws IOException {
        out.writeInt(p.id);
        out.writeInt(p.parentId);
        out.writeInt(p.sortOrder);
        out.writeBoolean(p.folder);
        str(out, p.name);
        out.writeInt(p.tracks.size());
        for (Track t : p.tracks) out.writeInt(t.id);
        out.writeInt(p.children.size());
        for (Playlist c : p.children) writePlaylist(out, c);
    }

    private static Playlist readPlaylist(DataInputStream in, Map<Integer, Track> tracks) throws IOException {
        Playlist p = new Playlist(in.readInt(), in.readInt(), in.readInt(), in.readBoolean(), in.readUTF());
        for (int n = in.readInt(); n > 0; n--) {
            Track t = tracks.get(in.readInt());
            if (t != null) p.tracks.add(t);
        }
        for (int n = in.readInt(); n > 0; n--) p.children.add(readPlaylist(in, tracks));
        return p;
    }

    /** writeUTF holds 64 KB at most. A string this long (never seen in an export) means no cache, not a cut one. */
    private static void str(DataOutputStream out, String s) throws IOException {
        if (s == null) s = "";
        if (s.length() > 16000) throw new IOException("string too long for the index cache");
        out.writeUTF(s);
    }

    private static void close(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (IOException ignored) { /* nothing to do */ }
    }
}
