package com.threethan.launcher.activity.support;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launchercore.util.Platform;
import com.threethan.launchercore.view.LcBlurCanvas;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Parallax of wallpaper and icons.
 * <p>
 * In VR the source is the head (the headset's rotation sensor, if Horizon OS exposes it to the
 * panel app): looking left/right/up/down shifts the wallpaper and the icon art by different
 * amounts, which gives a depth effect. If there is no head data, the pointer is used instead.
 */
public class ParallaxController implements SensorEventListener {
    private static final String TAG = "Parallax";

    private static boolean enabled = Settings.DEFAULT_PARALLAX;
    public static boolean isEnabled() { return enabled; }

    // --- Tuning --------------------------------------------------------------------------------
    /** Head rotation (degrees) away from the reference that gives the full shift */
    private static final float HEAD_RANGE_DEG = 12f;
    /** Max wallpaper shift in dp */
    private static final float MAX_DP = 14f;
    /** How fast the reference direction follows the head (0..1 per sensor event) */
    private static final float RECENTER_RATE = 0.0015f;
    /** Sensor is considered dead if there is no event for this long */
    private static final long SENSOR_TIMEOUT_MS = 1000;
    private static final long BLUR_INTERVAL_MS = 70;

    // Smoothed offsets, -1..1 (same sign for wallpaper and icons)
    private static volatile float curX, curY;
    private static volatile long lastSensorEvent;

    public static float getOffsetX() { return curX; }
    public static float getOffsetY() { return curY; }

    /** True while head data is arriving (then icons get a base depth for the 3D effect) */
    public static boolean isHeadActive() {
        return enabled && System.currentTimeMillis() - lastSensorEvent < SENSOR_TIMEOUT_MS;
    }

    private static final Set<View> iconViews =
            Collections.newSetFromMap(new WeakHashMap<>());
    public static void registerIcon(View v) { synchronized (iconViews) { iconViews.add(v); } }
    public static void unregisterIcon(View v) { synchronized (iconViews) { iconViews.remove(v); } }

    // -------------------------------------------------------------------------------------------
    private final LauncherActivity a;
    private ParallaxDrawable drawable;
    private float tx, ty;
    private boolean looping;
    private long lastBlur;

    private boolean listening;
    private boolean hasRef;
    private float refYaw, refPitch;
    private final float[] rot = new float[9];
    private final float[] remapped = new float[9];
    private final float[] ori = new float[3];

    public ParallaxController(LauncherActivity activity) {
        this.a = activity;
    }

    /** Attaches the current wallpaper (called each time the wallpaper is loaded) */
    public void setDrawable(ParallaxDrawable d) {
        drawable = d;
        apply();
    }

    public void setEnabled(boolean value) {
        if (enabled != value) {
            enabled = value;
            if (!value) {
                tx = ty = curX = curY = 0;
                if (drawable != null) drawable.setOffset(0, 0);
                invalidateIcons();
            }
            a.getWindow().getDecorView().invalidate();
            LcBlurCanvas.invalidateAll();
        }
        updateListening();
    }

    public void onResume() { hasRef = false; updateListening(); }
    public void onPause() { stopListening(); }

    // -------------------------------------------------------------------------------------------
    // Head (VR headset rotation sensor)

    private void updateListening() {
        if (enabled && Platform.isVr()) startListening();
        else stopListening();
    }

    private void startListening() {
        if (listening) return;
        final SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (s == null) s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (s == null) {
            Log.i(TAG, "No rotation sensor available, using pointer");
            return;
        }
        listening = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
        Log.i(TAG, "Head sensor: " + s.getName() + " registered=" + listening);
    }

    private void stopListening() {
        if (!listening) return;
        final SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
        if (sm != null) sm.unregisterListener(this);
        listening = false;
        lastSensorEvent = 0;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!enabled) return;
        SensorManager.getRotationMatrixFromVector(rot, event.values);
        // Headset looks along -Z with Y up, like an upright phone
        SensorManager.remapCoordinateSystem(rot, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped);
        SensorManager.getOrientation(remapped, ori);
        final float yaw = ori[0], pitch = ori[1];

        if (!hasRef) { refYaw = yaw; refPitch = pitch; hasRef = true; }
        float dYaw = wrap(yaw - refYaw);
        float dPitch = pitch - refPitch;
        // Slowly follow the head so a long glance to the side does not stick
        refYaw = wrap(refYaw + dYaw * RECENTER_RATE);
        refPitch += dPitch * RECENTER_RATE;

        final float range = (float) Math.toRadians(HEAD_RANGE_DEG);
        tx = clamp(dYaw / range);
        ty = clamp(-dPitch / range);
        lastSensorEvent = System.currentTimeMillis();
        startLoop();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // -------------------------------------------------------------------------------------------
    // Pointer fallback

    public void onHover(MotionEvent e) {
        if (!enabled || e == null) return;
        if (isHeadActive()) return; // head data takes priority
        final int act = e.getActionMasked();
        if (act != MotionEvent.ACTION_HOVER_MOVE && act != MotionEvent.ACTION_HOVER_ENTER) return;
        final View decor = a.getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return;
        tx = -clamp(e.getRawX() / decor.getWidth() * 2f - 1f);
        ty = -clamp(e.getRawY() / decor.getHeight() * 2f - 1f);
        startLoop();
    }

    // -------------------------------------------------------------------------------------------

    private void startLoop() {
        if (looping) return;
        looping = true;
        a.getWindow().getDecorView().postOnAnimation(this::step);
    }

    private void step() {
        looping = false;
        if (!enabled) return;
        curX += (tx - curX) * 0.14f;
        curY += (ty - curY) * 0.14f;
        apply();
        if (Math.abs(tx - curX) > 0.003f || Math.abs(ty - curY) > 0.003f || isHeadActive()) startLoop();
    }

    private void apply() {
        if (!enabled) return;
        if (drawable != null) {
            final View decor = a.getWindow().getDecorView();
            final float overscan = (ParallaxDrawable.SCALE - 1f) / 2f
                    * Math.min(decor.getWidth(), decor.getHeight());
            final float max = Math.min(a.dp(MAX_DP), overscan);
            drawable.setOffset(curX * max, curY * max);
            final long now = System.currentTimeMillis();
            if (now - lastBlur > BLUR_INTERVAL_MS) {
                lastBlur = now;
                LcBlurCanvas.invalidateAll();
            }
        }
        if (isHeadActive()) invalidateIcons();
    }

    private void invalidateIcons() {
        synchronized (iconViews) {
            for (View v : iconViews) if (v.isShown()) v.postInvalidateOnAnimation();
        }
    }

    private static float wrap(float rad) {
        while (rad > Math.PI) rad -= 2 * Math.PI;
        while (rad < -Math.PI) rad += 2 * Math.PI;
        return rad;
    }

    private static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }
}
