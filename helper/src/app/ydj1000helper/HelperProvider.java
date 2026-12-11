package app.ydj1000helper;

import android.app.AlarmManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

import java.security.MessageDigest;

/**
 * What YDJ-1000 may ask for: "menus" makes the wheel work in Android's settings, "clock" sets the
 * Y1's clock, "bt" pairs or connects earbuds, "off" turns the Y1 off, "restart" restarts it and "retire" turns off
 * the app's copies from before it was renamed. Only {@link #call} does anything, and only for YDJ-1000.
 */
public final class HelperProvider extends ContentProvider {
    private static final String CLIENT = "app.ydj1000";
    /** SHA-256 of the release certificate of app.ydj1000; a package name alone proves nothing. */
    private static final String CLIENT_CERT = "f8ec3bcf99c1caae5af6c20d66b8d9ab5fc59f970e5d8ce0d95a8b71399ee150";
    private static final int COVER_MS = 400;

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (!isClient(ctx, Binder.getCallingUid())) throw new SecurityException("Only for YDJ-1000");
        Bundle done = new Bundle();
        if ("menus".equals(method)) {
            ctx.startService(new Intent(ctx, WheelService.class));
            done.putBoolean("ok", true);
        } else if ("clock".equals(method) && extras != null) {
            setClock(ctx, extras);
            done.putBoolean("ok", true);
        } else if ("bt".equals(method)) {
            done.putBoolean("ok", extras != null && BtCalls.run(ctx, extras.getString("what"), extras.getString("device")));
        } else if ("off".equals(method)) {
            // Android's own shutdown, hidden from the SDK: it stops the apps and lets go of the card first
            coverThen(ctx, "Turning off…", () -> ctx.startActivity(new Intent("android.intent.action.ACTION_REQUEST_SHUTDOWN")
                    .putExtra("android.intent.extra.KEY_CONFIRM", false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            done.putBoolean("ok", true);
        } else if ("retire".equals(method)) {
            done.putBoolean("ok", retireOld(ctx));
        } else if ("restart".equals(method)) {
            coverThen(ctx, "Restarting…", () -> ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).reboot(null));
            done.putBoolean("ok", true);
        }
        return done;
    }

    /**
     * The caller must be the app.ydj1000 package signed with the release certificate. The
     * package name is not enough: when the real app is not installed another app can take it.
     */
    private static boolean isClient(Context ctx, int uid) {
        PackageManager pm = ctx.getPackageManager();
        String[] callers = pm.getPackagesForUid(uid);
        if (callers == null) return false;
        for (String pkg : callers) {
            if (!CLIENT.equals(pkg)) continue;
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                if (info.signatures == null) continue;
                for (Signature s : info.signatures) {
                    if (CLIENT_CERT.equals(sha256(s.toByteArray()))) return true;
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                // not installed after all
            }
        }
        return false;
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder s = new StringBuilder(d.length * 2);
            for (byte b : d) s.append(String.format("%02x", b & 255));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return "";
        }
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

    /**
     * The app and helper under their names before YDJ-1000 (PDJ-1000), which a firmware built then has in
     * /vendor/app where they can't be uninstalled. Only these two packages, fixed here, are ever touched.
     */
    private static final String[] OLD_PACKAGES = { "app.y1deck", "app.pdj1000helper" };

    /** Turns the old copies off and forgets the old app as the Home app. False when Android refused one. */
    private static boolean retireOld(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        boolean ok = true;
        for (String p : OLD_PACKAGES) {
            try {
                if (!pm.getApplicationInfo(p, 0).enabled) continue;
            } catch (PackageManager.NameNotFoundException e) {
                continue; // not on this player
            }
            try {
                pm.clearPackagePreferredActivities(p);
                pm.setApplicationEnabledSetting(p, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
            } catch (SecurityException e) {
                android.util.Log.w("YDJ1000Helper", "Could not turn off " + p, e);
                ok = false;
            }
        }
        return ok;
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
