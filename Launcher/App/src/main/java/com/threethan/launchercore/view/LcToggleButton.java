package com.threethan.launchercore.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ToggleButton;

import androidx.annotation.Nullable;

public class LcToggleButton extends ToggleButton {
    public LcToggleButton(Context context) {
        super(context);
        setStateListAnimator(null);
    }

    public LcToggleButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        setForeground(getContext().getDrawable(com.threethan.launcher.R.drawable.lc_fg_focusable));
        setStateListAnimator(null);
    }

    public LcToggleButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setForeground(getContext().getDrawable(com.threethan.launcher.R.drawable.lc_fg_focusable));
        setStateListAnimator(null);
    }
}
