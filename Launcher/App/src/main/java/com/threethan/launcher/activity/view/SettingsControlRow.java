package com.threethan.launcher.activity.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

/** Stacks a setting's label and control when their side-by-side layout gets too narrow. */
public final class SettingsControlRow extends LinearLayout {
    private LayoutParams labelParams, controlParams;

    public SettingsControlRow(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int width, int height) {
        View label = getChildAt(getChildCount() - 2);
        View control = getChildAt(getChildCount() - 1);
        if (labelParams == null) {
            labelParams = (LayoutParams) label.getLayoutParams();
            controlParams = (LayoutParams) control.getLayoutParams();
        }
        boolean stack = MeasureSpec.getSize(width) < 420 * getResources().getDisplayMetrics().density;
        if (stack != (getOrientation() == VERTICAL)) {
            setOrientation(stack ? VERTICAL : HORIZONTAL);
            if (getChildCount() == 3) getChildAt(0).setVisibility(stack ? GONE : VISIBLE);
            label.setLayoutParams(stack ? new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT) : labelParams);
            LayoutParams params = new LayoutParams(controlParams);
            params.bottomMargin = Math.round(8 * getResources().getDisplayMetrics().density);
            params.setMarginStart(0);
            if (params.width > 100 * getResources().getDisplayMetrics().density)
                params.width = LayoutParams.MATCH_PARENT;
            control.setLayoutParams(stack ? params : controlParams);
        }
        super.onMeasure(width, height);
    }
}
