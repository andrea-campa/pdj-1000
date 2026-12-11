package app.ydj1000.export;

import java.util.ArrayList;
import java.util.List;

/** A play history: a named list of tracks in the order they were played. */
public final class History {
    public final String name;
    public final List<Track> tracks = new ArrayList<Track>();

    public History(String name) { this.name = name; }
}
