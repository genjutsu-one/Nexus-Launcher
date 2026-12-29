package com.threethan.launcher.activity.dialog;

import android.app.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import com.threethan.launcher.R;

public final class Panel extends Dialog {
    public final LinearLayout list, footer;
    private final LinearLayout body;
    private final TextView message;
    public void status(String text) {
        message.setText(text);
        message.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }
    private final Activity owner;
    public Panel(Activity a,String title) {
        super(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        getWindow().setBackgroundDrawable(new ColorDrawable(0));
        owner = a;
        body = column();
        body.setPadding(dp(20),dp(15),dp(20),dp(16));
        body.setBackground(round(0xFF202026,24));
        body.addView(text(title,23,0xFFFFFFFF));
        ScrollView scroll = new ScrollView(a);
        list = column();
        scroll.addView(list);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        message = text("",14,0xFFC9C2FF);
        message.setVisibility(View.GONE);
        body.addView(message);
        footer = new LinearLayout(a);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(0,dp(12),0,0);
        body.addView(footer);
        setContentView(body);
    }
    public int dp(int n) { return Math.round(n*getContext().getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    public GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color);
        return d;
    }
    public TextView text(String title,int size,int color) {
        TextView t = new TextView(getContext());
        t.setText(title); t.setTextColor(color); t.setTextSize(size);
        t.setPadding(dp(6),dp(7),dp(6),dp(7));
        return t;
    }
    public TextView button(String title,boolean primary,Runnable onClick) {
        TextView b = text(title,15,0xFFFFFFFF);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14),dp(9),dp(14),dp(9));
        b.setMinHeight(dp(42)); b.setMinWidth(dp(86));
        b.setFocusable(true);
        b.setBackgroundResource(primary ? R.drawable.st_chip_bg : R.drawable.st_btn_tonal);
        b.setSelected(primary);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }
    public TextView row(String title,String action,Runnable click) {
        LinearLayout l = new LinearLayout(getContext());
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(round(0xFF303038,15));
        l.setPadding(dp(8),dp(7),dp(8),dp(7));
        l.addView(text(title,16,0xFFFFFFFF), new LinearLayout.LayoutParams(0,-2,1));
        TextView button = button(action,false,click);
        l.addView(button);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin = dp(4);
        list.addView(l,lp);
        return button;
    }
    @Override public void show() {
        super.show();
        View host = owner.getWindow().getDecorView();
        int w = host.getWidth(), h = host.getHeight();
        getWindow().setLayout(Math.min(dp(560),Math.max(1,w-dp(20))),
                Math.min(dp(680),Math.max(1,h-dp(24))));
    }
}
