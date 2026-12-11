package com.threethan.launcher.activity.dialog;

import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.support.SettingsManager;
import com.threethan.launcher.helper.AppExt;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.lib.StringLib;
import com.threethan.launchercore.util.App;

/**
 * Context menu which appears when long-pressing an app on the home screen:
 * Select / Edit / App info (system settings) / Uninstall (red).
 */
public class AppContextMenu {
    private AppContextMenu() {}

    /**
     * Shows the menu next to an app icon.
     * @param a Parent activity
     * @param anchor The app's view on the home screen
     * @param app The app
     * @param onSelect Called after edit mode was entered and the app selected (may be null)
     */
    public static void show(LauncherActivity a, View anchor, ApplicationInfo app, Runnable onSelect) {
        if (a == null || anchor == null || app == null || app.packageName == null) return;
        if (!anchor.isAttachedToWindow()) return;
        final String pkg = app.packageName;

        final View content = LayoutInflater.from(a).inflate(R.layout.popup_app_menu, null);
        final PopupWindow popup = new PopupWindow(content,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(0));
        popup.setOutsideTouchable(true);
        popup.setElevation(a.dp(12));

        // Title
        final TextView title = content.findViewById(R.id.menuTitle);
        SettingsManager.getAppLabel(app, l -> a.runOnUiThread(()
                -> title.setText(StringLib.withoutPreChars(l))));

        // Which actions are available (same rules as the details dialog)
        final App.Type type = AppExt.getType(app);
        final boolean canInfo = !(pkg.contains("://") && !PlatformExt.infoOverrides.containsKey(pkg));
        final boolean canUninstall = !((type == App.Type.PANEL && pkg.contains("://"))
                || (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (type != App.Type.WEB && !PlatformExt.canUninstall()));
        final boolean canSelect = a.canEdit();

        final TextView select = content.findViewById(R.id.menuSelect);
        final TextView edit = content.findViewById(R.id.menuEdit);
        final TextView info = content.findViewById(R.id.menuInfo);
        final TextView uninstall = content.findViewById(R.id.menuUninstall);

        select.setVisibility(canSelect ? View.VISIBLE : View.GONE);
        info.setVisibility(canInfo ? View.VISIBLE : View.GONE);
        uninstall.setVisibility(canUninstall ? View.VISIBLE : View.GONE);
        content.findViewById(R.id.menuDangerDivider)
                .setVisibility(canUninstall ? View.VISIBLE : View.GONE);
        if (type == App.Type.WEB) uninstall.setText(R.string.menu_app_remove);

        select.setOnClickListener(v -> {
            popup.dismiss();
            a.setEditMode(true);
            a.selectApp(pkg);
            if (onSelect != null) onSelect.run();
        });
        edit.setOnClickListener(v -> {
            popup.dismiss();
            new AppDetailsDialog(a, app).show();
        });
        // Opens the system "App info" settings page
        info.setOnClickListener(v -> {
            popup.dismiss();
            AppExt.openInfo(a, pkg);
        });
        uninstall.setOnClickListener(v -> {
            popup.dismiss();
            AppExt.uninstall(pkg);
        });

        // Position: under the icon if it fits, otherwise above; kept inside the window
        final View root = a.getWindow().getDecorView();
        content.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.AT_MOST));
        final int w = content.getMeasuredWidth();
        final int h = content.getMeasuredHeight();
        final int margin = a.dp(12);

        final int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        final Rect r = new Rect(loc[0], loc[1], loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight());

        int x = r.centerX() - w / 2;
        x = Math.max(margin, Math.min(root.getWidth() - w - margin, x));
        final boolean below = r.bottom + h + margin <= root.getHeight();
        int y = below ? r.bottom + a.dp(6) : r.top - h - a.dp(6);
        y = Math.max(margin, Math.min(root.getHeight() - h - margin, y));

        popup.showAtLocation(root, Gravity.NO_GRAVITY, x, y);

        // Pop-in animation growing out of the icon
        if (!LauncherActivity.shouldReduceMotion()) {
            content.setPivotX(Math.max(0, Math.min(w, r.centerX() - x)));
            content.setPivotY(below ? 0 : h);
            content.setScaleX(0.85f);
            content.setScaleY(0.85f);
            content.setAlpha(0f);
            content.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(150)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }

        // Controller / D-pad support
        content.post(() -> {
            View first = canSelect ? select : edit;
            first.requestFocus();
        });
    }
}
