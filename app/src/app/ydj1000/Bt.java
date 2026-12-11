package app.ydj1000;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Looper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The Y1's Bluetooth for earbuds and speakers: on/off, paired devices, searching, pairing and
 * the A2DP connection. Pairing, connecting and forgetting are platform calls that Android 4.2 hides
 * and wants a system permission for (WRITE_SECURE_SETTINGS), so the YDJ-1000 Helper app makes them.
 */
public final class Bt {
    public interface Listener { void btChanged(); }

    /** For the symbol in the top bar. BUSY: turning on or off, searching, pairing or connecting. */
    static final int OFF = 0, IDLE = 1, BUSY = 2, CONNECTED = 3;
    /** A device that is out of reach may never answer, so waiting for it ends here. */
    private static final long CONNECT_MS = 30000;

    /** How long a search runs before it stops by itself. */
    static final long SEARCH_MS = 12000;
    /** The PIN given to devices that ask for one; earbuds that do use 0000. */
    private static final byte[] PIN = { '0', '0', '0', '0' };

    private static Bt instance;

    public static Bt get(Context ctx) {
        if (instance == null) instance = new Bt(ctx.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final BluetoothAdapter adapter;
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothA2dp a2dp;
    private Listener listener, bar;
    private int status;
    private final List<BluetoothDevice> found = new ArrayList<BluetoothDevice>();
    private final List<String> pairing = new ArrayList<String>();
    /** The device we asked to connect, until it connects or fails. */
    private String connecting;

    /** Wired headphones are plugged in. */
    private boolean wired;
    private final Prefs prefs;
    /** Remembers across restarts that Bluetooth was turned off for wired headphones, to turn it back on. */
    private final android.content.SharedPreferences state;

    private Bt(Context ctx) {
        this.ctx = ctx;
        prefs = new Prefs(ctx);
        state = ctx.getSharedPreferences("bt", Context.MODE_PRIVATE);
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) return;
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(Intent.ACTION_HEADSET_PLUG);
        f.addAction(IDLE_ACTION);
        f.addAction("android.bluetooth.device.action.PAIRING_REQUEST"); // BluetoothDevice.ACTION_PAIRING_REQUEST, hidden on 17
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        ctx.registerReceiver(receiver, f);
        connectProxy();
        status = readStatus();
        idleCheck();
    }

    private void connectProxy() {
        if (adapter == null || a2dp != null || !adapter.isEnabled()) return;
        adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { a2dp = (BluetoothA2dp) proxy; changed(); }
            @Override public void onServiceDisconnected(int profile) { a2dp = null; changed(); }
        }, BluetoothProfile.A2DP);
    }

    public void listen(Listener l) { listener = l; }

    /** The top bar, told along with whichever screen listens. */
    void listenBar(Listener l) { bar = l; }

    private void changed() {
        status = readStatus();
        idleCheck();
        if (listener != null) listener.btChanged();
        if (bar != null) bar.btChanged();
    }

    /** OFF, IDLE, BUSY or CONNECTED, as of the last change: the bar asks for it in every frame. */
    int status() { return status; }

    private int readStatus() {
        if (switching()) return BUSY;
        if (!on()) return OFF;
        if (searching() || !pairing.isEmpty() || connecting()) return BUSY;
        return current() != null ? CONNECTED : IDLE;
    }

    private boolean connecting() {
        return connecting != null || a2dp != null && !a2dp.getDevicesMatchingConnectionStates(new int[] { BluetoothProfile.STATE_CONNECTING }).isEmpty();
    }

    private final Runnable stopWaiting = new Runnable() {
        @Override public void run() { connecting = null; changed(); }
    };

    public boolean available() { return adapter != null; }

    public boolean on() { return adapter != null && adapter.getState() == BluetoothAdapter.STATE_ON; }

    /** True while Bluetooth is turning on or off. */
    public boolean switching() {
        if (adapter == null) return false;
        int s = adapter.getState();
        return s == BluetoothAdapter.STATE_TURNING_ON || s == BluetoothAdapter.STATE_TURNING_OFF;
    }

    public void setOn(boolean on) {
        if (adapter == null) return;
        byHand = on;
        if (on) adapter.enable(); else adapter.disable();
        changed();
    }

    public boolean searching() { return adapter != null && adapter.isDiscovering(); }

    public void search() {
        if (!on()) return;
        found.clear();
        if (adapter.isDiscovering()) adapter.cancelDiscovery();
        adapter.startDiscovery();
        main.removeCallbacks(stopSearch);
        main.postDelayed(stopSearch, SEARCH_MS);
        changed();
    }

    private final Runnable stopSearch = new Runnable() {
        @Override public void run() { if (adapter != null && adapter.isDiscovering()) adapter.cancelDiscovery(); }
    };

    /** Paired devices, those that play audio first (earbuds, speakers). */
    public List<BluetoothDevice> paired() {
        List<BluetoothDevice> out = new ArrayList<BluetoothDevice>();
        if (!on()) return out;
        for (BluetoothDevice d : adapter.getBondedDevices()) out.add(d);
        return out;
    }

    /** Devices found by the last search that are not paired yet. */
    public List<BluetoothDevice> found() {
        List<BluetoothDevice> out = new ArrayList<BluetoothDevice>();
        for (BluetoothDevice d : found) if (d.getBondState() != BluetoothDevice.BOND_BONDED) out.add(d);
        return out;
    }

    public static String name(BluetoothDevice d) {
        String n = d.getName();
        return n == null || n.isEmpty() ? d.getAddress() : n;
    }

    public boolean connected(BluetoothDevice d) {
        return a2dp != null && a2dp.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED;
    }

    public boolean isConnecting(BluetoothDevice d) {
        if (a2dp != null && a2dp.getConnectionState(d) == BluetoothProfile.STATE_CONNECTING) return true;
        return d.getAddress().equals(connecting);
    }

    public boolean isPairing(BluetoothDevice d) {
        return d.getBondState() == BluetoothDevice.BOND_BONDING || pairing.contains(d.getAddress());
    }

    /** The connected device, or null. */
    public BluetoothDevice current() {
        if (a2dp == null) return null;
        List<BluetoothDevice> l = a2dp.getConnectedDevices();
        return l.isEmpty() ? null : l.get(0);
    }

    /** The line under Bluetooth on Home and in Settings. */
    public String summary() {
        if (adapter == null) return "Not on this player";
        if (switching()) return adapter.getState() == BluetoothAdapter.STATE_TURNING_ON ? "Turning on…" : "Turning off…";
        if (!on()) return offForWired() ? "Off while headphones are plugged in" : "Off";
        BluetoothDevice d = current();
        if (d == null && !pairing.isEmpty()) return "Pairing…";
        if (d == null && connecting()) return "Connecting…";
        return d != null ? "Connected to " + name(d) : "On, nothing connected";
    }

    /** "Connected", "Connecting…" or "Not connected". */
    public String stateText(BluetoothDevice d) {
        return connected(d) ? "Connected" : isConnecting(d) ? "Connecting…" : "Not connected";
    }

    /**
     * Connects the device for music; the one connected before is let go, as A2DP plays to one at a time.
     * failed runs when Android refuses; a device that does not answer just ends up not connected.
     */
    public void connect(BluetoothDevice d, Runnable failed) {
        if (adapter.isDiscovering()) adapter.cancelDiscovery(); // searching slows connecting down
        if (a2dp == null) connectProxy();
        else for (BluetoothDevice o : a2dp.getConnectedDevices()) if (!o.equals(d)) ask("disconnect", o, null);
        connecting = d.getAddress();
        main.removeCallbacks(stopWaiting);
        main.postDelayed(stopWaiting, CONNECT_MS);
        ask("connect", d, () -> {
            connecting = null;
            changed();
            if (failed != null) failed.run();
        });
        changed();
    }

    public void disconnect(BluetoothDevice d) { ask("disconnect", d, null); }

    public void pair(BluetoothDevice d, Runnable failed) {
        if (adapter.isDiscovering()) adapter.cancelDiscovery();
        pairing.add(d.getAddress());
        ask("createBond", d, () -> {
            pairing.remove(d.getAddress());
            changed();
            if (failed != null) failed.run();
        });
        changed();
    }

    public void forget(BluetoothDevice d) {
        if (connected(d)) ask("disconnect", d, null);
        ask("removeBond", d, null);
    }

    // Bluetooth off with wired headphones: plugging them in means listening through them, and on this firmware
    // A2DP wins over the jack, so Bluetooth goes off even with earbuds connected. Also when Bluetooth comes on by
    // itself with them in (at start-up, when the earbuds reconnect). Not while pairing or searching, and not after
    // it was turned on here by hand: then the user wants it. It comes back on when the headphones come out,
    // unless it was turned on or off by hand meanwhile.

    /** Bluetooth was just turned on from this app's switch. */
    private boolean byHand;

    private boolean offForWired() { return state.getBoolean("offForWired", false); }

    private void offForWired(boolean v) { state.edit().putBoolean("offForWired", v).apply(); }

    /** Waits for the A2DP proxy, which connects after the first (sticky) plug broadcast arrives. */
    private static final long WIRED_WAIT_MS = 3000;

    private final Runnable wiredOff = this::wiredOff;

    private void wiredOff() {
        if (!wired || !prefs.btOffWired() || !on() || searching() || !pairing.isEmpty()) return;
        offForWired(true);
        adapter.disable();
        changed();
    }

    // Off when unused: on with nothing connected, the radio still listens for devices. After the time set it turns
    // off. A wake-up alarm, as timers of the app stop while the Y1 sleeps, and Bluetooth draws power meanwhile.

    private static final String IDLE_ACTION = "app.ydj1000.BT_IDLE";
    private boolean idleArmed;

    private PendingIntent idleIntent() {
        return PendingIntent.getBroadcast(ctx, 0, new Intent(IDLE_ACTION).setPackage(ctx.getPackageName()), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Starts the time when Bluetooth becomes idle, and stops it when something connects or it goes off. */
    private void idleCheck() {
        if (adapter == null) return;
        int min = Prefs.BT_IDLE_MIN[prefs.btIdle()];
        boolean idle = status == IDLE && min > 0;
        if (idle == idleArmed) return;
        idleArmed = idle;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (idle) am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + min * 60_000L, idleIntent());
        else am.cancel(idleIntent());
    }

    /** The time was changed in Settings: count it from now. */
    public void idleSettingChanged() {
        idleArmed = false;
        ((AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE)).cancel(idleIntent());
        idleCheck();
    }

    // The quick menu's Earbuds: the device that last played, connected or let go in one press. With
    // Bluetooth off it is turned on first and the device connected once it is up.

    /** The device to connect once Bluetooth is on, ANY for the first paired one, or null. */
    private String connectWhenOn;
    private static final String ANY = "any";
    /** Run on the main thread when the connect asked for while Bluetooth was off fails, or finds nothing paired. */
    private Runnable connectWhenOnFailed, connectWhenOnNone;

    /** The device that was connected last, or else the first paired one; null with none paired. */
    public BluetoothDevice lastDevice() {
        if (adapter == null || !on()) {
            String a = state.getString("last", null);
            return a == null || adapter == null ? null : adapter.getRemoteDevice(a);
        }
        String a = state.getString("last", null);
        BluetoothDevice first = null;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            if (d.getAddress().equals(a)) return d;
            if (first == null) first = d;
        }
        return first;
    }

    /**
     * Connects or lets go of the last device. With Bluetooth off it is always turned on first, and the
     * last device (or the first paired one, when none is remembered) connected once it is up; none then
     * runs if nothing is paired. False when Bluetooth is on and nothing is paired.
     */
    public boolean toggleLast(Runnable failed, Runnable none) {
        if (adapter == null) return false;
        if (!on()) {
            BluetoothDevice d = lastDevice();
            connectWhenOn = d != null ? d.getAddress() : ANY;
            connectWhenOnFailed = failed;
            connectWhenOnNone = none;
            if (adapter.getState() != BluetoothAdapter.STATE_TURNING_ON) setOn(true);
            changed();
            return true;
        }
        BluetoothDevice d = lastDevice();
        if (d == null) return false;
        if (connected(d)) disconnect(d); else connect(d, failed);
        changed();
        return true;
    }

    /** True while Bluetooth is coming on to connect the quick menu's earbuds. */
    public boolean connectingWhenOn() { return connectWhenOn != null; }

    /** The setting was just turned on with headphones already in: act on it now. */
    public void wiredSettingChanged() { if (wired) wiredOff(); }

    private void wiredChanged(boolean in) {
        wired = in;
        main.removeCallbacks(wiredOff);
        if (in) main.postDelayed(wiredOff, WIRED_WAIT_MS);
        else if (offForWired()) {
            offForWired(false);
            if (adapter.getState() == BluetoothAdapter.STATE_OFF) adapter.enable();
        }
    }

    /** One call after the other, away from the main thread: the helper may have to start first. */
    private final java.util.concurrent.ExecutorService calls = java.util.concurrent.Executors.newSingleThreadExecutor();

    /**
     * Through the helper, as Android refuses these to an app that may not write the secure settings. Without
     * it they are tried from here. failed runs on the main thread.
     */
    private void ask(String what, BluetoothDevice d, Runnable failed) {
        calls.execute(() -> {
            boolean ok;
            if (Helper.installed(ctx)) {
                android.os.Bundle b = new android.os.Bundle();
                b.putString("what", what);
                b.putString("device", d.getAddress());
                ok = Helper.call(ctx, "bt", b);
            } else {
                boolean bond = what.endsWith("Bond");
                ok = bond ? call(d, what) : a2dp != null && call(a2dp, what, d);
            }
            if (!ok && failed != null) main.post(failed);
        });
    }

    /** Calls a hidden method that returns boolean; false if it is missing or fails. */
    private static boolean call(Object target, String method, Object... args) {
        try {
            Class<?>[] types = new Class<?>[args.length];
            for (int i = 0; i < args.length; i++) types[i] = args[i] instanceof BluetoothDevice ? BluetoothDevice.class : args[i] instanceof Boolean ? boolean.class : args[i].getClass();
            Method m = target.getClass().getMethod(method, types);
            Object r = m.invoke(target, args);
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (Exception e) {
            android.util.Log.w("YDJ1000", "Bluetooth " + method + " failed", e);
            return false;
        }
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
                int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                if (s == BluetoothAdapter.STATE_ON) {
                    connectProxy();
                    offForWired(false); // on again, by hand or by us
                    main.removeCallbacks(wiredOff);
                    if (wired && !byHand) main.postDelayed(wiredOff, WIRED_WAIT_MS); // on by itself with headphones in: start-up
                    byHand = false;
                    if (connectWhenOn != null) {
                        final String addr = connectWhenOn;
                        final Runnable failed = connectWhenOnFailed, none = connectWhenOnNone;
                        connectWhenOn = null;
                        connectWhenOnFailed = connectWhenOnNone = null;
                        main.postDelayed(() -> { // the stack takes a moment
                            if (!on()) return;
                            BluetoothDevice to = null;
                            if (!ANY.equals(addr)) to = adapter.getRemoteDevice(addr);
                            else { List<BluetoothDevice> p = paired(); if (!p.isEmpty()) to = p.get(0); }
                            if (to != null) connect(to, failed);
                            else if (none != null) none.run();
                        }, 1500);
                    }
                }
                if (s == BluetoothAdapter.STATE_OFF) { connectWhenOn = null; connectWhenOnFailed = connectWhenOnNone = null; }
                if (s == BluetoothAdapter.STATE_OFF) { found.clear(); pairing.clear(); connecting = null; }
            } else if (IDLE_ACTION.equals(a)) {
                idleArmed = false;
                if (readStatus() == IDLE) adapter.disable();
            } else if (Intent.ACTION_HEADSET_PLUG.equals(a)) {
                wiredChanged(i.getIntExtra("state", 0) == 1);
            } else if (BluetoothDevice.ACTION_FOUND.equals(a) && d != null) {
                if (!found.contains(d)) found.add(d);
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a) && d != null) {
                int s = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                if (s == BluetoothDevice.BOND_BONDED && pairing.remove(d.getAddress())) connect(d, null); // paired here: play to it straight away
                else if (s == BluetoothDevice.BOND_NONE) pairing.remove(d.getAddress());
            } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(a) && d != null) {
                int s = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (d.getAddress().equals(connecting) && (s == BluetoothProfile.STATE_CONNECTED || s == BluetoothProfile.STATE_DISCONNECTED)) connecting = null;
                if (s == BluetoothProfile.STATE_CONNECTED) state.edit().putString("last", d.getAddress()).apply();
            } else if ("android.bluetooth.device.action.PAIRING_REQUEST".equals(a) && d != null && pairing.contains(d.getAddress())) {
                // the Y1 has no touch screen to answer the system's pairing dialog, so answer it here for devices paired from this screen
                int variant = i.getIntExtra("android.bluetooth.device.extra.PAIRING_VARIANT", -1);
                boolean answered = variant == 0 ? call(d, "setPin", (Object) PIN) // PAIRING_VARIANT_PIN
                        : (variant == 2 || variant == 3) && call(d, "setPairingConfirmation", true); // PASSKEY_CONFIRMATION, CONSENT
                if (answered && isOrderedBroadcast()) abortBroadcast();
            }
            changed();
        }
    };
}
