package app.ydj1000.export;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static app.ydj1000.export.Bytes.fourcc;
import static app.ydj1000.export.Bytes.len4be;
import static app.ydj1000.export.Bytes.u1;
import static app.ydj1000.export.Bytes.u2be;

/**
 * A track's analysis files (ANLZ0000.DAT and .EXT, big-endian): beat grid (PQTZ),
 * cues (PCO2 in EXT, else PCOB in DAT) and waveforms (PWV5 colour detail and PWV3
 * mono detail, 150 columns a second; PWAV 400-column preview) and, from the .2EX
 * file that rekordbox 6 and later export, 3-band waveforms (PWV7 detail, PWV6 preview).
 */
public final class Analysis {
    public static final int COLUMNS_PER_SECOND = 150;
    private static final int FRAME = 12;

    /** Beat times in ms with the grid offset applied, and their position in the bar (1 = downbeat). */
    public final int[] beatMs;
    /**
     * Grid adjust in ms, laid over the beat times of the analysis: as read from the .DAT file
     * ({@link BeatGrid}), or as set on the player ({@link #withGrid}).
     */
    public final int gridOffset;
    private final int[] rawBeatMs;
    public final byte[] beatInBar;
    public final List<Cue> cues;
    /** PWV5 words: rrrgggbbbhhhhh00. Null when the EXT file has none. */
    public final short[] colour;
    /** PWV3 bytes: height in the low 5 bits, whiteness in the top 3. Null when absent. */
    public final byte[] mono;
    /** PWAV bytes, same encoding as PWV3. Null when absent. */
    public final byte[] preview;
    /** PWV7: three bytes a column (mid, high, low), 150 columns a second. Null when absent. */
    public final byte[] bands;
    /** PWV6: the 1200-column 3-band preview, same layout. Null when absent. */
    public final byte[] bandPreview;
    /** The loudest band value in each, so heights can be scaled to fill the view. */
    public final int bandsMax, bandPreviewMax;

    private Analysis(int[] rawBeatMs, int gridOffset, byte[] beatInBar, List<Cue> cues, short[] colour, byte[] mono, byte[] preview,
                     byte[] bands, byte[] bandPreview) {
        this.rawBeatMs = rawBeatMs;
        this.gridOffset = gridOffset;
        if (gridOffset == 0) this.beatMs = rawBeatMs;
        else {
            this.beatMs = new int[rawBeatMs.length];
            for (int i = 0; i < rawBeatMs.length; i++) this.beatMs[i] = rawBeatMs[i] + gridOffset;
        }
        this.beatInBar = beatInBar;
        this.cues = cues;
        this.colour = colour;
        this.mono = mono;
        this.preview = preview;
        this.bands = bands;
        this.bandPreview = bandPreview;
        this.bandsMax = max(bands);
        this.bandPreviewMax = max(bandPreview);
    }

    private static int max(byte[] v) {
        int m = 1;
        if (v != null) for (byte x : v) m = Math.max(m, x & 255);
        return m;
    }

    /** Number of 3-band detail columns; 0 when the export has no .2EX file. */
    public int bandColumns() { return bands == null ? 0 : bands.length / 3; }

    /** The same analysis with another grid offset; this one when it is the same. */
    public Analysis withGrid(int offset) {
        if (offset == gridOffset) return this;
        return new Analysis(rawBeatMs, offset, beatInBar, cues, colour, mono, preview, bands, bandPreview);
    }

    public static final Analysis EMPTY = new Analysis(new int[0], 0, new byte[0], new ArrayList<Cue>(), null, null, null, null, null);

    /** Number of detail columns available (colour preferred). */
    public int detailColumns() { return colour != null ? colour.length : mono != null ? mono.length : 0; }

