package app.y1deck.screens;

import android.graphics.Bitmap;

import app.y1deck.Deck;
import app.y1deck.Prefs;
import app.y1deck.export.Analysis;
import app.y1deck.export.Track;

/**
 * The whole track as two bitmaps, in colour and in grey for the played part, made once per track
 * and size: Now Playing's overview and the strip under the waveform on the Cues & Loops and Beat
 * Grid pages (design/index.html: overviewBase).
 */
final class Overview {
    private static final int BLUE = 0xFF2E6BF6;
    Bitmap colour, grey;
    private String key;
    private final int[] peaks = new int[3];

    /** Downsamples the detail (or the 400-column preview) into colour and grey bitmaps, once per track and size. */
    void build(Deck deck, Analysis a, int w, int h) {
        Track t = deck.track();
        String key = (t == null ? "" : t.filePath) + "|" + deck.prefs.waveform() + "|" + w + "x" + h + "|" + System.identityHashCode(a);
        if (key.equals(this.key)) return;
        this.key = key;
        colour = grey = null;
        int cols = a.detailColumns(), pre = a.preview == null ? 0 : a.preview.length;
        if ((cols == 0 && pre == 0 && a.bandPreview == null) || w <= 0 || h <= 0) return;
        int[] colourPx = new int[w * h], greyPx = new int[w * h];
        if (deck.prefs.waveform() == Prefs.WAVE_3BAND && a.bandPreview != null) {
            bandOverview(a, w, h, colourPx, greyPx);
            colour = Bitmap.createBitmap(colourPx, w, h, Bitmap.Config.ARGB_8888);
            grey = Bitmap.createBitmap(greyPx, w, h, Bitmap.Config.ARGB_8888);
            return;
        }
        if (cols == 0 && pre == 0) return;
        boolean rgb = deck.prefs.waveform() == Prefs.WAVE_COLOUR && a.colour != null;
        for (int x = 0; x < w; x++) {
            float hgt;
            int col;
            if (cols > 0) {
                int from = (int) ((long) x * cols / w), to = Math.max(from + 1, (int) ((long) (x + 1) * cols / w));
                long sum = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int i = from; i < Math.min(to, cols); i++, n++) {
                    int hh = NowPlayingScreen.height(a, i);
                    sum += hh;
                    if (rgb) {
                        int cc = NowPlayingScreen.colourOf(a.colour[i]);
                        r += ((cc >> 16) & 255) * hh; g += ((cc >> 8) & 255) * hh; b += (cc & 255) * hh;
                    }
                }
                hgt = n == 0 ? 0 : Math.min(1f, sum / (float) n / 31f * 1.35f);
                col = rgb && sum > 0 ? 0xFF000000 | (int) (r / sum) << 16 | (int) (g / sum) << 8 | (int) (b / sum) : NowPlayingScreen.blueOf(a, Math.min(cols - 1, from));
            } else {
                int v = a.preview[Math.min(pre - 1, x * pre / w)] & 255;
                hgt = (v & 31) / 31f;
                col = NowPlayingScreen.mix(BLUE, 0xFFFFFFFF, ((v >> 5) & 7) / 7f * 0.65f);
            }
            int half = Math.round(hgt * (h / 2f)), mid = h / 2;
            for (int y = Math.max(0, mid - half); y < Math.min(h, mid + Math.max(1, half)); y++) {
                colourPx[y * w + x] = col;
                greyPx[y * w + x] = 0xFF4E4E4E;
            }
        }
        colour = Bitmap.createBitmap(colourPx, w, h, Bitmap.Config.ARGB_8888);
        grey = Bitmap.createBitmap(greyPx, w, h, Bitmap.Config.ARGB_8888);
    }

    /** PWV6 into the overview bitmaps: each band a centred bar, low outermost. */
    private void bandOverview(Analysis a, int w, int h, int[] colourPx, int[] greyPx) {
        int n = a.bandPreview.length / 3, mid = h / 2;
        float scale = (h / 2f) / a.bandPreviewMax;
        for (int x = 0; x < w; x++) {
            int from = (int) ((long) x * n / w), to = Math.max(from + 1, (int) ((long) (x + 1) * n / w));
            NowPlayingScreen.bandPeaks(a.bandPreview, from, Math.min(n, to), peaks);
            int[] heights = { peaks[2], peaks[0], peaks[1] }, colours = { NowPlayingScreen.LOW, NowPlayingScreen.MID, NowPlayingScreen.HIGH };
            for (int k = 0; k < 3; k++) {
                int half = Math.round(heights[k] * scale);
                if (half <= 0) continue;
                for (int y = Math.max(0, mid - half); y < Math.min(h, mid + half); y++) {
                    colourPx[y * w + x] = colours[k];
                    greyPx[y * w + x] = 0xFF4E4E4E;
                }
            }
        }
    }
}
