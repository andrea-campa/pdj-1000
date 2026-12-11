package app.ydj1000;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.ydj1000.export.Library;
import app.ydj1000.export.Track;

/**
 * Artwork from the export (PIONEER/Artwork/...), decoded off the UI thread at the
 * size it is drawn. rekordbox writes a small "a1.jpg" and a larger "a1_m.jpg";
 * the larger one is used only for big thumbnails.
 */
final class ArtCache {
    private static final int LARGE = 64; // px; above this, prefer the _m file
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getRowBytes() * value.getHeight(); }
    };
    private final Set<String> pending = new HashSet<String>();
    private final Set<String> missing = new HashSet<String>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable onLoaded;

    ArtCache(Runnable onLoaded) { this.onLoaded = onLoaded; }

    /** The artwork if decoded; otherwise null now, and a redraw once it is ready. */
    Bitmap get(final Library lib, Track t, float sizePx) {
        if (lib == null || t.artworkPath.isEmpty()) return null;
        final int size = Math.max(16, Math.round(sizePx));
        final String path = t.artworkPath;
        final String key = path + "@" + size;
        Bitmap hit = cache.get(key);
        if (hit != null || missing.contains(path) || !pending.add(key)) return hit;
        worker.execute(() -> {
            Bitmap bmp = decode(lib, path, size);
            main.post(() -> {
                pending.remove(key);
                if (bmp == null) missing.add(path);
                else cache.put(key, bmp);
                onLoaded.run();
            });
        });
        return null;
    }

    void clear() {
        cache.evictAll();
        missing.clear();
    }

    private static Bitmap decode(Library lib, String path, int size) {
        File f = null;
        if (size > LARGE) {
            int dot = path.lastIndexOf('.');
            if (dot > 0) f = lib.resolve(path.substring(0, dot) + "_m" + path.substring(dot));
        }
        if (f == null || !f.isFile()) f = lib.resolve(path);
        if (f == null || !f.isFile() || f.length() > 8 * 1024 * 1024) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= size && o.outHeight / (sample * 2) >= size) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap raw = BitmapFactory.decodeFile(f.getPath(), d);
        if (raw == null) return null;
        if (raw.getWidth() == size && raw.getHeight() == size) return raw;
        Bitmap scaled = Bitmap.createScaledBitmap(raw, size, size, true);
        if (scaled != raw) raw.recycle();
        return scaled;
    }
}
