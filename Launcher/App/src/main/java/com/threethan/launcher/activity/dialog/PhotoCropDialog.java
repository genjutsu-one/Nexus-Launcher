package com.threethan.launcher.activity.dialog;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.view.widget.LauncherWidgetView;
import com.threethan.launcher.activity.view.widget.PhotoFrame;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.WidgetStore;
import com.threethan.launchercore.Core;
import com.threethan.launchercore.lib.ImageLib;
import com.threethan.launchercore.util.LcDialog;

import java.io.IOException;

public final class PhotoCropDialog {
    private final LauncherActivity activity;
    private final WidgetConfig config;
    private final Bitmap image;
    private final PhotoFrame frame;
    private final Runnable onResize;
    private final SeekBar zoom;
    private final View preview;

    public static void open(LauncherActivity a, WidgetConfig widget, Uri uri) {
        Core.EXECUTOR.execute(() -> {
            try {
                Bitmap image;
                if (Build.VERSION.SDK_INT >= 28) {
                    image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(a.getContentResolver(), uri),
                            (decoder, info, source) -> {
                                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                                int edge = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                                if (edge > 2048) decoder.setTargetSampleSize((edge + 2047) / 2048);
                            });
                } else {
                    image = ImageLib.bitmapFromStream(a.getContentResolver().openInputStream(uri));
                }
                if (image == null) throw new IOException("Empty image");
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed()) new PhotoCropDialog(a, widget, image, null).show();
                });
            } catch (IOException | RuntimeException error) {
                a.runOnUiThread(() -> LcDialog.toast(a.getString(R.string.crop_error)));
            }
        });
    }

    /** Reframe the original file when changing shape. Cancel leaves both size and crop intact. */
    public static void resize(LauncherActivity a, WidgetConfig current, int cols, int rows, Runnable apply) {
        WidgetConfig target = new WidgetConfig(current.id, current.type, cols, rows, current.theme);
        Core.EXECUTOR.execute(() -> {
            Bitmap original = ImageLib.bitmapFromFile(WidgetStore.photoFile(a, current.id));
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing()) return;
                if (original == null) LcDialog.toast(a.getString(R.string.crop_error));
                else new PhotoCropDialog(a, target, original, apply).show();
            });
        });
    }

    private PhotoCropDialog(LauncherActivity a, WidgetConfig config, Bitmap image, Runnable onResize) {
        this.onResize = onResize;
        frame = onResize == null ? new PhotoFrame() : PhotoFrame.read(a, config.id);
        activity = a;
        this.config = config;
        this.image = image;
        zoom = new SeekBar(a);
        preview = new View(a) {
            private final Matrix transform = new Matrix();
            private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            private float lastX, lastY;

            @Override protected void onDraw(Canvas canvas) {
                frame.transform(transform, getWidth(), getHeight(), image.getWidth(), image.getHeight());
                canvas.drawBitmap(image, transform, paint);
            }

            @Override public boolean onTouchEvent(MotionEvent event) {
                float x = event.getX(), y = event.getY();
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    frame.pan(x - lastX, y - lastY, getWidth(), getHeight(), image.getWidth(), image.getHeight());
                    invalidate();
                }
                lastX = x;
                lastY = y;
                return true;
            }
        };
    }

    private Button button(String text) {
        Button b = new Button(activity);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundResource(R.drawable.st_btn_tonal);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private void show() {
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = activity.dp(18);
        body.setPadding(p, p, p, p);
        TextView title = new TextView(activity);
        title.setText(R.string.crop_title);
        title.setTextSize(20);
        title.setTextColor(0xFFFFFFFF);
        body.addView(title);
        float ratio = (float) LauncherWidgetView.widthPx(activity, config.cols)
                / LauncherWidgetView.heightPx(activity, config.rows);
        int width = Math.min(activity.dp(430), Math.round(activity.dp(268) * ratio));
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(width, Math.round(width / ratio));
        bounds.setMargins(0, p, 0, p);
        preview.setBackgroundResource(R.drawable.st_card);
        preview.setClipToOutline(true);
        body.addView(preview, bounds);
        LinearLayout controls = new LinearLayout(activity);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = button("−"), plus = button("+");
        TextView percent = new TextView(activity);
        percent.setTextColor(0xFFFFFFFF);
        percent.setGravity(Gravity.CENTER);
        percent.setText("100%");
        zoom.setMax(400);
        zoom.setContentDescription(activity.getString(R.string.crop_zoom));
        zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
            public void onProgressChanged(SeekBar s, int progress, boolean user) {
                frame.setZoom(1 + progress / 100f);
                percent.setText((100 + progress) + "%");
                preview.invalidate();
            }
        });
        zoom.setProgress(Math.round((frame.zoom() - 1) * 100));
        minus.setOnClickListener(v -> zoom.incrementProgressBy(-10));
        plus.setOnClickListener(v -> zoom.incrementProgressBy(10));
        int size = activity.dp(44);
        controls.addView(minus, size, size);
        controls.addView(zoom, new LinearLayout.LayoutParams(0, size, 1));
        controls.addView(plus, size, size);
        controls.addView(percent, activity.dp(65), size);
        body.addView(controls, activity.dp(415), size);
        LinearLayout actions = new LinearLayout(activity);
        Button cancel = button(activity.getString(R.string.crop_cancel));
        Button reset = button(activity.getString(R.string.crop_reset));
        Button done = button(activity.getString(R.string.crop_done));
        for (Button b : new Button[]{cancel, reset, done}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, size, 1);
            lp.setMargins(activity.dp(4), p, activity.dp(4), 0);
            actions.addView(b, lp);
        }
        body.addView(actions, activity.dp(425), -2);
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(body).create();
        dialog.show();
        SettingsDialog.applyModernWindow(dialog);
        dialog.getWindow().setLayout(activity.dp(510), -2);
        zoom.setFocusableInTouchMode(true);
        zoom.requestFocus();
        zoom.setOnGenericMotionListener((v, event) -> {
            if (event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
                float y = event.getAxisValue(MotionEvent.AXIS_Y);
                if (Math.abs(y) > 0.18f) zoom.incrementProgressBy(Math.round(-y * 4));
                return true;
            }
            return false;
        });
        preview.setOnGenericMotionListener((v, event) -> {
            if (event.getAction() != MotionEvent.ACTION_SCROLL) return false;
            zoom.incrementProgressBy(Math.round(event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 10));
            return true;
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        reset.setOnClickListener(v -> { frame.reset(); zoom.setProgress(0); preview.invalidate(); });
        done.setOnClickListener(v -> {
            if (onResize != null) {
                frame.save(activity, config.id);
                dialog.dismiss();
                onResize.run();
                return;
            }
            done.setEnabled(false);
            dialog.setCancelable(false);
            cancel.setEnabled(false);
            reset.setEnabled(false);
            zoom.setEnabled(false);
            minus.setEnabled(false);
            plus.setEnabled(false);
            preview.setOnTouchListener((view, event) -> true);
            Core.EXECUTOR.execute(() -> {
                boolean saved = WidgetStore.savePhoto(activity, config.id, image);
                if (saved) frame.save(activity, config.id);
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed()) return;
                    dialog.dismiss();
                    if (!saved) {
                        LcDialog.toast(activity.getString(R.string.crop_error));
                        return;
                    }
                    if (activity.launcherService != null)
                        activity.launcherService.forEachActivity(LauncherActivity::refreshWidgets);
                    WidgetsDialog.notifyPhotoChanged();
                });
            });
        });
    }
}
