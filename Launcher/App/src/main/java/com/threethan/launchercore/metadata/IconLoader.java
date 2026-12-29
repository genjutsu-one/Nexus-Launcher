package com.threethan.launchercore.metadata;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.LruCache;

import androidx.annotation.Nullable;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launcher.activity.view.FolderIconRenderer;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.adapter.UtilityApplicationInfo;
import com.threethan.launchercore.lib.ImageLib;
import com.threethan.launchercore.lib.StringLib;
import com.threethan.launchercore.util.App;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/*
    Icon

    This abstract class provides helper functions for getting, setting and saving icons.
    It uses IconRepo in order to request icons from the internet, if applicable
 */

public abstract class IconLoader {
    public static final int SAVED_ICON_HEIGHT = 256;
    public static final int SAVED_ICON_QUALITY = 90;
    public static final int BANNER_WIDTH = 768;
    public static final String ICON_CACHE_FOLDER = "/icon-cache";
    public static final Map<String, SoftReference<Drawable>> cachedIcons = new ConcurrentHashMap<>();
    public static final Object ICON_CUSTOM_FOLDER = "/icon-custom";



    




    private static final LruCache<String, Drawable> strongIcons = new LruCache<>(24 * 1024) {
        @Override
        protected int sizeOf(String key, Drawable value) {
            if (value instanceof BitmapDrawable bd && bd.getBitmap() != null)
                return Math.max(1, bd.getBitmap().getByteCount() / 1024);
            return 64;
        }
    };

    static String iconCacheKey(ApplicationInfo app) {
        String name = App.isWebsite(app.packageName) ? StringLib.baseUrl(app.packageName) : app.packageName;
        return name + (App.isBanner(app) ? ":banner" : ":icon");
    }

    public static void invalidate(ApplicationInfo app) {
        String key = iconCacheKey(app);
        cachedIcons.remove(key);
        strongIcons.remove(key);
        IconUpdater.nextCheckByPackageMs.remove(key);
    }

    



    public static @Nullable Drawable peekIcon(ApplicationInfo app) {
        if (app == null || app.packageName == null) return null;
        try {
            final String key = iconCacheKey(app);
            
            if (!cachedIcons.containsKey(key)) {
                strongIcons.remove(key);
                return null;
            }
            return strongIcons.get(key);
        } catch (Exception e) {
            return null;
        }
    }

