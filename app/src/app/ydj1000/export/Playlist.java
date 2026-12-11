package app.ydj1000.export;

import java.util.ArrayList;
import java.util.List;

/** A playlist or folder of the export's playlist tree. */
public final class Playlist {
    public final int id, parentId, sortOrder;
    public final boolean folder;
    public final String name;
    public final List<Playlist> children = new ArrayList<Playlist>();
    public final List<Track> tracks = new ArrayList<Track>();

    Playlist(int id, int parentId, int sortOrder, boolean folder, String name) {
        this.id = id;
        this.parentId = parentId;
        this.sortOrder = sortOrder;
        this.folder = folder;
        this.name = name;
    }

    /** A playlist made on the player, shown until the export has it. */
    public static Playlist made(int id, String name) { return new Playlist(id, 0, 0, false, name); }

    @Override public String toString() { return name; }
}
