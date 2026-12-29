package com.threethan.launcher.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.threethan.launcher.R;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * Describes a single home screen widget: what it shows, how big it is and how it is colored.
 * Widgets are stored as a JSON list (see WidgetStore), so this class only holds plain values.
 * <p>
 * Sizes are written "columns:rows", so 2:1 is wide and short while 1:2 is narrow and tall.
 */
public class WidgetConfig {
    public static final int TYPE_ACTIVITY = 0;
    public static final int TYPE_CONTROLLERS = 1;
    public static final int TYPE_PHOTO = 2;
    public static final int[] TYPES = {TYPE_ACTIVITY, TYPE_CONTROLLERS, TYPE_PHOTO};
    public static final int[] TYPE_NAMES = {
            R.string.widget_type_activity,
            R.string.widget_type_controllers,
            R.string.widget_type_photo,
    };

    /** Allowed sizes as {columns, rows} */
    public static final int[][] SIZES = {{1, 2}, {2, 1}, {2, 2}, {2, 3}, {3, 2}};
    public static final int MAX_COLUMNS = 3;

    /** Gradient start, gradient end, light accent used for charts and rings */
    public static final int[][] THEME_COLORS = {
            {0xFF465AD8, 0xFF7541CC, 0xFFD3D9FF}, // Aurora
            {0xFFE44457, 0xFFBA175B, 0xFFFFDCE6}, // Sunset
            {0xFF087FC4, 0xFF234AC0, 0xFFC4ECFF}, // Ocean
            {0xFF008B71, 0xFF00665F, 0xFFB5F5DA}, // Emerald
            {0xFF3E445E, 0xFF161926, 0xFFA3ADFF}, // Graphite
            {0xFFB42BC3, 0xFF6426C8, 0xFFF7D6FF}, // Orchid
    };
    public static final int[] THEME_NAMES = {
            R.string.widget_theme_aurora,
            R.string.widget_theme_sunset,
            R.string.widget_theme_ocean,
            R.string.widget_theme_emerald,
            R.string.widget_theme_graphite,
            R.string.widget_theme_orchid,
    };

    @NonNull public final String id;
    public int type;
    public int cols;
    public int rows;
    public static final int GRADIENT = 0, MINIMAL = 1, OUTLINE = 2, METER = 3;
    public static final int BAR = 0, RING = 1, RING_PERCENT = 2, SEGMENTS = 3;
    public static final int[] CHARGE_STYLES = {
            R.string.widget_charge_bar, R.string.widget_charge_ring,
            R.string.widget_charge_ring_percent, R.string.widget_charge_segments
    };
    public static final int[] ACTIVITY_STYLES = {
            R.string.widget_chart_bars, R.string.widget_chart_line,
            R.string.widget_chart_dots, R.string.widget_charge_segments
    };
    public static final int[] STYLE_NAMES = {
            R.string.widget_style_gradient, R.string.widget_style_minimal,
            R.string.widget_style_outline, R.string.widget_style_meter
    };
    public int style = GRADIENT;
    public boolean showHands = true;
    public int theme;
    /** How many apps come before this widget in the grid. 0 puts it at the very top. */
    public int anchor = 0;

    public WidgetConfig(@NonNull String id, int type, int cols, int rows, int theme) {
        this.id = id;
        this.type = type;
        this.cols = cols;
        this.rows = rows;
        this.theme = theme;
    }

    /** Creates a new widget with a fresh id and sensible defaults. */
    public static WidgetConfig createNew(int type) {
        return new WidgetConfig(UUID.randomUUID().toString().substring(0, 8), type, 2, 2, 0);
    }

    public int colorStart() { return THEME_COLORS[safeTheme()][0]; }
    public int colorEnd() { return THEME_COLORS[safeTheme()][1]; }
    public int colorAccent() { return THEME_COLORS[safeTheme()][2]; }

    private int safeTheme() {
        return Math.max(0, Math.min(THEME_COLORS.length - 1, theme));
    }

    /** Size as shown to the user, for example "2:1" */
    public String sizeLabel() {
        return cols + ":" + rows;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("type", type);
        o.put("cols", cols);
        o.put("rows", rows);
        o.put("theme", theme);
        o.put("style", style);
        o.put("hands", showHands);
        o.put("anchor", anchor);
        return o;
    }

    /** Reads a widget back from json, repairing out of range values. Returns null if unusable. */
    @Nullable
    public static WidgetConfig fromJson(JSONObject o) {
        String id = o.optString("id", "");
        if (id.isEmpty()) return null;
        int type = o.optInt("type", TYPE_ACTIVITY);
        if (type < 0 || type >= TYPES.length) return null;

        int cols = o.optInt("cols", 2);
        int rows = o.optInt("rows", 2);
        boolean validSize = false;
        for (int[] size : SIZES) if (size[0] == cols && size[1] == rows) validSize = true;
        if (!validSize) { cols = 2; rows = 2; }

        int theme = Math.max(0, Math.min(THEME_COLORS.length - 1, o.optInt("theme", 0)));
        WidgetConfig config = new WidgetConfig(id, type, cols, rows, theme);
        int style = o.optInt("style", GRADIENT);
        if (style >= 0 && style < STYLE_NAMES.length) config.style = style;
        config.showHands = o.optBoolean("hands", true);
        config.anchor = Math.max(0, o.optInt("anchor", 0));
        return config;
    }
}
