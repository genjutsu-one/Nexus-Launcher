package com.threethan.launcher.activity.support;

import android.content.pm.ApplicationInfo;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;









public final class AppListCache {
    private AppListCache() {}

    private static final Map<String, List<ApplicationInfo>> lists = new ConcurrentHashMap<>();
    private static volatile int version = 0;
    private static String prewarmToken = null;

    
    public static int version() {
        return version;
    }

    
    public static synchronized void invalidate() {
        version++;
        lists.clear();
        prewarmToken = null;
    }

    public static String key(SortHandler.SortMode mode, List<String> groups, Object appSet) {
        final StringBuilder sb = new StringBuilder();
        sb.append(mode == null ? "-" : mode.name()).append('|')
                .append(System.identityHashCode(appSet)).append('|');
        for (String g : groups) sb.append(g).append('\u0001');
        return sb.toString();
    }

    public static @Nullable List<ApplicationInfo> get(String key) {
        return key == null ? null : lists.get(key);
    }

    public static void put(String key, List<ApplicationInfo> list, int versionAtStart) {
        if (key == null || list == null || versionAtStart != version) return;
        lists.put(key, list);
    }

    
    public static synchronized boolean claimPrewarm(String token) {
        if (token.equals(prewarmToken)) return false;
        prewarmToken = token;
        return true;
    }
}
