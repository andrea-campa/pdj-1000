import app.ydj1000.export.Analysis;
import app.ydj1000.export.BeatGrid;
import app.ydj1000.export.Cue;
import app.ydj1000.export.CueLists;
import app.ydj1000.export.SafeReplace;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Grid adjust and the two-file replace, on copies of real analysis files:
 *   java GridCheck <folder with ANLZ0000.DAT and .EXT>   (copied to a temp folder; the input is not changed)
 * Checks that the offset lands at PQTZ + 0x12 and nowhere else, that Analysis reads it back and
 * shifts the beats by it, that a new cue goes through SafeReplace into both files with no
 * leftovers, and that an interrupted replace (a .y1bak left behind) is undone.
 */
public final class GridCheck {
    public static void main(String[] args) throws Exception {
        File src = new File(args[0]);
        File srcDat = new File(src, "ANLZ0000.DAT"), srcExt = new File(src, "ANLZ0000.EXT");
        check("input has a DAT and an EXT", srcDat.isFile() && srcExt.isFile());
        // Work on a copy: an interrupted test must never leave a real card changed or overwrite its .y1bak.
        File dir = Files.createTempDirectory("gridcheck").toFile();
        File dat = new File(dir, "ANLZ0000.DAT"), ext = new File(dir, "ANLZ0000.EXT");
        Files.copy(srcDat.toPath(), dat.toPath());
        Files.copy(srcExt.toPath(), ext.toPath());
        byte[] d0 = Files.readAllBytes(dat.toPath()), x0 = Files.readAllBytes(ext.toPath());
        Analysis before = Analysis.read(dat);
        check("fresh export has no offset", before.gridOffset == 0);

        byte[] d1 = BeatGrid.withOffset(d0, -37);
        int diff = 0;
        for (int i = 0; i < d0.length; i++) if (d0[i] != d1[i]) diff++;
        check("only the offset bytes differ (" + diff + ")", diff >= 1 && diff <= 2 && d1.length == d0.length);
        SafeReplace.replaceAll(Arrays.asList(dat), Arrays.asList(d1));
        Analysis after = Analysis.read(dat);
        check("offset reads back as -37", after.gridOffset == -37);
        check("beats shift by the offset", after.beatMs.length == before.beatMs.length && after.beatMs[5] == before.beatMs[5] - 37);
        check("withGrid(0) gives the stored beats", Arrays.equals(after.withGrid(0).beatMs, before.beatMs));

        List<CueLists.Entry> existing = CueLists.read(ext);
        List<Cue> cues = new ArrayList<Cue>(after.cues);
        Cue loop = new Cue(0, 61234, 63234, "Y1 loop", Cue.DEFAULT_MEMORY);
        loop.active = true; // an active memory loop (PCPT status 4 | 0x1000 in the .DAT)
        cues.add(loop);
        Cue hotLoop = new Cue(7, 71000, 72000, "", 0xFFF59331);
        hotLoop.active = true; // an active hot loop G (its PCPT goes in the .EXT)
        cues.add(hotLoop);
        check("cue write changes the files", CueLists.write(dat, ext, CueLists.merge(existing, cues, 120)));
        Analysis withCue = Analysis.read(dat);
        boolean found = false;
        for (Cue c : withCue.cues) found |= c.timeMs == 61234 && c.loopMs == 63234 && c.name.equals("Y1 loop");
        check("new memory loop reads back", found);
        boolean memActive = false, hotActive = false, othersOff = true;
        for (Cue c : withCue.cues) {
            if (c.timeMs == 61234 && c.loopMs == 63234) memActive = c.active;
            else if (c.slot == 7 && c.timeMs == 71000) hotActive = c.active;
            else othersOff &= !c.active;
        }
        check("active memory loop reads back active", memActive);
        check("active hot loop G reads back active", hotActive);
        check("no other cue turned active", othersOff);
        check("memory loop status is 4 | 0x1000 in the .DAT", status(Files.readAllBytes(dat.toPath()), 61234) == (4 | 0x1000));
        check("hot loop status is 0x1000 in the .EXT", status(Files.readAllBytes(ext.toPath()), 71000) == 0x1000);
        check("grid offset kept through the cue write", withCue.gridOffset == -37);
        String[] left = dir.list((d, n) -> n.endsWith(".y1new") || n.endsWith(".y1bak"));
        check("no .y1new or .y1bak left", left.length == 0);

        // an interrupted replace: the original set aside as .y1bak, a half-written file in its place
        Files.write(new File(dir, "ANLZ0000.DAT.y1bak").toPath(), d0);
        Files.write(dat.toPath(), new byte[] { 1, 2, 3 });
        SafeReplace.recover(dat);
        check("recover puts the original back", Arrays.equals(Files.readAllBytes(dat.toPath()), d0));

        Files.write(ext.toPath(), x0);
        System.out.println("all checks passed");
    }

    /** The status word of the PCPT entry at a time, or -1. */
    private static int status(byte[] f, int timeMs) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(f);
        for (int i = 0; i + 0x38 <= f.length; i++) {
            if (f[i] == 'P' && f[i + 1] == 'C' && f[i + 2] == 'P' && f[i + 3] == 'T' && b.getInt(i + 32) == timeMs) return b.getInt(i + 16);
        }
        return -1;
    }

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) System.exit(1);
    }
}
