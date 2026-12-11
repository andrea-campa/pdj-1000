package app.ydj1000;

import android.content.SharedPreferences;
import android.media.audiofx.Equalizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The equalizer's settings and curves.
 *
 * Graphic: five fixed bands, each a bell in octaves, flat beyond the end bands. Parametric: one to
 * seven bands placed freely, each a bell, low shelf or high shelf. The player only has the fixed
 * bands of Android's Equalizer, so a parametric curve is played through five design bands set to the
 * curve at their centres, and each of the device's bands is set to the graphic curve at its own
 * centre frequency.
 */
public final class Eq {
    public static final int[] BANDS = { 60, 230, 910, 3600, 14000 };
    public static final String[] HZ = { "60", "230", "910", "3.6K", "14K" };
    public static final int MAX_DB = 12;
    private static final double SIGMA = 0.9; // graphic bell width in octaves
    public static final String[] PRESET_NAMES = { "Flat", "Bass boost", "Warm", "Vocal", "Bright", "Smile", "Custom" };
    private static final int[][] PRESETS = { { 0, 0, 0, 0, 0 }, { 6, 4, 0, 0, 0 }, { 3, 2, 0, -1, -3 }, { -2, -1, 3, 2, 0 }, { -1, 0, 1, 3, 5 }, { 5, 2, -2, 2, 5 } };
    public static final int CUSTOM = PRESET_NAMES.length - 1;
    public static final int PARA_MAX = 7;
    public static final String[] SHAPES = { "Bell", "Low shelf", "High shelf" };
    public static final String[] SHAPE_SHORT = { "BELL", "LOW", "HIGH" };
    public static final int BELL = 0, LOW_SHELF = 1, HIGH_SHELF = 2;

    /** A parametric band: frequency in Hz, gain in dB, width in octaves (0.2 to 4), shape. */
    public static final class Band {
        public int f, g, shape;
        public float w;
        public Band(int f, int g, float w, int shape) { this.f = f; this.g = g; this.w = w; this.shape = shape; }
    }

    public boolean on;
    /** False: graphic; true: parametric. */
    public boolean parametric;
    public int preset;
    public final int[] custom = new int[BANDS.length];
    public final List<Band> para = new ArrayList<>();

    /** One bell at 1 kHz; add more with +. */
    public void resetPara() {
        para.clear();
        para.add(new Band(1000, 0, 1, BELL));
    }

    /** On and not flat: a flat curve changes nothing, so the effect is left off and costs no processing. */
    public boolean active() {
        if (!on) return false;
        for (float g : bandGains()) if (g != 0) return true;
        return false;
    }

    public int[] gains() { return preset == CUSTOM ? custom : PRESETS[preset]; }

    public static double curve(int[] g, double f) {
        double db = 0;
        for (int i = 0; i < BANDS.length; i++) {
            double d = Math.log(f / BANDS[i]) / Math.log(2);
            if ((i == 0 && d < 0) || (i == BANDS.length - 1 && d > 0)) d = 0;
            db += g[i] * Math.exp(-d * d / (2 * SIGMA * SIGMA));
        }
        return db;
    }

    public static double paraCurve(List<Band> p, double f) {
        double db = 0;
        for (int i = 0; i < p.size(); i++) {
            Band b = p.get(i);
            double d = Math.log(f / b.f) / Math.log(2);
            if (b.shape == LOW_SHELF) db += b.g / (1 + Math.exp(4 * d / b.w)); // full gain below, half at its frequency
            else if (b.shape == HIGH_SHELF) db += b.g / (1 + Math.exp(-4 * d / b.w));
            else { double s = b.w / 2.355; db += b.g * Math.exp(-d * d / (2 * s * s)); } // width: octaves across at half gain
        }
        return db;
    }

    /** What the five design bands are set to, in dB (tenths). */
    public float[] bandGains() {
        float[] out = new float[BANDS.length];
        int[] g = gains();
        for (int i = 0; i < BANDS.length; i++)
            out[i] = parametric ? (float) Math.max(-MAX_DB, Math.min(MAX_DB, Math.round(paraCurve(para, BANDS[i]) * 10) / 10.0)) : g[i];
        return out;
    }

