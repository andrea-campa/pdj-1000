import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;
import app.ydj1000.export.SqlCipher;
import app.ydj1000.export.WriteBack;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * The card test for what rekordbox's import of is still unknown: grid adjust and active loops.
 * Runs the app's own write-back on a real export (the card), as the player's "Save edits to the
 * export" does, for one track:
 *   java CardTest <export root> <work dir> <track path in the export> <its ANLZ0000.DAT> <grid ms>
 * Edits made:
 *   - the grid moved by <grid ms> (PQTZ+0x12 in the .DAT)
 *   - an ACTIVE memory loop, beats 16 to 20
 *   - an ACTIVE hot loop E, beats 32 to 36
 *   - an inactive hot loop F, beats 48 to 52 (to compare against)
 * Then: Update Collection in rekordbox, and compare what it shows. Compiled with WriteBackCheck (its Cli).
 */
public final class CardTest {
    public static void main(String[] a) throws Exception {
        WriteBack.TrackEdit e = new WriteBack.TrackEdit(a[2]);
        e.analysis = new File(a[3]);
        Analysis an = Analysis.read(e.analysis);
        if (an.beatMs.length < 60) throw new IllegalStateException("track needs a beat grid of 60 beats or more");
        e.grid = Integer.valueOf(a[4]);
        // loop times from the grid as it will be once moved, so the loops sit on the moved beats
        Analysis moved = an.withGrid(e.grid);
        e.cues = new ArrayList<Cue>(an.cues);
        Cue mem = new Cue(0, moved.beatMs[16], moved.beatMs[20], "Y1 active memory loop", Cue.DEFAULT_MEMORY);
        mem.active = true;
        Cue hotE = new Cue(5, moved.beatMs[32], moved.beatMs[36], "Y1 active hot loop", 0xFFF35FB0);
        hotE.active = true;
        Cue hotF = new Cue(6, moved.beatMs[48], moved.beatMs[52], "Y1 plain hot loop", 0xFFF59331);
        for (int i = e.cues.size() - 1; i >= 0; i--) if (e.cues.get(i).slot == 5 || e.cues.get(i).slot == 6) e.cues.remove(i);
        e.cues.add(mem);
        e.cues.add(hotE);
        e.cues.add(hotF);
        java.util.Collections.sort(e.cues);
        float bpm = 60000f / ((moved.beatMs[moved.beatMs.length - 1] - moved.beatMs[0]) / (float) (moved.beatMs.length - 1));
        e.bpm = bpm;
        System.out.printf("grid %+d ms (was %d); memory loop %d-%d, hot E %d-%d, hot F %d-%d ms; %.2f BPM%n", e.grid, an.gridOffset,
                mem.timeMs, mem.loopMs, hotE.timeMs, hotE.loopMs, hotF.timeMs, hotF.loopMs, bpm);
        final SqlCipher.Keys[] cache = new SqlCipher.Keys[1];
        WriteBack.KeyCache kc = new WriteBack.KeyCache() {
            public SqlCipher.Keys get(byte[] salt) { return cache[0] != null && Arrays.equals(cache[0].salt, salt) ? cache[0] : null; }
            public void put(SqlCipher.Keys k) { cache[0] = k; }
        };
        WriteBack.Result r = WriteBack.run(new File(a[0]), Arrays.asList(e), new File(a[1]), WriteBackCheck.Cli::new, kc, s -> System.out.println("  " + s));
        System.out.printf("tracks %d, cues %d, grids %d, not in export %d, cues skipped %d%n", r.tracks, r.cuesChanged, r.gridsChanged, r.notInExport, r.cuesSkipped);
    }
}
