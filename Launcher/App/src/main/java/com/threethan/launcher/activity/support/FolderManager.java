package com.threethan.launcher.activity.support;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;
import android.util.Log;

import androidx.annotation.Nullable;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.sync.SyncCoordinator;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.util.App;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;














public abstract class FolderManager {
    private static final String TAG = "FolderManager";
    public static final String PREFIX = "folder://";

    private static final String KEY_IDS = "KEY_FOLDER_IDS";
    private static final String KEY_NAME = "KEY_FOLDER_NAME_";
    private static final String KEY_APPS = "KEY_FOLDER_APPS_";

    
    public static final class Folder {
        public final String id;
        public final String name;
        public final List<String> apps;

        Folder(String id, String name, List<String> apps) {
            this.id = id;
            this.name = name;
            this.apps = apps;
        }
    }

    private static final class Entry {
        final String id;
        String name;
        final List<String> apps = new ArrayList<>();

        Entry(String id, String name) {
            this.id = id;
            this.name = name;
        }

        Folder snapshot() {
            return new Folder(id, name, new ArrayList<>(apps));
        }
    }

    private static final Map<String, Entry> folders = new LinkedHashMap<>();
    private static final Map<String, Drawable> iconCache = new HashMap<>();
    private static DataStoreEditor store;
    private static boolean loaded = false;
    
    private static int version = 0;

    public static boolean isFolder(@Nullable String packageName) {
        return packageName != null && packageName.startsWith(PREFIX);
    }

    // ---------------------------------------------------------------------------------------------
    

    private static void ensureLoaded() {
        if (loaded) return;
        try {
            final Context context = Core.context();
            store = SyncCoordinator.getSortDataStore(context);
            final Set<String> ids = store.getStringSet(KEY_IDS, new HashSet<>());
            folders.clear();
            for (String id : ids) {
                if (!isFolder(id)) continue;
                final Entry entry = new Entry(id, store.getString(KEY_NAME + id, ""));
                final String raw = store.getString(KEY_APPS + id, "");
                for (String pkg : raw.split("\n"))
                    if (!pkg.isEmpty() && !entry.apps.contains(pkg)) entry.apps.add(pkg);
                folders.put(id, entry);
            }
            loaded = true;
        } catch (Exception e) {
            Log.e(TAG, "Could not load folders", e);
        }
    }

    private static void save(Entry entry) {
        if (store == null) return;
        store.putString(KEY_NAME + entry.id, entry.name);
        store.putString(KEY_APPS + entry.id, String.join("\n", entry.apps));
        saveIds();
    }

    private static void saveIds() {
        if (store == null) return;
        store.putStringSet(KEY_IDS, new HashSet<>(folders.keySet()));
    }

    public static synchronized void changed() {
        version++;
        iconCache.clear();
        AppListCache.invalidate();
    }

    // ---------------------------------------------------------------------------------------------
    

    public static synchronized int getVersion() {
        ensureLoaded();
        return version;
    }

    public static synchronized boolean hasFolders() {
        ensureLoaded();
        return !folders.isEmpty();
    }

    public static synchronized @Nullable Folder get(String id) {
        ensureLoaded();
        final Entry entry = folders.get(id);
        return entry == null ? null : entry.snapshot();
    }

    public static synchronized List<Folder> getAll() {
        ensureLoaded();
        final List<Folder> out = new ArrayList<>();
        for (Entry entry : folders.values()) out.add(entry.snapshot());
        return out;
    }

    
    public static synchronized String getName(String id, String fallback) {
        ensureLoaded();
        final Entry entry = folders.get(id);
        if (entry == null || entry.name == null || entry.name.trim().isEmpty()) return fallback;
        return entry.name;
    }

    
    public static synchronized Set<String> allMembers() {
        ensureLoaded();
        final Set<String> out = new HashSet<>();
        for (Entry entry : folders.values()) out.addAll(entry.apps);
        return out;
    }

    
    public static synchronized @Nullable String folderOf(String packageName) {
        ensureLoaded();
        for (Entry entry : folders.values())
            if (entry.apps.contains(packageName)) return entry.id;
        return null;
    }

    
    public static synchronized List<ApplicationInfo> asApplicationInfos() {
        ensureLoaded();
        final List<ApplicationInfo> out = new ArrayList<>();
        for (Entry entry : folders.values()) {
            final ApplicationInfo info = new ApplicationInfo();
            info.packageName = entry.id;
            out.add(info);
        }
        return out;
    }

    
    public static synchronized @Nullable Drawable getCachedIcon(String key) {
        return iconCache.get(key);
    }

    public static synchronized void putCachedIcon(String key, int versionAtStart, Drawable icon) {
        if (versionAtStart == version) iconCache.put(key, icon);
    }

    // ---------------------------------------------------------------------------------------------
    

    private static boolean isNormalGroup(String group) {
        return group != null && !Settings.HIDDEN_GROUP.equals(group)
                && !Settings.UNSUPPORTED_GROUP.equals(group);
    }

    
    public static @Nullable String groupOfApp(String packageName) {
        for (Map.Entry<String, Set<String>> e : SettingsManager.getGroupAppsMap().entrySet())
            if (isNormalGroup(e.getKey()) && e.getValue() != null
                    && e.getValue().contains(packageName)) return e.getKey();
        return null;
    }

    private static String groupOfFolder(String id) {
        final String group = groupOfApp(id);
        return group != null ? group : SettingsManager.getDefaultGroupFor(App.Type.PHONE);
    }

    private static void putInGroup(Map<String, Set<String>> gam, String pkg, String group) {
        for (Set<String> set : gam.values()) if (set != null) set.remove(pkg);
        Set<String> target = gam.get(group);
        if (target == null) {
            target = new HashSet<>();
            gam.put(group, target);
        }
        target.add(pkg);
    }

