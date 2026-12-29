package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;

import androidx.annotation.NonNull;

import com.threethan.launcher.R;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launcher.helper.PlaytimeHelper;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.util.App;
import com.threethan.launchercore.util.Platform;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Shows how much time was spent in games since Monday, with a small bar chart.
 * Data comes from Android usage stats, so it needs the same permission as playtime labels.
 */
public class ActivityWidgetView extends LauncherWidgetView {
    private static final int DAYS = 7;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xB8FFFFFF;

    private long[] daily = new long[DAYS];
    private int today;
    private long recentTotal;
    private long allTime;
    private String topName;
    private boolean permitted = true;
    private boolean loading = false;
    private final String[] dayLabels = new String[DAYS];

    public ActivityWidgetView(Context context, @NonNull WidgetConfig config) {
        super(context, config);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshData();
            postDelayed(this, 60_000);
        }
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        poll.run();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(poll);
    }

    @Override
    public void refreshData() {
        buildDayLabels();
        if (loading) return;
        loading = true;

        Core.EXECUTOR.execute(() -> {
            PlaytimeHelper.GameStats stats = null;
            String top = null;
            try {
                stats = PlaytimeHelper.getGameStats(collectGamePackages());
                if (stats != null && stats.topPackage != null) top = labelOf(stats.topPackage);
            } catch (Exception ignored) {}

            final PlaytimeHelper.GameStats result = stats;
            final String topLabel = top;
            post(() -> {
                loading = false;
                permitted = result != null;
                if (result != null) {
                    today = result.today;
                    daily = result.daily;
                    recentTotal = result.recentTotal;
                    allTime = result.allTime;
                    topName = topLabel;
                }
                invalidate();
            });
        });
    }

    /** Packages of installed games: VR apps on a headset, otherwise regular apps. */
    private static List<String> collectGamePackages() {
        List<String> packages = new ArrayList<>();
        List<ApplicationInfo> installed = PlatformExt.installedApps;
        if (installed == null) return packages;
        boolean vr = Platform.isVr();
        for (ApplicationInfo app : new ArrayList<>(installed)) {
            App.Type type = App.getType(app);
            boolean isGame = vr ? type == App.Type.VR : (type == App.Type.PHONE || type == App.Type.TV);
            if (isGame && !com.threethan.launcher.activity.SafeSpace.hidden(app.packageName)) packages.add(app.packageName);
        }
        return packages;
    }

    private String labelOf(String packageName) {
        try {
            PackageManager pm = getContext().getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private void buildDayLabels() {
        // The launcher may be forced to English while the system isn't, so use its own locale
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        SimpleDateFormat format = new SimpleDateFormat("EEEEE", locale);
        Calendar day = Calendar.getInstance();
        day.add(Calendar.DAY_OF_YEAR, -((day.get(Calendar.DAY_OF_WEEK) + 7 - Calendar.MONDAY) % 7));
        for (int i = 0; i < DAYS; i++) {
            dayLabels[i] = format.format(day.getTime()).toUpperCase(locale);
            day.add(Calendar.DAY_OF_YEAR, 1);
        }
    }

    @Override
    protected void onTap() {
        if (!permitted) PlaytimeHelper.requestPermission();
    }

    private String formatDuration(long seconds) {
        long totalMinutes = seconds / 60;
        long hours = totalMinutes / 60;
        long minutes = totalMinutes % 60;
        Context c = getContext();
        if (hours >= 100) return c.getString(R.string.widget_duration_h, hours);
        if (hours > 0) return c.getString(R.string.widget_duration_hm, hours, minutes);
        return c.getString(R.string.widget_duration_m, minutes);
    }

    @Override
    protected void drawContent(@NonNull Canvas canvas, float w, float h) {
        final float pad = dp(config.cols == 1 ? 12 : 16);
        if (!permitted) {
            drawNeedAccess(canvas, w, h, pad);
        } else if (config.cols == 1) {
            drawNarrow(canvas, w, h, pad);
        } else if (config.rows == 1) {
            drawWideShort(canvas, w, h, pad);
        } else if (config.cols == 3) {
            drawLandscape(canvas, w, h, pad);
        } else {
            drawStacked(canvas, w, h, pad);
        }
    }

    // 1:2 - badge, headline and a small chart, stacked
    private void drawNarrow(Canvas canvas, float w, float h, float pad) {
        drawBadge(canvas, GLYPH_GAMEPAD, pad, pad, 28);
        float innerW = w - 2 * pad;

        String time = formatDuration(recentTotal);
        float size = fitSizeDp(time, true, innerW, 22, 12);
        float y = drawTextTop(canvas, time, pad, pad + dp(28 + 14), size, true, WHITE, Paint.Align.LEFT, innerW);
        y = drawTextTop(canvas, getContext().getString(R.string.widget_activity_week),
                pad, y + dp(1), 11, false, SOFT, Paint.Align.LEFT, innerW);

        float chartTop = Math.max(y + dp(12), h - pad - dp(92));
        drawChart(canvas, pad, chartTop, w - pad, h - pad);
    }

    // 2:1 - text on the left, chart on the right
    private void drawWideShort(Canvas canvas, float w, float h, float pad) {
        drawBadge(canvas, GLYPH_GAMEPAD, pad, pad, 26);
        float leftW = w * 0.46f - pad;

        float captionTop = h - pad - lineHeight(11, false);
        drawTextTop(canvas, getContext().getString(R.string.widget_activity_week),
                pad, captionTop, 11, false, SOFT, Paint.Align.LEFT, leftW);

        String time = formatDuration(recentTotal);
        float size = fitSizeDp(time, true, leftW, 24, 12);
        drawTextTop(canvas, time, pad, captionTop - lineHeight(size, true) - dp(1),
                size, true, WHITE, Paint.Align.LEFT, leftW);

        drawChart(canvas, w * 0.5f, pad, w - pad, h - pad);
    }

    // 2:2 and 2:3 - header, headline, (stats), chart
    private void drawStacked(Canvas canvas, float w, float h, float pad) {
        float innerW = w - 2 * pad;
        drawHeader(canvas, pad, pad, innerW);

        String time = formatDuration(recentTotal);
        float size = fitSizeDp(time, true, innerW, 34, 16);
        float y = drawTextTop(canvas, time, pad, pad + dp(28 + 12), size, true, WHITE, Paint.Align.LEFT, innerW);
        y = drawTextTop(canvas, getContext().getString(R.string.widget_activity_week),
                pad, y, 12, false, SOFT, Paint.Align.LEFT, innerW);

        if (config.rows >= 3) {
            y += dp(12);
            y = drawStat(canvas, getContext().getString(R.string.widget_activity_all),
                    formatDuration(allTime), pad, w - pad, y);
            y = drawStat(canvas, getContext().getString(R.string.widget_activity_today),
                    formatDuration(daily[today]), pad, w - pad, y);
            y = drawStat(canvas, getContext().getString(R.string.widget_activity_top),
                    topName == null ? "—" : topName, pad, w - pad, y);
        }
        drawChart(canvas, pad, y + dp(14), w - pad, h - pad);
    }

    // 3:2 - text and stats on the left, bigger chart on the right
    private void drawLandscape(Canvas canvas, float w, float h, float pad) {
        float leftW = w * 0.42f - pad;
        drawHeader(canvas, pad, pad, leftW);

        String time = formatDuration(recentTotal);
        float size = fitSizeDp(time, true, leftW, 34, 16);
        float y = drawTextTop(canvas, time, pad, pad + dp(28 + 12), size, true, WHITE, Paint.Align.LEFT, leftW);
        drawTextTop(canvas, getContext().getString(R.string.widget_activity_week),
                pad, y, 12, false, SOFT, Paint.Align.LEFT, leftW);

        float statsTop = h - pad - dp(44);
        statsTop = drawStat(canvas, getContext().getString(R.string.widget_activity_all),
                formatDuration(allTime), pad, pad + leftW, statsTop);
        drawStat(canvas, getContext().getString(R.string.widget_activity_today),
                formatDuration(daily[today]), pad, pad + leftW, statsTop);

        drawChart(canvas, w * 0.48f, pad, w - pad, h - pad);
    }

    private void drawNeedAccess(Canvas canvas, float w, float h, float pad) {
        Context c = getContext();
        if (config.rows == 1) {
            drawBadge(canvas, GLYPH_GAMEPAD, pad, (h - dp(28)) / 2f, 28);
            float x = pad + dp(38);
            float y = drawWrapped(canvas, c.getString(R.string.widget_activity_need_access),
                    x, h / 2f - dp(28), w - x - pad, 14, true, WHITE, 2);
            drawWrapped(canvas, c.getString(R.string.widget_activity_tap_allow),
                    x, y + dp(3), w - x - pad, 11, false, SOFT, 1);
            return;
        }
        drawBadge(canvas, GLYPH_GAMEPAD, pad, pad, 28);
        float innerW = w - 2 * pad;
        float y = drawWrapped(canvas, c.getString(R.string.widget_activity_need_access),
                pad, pad + dp(28 + 14), innerW, config.cols == 1 ? 13 : 16, true, WHITE, 3);
        drawWrapped(canvas, c.getString(R.string.widget_activity_tap_allow),
                pad, y + dp(4), innerW, 12, false, SOFT, 2);
    }

    /** Badge and title, in a row */
    private void drawHeader(Canvas canvas, float x, float y, float maxWidth) {
        drawBadge(canvas, GLYPH_GAMEPAD, x, y, 28);
        float textX = x + dp(28 + 8);
        float textTop = y + (dp(28) - lineHeight(12, true)) / 2f;
        drawTextTop(canvas, getContext().getString(R.string.widget_activity_title),
                textX, textTop, 12, true, SOFT, Paint.Align.LEFT, maxWidth - dp(28 + 8));
    }

    /** One "label ..... value" line. Returns the y position of the next line. */
    private float drawStat(Canvas canvas, String label, String value, float left, float right, float top) {
        float labelWidth = measureText(label, 12, false);
        drawTextTop(canvas, label, left, top, 12, false, SOFT, Paint.Align.LEFT, 0);
        drawTextTop(canvas, value, right, top, 12, true, WHITE, Paint.Align.RIGHT,
                Math.max(dp(20), right - left - labelWidth - dp(8)));
        return top + dp(22);
    }

    /** Monday to Sunday, with today highlighted. */
    private void drawChart(Canvas canvas, float left, float top, float right, float bottom) {
        final float labelHeight = dp(16);
        final float baseline = bottom - labelHeight;
        final float areaWidth = right - left;
        final float barWidth = Math.min(dp(18), areaWidth / (DAYS + (DAYS - 1) * 0.55f));
        final float gap = (areaWidth - barWidth * DAYS) / (DAYS - 1);
        final float maxHeight = Math.max(barWidth, baseline - top);

        // Keep short sessions near the baseline, then expand in whole-hour steps.
        long max = 2 * 3600L;
        for (long v : daily) max = Math.max(max, v);
        max = ((max + 3599) / 3600) * 3600;

        float previousY = baseline;
        for (int i = 0; i < DAYS; i++) {
            float x = left + i * (barWidth + gap);
            boolean current = i == today;
            boolean meter = config.style == WidgetConfig.METER;
            boolean line = config.style == WidgetConfig.MINIMAL;
            float radius = meter ? dp(1) : barWidth / 2f;
            float height = daily[i] > 0 ? Math.max(dp(4), maxHeight * daily[i] / max) : 0;
            int color = current ? WHITE : config.colorAccent();
            float cx = x + barWidth / 2f;
            if (line) {
                float y = baseline - dp(3) - height * (maxHeight - dp(6)) / maxHeight;
                if (i > 0 && i <= today && daily[i - 1] > 0 && daily[i] > 0) {
                    Paint pen = scratchPaint();
                    pen.setStrokeWidth(dp(2));
                    pen.setColor(config.colorAccent());
                    canvas.drawLine(cx - barWidth - gap, previousY, cx, y, pen);
                }
                scratchPaint().setColor(i > today ? 0x55FFFFFF : color);
                canvas.drawCircle(cx, y, dp(current ? 3.5f : 2), scratchPaint());
                previousY = y;
            } else if (config.style == WidgetConfig.OUTLINE) {
                int dots = Math.max(3, (int) (maxHeight / dp(10)));
                float step = maxHeight / dots;
                float r = Math.min(barWidth, step) * 0.34f;
                for (int tick = 0; tick < dots; tick++) {
                    scratchPaint().setColor(tick * step < height ? color : 0x33FFFFFF);
                    canvas.drawCircle(cx, baseline - (tick + 0.5f) * step, r, scratchPaint());
                }
            } else if (meter) {
                int ticks = Math.max(3, (int) (maxHeight / dp(8)));
                float step = maxHeight / ticks;
                for (int tick = 0; tick < ticks; tick++) {
                    float y = baseline - tick * step;
                    fillRound(canvas, x, y - step + dp(1), x + barWidth, y, radius,
                            tick * step < height ? color : 0x22FFFFFF);
                }
            } else {
                fillRound(canvas, x, baseline - maxHeight, x + barWidth, baseline,
                        radius, current ? 0x55FFFFFF : i > today ? 0x12FFFFFF : 0x28FFFFFF);
                if (height > 0) fillRound(canvas, x, baseline - height,
                        x + barWidth, baseline, radius, color);
            }

            drawTextBaseline(canvas, dayLabels[i], x + barWidth / 2f, bottom - dp(3), 10, current,
                    current ? WHITE : i > today ? 0x66FFFFFF : 0xCCFFFFFF, Paint.Align.CENTER);
        }
    }
}
