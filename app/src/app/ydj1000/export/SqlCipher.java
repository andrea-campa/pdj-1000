package app.ydj1000.export;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Plain-Java codec for the SQLCipher 4 files in a Device Library Plus export
 * ({@code exportLibrary.db}): the default SQLCipher 4 layout that rekordbox uses.
 *
 * Each 4096-byte page is AES-256-CBC encrypted, followed by its 16-byte IV and a 64-byte
 * HMAC-SHA512 over ciphertext + IV + page number (little-endian). Page 1 starts with the
 * 16-byte salt instead of the SQLite header. The key is PBKDF2-HMAC-SHA512 of the passphrase
 * (256000 rounds); the HMAC key is PBKDF2 of that key with the salt XOR 0x3a (2 rounds).
 *
 * {@link #decrypt} writes an ordinary SQLite file that Android's own SQLite can edit (the
 * 80 reserved bytes per page stay reserved), and {@link #encrypt} turns it back. Deriving
 * the key is slow on the player, so {@link Keys} can be kept and reused for the same salt.
 */
public final class SqlCipher {
    public static final int PAGE = 4096, SALT = 16, IV = 16, HMAC = 64, RESERVE = IV + HMAC;
    private static final int KDF_ROUNDS = 256000, HMAC_KDF_ROUNDS = 2, KEY = 32;
    private static final byte[] HEADER = "SQLite format 3\0".getBytes(Charset.forName("US-ASCII"));

    /** rekordbox's Device Library Plus passphrase, XOR'd with a phrase so it is not in the source as text. The phrase is the app's old name and has to stay. */
    private static final String MASKED =
            "2b094720010d1914195d55534b13420419591115180d134b551d1c59030d0734531330170109584a55540e1e1746130e1544500b5a17180316021e000d023542";
    private static final byte[] MASK = "Y1 Deck reads rekordbox exports".getBytes(Charset.forName("US-ASCII"));

    private SqlCipher() {}

    public static String passphrase() {
        byte[] b = new byte[MASKED.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) (Integer.parseInt(MASKED.substring(i * 2, i * 2 + 2), 16) ^ MASK[i % MASK.length]);
        }
        return new String(b, Charset.forName("US-ASCII"));
    }

    /** The derived keys for one file (one salt). */
    public static final class Keys {
        public final byte[] salt, cipherKey, hmacKey;

        public Keys(byte[] salt, byte[] cipherKey, byte[] hmacKey) {
            this.salt = salt;
            this.cipherKey = cipherKey;
            this.hmacKey = hmacKey;
        }

        /** Hex of salt, cipher key and HMAC key, for keeping between runs. */
        public String encode() { return hex(salt) + ":" + hex(cipherKey) + ":" + hex(hmacKey); }

        public static Keys decode(String s) {
            if (s == null) return null;
            String[] p = s.split(":");
            if (p.length != 3) return null;
            try {
                return new Keys(unhex(p[0]), unhex(p[1]), unhex(p[2]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** The salt at the start of an encrypted file. */
    public static byte[] salt(File encrypted) throws IOException {
        byte[] salt = new byte[SALT];
        RandomAccessFile f = new RandomAccessFile(encrypted, "r");
        try {
            f.readFully(salt);
        } finally {
            f.close();
        }
        return salt;
    }

    /** Derives the keys for a salt (seconds on the player). */
    public static Keys derive(byte[] salt, String passphrase) throws GeneralSecurityException {
        return derive(salt, passphrase, KDF_ROUNDS);
    }

    /** The same with another round count, for an export made by a different SQLCipher version. */
    public static Keys derive(byte[] salt, String passphrase, int rounds) throws GeneralSecurityException {
        byte[] key = pbkdf2(passphrase.getBytes(Charset.forName("UTF-8")), salt, rounds);
        byte[] hmacSalt = salt.clone();
        for (int i = 0; i < hmacSalt.length; i++) hmacSalt[i] ^= 0x3a;
        return new Keys(salt, key, pbkdf2(key, hmacSalt, HMAC_KDF_ROUNDS));
    }

    /** PBKDF2-HMAC-SHA512 for one 32-byte block (PBKDF2WithHmacSHA512 is missing on Android 4.2). */
    static byte[] pbkdf2(byte[] password, byte[] salt, int rounds) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(password.length == 0 ? new byte[1] : password, "HmacSHA512"));
        mac.update(salt);
        mac.update(new byte[] { 0, 0, 0, 1 });
        byte[] u = mac.doFinal(), out = u.clone();
        for (int r = 1; r < rounds; r++) {
            u = mac.doFinal(u);
            for (int i = 0; i < out.length; i++) out[i] ^= u[i];
        }
        return Arrays.copyOf(out, KEY);
    }

    /** Decrypts {@code encrypted} into {@code plain}. Fails if any page does not check out (wrong key, damage). */
    public static void decrypt(File encrypted, File plain, Keys keys) throws IOException, GeneralSecurityException {
        decrypt(encrypted, null, plain, keys);
    }

    /**
     * Decrypts {@code encrypted} into {@code plain}, then applies the committed frames of its
     * write-ahead log {@code wal} (may be null or missing). rekordbox leaves a fresh export almost
     * entirely in the log, so the log is part of the database until someone checkpoints it.
     */
    public static void decrypt(File encrypted, File wal, File plain, Keys keys) throws IOException, GeneralSecurityException {
        long size = encrypted.length();
        if (size == 0 || size % PAGE != 0) throw new IOException("Not a SQLCipher file: " + size + " bytes");
        Pager p = new Pager(keys);
        byte[] page = new byte[PAGE], out = new byte[PAGE];
        RandomAccessFile in = new RandomAccessFile(encrypted, "r");
        RandomAccessFile o = new RandomAccessFile(plain, "rw");
        try {
            o.setLength(0);
            int pages = (int) (size / PAGE);
            for (int n = 1; n <= pages; n++) {
                in.readFully(page);
                p.decrypt(page, n, out);
                o.write(out);
            }
            if (wal != null && wal.length() > 0) applyWal(wal, o, p);
            o.getFD().sync();
        } finally {
            in.close();
            o.close();
        }
    }

    /**
     * Copies the log's committed pages into the decrypted file, as a checkpoint would. Frames are
     * valid while their salts match the log header and their running checksums (over the stored,
     * encrypted bytes) add up; only frames up to the last valid commit count.
     */
    private static void applyWal(File wal, RandomAccessFile o, Pager p) throws IOException, GeneralSecurityException {
        byte[] w = new byte[(int) Math.min(wal.length(), Integer.MAX_VALUE)];
        RandomAccessFile in = new RandomAccessFile(wal, "r");
        try {
            in.readFully(w);
        } finally {
            in.close();
        }
        if (w.length < 32) return;
        int magic = be(w, 0);
        if ((magic & ~1) != 0x377f0682) throw new IOException("Damaged database log");
        boolean bigEndian = (magic & 1) == 1;
        if (be(w, 8) != PAGE) throw new IOException("Unexpected page size in the database log");
        int[] sum = checksum(w, 0, 24, bigEndian, 0, 0);
        if (sum[0] != be(w, 24) || sum[1] != be(w, 28)) return; // an unused log: nothing in it counts
        int salt1 = be(w, 16), salt2 = be(w, 20);
        java.util.Map<Integer, Integer> latest = new java.util.LinkedHashMap<Integer, Integer>(), committed = null;
        int dbPages = 0;
        for (int at = 32; at + 24 + PAGE <= w.length; at += 24 + PAGE) {
            if (be(w, at + 8) != salt1 || be(w, at + 12) != salt2) break;
            sum = checksum(w, at, 8, bigEndian, sum[0], sum[1]);
            sum = checksum(w, at + 24, PAGE, bigEndian, sum[0], sum[1]);
            if (sum[0] != be(w, at + 16) || sum[1] != be(w, at + 20)) break;
            latest.put(be(w, at), at + 24);
            int commitSize = be(w, at + 4);
            if (commitSize != 0) {
                committed = new java.util.LinkedHashMap<Integer, Integer>(latest);
                dbPages = commitSize;
            }
        }
        if (committed == null) return;
        byte[] page = new byte[PAGE], out = new byte[PAGE];
        for (java.util.Map.Entry<Integer, Integer> f : committed.entrySet()) {
            int n = f.getKey();
            if (n > dbPages) continue;
            System.arraycopy(w, f.getValue(), page, 0, PAGE);
            p.decrypt(page, n, out);
            o.seek((long) (n - 1) * PAGE);
            o.write(out);
        }
        o.setLength((long) dbPages * PAGE);
    }

    /** SQLite's log checksum: pairs of 32-bit words, summed in the log's byte order. */
    private static int[] checksum(byte[] b, int at, int len, boolean bigEndian, int s1, int s2) {
        for (int i = at; i < at + len; i += 8) {
            int x0 = bigEndian ? be(b, i) : le(b, i), x1 = bigEndian ? be(b, i + 4) : le(b, i + 4);
            s1 += x0 + s2;
            s2 += x1 + s1;
        }
        return new int[] { s1, s2 };
    }

    private static int be(byte[] b, int i) { return (b[i] & 255) << 24 | (b[i + 1] & 255) << 16 | (b[i + 2] & 255) << 8 | b[i + 3] & 255; }
    private static int le(byte[] b, int i) { return (b[i + 3] & 255) << 24 | (b[i + 2] & 255) << 16 | (b[i + 1] & 255) << 8 | b[i] & 255; }

    /** Decrypts single pages with one cipher and one HMAC. */
    private static final class Pager {
        final Keys keys;
        final Cipher aes;
        final Mac mac;

        Pager(Keys keys) throws GeneralSecurityException {
            this.keys = keys;
            aes = Cipher.getInstance("AES/CBC/NoPadding");
            mac = hmac(keys);
        }

        void decrypt(byte[] page, int n, byte[] out) throws IOException, GeneralSecurityException {
            int start = n == 1 ? SALT : 0, end = PAGE - RESERVE;
            if (n == 1 && !Arrays.equals(Arrays.copyOf(page, SALT), keys.salt)) throw new IOException("Different salt: keys are for another file");
            byte[] want = sign(mac, page, start, n);
            if (!constantEquals(want, page, end + IV)) throw new GeneralSecurityException("Page " + n + " fails its check: wrong key or damaged file");
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keys.cipherKey, "AES"), new IvParameterSpec(page, end, IV));
            aes.doFinal(page, start, end - start, out, start);
            if (n == 1) System.arraycopy(HEADER, 0, out, 0, SALT);
            Arrays.fill(out, end, PAGE, (byte) 0);
        }
    }

    /** Encrypts the plain SQLite file {@code plain} into {@code encrypted} with fresh IVs. */
    public static void encrypt(File plain, File encrypted, Keys keys) throws IOException, GeneralSecurityException {
        long size = plain.length();
        if (size == 0 || size % PAGE != 0) throw new IOException("Unexpected database size " + size);
        Cipher aes = Cipher.getInstance("AES/CBC/NoPadding");
        Mac mac = hmac(keys);
        SecureRandom random = new SecureRandom();
        byte[] page = new byte[PAGE], out = new byte[PAGE], iv = new byte[IV];
        RandomAccessFile in = new RandomAccessFile(plain, "r");
        FileOutputStream o = new FileOutputStream(encrypted);
        try {
            int pages = (int) (size / PAGE);
            for (int n = 1; n <= pages; n++) {
                in.readFully(page);
                if (n == 1) {
                    if (!Arrays.equals(Arrays.copyOf(page, SALT), HEADER)) throw new IOException("Not a SQLite file");
                    if ((page[20] & 255) != RESERVE) throw new IOException("Pages lost their reserved space");
                }
                int start = n == 1 ? SALT : 0, end = PAGE - RESERVE;
                Arrays.fill(out, (byte) 0);
                if (n == 1) System.arraycopy(keys.salt, 0, out, 0, SALT);
                random.nextBytes(iv);
                aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keys.cipherKey, "AES"), new IvParameterSpec(iv));
                aes.doFinal(page, start, end - start, out, start);
                System.arraycopy(iv, 0, out, end, IV);
                System.arraycopy(sign(mac, out, start, n), 0, out, end + IV, HMAC);
                o.write(out);
            }
            o.getFD().sync();
        } finally {
            in.close();
            o.close();
        }
    }

    private static Mac hmac(Keys keys) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(keys.hmacKey, "HmacSHA512"));
        return mac;
    }

    /** HMAC over the page's ciphertext and IV, then the page number as 4 little-endian bytes. */
    private static byte[] sign(Mac mac, byte[] page, int start, int n) {
        mac.update(page, start, PAGE - RESERVE - start + IV);
        mac.update(new byte[] { (byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24) });
        return mac.doFinal();
    }

    private static boolean constantEquals(byte[] want, byte[] page, int at) {
        int diff = 0;
        for (int i = 0; i < want.length; i++) diff |= want[i] ^ page[at + i];
        return diff == 0;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 255));
        return s.toString();
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
}
