package com.threethan.launcher.activity.view;

import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.metadata.IconLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;








public abstract class FolderIconRenderer {
    private static final int SIZE = 256;
    private static final int MAX_PREVIEW = 9;
    
    private static final long LOAD_TIMEOUT_MS = 1200;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    



    public static void load(ApplicationInfo folderApp, Consumer<Drawable> consumer) {
        final String id = folderApp.packageName;
        final FolderManager.Folder folder = FolderManager.get(id);
        if (folder == null) return;

        final boolean dark = Boolean.TRUE.equals(LauncherActivity.darkMode);
        final List<String> preview = new ArrayList<>();
        for (String idInFolder : folder.apps) {
            if (!com.threethan.launcher.activity.SafeSpace.hidden(idInFolder)) preview.add(idInFolder);
            if (preview.size() == MAX_PREVIEW) break;
        }
        final String key = id + '|' + dark + '|' + String.join(",", preview);

        final Drawable cached = FolderManager.getCachedIcon(key);
        if (cached != null) {
            consumer.accept(cached);
            return;
        }
        final int versionAtStart = FolderManager.getVersion();

        Core.EXECUTOR.submit(() -> {
            try {
                final List<ApplicationInfo> apps = FolderManager.resolve(preview);
                final int n = apps.size();
                final Drawable[] icons = new Drawable[n];
                final boolean[] got = new boolean[n];
                final Object lock = new Object();
                final AtomicBoolean composed = new AtomicBoolean(false);

                final Runnable compose = () -> {
                    final Drawable result;
                    synchronized (lock) {
                        result = new BitmapDrawable(Core.context().getResources(), render(icons, dark));
                    }
                    FolderManager.putCachedIcon(key, versionAtStart, result);
                    if (versionAtStart == FolderManager.getVersion()) consumer.accept(result);
                };

                
                MAIN.postDelayed(() -> {
                    if (composed.compareAndSet(false, true)) Core.EXECUTOR.submit(compose);
                }, LOAD_TIMEOUT_MS);

                for (int i = 0; i < n; i++) {
                    final int index = i;
                    final ApplicationInfo app = apps.get(i);

                    final Drawable fast = IconLoader.peekIcon(app);
                    if (fast != null) {
                        icons[i] = fast;
                        got[i] = true;
                        continue;
                    }
                    IconLoader.loadIcon(app, drawable -> {
                        boolean everyoneReady = true;
                        synchronized (lock) {
                            if (drawable != null) icons[index] = drawable;
                            got[index] = true;
                            for (boolean g : got) if (!g) everyoneReady = false;
                        }
                        
                        if (everyoneReady) {
                            composed.set(true);
                            compose.run();
                        } else if (composed.get()) {
                            compose.run();
                        }
                    });
                }
                boolean allFast = true;
                synchronized (lock) {
                    for (boolean g : got) if (!g) allFast = false;
                }
                if (allFast && composed.compareAndSet(false, true)) compose.run();
            } catch (Exception ignored) {}
        });
    }

    private static Bitmap render(Drawable[] icons, boolean dark) {
        final Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);

        
        final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, SIZE, SIZE,
                dark ? 0xFF4B4F69 : 0xFFEEF0FA,
                dark ? 0xFF2A2C3E : 0xFFCBD0E6,
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, SIZE, SIZE, bg);

        
        // Soft top-down gloss. It has no rounded shape of its own on purpose: the outer corners
        // of the tile come from the icon corner radius setting, and a second rounded outline
        // here made folders look like they had 8 corners
        final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        gloss.setShader(new LinearGradient(0, 0, 0, SIZE,
                dark ? 0x22FFFFFF : 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, SIZE, SIZE, gloss);

        final int count = icons.length;
        final int grid = count <= 4 ? 2 : 3;
        final float pad = SIZE * (grid == 2 ? 0.16f : 0.13f);
        final float gap = SIZE * (grid == 2 ? 0.07f : 0.05f);
        final float cell = (SIZE - 2 * pad - (grid - 1) * gap) / grid;
        final float radius = cell * 0.24f;

        for (int i = 0; i < count && i < grid * grid; i++) {
            final float x = pad + (i % grid) * (cell + gap);
            final float y = pad + (i / grid) * (cell + gap);
            drawCell(canvas, icons[i], x, y, Math.round(cell), radius, dark);
        }
        return bitmap;
    }

    
    private static void drawCell(Canvas canvas, @Nullable Drawable icon, float x, float y,
                                 int cell, float radius, boolean dark) {
        final Bitmap cellBitmap = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888);
        final Canvas cc = new Canvas(cellBitmap);

        if (icon == null) {
            cc.drawColor(dark ? 0xFF5A5E78 : 0xFFB5BAD3);
        } else {
            
            Drawable d = icon;
            if (icon.getConstantState() != null) d = icon.getConstantState().newDrawable().mutate();
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) {
                dw = cell;
                dh = cell;
            }
            final float scale = Math.max(cell / (float) dw, cell / (float) dh);
            final int sw = Math.round(dw * scale);
            final int sh = Math.round(dh * scale);
            final int left = (cell - sw) / 2;
            final int top = (cell - sh) / 2;
            d.setBounds(left, top, left + sw, top + sh);
            d.draw(cc);
        }

        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(new BitmapShader(cellBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.translate(x, y);
        canvas.drawRoundRect(new RectF(0, 0, cell, cell), radius, radius, paint);
        canvas.restore();
        cellBitmap.recycle();
    }
}
