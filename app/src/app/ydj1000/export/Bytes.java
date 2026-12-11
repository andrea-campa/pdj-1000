package app.ydj1000.export;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Bounds-checked reads over a buffer. Every read outside the buffer returns 0,
 * so a truncated or hostile file yields empty fields instead of an exception
 * deep inside a parser.
 */
final class Bytes {
    private Bytes() {}

    /** Largest file we are willing to map: far above any real export. */
    static final long MAX_FILE = 512L * 1024 * 1024;

    static ByteBuffer map(File file) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            long size = raf.length();
            if (size > MAX_FILE) throw new IOException(file.getName() + " is too large");
            FileChannel channel = raf.getChannel();
            return channel.map(FileChannel.MapMode.READ_ONLY, 0, size);
        } finally {
            raf.close();
        }
    }

    static int u1(ByteBuffer b, int at) {
        return at >= 0 && at < b.capacity() ? b.get(at) & 0xff : 0;
    }

    static int u2le(ByteBuffer b, int at) {
        return u1(b, at) | u1(b, at + 1) << 8;
    }

    static long u4le(ByteBuffer b, int at) {
        return (u2le(b, at) | (long) u2le(b, at + 2) << 16) & 0xffffffffL;
    }

    static int u2be(ByteBuffer b, int at) {
        return u1(b, at) << 8 | u1(b, at + 1);
    }

    static long u4be(ByteBuffer b, int at) {
        return ((long) u2be(b, at) << 16 | u2be(b, at + 2)) & 0xffffffffL;
    }

    /** A u4 that is used as a count, length or offset: clamped to a safe int. */
    static int len4le(ByteBuffer b, int at) {
        return (int) Math.min(Integer.MAX_VALUE, u4le(b, at));
    }

    static int len4be(ByteBuffer b, int at) {
        return (int) Math.min(Integer.MAX_VALUE, u4be(b, at));
    }

    static boolean fourcc(ByteBuffer b, int at, String tag) {
        for (int i = 0; i < 4; i++) if (u1(b, at + i) != tag.charAt(i)) return false;
        return true;
    }

    static String latin1(ByteBuffer b, int start, int len) {
        StringBuilder s = new StringBuilder(Math.max(0, len));
        for (int i = 0; i < len && start + i < b.capacity(); i++) s.append((char) u1(b, start + i));
        return s.toString();
    }

    static String utf16(ByteBuffer b, int start, int byteLen, boolean bigEndian) {
        StringBuilder s = new StringBuilder(Math.max(0, byteLen / 2));
        for (int i = 0; i + 1 < byteLen && start + i + 1 < b.capacity(); i += 2) {
            int unit = bigEndian ? u2be(b, start + i) : u2le(b, start + i);
            if (unit == 0) break;
            s.append((char) unit);
        }
        return s.toString();
    }
}
