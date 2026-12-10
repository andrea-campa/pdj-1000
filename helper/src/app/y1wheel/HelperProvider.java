package app.y1wheel;

import android.app.AlarmManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.provider.Settings;

import java.util.Arrays;

/**
 * What Y1 Deck may ask for: "menus" makes the wheel work in Android's settings, "clock" sets the
 * Y1's clock. Only {@link #call} does anything, and only for Y1 Deck.
 */
public final class HelperProvider extends ContentProvider {
    private static final String CLIENT = "app.y1deck";

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        String[] callers = ctx.getPackageManager().getPackagesForUid(Binder.getCallingUid());
        if (callers == null || !Arrays.asList(callers).contains(CLIENT)) throw new SecurityException("Only for Y1 Deck");
        Bundle done = new Bundle();
        if ("menus".equals(method)) {
            ctx.startService(new Intent(ctx, WheelService.class));
            done.putBoolean("ok", true);
        } else if ("clock".equals(method) && extras != null) {
            setClock(ctx, extras);
            done.putBoolean("ok", true);
        }
        return done;
    }

    /** Extras, each optional: "zone" (an id), "time" (ms since 1970), "h24" (boolean). */
    private static void setClock(Context ctx, Bundle b) {
        AlarmManager alarm = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        String zone = b.getString("zone");
        if (zone != null) {
            Settings.Global.putInt(ctx.getContentResolver(), Settings.Global.AUTO_TIME_ZONE, 0);
            alarm.setTimeZone(zone);
        }
        long time = b.getLong("time", -1);
        if (time >= 0) {
            Settings.Global.putInt(ctx.getContentResolver(), Settings.Global.AUTO_TIME, 0);
            alarm.setTime(time);
        }
        if (b.containsKey("h24")) {
            Settings.System.putString(ctx.getContentResolver(), Settings.System.TIME_12_24, b.getBoolean("h24") ? "24" : "12");
            ctx.sendBroadcast(new Intent(Intent.ACTION_TIME_CHANGED)); // as Android's own page does, so clocks redraw
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
