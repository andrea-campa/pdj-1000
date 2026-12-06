package app.y1deck.export;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import static app.y1deck.export.Bytes.fourcc;
import static app.y1deck.export.Bytes.len4be;
import static app.y1deck.export.Bytes.u1;
import static app.y1deck.export.Bytes.u2be;

/**
 * Rewrites the cue lists in a track's analysis files so that rekordbox's Update Collection
 * takes them: PCOB sections in ANLZ0000.DAT and PCO2 sections in ANLZ0000.EXT, laid out
 * byte for byte as rekordbox 7 writes them. Every other section is copied unchanged.
 *
 *   .DAT  PCOB(hot) PCOB(memory): PCPT entries of 0x38 bytes, hot cues A to C only. Memory entries form a list
 *         through order_first/order_last (0xffff at the ends); the memory header ends with
 *         count - 1, the hot header with -1. A memory loop has status 4, everything else 0.
 *   .EXT  PCOB(hot) with hot cues D to H in the same layout (memory PCOB empty), then
 *         PCO2(hot) PCO2(memory) with every cue: PCP2 entries of 88 bytes plus the UTF-16BE
 *         name (with its NUL), hot cue colour as RGB after the name. rekordbox finds hot cues
 *         through the PCOB lists: one only in PCO2 is not imported.
 *
 * Checked against real exports in the scratch reference cues.py (byte-identical rebuilds) and
 * with rekordbox: added, moved, renamed and deleted memory and hot cues and loops all import.
 */
public final class CueLists {
    private static final int FRAME = 12, NONE = -1;
    /** The older PCOB lists: hot cues A to C go in the .DAT one, D to H in the .EXT one (as a rekordbox export of a hot cue D shows). */
    static final int DAT_HOT_SLOTS = 3;
    private static final Charset UTF16BE = Charset.forName("UTF-16BE");

    /**
     * rekordbox's hot cue palette as it displays it, colour code 1 to 62 (Beat Link's
     * CueList.findRekordboxColor). rekordbox imports a hot cue's colour from this code alone:
     * code 0 comes in as the default green, whatever the RGB bytes after it say.
     */
    static final int[] HOT_COLORS = {
        0x305aff, 0x5073ff, 0x508cff, 0x50a0ff, 0x50b4ff, 0x50b0f2, 0x50aee8, 0x45acdb,
        0x00e0ff, 0x19daf0, 0x32d2e6, 0x21b4b9, 0x20aaa0, 0x1fa392, 0x19a08c, 0x14a584,
        0x14aa7d, 0x10b176, 0x30d26e, 0x37de5a, 0x3ceb50, 0x28e214, 0x7dc13d, 0x8cc832,
        0x9bd723, 0xa5e116, 0xa5dc0a, 0xaad208, 0xb4c805, 0xb4be04, 0xbab404, 0xc3af04,
        0xe1aa00, 0xffa000, 0xff9600, 0xff8c00, 0xff7500, 0xe0641b, 0xe0461e, 0xe0301e,
        0xe02823, 0xe62828, 0xff376f, 0xff2d6f, 0xff127b, 0xf51e8c, 0xeb2da0, 0xe637b4,
        0xde44cf, 0xde448d, 0xe630b4, 0xe619dc, 0xe600ff, 0xdc00ff, 0xcc00ff, 0xb432ff,
        0xb93cff, 0xc542ff, 0xaa5aff, 0xaa72ff, 0x8272ff, 0x6473ff,
    };

