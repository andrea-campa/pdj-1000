package app.ydj1000.screens;

import android.bluetooth.BluetoothDevice;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Bt;
import app.ydj1000.Deck;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/**
 * Home → Bluetooth (also in Settings): on/off, paired devices, and searching for and pairing new
 * earbuds. Rows follow the Y1's Bluetooth as it changes.
 */
public final class BluetoothScreen extends ListScreen implements Bt.Listener {
    private final Bt bt;

    public BluetoothScreen(Deck deck) {
        super(deck);
        bt = Bt.get(deck.host.context());
    }

    @Override public String title() { return "Bluetooth"; }

    @Override public void onShow() { bt.listen(this); super.onShow(); }

    @Override public void onHide() { bt.listen(null); }

    @Override public void btChanged() { refresh(); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (!bt.available()) {
            rows.add(new Row.Message("This player has no Bluetooth."));
            return rows;
        }
        boolean on = bt.on();
        rows.add(new Row.Toggle(bt.switching() ? (on ? "Turning off…" : "Turning on…") : "Bluetooth", on, () -> { if (!bt.switching()) bt.setOn(!bt.on()); }));
        if (!on) {
            rows.add(new Row.Message("Turn Bluetooth on to pair earbuds."));
            return rows;
        }
        rows.add(new Row.Section("Your devices"));
        List<BluetoothDevice> paired = bt.paired();
        if (paired.isEmpty()) rows.add(new Row.Message("Nothing paired yet."));
        for (BluetoothDevice d : paired)
            rows.add(new Row.Nav("bt", Bt.name(d), bt.stateText(d), null, () -> deck.push(new BtDeviceScreen(deck, d))));
        rows.add(new Row.Section("Pair new device"));
        boolean searching = bt.searching();
        List<BluetoothDevice> found = bt.found();
        rows.add(new Row.Action(searching ? "Searching…" : found.isEmpty() ? "Search for devices" : "Search again", null,
                searching ? Row.Action.DISABLED : Row.Action.NORMAL, () -> { if (!bt.searching()) bt.search(); }));
        for (BluetoothDevice d : found) {
            boolean busy = bt.isPairing(d);
            rows.add(new Row.Nav("bt", Bt.name(d), busy ? "Pairing…" : "Centre to pair", null, () -> {
                if (!bt.isPairing(d)) bt.pair(d, () -> deck.toast("Couldn't pair " + Bt.name(d)));
            }));
        }
        if (searching && found.isEmpty()) rows.add(new Row.Message("Looking for devices nearby…"));
        if (!searching && found.isEmpty()) rows.add(new Row.Message("Put the earbuds in pairing mode first, then search."));
        return rows;
    }
}
