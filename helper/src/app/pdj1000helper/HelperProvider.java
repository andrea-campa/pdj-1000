package app.pdj1000helper;

import android.app.AlarmManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.Arrays;

/**
 * What PDJ-1000 may ask for: "menus" makes the wheel work in Android's settings, "clock" sets the
 * Y1's clock, "bt" pairs or connects earbuds, "off" turns the Y1 off and "restart" restarts it. Only {@link #call} does anything, and only for PDJ-1000.
 */
public final class HelperProvider extends ContentProvider {
    private static final String CLIENT = "app.y1deck";
    private static final int COVER_MS = 400;

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        String[] callers = ctx.getPackageManager().getPackagesForUid(Binder.getCallingUid());
        if (callers == null || !Arrays.asList(callers).contains(CLIENT)) throw new SecurityException("Only for PDJ-1000");
        Bundle done = new Bundle();
        if ("menus".equals(method)) {
            ctx.startService(new Intent(ctx, WheelService.class));
            done.putBoolean("ok", true);
        } else if ("clock".equals(method) && extras != null) {
            setClock(ctx, extras);
            done.putBoolean("ok", true);
        } else if ("bt".equals(method)) {
            done.putBoolean("ok", BtCalls.run(ctx, extras.getString("what"), extras.getString("device")));
        } else if ("off".equals(method)) {
            // Android's own shutdown, hidden from the SDK: it stops the apps and lets go of the card first
            coverThen(ctx, "Turning off…", () -> ctx.startActivity(new Intent("android.intent.action.ACTION_REQUEST_SHUTDOWN")
                    .putExtra("android.intent.extra.KEY_CONFIRM", false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            done.putBoolean("ok", true);
        } else if ("restart".equals(method)) {
            coverThen(ctx, "Restarting…", () -> ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).reboot(null));
            done.putBoolean("ok", true);
        }
        return done;
    }

    /**
     * The spinner first, and what brings up Android's white box only once it is on the screen. That runs on a
     * thread of its own, as reboot() comes back only when it fails and the spinner has to keep turning.
     */
    private static void coverThen(Context ctx, String text, Runnable power) {
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            PowerView.show(ctx, text);
            main.postDelayed(() -> new Thread(power, "power").start(), COVER_MS);
        });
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
