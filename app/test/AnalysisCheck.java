import app.ydj1000.export.Analysis;
import app.ydj1000.export.Cue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/**
 * Checks Analysis.read on small synthetic ANLZ files: a DAT-only memory cue must survive an
 * EXT that has only hot cues, and a truncated PQTZ must not throw.
 *   java AnalysisCheck <work dir>
 */
public final class AnalysisCheck {
    private static final Charset ASCII = Charset.forName("US-ASCII"), UTF16 = Charset.forName("UTF-16BE");

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        File dat = new File(dir, "ANLZ0000.DAT"), ext = new File(dir, "ANLZ0000.EXT");

        Files.write(dat.toPath(), pmai(pcob(false, 0, 5000, 1)));
        Files.write(ext.toPath(), pmai(pco2(true, 1, 1000, -1)));
        Analysis a = Analysis.read(dat);
        check("DAT memory cue survives an EXT with only hot cues", a.cues.size() == 2);
        check("the hot cue is present", has(a.cues, 1, 1000));
        check("the memory cue is present", has(a.cues, 0, 5000));

        // Same cue in both files must not be doubled.
        Files.write(dat.toPath(), pmai(pcob(false, 0, 5000, 1)));
        Files.write(ext.toPath(), pmai(pco2(false, 0, 5000, -1)));
        Analysis b = Analysis.read(dat);
        check("a memory cue in both files is not duplicated", b.cues.size() == 1);

        // A PQTZ that ends before its offset is read must not throw.
        Files.write(dat.toPath(), pmai(pqtzOnly()));
        Files.deleteIfExists(ext.toPath());
        Analysis c = Analysis.read(dat);
        check("a truncated PQTZ gives an empty grid, not an exception", c.beatMs.length == 0);
        System.out.println("AnalysisCheck: all passed");
    }

    private static boolean has(List<Cue> cues, int slot, int time) {
        for (Cue c : cues) if (c.slot == slot && c.timeMs == time) return true;
        return false;
    }

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) System.exit(1);
    }

    private static byte[] pmai(byte[]... sections) {
        int size = 12;
        for (byte[] s : sections) size += s.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        b.put(ASCII.encode("PMAI")).putInt(12).putInt(size);
        b.position(12);
        for (byte[] s : sections) b.put(s);
        return b.array();
    }

    private static byte[] pqtzOnly() {
        return ByteBuffer.allocate(12).put(ASCII.encode("PQTZ")).putInt(0x0c).putInt(12).array();
    }

    private static byte[] pcob(boolean hot, int slot, int time, int type) {
        ByteBuffer b = ByteBuffer.allocate(0x18 + 0x38);
        b.put(ASCII.encode("PCOB")).putInt(0x18).putInt(b.capacity()).putInt(hot ? 1 : 0).putShort((short) 0).putShort((short) 1)
                .putInt(hot ? -1 : 0);
        b.put(ASCII.encode("PCPT")).putInt(0x1c).putInt(0x38).putInt(slot).putInt(type == 2 ? 4 : 0).putInt(0x10000)
                .putShort((short) 0xffff).putShort((short) 0xffff).put((byte) type).put((byte) 0).putShort((short) 1000)
                .putInt(time).putInt(-1).put(new byte[16]);
        return b.array();
    }

    private static byte[] pco2(boolean hot, int slot, int time, int loop) {
        byte[] name = "cue".getBytes(UTF16);
        int size = 0x58 + name.length;
        ByteBuffer b = ByteBuffer.allocate(0x14 + size);
        b.put(ASCII.encode("PCO2")).putInt(0x14).putInt(b.capacity()).putInt(hot ? 1 : 0).putShort((short) 1).putShort((short) 0);
        b.put(ASCII.encode("PCP2")).putInt(0x10).putInt(size).putInt(slot).put((byte) (loop >= 0 ? 2 : 1)).put((byte) 0)
                .putShort((short) 1000).putInt(time).putInt(loop).put((byte) 0).put((byte) 1).put(new byte[6])
                .putShort((short) 0).putShort((short) 0).putInt(name.length).put(name).put((byte) 0).put(new byte[3]);
        return b.array();
    }
}
