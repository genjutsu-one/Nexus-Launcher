package com.threethan.launcher.helper;


import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.lib.DelayLib;
import com.threethan.launchercore.util.CustomDialog;
import com.threethan.launchercore.util.LcDialog;

import java.util.Calendar;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/** Get basic info related to app/game play time */
public abstract class PlaytimeHelper {
    private static Map<String, UsageStats> cachedUsageStats;
    private static long lastCacheTimestamp = 0;

    /** Internal helper to get all usage stats, cached for 1 second. */
    private static synchronized Map<String, UsageStats> getUsageStatsMap() {
        if (!hasUsagePermission()) return null;
        long now = System.currentTimeMillis();
        if (cachedUsageStats != null && (now - lastCacheTimestamp) < 1000) {
            return cachedUsageStats;
        }

        UsageStatsManager usageStatsManager = (UsageStatsManager)
                Core.context().getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) return null;

        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.YEAR, -10);
        long startTime = calendar.getTimeInMillis();
        calendar.add(Calendar.YEAR, 11); // now + 1 year for buffer
        long endTime = calendar.getTimeInMillis();

        cachedUsageStats = usageStatsManager.queryAndAggregateUsageStats(startTime, endTime);
        lastCacheTimestamp = now;
        return cachedUsageStats;
    }

    private static Long getTotalSeconds(String pkgName) {
        Map<String, UsageStats> statsMap = getUsageStatsMap();
        if (statsMap == null) return 0L;
        UsageStats stats = statsMap.get(pkgName);
        long total = (stats == null ? 0 : stats.getTotalTimeInForeground()) / 1000;
        total += QuestGameTuner.getUsageOffset(pkgName) * 60L;
        return total;
    }
    private static final ExecutorService executorService = Core.EXECUTOR;
    public static void getPlaytime(String pkgName, Consumer<String> onTotalPlaytime) {
        if (!hasUsagePermission()) return;
        if (pkgName.equals(QuestGameTuner.PKG_NAME))
            onTotalPlaytime.accept(Core.context().getString(R.string.tuner_options));
        else executorService.submit(() -> {
            Long seconds = getTotalSeconds(pkgName);
            onTotalPlaytime.accept(formatSeconds(seconds));
        });
    }

    /** Play time summary for a set of apps, used by the activity widget */
    public static class GameStats {
        /** Seconds played on each of the last days, oldest first. The last entry is today. */
        public long[] daily;
        public long recentTotal;
        public long allTime;
        public String topPackage;
        public long topSeconds;
        /** Seconds each app was used today */
        final Map<String, Long> dailyByPackageToday = new HashMap<>();
    }

    /**
     * Collects play time of the given apps over the last few days, plus their all-time total.
     * Slow: call off the main thread.
     * @return Stats, or null if usage access hasn't been granted
     */
    public static GameStats getGameStats(Collection<String> packageNames, int days) {
        if (!hasUsagePermission()) return null;
        UsageStatsManager usageStatsManager = (UsageStatsManager)
                Core.context().getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) return null;

        GameStats stats = new GameStats();
        stats.daily = new long[days];
        Map<String, Long> perPackage = new HashMap<>();

        Calendar dayStart = Calendar.getInstance();
        dayStart.set(Calendar.HOUR_OF_DAY, 0);
        dayStart.set(Calendar.MINUTE, 0);
        dayStart.set(Calendar.SECOND, 0);
        dayStart.set(Calendar.MILLISECOND, 0);
        dayStart.add(Calendar.DAY_OF_YEAR, -(days - 1));

        for (int i = 0; i < days; i++) {
            long start = dayStart.getTimeInMillis();
            dayStart.add(Calendar.DAY_OF_YEAR, 1);
            long end = Math.min(dayStart.getTimeInMillis(), System.currentTimeMillis() + 1);

            Map<String, UsageStats> dayStats = usageStatsManager.queryAndAggregateUsageStats(start, end);
            if (dayStats == null) continue;
            for (String pkg : packageNames) {
                UsageStats usage = dayStats.get(pkg);
                if (usage == null) continue;
                long seconds = usage.getTotalTimeInForeground() / 1000;
                stats.daily[i] += seconds;
                perPackage.merge(pkg, seconds, Long::sum);
                if (i == days - 1) stats.dailyByPackageToday.put(pkg, seconds);
            }
            if (i == days - 1) addLiveToday(usageStatsManager, start, end, packageNames, stats, perPackage);
            stats.recentTotal += stats.daily[i];
        }

        for (Map.Entry<String, Long> entry : perPackage.entrySet()) {
            if (entry.getValue() > stats.topSeconds) {
                stats.topSeconds = entry.getValue();
                stats.topPackage = entry.getKey();
            }
        }
        for (String pkg : packageNames) stats.allTime += getTotalSeconds(pkg);
        return stats;
    }

    /**
     * The daily totals from the system are only written to disk now and then, so they lag behind
     * by a while. Today is therefore also counted from the raw foreground events, which are live;
     * whichever number is higher is the more recent one.
     */
    @SuppressWarnings("deprecation")
    private static void addLiveToday(UsageStatsManager usageStatsManager, long start, long end,
                                     Collection<String> packageNames, GameStats stats,
                                     Map<String, Long> perPackage) {
        Set<String> wanted = new HashSet<>(packageNames);
        Map<String, Long> millis = new HashMap<>();
        Map<String, Long> openSince = new HashMap<>();
        Map<String, Integer> openCount = new HashMap<>();

        UsageEvents events = usageStatsManager.queryEvents(start, end);
        if (events == null) return;
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            String pkg = event.getPackageName();
            if (!wanted.contains(pkg)) continue;

            int open = openCount.getOrDefault(pkg, 0);
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                if (open == 0) openSince.put(pkg, event.getTimeStamp());
                openCount.put(pkg, open + 1);
            } else if (event.getEventType() == UsageEvents.Event.MOVE_TO_BACKGROUND && open > 0) {
                openCount.put(pkg, open - 1);
                if (open == 1) millis.merge(pkg, event.getTimeStamp() - openSince.get(pkg), Long::sum);
            }
        }
        // Still in the foreground right now
        for (Map.Entry<String, Integer> entry : openCount.entrySet())
            if (entry.getValue() > 0) millis.merge(entry.getKey(), end - openSince.get(entry.getKey()), Long::sum);

        // Per app, keep the larger of the two readings for today
        long todayTotal = 0;
        Set<String> seen = new HashSet<>(millis.keySet());
        for (String pkg : seen) {
            long live = millis.get(pkg) / 1000;
            long recorded = stats.dailyByPackageToday.getOrDefault(pkg, 0L);
            long best = Math.max(live, recorded);
            if (best > recorded) perPackage.merge(pkg, best - recorded, Long::sum);
            stats.dailyByPackageToday.put(pkg, best);
        }
        for (long seconds : stats.dailyByPackageToday.values()) todayTotal += seconds;
        stats.daily[stats.daily.length - 1] = todayTotal;
    }

    public static Long getLastOpenedTime(String pkgName) {
        Map<String, UsageStats> statsMap = getUsageStatsMap();
        if (statsMap == null) return 0L;
        UsageStats stats = statsMap.get(pkgName);
        return stats == null ? 0L : stats.getLastTimeUsed();
    }
    public static Long getInstalledTime(String pkgName) {
        try {
            return Core.context().getPackageManager().getPackageInfo(pkgName, 0).firstInstallTime;
        } catch (PackageManager.NameNotFoundException e) {
            return 0L;
        }
    }
    private static String formatSeconds(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours > 99) {
            return String.format(Locale.US, "%03dh", hours);
        } else {
            return String.format(Locale.US, "%02d:%02d", hours, minutes);
        }
    }

    public static boolean hasUsagePermission() {
        AppOpsManager appOps = (AppOpsManager) Core.context().getSystemService(Context.APP_OPS_SERVICE);
        int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), Core.context().getPackageName())
                : appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), Core.context().getPackageName());
        return (mode == AppOpsManager.MODE_ALLOWED);
    }

    public static void requestPermission() {
        Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        intent.setPackage("com.android.settings");
        LauncherActivity activity = LauncherActivity.getForegroundInstance();
        if (activity != null)
            try {
                activity.startActivity(intent);
            } catch (Exception e) {
                LcDialog.toast("Usage permission settings are unavailable");
            }
        else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Core.context().startActivity(intent);
        }
    }
    /** Used to detect double presses */
    private static boolean hasJustShownToast = false;

    /** Opens an app's usage charts, if possible. Otherwise, prompts the user appropriately. */
    public static void openFor(String packageName) {
        if (hasUsagePermission()) {
            if (QuestGameTuner.isInstalled()) QuestGameTuner.chartApp(packageName);
            else {
                if (hasJustShownToast) QuestGameTuner.openInfoDialog();
                else {
                    LcDialog.toast(Core.context().getString(R.string.playtime_charts_warn));
                    hasJustShownToast = true;
                    DelayLib.delayed(() -> hasJustShownToast = false);
                }
            }
        } else {
            Context fi = LauncherActivity.getForegroundInstance();
            new CustomDialog.Builder(fi == null ? Core.context() : fi)
                    .setTitle(R.string.request_playtime_title)
                    .setMessage(R.string.request_playtime_msg)
                    .setNegativeButton(R.string.cancel, (d,v) -> d.dismiss())
                    .setPositiveButton(R.string.open_usage, (d,v) -> {
                        PlaytimeHelper.requestPermission();
                        d.dismiss();
                    }).show();
        }
    }
}
