package com.threethan.launcher.activity.support;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Обёртка над обоями окна: слегка увеличивает картинку и сдвигает её на (ox, oy),
 * пока включён параллакс. При выключенном параллаксе рисует обои как есть.
 */
public class ParallaxDrawable extends Drawable implements Drawable.Callback {
    /** Запас по краям, чтобы при сдвиге не было видно границ */
    public static final float SCALE = 1.08f;

    private final Drawable inner;
    private float ox, oy;

    public ParallaxDrawable(@NonNull Drawable inner) {
        this.inner = inner;
        inner.setCallback(this);
    }

    public void setOffset(float x, float y) {
        ox = x;
        oy = y;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        inner.setBounds(bounds);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!ParallaxController.isEnabled()) {
            inner.draw(canvas);
            return;
        }
        final Rect b = getBounds();
        canvas.save();
        canvas.scale(SCALE, SCALE, b.exactCenterX(), b.exactCenterY());
        canvas.translate(ox, oy);
        inner.draw(canvas);
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { inner.setAlpha(alpha); }
    @Override public int getAlpha() { return inner.getAlpha(); }
    @Override public void setColorFilter(@Nullable ColorFilter cf) { inner.setColorFilter(cf); }
    @Override public int getOpacity() { return inner.getOpacity(); }
    @Override public int getIntrinsicWidth() { return inner.getIntrinsicWidth(); }
    @Override public int getIntrinsicHeight() { return inner.getIntrinsicHeight(); }

    @Override public void invalidateDrawable(@NonNull Drawable who) { invalidateSelf(); }
    @Override public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
        scheduleSelf(what, when);
    }
    @Override public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
        unscheduleSelf(what);
    }
}
