package com.threethan.launchercore.metadata;

import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;

import com.threethan.launchercore.Core;
import com.threethan.launchercore.lib.StringLib;
import com.threethan.launchercore.util.App;
import com.threethan.launchercore.util.Platform;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * This abstract class is dedicated to downloading icons from online repositories
 * for apps and added websites.
 * <p>
 * Its functions are called by the Icon class. If no downloadable icon is found,
 * the Icon class will then decide on the icon to be used.
 */
public abstract class IconUpdater {
    // Special repository urls which take priority
    private static final String[] PRIORITY_URLS_SQUARE = {
            "https://raw.githubusercontent.com/threethan/QuestLauncherImages/main/icon/%s.jpg",
    };
    private static final String[] PRIORITY_URLS_BANNER = {
            "https://raw.githubusercontent.com/threethan/QuestLauncherImages/main/banner/%s.jpg",
    };
    // Type of image to retrieve from https://github.com/threethan/MetaMetadata
    private static final String IMAGE_TYPE_SQUARE = "icon";
    private static final String IMAGE_TYPE_BANNER = "landscape";

    // Repository URLs are used if metadata fails to return an icon
    // Each URL will be tried in order: the first with a file matching the package name will be used
    private static final String[] FALLBACK_URLS_SQUARE = {
            "https://raw.githubusercontent.com/veticia/binaries/main/icons/%s.png",
            "https://files.cocaine.trade/LauncherIcons/oculus_icon/%s.png"
    };
    private static final String[] FALLBACK_URLS_BANNER = {
            "https://raw.githubusercontent.com/veticia/binaries/main/banners/%s.png",
            "https://files.cocaine.trade/LauncherIcons/oculus_landscape/%s.png"
    };
    // Instead of matching a package name, websites match their TLD
    private static final String[] ICON_URLS_WEB = {
            "https://www.google.com/s2/favicons?domain=%s&sz=256", // Provides high-res icons
            "https://%s/favicon.ico", // The standard directory for a website's icon to be placed
    };
    private static final java.util.Map<String, List<Consumer<Drawable>>> pending = new java.util.HashMap<>();

    /**
     * Stores the time when we're next allowed to try to download an icon for a package.
     * <p>
     * Downloads are NOT automatically called at this time, but will be called asynchronously
     * when the icon is next checked/displayed.
     * <p>
     * Since this isn't stored persistently, all icons will be rechecked when the app is fully quit.
     * This is a non-issue on LL since the LauncherService stays open persistently.
     */
    public static final ConcurrentHashMap<String, Long> nextCheckByPackageMs = new ConcurrentHashMap<>();

    // How many minutes before we can recheck/redownload an icon
    private static final long ICON_CHECK_TIME_MINUTES = 3;
    public static final ExecutorService executorService = java.util.concurrent.Executors.newFixedThreadPool(5);

    // A re-bound tile and the details window must both receive the same completed request.
    public static void check(ApplicationInfo app, Consumer<Drawable> callback) {
        if (StringLib.isSearchUrl(app.packageName)) return;
        final boolean banner = App.isBanner(app);
        final String key = IconLoader.iconCacheKey(app);
        final File iconFile = IconLoader.iconCacheFileForApp(app);
        final File custom = IconLoader.iconCustomFileForApp(app);
        synchronized (pending) {
            if (custom.exists()) return;
            List<Consumer<Drawable>> waiting = pending.get(key);
            if (waiting != null) {
                waiting.add(callback);
                return;
            }
            if (System.currentTimeMillis() < nextCheckByPackageMs.getOrDefault(key, 0L)) return;
            waiting = new ArrayList<>();
            waiting.add(callback);
            pending.put(key, waiting);
        }
        executorService.execute(() -> {
            Bitmap result = null;
            try {
                result = download(app, banner, iconFile);
            } catch (RuntimeException e) {
                android.util.Log.w("IconUpdater", "Could not load artwork for " + key, e);
            } finally {
                List<Consumer<Drawable>> waiting;
                synchronized (pending) {
                    waiting = pending.remove(key);
                    if (result == null)
                        nextCheckByPackageMs.put(key, System.currentTimeMillis() + ICON_CHECK_TIME_MINUTES * 60000);
                }
                if (result != null && !custom.exists() && key.equals(IconLoader.iconCacheKey(app))) {
                    Drawable image = new BitmapDrawable(Core.context().getResources(), result);
                    for (Consumer<Drawable> listener : waiting) listener.accept(image);
                }
            }
        });
    }

