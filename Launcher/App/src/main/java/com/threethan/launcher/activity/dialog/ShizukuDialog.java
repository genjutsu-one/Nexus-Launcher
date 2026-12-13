package com.threethan.launcher.activity.dialog;

import android.widget.TextView;

import androidx.annotation.Nullable;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.helper.ShizukuHelper;
import com.threethan.launchercore.util.LcDialog;

import android.app.AlertDialog;
import android.view.View;

/**
 * Explains how to get the controller battery working, which needs Shizuku.
 * Without Shizuku installed it offers the download, with it only a short instruction.
 */
public class ShizukuDialog extends LcDialog<LauncherActivity> {
    public ShizukuDialog(LauncherActivity activity) {
        super(activity, R.layout.dialog_shizuku);
    }

    /**
     * Shows the dialog when there is something to tell: always while Shizuku is missing,
     * and once after it was installed. Does nothing otherwise.
     */
    public static void showIfNeeded(LauncherActivity activity) {
        if (ShizukuHelper.isInstalled(activity)) {
            boolean shown = activity.getDataStoreEditor().getBoolean(
                    Settings.KEY_SHIZUKU_HINT_SHOWN, Settings.DEFAULT_SHIZUKU_HINT_SHOWN);
            if (shown) return;
            activity.getDataStoreEditor().putBoolean(Settings.KEY_SHIZUKU_HINT_SHOWN, true);
        }
        new ShizukuDialog(activity).show();
    }

    @Nullable
    @Override
    public AlertDialog show() {
        AlertDialog dialog = super.show();
        if (dialog == null) return null;
        SettingsDialog.applyModernWindow(dialog);

        final boolean installed = ShizukuHelper.isInstalled(a);
        ((TextView) dialog.findViewById(R.id.shizukuTitle)).setText(
                installed ? R.string.shizuku_title_ready : R.string.shizuku_title_missing);
        ((TextView) dialog.findViewById(R.id.shizukuText)).setText(
                installed ? R.string.shizuku_text_ready : R.string.shizuku_text_missing);

        TextView primary = dialog.findViewById(R.id.shizukuPrimary);
        primary.setText(installed ? R.string.shizuku_open : R.string.shizuku_download);
        primary.setOnClickListener(v -> {
            if (installed) ShizukuHelper.openShizuku(a);
            else ShizukuHelper.openDownload(a);
            dialog.dismiss();
        });
        View close = dialog.findViewById(R.id.shizukuClose);
        close.setOnClickListener(v -> dialog.dismiss());
        primary.post(primary::requestFocus);
        return dialog;
    }
}
