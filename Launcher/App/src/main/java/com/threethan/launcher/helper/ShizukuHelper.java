package com.threethan.launcher.helper;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.threethan.launchercore.Core;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import rikka.shizuku.Shizuku;

/**
 * Connection to Shizuku, which lends the launcher adb (shell) privileges.
 * <p>
 * It's used for one thing: reading the controller battery from the OVRRemoteService dump.
 * Once connected, the launcher grants itself the DUMP permission. That grant survives restarts
 * and updates of the launcher, so Shizuku is only needed once. If the headset doesn't let the
 * permission be granted, the dump is read through Shizuku each time instead.
 */
public abstract class ShizukuHelper {
    public static final String PACKAGE = "moe.shizuku.privileged.api";
    /** Page of the newest Shizuku release, the APK is listed there */
    public static final String DOWNLOAD_URL = "https://github.com/RikkaApps/Shizuku/releases/latest";
    private static final int REQUEST_CODE = 4712;

    public enum Status {
        NOT_INSTALLED,
        /** Installed, but the service hasn't been started (needs doing again after each reboot) */
        NOT_RUNNING,
        /** Running, but this app wasn't allowed to use it yet */
        NO_PERMISSION,
        READY
    }

    private static volatile IBinder service;
    private static volatile boolean binding = false;
    private static volatile boolean setupDone = false;
    private static volatile CountDownLatch connected = new CountDownLatch(1);

    public static boolean isInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @NonNull
    public static Status getStatus(Context context) {
        if (!isInstalled(context)) return Status.NOT_INSTALLED;
        try {
            if (Shizuku.isPreV11() || !Shizuku.pingBinder()) return Status.NOT_RUNNING;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED)
                return Status.NO_PERMISSION;
            return Status.READY;
        } catch (Throwable t) {
            return Status.NOT_RUNNING;
        }
    }

    /** Opens the Shizuku app, so that it can be started */
    public static boolean openShizuku(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(PACKAGE);
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens the page where Shizuku can be downloaded */
    public static void openDownload(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(DOWNLOAD_URL));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception ignored) {}
    }

    /** Asks the user to let the launcher use Shizuku. The callback gets whether it was allowed. */
    public static void requestPermission(@NonNull Consumer<Boolean> onResult) {
        try {
            Shizuku.OnRequestPermissionResultListener listener = new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQUEST_CODE) return;
                    Shizuku.removeRequestPermissionResultListener(this);
                    onResult.accept(grantResult == PackageManager.PERMISSION_GRANTED);
                }
            };
            Shizuku.addRequestPermissionResultListener(listener);
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable t) {
            onResult.accept(false);
        }
    }

    /**
     * Connects to Shizuku, and grants the launcher the DUMP permission through it.
     * Does nothing if Shizuku isn't ready. Runs in the background.
     * @param onDone Gets true if the controllers can be read afterwards. May be null.
     */
    public static void setup(Context context, @Nullable Consumer<Boolean> onDone) {
        final Context app = context.getApplicationContext();
        Core.EXECUTOR.execute(() -> {
            boolean ok = false;
            try {
                if (getStatus(app) == Status.READY && connect(app)) {
                    exec("pm grant " + app.getPackageName() + " android.permission.DUMP");
                    String dump = exec("dumpsys OVRRemoteService");
                    ok = dump != null && !dump.isEmpty() && !dump.contains("Permission Denial");
                    setupDone = true;
                }
            } catch (Throwable ignored) {}
            if (onDone != null) onDone.accept(ok);
        });
    }

    /** Sets up once per run of the launcher, if Shizuku is already allowed. Safe to call often. */
    public static void setupOnce(Context context) {
        if (setupDone || binding || service != null) return;
        if (getStatus(context) == Status.READY) setup(context, null);
    }

    /** True if commands can be run through Shizuku right now */
    public static boolean isConnected() {
        IBinder binder = service;
        return binder != null && binder.pingBinder();
    }

    private static boolean connect(Context context) throws InterruptedException {
        if (isConnected()) return true;
        if (!binding) {
            binding = true;
            connected = new CountDownLatch(1);
            try {
                Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                        new ComponentName(context.getPackageName(), ShizukuShellService.class.getName()))
                        .processNameSuffix("shell")
                        .daemon(false)
                        .version(1);
                Shizuku.bindUserService(args, new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder binder) {
                        service = binder;
                        binding = false;
                        connected.countDown();
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {
                        service = null;
                        binding = false;
                    }
                });
            } catch (Throwable t) {
                binding = false;
                return false;
            }
        }
        connected.await(6, TimeUnit.SECONDS);
        return isConnected();
    }

    /**
     * Runs a shell command with adb privileges and returns its output.
     * Blocks, so don't call it from the main thread. Returns null if Shizuku isn't connected.
     */
    @Nullable
    public static String exec(String command) {
        IBinder binder = service;
        if (binder == null) return null;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeString(command);
            binder.transact(ShizukuShellService.CODE_EXEC, data, reply, 0);
            reply.readException();
            return reply.readString();
        } catch (Exception e) {
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
