package app.ydj1000.screens;

import android.bluetooth.BluetoothDevice;

import java.util.ArrayList;
import java.util.List;

import app.ydj1000.Bt;
import app.ydj1000.Deck;
import app.ydj1000.ui.ListScreen;
import app.ydj1000.ui.Row;

/** One paired device: status, Connect or Disconnect, Forget (Centre twice). */
public final class BtDeviceScreen extends ListScreen implements Bt.Listener {
    private final Bt bt;
    private final BluetoothDevice dev;
    private boolean confirm;

    public BtDeviceScreen(Deck deck, BluetoothDevice dev) {
        super(deck);
        this.dev = dev;
        bt = Bt.get(deck.host.context());
    }

    @Override public String title() { return Bt.name(dev); }

    private boolean placed;

    /** Opens on Connect or Disconnect, not on the Status line above it. */
    @Override public void onShow() {
        bt.listen(this);
        super.onShow();
        if (!placed) { placed = true; select(1); }
    }

    @Override public void onHide() { bt.listen(null); }

    @Override public void btChanged() { refresh(); }

    @Override protected List<Row> build() {
        List<Row> rows = new ArrayList<>();
        if (dev.getBondState() != BluetoothDevice.BOND_BONDED) {
            rows.add(new Row.Message("Forgotten."));
            return rows;
        }
        rows.add(new Row.Field("Status", bt.stateText(dev)));
        if (bt.connected(dev)) rows.add(new Row.Action("Disconnect", null, Row.Action.NORMAL, () -> bt.disconnect(dev)));
        else if (bt.isConnecting(dev)) rows.add(new Row.Action("Disconnect", null, Row.Action.DISABLED, () -> {}));
        else rows.add(new Row.Action("Connect", null, Row.Action.NORMAL, () -> bt.connect(dev, () -> deck.toast("Couldn't connect, try again"))));
        rows.add(confirm
                ? new Row.Action("Press Centre again to forget", null, Row.Action.DANGER, () -> { bt.forget(dev); deck.back(); })
                : new Row.Action("Forget this device", null, Row.Action.DANGER, () -> { confirm = true; refresh(); }));
        return rows;
    }
}
