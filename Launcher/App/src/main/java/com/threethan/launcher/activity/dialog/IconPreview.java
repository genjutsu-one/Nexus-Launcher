package com.threethan.launcher.activity.dialog;

import android.content.pm.ApplicationInfo;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.helper.AppBackgroundHelper;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.Core;

final class IconPreview {
    private final LauncherActivity a;
    private final LinearLayout row;
    private final SeekBar scale, spacing, corner;

    IconPreview(LauncherActivity activity, View page) {
        a = activity;
        row = page.findViewById(R.id.iconPreview);
        scale = page.findViewById(R.id.scaleSeekBar);
        spacing = page.findViewById(R.id.marginSeekBar);
        corner = page.findViewById(R.id.cornerSeekBar);
        for (int i = 0; i < 2; i++) {
            ImageView image = new ImageView(a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setImageResource(i == 0 ? R.drawable.ai_google : R.drawable.ai_youtube);
            row.addView(image);
        }
        row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol || b-t != ob-ot) update();
        });
        Core.EXECUTOR.execute(() -> {
            int index = 0;
            for (ApplicationInfo app : PlatformExt.listInstalledApps(a)) {
                if (com.threethan.launcher.activity.SafeSpace.hidden(app.packageName) || app.icon == 0 || app.packageName == null || app.packageName.startsWith("com.oculus.")) continue;
                try {
                    android.graphics.drawable.Drawable icon = app.loadIcon(a.getPackageManager());
                    if (icon == null) continue;
                    int slot = index++;
                    row.post(() -> ((ImageView) row.getChildAt(slot)).setImageDrawable(icon));
                    if (index == 2) break;
                } catch (RuntimeException ignored) {}
            }
        });
    }

    void update() {
        int value = Math.max(Settings.MIN_SCALE, scale.getProgress());
        float factor = Math.min(row.getHeight() / (float) a.dp(184), row.getWidth() / (float) a.dp(410));
        if (factor <= 0) return;
        float normalized = (value - Settings.MIN_SCALE) / (float) (Settings.MAX_SCALE - Settings.MIN_SCALE);
        float gap = 2f * spacing.getProgress() * (normalized + 0.5f) / 1.5f;
        int size = a.dp((value - gap / 2f) * factor);
        float radius = a.dp(AppBackgroundHelper.cornerDp(corner.getProgress(), value) * factor);
        for (int i = 0; i < 2; i++) {
            View icon = row.getChildAt(i);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            if (i == 1) params.setMarginStart(a.dp(gap * factor));
            icon.setLayoutParams(params);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xff333333);
            bg.setCornerRadius(radius);
            icon.setBackground(bg);
            icon.invalidateOutline();
        }
    }
}
