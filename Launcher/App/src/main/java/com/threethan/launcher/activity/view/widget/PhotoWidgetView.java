package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import androidx.annotation.NonNull;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.WidgetStore;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.lib.ImageLib;

import java.io.File;

/**
 * A frame for any picture. Empty until a photo is picked: tapping the empty frame opens the picker.
 */
public class PhotoWidgetView extends LauncherWidgetView {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xB8FFFFFF;

    private Bitmap bitmap;
    private long loadedStamp = -1;
    private boolean loading = false;

    private final Paint photoPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();

    public PhotoWidgetView(Context context, @NonNull WidgetConfig config) {
        super(context, config);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshData();
    }

    @Override
    public void refreshData() {
        File file = WidgetStore.photoFile(getContext(), config.id);
        if (!file.exists()) {
            bitmap = null;
            loadedStamp = -1;
            invalidate();
            return;
        }
        long stamp = file.lastModified();
        if ((stamp == loadedStamp && bitmap != null) || loading) {
            invalidate();
            return;
        }
        loading = true;
        Core.EXECUTOR.execute(() -> {
            Bitmap loaded = ImageLib.bitmapFromFile(file);
            post(() -> {
                loading = false;
                bitmap = loaded;
                loadedStamp = stamp;
                updatePhotoShader();
                invalidate();
            });
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        scrimPaint.setShader(new LinearGradient(0, h * 0.55f, 0, h,
                0x00000000, 0x59000000, Shader.TileMode.CLAMP));
        updatePhotoShader();
    }

    /** Scales the picture to fill the widget, cropping the overflow equally on both sides */
    private void updatePhotoShader() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) {
            photoPaint.setShader(null);
            return;
        }
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max((float) getWidth() / bitmap.getWidth(), (float) getHeight() / bitmap.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate((getWidth() - bitmap.getWidth() * scale) / 2f,
                (getHeight() - bitmap.getHeight() * scale) / 2f);
        shader.setLocalMatrix(matrix);
        photoPaint.setShader(shader);
    }

    @Override
    protected void onTap() {
        if (bitmap != null) return;
        LauncherActivity activity = LauncherActivity.getForegroundInstance();
        if (activity != null) activity.pickWidgetPhoto(config.id);
    }

    @Override
    protected void drawContent(@NonNull Canvas canvas, float w, float h) {
        if (bitmap != null && photoPaint.getShader() != null) {
            canvas.drawRect(0, 0, w, h, photoPaint);
            canvas.drawRect(0, 0, w, h, scrimPaint);
            return;
        }

        // Empty state: dashed frame with a plus
        final float inset = dp(12);
        dashPaint.setStrokeWidth(dp(1.5f));
        dashPaint.setColor(0x80FFFFFF);
        dashPaint.setPathEffect(new DashPathEffect(new float[]{dp(6), dp(7)}, 0));
        rect.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(rect, dp(18), dp(18), dashPaint);

        boolean showText = w >= dp(150) && h >= dp(90);
        String text = getContext().getString(R.string.widget_photo_add);
        float badge = dp(44);
        float textHeight = showText ? lineHeight(13, true) + dp(8) : 0;
        float top = (h - badge - textHeight) / 2f;

        fillRound(canvas, (w - badge) / 2f, top, (w + badge) / 2f, top + badge, badge / 2f, 0x33FFFFFF);
        float glyph = dp(22);
        drawGlyph(canvas, GLYPH_PLUS, (w - glyph) / 2f, top + (badge - glyph) / 2f, 22, WHITE);

        if (showText) {
            drawTextTop(canvas, text, w / 2f, top + badge + dp(8), 13, true, SOFT,
                    Paint.Align.CENTER, w - 2 * inset - dp(8));
        }
    }
}