    // ---------------------------------------------------------------------------------------------
    

    




    public static synchronized @Nullable String create(String name, Collection<String> packages,
                                                       @Nullable String group) {
        ensureLoaded();
        final List<String> members = new ArrayList<>();
        for (String pkg : packages)
            if (pkg != null && !isFolder(pkg) && !members.contains(pkg)) members.add(pkg);
        if (members.size() < 2) return null;

        if (!isNormalGroup(group)) group = groupOfApp(members.get(0));
        if (!isNormalGroup(group)) group = SettingsManager.getDefaultGroupFor(App.Type.PHONE);

        for (String pkg : members) detach(pkg);

        final String id = PREFIX + UUID.randomUUID().toString().substring(0, 8);
        final Entry entry = new Entry(id, name);
        entry.apps.addAll(members);
        folders.put(id, entry);

        final Map<String, Set<String>> gam = SettingsManager.getGroupAppsMap();
        putInGroup(gam, id, group);
        SettingsManager.setGroupAppsMap(gam);

        save(entry);
        changed();
        return id;
    }

    
    public static synchronized void addApps(String id, Collection<String> packages) {
        ensureLoaded();
        final Entry entry = folders.get(id);
        if (entry == null) return;
        for (String pkg : packages) {
            if (pkg == null || isFolder(pkg) || entry.apps.contains(pkg)) continue;
            detach(pkg);
            entry.apps.add(pkg);
        }
        save(entry);
        changed();
    }

    
    private static void detach(String pkg) {
        final List<String> lonely = new ArrayList<>();
        for (Entry entry : folders.values()) {
            if (entry.apps.remove(pkg)) {
                save(entry);
                if (entry.apps.size() <= 1) lonely.add(entry.id);
            }
        }
        for (String id : lonely) dissolveInternal(id);
    }

    
    public static synchronized void removeApp(String id, String pkg) {
        ensureLoaded();
        final Entry entry = folders.get(id);
        if (entry == null || !entry.apps.remove(pkg)) return;
        final Map<String, Set<String>> gam = SettingsManager.getGroupAppsMap();
        putInGroup(gam, pkg, groupOfFolder(id));
        SettingsManager.setGroupAppsMap(gam);
        if (entry.apps.size() <= 1) dissolveInternal(id);
        else save(entry);
        changed();
    }

    



    public static synchronized void forgetApp(String pkg) {
        ensureLoaded();
        if (folderOf(pkg) == null) return;
        detach(pkg);
        changed();
    }

    
    public static synchronized void dissolve(String id) {
        ensureLoaded();
        if (!folders.containsKey(id)) return;
        dissolveInternal(id);
        changed();
    }

    private static void dissolveInternal(String id) {
        final Entry entry = folders.remove(id);
        if (entry == null) return;
        final Map<String, Set<String>> gam = SettingsManager.getGroupAppsMap();
        final String group = groupOfFolder(id);
        for (String pkg : entry.apps) putInGroup(gam, pkg, group);
        for (Set<String> set : gam.values()) if (set != null) set.remove(id);
        SettingsManager.setGroupAppsMap(gam);

        if (store != null) {
            store.removeString(KEY_NAME + id);
            store.removeString(KEY_APPS + id);
        }
        saveIds();
    }

    public static synchronized void reorder(String id, String pkg, int target) {
        ensureLoaded();
        Entry entry = folders.get(id);
        if (entry == null || !entry.apps.remove(pkg)) return;
        int slot = 0;
        while (slot < entry.apps.size() && target > 0) {
            if (!com.threethan.launcher.activity.SafeSpace.hidden(entry.apps.get(slot))) target--;
            slot++;
        }
        entry.apps.add(slot, pkg);
        save(entry);
        changed();
    }

    public static synchronized void rename(String id, String name) {
        ensureLoaded();
        final Entry entry = folders.get(id);
        if (entry == null) return;
        entry.name = name == null ? "" : name.trim();
        save(entry);
        changed();
    }

    
    public static synchronized void clearAll() {
        ensureLoaded();
        if (store != null) {
            for (String id : folders.keySet()) {
                store.removeString(KEY_NAME + id);
                store.removeString(KEY_APPS + id);
            }
            store.removeStringSet(KEY_IDS);
        }
        folders.clear();
        changed();
    }

    



    public static synchronized void prune(Set<String> existing) {
        ensureLoaded();
        if (folders.isEmpty()) return;
        boolean any = false;
        final List<String> lonely = new ArrayList<>();
        for (Entry entry : folders.values()) {
            if (entry.apps.removeIf(pkg -> !existing.contains(pkg))) {
                any = true;
                save(entry);
            }
            if (entry.apps.size() <= 1) lonely.add(entry.id);
        }
        for (String id : lonely) {
            dissolveInternal(id);
            any = true;
        }
        if (any) changed();
    }

    
    public static List<ApplicationInfo> resolve(Collection<String> packages) {
        final Map<String, ApplicationInfo> byName = new HashMap<>();
        try {
            final LauncherActivity la = LauncherActivity.getForegroundInstance();
            if (la != null) {
                for (ApplicationInfo info : PlatformExt.listInstalledApps(la))
                    byName.put(info.packageName, info);
            } else if (PlatformExt.installedApps != null) {
                for (ApplicationInfo info : PlatformExt.installedApps)
                    byName.put(info.packageName, info);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not list apps while resolving folder content", e);
        }
        final List<ApplicationInfo> out = new ArrayList<>();
        for (String pkg : packages) {
            if (com.threethan.launcher.activity.SafeSpace.hidden(pkg)) continue;
            final ApplicationInfo info = byName.get(pkg);
            out.add(info != null ? info : App.infoFor(pkg));
        }
        return out;
    }
}