    private static @Nullable Bitmap download(ApplicationInfo app, boolean banner, File file) {
        final String name = getDownloadString(app);
        final boolean web = App.isWebsite(app.packageName);
        if (!web) {
            if (banner && Platform.isVr()) {
                if ("com.zoync.RoomScanExporterPro".equalsIgnoreCase(name)) {
                    Bitmap cover = downloadIconFromUrl(
                            "https://img.itch.zone/aW1nLzI5NTg3MzA4LnBuZw==/508x254%23b/t6vJeF.png", file);
                    if (cover != null) return cover;
                }
                String id = storeId(app, name);
                if (id != null) {
                    Bitmap cover = downloadIconFromUrl("https://queststoredb.com/media/"
                            + id + "_cover_landscape.webp", file);
                    if (cover != null) return cover;
                }
            }
            for (String url : banner ? PRIORITY_URLS_BANNER : PRIORITY_URLS_SQUARE) {
                Bitmap b = downloadIconFromUrl(String.format(url, name), file);
                if (b != null) return b;
            }
            if (Platform.isVr()) {
                MetaMetadata.App meta = MetaMetadata.getForPackage(name);
                if (meta != null) {
                    Bitmap b = meta.downloadImage(banner ? IMAGE_TYPE_BANNER : IMAGE_TYPE_SQUARE, file);
                    if (b != null) return b;
                    if (banner) {
                        b = meta.downloadImage("hero", file);
                        if (b != null) return b;
                    }
                }
            }
        }
        for (String url : web ? ICON_URLS_WEB : (banner ? FALLBACK_URLS_BANNER : FALLBACK_URLS_SQUARE)) {
            Bitmap b = downloadIconFromUrl(String.format(url, name), file);
            if (b != null) return b;
        }
        return null;
    }

    /**
     * Gets the package name as it should be used for download purposes,
     * may exclude parts of the package name used for app mods or variants
     * which should use the base app's icon
     * @param app ApplicationInfo of the app
     * @return PackageID of the app, optionally modified in some way
     */
    private static @Nullable String storeId(ApplicationInfo app, String pkg) {
        // Some system and sideloaded packages have no public metadata entry.
        String label = StringLib.withoutPreChars(App.getLabel(app)).trim().toLowerCase(java.util.Locale.ROOT);
        String known = switch (label) {
            case "first encounters" -> "6236169136472090";
            case "metro awakening" -> "5096918017089406";
            case "gilla" -> "1440338659156877";
            case "lidar lobsters" -> "23993703916966056";
            case "deskucchi" -> "5872942456118694";
            case "flight unlimited - flight simulator" -> "10048506838538799";
            default -> null;
        };
        if (known != null) return known;
        if (!pkg.matches("[A-Za-z0-9._-]+")) return null;
        java.net.HttpURLConnection connection = null;
        try {
            URL url = new URL("https://raw.githubusercontent.com/threethan/MetaMetadata/main/data/oculus_public/"
                    + pkg + ".json");
            connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(5000);
            try (android.util.JsonReader reader = new android.util.JsonReader(
                    new java.io.InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                reader.beginObject();
                while (reader.hasNext()) {
                    if ("id".equals(reader.nextName())) {
                        String id = reader.nextString();
                        return id.matches("[0-9]{8,22}") ? id : null;
                    }
                    reader.skipValue();
                }
            }
        } catch (IOException | IllegalStateException ignored) {
            // Continue with the other artwork sources.
        } finally {
            if (connection != null) connection.disconnect();
        }
        return null;
    }

    private static String getDownloadString(ApplicationInfo app) {
        if (App.isWebsite(app.packageName)) return StringLib.baseUrl(app.packageName);
        return app.packageName.replace(".mrf.", ".").replace("://", "");
    }

    /**
     * Downloads an icon from a given url and saves it using saveStream()
     * @return True if icon was downloaded and saved successfully
     */
    static @Nullable Bitmap downloadIconFromUrl(String url, File iconFile) {
        java.net.HttpURLConnection connection = null;
        try {
            android.net.TrafficStats.setThreadStatsTag(1);
            connection = (java.net.HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(10000);

            Bitmap bitmap;
            try (InputStream inputStreamWithTimeout = connection.getInputStream()) {
                bitmap = saveStream(inputStreamWithTimeout, iconFile);
            }
            return bitmap;
        } catch (IOException ignored) {} finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return null;
    }
    /**
     * Saves an input stream used to download a bitmap to an actual file, applying webp compression.
     * @return A bitmap if the stream was different and has been saved
     */
    private static @Nullable Bitmap saveStream(InputStream inputStream, File outputFile) {
        try {
            final Bitmap bitmap = BitmapFactory.decodeStream(inputStream);
            if (bitmap == null || bitmap.getHeight() < 10) {
                return null;
            }
            boolean banner = outputFile.getName().endsWith("-banner-v2.webp");
            if (banner && (bitmap.getWidth() < bitmap.getHeight() * 1.3f || bitmap.getWidth() < 160))
                return null;
            return IconLoader.compressAndSaveBitmap(outputFile, bitmap);
        } catch (Exception e) {
            //noinspection CallToPrintStackTrace
            e.printStackTrace();
            return null;
        }
    }
}