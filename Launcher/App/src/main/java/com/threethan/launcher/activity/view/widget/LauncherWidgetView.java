package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.LinearGradient;
import android.graphics.Typeface;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.graphics.Outline;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.PathParser;

import com.threethan.launcher.R;
import com.threethan.launcher.data.WidgetConfig;

/**
 * Base class for home screen widgets.
 * <p>
 * Widgets are drawn directly onto a canvas, which keeps them crisp at every size and lets one
 * class adapt its layout to any of the allowed grid sizes. This class draws the shared look
 * (gradient, soft glow, rounded corners, border) and helpers for text and icons;
 * subclasses draw their own content on top.
 */
public abstract class LauncherWidgetView extends View {
    /** Size of one grid cell, and the space between cells */
    public static final int CELL_DP = 100;
    public static final int GAP_DP = 10;
    private float cornerRadius() {
        return dp(20);
    }

    /** Material "gamepad" glyph, 24x24 */
    protected static final String GLYPH_GAMEPAD = "M15,7.5V2H9v5.5l3,3 3,-3zM7.5,9H2v6h5.5l3,-3 -3,-3zM9,16.5V22h6v-5.5l-3,-3 -3,3zM16.5,9l-3,3 3,3H22V9h-5.5z";
    /** Lightning bolt glyph, 24x24 */
    protected static final String GLYPH_BOLT = "M13,2L4.5,13.5H11L10,22L19.5,10H13Z";
    /** Plus glyph, 24x24 */
    protected static final String GLYPH_PLUS = "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z";
    /** Material "image" glyph, 24x24 */
    protected static final String GLYPH_IMAGE = "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z";

    protected final WidgetConfig config;
    protected final float density;
    /** Disable interaction in settings, but use the same live data. */
    protected boolean preview = false;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final Path glyphPath = new Path();
    private final android.graphics.Matrix glyphMatrix = new android.graphics.Matrix();
    // Content and hover effects change fillPaint's alpha. Keep the surface fully opaque.
    private final Paint surface = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static Typeface regularFace;
    private static Typeface boldFace;

