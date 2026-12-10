package app.pdj1000helper;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Pairing and connecting for PDJ-1000. Android 4.2 writes a device's priority into the secure settings on the
 * way, in the caller's name, so only an app that may write those gets through. The calls are hidden from the SDK.
 */
final class BtCalls {
    private static final String TAG = "PDJ1000Helper";
    private static BluetoothA2dp a2dp;

    private BtCalls() {}

    /** what: "createBond", "removeBond", "connect" or "disconnect". Not on the main thread, which brings the music profile. */
    static synchronized boolean run(Context ctx, String what, String address) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled() || !BluetoothAdapter.checkBluetoothAddress(address)) return false;
        BluetoothDevice d = adapter.getRemoteDevice(address);
        try {
            Object r;
            switch (what) {
                case "createBond":
                case "removeBond":
                    r = BluetoothDevice.class.getMethod(what).invoke(d);
                    break;
                case "connect":
                case "disconnect":
                    BluetoothA2dp music = profile(ctx, adapter);
                    if (music == null) return false;
                    r = BluetoothA2dp.class.getMethod(what, BluetoothDevice.class).invoke(music, d);
                    break;
                default:
                    return false;
            }
            return Boolean.TRUE.equals(r);
        } catch (Exception e) {
            Log.w(TAG, "Bluetooth " + what + " failed", e);
            return false;
        }
    }

    private static BluetoothA2dp profile(Context ctx, BluetoothAdapter adapter) throws InterruptedException {
        if (a2dp != null) return a2dp;
        CountDownLatch there = new CountDownLatch(1);
        BluetoothA2dp[] got = new BluetoothA2dp[1];
        adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { got[0] = (BluetoothA2dp) proxy; there.countDown(); }
            @Override public void onServiceDisconnected(int profile) { a2dp = null; }
        }, BluetoothProfile.A2DP);
        there.await(4, TimeUnit.SECONDS);
        return a2dp = got[0];
    }
}
