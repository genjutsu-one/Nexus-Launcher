package com.threethan.launcher.helper;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import com.threethan.launcher.activity.support.DataStoreEditor;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launchercore.lib.ImageLib;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads and saves the user's home screen widgets, and keeps track of photo widget images.
 */
public abstract class WidgetStore {
    /** Longest side of a saved widget photo, in pixels */
    private static final int PHOTO_MAX_SIZE = 1024;

    public static boolean isEnabled(DataStoreEditor dataStoreEditor) {
        return dataStoreEditor.getBoolean(Settings.KEY_WIDGETS_ENABLED, Settings.DEFAULT_WIDGETS_ENABLED);
    }

    /** Reads the saved widgets. Broken entries are skipped. */
    @NonNull
    public static List<WidgetConfig> load(DataStoreEditor dataStoreEditor) {
        List<WidgetConfig> list = new ArrayList<>();
        String json = dataStoreEditor.getString(Settings.KEY_WIDGETS, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length() && list.size() < WidgetConfig.MAX_WIDGETS; i++) {
                WidgetConfig config = WidgetConfig.fromJson(array.getJSONObject(i));
                if (config != null) list.add(config);
            }
        } catch (JSONException ignored) {}
        return list;
    }

    public static void save(DataStoreEditor dataStoreEditor, List<WidgetConfig> widgets) {
        dataStoreEditor.putString(Settings.KEY_WIDGETS, toJson(widgets));
    }

    /** Serialized form of the list. Also handy for checking if anything changed. */
    public static String toJson(List<WidgetConfig> widgets) {
        JSONArray array = new JSONArray();
        try {
            for (WidgetConfig widget : widgets) array.put(widget.toJson());
        } catch (JSONException ignored) {}
        return array.toString();
    }

    /** Where the picture of a photo widget is kept */
    public static File photoFile(Context context, String widgetId) {
        return new File(context.getApplicationInfo().dataDir, "widget_" + widgetId + ".png");
    }

    public static boolean hasPhoto(Context context, String widgetId) {
        return photoFile(context, widgetId).exists();
    }

    /** Saves a picked image for a photo widget. The given bitmap is not recycled. */
    public static void savePhoto(Context context, String widgetId, Bitmap bitmap) {
        Bitmap resized = ImageLib.getResizedBitmap(bitmap, PHOTO_MAX_SIZE);
        ImageLib.saveBitmap(resized, photoFile(context, widgetId));
        if (resized != bitmap) resized.recycle();
    }

    public static void deletePhoto(Context context, String widgetId) {
        //noinspection ResultOfMethodCallIgnored
        photoFile(context, widgetId).delete();
    }
}
