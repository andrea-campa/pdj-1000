package app.ydj1000.screens;

import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.ydj1000.Deck;
import app.ydj1000.export.ExportReader;
import app.ydj1000.export.History;
import app.ydj1000.export.Library;
import app.ydj1000.export.Track;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * What was played: on this player, a list for each day, newest first (a track counts once it
 * has played 30 seconds, whether or not Count plays is on); and the histories a CDJ or XDJ left
 * in the export, until rekordbox imports and empties them. Each list opens in play order.
 *
 */
public final class HistoryScreen extends ListScreen {
    private List<History> fromExport;
    private boolean loading;
    private final Handler main = new Handler(Looper.getMainLooper());

    public HistoryScreen(Deck deck, Object unused) { super(deck); }

    /** export.pdb is a few megabytes; never parse it on the drawing thread. */
    private void loadExportHistory() {
        if (loading || fromExport != null) return;
        final Library lib = deck.library();
        if (lib == null) { fromExport = new ArrayList<History>(); return; }
        loading = true;
        new Thread(() -> {
            List<History> h;
            try {
                h = ExportReader.histories(lib);
            } catch (RuntimeException e) {
                h = new ArrayList<History>();
            }
            final List<History> list = h;
            main.post(() -> {
                fromExport = list;
                loading = false;
                refresh();
            });
        }, "history-reader").start();
    }

    @Override public String title() { return "History"; }

    /** The player's play log by day, newest day first, each day in play order. */
    static Map<String, List<Track>> days(Deck deck) {
        Map<String, List<Track>> byDay = new LinkedHashMap<>();
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM yyyy", Locale.ENGLISH);
        String[] lines = deck.prefs.history().split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            int tab = lines[i].indexOf('\t');
            if (tab <= 0) continue;
            Track t = deck.library().trackAt(lines[i].substring(tab + 1));
            if (t == null) continue;
            long when;
            try { when = Long.parseLong(lines[i].substring(0, tab)); } catch (NumberFormatException e) { continue; }
            String d = day.format(new Date(when));
            List<Track> list = byDay.get(d);
            if (list == null) byDay.put(d, list = new ArrayList<>());
            list.add(0, t); // read newest first, kept in play order
        }
        return byDay;
    }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row.Section("On this player"));
        Map<String, List<Track>> days = days(deck);
        if (days.isEmpty()) rows.add(new Row.Message("Nothing yet. A track shows here once it has played for 30 seconds."));
        for (Map.Entry<String, List<Track>> e : days.entrySet()) {
            final String name = e.getKey();
            final List<Track> list = e.getValue();
            rows.add(new Row.Nav(null, name, null, String.valueOf(list.size()), () -> deck.push(TrackListScreen.history(deck, name, list))));
        }
        if (fromExport == null) { loadExportHistory(); rows.add(new Row.Message("Reading the export's history…")); return rows; }
        rows.add(new Row.Section("From the export"));
        if (fromExport.isEmpty()) rows.add(new Row.Message("None. A CDJ or XDJ writes its history here; rekordbox empties it when it imports it."));
        for (History h : fromExport) {
            rows.add(new Row.Nav(null, h.name, null, String.valueOf(h.tracks.size()), () -> deck.push(TrackListScreen.history(deck, h.name, h.tracks))));
        }
        return rows;
    }
}