    /** Reads DAT and its EXT sibling. Missing or damaged files give an EMPTY-like result, never an exception. */
    public static Analysis read(File dat) {
        Parsed d = parse(dat), e = parse(sibling(dat, "EXT")), x = parse(sibling(dat, "2EX"));
        // The EXT normally has every cue, but older or partial exports can leave memory cues
        // only in the DAT. Add what the EXT is missing instead of choosing one file.
        List<Cue> cues = new ArrayList<Cue>();
        if (e.modern) {
            cues.addAll(e.cues);
            addMissing(cues, d.cues);
            addMissing(cues, d.legacy);
        } else {
            cues.addAll(d.cues);
        }
        // only the PCOB lists (.DAT: A–C and memory, .EXT: D–H) say whether a loop is active
        for (Cue c : cues) if (c.loopMs >= 0) c.active = activeIn(d.legacy, c) || activeIn(e.legacy, c);
        Collections.sort(cues);
        int[] ms = e.beatMs != null ? e.beatMs : d.beatMs != null ? d.beatMs : new int[0];
        byte[] bar = e.beatMs != null ? e.beatInBar : d.beatMs != null ? d.beatInBar : new byte[0];
        int grid = d.beatMs != null ? d.gridOffset : 0; // the deck keeps grid adjust in the .DAT's grid only
        return new Analysis(ms, grid, bar, cues, e.colour, e.mono != null ? e.mono : d.mono, d.preview != null ? d.preview : e.preview,
                x.bands, x.bandPreview);
    }

    /** Adds cues from a second list that have no counterpart at the same slot and time. */
    private static void addMissing(List<Cue> into, List<Cue> from) {
        for (Cue c : from) {
            boolean there = false;
            for (Cue x : into) if (x.slot == c.slot && x.timeMs == c.timeMs) { there = true; break; }
            if (!there) into.add(c);
        }
    }

    private static boolean activeIn(List<Cue> legacy, Cue c) {
        for (Cue x : legacy) if (x.active && x.slot == c.slot && x.timeMs == c.timeMs && x.loopMs == c.loopMs) return true;
        return false;
    }

    static File sibling(File dat, String ext) {
        if (dat == null) return null;
        String name = dat.getName();
        int dot = name.lastIndexOf('.');
        return new File(dat.getParentFile(), (dot >= 0 ? name.substring(0, dot) : name) + "." + ext);
    }

    private static final class Parsed {
        int[] beatMs;
        int gridOffset;
        byte[] beatInBar;
        final List<Cue> cues = new ArrayList<Cue>();
        /** PCOB cues, used only when the file has no PCO2 list (an EXT has both, with hot cues D to H in each). */
        final List<Cue> legacy = new ArrayList<Cue>();
        boolean modern;
        short[] colour;
        byte[] mono, preview, bands, bandPreview;
    }

    private static Parsed parse(File file) {
        Parsed out = new Parsed();
        if (file == null || !file.isFile()) return out;
        ByteBuffer b;
        try {
            b = Bytes.map(file);
        } catch (IOException ex) {
            return out;
        }
        if (!fourcc(b, 0, "PMAI")) return out;
        int at = len4be(b, 4);
        while (at >= FRAME && at + FRAME <= b.capacity()) {
            int header = len4be(b, at + 4), len = len4be(b, at + 8);
            if (len < FRAME || header < FRAME || header > len || (long) at + len > b.capacity()) break;
            int payload = at + header, payloadLen = len - header;
            if (fourcc(b, at, "PQTZ")) beats(b, at, payload, payloadLen, out);
            else if (fourcc(b, at, "PCO2")) { out.modern = true; modernCues(b, payload, payloadLen, out.cues); }
            else if (fourcc(b, at, "PCOB")) legacyCues(b, at, payload, payloadLen, out.legacy);
            else if (fourcc(b, at, "PWV5")) out.colour = words(b, payload, payloadLen);
            else if (fourcc(b, at, "PWV3")) out.mono = bytes(b, payload, payloadLen);
            else if (fourcc(b, at, "PWAV")) out.preview = bytes(b, payload, payloadLen);
            else if (fourcc(b, at, "PWV7")) out.bands = bands(b, at, payload, payloadLen);
            else if (fourcc(b, at, "PWV6")) out.bandPreview = bands(b, at, payload, payloadLen);
            at += len;
        }
        if (!out.modern) out.cues.addAll(out.legacy);
        return out;
    }

