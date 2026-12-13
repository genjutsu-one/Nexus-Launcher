package com.threethan.launcher.activity.dialog;

import android.app.AlertDialog;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.helper.AdbSetupHelper;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.util.LcDialog;

/**
 * Walks through the one-time setup which lets the launcher read the controller batteries:
 * switch on wireless debugging, open the pairing window, enter the code shown there.
 * The launcher notices the pairing window by itself, so no notification is needed.
 */
public class AdbSetupDialog extends LcDialog<LauncherActivity> {
    private AdbSetupHelper.PairingWatcher watcher;
    private AdbSetupHelper.Found found;
    private boolean working = false;

    public AdbSetupDialog(LauncherActivity activity) {
        super(activity, R.layout.dialog_adb_setup);
    }

    /** Shows the setup once when the controller widget is picked, unless it's already done */
    public static void showIfNeeded(LauncherActivity activity) {
        if (AdbSetupHelper.isGranted(activity)) return;
        if (activity.getDataStoreEditor().getBoolean(
                Settings.KEY_ADB_HINT_SHOWN, Settings.DEFAULT_ADB_HINT_SHOWN)) return;
        activity.getDataStoreEditor().putBoolean(Settings.KEY_ADB_HINT_SHOWN, true);
        new AdbSetupDialog(activity).show();
    }

    @Nullable
    @Override
    public AlertDialog show() {
        AlertDialog dialog = super.show();
        if (dialog == null) return null;
        SettingsDialog.applyModernWindow(dialog);

        final TextView status = dialog.findViewById(R.id.adbStatus);
        final EditText code = dialog.findViewById(R.id.adbCode);
        final View connect = dialog.findViewById(R.id.adbConnect);

        dialog.findViewById(R.id.adbOpenSettings).setOnClickListener(v -> AdbSetupHelper.openSettings(a));
        dialog.findViewById(R.id.adbClose).setOnClickListener(v -> dialog.dismiss());

        watcher = new AdbSetupHelper.PairingWatcher(a, result -> a.runOnUiThread(() -> {
            if (working) return;
            found = result;
            status.setText(a.getString(R.string.adb_status_found, result.host + ":" + result.port));
            code.setVisibility(View.VISIBLE);
            connect.setVisibility(View.VISIBLE);
            code.requestFocus();
        }), () -> a.runOnUiThread(() -> {
            if (working) return;
            found = null;
            status.setText(R.string.adb_status_searching);
            code.setVisibility(View.GONE);
            connect.setVisibility(View.GONE);
        }));
        watcher.start();
        dialog.setOnDismissListener(d -> watcher.stop());

        connect.setOnClickListener(v -> {
            String entered = code.getText().toString().trim();
            if (found == null || working || TextUtils.isEmpty(entered)) return;
            working = true;
            connect.setEnabled(false);
            status.setText(R.string.adb_status_working);
            final AdbSetupHelper.Found target = found;
            Core.EXECUTOR.execute(() -> {
                AdbSetupHelper.Result result = AdbSetupHelper.pairAndGrant(a, target, entered);
                a.runOnUiThread(() -> {
                    working = false;
                    connect.setEnabled(true);
                    switch (result) {
                        case DONE -> {
                            LcDialog.toast(a.getString(R.string.adb_status_done));
                            a.refreshWidgetData();
                            dialog.dismiss();
                        }
                        case PAIR_FAILED -> status.setText(withDetail(R.string.adb_status_pair_failed));
                        case CONNECT_FAILED -> status.setText(withDetail(R.string.adb_status_connect_failed));
                        case GRANT_FAILED -> status.setText(withDetail(R.string.adb_status_grant_failed));
                    }
                    code.setText("");
                });
            });
        });
        return dialog;
    }

    /** The message, followed by the technical reason if there is one */
    private String withDetail(int messageRes) {
        final String detail = AdbSetupHelper.lastError;
        return detail == null ? a.getString(messageRes) : a.getString(messageRes) + "\n(" + detail + ")";
    }
}
