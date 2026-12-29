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
import androidx.annotation.Nullable;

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

    private static final Object LOCK = new Object();
    private static final long CACHE_MS = 4_000;
    private static State[] lastResult = null;
    private static long lastResultTime = 0;

    private static State[] copyOf(State[] src) {
        State[] out = {new State(), new State()};
        for (int i = 0; i < 2; i++) {
            out[i].connected = src[i].connected;
            out[i].percent = src[i].percent;
            out[i].charging = src[i].charging;
        }
        return out;
    }

    /**
     * Reads are one at a time, and a fresh result is reused for a few seconds, since several
     * widgets (and scrolling) ask often. A reading which fails once doesn't wipe out the last
     * good one: the controllers don't disappear just because one attempt didn't get through.
     * @return State of the left controller at index 0, and of the right one at index 1
     */
    @NonNull
    public static State[] read(Context context) {
        synchronized (LOCK) {
            final long now = System.currentTimeMillis();
            if (lastResult != null && now - lastResultTime < CACHE_MS) return copyOf(lastResult);

            State[] states = {new State(), new State()};
            boolean gotDump = false;
            try {
                gotDump = readRemoteService(context, states);
            } catch (Exception ignored) {}
            if (!gotDump) {
                try { readInputDevices(states); } catch (Exception ignored) {}
                try { readBluetooth(context, states); } catch (Exception ignored) {}
            }
            var cache = context.getSharedPreferences("controller_levels", Context.MODE_PRIVATE);
            for (int i = 0; i < states.length; i++) {
                State state = states[i];
                String key = "hand" + i;
                if (state.connected && state.percent >= 0 && state.percent <= 100) {
                    // Quest displays the minimum active reading as 1%.
                    state.percent = Math.max(1, state.percent);
                    cache.edit().putInt(key, state.percent).apply();
                } else {
                    state.connected = state.charging = false;
                    state.percent = cache.getInt(key, -1);
                }
            }
            lastResult = copyOf(states);
            lastResultTime = System.currentTimeMillis();
            return states;
        }
    }

    /** Pattern of a battery line in the OVRRemoteService dump: "Type: Left ... Battery: 40%" */
    private static final Pattern BATTERY_LINE =
            Pattern.compile("Type:\\s+(Left|Right).*?Battery:\\s+(\\d+)%", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXTERNAL_STATUS =
            Pattern.compile("ExternalStatus\\W+(\\w+)");
    private static final Pattern CHARGING =
            Pattern.compile("charging\\W+(true|1|yes)", Pattern.CASE_INSENSITIVE);

    private static volatile boolean permissionMissing = false;
    /** Which way of reading the dump worked last time, so it is tried first the next time */
    private static volatile int workingWay = 0;
    /** Why the dump couldn't be read, for diagnostics */
    @Nullable public static volatile String lastIssue = null;

    /** True if the headset's controller service couldn't be read for lack of the DUMP permission */
    public static boolean isPermissionMissing() {
        return permissionMissing;
    }

    private static boolean isDump(@Nullable String text) {
        return text != null && text.contains("Paired device");
    }

    /**
     * The Quest system service which knows the controllers is OVRRemoteService. Its dump lists
     * each paired controller with its battery. Reading a dump needs android.permission.DUMP,
     * which can only be granted over adb.
     * <p>
     * The service may be hidden from apps (hidden api, selinux), so there are three ways to read it:
     * the binder directly, the dumpsys tool, and as a last resort the local adb connection.
     */
    private static boolean readRemoteService(Context context, State[] states) {
        String dump = null;
        lastIssue = null;
        for (int i = 0; i < 3 && !isDump(dump); i++) {
            int way = (workingWay + i) % 3;
            try {
                if (way == 0) dump = dumpService("OVRRemoteService");
                else if (way == 1) dump = dumpViaShell("OVRRemoteService");
                else dump = AdbSetupHelper.shellOutput(context, "dumpsys OVRRemoteService");
                if (isDump(dump)) workingWay = way;
                else lastIssue = "way " + way + ": no controller data";
            } catch (Throwable t) {
                lastIssue = "way " + way + ": " + t.getClass().getSimpleName() + " " + t.getMessage();
            }
        }
        permissionMissing = !isDump(dump) && !AdbSetupHelper.isGranted(context);
        if (!isDump(dump)) return false;

        parseDump(dump, states);
        return BATTERY_LINE.matcher(dump).find() || EXTERNAL_STATUS.matcher(dump).find();
    }

    private static void parseDump(String dump, State[] states) {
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

    /**
     * Tries every source of controller battery on its own and says what each one returned.
     * For the settings screen, to see which source actually works. Blocks.
     */
    @NonNull
    public static String diagnose(Context context) {
        final StringBuilder out = new StringBuilder();
        out.append("DUMP: ").append(AdbSetupHelper.isGranted(context) ? "granted" : "NOT granted").append('\n');
        final String[] names = {"1. Binder (OVRRemoteService)", "2. dumpsys tool", "3. Local adb"};
        synchronized (LOCK) {
            for (int way = 0; way < 3; way++) {
                String result;
                try {
                    String dump = way == 0 ? dumpService("OVRRemoteService")
                            : way == 1 ? dumpViaShell("OVRRemoteService")
                            : AdbSetupHelper.shellOutput(context, "dumpsys OVRRemoteService");
                    if (isDump(dump)) {
                        State[] states = {new State(), new State()};
                        parseDump(dump, states);
                        result = "OK  L " + describe(states[LEFT]) + ", R " + describe(states[RIGHT]);
                    } else if (dump == null) result = "no access";
                    else result = "empty (" + dump.length() + " chars)";
                } catch (Throwable t) {
                    result = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                out.append(names[way]).append(": ").append(result).append('\n');
            }
            State[] input = {new State(), new State()};
            try {
                readInputDevices(input);
                out.append("4. Input devices: ").append(input[LEFT].connected || input[RIGHT].connected
                        ? "OK  L " + describe(input[LEFT]) + ", R " + describe(input[RIGHT]) : "none").append('\n');
            } catch (Throwable t) {
                out.append("4. Input devices: ").append(t.getClass().getSimpleName()).append('\n');
            }
            State[] bt = {new State(), new State()};
            try {
                readBluetooth(context, bt);
                out.append("5. Bluetooth: ").append(bt[LEFT].connected || bt[RIGHT].connected
                        ? "OK  L " + describe(bt[LEFT]) + ", R " + describe(bt[RIGHT]) : "none").append('\n');
            } catch (Throwable t) {
                out.append("5. Bluetooth: ").append(t.getClass().getSimpleName()).append('\n');
            }
        }
        out.append("Used now: way ").append(workingWay + 1);
        return out.toString();
    }

    private static String describe(State state) {
        return !state.connected ? "-" : state.percent < 0 ? "?" : state.percent + "%";
    }

    private static String dumpViaShell(String name) throws Exception {
        Process process = new ProcessBuilder("/system/bin/dumpsys", name).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) > 0)
                    synchronized (out) { out.append(new String(buffer, 0, count, StandardCharsets.UTF_8)); }
            } catch (Exception ignored) {}
        });
        reader.start();
        reader.join(4000);
        process.destroy();
        synchronized (out) { return out.toString(); }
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
                    synchronized (out) { out.append(new String(buffer, 0, count, StandardCharsets.UTF_8)); }
            } catch (Exception ignored) {}
        });
        reader.start();

        try {
            binder.dump(pipe[1].getFileDescriptor(), new String[0]);
        } finally {
            pipe[1].close();
            reader.join(3000);
        }
        synchronized (out) { return out.toString(); }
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
        if (percent >= 0 && percent <= 100 && (state.percent < 0 || percent > 0)) state.percent = percent;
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
