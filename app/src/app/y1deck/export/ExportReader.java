package app.y1deck.export;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a {@link Library} from the unencrypted files rekordbox writes to a device:
 * PIONEER/rekordbox/export.pdb and, when present, exportExt.pdb (My Tags).
 * The encrypted exportLibrary.db is not needed and not read.
 */
public final class ExportReader {
    private ExportReader() {}

    // export.pdb table types
    private static final int TRACKS = 0, GENRES = 1, ARTISTS = 2, ALBUMS = 3, LABELS = 4, KEYS = 5,
            PLAYLIST_TREE = 7, PLAYLIST_ENTRIES = 8, ARTWORK = 13, SORTS = 18;
    // exportExt.pdb table types
    private static final int EXT_TAGS = 3, EXT_TAG_TRACKS = 4;
    // track row string slots (offsets at 0x5e + 2 * slot)
    private static final int S_ANALYZE = 14, S_DATE_ADDED = 15, S_DATE_CREATED = 10, S_COMMENT = 16, S_TITLE = 17, S_PATH = 20;

    public static File databaseIn(File root) { return new File(root, "PIONEER/rekordbox/export.pdb"); }

    public static Library read(File root) throws IOException {
        final Pdb pdb = Pdb.open(databaseIn(root));
        if (!pdb.has(TRACKS)) throw new IOException("export.pdb has no track table");

        final Map<Integer, String> genres = simple(pdb, GENRES, 4);
        final Map<Integer, String> labels = simple(pdb, LABELS, 4);
        final Map<Integer, String> keys = simple(pdb, KEYS, 8);
        final Map<Integer, String> artwork = simple(pdb, ARTWORK, 4);
        final Map<Integer, String> artists = new HashMap<Integer, String>();
        pdb.rows(ARTISTS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                int ofs = pdb.u2At(r) == 0x64 ? pdb.u2At(r + 0x0a) : pdb.u1At(r + 0x09);
                artists.put(pdb.u4At(r + 4), ofs == 0 ? "" : pdb.string(r + ofs));
            }
        });
        final Map<Integer, String> albums = new HashMap<Integer, String>();
        pdb.rows(ALBUMS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                int ofs = pdb.u2At(r) == 0x84 ? pdb.u2At(r + 0x16) : pdb.u1At(r + 0x15);
                albums.put(pdb.u4At(r + 0x0c), ofs == 0 ? "" : pdb.string(r + ofs));
            }
        });

        final List<Track> tracks = new ArrayList<Track>();
        final Map<Integer, Track> byId = new HashMap<Integer, Track>();
        pdb.rows(TRACKS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                int id = pdb.u4At(r + 0x48);
                String path = pdb.stringRef(r, 0x5e + 2 * S_PATH);
                if (id == 0 || path.isEmpty() || byId.containsKey(id)) return;
                String added = pdb.stringRef(r, 0x5e + 2 * S_DATE_ADDED);
                if (added.isEmpty()) added = pdb.stringRef(r, 0x5e + 2 * S_DATE_CREATED);
                String title = pdb.stringRef(r, 0x5e + 2 * S_TITLE);
                Track t = new Track(id,
                        title.isEmpty() ? path.substring(path.lastIndexOf('/') + 1) : title,
                        get(artists, pdb.u4At(r + 0x44)), get(albums, pdb.u4At(r + 0x40)),
                        get(genres, pdb.u4At(r + 0x3c)), get(labels, pdb.u4At(r + 0x28)), get(keys, pdb.u4At(r + 0x20)),
                        path, pdb.stringRef(r, 0x5e + 2 * S_ANALYZE), get(artwork, pdb.u4At(r + 0x1c)), added,
                        pdb.u4At(r + 0x38), pdb.u2At(r + 0x54), pdb.u4At(r + 0x30), pdb.u4At(r + 0x08),
                        pdb.u2At(r + 0x52), pdb.u2At(r + 0x50), pdb.u2At(r + 0x4e),
                        Math.min(5, pdb.u1At(r + 0x59)), Math.min(8, pdb.u1At(r + 0x58)),
                        pdb.stringRef(r, 0x5e + 2 * S_COMMENT));
                tracks.add(t);
                byId.put(id, t);
            }
        });

        List<Playlist> playlists = playlists(pdb, byId);
        List<Tag> tags = tags(new File(root, "PIONEER/rekordbox/exportExt.pdb"), byId);
        return new Library(root, tracks, playlists, tags, sortKeys(pdb));
    }

    private static String get(Map<Integer, String> names, int id) {
        String s = names.get(id);
        return s == null ? "" : s;
    }

    /** Tables whose rows are a u4 id followed by an inline string. */
    private static Map<Integer, String> simple(final Pdb pdb, int type, final int nameAt) {
        final Map<Integer, String> out = new HashMap<Integer, String>();
        pdb.rows(type, new Pdb.RowVisitor() {
            @Override public void row(int r) { out.put(pdb.u4At(r), pdb.string(r + nameAt)); }
        });
        return out;
    }

    private static List<Playlist> playlists(final Pdb pdb, Map<Integer, Track> tracks) {
        final Map<Integer, Playlist> byId = new HashMap<Integer, Playlist>();
        pdb.rows(PLAYLIST_TREE, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                Playlist p = new Playlist(pdb.u4At(r + 12), pdb.u4At(r), pdb.u4At(r + 8), pdb.u4At(r + 16) != 0, pdb.string(r + 20));
                byId.put(p.id, p);
            }
        });
        final List<int[]> entries = new ArrayList<int[]>();
        pdb.rows(PLAYLIST_ENTRIES, new Pdb.RowVisitor() {
            @Override public void row(int r) { entries.add(new int[] { pdb.u4At(r + 8), pdb.u4At(r), pdb.u4At(r + 4) }); }
        });
        Collections.sort(entries, new Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) { return a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0; }
        });
        for (int[] e : entries) {
            Playlist p = byId.get(e[0]);
            Track t = tracks.get(e[2]);
            if (p != null && t != null) p.tracks.add(t);
        }
        List<Playlist> roots = new ArrayList<Playlist>();
        for (Playlist p : byId.values()) {
            Playlist parent = p.parentId == p.id ? null : byId.get(p.parentId);
            (parent == null ? roots : parent.children).add(p);
        }
        Comparator<Playlist> order = new Comparator<Playlist>() {
            @Override public int compare(Playlist a, Playlist b) { return a.sortOrder < b.sortOrder ? -1 : a.sortOrder > b.sortOrder ? 1 : 0; }
        };
        Collections.sort(roots, order);
        for (Playlist p : byId.values()) Collections.sort(p.children, order);
        return roots;
    }

    /**
     * exportExt.pdb. Tag rows (type 3, subtype 0x0680): category id at 0x0c, position
     * at 0x10, id at 0x14, category flag in byte 0x1b, name at the offset in byte 0x1d.
     * Tag-track rows (type 4): u4 0, track id, tag id, u4 3.
     */
    private static List<Tag> tags(File file, final Map<Integer, Track> tracks) {
        final List<Tag> categories = new ArrayList<Tag>();
        if (!file.isFile()) return categories;
        final Pdb ext;
        try {
            ext = Pdb.open(file);
        } catch (IOException e) {
            return categories; // My Tags are optional; a broken ext file must not block the library
        }
        final Map<Integer, Tag> byId = new HashMap<Integer, Tag>();
        final List<int[]> parents = new ArrayList<int[]>();
        ext.rows(EXT_TAGS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                int nameOfs = ext.u1At(r + 0x1d);
                Tag t = new Tag(ext.u4At(r + 0x14), nameOfs == 0 ? "" : ext.string(r + nameOfs), ext.u4At(r + 0x10));
                if (t.name.isEmpty() || t.name.matches("-+.*")) return; // separator rows
                byId.put(t.id, t);
                boolean category = ext.u1At(r + 0x1b) != 0;
                if (category) categories.add(t);
                else parents.add(new int[] { t.id, ext.u4At(r + 0x0c) });
            }
        });
        for (int[] p : parents) {
            Tag t = byId.get(p[0]), c = byId.get(p[1]);
            if (c == null || !categories.contains(c)) continue;
            t.category = c;
            c.tags.add(t);
        }
        Comparator<Tag> order = new Comparator<Tag>() {
            @Override public int compare(Tag a, Tag b) { return a.position < b.position ? -1 : a.position > b.position ? 1 : 0; }
        };
        Collections.sort(categories, order);
        for (Tag c : categories) Collections.sort(c.tags, order);
        ext.rows(EXT_TAG_TRACKS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                Track t = tracks.get(ext.u4At(r + 4));
                Tag tag = byId.get(ext.u4At(r + 8));
                if (t != null && tag != null && tag.category != null && !t.tags.contains(tag)) t.tags.add(tag);
            }
        });
        return categories;
    }

    /** Sort table rows: menu item u2, id u2, flags u1 (bit 0 = switched off), position u1. */
    private static List<SortKey> sortKeys(final Pdb pdb) {
        final List<int[]> on = new ArrayList<int[]>();
        pdb.rows(SORTS, new Pdb.RowVisitor() {
            @Override public void row(int r) {
                if ((pdb.u1At(r + 4) & 1) == 0) on.add(new int[] { pdb.u1At(r + 5), pdb.u2At(r) });
            }
        });
        Collections.sort(on, new Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) { return a[0] - b[0]; }
        });
        List<SortKey> keys = new ArrayList<SortKey>();
        keys.add(SortKey.DEFAULT);
        for (int[] o : on) {
            SortKey k = SortKey.forMenuItem(o[1]);
            if (k != null && !keys.contains(k)) keys.add(k);
        }
        if (keys.size() == 1) {
            for (SortKey k : new SortKey[] { SortKey.TITLE, SortKey.ARTIST, SortKey.BPM, SortKey.KEY, SortKey.RATING, SortKey.DATE_ADDED }) keys.add(k);
        }
        return keys;
    }
}
