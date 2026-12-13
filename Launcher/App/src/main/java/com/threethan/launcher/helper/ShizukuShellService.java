package com.threethan.launcher.helper;

import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Tiny service which Shizuku starts in its own process, with shell (adb) privileges.
 * It does one thing: run a shell command and hand the output back.
 * <p>
 * It is a plain Binder with a single transaction, so no AIDL is needed.
 */
public class ShizukuShellService extends Binder {
    /** Transaction: reads a command, replies with its output */
    public static final int CODE_EXEC = 1;
    /** Transaction Shizuku sends when the service should stop */
    private static final int CODE_DESTROY = 16777115;
    private static final int MAX_OUTPUT = 256 * 1024;

    public ShizukuShellService() {}

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == CODE_DESTROY) {
            System.exit(0);
            return true;
        }
        if (code == CODE_EXEC) {
            String output = run(data.readString());
            if (reply != null) {
                reply.writeNoException();
                reply.writeString(output);
            }
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    private static String run(String command) {
        if (command == null) return "";
        try {
            Process process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) > 0 && out.length() < MAX_OUTPUT)
                    out.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
            }
            process.waitFor();
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
