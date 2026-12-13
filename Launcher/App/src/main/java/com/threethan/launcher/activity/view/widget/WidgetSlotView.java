package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.threethan.launcher.data.WidgetConfig;

/**
 * Cell of the app grid which holds a widget.
 * <p>
 * It only claims the height of a single row, so that the apps beside the widget sit in the same
 * rows as they would anywhere else. The widget itself is taller and draws over the rows below,
 * which the grid keeps free with {@link WidgetGapView}s.
 */
public class WidgetSlotView extends FrameLayout {
    private final float density;

    public WidgetSlotView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        // The same insets which the app icons have, so that widgets line up with them
        setPadding(dp(20), dp(20), dp(20), dp(33));
        setClipChildren(false);
        setClipToPadding(false);
    }

    private int dp(float dp) {
        return Math.round(dp * density);
    }

    /** Puts the widget into this cell */
    public void bind(@NonNull LauncherWidgetView widget) {
        removeAllViews();
        widget.setInAppGrid(true);
        addView(widget, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final View child = getChildCount() > 0 ? getChildAt(0) : null;
        if (!(child instanceof LauncherWidgetView widget)) {
            setMeasuredDimension(width, dp(60));
            return;
        }
        final WidgetConfig config = widget.getConfig();
        final int inner = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        final float cell = (inner - (config.cols - 1) * dp(LauncherWidgetView.GRID_GAP_X_DP))
                / (float) config.cols;
        final int fullHeight = Math.round(config.rows * cell
                + (config.rows - 1) * dp(LauncherWidgetView.GRID_GAP_Y_DP));

        child.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, fullHeight), MeasureSpec.EXACTLY));
        setMeasuredDimension(width, Math.round(getPaddingTop() + cell + getPaddingBottom()));
    }
}
