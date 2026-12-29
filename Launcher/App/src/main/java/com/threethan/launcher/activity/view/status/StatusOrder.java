package com.threethan.launcher.activity.view.status;

import android.view.View;
import android.widget.LinearLayout;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.support.DataStoreEditor;
import com.threethan.launcher.data.Settings;
import com.threethan.launchercore.util.Platform;

import java.util.ArrayList;
import java.util.List;

/** Stable names are saved instead of Android resource IDs, which change between builds. */
public enum StatusOrder {
    CLOCK(R.id.textClock, "KEY_SHOW_CLOCK", true),
    WIFI(R.id.statusWifi, "KEY_SHOW_WIFI", true),
    VPN(R.id.vpnIndicator, Settings.KEY_SHOW_VPN, Settings.DEFAULT_SHOW_VPN),
    BLUETOOTH(R.id.statusBluetooth, "KEY_SHOW_BLUETOOTH", false),
    BATTERY(R.id.statusBattery, "KEY_SHOW_BATTERY", true);

    public static final String KEY = "KEY_STATUS_ORDER";
    private final int id;
    public final String key;
    public final boolean defaultOn;

    StatusOrder(int id, String key, boolean defaultOn) {
        this.id = id;
        this.key = key;
        this.defaultOn = defaultOn;
    }

    public static List<StatusOrder> load(DataStoreEditor store) {
        List<StatusOrder> order = new ArrayList<>();
        for (String token : store.getString(KEY, "").split(",")) {
            for (StatusOrder item : values())
                if (item.name().equals(token) && !order.contains(item)) order.add(item);
        }
        for (StatusOrder item : values()) if (!order.contains(item)) order.add(item);
        return order;
    }

    public static void apply(LinearLayout row, DataStoreEditor store) {
        List<StatusOrder> order = load(store);
        for (int i = 0; i < order.size(); i++) {
            StatusOrder item = order.get(i);
            View icon = row.findViewById(item.id);
            if (row.indexOfChild(icon) != i) {
                row.removeView(icon);
                row.addView(icon, i);
            }
            boolean on = store.getBoolean(item.key, item.defaultOn);
            if (icon instanceof VpnStatusIndicator vpn) vpn.setAllowed(on);
            else if (icon instanceof BluetoothStatusIndicator bluetooth) bluetooth.setAllowed(on);
            else if (item == WIFI && (Platform.isPhone() || Platform.isTv())) icon.setVisibility(View.GONE);
            else icon.setVisibility(on ? View.VISIBLE : View.GONE);
        }
    }
}