    public LauncherWidgetView(Context context, @NonNull WidgetConfig config) {
        super(context);
        this.config = config;
        this.density = context.getResources().getDisplayMetrics().density;

        if (boldFace == null) {
            Typeface base = null;
            try {
                base = ResourcesCompat.getFont(context, R.font.sansserif);
            } catch (Exception ignored) {}
            if (base == null) base = Typeface.DEFAULT;
            regularFace = base;
            boldFace = Typeface.create(base, Typeface.BOLD);
        }

        glyphPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);

        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadius());
            }
        });
        setClipToOutline(true);

        setFocusable(true);
        setClickable(true);
        setOnClickListener(v -> onTap());
    }

    public WidgetConfig getConfig() {
        return config;
    }

    /** Ignore taps in the picker. Each widget loads on attachment. */
    public void setPreview(boolean preview) {
        this.preview = preview;
        setClickable(!preview);
        setFocusable(!preview);
    }

    /** Reloads whatever the widget displays. Safe to call at any time. */
    public void refreshData() {
        invalidate();
    }

    /** Called when the widget is tapped */
    protected void onTap() {}

    // Sizing
    public static int widthPx(Context context, int cols) {
        return sizePx(context, cols);
    }
    public static int heightPx(Context context, int rows) {
        return sizePx(context, rows);
    }
    private static int sizePx(Context context, int cells) {
        float d = context.getResources().getDisplayMetrics().density;
        return Math.round((cells * CELL_DP + (cells - 1) * GAP_DP) * d);
    }

    /** Gaps between cells when sitting in the app grid: they match the space between app icons */
    static final float GRID_GAP_X_DP = 40;
    static final float GRID_GAP_Y_DP = 53;
    private boolean inAppGrid = false;

    /**
     * In the app grid the widget is sized by its cell, so that one widget cell is exactly as big
     * as an app icon, whatever the icon scale.
     */
    public void setInAppGrid(boolean inAppGrid) {
        this.inAppGrid = inAppGrid;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (inAppGrid && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
                && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            // The grid cell knows the size, see WidgetSlotView
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
            return;
        }
        setMeasuredDimension(widthPx(getContext(), config.cols), heightPx(getContext(), config.rows));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (config.type == WidgetConfig.TYPE_PHOTO) surface.setColor(0xFF252832);
        else surface.setShader(new LinearGradient(0, 0, w, h,
                config.colorStart(), config.colorEnd(), Shader.TileMode.CLAMP));
        invalidateOutline();
    }

    // State changes
    @Override
    public void onHoverChanged(boolean hovered) {
        super.onHoverChanged(hovered);
        invalidate();
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        final float w = getWidth();
        final float h = getHeight();

        canvas.drawRect(0, 0, w, h, surface);
        // Preserve the text and bar layout when the user reduces the app icon scale.
        float scale = Math.min(1f, Math.min(w / widthPx(getContext(), config.cols),
                h / heightPx(getContext(), config.rows)));
        if (scale > 0 && scale < 1 && config.type != WidgetConfig.TYPE_PHOTO) {
            canvas.save();
            canvas.scale(scale, scale);
            drawContent(canvas, w / scale, h / scale);
            canvas.restore();
        } else {
            drawContent(canvas, w, h);
        }

        if (isPressed()) {
            fillPaint.setColor(0x1FFFFFFF);
            canvas.drawRect(0, 0, w, h, fillPaint);
        } else if (isHovered()) {
            fillPaint.setColor(0x12FFFFFF);
            canvas.drawRect(0, 0, w, h, fillPaint);
        }

        if (!isFocused() || preview) return;
        float strokeWidth = dp(2.5f);
        strokePaint.setStrokeWidth(strokeWidth);
        strokePaint.setColor(0xFFFFFFFF);
        float inset = strokeWidth / 2f;
        tmpRect.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(tmpRect, cornerRadius() - inset, cornerRadius() - inset, strokePaint);
    }

    /** Draws the widget's own content. Coordinates cover the whole widget. */
    protected abstract void drawContent(@NonNull Canvas canvas, float w, float h);

    // Helpers for subclasses
    protected float dp(float value) {
        return value * density;
    }

    /** Draws text with its top edge at topY. Returns the y position of its bottom edge. */
    protected float drawTextTop(Canvas canvas, CharSequence text, float x, float topY, float sizeDp,
                                boolean bold, int color, Paint.Align align, float maxWidth) {
        prepareText(sizeDp, bold, color, align);
        CharSequence shown = maxWidth > 0
                ? TextUtils.ellipsize(text, textPaint, maxWidth, TextUtils.TruncateAt.END) : text;
        canvas.drawText(shown, 0, shown.length(), x, topY - textPaint.ascent(), textPaint);
        return topY + (textPaint.descent() - textPaint.ascent());
    }

    /** Draws text with a given baseline. */
    protected void drawTextBaseline(Canvas canvas, CharSequence text, float x, float baselineY,
                                    float sizeDp, boolean bold, int color, Paint.Align align) {
        prepareText(sizeDp, bold, color, align);
        canvas.drawText(text, 0, text.length(), x, baselineY, textPaint);
    }

    /** Draws word-wrapped text. Returns the y position of its bottom edge. */
    protected float drawWrapped(Canvas canvas, CharSequence text, float x, float topY, float maxWidth,
                                float sizeDp, boolean bold, int color, int maxLines) {
        prepareText(sizeDp, bold, color, Paint.Align.LEFT);
        StaticLayout layout = StaticLayout.Builder
                .obtain(text, 0, text.length(), textPaint, Math.max(1, (int) maxWidth))
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
        canvas.save();
        canvas.translate(x, topY);
        layout.draw(canvas);
        canvas.restore();
        return topY + layout.getHeight();
    }

    /** Largest text size (up to maxDp) at which the text fits in maxWidth */
    protected float fitSizeDp(CharSequence text, boolean bold, float maxWidth, float maxDp, float minDp) {
        float size = maxDp;
        prepareText(size, bold, Color_WHITE, Paint.Align.LEFT);
        while (size > minDp && textPaint.measureText(text, 0, text.length()) > maxWidth) {
            size -= 1;
            textPaint.setTextSize(dp(size));
        }
        return size;
    }
    private static final int Color_WHITE = 0xFFFFFFFF;

    protected float measureText(CharSequence text, float sizeDp, boolean bold) {
        prepareText(sizeDp, bold, Color_WHITE, Paint.Align.LEFT);
        return textPaint.measureText(text, 0, text.length());
    }

    /** Height of one line of text at a size */
    protected float lineHeight(float sizeDp, boolean bold) {
        prepareText(sizeDp, bold, Color_WHITE, Paint.Align.LEFT);
        return textPaint.descent() - textPaint.ascent();
    }

    private void prepareText(float sizeDp, boolean bold, int color, Paint.Align align) {
        textPaint.setTypeface(bold ? boldFace : regularFace);
        textPaint.setTextSize(dp(sizeDp));
        textPaint.setColor(color);
        textPaint.setTextAlign(align);
    }

    /** Draws a 24x24 vector glyph scaled to sizeDp, with its top-left corner at (x, y) */
    protected void drawGlyph(Canvas canvas, String pathData, float x, float y, float sizeDp, int color) {
        glyphPath.rewind();
        glyphPath.set(PathParser.createPathFromPathData(pathData));
        float scale = dp(sizeDp) / 24f;
        glyphMatrix.setScale(scale, scale);
        glyphMatrix.postTranslate(x, y);
        glyphPath.transform(glyphMatrix);
        glyphPaint.setColor(color);
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /** Draws the translucent round badge with a glyph in it, used in widget headers */
    protected void drawBadge(Canvas canvas, String pathData, float x, float y, float diameterDp) {
        float d = dp(diameterDp);
        if (config.style == WidgetConfig.GRADIENT) {
            fillPaint.setColor(0x2EFFFFFF);
            canvas.drawCircle(x + d / 2f, y + d / 2f, d / 2f, fillPaint);
        }
        float glyph = diameterDp * 0.58f;
        drawGlyph(canvas, pathData, x + (d - dp(glyph)) / 2f, y + (d - dp(glyph)) / 2f, glyph, config.style == WidgetConfig.OUTLINE ? config.colorAccent() : 0xFFFFFFFF);
    }

    /** Fills a rounded rectangle with a flat color */
    protected void fillRound(Canvas canvas, float left, float top, float right, float bottom,
                             float radius, int color) {
        fillPaint.setColor(color);
        tmpRect.set(left, top, right, bottom);
        canvas.drawRoundRect(tmpRect, radius, radius, fillPaint);
    }

    protected Paint scratchPaint() {
        return fillPaint;
    }
}
