package app.ydj1000;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Power off when paused: the Y1 never turns itself off, so one left paused in a bag goes flat. After the time set
 * in Settings with nothing playing, no charger and no button pressed, the YDJ-1000 Helper turns it off. A wake-up
 * alarm, as the app's own timers stop while the Y1 sleeps.
 */
public final class AutoOff extends BroadcastReceiver {
    private static final String ACTION = "app.ydj1000.AUTO_OFF";
    /** Buttons start the timer again at most this often: setting an alarm is a call into the system. */
    private static final long TOUCH_GAP_MS = 30_000;
    private static long armedAt;

    private static PendingIntent intent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, AutoOff.class).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Starts the time again from now; with the setting Off it only cancels. */
    public static void arm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        int min = Prefs.AUTO_OFF_MIN[new Prefs(c).autoOff()];
        armedAt = SystemClock.elapsedRealtime();
        if (min == 0) am.cancel(intent(c));
        else am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, armedAt + min * 60_000L, intent(c));
    }

    public static void cancel(Context c) {
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(intent(c));
    }

    /** A button while paused. */
    static void touched(Context c) {
        if (SystemClock.elapsedRealtime() - armedAt > TOUCH_GAP_MS) arm(c);
    }

    @Override public void onReceive(Context c, Intent i) {
        if (!ACTION.equals(i.getAction())) return;
        PlayerService p = PlayerService.instance;
        if (p != null && p.playing()) return; // playing again: pausing arms it anew
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) { arm(c); return; } // charging: ask again later
        if (!Helper.installed(c)) return;
        Context app = c.getApplicationContext();
        PowerManager.WakeLock w = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YDJ1000:autoOff");
        w.acquire(15_000); // the helper may have to start first
        new Thread(() -> Helper.call(app, "off", null), "autoOff").start();
    }
}
