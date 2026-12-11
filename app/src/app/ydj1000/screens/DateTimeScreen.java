package app.ydj1000.screens;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import app.ydj1000.Button;
import app.ydj1000.Deck;
import app.ydj1000.Helper;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Settings, Date and time: sets the Y1's own clock through YDJ-1000 Helper, for every app.
 * A value is sent when its row is finished, not on each wheel step.
 */
public final class DateTimeScreen extends ListScreen {
    private static final int YEAR_FROM = 2020, YEARS = 18; // to 2037: the Y1's clock cannot count past January 2038
    private static final String[] MONTHS = { "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December" };
    private static final String[] ZONES = { "Pacific/Honolulu", "America/Anchorage", "America/Los_Angeles", "America/Denver", "America/Chicago", "America/New_York",
            "America/Halifax", "America/Sao_Paulo", "Atlantic/Azores", "UTC", "Europe/London", "Europe/Copenhagen", "Europe/Rome", "Africa/Johannesburg", "Europe/Athens",
            "Europe/Istanbul", "Asia/Dubai", "Asia/Karachi", "Asia/Kolkata", "Asia/Dhaka", "Asia/Bangkok", "Asia/Shanghai", "Asia/Singapore", "Asia/Tokyo",
            "Australia/Brisbane", "Australia/Sydney", "Pacific/Auckland" };

    /** The date and time being edited, and the zone; null when nothing is waiting to be set. */
    private Calendar draft;
    private String zone;
    private final Handler main = new Handler(Looper.getMainLooper());

    public DateTimeScreen(Deck deck) { super(deck); }

    @Override public String title() { return "Date and time"; }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (!Helper.installed(deck.host.context())) {
            rows.add(new Row.Message(Helper.MISSING));
            return rows;
        }
        Calendar c = shown();
        List<String> zones = zones();
        String[] zoneLabels = new String[zones.size()];
        for (int i = 0; i < zoneLabels.length; i++) zoneLabels[i] = zoneLabel(zones.get(i));
        rows.add(new Row.Value("Time zone", () -> zoneLabels, () -> zones.indexOf(zone != null ? zone : TimeZone.getDefault().getID()), v -> zone = zones.get(v), null));
        rows.add(number("Year", Calendar.YEAR, YEAR_FROM, YEARS));
        rows.add(new Row.Value("Month", () -> MONTHS, () -> c.get(Calendar.MONTH), v -> set(Calendar.MONTH, v), null));
        rows.add(number("Day", Calendar.DAY_OF_MONTH, 1, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
        rows.add(number("Hour", Calendar.HOUR_OF_DAY, 0, 24));
        rows.add(number("Minute", Calendar.MINUTE, 0, 60));
        rows.add(new Row.Value("Clock", () -> new String[] { "12-hour", "24-hour" }, () -> DateFormat.is24HourFormat(deck.host.context()) ? 1 : 0, v -> {
            Bundle b = new Bundle();
            b.putBoolean("h24", v == 1);
            send(b, null);
        }, null));
        rows.add(new Row.Message("This sets the Y1's own clock, for every app. Set the time zone first: changing it moves the time."));
        return rows;
    }

    private Calendar shown() { return draft != null ? draft : Calendar.getInstance(); }

    private Row number(String label, int field, int from, int count) {
        String[] l = new String[count];
        for (int i = 0; i < count; i++) l[i] = field == Calendar.HOUR_OF_DAY || field == Calendar.MINUTE ? String.format(Locale.ROOT, "%02d", from + i) : String.valueOf(from + i);
        return new Row.Value(label, () -> l, () -> Math.max(0, Math.min(count - 1, shown().get(field) - from)), v -> set(field, from + v), null);
    }

    private void set(int field, int v) {
        if (draft == null) draft = Calendar.getInstance();
        if (field == Calendar.MONTH || field == Calendar.YEAR) { // 31 January to February: the 28th, not 3 March
            int day = draft.get(Calendar.DAY_OF_MONTH);
            draft.set(Calendar.DAY_OF_MONTH, 1);
            draft.set(field, v);
            draft.set(Calendar.DAY_OF_MONTH, Math.min(day, draft.getActualMaximum(Calendar.DAY_OF_MONTH)));
        } else {
            draft.set(field, v);
        }
        if (field == Calendar.MINUTE) draft.set(Calendar.SECOND, 0);
        draft.getTimeInMillis(); // settle the fields
    }

    /** The zones offered, with the one set now added when it is not among them. */
    private List<String> zones() {
        List<String> l = new ArrayList<>(java.util.Arrays.asList(ZONES));
        String now = TimeZone.getDefault().getID();
        if (!l.contains(now)) l.add(0, now);
        return l;
    }

    private static String zoneLabel(String id) {
        int min = TimeZone.getTimeZone(id).getOffset(System.currentTimeMillis()) / 60000, abs = Math.abs(min);
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ') + " " + (min < 0 ? "-" : "+") + abs / 60 + (abs % 60 == 0 ? "" : String.format(Locale.ROOT, ":%02d", abs % 60));
    }

    /** Sends what was edited once the row is finished. */
    private void finish() {
        if (editing() || draft == null && zone == null) return;
        Bundle b = new Bundle();
        if (zone != null) b.putString("zone", zone);
        if (draft != null) b.putLong("time", draft.getTimeInMillis());
        String newZone = zone;
        send(b, newZone); // the helper may have to start, which is not a UI-thread job
        draft = null;
        zone = null;
        refresh();
    }

    private void send(Bundle b, String zoneAfter) {
        final android.content.Context ctx = deck.host.context();
        new Thread(() -> {
            final boolean ok = Helper.call(ctx, "clock", b);
            main.post(() -> {
                if (!ok) deck.toast("The clock could not be set");
                else if (zoneAfter != null) TimeZone.setDefault(TimeZone.getTimeZone(zoneAfter)); // Android tells the app a moment later
                deck.host.clockChanged();
            });
        }, "clock").start();
    }

    @Override public void centre() { super.centre(); finish(); }

    @Override public boolean press(Button b, boolean longPress) {
        boolean used = super.press(b, longPress);
        finish();
        return used;
    }

    /** Keeps the minute shown current while nothing is being edited. */
    @Override public boolean animating() { return true; }
    @Override public long frameMs() { return super.animating() ? 0 : 1000; }
    private int minute = -1;
    @Override public void draw(android.graphics.Canvas c, app.ydj1000.ui.Ui ui, float top, float w, float h) {
        int m = Calendar.getInstance().get(Calendar.MINUTE);
        if (m != minute && !editing()) { minute = m; refresh(); }
        super.draw(c, ui, top, w, h);
    }
}
