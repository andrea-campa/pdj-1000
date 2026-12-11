package app.ydj1000.export;

import java.util.ArrayList;
import java.util.List;

/** A My Tag, or a My Tag category (Genre, Components, Situation...) holding tags. */
public final class Tag {
    public final int id;
    public final String name;
    public final int position;
    /** For a category: its tags, in rekordbox's order. Empty for a tag. */
    public final List<Tag> tags = new ArrayList<Tag>();
    /** For a tag: the category it belongs to. Null for a category. */
    public Tag category;

    Tag(int id, String name, int position) {
        this.id = id;
        this.name = name;
        this.position = position;
    }

    @Override public String toString() { return name; }
}
