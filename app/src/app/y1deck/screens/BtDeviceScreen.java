package app.y1deck.screens;

import android.bluetooth.BluetoothDevice;

import java.util.ArrayList;
import java.util.List;

import app.y1deck.Bt;
import app.y1deck.Deck;
import app.y1deck.ui.ListScreen;
import app.y1deck.ui.Row;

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

    @Override public void onShow() { bt.listen(this); super.onShow(); }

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
        else rows.add(new Row.Action("Connect", null, Row.Action.NORMAL, () -> { if (!bt.connect(dev)) deck.toast("Couldn't connect, try again"); }));
        rows.add(confirm
                ? new Row.Action("Press Centre again to forget", null, Row.Action.DANGER, () -> { bt.forget(dev); deck.back(); })
                : new Row.Action("Forget this device", null, Row.Action.DANGER, () -> { confirm = true; refresh(); }));
        rows.add(new Row.Message("Forget it to pair it again from scratch, for example after resetting the earbuds."));
        return rows;
    }
}
