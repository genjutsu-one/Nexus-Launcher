package com.threethan.launcher.activity.view.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.threethan.launcher.data.WidgetConfig;

import java.util.List;

/**
 * Lays widgets out on a grid with a fixed number of columns, placing each widget in the first
 * free spot (left to right, top to bottom) so that small and large widgets pack together.
 */
public class WidgetBoard extends ViewGroup {
    private int[] placeColumn = new int[0];
    private int[] placeRow = new int[0];

    public WidgetBoard(Context context) {
        super(context);
    }

    public WidgetBoard(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public WidgetBoard(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /** Number of columns needed to show the widgets: that of the widest one */
    public static int columnsFor(List<WidgetConfig> widgets) {
        int columns = 0;
        for (WidgetConfig widget : widgets) columns = Math.max(columns, widget.cols);
        return columns;
    }

    /** Width in pixels of a board with this many columns */
    public static int widthFor(Context context, int columns) {
        return columns <= 0 ? 0 : LauncherWidgetView.widthPx(context, columns);
    }

    /** Refreshes data in every widget on the board */
    public void refreshData() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof LauncherWidgetView widget) widget.refreshData();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int count = getChildCount();
        final float density = getResources().getDisplayMetrics().density;
        final int cell = Math.round(LauncherWidgetView.CELL_DP * density);
        final int gap = Math.round(LauncherWidgetView.GAP_DP * density);

        int columns = 1;
        for (int i = 0; i < count; i++) {
            if (getChildAt(i) instanceof LauncherWidgetView widget)
                columns = Math.max(columns, widget.getConfig().cols);
        }

        placeColumn = new int[count];
        placeRow = new int[count];
        boolean[][] taken = new boolean[count * 3 + 4][columns];
        int usedRows = 0;

        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (!(child instanceof LauncherWidgetView widget)) continue;
            int cols = widget.getConfig().cols;
            int rows = widget.getConfig().rows;

            boolean placed = false;
            for (int row = 0; !placed; row++) {
                for (int col = 0; col + cols <= columns && !placed; col++) {
                    if (!isFree(taken, row, col, rows, cols)) continue;
                    for (int r = row; r < row + rows; r++)
                        for (int c = col; c < col + cols; c++) taken[r][c] = true;
                    placeColumn[i] = col;
                    placeRow[i] = row;
                    usedRows = Math.max(usedRows, row + rows);
                    placed = true;
                }
            }
            child.measure(MeasureSpec.makeMeasureSpec(LauncherWidgetView.widthPx(getContext(), cols), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(LauncherWidgetView.heightPx(getContext(), rows), MeasureSpec.EXACTLY));
        }

        int width = columns * cell + (columns - 1) * gap;
        int height = usedRows == 0 ? 0 : usedRows * cell + (usedRows - 1) * gap;
        setMeasuredDimension(width, height);
    }

    private static boolean isFree(boolean[][] taken, int row, int col, int rows, int cols) {
        if (row + rows > taken.length) return false;
        for (int r = row; r < row + rows; r++)
            for (int c = col; c < col + cols; c++)
                if (taken[r][c]) return false;
        return true;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        final float density = getResources().getDisplayMetrics().density;
        final int step = Math.round((LauncherWidgetView.CELL_DP + LauncherWidgetView.GAP_DP) * density);
        for (int i = 0; i < getChildCount() && i < placeColumn.length; i++) {
            View child = getChildAt(i);
            int left = placeColumn[i] * step;
            int top = placeRow[i] * step;
            child.layout(left, top, left + child.getMeasuredWidth(), top + child.getMeasuredHeight());
        }
    }

    @Override
    protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
        return true;
    }
}
