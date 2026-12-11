package com.threethan.launcher.activity.dialog;

import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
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
 * <p>
 * It is a view inside the launcher's own layout rather than a separate window, so on Quest it
 * shares the panel's scale and position and always opens right next to the pressed icon.
 */
public class AppContextMenu {
    public static final String TAG = "appContextMenu";
    /** Gap (dp) between the icon and the menu */
    private static final int GAP_DP = 4;
    /** Minimum distance (dp) kept to the edges of the launcher */
    private static final int MARGIN_DP = 8;

    private AppContextMenu() {}

    /**
     * Closes the menu if it is open
     * @return True if a menu was open
     */
    public static boolean dismiss(LauncherActivity a) {
        if (a == null || !(a.mainView instanceof FrameLayout frame)) return false;
        final View scrim = frame.findViewWithTag(TAG);
        if (scrim == null) return false;
        scrim.setTag(null); // Prevents double dismissal while fading out
        if (LauncherActivity.shouldReduceMotion()) frame.removeView(scrim);
        else scrim.animate().alpha(0f).setDuration(100)
                .withEndAction(() -> frame.removeView(scrim)).start();
        return true;
    }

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

        if (!(a.mainView instanceof FrameLayout frame)) return;
        dismiss(a);

        final View content = LayoutInflater.from(a).inflate(R.layout.popup_app_menu, null);
        content.setElevation(a.dp(12));

        // Transparent full-screen layer: tapping anywhere outside the menu closes it
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setTag(TAG);
        scrim.setClipChildren(false);
        scrim.setElevation(a.dp(80)); // Above the dock and folder card
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> dismiss(a));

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
            dismiss(a);
            a.setEditMode(true);
            a.selectApp(pkg);
            if (onSelect != null) onSelect.run();
        });
        edit.setOnClickListener(v -> {
            dismiss(a);
            new AppDetailsDialog(a, app).show();
        });
        // Opens the system "App info" settings page
        info.setOnClickListener(v -> {
            dismiss(a);
            AppExt.openInfo(a, pkg);
        });
        uninstall.setOnClickListener(v -> {
            dismiss(a);
            AppExt.uninstall(pkg);
        });

        // Position (in the coordinates of the launcher layout): directly under the icon if it
        // fits, otherwise directly above it; always kept inside the launcher
        final int fw = frame.getWidth();
        final int fh = frame.getHeight();
        final int margin = a.dp(MARGIN_DP);
        final int gap = a.dp(GAP_DP);
        content.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, fw - 2 * margin), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(Math.max(1, fh - 2 * margin), View.MeasureSpec.AT_MOST));
        final int w = content.getMeasuredWidth();
        final int h = content.getMeasuredHeight();

        final int[] loc = new int[2];
        final int[] frameLoc = new int[2];
        anchor.getLocationInWindow(loc);
        frame.getLocationInWindow(frameLoc);
        final Rect r = new Rect(loc[0] - frameLoc[0], loc[1] - frameLoc[1],
                loc[0] - frameLoc[0] + anchor.getWidth(), loc[1] - frameLoc[1] + anchor.getHeight());

        int x = r.centerX() - w / 2;
        x = Math.max(margin, Math.min(fw - w - margin, x));
        final boolean below = r.bottom + gap + h + margin <= fh;
        int y = below ? r.bottom + gap : r.top - gap - h;
        y = Math.max(margin, Math.min(fh - h - margin, y));

        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.leftMargin = x;
        lp.topMargin = y;
        // Swallows touches on the menu itself so they never reach the scrim
        content.setClickable(true);
        scrim.addView(content, lp);
        frame.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