    private static void beats(ByteBuffer b, int at, int payload, int payloadLen, Parsed out) {
        int n = Math.min(len4be(b, at + FRAME + 8), payloadLen / 8);
        out.gridOffset = (short) u2be(b, at + BeatGrid.OFFSET_AT); // bounds-checked: a truncated PQTZ reads 0, not an exception
        out.beatMs = new int[n];
        out.beatInBar = new byte[n];
        for (int i = 0; i < n; i++) {
            int e = payload + i * 8;
            out.beatInBar[i] = (byte) u2be(b, e);
            out.beatMs[i] = len4be(b, e + 4);
        }
    }

    /** PCP2 entries: hot cue u4 @12, kind u1 @16, time @20, loop @24; then comment and RGB after the fixed 40 bytes. */
    private static void modernCues(ByteBuffer b, int payload, int payloadLen, List<Cue> out) {
        int at = payload, end = payload + payloadLen;
        while (at + 40 <= end && fourcc(b, at, "PCP2")) {
            int len = len4be(b, at + 8);
            if (len < 40 || at + len > end) break;
            int slot = len4be(b, at + 12);
            String name = "";
            int color = slot > 0 ? Cue.DEFAULT_HOT : Cue.DEFAULT_MEMORY;
            if (len > 43) {
                int commentLen = len4be(b, at + 40);
                int cStart = at + 44, cEnd = cStart + commentLen;
                if (commentLen >= 0 && cEnd <= at + len) {
                    name = Bytes.utf16(b, cStart, commentLen, true);
                    if (cEnd + 4 <= at + len && u1(b, cEnd) != 0) {
                        color = 0xFF000000 | u1(b, cEnd + 1) << 16 | u1(b, cEnd + 2) << 8 | u1(b, cEnd + 3);
                    }
                }
            }
            out.add(new Cue(slot, len4be(b, at + 20), u1(b, at + 16) == 2 ? len4be(b, at + 24) : -1, name, color));
            at += len;
        }
    }

    /** PCPT entries (no names or colours): count u2 at header +6; status u4 @16, bit 0x1000 an active loop. */
    private static void legacyCues(ByteBuffer b, int section, int payload, int payloadLen, List<Cue> out) {
        int count = u2be(b, section + FRAME + 6), at = payload, end = payload + payloadLen;
        for (int i = 0; i < count && at + 56 <= end && fourcc(b, at, "PCPT"); i++) {
            int len = len4be(b, at + 8);
            if (len < 56 || at + len > end) break;
            int slot = len4be(b, at + 12);
            Cue c = new Cue(slot, len4be(b, at + 32), u1(b, at + 28) == 2 ? len4be(b, at + 36) : -1, "",
                    slot > 0 ? Cue.DEFAULT_HOT : Cue.DEFAULT_MEMORY);
            c.active = c.loopMs >= 0 && (len4be(b, at + 16) & CueLists.ACTIVE) != 0;
            out.add(c);
            at += len;
        }
    }

    /** 3-band sections: entry size u4 at header +0 (must be 3), entry count u4 at +4. */
    private static byte[] bands(ByteBuffer b, int section, int payload, int payloadLen) {
        if (len4be(b, section + FRAME) != 3) return null;
        int n = Math.min(len4be(b, section + FRAME + 4), payloadLen / 3);
        return n <= 0 ? null : bytes(b, payload, n * 3);
    }

    private static short[] words(ByteBuffer b, int at, int len) {
        short[] out = new short[Math.max(0, len / 2)];
        for (int i = 0; i < out.length; i++) out[i] = (short) u2be(b, at + i * 2);
        return out;
    }

    private static byte[] bytes(ByteBuffer b, int at, int len) {
        byte[] out = new byte[Math.max(0, len)];
        for (int i = 0; i < out.length; i++) out[i] = (byte) u1(b, at + i);
        return out;
    }
}
