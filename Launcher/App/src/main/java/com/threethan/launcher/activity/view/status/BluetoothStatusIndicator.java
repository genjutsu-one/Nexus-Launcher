package com.threethan.launcher.activity.view.status;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.AttributeSet;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import com.threethan.launcher.R;

/** Reflects radio power, without scanning or enumerating paired devices. */
public final class BluetoothStatusIndicator extends ImageView implements StatusAdaptableView {
    private boolean allowed;
    private boolean listening;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            update();
        }
    };

    public BluetoothStatusIndicator(Context context, AttributeSet attrs) {
        super(context, attrs);
        setImageResource(R.drawable.ic_status_bluetooth);
    }

    @Override public void setDarkMode(boolean dark) {
        setColorFilter(dark ? 0xFFFFFFFF : 0xFF000000);
    }

    public void setAllowed(boolean value) {
        allowed = value;
        update();
    }

    private void update() {
        boolean enabled = false;
        if (allowed) {
            BluetoothManager manager = getContext().getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            try {
                enabled = adapter != null && adapter.isEnabled();
            } catch (SecurityException ignored) {
                // Some headset builds restrict access to radio state.
            }
        }
        setVisibility(enabled ? VISIBLE : GONE);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            ContextCompat.registerReceiver(getContext(), changes,
                    new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED);
            listening = true;
        } catch (SecurityException ignored) {}
        update();
    }

    @Override protected void onDetachedFromWindow() {
        if (listening) getContext().unregisterReceiver(changes);
        listening = false;
        super.onDetachedFromWindow();
    }
}
