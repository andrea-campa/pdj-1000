import app.y1deck.export.Analysis;
import app.y1deck.export.Cue;
import app.y1deck.export.CueLists;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Rebuilds each track's cue lists from its own cues, in the player's order (by time), and checks the files come out byte-identical:
 *   java CueListsCheck <folder with ANLZ0000.DAT and .EXT> ...   (works on copies; files are rewritten)
 */
public final class CueListsCheck {
    public static void main(String[] args) throws Exception {
        int same = 0, cues = 0;
        for (String dir : args) {
            File dat = new File(dir, "ANLZ0000.DAT"), ext = new File(dir, "ANLZ0000.EXT");
            byte[] d0 = Files.readAllBytes(dat.toPath()), x0 = Files.readAllBytes(ext.toPath());
            List<CueLists.Entry> existing = CueLists.read(ext);
            List<Cue> player = new ArrayList<Cue>(Analysis.read(dat).cues);
            boolean changed = CueLists.write(dat, ext, CueLists.merge(existing, player, 0));
            boolean ok = !changed && Arrays.equals(d0, Files.readAllBytes(dat.toPath())) && Arrays.equals(x0, Files.readAllBytes(ext.toPath()));
            if (ok) same++;
            cues += existing.size();
            if (!ok) System.out.println("DIFFERS: " + dir + " (" + existing.size() + " cues)");
        }
        System.out.printf("%d of %d tracks rebuild byte-identical (%d cues)%n", same, args.length, cues);
    }
}
