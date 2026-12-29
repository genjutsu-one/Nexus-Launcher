package com.threethan.launcher.activity.view;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.threethan.launchercore.Core;
import com.threethan.launchercore.util.Platform;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A version of ImageView specifically for showing app icons.
 * Intended to be slightly lighter weight than a full ImageView.
 * Caches a bitmap of the drawable at the correct size to avoid re-scaling on every,
 * and implements parallax w/ translationZ & an assigned parallax parent.
 */
public class LauncherAppImageView extends ImageView {
    private Drawable drawable;
    private long renderId;

    
    private static final class BitmapKey {
        final Drawable drawable;
        final int w, h;
        BitmapKey(Drawable drawable, int w, int h) {
            this.drawable = drawable;
            this.w = w;
            this.h = h;
        }
        @Override public boolean equals(Object o) {
            return o instanceof BitmapKey k && k.drawable == drawable && k.w == w && k.h == h;
        }
        @Override public int hashCode() {
            return (System.identityHashCode(drawable) * 31 + w) * 31 + h;
        }
    }

    



    private static final LruCache<BitmapKey, Bitmap> BITMAP_CACHE = new LruCache<>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(BitmapKey key, Bitmap value) {
            return value.getByteCount();
        }
    };

    public LauncherAppImageView(Context context) {
        super(context);
    }

    public LauncherAppImageView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public LauncherAppImageView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /** @noinspection unused*/
    public LauncherAppImageView(Context context, @Nullable AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public synchronized void setImageDrawable(@Nullable Drawable drawable) {
        if (super.getDrawable() != null) super.setImageDrawable(null);
        this.drawable = drawable;
        updateAsyncCache();
    }

    private final AtomicBoolean awaitingUpdate = new AtomicBoolean(false);

    /** Updates the cached bitmap asynchronously. */
    private synchronized void updateAsyncCache() {
        final long request = ++renderId;
        if (drawable == null) {
            cacheBitmap = null;
            awaitingUpdate.set(false);
            invalidate();
            return;
        }
        if (isPhone) setBackground(null);

        final int viewWidth = getMeasuredWidth();
        final int viewHeight = getMeasuredHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            
            cacheBitmap = null;
            awaitingUpdate.set(false);
            return;
        }
        final Drawable sourceDrawable = drawable;
        final BitmapKey cacheKey = new BitmapKey(sourceDrawable, viewWidth, viewHeight);
        final Bitmap hit = BITMAP_CACHE.get(cacheKey);
        if (hit != null) {
            
            cacheBitmap = hit;
            awaitingUpdate.set(false);
            postInvalidate(); 
            return;
        }

        cacheBitmap = null;
        awaitingUpdate.set(true);
        invalidate();
        Core.EXECUTOR.submit(() -> {
            try {
                render(sourceDrawable, viewWidth, viewHeight, cacheKey, request);
            } catch (RuntimeException e) {
                android.util.Log.w("LauncherImage", "Cannot render package artwork", e);
                post(() -> {
                    if (renderId != request) return;
                    awaitingUpdate.set(false);
                    drawable = null;
                    super.setImageDrawable(getContext().getPackageManager().getDefaultActivityIcon());
                });
            }
        });
    }

    private void render(Drawable sourceDrawable, int viewWidth, int viewHeight,
                        BitmapKey cacheKey, long request) {
        Drawable.ConstantState state = sourceDrawable.getConstantState();
        Drawable icon = state == null ? sourceDrawable : state.newDrawable(getResources()).mutate();
        synchronized (icon) {
            int drawableWidth = Math.max(1, icon.getIntrinsicWidth());
            int drawableHeight = Math.max(1, icon.getIntrinsicHeight());

            float sx = (float) viewWidth / drawableWidth;
            float sy = (float) viewHeight / drawableHeight;
            boolean wide = viewWidth > viewHeight * 1.3f;
            // Only crop tiny aspect-ratio differences. Never zoom a square icon into a banner.
            boolean fit = wide && Math.max(sx, sy) > 1.08f * Math.min(sx, sy);
            float scale = fit ? Math.min(sx, sy) : Math.max(sx, sy);
            if (fit && drawableWidth <= drawableHeight) scale *= 0.78f;
            int scaledWidth = Math.max(1, Math.round(drawableWidth * scale));
            int scaledHeight = Math.max(1, Math.round(drawableHeight * scale));
            int left = (viewWidth - scaledWidth) / 2;
            int top = (viewHeight - scaledHeight) / 2;
            int right = left + scaledWidth;
            int bottom = top + scaledHeight;
            if (icon instanceof BitmapDrawable bitmapIcon) bitmapIcon.setFilterBitmap(true);

            icon.setBounds(left, top, right, bottom);

            // Draw drawable to a bitmap
            Bitmap bitmap = Bitmap.createBitmap(viewWidth, viewHeight, Bitmap.Config.ARGB_8888);

            Canvas bitmapCanvas = new Canvas(bitmap);
            boolean drawPhoneMaskBg = isPhone
                    && viewWidth - viewHeight < 5
                    && getBackgroundForPhone() != null;
            if (drawPhoneMaskBg) {
                backgroundForPhone.setBounds(0, 0, viewWidth, viewHeight);
                backgroundForPhone.draw(bitmapCanvas);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && drawPhoneMaskBg) {
                bitmapCanvas.saveLayer(0, 0, viewWidth, viewHeight, bitmapPaint);
                icon.draw(bitmapCanvas);
                bitmapCanvas.restore();
            } else {
                icon.draw(bitmapCanvas);
            }

            BITMAP_CACHE.put(cacheKey, bitmap);
            post(() -> {
                if (renderId != request || drawable != sourceDrawable) return;
                if (viewWidth != getMeasuredWidth() || viewHeight != getMeasuredHeight()) {
                    updateAsyncCache();
                    return;
                }
                cacheBitmap = bitmap;
                awaitingUpdate.set(false);
                invalidate();
            });
        }
    }

    private boolean hasMeasured = false;
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        if (isPhone && !hasMeasured) {
            if (getMeasuredWidth() <= getMeasuredHeight() + 50) {
                Drawable bg = getBackgroundForPhone();
                if (bg != null) setBackground(bg);
            }
        }
        hasMeasured = true;
    }

    private Drawable backgroundForPhone = null;
    private boolean noBackgroundForPhone = false;

    /** Gets a suitable background mask for phones which may have dynamic icon shapes. */
    private synchronized Drawable getBackgroundForPhone() {
        if (noBackgroundForPhone) return null;
        if (backgroundForPhone != null) return backgroundForPhone;
        PackageManager pm = getContext().getPackageManager();
        Drawable someIcon = null;
        for (String testPkg : new String[] {
                "com.android.settings",
                "com.google.chrome",
                "com.nexuslauncher.quest",
                "com.threethan.launcher.playstore"}) {
            try {
                someIcon = pm.getApplicationIcon(testPkg);
                break;
            } catch (PackageManager.NameNotFoundException e) {
                // Ignore
            }
        }
        if (someIcon != null) {
            Bitmap someIconBitmap = Bitmap.createBitmap(someIcon.getIntrinsicWidth(), someIcon.getIntrinsicHeight(), Bitmap.Config.ALPHA_8);
            Canvas canvas = new Canvas(someIconBitmap);
            someIcon.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            someIcon.draw(canvas);
            backgroundForPhone = new BitmapDrawable(getResources(), someIconBitmap);
        } else {
            noBackgroundForPhone = true;
        }
        return backgroundForPhone;
    }
    private static final boolean isPhone = Platform.isPhone();

    private static final Paint bitmapPaint = new Paint();
    static {
        bitmapPaint.setFilterBitmap(true);
        bitmapPaint.setAntiAlias(false);
        // Use SRC_ATOP blend mode on for icon masking on phones (Android 10+ only)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isPhone) {
            bitmapPaint.setBlendMode(BlendMode.SRC_ATOP);
        }
    }
    private Bitmap cacheBitmap = null;
    @Override
    public void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (drawable == null || awaitingUpdate.get()) return;
        if (cacheBitmap == null) {
            // Re-apply bounds if needed
            updateAsyncCache();
        } else {
            canvas.drawBitmap(cacheBitmap, 0, 0, bitmapPaint);

            if (translationZ <= 0.001f && translationZ >= -0.001f || translationParent == null || isPhone) {
                return;
            }
            float translationX = translationParent.getRotationY() * -40f;
            float translationY = -translationParent.getRotationX() * -40f;

            // apply parallax
            canvas.save();
            float scale = (float) (1+(Math.sqrt(Math.abs(translationZ)) * getMeasuredWidth() / 15000f));
            canvas.scale(scale, scale, getMeasuredWidth() / 2f, getMeasuredHeight() / 2f);
            float transM = getWidth() * translationZ / 15000f;
            canvas.drawBitmap(cacheBitmap, translationX*transM, translationY*transM, bitmapPaint);
            canvas.restore();
        }
    }

    // TranslationZ is used as a sort of "depth" factor for parallax
    private float translationZ = 0;
    public void setTranslationZ(float translationZ) {
        this.translationZ = translationZ;
        invalidate();
    }

    @Override
    public float getTranslationZ() {
        return translationZ;
    }

    private View translationParent = null;
    public void setTranslationParent(View translationParent) {
        this.translationParent = translationParent;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (
                changed && (cacheBitmap == null
                || cacheBitmap.getWidth() != right - left || cacheBitmap.getHeight() != bottom - top)
        ) {
            post(this::updateAsyncCache);
        }
        super.onLayout(changed, left, top, right, bottom);
    }

    @Override
    public Drawable getDrawable() {
        return drawable;
    }
}
