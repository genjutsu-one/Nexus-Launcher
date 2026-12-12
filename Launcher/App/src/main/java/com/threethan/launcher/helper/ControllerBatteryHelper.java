package com.threethan.launcher.helper;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.BatteryState;
import android.hardware.input.InputManager;
import android.os.Build;
import android.view.InputDevice;

import androidx.annotation.NonNull;

import java.util.Locale;
import java.util.Set;

/**
 * Best-effort reading of hand controller battery levels.
 * <p>
 * Android has no public "controller battery" API, so two sources are tried: input devices that
 * report a battery (Android 12+), and bluetooth devices that report one (hidden getter, needs the
 * bluetooth permission). If the headset doesn't share the level with apps, the state stays unknown.
 */
public abstract class ControllerBatteryHelper {
    public static final int LEFT = 0;
    public static final int RIGHT = 1;

    public static class State {
        public boolean connected = false;
        /** 0-100, or -1 if the controller doesn't report it */
        public int percent = -1;
        public boolean charging = false;
    }

    /** @return State of the left controller at index 0, and of the right one at index 1 */
    @NonNull
    public static State[] read(Context context) {
        State[] states = {new State(), new State()};
        try {
            readInputDevices(states);
        } catch (Exception ignored) {}
        try {
            readBluetooth(context, states);
        } catch (Exception ignored) {}
        return states;
    }

    private static boolean looksLikeController(String name, int sources) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("keyboard") || n.contains("mouse") || n.contains("headset")
                || n.contains("buds") || n.contains("earphone")) return false;
        boolean gamepad = (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        return gamepad || n.contains("controller") || n.contains("touch") || n.contains("joy-con");
    }

    /** Which hand a device name belongs to, or -1 if it doesn't say */
    private static int sideOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("left") || n.contains("(l)") || n.endsWith(" l") || n.contains("-l")) return LEFT;
        if (n.contains("right") || n.contains("(r)") || n.endsWith(" r") || n.contains("-r")) return RIGHT;
        return -1;
    }

    /** Puts a reading into the slot for its hand, or the first free slot if the hand is unknown */
    private static void assign(State[] states, String name, boolean charging, int percent) {
        int side = sideOf(name);
        if (side < 0) side = !states[LEFT].connected ? LEFT : RIGHT;
        State state = states[side];
        state.connected = true;
        if (percent >= 0) state.percent = percent;
        state.charging = charging;
    }

    private static void readInputDevices(State[] states) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || device.isVirtual()) continue;
            if (!looksLikeController(device.getName(), device.getSources())) continue;

            BatteryState battery = device.getBatteryState();
            int percent = -1;
            boolean charging = false;
            if (battery.isPresent()) {
                float capacity = battery.getCapacity();
                if (!Float.isNaN(capacity)) percent = Math.round(capacity * 100);
                charging = battery.getStatus() == BatteryState.STATUS_CHARGING;
            }
            assign(states, device.getName(), charging, percent);
        }
    }

    @SuppressLint({"MissingPermission", "PrivateApi"})
    private static void readBluetooth(Context context, State[] states) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.checkSelfPermission(
                android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            return;

        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) return;

        Set<BluetoothDevice> devices = adapter.getBondedDevices();
        for (BluetoothDevice device : devices) {
            String name = device.getName();
            if (name == null || !looksLikeController(name, 0)) continue;

            boolean connected = (boolean) BluetoothDevice.class.getMethod("isConnected").invoke(device);
            if (!connected) continue;

            int percent = (int) BluetoothDevice.class.getMethod("getBatteryLevel").invoke(device);
            assign(states, name, false, percent);
        }
    }

    /**
     * Calls the runnable when controllers are plugged in, removed or change.
     * Battery levels themselves don't send events, so callers should also poll.
     * @return A runnable which stops listening
     */
    public static Runnable listen(Context context, Runnable onChange) {
        InputManager inputManager = (InputManager) context.getSystemService(Context.INPUT_SERVICE);
        if (inputManager == null) return () -> {};
        InputManager.InputDeviceListener listener = new InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int deviceId) { onChange.run(); }
            @Override public void onInputDeviceRemoved(int deviceId) { onChange.run(); }
            @Override public void onInputDeviceChanged(int deviceId) { onChange.run(); }
        };
        inputManager.registerInputDeviceListener(listener, null);
        return () -> inputManager.unregisterInputDeviceListener(listener);
    }
}