    /** The played curve at {@code f}: the graphic curve through the design bands. */
    public double played(double f) {
        float[] b = bandGains();
        double db = 0;
        for (int i = 0; i < BANDS.length; i++) {
            double d = Math.log(f / BANDS[i]) / Math.log(2);
            if ((i == 0 && d < 0) || (i == BANDS.length - 1 && d > 0)) d = 0;
            db += b[i] * Math.exp(-d * d / (2 * SIGMA * SIGMA));
        }
        return db;
    }

    /** A new band goes in the middle of the widest empty stretch, in octaves. */
    public int addAt() {
        List<Integer> fs = new ArrayList<>();
        fs.add(20);
        for (Band b : para) fs.add(b.f);
        fs.add(20000);
        java.util.Collections.sort(fs);
        double best = 0;
        int at = 1000;
        for (int i = 1; i < fs.size(); i++) {
            double gap = Math.log(fs.get(i) / (double) fs.get(i - 1)) / Math.log(2);
            if (gap > best) { best = gap; at = (int) Math.round(Math.sqrt(fs.get(i) * (double) fs.get(i - 1))); }
        }
        return at;
    }

    public void sortPara() {
        java.util.Collections.sort(para, (a, b) -> a.f - b.f);
    }

    /** Sets the player's Equalizer: each device band to the played curve at its centre, in its range. */
    public void apply(Equalizer fx) {
        if (fx == null) return;
        try {
            boolean active = active();
            short n = fx.getNumberOfBands();
            short[] range = fx.getBandLevelRange(); // millibels
            for (short i = 0; i < n; i++) {
                double fc = fx.getCenterFreq(i) / 1000.0; // milliHertz
                int mb = active ? (int) Math.round(played(fc) * 100) : 0;
                fx.setBandLevel(i, (short) Math.max(range[0], Math.min(range[1], mb)));
            }
            fx.setEnabled(active);
        } catch (RuntimeException e) {
            // the effect went away (another app took it, or the player was released)
        }
    }

    public static String hz(int f) {
        if (f >= 10000) return Math.round(f / 1000f) + "K";
        if (f >= 1000) { String s = String.format(Locale.ROOT, "%.1f", f / 1000f); return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + "K"; }
        return String.valueOf(f);
    }

    public static String sign(int db) { return db > 0 ? "+" + db : String.valueOf(db); }

    // ------------------------------------------------------------------ saved in Prefs

    static Eq load(SharedPreferences sp) {
        Eq e = new Eq();
        e.on = sp.getBoolean("eqOn", false);
        e.parametric = sp.getBoolean("eqParametric", false);
        e.preset = Math.max(0, Math.min(CUSTOM, sp.getInt("eqPreset", 0)));
        String[] c = sp.getString("eqCustom", "").split(",");
        for (int i = 0; i < BANDS.length && i < c.length; i++) {
            try { e.custom[i] = Math.max(-MAX_DB, Math.min(MAX_DB, Integer.parseInt(c[i].trim()))); } catch (NumberFormatException ignored) {}
        }
        for (String s : sp.getString("eqPara", "").split(";")) {
            String[] x = s.split(":");
            if (x.length != 4 || e.para.size() >= PARA_MAX) continue;
            try {
                e.para.add(new Band(Math.max(20, Math.min(20000, Integer.parseInt(x[0]))), Math.max(-MAX_DB, Math.min(MAX_DB, Integer.parseInt(x[1]))),
                        Math.max(0.2f, Math.min(4f, Float.parseFloat(x[2]))), Math.max(0, Math.min(2, Integer.parseInt(x[3])))));
            } catch (NumberFormatException ignored) {}
        }
        if (e.para.isEmpty()) e.resetPara();
        return e;
    }

    void save(SharedPreferences sp) {
        StringBuilder c = new StringBuilder(), p = new StringBuilder();
        for (int v : custom) c.append(c.length() == 0 ? "" : ",").append(v);
        for (Band b : para) p.append(p.length() == 0 ? "" : ";").append(b.f).append(':').append(b.g).append(':').append(String.format(Locale.ROOT, "%.1f", b.w)).append(':').append(b.shape);
        sp.edit().putBoolean("eqOn", on).putBoolean("eqParametric", parametric).putInt("eqPreset", preset)
                .putString("eqCustom", c.toString()).putString("eqPara", p.toString()).apply();
    }
}
