package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Matrix;

/** The focal point is stored in image coordinates, independent of the display density. */
public final class PhotoFrame {
    private float x = 0.5f, y = 0.5f, zoom = 1f;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("widget-frames", Context.MODE_PRIVATE);
    }

    public static PhotoFrame read(Context context, String id) {
        PhotoFrame frame = new PhotoFrame();
        SharedPreferences p = prefs(context);
        frame.x = p.getFloat(id + ".x", 0.5f);
        frame.y = p.getFloat(id + ".y", 0.5f);
        frame.zoom = p.getFloat(id + ".zoom", 1f);
        return frame;
    }

    public static void delete(Context context, String id) {
        prefs(context).edit().remove(id + ".x").remove(id + ".y").remove(id + ".zoom").apply();
    }

    public void save(Context context, String id) {
        prefs(context).edit().putFloat(id + ".x", x).putFloat(id + ".y", y)
                .putFloat(id + ".zoom", zoom).apply();
    }

    public float zoom() { return zoom; }
    public void reset() { x = y = 0.5f; zoom = 1; }
    public void setZoom(float value) { zoom = Math.max(1, Math.min(5, value)); }

    private float scale(int w, int h, int iw, int ih) {
        return zoom * Math.max((float) w / iw, (float) h / ih);
    }

    private static float clamp(float value, float half) {
        return Math.max(half, Math.min(1 - half, value));
    }

    public void pan(float dx, float dy, int w, int h, int iw, int ih) {
        float s = scale(w, h, iw, ih);
        float hx = w / (2 * s * iw), hy = h / (2 * s * ih);
        x = clamp(clamp(x, hx) - dx / (s * iw), hx);
        y = clamp(clamp(y, hy) - dy / (s * ih), hy);
    }

    public void transform(Matrix matrix, int w, int h, int iw, int ih) {
        float s = scale(w, h, iw, ih);
        matrix.setScale(s, s);
        matrix.postTranslate(w / 2f - s * iw * clamp(x, w / (2 * s * iw)),
                h / 2f - s * ih * clamp(y, h / (2 * s * ih)));
    }
}
