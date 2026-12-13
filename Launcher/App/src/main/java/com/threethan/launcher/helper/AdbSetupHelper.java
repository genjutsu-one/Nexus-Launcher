package com.threethan.launcher.helper;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.threethan.launcher.helper.adb.LocalAdbManager;

import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import io.github.muntashirakon.adb.AdbStream;

/**
 * Lets the launcher give itself the DUMP permission, which it needs to read controller batteries.
 * <p>
 * It pairs with the headset's own wireless debugging, the same way a computer would, and then
 * runs "pm grant" once. The permission stays after that, even through updates of the launcher.
 */
public abstract class AdbSetupHelper {
    private static final String TYPE_PAIRING = "_adb-tls-pairing._tcp";
    private static final String TYPE_CONNECT = "_adb-tls-connect._tcp";
    public static final String PERMISSION = "android.permission.DUMP";

    public static boolean isGranted(Context context) {
        return context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Opens the wireless debugging screen of the Android settings, or the closest thing to it */
    public static void openSettings(Context context) {
        final Intent[] attempts = {
                new Intent("android.settings.ADB_WIRELESS_SETTINGS"),
                new Intent().setClassName("com.android.settings",
                        "com.android.settings.Settings$AdbWirelessDebuggingActivity"),
                new Intent().setClassName("com.android.settings",
                        "com.android.settings.Settings$DevelopmentSettingsDashboardActivity"),
                new Intent("android.settings.APPLICATION_DEVELOPMENT_SETTINGS")
                        .setPackage("com.android.settings"),
                new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS)
        };
        for (Intent intent : attempts) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                return;
            } catch (Exception ignored) {}
        }
    }

    /** Result of looking for an adb service on this headset */
    public static class Found {
        public final String host;
        public final int port;

        Found(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    /** Keeps looking for the pairing service, which exists only while the pairing code is shown */
    public static class PairingWatcher {
        private final NsdManager nsd;
        private final Consumer<Found> onFound;
        private final Runnable onLost;
        private NsdManager.DiscoveryListener listener;
        private boolean resolving = false;

        public PairingWatcher(Context context, @NonNull Consumer<Found> onFound, @NonNull Runnable onLost) {
            this.nsd = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
            this.onFound = onFound;
            this.onLost = onLost;
        }

        public void start() {
            if (listener != null || nsd == null) return;
            listener = new NsdManager.DiscoveryListener() {
                @Override public void onStartDiscoveryFailed(String type, int code) {}
                @Override public void onStopDiscoveryFailed(String type, int code) {}
                @Override public void onDiscoveryStarted(String type) {}
                @Override public void onDiscoveryStopped(String type) {}

                @Override
                public void onServiceFound(NsdServiceInfo info) {
                    resolve(info, onFound);
                }

                @Override
                public void onServiceLost(NsdServiceInfo info) {
                    onLost.run();
                }
            };
            nsd.discoverServices(TYPE_PAIRING, NsdManager.PROTOCOL_DNS_SD, listener);
        }

        public void stop() {
            if (listener == null || nsd == null) return;
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (Exception ignored) {}
            listener = null;
        }

        @SuppressWarnings("deprecation")
        private synchronized void resolve(NsdServiceInfo info, Consumer<Found> callback) {
            if (resolving) return;
            resolving = true;
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    resolving = false;
                }

                @Override
                public void onServiceResolved(NsdServiceInfo serviceInfo) {
                    resolving = false;
                    if (serviceInfo.getHost() == null) return;
                    callback.accept(new Found(serviceInfo.getHost().getHostAddress(), serviceInfo.getPort()));
                }
            });
        }
    }

    /** Waits for the connect service, whose port changes each time wireless debugging is switched on */
    @Nullable
    @SuppressWarnings("deprecation")
    private static Found findConnectService(Context context, long timeoutMs) throws InterruptedException {
        final NsdManager nsd = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return null;
        final CountDownLatch latch = new CountDownLatch(1);
        final Found[] result = new Found[1];
        final boolean[] resolving = {false};

        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String type, int code) {}
            @Override public void onStopDiscoveryFailed(String type, int code) {}
            @Override public void onDiscoveryStarted(String type) {}
            @Override public void onDiscoveryStopped(String type) {}
            @Override public void onServiceLost(NsdServiceInfo info) {}

            @Override
            public void onServiceFound(NsdServiceInfo info) {
                synchronized (resolving) {
                    if (resolving[0]) return;
                    resolving[0] = true;
                }
                nsd.resolveService(info, new NsdManager.ResolveListener() {
                    @Override
                    public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                        synchronized (resolving) { resolving[0] = false; }
                    }

                    @Override
                    public void onServiceResolved(NsdServiceInfo serviceInfo) {
                        if (serviceInfo.getHost() != null) {
                            result[0] = new Found(serviceInfo.getHost().getHostAddress(), serviceInfo.getPort());
                            latch.countDown();
                        }
                    }
                });
            }
        };
        nsd.discoverServices(TYPE_CONNECT, NsdManager.PROTOCOL_DNS_SD, listener);
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } finally {
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (Exception ignored) {}
        }
        return result[0];
    }

    /** The adb service is always reached over loopback, which also works while a VPN is on */
    private static final String LOCAL_HOST = "127.0.0.1";
    /** What went wrong last time, for showing under the error message */
    @Nullable public static volatile String lastError = null;

    public enum Result {
        DONE,
        /** The code was wrong, or the pairing window was closed */
        PAIR_FAILED,
        /** Paired, but the debugging connection could not be opened */
        CONNECT_FAILED,
        /** Connected, but the system refused to grant the permission */
        GRANT_FAILED
    }

    /**
     * Pairs with the entered code, connects, and grants DUMP. Blocks, so call it from a thread.
     */
    @NonNull
    public static Result pairAndGrant(Context context, Found pairing, String code) {
        final Context app = context.getApplicationContext();
        LocalAdbManager manager;
        try {
            lastError = null;
            manager = LocalAdbManager.getInstance(app);
            if (!manager.pair(LOCAL_HOST, pairing.port, code)) {
                lastError = "pair() returned false";
                return Result.PAIR_FAILED;
            }
        } catch (Throwable t) {
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return Result.PAIR_FAILED;
        }

        try {
            Found connect = findConnectService(app, 10_000);
            if (connect == null) {
                lastError = "connect service not found";
                return Result.CONNECT_FAILED;
            }
            if (!manager.connect(LOCAL_HOST, connect.port)) {
                lastError = "connect() returned false";
                return Result.CONNECT_FAILED;
            }

            runShell(manager, "pm grant " + app.getPackageName() + " " + PERMISSION);
            return isGranted(app) ? Result.DONE : Result.GRANT_FAILED;
        } catch (Throwable t) {
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return isGranted(app) ? Result.DONE : Result.CONNECT_FAILED;
        } finally {
            try {
                manager.disconnect();
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Runs a shell command over the local adb connection (needs wireless debugging to be on
     * and the launcher to be paired already). Returns null if there is no connection.
     */
    @Nullable
    public static String shellOutput(Context context, String command) throws Exception {
        final Context app = context.getApplicationContext();
        if (!isGranted(app)) return null;
        Found connect = findConnectService(app, 2_500);
        if (connect == null) return null;
        LocalAdbManager manager = LocalAdbManager.getInstance(app);
        try {
            if (!manager.connect(LOCAL_HOST, connect.port)) return null;
            StringBuilder out = new StringBuilder();
            try (AdbStream stream = manager.openStream("shell:" + command);
                 InputStream in = stream.openInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) >= 0)
                    out.append(new String(buffer, 0, count, java.nio.charset.StandardCharsets.UTF_8));
            }
            return out.toString();
        } finally {
            try {
                manager.disconnect();
            } catch (Throwable ignored) {}
        }
    }

    private static void runShell(LocalAdbManager manager, String command) throws Exception {
        try (AdbStream stream = manager.openStream("shell:" + command);
             InputStream in = stream.openInputStream()) {
            byte[] buffer = new byte[1024];
            while (in.read(buffer) >= 0) { /* wait until the command is finished */ }
        }
    }
}
