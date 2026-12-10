package app.y1deck;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The Y1's Bluetooth for earbuds and speakers: on/off, paired devices, searching, pairing and
 * the A2DP connection. Pairing, connecting and forgetting are platform calls that Android 4.2
 * hides (public only from API 19 or never), so they are reached through reflection; they need
 * only the BLUETOOTH_ADMIN permission there, no root.
 */
public final class Bt {
    public interface Listener { void btChanged(); }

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
    private Listener listener;
    private final List<BluetoothDevice> found = new ArrayList<BluetoothDevice>();
    private final List<String> pairing = new ArrayList<String>();
    /** The device we asked to connect, until it connects or fails. */
    private String connecting;

    private Bt(Context ctx) {
        this.ctx = ctx;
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
        f.addAction("android.bluetooth.device.action.PAIRING_REQUEST"); // BluetoothDevice.ACTION_PAIRING_REQUEST, hidden on 17
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        ctx.registerReceiver(receiver, f);
        connectProxy();
    }

    private void connectProxy() {
        if (adapter == null || a2dp != null || !adapter.isEnabled()) return;
        adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { a2dp = (BluetoothA2dp) proxy; changed(); }
            @Override public void onServiceDisconnected(int profile) { a2dp = null; changed(); }
        }, BluetoothProfile.A2DP);
    }

    public void listen(Listener l) { listener = l; }

    private void changed() { if (listener != null) listener.btChanged(); }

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
        if (!on()) return switching() ? "Turning on…" : "Off";
        BluetoothDevice d = current();
        return d != null ? "Connected to " + name(d) : "On, nothing connected";
    }

    /** "Connected", "Connecting…" or "Not connected". */
    public String stateText(BluetoothDevice d) {
        return connected(d) ? "Connected" : isConnecting(d) ? "Connecting…" : "Not connected";
    }

    /** Connects the device for music; the one connected before is let go, as A2DP plays to one at a time. */
    public boolean connect(BluetoothDevice d) {
        if (a2dp == null) { connectProxy(); return false; }
        if (adapter.isDiscovering()) adapter.cancelDiscovery(); // searching slows connecting down
        for (BluetoothDevice o : a2dp.getConnectedDevices()) if (!o.equals(d)) call(a2dp, "disconnect", o);
        connecting = d.getAddress();
        boolean ok = call(a2dp, "connect", d);
        if (!ok) connecting = null;
        changed();
        return ok;
    }

    public boolean disconnect(BluetoothDevice d) {
        if (a2dp == null) return false;
        boolean ok = call(a2dp, "disconnect", d);
        changed();
        return ok;
    }

    public boolean pair(BluetoothDevice d) {
        if (adapter.isDiscovering()) adapter.cancelDiscovery();
        pairing.add(d.getAddress());
        boolean ok = call(d, "createBond");
        if (!ok) pairing.remove(d.getAddress());
        changed();
        return ok;
    }

    public boolean forget(BluetoothDevice d) {
        disconnect(d);
        boolean ok = call(d, "removeBond");
        changed();
        return ok;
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
            android.util.Log.w("Y1Deck", "Bluetooth " + method + " failed", e);
            return false;
        }
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
                int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                if (s == BluetoothAdapter.STATE_ON) connectProxy();
                if (s == BluetoothAdapter.STATE_OFF) { found.clear(); pairing.clear(); connecting = null; }
            } else if (BluetoothDevice.ACTION_FOUND.equals(a) && d != null) {
                if (!found.contains(d)) found.add(d);
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a) && d != null) {
                int s = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                if (s == BluetoothDevice.BOND_BONDED && pairing.remove(d.getAddress())) connect(d); // paired here: play to it straight away
                else if (s == BluetoothDevice.BOND_NONE) pairing.remove(d.getAddress());
            } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(a) && d != null) {
                int s = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (d.getAddress().equals(connecting) && (s == BluetoothProfile.STATE_CONNECTED || s == BluetoothProfile.STATE_DISCONNECTED)) connecting = null;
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
