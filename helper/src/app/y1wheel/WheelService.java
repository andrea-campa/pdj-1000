package app.y1wheel;

import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The Y1's wheel sends left and right, which Android's lists ignore. While Android's settings are
 * in front this sends an up or down press for each wheel step as well. It starts when Y1 Deck opens
 * the settings and ends at the first wheel step back in Y1 Deck or the stock app; waiting for the
 * wheel is a blocked read, so it uses no CPU.
 */
public final class WheelService extends Service implements Runnable {
    private static final String TAG = "Y1Wheel", WHEEL = "mtk-tpd", SETTINGS = "com.android.settings";
    private static final int EV_KEY = 1, KEY_LEFT = 105, KEY_RIGHT = 106;
    /** struct input_event on a 32-bit kernel: 8 bytes of time, type, code, value. */
    private static final int EVENT_BYTES = 16;
    private Thread thread;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (thread == null) {
            thread = new Thread(this, "wheel");
            thread.setDaemon(true);
            thread.start();
        }
        return START_NOT_STICKY;
    }

    @Override public void run() {
        DataInputStream in = null;
        try {
            File dev = device();
            if (dev == null) throw new IOException("No wheel found");
            in = new DataInputStream(new FileInputStream(dev));
            byte[] e = new byte[EVENT_BYTES];
            Method inject = InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class);
            Object input = InputManager.class.getMethod("getInstance").invoke(null);
            while (true) {
                in.readFully(e);
                int type = u16(e, 8), code = u16(e, 10), value = u16(e, 12);
                if (type != EV_KEY || value != 1 || code != KEY_LEFT && code != KEY_RIGHT) continue;
                String front = front();
                if (front.equals("app.y1deck") || front.equals("com.innioasis.y1")) break;
                if (front.equals(SETTINGS)) press(input, inject, code == KEY_RIGHT ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
            }
        } catch (Exception x) {
            Log.w(TAG, "The wheel does not work in Android's settings", x);
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
        }
        new android.os.Handler(getMainLooper()).post(() -> { thread = null; stopSelf(); });
    }

    private static void press(Object input, Method inject, int key) throws Exception {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] { KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP })
            inject.invoke(input, new KeyEvent(now, now, action, key, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD), 0); // 0: do not wait
    }

    private String front() {
        List<ActivityManager.RunningTaskInfo> t = ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningTasks(1);
        ComponentName top = t.isEmpty() ? null : t.get(0).topActivity;
        return top == null ? "" : top.getPackageName();
    }

    /** The touch ring's event file, by name: the numbers can change between firmwares. */
    private static File device() throws IOException {
        for (int n = 0; n < 16; n++) {
            File name = new File("/sys/class/input/event" + n + "/device/name");
            if (!name.isFile()) continue;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(name));
            try { if (WHEEL.equals(r.readLine())) return new File("/dev/input/event" + n); } finally { r.close(); }
        }
        return null;
    }

    private static int u16(byte[] b, int at) { return b[at] & 255 | (b[at + 1] & 255) << 8; }
}
