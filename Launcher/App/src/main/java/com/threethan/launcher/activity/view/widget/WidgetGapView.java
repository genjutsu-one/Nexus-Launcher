package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.function.Supplier;

/**
 * An empty cell of the app grid. Nothing is drawn in it.
 * <p>
 * Either it holds the place below a widget, which is taller than one row and draws over it,
 * or it just takes up the part of a row where the next item doesn't fit.
 * Pointer and touch input on the part below a widget is passed up to the widget.
 */
public class WidgetGapView extends FrameLayout {
    private final float density;
    private int span = 1;
    @Nullable private Supplier<LauncherWidgetView> owner;

    public WidgetGapView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(true);
    }

    /**
     * @param span How many columns of the grid this gap is wide
     * @param owner The widget which sits above this gap, if any
     */
    public void setup(int span, @Nullable Supplier<LauncherWidgetView> owner) {
        this.span = Math.max(1, span);
        this.owner = owner;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        // Same height as a row of square app icons
        setMeasuredDimension(width, Math.round(width / (float) span + 13 * density));
    }

    @Nullable
    private LauncherWidgetView target() {
        final LauncherWidgetView widget = owner == null ? null : owner.get();
        return widget != null && widget.isAttachedToWindow() ? widget : null;
    }

    private boolean forward(@NonNull MotionEvent event, boolean hover) {
        final LauncherWidgetView widget = target();
        if (widget == null) return false;
        final int[] here = new int[2];
        final int[] there = new int[2];
        getLocationOnScreen(here);
        widget.getLocationOnScreen(there);
        final MotionEvent copy = MotionEvent.obtain(event);
        copy.offsetLocation(here[0] - there[0], here[1] - there[1]);
        final boolean handled = hover ? widget.onHoverEvent(copy) : widget.onTouchEvent(copy);
        copy.recycle();
        return handled;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return forward(event, false);
    }

    @Override
    public boolean onHoverEvent(MotionEvent event) {
        return forward(event, true);
    }
}
