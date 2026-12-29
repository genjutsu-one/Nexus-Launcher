package com.threethan.launchercore.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;


public class LcImageView extends ImageView {

    public LcImageView(@NonNull Context context) {
        super(context);
    }

    public LcImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setForeground(getContext().getDrawable(com.threethan.launcher.R.drawable.lc_fg_focusable));
    }

    public LcImageView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setForeground(getContext().getDrawable(com.threethan.launcher.R.drawable.lc_fg_focusable));
    }
}
