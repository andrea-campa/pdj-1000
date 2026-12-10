package app.y1deck;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * The Y1 Wheel helper app (helper/ in this repo), which has the system permissions Y1 Deck cannot
 * have: it makes the wheel work in Android's settings and sets the Y1's clock.
 */
public final class Helper {
    private Helper() {}

    public static final String MISSING = "This needs the Y1 Wheel helper app, which is not installed on this player.";

    public static boolean installed(Context c) { return c.getPackageManager().resolveContentProvider("app.y1wheel", 0) != null; }

    /** "menus" or "clock" (HelperProvider.call). False when the helper is missing or refused. */
    public static boolean call(Context c, String method, Bundle extras) {
        try {
            Bundle r = c.getContentResolver().call(Uri.parse("content://app.y1wheel"), method, null, extras);
            return r != null && r.getBoolean("ok");
        } catch (RuntimeException e) {
            android.util.Log.w("Y1Deck", "Y1 Wheel: " + method + " failed", e);
            return false;
        }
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
