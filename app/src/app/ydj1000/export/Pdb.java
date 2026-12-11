package app.ydj1000.export;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import static app.ydj1000.export.Bytes.u1;
import static app.ydj1000.export.Bytes.u2le;
import static app.ydj1000.export.Bytes.u4le;


/**
 * Reader for rekordbox's DeviceSQL files ({@code export.pdb}, {@code exportExt.pdb}).
 *
 * Fixed-size pages; page 0 lists the tables, each a linked list of pages. Rows sit
 * in a heap and are found through an index built backwards from the end of the
 * page, with a presence bitmap: deleted rows leave stale offsets behind.
 * Layout follows the community Kaitai spec as corrected against real rekordbox 7
 * exports (row count packed into the low 13 bits at 0x18).
 */
final class Pdb {
    interface RowVisitor { void row(int offset); }

    private static final int PAGE_HEADER = 0x28;
    private final ByteBuffer b;
    private final int pageSize;
    private final Map<Integer, long[]> tables = new HashMap<Integer, long[]>();

    static Pdb open(File file) throws IOException {
        return new Pdb(Bytes.map(file));
    }

    Pdb(ByteBuffer bytes) throws IOException {
        b = bytes;
        if (b.capacity() < 28) throw new IOException("Not a rekordbox database");
        long size = u4le(b, 4);
        if (size < 512 || size > 65536 || (size & (size - 1)) != 0) throw new IOException("Not a rekordbox database");
        pageSize = (int) size;
        int count = (int) Math.min(64, u4le(b, 8));
        for (int i = 0; i < count; i++) {
            int at = 28 + i * 16;
            if (at + 16 > b.capacity()) break;
            tables.put((int) u4le(b, at), new long[] { u4le(b, at + 8), u4le(b, at + 12) });
        }
    }

    boolean has(int type) { return tables.containsKey(type); }

    /** Visits every present row of a table. Corrupt chains end the walk instead of looping. */
    void rows(int type, RowVisitor visitor) {
        long[] t = tables.get(type);
        if (t == null) return;
        long page = t[0];
        for (int guard = 0; guard < 1_000_000; guard++) {
            long start = page * pageSize;
            if (start + PAGE_HEADER > b.capacity()) return;
            int p = (int) start;
            boolean data = (u1(b, p + 0x1b) & 0x40) == 0;
            int n = (u1(b, p + 0x18) | u1(b, p + 0x19) << 8 | u1(b, p + 0x1a) << 16) & 0x1fff;
            if (data && n > 0) {
                int groups = (n - 1) / 16 + 1;
                for (int g = 0; g < groups; g++) {
                    int base = p + pageSize - g * 0x24;
                    int present = u2le(b, base - 4);
                    int inGroup = g < groups - 1 ? 16 : (n - 1) % 16 + 1;
                    for (int r = 0; r < inGroup; r++) {
                        if ((present & 1 << r) == 0) continue;
                        int row = p + PAGE_HEADER + u2le(b, base - 6 - 2 * r);
                        if (row < p + pageSize && row < b.capacity()) visitor.row(row);
                    }
                }
            }
            long next = u4le(b, p + 0x0c);
            if (page == t[1] || next == page || next == 0) return;
            page = next;
        }
    }

    int u1At(int at) { return u1(b, at); }
    int u2At(int at) { return u2le(b, at); }
    /** The raw 32 bits: ids (My Tag ids use the full range) and small numbers alike. */
    int u4At(int at) { return (int) u4le(b, at); }

    /** A string stored as a two-byte offset from the start of the row. */
    String stringRef(int row, int pointerAt) {
        int ptr = u2le(b, row + pointerAt);
        return ptr == 0 ? "" : string(row + ptr);
    }

    /** A DeviceSQL string: short ASCII (odd length byte), long ASCII (0x40) or UTF-16LE (0x90). */
    String string(int at) {
        int flag = u1(b, at);
        if (flag == 0x40 || flag == 0x90) {
            int len = u2le(b, at + 1) - 4;
            if (len <= 0) return "";
            return flag == 0x40 ? Bytes.latin1(b, at + 4, len) : Bytes.utf16(b, at + 4, len, false);
        }
        if ((flag & 1) == 1) return Bytes.latin1(b, at + 1, (flag - 1) / 2 - 1);
        return "";
    }
}
