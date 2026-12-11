package app.ydj1000.export;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Everything the app shows, read once from a rekordbox export. */
public final class Library {
    /** The folder holding PIONEER/ (the root of the player's storage). */
    public final File root;
    public final List<Track> tracks;
    public final List<Playlist> playlists;
    /** My Tag categories, each holding its tags. Empty without exportExt.pdb. */
    public final List<Tag> tagCategories;
    /** The sort orders switched on in the export, in rekordbox's order; DEFAULT first. */
    public final List<SortKey> sortKeys;
    private final Map<Integer, Track> byId = new HashMap<Integer, Track>();
    private final Map<String, Track> byPath = new HashMap<String, Track>();

    private final List<Playlist> topLevel;

    Library(File root, List<Track> tracks, List<Playlist> playlists, List<Tag> tagCategories, List<SortKey> sortKeys) {
        this.root = root;
        this.tracks = Collections.unmodifiableList(tracks);
        this.topLevel = new ArrayList<Playlist>(playlists);
        this.playlists = Collections.unmodifiableList(topLevel);
        this.tagCategories = Collections.unmodifiableList(tagCategories);
        this.sortKeys = Collections.unmodifiableList(sortKeys);
        for (Track t : tracks) {
            byId.put(t.id, t);
            byPath.put(t.filePath, t);
        }
    }

    public Track track(int id) { return byId.get(id); }

    /** A playlist made on the player goes first in the top level, as rekordbox puts a new one. */
    public void addPlaylist(Playlist p) { topLevel.add(0, p); }

    /** The playlist with this id anywhere in the tree, or null. */
    public Playlist playlist(int id) { return find(playlists, id); }

    private static Playlist find(List<Playlist> list, int id) {
        for (Playlist p : list) {
            if (p.id == id) return p;
            Playlist in = find(p.children, id);
            if (in != null) return in;
        }
        return null;
    }
    public Track trackAt(String filePath) { return byPath.get(filePath); }

    public List<Tag> allTags() {
        List<Tag> out = new ArrayList<Tag>();
        for (Tag c : tagCategories) out.addAll(c.tags);
        return out;
    }

    public Tag tag(int id) {
        for (Tag c : tagCategories) for (Tag t : c.tags) if (t.id == id) return t;
        return null;
    }

    /** All tracks in title order: the DEFAULT order of the full collection. */
    public List<Track> tracksByTitle() {
        List<Track> list = new ArrayList<Track>(tracks);
        Collections.sort(list, SortKey.TITLE.comparator());
        return list;
    }

    /** A sorted copy of {@code list}; DEFAULT returns the list's own order. */
    public static List<Track> sorted(List<Track> list, SortKey key) {
        List<Track> out = new ArrayList<Track>(list);
        Comparator<Track> c = key.comparator();
        if (c != null) Collections.sort(out, c);
        return out;
    }

    /**
     * Resolves a path from the export (always starting with '/') against the root,
     * refusing anything that would escape it, such as "/../../data".
     */
    public File resolve(String exportPath) {
        if (exportPath == null || exportPath.isEmpty()) return null;
        try {
            File f = new File(root, exportPath).getCanonicalFile();
            String base = root.getCanonicalPath() + File.separator;
            return f.getPath().startsWith(base) ? f : null;
        } catch (IOException e) {
            return null;
        }
    }
}
