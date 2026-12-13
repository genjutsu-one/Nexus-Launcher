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
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.view.InputDevice;

import androidx.annotation.NonNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading of hand controller battery levels.
 * <p>
 * Android has no public "controller battery" API. On Quest the levels live in the OVRRemoteService
 * system service, which is read through its dump (needs the DUMP permission, granted once over adb).
 * Input devices and bluetooth devices which report a battery are used as fallbacks.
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
            ShizukuHelper.setupOnce(context);
        } catch (Throwable ignored) {}
        try {
            readRemoteService(states);
        } catch (Exception ignored) {}
        try {
            readInputDevices(states);
        } catch (Exception ignored) {}
        try {
            readBluetooth(context, states);
        } catch (Exception ignored) {}
        return states;
    }

    /** Pattern of a battery line in the OVRRemoteService dump: "Type: Left ... Battery: 40%" */
    private static final Pattern BATTERY_LINE =
            Pattern.compile("Type:\\s+(Left|Right).*?Battery:\\s+(\\d+)%", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXTERNAL_STATUS =
            Pattern.compile("ExternalStatus\\W+(\\w+)");
    private static final Pattern CHARGING =
            Pattern.compile("charging\\W+(true|1|yes)", Pattern.CASE_INSENSITIVE);

    private static volatile boolean dumpDenied = false;

    /** True if the headset's controller service couldn't be read for lack of the DUMP permission */
    public static boolean isPermissionMissing() {
        return dumpDenied;
    }

    /**
     * The Quest system service which knows the controllers is OVRRemoteService. Its dump lists
     * each paired controller with its battery. Reading a dump needs android.permission.DUMP,
     * which can only be granted over adb.
     */
    private static void readRemoteService(State[] states) throws Exception {
        String dump;
        try {
            dump = dumpService("OVRRemoteService");
        } catch (ReflectiveOperationException e) {
            dump = dumpViaShell("OVRRemoteService"); // Hidden api blocked: ask the dumpsys tool instead
        }
        if (dump == null && ShizukuHelper.isConnected()) {
            // No DUMP permission, but Shizuku is there: let it read the dump instead
            dump = ShizukuHelper.exec("dumpsys OVRRemoteService");
            if (dump != null && !dump.isEmpty()) dumpDenied = false;
        }
        if (dump == null) return;

        for (String line : dump.split("\\r?\\n")) {
            Matcher battery = BATTERY_LINE.matcher(line);
            if (!battery.find()) continue;

            Matcher status = EXTERNAL_STATUS.matcher(line);
            // A controller that is switched off is not "empty", just unavailable
            if (status.find() && !status.group(1).toUpperCase(Locale.ROOT).startsWith("CONNECTED")) continue;

            int percent = Integer.parseInt(battery.group(2));
            if (percent < 0 || percent > 100) continue;
            State state = states[battery.group(1).equalsIgnoreCase("Left") ? LEFT : RIGHT];
            state.connected = true;
            state.percent = percent;
            state.charging = CHARGING.matcher(line).find();
        }
    }

    private static String dumpViaShell(String name) throws Exception {
        Process process = new ProcessBuilder("dumpsys", name).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) > 0)
                    out.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
        });
        reader.start();
        reader.join(3000);
        process.destroy();
        String text = out.toString();
        dumpDenied = text.contains("Permission Denial") || text.contains("DUMP");
        return dumpDenied ? null : text;
    }

    /** Runs "dumpsys name" from inside the app. Returns null if it isn't available. */
    @SuppressLint("PrivateApi")
    private static String dumpService(String name) throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, name);
        if (binder == null) return null;

        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0])) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) > 0)
                    out.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
        });
        reader.start();

        try {
            binder.dump(pipe[1].getFileDescriptor(), new String[0]);
            dumpDenied = false;
        } catch (SecurityException e) {
            dumpDenied = true;
            return null;
        } finally {
            pipe[1].close();
            reader.join(3000);
        }
        return out.toString();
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
