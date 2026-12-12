package com.threethan.launcher.activity.view.widget;

import android.content.Context;

import androidx.annotation.NonNull;

import com.threethan.launcher.data.WidgetConfig;

/** Creates the right widget view for a widget config */
public abstract class WidgetViewFactory {
    @NonNull
    public static LauncherWidgetView create(Context context, WidgetConfig config) {
        return switch (config.type) {
            case WidgetConfig.TYPE_CONTROLLERS -> new ControllersWidgetView(context, config);
            case WidgetConfig.TYPE_PHOTO -> new PhotoWidgetView(context, config);
            default -> new ActivityWidgetView(context, config);
        };
    }
}
