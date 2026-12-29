package com.threethan.launcher.helper;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import com.threethan.launcher.activity.support.DataStoreEditor;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.WidgetConfig;
import android.util.AtomicFile;
import java.io.FileOutputStream;
import java.io.IOException;
import com.threethan.launcher.activity.view.widget.PhotoFrame;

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

    public static boolean canAdd(List<WidgetConfig> widgets, int type) {
        if (type == WidgetConfig.TYPE_PHOTO) return true;
        for (WidgetConfig widget : widgets) {
            if (widget.type == type) return false;
        }
        return true;
    }

    /** Reads the saved widgets. Broken entries are skipped. */
    @NonNull
    public static List<WidgetConfig> load(DataStoreEditor dataStoreEditor) {
        List<WidgetConfig> list = new ArrayList<>();
        String json = dataStoreEditor.getString(Settings.KEY_WIDGETS, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                WidgetConfig config = WidgetConfig.fromJson(array.getJSONObject(i));
                if (config != null && canAdd(list, config.type)) list.add(config);
            }
        } catch (JSONException ignored) {}
        return list;
    }

    public static void save(DataStoreEditor dataStoreEditor, List<WidgetConfig> widgets, Runnable refresh) {
        dataStoreEditor.putThenRefresh(Settings.KEY_WIDGETS, toJson(widgets), refresh);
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
    public static boolean savePhoto(Context context, String widgetId, Bitmap bitmap) {
        AtomicFile file = new AtomicFile(photoFile(context, widgetId));
        FileOutputStream out = null;
        float scale = Math.min(1f, (float) PHOTO_MAX_SIZE / Math.max(bitmap.getWidth(), bitmap.getHeight()));
        Bitmap resized = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
        try {
            out = file.startWrite();
            if (!resized.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException();
            file.finishWrite(out);
            return true;
        } catch (IOException e) {
            if (out != null) file.failWrite(out);
            return false;
        } finally {
            if (resized != bitmap) resized.recycle();
        }
    }

    public static void deletePhoto(Context context, String widgetId) {
        PhotoFrame.delete(context, widgetId);
        //noinspection ResultOfMethodCallIgnored
        photoFile(context, widgetId).delete();
    }
}
