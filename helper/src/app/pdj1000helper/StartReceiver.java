package app.pdj1000helper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** When the Y1 starts, Android may ask which home app to open, before PDJ-1000 can call the helper. */
public final class StartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) c.startService(new Intent(c, WheelService.class));
    }
}
