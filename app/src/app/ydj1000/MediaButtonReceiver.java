package app.ydj1000;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Forwards media keys pressed while the screen is off to the player. Ignores everything else. */
public final class MediaButtonReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return;
        KeyEvent e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (e == null || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return;
        Intent forward = new Intent(context, PlayerService.class)
                .setAction(Intent.ACTION_MEDIA_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_DOWN, e.getKeyCode()));
        context.startService(forward);
        if (isOrderedBroadcast()) abortBroadcast();
    }
}
