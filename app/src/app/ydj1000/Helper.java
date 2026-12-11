package app.ydj1000;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * The YDJ-1000 Helper app (helper/ in this repo), which has the system permissions YDJ-1000 cannot
 * have: it makes the wheel work in Android's settings, sets the Y1's clock, pairs and connects earbuds, and turns the Y1 off or restarts it.
 */
public final class Helper {
    private Helper() {}

    public static final String MISSING = "This needs the YDJ-1000 Helper app, which is not installed on this player.";

    public static boolean installed(Context c) { return c.getPackageManager().resolveContentProvider("app.ydj1000helper", 0) != null; }

    /** "menus", "clock", "bt", "off" or "restart" (HelperProvider.call). False when the helper is missing or refused. */
    public static boolean call(Context c, String method, Bundle extras) {
        try {
            Bundle r = c.getContentResolver().call(Uri.parse("content://app.ydj1000helper"), method, null, extras);
            return r != null && r.getBoolean("ok");
        } catch (RuntimeException e) {
            android.util.Log.w("YDJ1000", "YDJ-1000 Helper: " + method + " failed", e);
            return false;
        }
    }

    /**
     * Turns off the copies of this app and its helper from before the rename (PDJ-1000), which an older
     * firmware has built in, so they can't open as the Home app. Only asks the helper when one is still on.
     */
    public static void retireOld(Context c) {
        boolean any = false;
        for (String p : new String[] { "app.y1deck", "app.pdj1000helper" }) {
            try {
                if (c.getPackageManager().getApplicationInfo(p, 0).enabled) any = true;
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                // not on this player
            }
        }
        if (any && installed(c)) call(c, "retire", null);
    }

    /** Opens Android's own settings with the wheel working in them. False when they cannot be opened. */
    public static boolean androidSettings(Context c) {
        call(c, "menus", null);
        try {
            c.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
