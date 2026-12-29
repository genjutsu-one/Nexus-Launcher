package com.threethan.launcher.activity.view;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.StringRes;

import com.threethan.launcher.R;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launcher.helper.QuestGameTuner;

public class SettingsFlipper extends FocusableViewFlinger {
    public SettingsFlipper(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        setIndicator(new Indicator(
                2.3F, 0, 3.5F, 17, 14,
                Indicator.VAlignment.BOTTOM, Indicator.HAlignment.RIGHT,
                Color.WHITE, Indicator.Style.ALPHA
        ));
        post(() -> {
            findViewById(R.id.flipperPage1).setOnClickListener(l
                    -> openUrl(context, R.string.flipper_page_1_link));
            View tuner = findViewById(R.id.flipperPageTuner);
            if (PlatformExt.censorLinking()) {
                removeView(tuner);
            } else {
                tuner.setOnClickListener(l -> QuestGameTuner.openInfoDialog());
                setAutoAdvanceDelayMs(8000);
                setAutoAdvance(true);
            }
            setCurrentScreenNow(0);
        });
    }

    private void openUrl(Context context, @StringRes int urlResId) {
        LaunchExt.launchUrl(getActivity(), context.getResources().getString(urlResId), false);
    }

    private Activity getActivity() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity)context;
            }
            context = ((ContextWrapper)context).getBaseContext();
        }
        return null;
    }

}
