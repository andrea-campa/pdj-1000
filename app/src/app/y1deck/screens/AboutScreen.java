package app.y1deck.screens;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.y1deck.Deck;
import app.y1deck.export.Library;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

/**
 * Settings → About this player: the player, its storage, and CPU, memory and battery right now,
 * read live and refreshed every second while shown. Mock: VIEWS.about (sample numbers there).
 */
public final class AboutScreen extends ListScreen {
    private static final long REFRESH_MS = 1000;
    private long refreshed;
    private long cpuIdle = -1, cpuTotal = -1;
    private int cpu;

    public AboutScreen(Deck deck) { super(deck); }

    @Override public String title() { return "About"; }

    @Override public boolean animating() { return true; }
    @Override public long frameMs() { return REFRESH_MS; }

    @Override public void draw(android.graphics.Canvas c, app.y1deck.ui.Ui ui, float top, float width, float height) {
        long now = SystemClock.uptimeMillis();
        if (now - refreshed >= REFRESH_MS) { refreshed = now; readCpu(); refresh(); }
        super.draw(c, ui, top, width, height);
    }

    @Override protected List<Row> build() {
        Context ctx = deck.host.context();
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Section("Player"));
        rows.add(new Row.Field("Model", Build.MANUFACTURER + " " + Build.MODEL));
        rows.add(new Row.Field("Firmware", Build.DISPLAY + " · " + new java.text.SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new java.util.Date(Build.TIME))));
        rows.add(new Row.Field("Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"));
        String version = "";
        try { version = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        rows.add(new Row.Field("Y1 Deck", version));

        rows.add(new Row.Section("Storage"));
        Library lib = deck.library();
        File card = lib != null ? lib.root : Environment.getExternalStorageDirectory();
        long[] sd = space(card), in = space(Environment.getDataDirectory());
        if (sd != null) rows.add(storage("SD card", sd));
        if (in != null) rows.add(storage("Internal", in));
        if (lib != null && sd != null) rows.add(new Row.Field("Export", lib.tracks.size() + " tracks · " + size(sd[0] - sd[1]) + " used on the card"));

        rows.add(new Row.Section("Right now"));
        rows.add(new Row.Meter("CPU", cpu / 100f, cpu + "%", cpu > 85));
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        rows.add(new Row.Meter("Memory", m.totalMem > 0 ? 1 - m.availMem / (float) m.totalMem : 0, (m.availMem >> 20) + " MB free of " + (m.totalMem >> 20) + " MB", m.lowMemory));
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0), status = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            String state = status == BatteryManager.BATTERY_STATUS_FULL ? "full" : status == BatteryManager.BATTERY_STATUS_CHARGING ? "charging" : "not charging";
            rows.add(new Row.Field("Battery", (scale > 0 ? level * 100 / scale : level) + "% · " + Math.round(temp / 10f) + " °C · " + state));
        }
        long up = SystemClock.elapsedRealtime() / 1000;
        rows.add(new Row.Field("Up for", up / 3600 + " h " + String.format(Locale.ROOT, "%02d", up / 60 % 60) + " min"));
        rows.add(new Row.Message("CPU, memory and battery update every second."));
        return rows;
    }

    private static Row storage(String label, long[] s) {
        float free = s[0] > 0 ? s[1] / (float) s[0] : 0;
        return new Row.Meter(label, 1 - free, size(s[1]) + " free of " + size(s[0]), free < 0.1f);
    }

    /** Total and free bytes; API 17 has only the int block counts. */
    private static long[] space(File dir) {
        try {
            StatFs fs = new StatFs(dir.getPath());
            long block = fs.getBlockSize();
            return new long[] { block * fs.getBlockCount(), block * fs.getAvailableBlocks() };
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String size(long bytes) {
        double gb = bytes / (1024.0 * 1024 * 1024);
        if (gb >= 10) return String.format(Locale.ROOT, "%.1f GB", gb);
        if (gb >= 1) return String.format(Locale.ROOT, "%.2f GB", gb);
        return (bytes >> 20) + " MB";
    }

    /** CPU in use since the last reading, from the first line of /proc/stat. */
    private void readCpu() {
        RandomAccessFile f = null; // no try-with-resources: RandomAccessFile is AutoCloseable only from API 19
        try {
            f = new RandomAccessFile("/proc/stat", "r");
            String[] x = f.readLine().trim().split("\\s+");
            long idle = Long.parseLong(x[4]) + (x.length > 5 ? Long.parseLong(x[5]) : 0), total = 0;
            for (int i = 1; i < x.length; i++) total += Long.parseLong(x[i]);
            if (cpuTotal >= 0 && total > cpuTotal) cpu = (int) Math.round(100.0 * (1 - (idle - cpuIdle) / (double) (total - cpuTotal)));
            cpuIdle = idle;
            cpuTotal = total;
        } catch (Exception e) {
            // not readable on this firmware: leave the last value
        } finally {
            if (f != null) try { f.close(); } catch (java.io.IOException ignored) {}
        }
    }
}
