package com.threethan.launcher.activity.dialog;

import android.view.View;
import android.view.ViewGroup;


import com.threethan.launcher.BuildConfig;
import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.sync.SyncCoordinator;
import com.threethan.launcher.helper.AppExt;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launcher.helper.VariantHelper;

/**
 * Dialog for managing different app variants.
 */
public class VariantManagerDialog {
    private final LauncherActivity a;
    /**
     * Constructs a new VariantManagerDialog.
     * @param context The LauncherActivity context.
     */
    public VariantManagerDialog(LauncherActivity context) {
        a = context;
    }

    void bind(View d) {
        d.findViewById(R.id.exitButton).setVisibility(View.GONE);
        setupVariantSection(d.findViewById(R.id.variantMetastore), VariantHelper.VARIANT_METASTORE);
        setupVariantSection(d.findViewById(R.id.variantPlaystore), VariantHelper.VARIANT_PLAYSTORE);
        setupVariantSection(d.findViewById(R.id.variantSideload), VariantHelper.VARIANT_SIDELOAD);

    }

    /**
     * Sets up a variant section in the dialog.
     * @param view        The root view of the variant section.
     * @param packageName The package name of the variant to check.
     */
    public void setupVariantSection(ViewGroup view, String packageName) {
        boolean isInstalled = AppExt.packageExists(packageName);
        if (isInstalled) {
            view.setVisibility(View.VISIBLE);

            ViewGroup buttons = view.findViewById(R.id.variantButtons);

            if (BuildConfig.APPLICATION_ID.equals(packageName)) {
                buttons.setVisibility(View.GONE);
                view.findViewById(R.id.variantCurrent).setVisibility(View.VISIBLE);
            }

            buttons.findViewById(R.id.variantInfo).setOnClickListener(v -> AppExt.openInfo(a, packageName));
            buttons.findViewById(R.id.variantLaunch).setOnClickListener(v -> LaunchExt.launchApp(a, AppExt.infoFor(packageName)));

            buttons.findViewById(R.id.variantTransfer).setOnClickListener(v ->
                    SyncCoordinator.transferSettingsTo(a, packageName)
            );
        } else {
            view.setVisibility(View.GONE);
        }
    }
}
