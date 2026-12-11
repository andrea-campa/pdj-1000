package app.ydj1000helper;

import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The Y1's wheel sends left and right, which Android's lists ignore. While Android's settings are
 * in front this sends an up or down press for each wheel step as well, and in Android's "Complete
 * action using" chooser a down press once an app is picked, to reach its buttons. It starts with the Y1 and whenever
 * YDJ-1000 leaves the front, and ends at the first wheel step back in YDJ-1000; waiting for the
 * wheel is a blocked read, so it uses no CPU.
 */
public final class WheelService extends Service implements Runnable {
    private static final String TAG = "YDJ1000Helper", WHEEL = "mtk-tpd", SETTINGS = "com.android.settings",
            CHOOSER = "com.android.internal.app.ResolverActivity";
    private static final int EV_KEY = 1, KEY_LEFT = 105, KEY_RIGHT = 106;
    /** struct input_event on a 32-bit kernel: 8 bytes of time, type, code, value. */
    private static final int EVENT_BYTES = 16;
    private Thread thread;
    private volatile DataInputStream input;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (thread == null) {
            thread = new Thread(this, "wheel");
            thread.setDaemon(true);
            thread.start();
        }
        return START_STICKY;
    }

    @Override public void run() {
        DataInputStream in = null;
        try {
            File dev = device();
            if (dev == null) throw new IOException("No wheel found");
            in = new DataInputStream(new FileInputStream(dev));
            input = in;
            byte[] e = new byte[EVENT_BYTES];
            Method inject = InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class);
            Object input = InputManager.class.getMethod("getInstance").invoke(null);
            while (true) {
                in.readFully(e);
                int type = u16(e, 8), code = u16(e, 10), value = u16(e, 12);
                if (type != EV_KEY || value != 1 || code != KEY_LEFT && code != KEY_RIGHT) continue;
                boolean right = code == KEY_RIGHT;
                ComponentName front = front();
                if (front == null) continue;
                if (front.getPackageName().equals("app.ydj1000")) break;
                if (front.getPackageName().equals(SETTINGS)) press(input, inject, right ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
                else if (front.getClassName().equals(CHOOSER)) {
                    int key = inChooser(right);
                    if (key != 0) press(input, inject, key);
                }
            }
        } catch (Exception x) {
            Log.w(TAG, "The wheel does not work in Android's own screens", x);
        } finally {
            input = null;
            if (in != null) try { in.close(); } catch (IOException ignored) {}
        }
        new android.os.Handler(getMainLooper()).post(() -> { thread = null; stopSelf(); });
    }

    @Override public void onDestroy() {
        Thread t = thread;
        thread = null;
        DataInputStream in = input;
        input = null;
        if (in != null) try { in.close(); } catch (IOException ignored) {}
        if (t != null) t.interrupt();
        super.onDestroy();
    }

    private static void press(Object input, Method inject, int key) throws Exception {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] { KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP })
            inject.invoke(input, new KeyEvent(now, now, action, key, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD), 0); // 0: do not wait
    }

    private ComponentName front() {
        List<ActivityManager.RunningTaskInfo> t = ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningTasks(1);
        return t.isEmpty() ? null : t.get(0).topActivity;
    }

    /**
     * The press to add in the chooser, or 0. The wheel's own left and right already move between the apps, and
     * between the buttons under them. The buttons do nothing before an app is picked, so only then does a step
     * right go down to them; and a step left of the first app, which Android takes to a button that is off, goes back up.
     */
    private static int inChooser(boolean right) throws Exception {
        Thread.sleep(40); // let the wheel's own step land first
        IBinder activity = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, ACTIVITY_SERVICE);
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        boolean picked = false, onButton = false;
        // Android's own list of the views in front, as in: android.widget.Button{41948960 VFED..C. .F....I. 0,0-145,48 #1020364 android:id/button_always}
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pipe[0])))) {
            try { activity.dumpAsync(pipe[1].getFileDescriptor(), new String[] { "top" }); } finally { pipe[1].close(); }
            for (String l; (l = r.readLine()) != null; ) {
                if (!l.contains("android:id/button_once}") && !l.contains("android:id/button_always}")) continue;
                String[] part = l.trim().split("\\s+");
                if (part.length < 3 || part[1].length() < 3 || part[2].length() < 2) continue;
                picked |= part[1].charAt(2) == 'E';
                onButton |= part[2].charAt(1) == 'F';
            }
        }
        if (picked) return right && !onButton ? KeyEvent.KEYCODE_DPAD_DOWN : 0;
        return onButton ? KeyEvent.KEYCODE_DPAD_UP : 0;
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
