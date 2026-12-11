import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.ExportReader;
import app.ydj1000.export.Keys;
import app.ydj1000.export.Library;
import app.ydj1000.export.Playlist;
import app.ydj1000.export.SortKey;
import app.ydj1000.export.Tag;
import app.ydj1000.export.Track;

import java.io.File;

/** Runs the export parsers against real files: java ParserCheck <device root> [ANLZ0000.DAT ...] */
public final class ParserCheck {
    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        Library lib = ExportReader.read(new File(args[0]));
        System.out.printf("read in %d ms%n", (System.nanoTime() - t0) / 1_000_000);
        System.out.printf("tracks %d, root playlists %d, tag categories %d%n", lib.tracks.size(), lib.playlists.size(), lib.tagCategories.size());
        if (lib.tracks.size() < 2) { System.out.println("ParserCheck: need at least two tracks"); System.exit(1); }
        System.out.println("sort keys: " + lib.sortKeys);
        int noKey = 0, noArtist = 0, tagged = 0, unknownKey = 0;
        for (Track t : lib.tracks) {
            if (t.key.isEmpty()) noKey++;
            else if (Keys.code(t.key) == 0) unknownKey++;
            if (t.artist.isEmpty()) noArtist++;
            if (!t.tags.isEmpty()) tagged++;
        }
        System.out.printf("no key %d, unparsed key %d, no artist %d, with My Tags %d%n", noKey, unknownKey, noArtist, tagged);
        for (Track t : lib.tracks.subList(0, Math.min(5, lib.tracks.size()))) {
            System.out.printf("  #%d %s | %s | %s | %.2f BPM | key %s (%s) | %ds | r%d c%d | %s | added %s | %s | anlz %s | art %s | tags %s | comment '%s'%n",
                    t.id, t.title, t.artist, t.album, t.bpm(), t.key, Keys.camelot(Keys.code(t.key)), t.durationSec, t.rating, t.color,
                    t.genre, t.dateAdded, t.format(), t.analyzePath, t.artworkPath, t.tags, t.comment);
        }
        for (Playlist p : lib.playlists.subList(0, Math.min(8, lib.playlists.size()))) print(p, "  ");
        for (Tag c : lib.tagCategories) System.out.println("category " + c.name + ": " + c.tags);
        for (SortKey k : lib.sortKeys) {
            java.util.List<Track> s = Library.sorted(lib.tracks, k);
            System.out.println("sorted by " + k.label + ": " + s.get(0).title + " / " + s.get(1).title);
        }
        System.out.println("resolve escape attempt: " + lib.resolve("/../../etc/passwd"));
        for (int i = 1; i < args.length; i++) {
            Analysis a = Analysis.read(new File(args[i]));
            System.out.printf("ANLZ %s: beats %d (first %s), cues %d, colour cols %d, mono cols %d, preview %d%n", args[i],
                    a.beatMs.length, a.beatMs.length > 0 ? a.beatMs[0] + "ms/" + a.beatInBar[0] : "-", a.cues.size(),
                    a.colour == null ? -1 : a.colour.length, a.mono == null ? -1 : a.mono.length, a.preview == null ? -1 : a.preview.length);
            for (Cue c : a.cues) System.out.printf("   cue %s %dms '%s' #%08x%n", c.letter(), c.timeMs, c.name, c.color);
            if (a.colour != null && a.colour.length > 1000) {
                int w = a.colour[1000] & 0xffff;
                System.out.printf("   PWV5[1000] r%d g%d b%d h%d%n", w >> 13 & 7, w >> 10 & 7, w >> 7 & 7, w >> 2 & 31);
            }
        }
    }

    private static void print(Playlist p, String indent) {
        System.out.println(indent + (p.folder ? "[folder] " : "") + p.name + " (" + (p.folder ? p.children.size() + " items" : p.tracks.size() + " tracks") + ")");
        if (p.folder) for (Playlist c : p.children.subList(0, Math.min(3, p.children.size()))) print(c, indent + "  ");
    }
}
