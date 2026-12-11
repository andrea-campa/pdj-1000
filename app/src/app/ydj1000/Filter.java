package app.ydj1000;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.ydj1000.export.Keys;
import app.ydj1000.export.Tag;
import app.ydj1000.export.Track;

/** The one filter shared by the My Tags and Filter screens. BPM and key follow the loaded track. */
public final class Filter {
    private static final float[] BPM_RANGE = { 0, 0.02f, 0.04f, 0.08f };
    public int bpm, key, rating, color, match;
    public final Set<Integer> tags = new HashSet<Integer>();

    public String[] bpmLabels(Track ref) {
        String r = ref == null ? "the loaded track" : String.valueOf(Math.round(ref.bpm()));
        return new String[] { "Any", "±2% of " + r, "±4% of " + r, "±8% of " + r };
    }

    public String[] keyLabels(Track ref, String refKey) {
        String k = ref == null || refKey.isEmpty() ? "the loaded track" : refKey;
        return new String[] { "Any", "Mixes with " + k, "Same as " + k };
    }

    public static final String[] RATINGS = { "Any", "★★ and up", "★★★ and up", "★★★★ and up", "★★★★★ only" };
    public static final String[] MATCH = { "All ticked tags", "Any ticked tag" };

    public int active() { return (bpm > 0 ? 1 : 0) + (key > 0 ? 1 : 0) + (rating > 0 ? 1 : 0) + (color > 0 ? 1 : 0) + (tags.isEmpty() ? 0 : 1); }

    public void clear() {
        bpm = key = rating = color = match = 0;
        tags.clear();
    }

    public List<Track> apply(List<Track> tracks, Track ref) {
        List<Track> out = new ArrayList<Track>();
        int refKey = ref == null ? 0 : Keys.code(ref.key);
        for (Track t : tracks) if (matches(t, ref, refKey)) out.add(t);
        return out;
    }

    private boolean matches(Track t, Track ref, int refKey) {
        if (bpm > 0 && ref != null && ref.tempo > 0 && Math.abs(t.tempo - ref.tempo) > ref.tempo * BPM_RANGE[bpm]) return false;
        int k = Keys.code(t.key);
        if (key == 1 && refKey != 0 && !Keys.compatible(k, refKey)) return false;
        if (key == 2 && refKey != 0 && k != refKey) return false;
        if (rating > 0 && t.rating < rating + 1) return false;
        if (color > 0 && t.color != color) return false;
        if (!tags.isEmpty()) {
            int hits = 0;
            for (Tag tag : t.tags) if (tags.contains(tag.id)) hits++;
            if (match == 0 ? hits < tags.size() : hits == 0) return false;
        }
        return true;
    }
}
