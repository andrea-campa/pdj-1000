import app.ydj1000.export.SqlCipher;

import java.io.File;

/**
 * Checks the SQLCipher codec against real files:
 *   java SqlCipherCheck decrypt <encrypted> <plain out>
 *   java SqlCipherCheck encrypt <plain> <encrypted out> <encrypted original (for the salt)>
 */
public final class SqlCipherCheck {
    public static void main(String[] args) throws Exception {
        File src = new File(args[1]), dst = new File(args[2]);
        File saltFrom = args[0].equals("decrypt") ? src : new File(args[3]);
        long t0 = System.nanoTime();
        SqlCipher.Keys keys = SqlCipher.derive(SqlCipher.salt(saltFrom), SqlCipher.passphrase());
        System.out.printf("keys in %d ms%n", (System.nanoTime() - t0) / 1_000_000);
        t0 = System.nanoTime();
        if (args[0].equals("decrypt")) SqlCipher.decrypt(src, dst, keys);
        else SqlCipher.encrypt(src, dst, keys);
        System.out.printf("%s %d pages in %d ms%n", args[0], src.length() / SqlCipher.PAGE, (System.nanoTime() - t0) / 1_000_000);
    }
}
