package app.y1deck.export;

import java.io.IOException;
import java.nio.ByteBuffer;

import static app.y1deck.export.Bytes.fourcc;
import static app.y1deck.export.Bytes.len4be;

/**
 * Grid adjust, as Pioneer's players store it: one signed 16-bit offset in milliseconds,
 * big-endian, at byte 0x12 of the PQTZ (beat grid) section of ANLZ0000.DAT. The beat times
 * themselves are left alone. The XDJ-RX3 saves its grid adjust there too. A fresh rekordbox
 * export has 0 there (header 00000000 0008 0000 count).
 * Mock: gridOffset in design/index.html.
 */
public final class BeatGrid {
    private BeatGrid() {}

    static final int OFFSET_AT = 0x12;

    /**
     * The largest offset the deck allows either way: one bar plus 100 ms at the track's tempo, as
     * GridAdjust (0x133744) clamps it: 4 × 60000 / BPM + 100, 3528 below 70 BPM, 700 above 400
     * BPM, 1944 without a tempo. Mock: gridLimit.
     */
    public static int limit(float bpm) {
        if (bpm <= 0) return 1944;
        if (bpm < 70) return 3528;
        if (bpm >= 400) return 700;
        return (int) (60000 / bpm) * 4 + 100;
    }

    /** The PQTZ section's start in an analysis file, or -1. */
    static int pqtz(ByteBuffer b) throws IOException {
        if (b.capacity() < 12 || !fourcc(b, 0, "PMAI")) throw new IOException("Not an analysis file");
        int at = len4be(b, 4);
        while (at + 0x18 <= b.capacity()) {
            int len = len4be(b, at + 8);
            if (len < 12 || at + len > b.capacity()) throw new IOException("Damaged analysis file");
            if (fourcc(b, at, "PQTZ")) return at;
            at += len;
        }
        return -1;
    }

    /** The grid offset stored in a .DAT file's bytes; 0 without a beat grid. */
    static int offset(ByteBuffer b) throws IOException {
        int at = pqtz(b);
        return at < 0 ? 0 : b.getShort(at + OFFSET_AT);
    }

    /** A copy of a .DAT file with the grid offset set; null when the file has no beat grid. */
    public static byte[] withOffset(byte[] dat, int ms) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(dat);
        int at = pqtz(b);
        if (at < 0) return null;
        byte[] out = dat.clone();
        ByteBuffer.wrap(out).putShort(at + OFFSET_AT, (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, ms)));
        return out;
    }
}
