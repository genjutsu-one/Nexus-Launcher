package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.dialog.ShizukuDialog;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.ControllerBatteryHelper;
import com.threethan.launcher.helper.ShizukuHelper;
import com.threethan.launchercore.Core;

/**
 * Shows the battery level of the left and right hand controllers as two rings.
 * Levels are polled, since controllers don't send battery events.
 */
public class ControllersWidgetView extends LauncherWidgetView {
    private static final long POLL_INTERVAL_MS = 30_000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xB8FFFFFF;
    private static final int CHARGING_COLOR = 0xFF7CF5B1;
    private static final int LOW_COLOR = 0xFFFF8686;

    private ControllerBatteryHelper.State[] states = {
            new ControllerBatteryHelper.State(), new ControllerBatteryHelper.State()};
    private boolean loading = false;
    private volatile ShizukuHelper.Status shizukuStatus = ShizukuHelper.Status.READY;
    private Runnable stopListening;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ringRect = new RectF();

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshData();
            postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    public ControllersWidgetView(Context context, @NonNull WidgetConfig config) {
        super(context, config);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (preview) {
            refreshData();
            return;
        }
        try {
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
        if (preview) {
            ControllerBatteryHelper.State left = new ControllerBatteryHelper.State();
            left.connected = true;
            left.percent = 82;
            left.charging = true;
            ControllerBatteryHelper.State right = new ControllerBatteryHelper.State();
            right.connected = true;
            right.percent = 64;
            states = new ControllerBatteryHelper.State[]{left, right};
            invalidate();
            return;
        }
        if (loading) return;
        loading = true;
        Context context = getContext().getApplicationContext();
        Core.EXECUTOR.execute(() -> {
            ControllerBatteryHelper.State[] result = ControllerBatteryHelper.read(context);
            shizukuStatus = ShizukuHelper.getStatus(context);
            post(() -> {
                loading = false;
                states = result;
                invalidate();
            });
        });
    }

    /**
     * Without access to the controller service the widget shows nothing, and a tap leads the way
     * through the Shizuku setup: install it, start it, allow it. Once that's done it's automatic.
     */
    @Override
    protected void onTap() {
        final Context context = getContext();
        if (!ControllerBatteryHelper.isPermissionMissing()
                && (states[0].connected || states[1].connected)) {
            refreshData();
            return;
        }
        switch (ShizukuHelper.getStatus(context)) {
            case NOT_INSTALLED -> {
                if (context instanceof LauncherActivity activity) new ShizukuDialog(activity).show();
            }
            case NOT_RUNNING -> {
                Toast.makeText(context, R.string.widget_ctrl_start_shizuku, Toast.LENGTH_LONG).show();
                ShizukuHelper.openShizuku(context);
            }
            case NO_PERMISSION -> ShizukuHelper.requestPermission(allowed -> {
                if (allowed) ShizukuHelper.setup(context, done -> post(this::refreshData));
            });
            case READY -> ShizukuHelper.setup(context, done -> post(this::refreshData));
        }
    }

    @Override
    protected void drawContent(@NonNull Canvas canvas, float w, float h) {
        final float pad = dp(config.cols == 1 ? 12 : 16);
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
        fillRound(canvas, x, y, x + sw, y + sh, dp(18), 0x1FFFFFFF);

        final float inner = dp(8);
        final boolean showStatus = sh >= dp(104);
        final boolean longLabel = sw >= dp(100);

        String label = c.getString(side == ControllerBatteryHelper.LEFT
                ? (longLabel ? R.string.widget_ctrl_left : R.string.widget_ctrl_left_short)
                : (longLabel ? R.string.widget_ctrl_right : R.string.widget_ctrl_right_short));
        float labelHeight = lineHeight(12, true);
        float statusHeight = showStatus ? lineHeight(11, false) + dp(1) : 0;
        float textBlock = labelHeight + statusHeight + dp(4);

        float available = sh - 2 * inner - textBlock;
        float ringDiameter = Math.max(dp(20), Math.min(sw - 2 * inner, available));
        float blockHeight = ringDiameter + textBlock;
        float ringTop = y + (sh - blockHeight) / 2f;
        float cx = x + sw / 2f;

        drawRing(canvas, state, cx, ringTop + ringDiameter / 2f, ringDiameter);

        float textTop = ringTop + ringDiameter + dp(4);
        drawTextTop(canvas, label, cx, textTop, 12, true, WHITE, Paint.Align.CENTER, sw - 2 * inner);
        if (showStatus) {
            int statusRes = !state.connected
                    ? (ControllerBatteryHelper.isPermissionMissing()
                        ? (shizukuStatus == ShizukuHelper.Status.NOT_INSTALLED
                            ? R.string.widget_ctrl_install_shizuku : R.string.widget_ctrl_need_permission)
                        : R.string.widget_ctrl_disconnected)
                    : (state.charging ? R.string.widget_ctrl_charging : R.string.widget_ctrl_connected);
            drawTextTop(canvas, c.getString(statusRes), cx, textTop + labelHeight + dp(1),
                    11, false, SOFT, Paint.Align.CENTER, sw - 2 * inner);
        }
    }

    private void drawRing(Canvas canvas, ControllerBatteryHelper.State state,
                          float cx, float cy, float diameter) {
        final float stroke = Math.max(dp(4), diameter * 0.11f);
        final float radius = (diameter - stroke) / 2f;
        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
        ringPaint.setStrokeWidth(stroke);

        boolean known = state.connected && state.percent >= 0;
        ringPaint.setColor(state.connected ? 0x38FFFFFF : 0x1EFFFFFF);
        canvas.drawArc(ringRect, 0, 360, false, ringPaint);

        int color = state.charging ? CHARGING_COLOR : (known && state.percent <= 20 ? LOW_COLOR : WHITE);
        if (known) {
            ringPaint.setColor(color);
            canvas.drawArc(ringRect, -90, 360f * state.percent / 100f, false, ringPaint);
        }

        String text = known ? state.percent + "%" : "—";
        float textArea = diameter - 2 * stroke - dp(4);
        float maxSize = diameter / density * 0.30f;
        float size = fitSizeDp(text, true, textArea, maxSize, 8);
        boolean bolt = state.charging && diameter >= dp(56);
        float textHeight = lineHeight(size, true);
        float boltSize = Math.min(dp(16), diameter * 0.2f);

        float blockHeight = textHeight + (bolt ? boltSize * 0.9f : 0);
        float textTop = cy - blockHeight / 2f;
        drawTextTop(canvas, text, cx, textTop, size, true, state.connected ? WHITE : 0x80FFFFFF,
                Paint.Align.CENTER, textArea);
        if (bolt) {
            drawGlyph(canvas, GLYPH_BOLT, cx - boltSize / 2f, textTop + textHeight - dp(1),
                    boltSize / density, CHARGING_COLOR);
        }
    }
}