    /** The code of the palette colour nearest to an RGB colour. */
    static int colorCode(int rgb) {
        int best = 1;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < HOT_COLORS.length; i++) {
            int c = HOT_COLORS[i];
            long dr = (c >> 16 & 0xff) - (rgb >> 16 & 0xff), dg = (c >> 8 & 0xff) - (rgb >> 8 & 0xff), db = (c & 0xff) - (rgb & 0xff);
            long d = 2 * dr * dr + 4 * dg * dg + 3 * db * db;
            if (d < bestD) { bestD = d; best = i + 1; }
        }
        return best;
    }

    private CueLists() {}

    /** One cue as stored, with the fields rekordbox keeps that the player's {@link Cue} does not. */
    public static final class Entry {
        public int hot, type, timeMs, loopMs, colorId, beatsNum, beatsDen, colorCode;
        public String comment = "";
        public byte[] rgb = new byte[3];

        boolean sameSpot(Cue c) {
            return hot == c.slot && timeMs == c.timeMs && (c.loopMs < 0 ? type == 1 : type == 2 && loopMs == c.loopMs);
        }

        /** The hot cue colour the player shows for this entry (as {@link Analysis} reads it). */
        int shownColor() {
            return colorCode == 0 ? Cue.DEFAULT_HOT : 0xFF000000 | (rgb[0] & 0xff) << 16 | (rgb[1] & 0xff) << 8 | (rgb[2] & 0xff);
        }

        /** Gives a hot cue the player's colour: the RGB as it is, and the nearest palette code for rekordbox. */
        void setColor(int color) {
            colorCode = colorCode(color);
            rgb = new byte[] { (byte) (color >> 16), (byte) (color >> 8), (byte) color };
        }
    }

    /** The cues in an EXT file (names and colours included), hot and memory in file order. */
    public static List<Entry> read(File ext) throws IOException {
        List<Entry> out = new ArrayList<Entry>();
        ByteBuffer b = Bytes.map(ext);
        if (!fourcc(b, 0, "PMAI")) throw new IOException("Not an analysis file");
        int at = len4be(b, 4);
        while (at + FRAME <= b.capacity()) {
            int header = len4be(b, at + 4), len = len4be(b, at + 8);
            if (len < FRAME || at + len > b.capacity()) throw new IOException("Damaged analysis file");
            if (fourcc(b, at, "PCO2")) {
                int e = at + header;
                while (e + 0x30 <= at + len && fourcc(b, e, "PCP2")) {
                    int le = len4be(b, e + 8), lc = len4be(b, e + 0x28);
                    if (le < 0x58 || e + le > at + len || 0x2c + lc + 4 > le) throw new IOException("Damaged cue entry");
                    Entry x = new Entry();
                    x.hot = len4be(b, e + 0x0c);
                    x.type = u1(b, e + 0x10);
                    x.timeMs = len4be(b, e + 0x14);
                    x.loopMs = x.type == 2 ? len4be(b, e + 0x18) : NONE;
                    x.colorId = u1(b, e + 0x1c);
                    x.beatsNum = u2be(b, e + 0x24);
                    x.beatsDen = u2be(b, e + 0x26);
                    x.comment = Bytes.utf16(b, e + 0x2c, lc, true);
                    int tail = e + 0x2c + lc;
                    x.colorCode = u1(b, tail);
                    x.rgb = new byte[] { (byte) u1(b, tail + 1), (byte) u1(b, tail + 2), (byte) u1(b, tail + 3) };
                    out.add(x);
                    e += le;
                }
            }
            at += len;
        }
        return out;
    }

    /**
     * The entries to store for the player's cue list: an entry already in the file at the same
     * slot, time and loop keeps rekordbox's colour and beat count; new ones get the player's
     * colour (hot cues) and a beat count worked out from the tempo (loops).
     */
    public static List<Entry> merge(List<Entry> existing, List<Cue> cues, float bpm) {
        final List<Entry> out = new ArrayList<Entry>();
        final List<Integer> place = new ArrayList<Integer>(); // where each entry goes: its place in the file, new ones after
        boolean[] used = new boolean[existing.size()];
        for (Cue c : cues) {
            Entry x = null;
            int at = existing.size() + out.size();
            for (int i = 0; i < existing.size() && x == null; i++) {
                if (!used[i] && existing.get(i).sameSpot(c)) { used[i] = true; x = existing.get(i); at = i; }
            }
            if (x == null) {
                x = new Entry();
                x.hot = c.slot;
                x.type = c.loopMs >= 0 ? 2 : 1;
                x.timeMs = c.timeMs;
                x.loopMs = c.loopMs >= 0 ? c.loopMs : NONE;
                if (c.hot()) x.setColor(c.color);
                if (x.type == 2 && bpm > 0) {
                    double beats = (c.loopMs - c.timeMs) / (60000.0 / bpm);
                    if (Math.abs(beats - Math.round(beats)) < 0.05 && Math.round(beats) > 0) { x.beatsNum = (int) Math.round(beats); x.beatsDen = 1; }
                }
            } else if (c.hot() && x.shownColor() != c.color) {
                x.setColor(c.color); // recoloured on the player: kept in the export, though rekordbox takes no colour change alone
            }
            x.comment = c.name == null ? "" : c.name;
            out.add(x);
            place.add(at);
        }
        // rekordbox keeps cues in the order they were made: unchanged ones stay where they are, so an unchanged list rewrites nothing
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < out.size(); i++) order.add(i);
        Collections.sort(order, new Comparator<Integer>() { public int compare(Integer a, Integer b) { return place.get(a) - place.get(b); } });
        List<Entry> sorted = new ArrayList<Entry>();
        for (int i : order) sorted.add(out.get(i));
        return sorted;
    }

    /**
     * Writes the cue lists into both files (through a temporary file each, then a rename).
     * Returns false and leaves the files alone when nothing would change.
     */
    public static boolean write(File dat, File ext, List<Entry> entries) throws IOException {
        byte[][] built = build(dat, ext, entries);
        if (built == null) return false;
        replace(dat, built[0]);
        replace(ext, built[1]);
        return true;
    }

    /** Whether writing these entries would change either file. */
    public static boolean changes(File dat, File ext, List<Entry> entries) throws IOException {
        return build(dat, ext, entries) != null;
    }

    /** The new DAT and EXT contents, or null when they would be the same as now. */
    private static byte[][] build(File dat, File ext, List<Entry> entries) throws IOException {
        List<Entry> hot = new ArrayList<Entry>(), mem = new ArrayList<Entry>(), datHot = new ArrayList<Entry>(), extHot = new ArrayList<Entry>();
        List<Entry> none = new ArrayList<Entry>();
        for (Entry e : entries) (e.hot > 0 ? hot : mem).add(e);
        for (Entry e : hot) (e.hot <= DAT_HOT_SLOTS ? datHot : extHot).add(e);
        byte[] d0 = readAll(dat), x0 = readAll(ext);
        byte[] d = rebuild(d0, datHot, mem, null, null), x = rebuild(x0, extHot, none, hot, mem);
        return Arrays.equals(d, d0) && Arrays.equals(x, x0) ? null : new byte[][] { d, x };
    }

    /** Rewrites the PCOB sections with the first two lists and the PCO2 ones with the last two (null: copied as they are). */
    static byte[] rebuild(byte[] file, List<Entry> pcobHot, List<Entry> pcobMem, List<Entry> pco2Hot, List<Entry> pco2Mem) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(file);
        if (!fourcc(b, 0, "PMAI")) throw new IOException("Not an analysis file");
        ByteArrayOutputStream out = new ByteArrayOutputStream(file.length + 1024);
        int at = len4be(b, 4);
        out.write(file, 0, at);
        while (at + FRAME <= file.length) {
            int len = len4be(b, at + 8);
            if (len < FRAME || at + len > file.length) throw new IOException("Damaged analysis file");
            boolean hotSection = len4be(b, at + FRAME) == 1;
            if (fourcc(b, at, "PCOB")) out.write(pcob(hotSection, hotSection ? pcobHot : pcobMem));
            else if (pco2Hot != null && fourcc(b, at, "PCO2")) out.write(pco2(hotSection, hotSection ? pco2Hot : pco2Mem));
            else out.write(file, at, len);
            at += len;
        }
        byte[] result = out.toByteArray();
        ByteBuffer.wrap(result).putInt(8, result.length);
        return result;
    }

    private static byte[] pcob(boolean hot, List<Entry> list) {
        int n = list.size();
        ByteBuffer b = ByteBuffer.allocate(0x18 + n * 0x38);
        b.put(tag("PCOB")).putInt(0x18).putInt(b.capacity()).putInt(hot ? 1 : 0).putShort((short) 0).putShort((short) n)
                .putInt(hot ? -1 : n - 1);
        for (int i = 0; i < n; i++) {
            Entry e = list.get(i);
            int first = hot || i == 0 ? 0xffff : i - 1, last = hot || i == n - 1 ? 0xffff : i + 1;
            b.put(tag("PCPT")).putInt(0x1c).putInt(0x38).putInt(e.hot).putInt(!hot && e.type == 2 ? 4 : 0).putInt(0x10000)
                    .putShort((short) first).putShort((short) last).put((byte) e.type).put((byte) 0).putShort((short) 1000)
                    .putInt(e.timeMs).putInt(e.type == 2 ? e.loopMs : NONE).put(new byte[16]);
        }
        return b.array();
    }

    private static byte[] pco2(boolean hot, List<Entry> list) {
        ByteArrayOutputStream entries = new ByteArrayOutputStream();
        for (Entry e : list) {
            byte[] name = e.comment.isEmpty() ? new byte[0] : (e.comment + "\0").getBytes(UTF16BE);
            ByteBuffer b = ByteBuffer.allocate(0x58 + name.length);
            b.put(tag("PCP2")).putInt(0x10).putInt(b.capacity()).putInt(e.hot).put((byte) e.type).put((byte) 0).putShort((short) 1000)
                    .putInt(e.timeMs).putInt(e.type == 2 ? e.loopMs : NONE).put((byte) e.colorId).put((byte) 1).put(new byte[6])
                    .putShort((short) e.beatsNum).putShort((short) e.beatsDen).putInt(name.length).put(name)
                    .put((byte) e.colorCode).put(e.rgb, 0, 3);
            entries.write(b.array(), 0, b.capacity());
        }
        byte[] data = entries.toByteArray();
        ByteBuffer h = ByteBuffer.allocate(0x14 + data.length);
        h.put(tag("PCO2")).putInt(0x14).putInt(h.capacity()).putInt(hot ? 1 : 0).putShort((short) list.size()).putShort((short) 0).put(data);
        return h.array();
    }

    private static byte[] tag(String s) { return s.getBytes(Charset.forName("US-ASCII")); }

    static byte[] readAll(File f) throws IOException {
        ByteBuffer b = Bytes.map(f);
        byte[] out = new byte[b.capacity()];
        b.get(out);
        return out;
    }

    private static void replace(File f, byte[] data) throws IOException {
        File tmp = new File(f.getParentFile(), f.getName() + ".y1tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        try {
            o.write(data);
            o.getFD().sync();
        } finally {
            o.close();
        }
        if (!tmp.renameTo(f)) {
            // FAT cannot rename over an existing file on some kernels: remove, then rename
            if (!f.delete() || !tmp.renameTo(f)) throw new IOException("Could not replace " + f.getName());
        }
    }
}