    private static final ExecutorService prewarmExecutor = Executors.newSingleThreadExecutor(r -> {
        final Thread t = new Thread(r, "icon-prewarm");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    




    public static void prewarmLocal(Collection<ApplicationInfo> apps) {
        final ArrayList<ApplicationInfo> snapshot = new ArrayList<>(apps);
        prewarmExecutor.submit(() -> {
            for (ApplicationInfo app : snapshot) {
                try {
                    if (app == null || app.packageName == null) continue;
                    if (app instanceof UtilityApplicationInfo) continue;
                    if (peekIcon(app) != null) continue;
                    final Drawable icon = loadLocalIcon(app);
                    if (icon == null) continue;
                    final String key = iconCacheKey(app);
                    if (!cachedIcons.containsKey(key)) cachedIcons.put(key, new SoftReference<>(icon));
                    strongIcons.put(key, icon);
                } catch (Throwable ignored) {}
            }
        });
    }

    private static @Nullable Drawable loadLocalIcon(ApplicationInfo app) {
        final File custom = iconCustomFileForApp(app);
        if (custom.exists()) {
            final Drawable d = Drawable.createFromPath(custom.getAbsolutePath());
            if (d != null) return d;
        }
        if ("systemux://settings".equals(app.packageName) || "com.oculus.panelapp.settings".equals(app.packageName))
            return Core.context().getDrawable(R.drawable.nexus_quest_settings);
        if ("com.android.settings".equals(app.packageName))
            return Core.context().getDrawable(R.drawable.nexus_android_settings);
        final File cache = iconCacheFileForApp(app);
        if (cache.exists()) return Drawable.createFromPath(cache.getAbsolutePath());
        return null;
    }

    /**
     * Loads the icon for an app.
     * The callback will be called immediately on this thread,
     * and may also be called on a different thread after a small delay
     * @param app App to get the icon for
     * @param consumer Consumer which handles the icon
     */
    public static void loadIcon(ApplicationInfo app, final Consumer<Drawable> consumer) {
        
        if (FolderManager.isFolder(app.packageName)) {
            FolderIconRenderer.load(app, consumer);
            return;
        }
        // Get synchronous icons for search urls
        if (app.packageName.startsWith("https://") && StringLib.isSearchUrl(app.packageName)) {
            if (app.packageName.startsWith("https://www.google.com/")) {
                consumer.accept(Core.context().getDrawable(R.drawable.ai_google));
                return;
            } else if (app.packageName.startsWith("https://www.youtube.com/")) {
                consumer.accept(Core.context().getDrawable(R.drawable.ai_youtube));
                return;
            } else if (app.packageName.startsWith("https://play.google.com/")) {
                consumer.accept(Core.context().getDrawable(R.drawable.ai_playstore));
                return;
            }
        }

        if (app instanceof UtilityApplicationInfo uApp) {
            consumer.accept(uApp.getDrawable());
            return;
        }
        final String key = iconCacheKey(app);
        SoftReference<Drawable> ref = cachedIcons.get(key);
        Drawable cached = ref == null ? null : ref.get();
        if (cached != null) {
            consumer.accept(cached);
            return;
        }
        Consumer<Drawable> publish = image -> {
            if (image == null || !key.equals(iconCacheKey(app))) return;
            cachedIcons.put(key, new SoftReference<>(image));
            strongIcons.put(key, image);
            consumer.accept(image);
        };
        Drawable local = loadLocalIcon(app);
        if (local != null) {
            publish.accept(local);
            return;
        }

        // Temporary Android icons must never prevent a later download or retry.
        PackageManager pm = Core.context().getPackageManager();
        boolean banner = App.isBanner(app);
        Drawable image = null;
        try {
            if (banner) image = pm.getApplicationBanner(app);
            if (image == null) image = pm.getApplicationIcon(app);
        } catch (RuntimeException e) {
            Log.w("Icon", "Missing package artwork: " + app.packageName, e);
        }
        if (image == null || image.getIntrinsicWidth() <= 0) image = pm.getDefaultActivityIcon();
        if (banner && image.getIntrinsicWidth() < image.getIntrinsicHeight() * 1.3f) {
            File previous = new File(Core.context().getApplicationInfo().dataDir + ICON_CACHE_FOLDER,
                    cacheName(app) + "-banner.webp");
            Drawable old = previous.exists() ? Drawable.createFromPath(previous.getPath()) : null;
            image = old != null && old.getIntrinsicWidth() >= old.getIntrinsicHeight() * 1.3f
                    ? old : fallbackBanner(app, image);
        }
        consumer.accept(image);
        IconUpdater.check(app, publish);
    }

    /** Keep a square package icon at a sensible size and identify games with generic engine icons. */
    private static Drawable fallbackBanner(ApplicationInfo app, Drawable source) {
        Bitmap bitmap = Bitmap.createBitmap(512, 288, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        int accent = android.graphics.Color.HSVToColor(new float[] {
                Math.floorMod(app.packageName.hashCode(), 360), 0.55f, 0.43f });
        android.graphics.Paint wash = new android.graphics.Paint();
        wash.setShader(new android.graphics.LinearGradient(0, 0, 448, 288, accent, 0xff161821,
                android.graphics.Shader.TileMode.CLAMP));
        canvas.drawPaint(wash);
        Drawable.ConstantState state = source.getConstantState();
        Drawable icon = state == null ? source : state.newDrawable(Core.context().getResources()).mutate();
        int size = 148;
        int left = (512 - size) / 2;
        int top = (204 - size) / 2;
        icon.setBounds(left, top, left + size, top + size);
        canvas.save();
        android.graphics.Path outline = new android.graphics.Path();
        outline.addRoundRect(left, top, left + size, top + size, 30, 30, android.graphics.Path.Direction.CW);
        canvas.clipPath(outline);
        try {
            icon.draw(canvas);
        } catch (RuntimeException e) {
            Log.w("Icon", "Cannot draw " + app.packageName, e);
        }
        canvas.restore();
        android.text.TextPaint paint = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setColor(0xfff4f4f6);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(32);
        String label = StringLib.withoutPreChars(App.getLabel(app));
        if (label.isEmpty()) label = app.packageName;
        while (paint.getTextSize() > 23 && paint.measureText(label) > 468)
            paint.setTextSize(paint.getTextSize() - 1);
        canvas.drawText(android.text.TextUtils.ellipsize(label, paint, 468,
                android.text.TextUtils.TruncateAt.END).toString(), 256, 244, paint);
        return new BitmapDrawable(Core.context().getResources(), bitmap);
    }

    /** @return The file location which should be used for the applications cache file */
    public static File iconCacheFileForApp(ApplicationInfo app) {
        String cacheName = cacheName(app);
        final boolean banner = App.isBanner(app);
        return new File(Core.context().getApplicationInfo().dataDir + ICON_CACHE_FOLDER,
                cacheName + (banner ? "-banner-v2" : "") + ".webp");
    }
    public static File iconCustomFileForApp(ApplicationInfo app) {
        String cacheName = cacheName(app);
        final boolean banner = App.isBanner(app);
        return new File(Core.context().getApplicationInfo().dataDir + ICON_CUSTOM_FOLDER,
                cacheName + (banner ? "-banner" : "") + ".webp");
    }
    public static String cacheName(ApplicationInfo app) {
        if (App.getType(app.packageName) == App.Type.WEB)
            return StringLib.toValidFilename(StringLib.baseUrl(app.packageName));
        return StringLib.toValidFilename(app.packageName);
    }
    public static void saveIconDrawableExternal(Drawable icon, ApplicationInfo app) {
        try {
            Bitmap bitmap = ImageLib.bitmapFromDrawable(icon);
            if (bitmap == null)
                Log.i("Icon", "Failed to load drawable bitmap for "+app.packageName);
            else {
                String cacheName = cacheName(app);
                File f1 =  new File(Core.context().getApplicationInfo().dataDir + ICON_CUSTOM_FOLDER,
                        cacheName + ".webp");
                File f2 =  new File(Core.context().getApplicationInfo().dataDir + ICON_CUSTOM_FOLDER,
                        cacheName + "-banner" + ".webp");
                compressAndSaveBitmap(f1,bitmap);
                compressAndSaveBitmap(f2,bitmap);
            }
        } catch (Exception e) {
            Log.i("Icon", "Exception while converting file " + app.packageName, e);
        }
    }
    public static Bitmap compressAndSaveBitmap(File file, Bitmap bitmap) {
        int limit = file.getName().contains("-banner") ? BANNER_WIDTH : SAVED_ICON_HEIGHT;
        Bitmap resized = Math.max(bitmap.getWidth(), bitmap.getHeight()) > limit
                ? ImageLib.getResizedBitmap(bitmap, limit) : bitmap;
        android.util.AtomicFile destination = new android.util.AtomicFile(file);
        FileOutputStream output = null;
        try {
            Objects.requireNonNull(file.getParentFile()).mkdirs();
            output = destination.startWrite();
            if (!resized.compress(Bitmap.CompressFormat.WEBP, SAVED_ICON_QUALITY, output))
                throw new IOException("Image compression failed");
            destination.finishWrite(output);
        } catch (IOException e) {
            destination.failWrite(output);
            Log.e("Icon", "Could not cache artwork", e);
        }
        return resized;
    }
}
