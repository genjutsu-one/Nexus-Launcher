package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

import androidx.annotation.NonNull;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.dialog.AdbSetupDialog;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.ControllerBatteryHelper;
import com.threethan.launchercore.Core;

/**
 * Shows the battery level of the left and right hand controllers as rings or bars.
 * Levels are polled, since controllers don't send battery events.
 */
public class ControllersWidgetView extends LauncherWidgetView {
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final long POLL_INTERVAL_MS = 5_000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xB8FFFFFF;
    private static final int CHARGING_COLOR = 0xFF7CF5B1;
    private static final int LEVEL_GREEN = 0xFF6EE7A0;
    private static final int LEVEL_YELLOW = 0xFFFFE066;
    private static final int LEVEL_ORANGE = 0xFFFFA24D;
    private static final int LEVEL_RED = 0xFFFF6B6B;

    /** Bar colour by charge: green when full, through yellow and orange to red when nearly empty */
    private static int levelColor(int percent) {
        if (percent >= 60) return LEVEL_GREEN;
        if (percent >= 40) return LEVEL_YELLOW;
        if (percent >= 20) return LEVEL_ORANGE;
        return LEVEL_RED;
    }

    private ControllerBatteryHelper.State[] states = {
            new ControllerBatteryHelper.State(), new ControllerBatteryHelper.State()};
    private volatile boolean loading = false;
    private Runnable stopListening;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshData();
            postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    public ControllersWidgetView(Context context, @NonNull WidgetConfig config) {
        super(context, config);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!preview) try {
            stopListening = ControllerBatteryHelper.listen(getContext(), this::refreshData);
        } catch (Exception ignored) {}
        poll.run();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(poll);
        if (stopListening != null) stopListening.run();
        stopListening = null;
    }

    @Override
    public void refreshData() {
        if (loading) return;
        loading = true;
        Context context = getContext().getApplicationContext();
        Core.EXECUTOR.execute(() -> {
            ControllerBatteryHelper.State[] result = null;
            try {
                result = ControllerBatteryHelper.read(context);
            } catch (Throwable ignored) {
                // Keep what is shown, the next poll tries again
            } finally {
                loading = false;
            }
            final ControllerBatteryHelper.State[] fresh = result;
            if (fresh == null) return;
            post(() -> {
                states = fresh;
                invalidate();
            });
        });
    }

    /**
     * Without access to the controller service the widget shows nothing, and a tap opens
     * the one-time setup which grants it.
     */
    @Override
    protected void onTap() {
        // The setup is only for when the permission isn't granted. Controllers being switched off
        // is normal, a tap just refreshes then.
        if (com.threethan.launcher.helper.AdbSetupHelper.isGranted(getContext())) {
            refreshData();
            return;
        }
        if (getContext() instanceof LauncherActivity activity) new AdbSetupDialog(activity).show();
    }

    @Override
    protected void drawContent(@NonNull Canvas canvas, float w, float h) {
        final float pad = dp(config.cols == 1 || config.rows == 1 ? 9 : 14);
        final float gap = dp(8);
        float top = pad;

        if (config.cols >= 2 && config.rows >= 2) {
            drawBadge(canvas, GLYPH_GAMEPAD, pad, pad, 28);
            float textTop = pad + (dp(28) - lineHeight(12, true)) / 2f;
            drawTextTop(canvas, getContext().getString(R.string.widget_ctrl_title),
                    pad + dp(28 + 8), textTop, 12, true, SOFT, Paint.Align.LEFT, w - 2 * pad - dp(28 + 8));
            top = pad + dp(28 + 10);
        }

        final float left = pad;
        final float right = w - pad;
        final float bottom = h - pad;

        if (config.cols >= 2 && config.rows <= 2) {
            float slotW = (right - left - gap) / 2f;
            drawSlot(canvas, states[ControllerBatteryHelper.LEFT], ControllerBatteryHelper.LEFT,
                    left, top, slotW, bottom - top);
            drawSlot(canvas, states[ControllerBatteryHelper.RIGHT], ControllerBatteryHelper.RIGHT,
                    left + slotW + gap, top, slotW, bottom - top);
        } else {
            float slotH = (bottom - top - gap) / 2f;
            drawSlot(canvas, states[ControllerBatteryHelper.LEFT], ControllerBatteryHelper.LEFT,
                    left, top, right - left, slotH);
            drawSlot(canvas, states[ControllerBatteryHelper.RIGHT], ControllerBatteryHelper.RIGHT,
                    left, top + slotH + gap, right - left, slotH);
        }
    }

    private void drawSlot(Canvas canvas, ControllerBatteryHelper.State state, int side,
                          float x, float y, float sw, float sh) {
        Context c = getContext();
        boolean left = side == ControllerBatteryHelper.LEFT;
        boolean known = state.percent >= 0 && state.percent <= 100;
        String label = c.getString(left ? R.string.widget_ctrl_left : R.string.widget_ctrl_right);
        String value = known ? state.percent + "%" : "\u2014";
        float cx = x + sw / 2f;
        float cy = y + sh / 2f;
        float width = sw - dp(14);
        float labelHeight = config.showHands ? lineHeight(11, true) : 0;
        int color = known && state.connected ? levelColor(state.percent) : 0xFFBAC0CA;
        boolean ring = config.style == WidgetConfig.RING || config.style == WidgetConfig.RING_PERCENT;
        if (ring) {
            boolean numbers = config.style == WidgetConfig.RING_PERCENT;
            float caption = numbers && config.showHands ? labelHeight + dp(5) : 0;
            float diameter = Math.min(Math.min(sw - dp(6), sh - caption - dp(4)), dp(112));
            float center = cy - caption / 2f;
            float stroke = diameter * 0.095f;
            float radius = (diameter - stroke) / 2f;
            arc.setStrokeWidth(stroke);
            arc.setColor(state.connected ? 0x55071329 : 0x88737B88);
            canvas.drawCircle(cx, center, radius, arc);
            if (known && state.percent > 0) {
                arc.setColor(color);
                canvas.drawArc(cx - radius, center - radius, cx + radius, center + radius,
                        -90, state.percent * 3.6f, false, arc);
            }
            float inner = diameter * 0.72f;
            String text = numbers ? value : config.showHands ? label : "";
            float size = fitSizeDp(text, true, inner, diameter / density * (numbers ? 0.24f : 0.19f), 8);
            float extra = state.charging || (!known && !numbers && config.showHands) ? diameter * 0.2f : 0;
            float bottom = drawTextTop(canvas, text, cx, center - (lineHeight(size, true) + extra) / 2f,
                    size, true, known && state.connected ? WHITE : SOFT, Paint.Align.CENTER, inner);
            if (state.charging) {
                drawGlyph(canvas, GLYPH_BOLT, cx - extra / 2f, bottom, extra / density, CHARGING_COLOR);
            } else if (!known && !numbers && config.showHands) {
                drawTextTop(canvas, value, cx, bottom, extra / density * 0.7f, false, SOFT,
                        Paint.Align.CENTER, inner);
            }
            if (numbers && config.showHands) drawTextTop(canvas, label, cx, center + diameter / 2f + dp(5),
                    11, true, WHITE, Paint.Align.CENTER, sw);
            return;
        }

        boolean segmented = config.style == WidgetConfig.SEGMENTS;
        float size = fitSizeDp(value, true, width, sh >= dp(110) ? 31 : 22, 8);
        float barHeight = dp(segmented ? 12 : 7);
        float block = labelHeight + lineHeight(size, true) + dp(10) + barHeight;
        float top = cy - block / 2f;
        float labelY = config.showHands ? drawTextTop(canvas, label, cx, top, 11, true, WHITE, Paint.Align.CENTER, width) : top;
        if (state.charging)
            drawGlyph(canvas, GLYPH_BOLT, config.showHands ? cx + measureText(label, 11, true) / 2f + dp(1) : x + sw - dp(15),
                    top, 12, CHARGING_COLOR);
        float barY = drawTextTop(canvas, value, cx, labelY + dp(3), size, true,
                known && state.connected ? WHITE : SOFT, Paint.Align.CENTER, width) + dp(7);
        int segments = segmented ? 10 : 1;
        float gap = segmented ? dp(2) : 0;
        float segment = (width + gap) / segments - gap;
        float radius = segmented ? dp(1.5f) : barHeight / 2f;
        for (int i = 0; i < segments; i++) {
            float start = cx - width / 2f + i * (segment + gap);
            fillRound(canvas, start, barY, start + segment, barY + barHeight, radius, state.connected ? 0x55071329 : 0x88737B88);
            float fraction = known ? Math.min(1f, state.percent * segments / 100f - i) : 0;
            if (fraction > 0) fillRound(canvas, start, barY, start + segment * fraction,
                    barY + barHeight, radius, color);
        }
    }
}
