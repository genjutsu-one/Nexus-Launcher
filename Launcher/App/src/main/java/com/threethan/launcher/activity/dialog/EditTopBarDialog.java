package com.threethan.launcher.activity.dialog;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;


import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.view.status.BatteryLevelView;
import com.threethan.launcher.activity.view.status.StatusOrder;
import com.threethan.launcher.activity.view.status.VpnStatusIndicator;
import com.threethan.launcher.data.Settings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class EditTopBarDialog {
    private final LauncherActivity a;
    private final Map<String, CheckBox> switches = new HashMap<>();
    private List<StatusOrder> order;
    private LinearLayout options, status, actions;
    private TextView tabs;
    private LinearLayout pair;

    public EditTopBarDialog(LauncherActivity activity) {
        a = activity;
    }

    void bind(View dialog) {
        order = StatusOrder.load(a.getDataStoreEditor());
        options = dialog.findViewById(R.id.barOptions);
        status = dialog.findViewById(R.id.previewStatus);
        actions = dialog.findViewById(R.id.previewActions);
        FrameLayout center = dialog.findViewById(R.id.previewTabs);
        tabs = text(a.getString(R.string.default_group_vr) + "   " + a.getString(R.string.default_group_2d), 12);
        tabs.setBackground(pill(0x24FFFFFF));
        tabs.setSingleLine();
        tabs.setGravity(Gravity.CENTER);
        tabs.setPadding(a.dp(7), 0, a.dp(7), 0);
        tabs.setEllipsize(android.text.TextUtils.TruncateAt.END);
        center.addView(tabs, new FrameLayout.LayoutParams(-2, a.dp(32), Gravity.CENTER));
        section(R.string.bar_status);
        option(a.getString(R.string.bar_show), Settings.KEY_SHOW_STATUS, Settings.DEFAULT_SHOW_STATUS);
        for (StatusOrder item : StatusOrder.values()) option(label(item), item.key, item.defaultOn);
        section(R.string.bar_actions);
        option(a.getString(R.string.bar_tabs), Settings.KEY_GROUPS_ENABLED, Settings.DEFAULT_GROUPS_ENABLED);
        option(a.getString(R.string.bar_wide), Settings.KEY_GROUPS_WIDE, Settings.DEFAULT_GROUPS_WIDE);
        option(a.getString(R.string.bar_sort), Settings.KEY_SHOW_SORT, Settings.DEFAULT_SHOW_SORT);
        option(a.getString(R.string.bar_search), Settings.KEY_SHOW_SEARCH, Settings.DEFAULT_SHOW_SEARCH);
        render();
    }

    private String label(StatusOrder item) {
        return switch (item) {
            case CLOCK -> a.getString(R.string.bar_clock);
            case WIFI -> "Wi-Fi";
            case VPN -> "VPN";
            case BLUETOOTH -> "Bluetooth";
            case BATTERY -> a.getString(R.string.bar_battery);
        };
    }

    private TextView text(String value, int size) {
        TextView t = new TextView(a);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        return t;
    }

    private GradientDrawable pill(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(a.dp(18));
        return bg;
    }

    private void section(int title) {
        pair = null;
        TextView heading = text(a.getString(title), 14);
        heading.setTextColor(0xFFBEC5E8);
        heading.setPadding(a.dp(8), a.dp(14), 0, a.dp(6));
        options.addView(heading);
    }

    private void option(String name, String key, boolean def) {
        if (pair == null || pair.getChildCount() == 2) {
            pair = new LinearLayout(a);
            options.addView(pair, -1, a.dp(49));
        }
        CheckBox box = new CheckBox(a);
        switches.put(key, box);
        box.setText(name);
        box.setTextColor(Color.WHITE);
        box.setTextSize(15);
        box.setPadding(a.dp(8), 0, a.dp(8), 0);
        box.setBackgroundResource(R.drawable.st_row_bg);
        box.setButtonTintList(new ColorStateList(new int[][]{
                {android.R.attr.state_checked}, {}}, new int[]{0xFFAC9BFF, 0x88FFFFFF}));
        box.setChecked(a.getDataStoreEditor().getBoolean(key, def));
        box.setOnCheckedChangeListener((button, checked) -> {
            render();
            boolean groups = key.equals(Settings.KEY_GROUPS_ENABLED) || key.equals(Settings.KEY_GROUPS_WIDE);
            a.getDataStoreEditor().putThenRefresh(key, checked, () -> refresh(groups));
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(a.dp(3), a.dp(2), a.dp(3), a.dp(2));
        pair.addView(box, lp);
    }

    private void refresh(boolean groups) {
        if (a.launcherService == null || a.isDestroyed()) return;
        a.launcherService.forEachActivity(activity -> {
            if (groups) activity.refreshInterface();
            activity.updateToolBars();
            activity.updateGridLayouts(true);
        });
    }

    private boolean checked(String key) { return switches.get(key).isChecked(); }

    private ImageView image(int drawable) {
        ImageView icon = new ImageView(a);
        icon.setImageResource(drawable);
        icon.setColorFilter(Color.WHITE);
        return icon;
    }

    private void action(String key, int drawable) {
        if (key != null && !checked(key)) return;
        ImageView icon = image(drawable);
        int p = a.dp(9);
        icon.setPadding(p, p, p, p);
        actions.addView(icon, a.dp(39), a.dp(39));
    }

    private void render() {
        boolean enabled = checked(Settings.KEY_SHOW_STATUS);
        status.removeAllViews();
        for (StatusOrder item : order) {
            CheckBox box = switches.get(item.key);
            box.setEnabled(enabled);
            box.setAlpha(enabled ? 1f : 0.4f);
            if (!enabled || !box.isChecked()) continue;
            FrameLayout tile = new FrameLayout(a);
            tile.setTag(item);
            tile.setContentDescription(label(item));
            tile.setBackground(pill(0x18FFFFFF));
            View icon;
            int width = 21, height = 21;
            switch (item) {
                case CLOCK -> {
                    TextClock clock = new TextClock(a);
                    clock.setTextColor(Color.WHITE);
                    clock.setTextSize(13);
                    clock.setGravity(Gravity.CENTER);
                    icon = clock;
                    width = 72;
                }
                case WIFI -> icon = image(R.drawable.status_wifi_signal_3);
                case VPN -> {
                    VpnStatusIndicator vpn = new VpnStatusIndicator(a);
                    vpn.setPreview(true);
                    icon = vpn;
                    width = 27;
                    height = 15;
                }
                case BATTERY -> { icon = new BatteryLevelView(a); width = 32; }
                default -> icon = image(R.drawable.ic_status_bluetooth);
            }
            tile.addView(icon, new FrameLayout.LayoutParams(a.dp(width), a.dp(height), Gravity.CENTER));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    a.dp(item == StatusOrder.CLOCK ? 76 : 45), a.dp(44));
            lp.setMargins(a.dp(2), 0, a.dp(2), 0);
            status.addView(tile, lp);
            makeDraggable(tile, item);
        }
        boolean groups = checked(Settings.KEY_GROUPS_ENABLED);
        switches.get(Settings.KEY_GROUPS_WIDE).setEnabled(groups);
        switches.get(Settings.KEY_GROUPS_WIDE).setAlpha(groups ? 1 : 0.4f);
        tabs.setVisibility(groups ? View.VISIBLE : View.GONE);
        tabs.getLayoutParams().width = checked(Settings.KEY_GROUPS_WIDE) ? -1 : -2;
        tabs.requestLayout();
        actions.removeAllViews();
        action(Settings.KEY_SHOW_SORT, R.drawable.ic_sort_standard);
        action(Settings.KEY_SHOW_SEARCH, R.drawable.ic_search_button);
        action(null, R.drawable.ic_config);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void makeDraggable(View tile, StatusOrder item) {
        tile.setOnTouchListener(new View.OnTouchListener() {
            float down;
            int target;
            @Override public boolean onTouch(View view, MotionEvent e) {
                int from = status.indexOfChild(view);
                if (from < 0) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        down = e.getRawX();
                        target = from;
                        view.setTranslationZ(a.dp(6));
                        view.setBackground(pill(0xFF6655C0));
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        float dx = Math.max(-view.getLeft(), Math.min(e.getRawX() - down,
                                status.getWidth() - view.getRight()));
                        view.setTranslationX(dx);
                        float center = view.getLeft() + dx + view.getWidth() / 2f;
                        target = from;
                        for (int i = 0; i < status.getChildCount(); i++) {
                            View other = status.getChildAt(i);
                            float mid = other.getLeft() + other.getWidth() / 2f;
                            if (i < from && center < mid) target = Math.min(target, i);
                            if (i > from && center > mid) target = Math.max(target, i);
                        }
                        float step = view.getWidth() + a.dp(4);
                        for (int i = 0; i < status.getChildCount(); i++) {
                            if (i == from) continue;
                            status.getChildAt(i).setTranslationX(i >= target && i < from ? step :
                                    i <= target && i > from ? -step : 0);
                        }
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && target != from) {
                            StatusOrder neighbor = (StatusOrder) status.getChildAt(target).getTag();
                            int index = order.indexOf(neighbor);
                            order.remove(item);
                            order.add(index, item);
                            List<String> names = new ArrayList<>();
                            for (StatusOrder value : order) names.add(value.name());
                            a.getDataStoreEditor().putThenRefresh(StatusOrder.KEY,
                                    String.join(",", names), () -> refresh(false));
                        }
                        status.post(EditTopBarDialog.this::render);
                    }
                }
                return true;
            }
        });
    }
}
