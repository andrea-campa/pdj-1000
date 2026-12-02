package app.y1deck.export;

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

    Library(File root, List<Track> tracks, List<Playlist> playlists, List<Tag> tagCategories, List<SortKey> sortKeys) {
        this.root = root;
        this.tracks = Collections.unmodifiableList(tracks);
        this.playlists = Collections.unmodifiableList(playlists);
        this.tagCategories = Collections.unmodifiableList(tagCategories);
        this.sortKeys = Collections.unmodifiableList(sortKeys);
        for (Track t : tracks) {
            byId.put(t.id, t);
            byPath.put(t.filePath, t);
        }
    }

    public Track track(int id) { return byId.get(id); }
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
