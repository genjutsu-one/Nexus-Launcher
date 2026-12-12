package com.threethan.launcher.activity.support;

import android.view.MotionEvent;
import android.view.View;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launchercore.view.LcBlurCanvas;

/**
 * Параллакс обоев: обои плавно смещаются в сторону, противоположную указателю.
 * Параллакс значков (глубина при наведении) включается этим же флагом.
 */
public class ParallaxController {
    private static boolean enabled = Settings.DEFAULT_PARALLAX;

    public static boolean isEnabled() { return enabled; }

    private static final float MAX_DP = 14f;
    private static final long BLUR_INTERVAL_MS = 70;

    private final LauncherActivity a;
    private ParallaxDrawable drawable;
    private float tx, ty; // цель, от -1 до 1
    private float cx, cy; // текущее сглаженное значение
    private boolean looping;
    private long lastBlur;

    public ParallaxController(LauncherActivity activity) {
        this.a = activity;
    }

    /** Подключает текущие обои (вызывается при каждой загрузке обоев) */
    public void setDrawable(ParallaxDrawable d) {
        drawable = d;
        apply();
    }

    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (!value) {
            tx = ty = cx = cy = 0;
            if (drawable != null) drawable.setOffset(0, 0);
        }
        a.getWindow().getDecorView().invalidate();
        LcBlurCanvas.invalidateAll();
    }

    /** Движение указателя (Quest, ТВ, мышь) */
    public void onHover(MotionEvent e) {
        if (!enabled || e == null) return;
        final int act = e.getActionMasked();
        if (act != MotionEvent.ACTION_HOVER_MOVE && act != MotionEvent.ACTION_HOVER_ENTER) return;
        final View decor = a.getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return;
        tx = -clamp(e.getRawX() / decor.getWidth() * 2f - 1f);
        ty = -clamp(e.getRawY() / decor.getHeight() * 2f - 1f);
        startLoop();
    }

    private void startLoop() {
        if (looping) return;
        looping = true;
        a.getWindow().getDecorView().postOnAnimation(this::step);
    }

    private void step() {
        looping = false;
        if (!enabled) return;
        cx += (tx - cx) * 0.14f;
        cy += (ty - cy) * 0.14f;
        apply();
        if (Math.abs(tx - cx) > 0.003f || Math.abs(ty - cy) > 0.003f) startLoop();
    }

    private void apply() {
        if (drawable == null || !enabled) return;
        final View decor = a.getWindow().getDecorView();
        final float overscan = (ParallaxDrawable.SCALE - 1f) / 2f
                * Math.min(decor.getWidth(), decor.getHeight());
        final float max = Math.min(a.dp(MAX_DP), overscan);
        drawable.setOffset(cx * max, cy * max);
        final long now = System.currentTimeMillis();
        if (now - lastBlur > BLUR_INTERVAL_MS) {
            lastBlur = now;
            LcBlurCanvas.invalidateAll();
        }
    }

    private static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }
}
