package com.threethan.launcher.activity.dialog;

import android.annotation.SuppressLint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;


import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.view.widget.LauncherWidgetView;
import com.threethan.launcher.activity.view.widget.WidgetViewFactory;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.WidgetStore;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Each photo has its own widget. Activity and controller widgets are unique.
 * Changes to existing widgets apply immediately; a new widget is added with the Add button.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")
public class WidgetsDialog {
    private final LauncherActivity a;
    private static WeakReference<WidgetsDialog> current;

    private View dialog;
    private List<WidgetConfig> widgets;
    /** The widget shown in the editor, or null if the editor is closed */
    private WidgetConfig editing;
    private boolean editingIsNew;

    private TextView[] typeChips;
    private TextView[] sizeChips;
    private TextView hands;
    private TextView[] styleChips;
    private View[] swatches;

    public WidgetsDialog(LauncherActivity activity) {
        a = activity;
    }

    /** Called when a photo widget's picture was changed, to update previews */
    public static void notifyPhotoChanged() {
        WidgetsDialog dialog = current == null ? null : current.get();
        if (dialog != null) dialog.a.runOnUiThread(dialog::refreshAll);
    }

    void dispose() {
        discardDraft();
        if (current != null && current.get() == this) current = null;
        dialog = null;
    }

    void bind(View page) {
        dialog = page;
        current = new WeakReference<>(this);
        widgets = WidgetStore.load(a.getDataStoreEditor());

        Switch enabledSwitch = dialog.findViewById(R.id.widgetsEnabledSwitch);
        enabledSwitch.setChecked(WidgetStore.isEnabled(a.getDataStoreEditor()));
        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            a.getDataStoreEditor().putThenRefresh(Settings.KEY_WIDGETS_ENABLED, checked, this::notifyLauncher);
        });

        buildChips();
        dialog.findViewById(R.id.widgetAddButton).setOnClickListener(v -> startNew());
        dialog.findViewById(R.id.widgetRemove).setOnClickListener(v -> removeEditing());
        dialog.findViewById(R.id.widgetCancel).setOnClickListener(v -> {
            discardDraft();
            refreshAll();
        });
        dialog.findViewById(R.id.widgetConfirm).setOnClickListener(v -> confirmNew());

        refreshAll();
    }

    // Building the pickers
    private void buildChips() {
        LinearLayout typeRow = dialog.findViewById(R.id.widgetTypeChips);
        typeChips = new TextView[WidgetConfig.TYPES.length];
        for (int i = 0; i < typeChips.length; i++) {
            final int type = WidgetConfig.TYPES[i];
            typeChips[i] = makeChip(a.getString(WidgetConfig.TYPE_NAMES[i]), i < typeChips.length - 1);
            typeChips[i].setOnClickListener(v -> {
                if (editing == null || !editingIsNew || !WidgetStore.canAdd(widgets, type)) return;
                editing.type = type;
                if (type == WidgetConfig.TYPE_CONTROLLERS) AdbSetupDialog.showIfNeeded(a);
                refreshEditor();
            });
            typeRow.addView(typeChips[i]);
        }

        LinearLayout sizeRow = dialog.findViewById(R.id.widgetSizeChips);
        sizeChips = new TextView[WidgetConfig.SIZES.length];
        for (int i = 0; i < sizeChips.length; i++) {
            final int[] size = WidgetConfig.SIZES[i];
            sizeChips[i] = makeChip(size[0] + ":" + size[1], i < sizeChips.length - 1);
            sizeChips[i].setOnClickListener(v -> {
                WidgetConfig widget = editing;
                if (widget == null || (widget.cols == size[0] && widget.rows == size[1])) return;
                Runnable apply = () -> {
                    if (editing != widget || dialog == null || !dialog.isAttachedToWindow()) return;
                    widget.cols = size[0];
                    widget.rows = size[1];
                    onEdited();
                };
                if (widget.type == WidgetConfig.TYPE_PHOTO && WidgetStore.hasPhoto(a, widget.id))
                    PhotoCropDialog.resize(a, widget, size[0], size[1], apply);
                else apply.run();
            });
            sizeRow.addView(sizeChips[i]);
        }

        LinearLayout styleRow = dialog.findViewById(R.id.widgetStyleChips);
        styleChips = new TextView[WidgetConfig.STYLE_NAMES.length];
        for (int i = 0; i < styleChips.length; i++) {
            final int style = i;
            TextView chip = makeChip(a.getString(WidgetConfig.STYLE_NAMES[i]), i < styleChips.length - 1);
            chip.setOnClickListener(v -> {
                if (editing == null) return;
                editing.style = style;
                onEdited();
            });
            styleChips[i] = chip;
            styleRow.addView(chip);
        }

        hands = makeChip(a.getString(R.string.controller_labels), false);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, dp(42));
        row.topMargin = dp(10);
        ((LinearLayout) dialog.findViewById(R.id.widgetAppearance)).addView(hands, row);
        hands.setOnClickListener(v -> {
            if (editing == null) return;
            editing.showHands = !editing.showHands;
            onEdited();
        });
        LinearLayout colorRow = dialog.findViewById(R.id.widgetColorSwatches);
        swatches = new View[WidgetConfig.THEME_COLORS.length];
        for (int i = 0; i < swatches.length; i++) {
            final int theme = i;
            FrameLayout cell = new FrameLayout(a);
            cell.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1f));

            View swatch = new View(a);
            GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{WidgetConfig.THEME_COLORS[i][0], WidgetConfig.THEME_COLORS[i][1]});
            fill.setShape(GradientDrawable.OVAL);
            swatch.setBackground(fill);
            swatch.setForeground(a.getDrawable(R.drawable.st_swatch_fg));
            swatch.setFocusable(true);
            swatch.setClickable(true);
            String name = a.getString(WidgetConfig.THEME_NAMES[i]);
            swatch.setContentDescription(name);
            swatch.setOnClickListener(v -> {
                if (editing == null) return;
                editing.theme = theme;
                onEdited();
            });
            cell.addView(swatch, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            colorRow.addView(cell);
            swatches[i] = swatch;
        }
    }

    private TextView makeChip(CharSequence text, boolean marginEnd) {
        TextView chip = new TextView(a);
        chip.setText(text);
        chip.setTextColor(0xFFFFFFFF);
        chip.setTextSize(13);
        chip.setGravity(Gravity.CENTER);
        chip.setMaxLines(2);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setPadding(dp(6), 0, dp(6), 0);
        chip.setBackgroundResource(R.drawable.st_chip_bg);
        chip.setFocusable(true);
        chip.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        if (marginEnd) lp.setMarginEnd(dp(6));
        chip.setLayoutParams(lp);
        return chip;
    }

    // Actions
    private void startNew() {
        discardDraft();
        int type = WidgetConfig.TYPE_PHOTO;
        for (int candidate : WidgetConfig.TYPES) {
            if (WidgetStore.canAdd(widgets, candidate)) {
                type = candidate;
                break;
            }
        }
        editing = WidgetConfig.createNew(type);
        editingIsNew = true;
        refreshAll();
        scrollToEditor();
    }

    private void startEditing(WidgetConfig widget) {
        discardDraft();
        editing = widget;
        editingIsNew = false;
        refreshAll();
        scrollToEditor();
    }

    private void confirmNew() {
        if (editing == null || !editingIsNew) return;
        if (!WidgetStore.canAdd(widgets, editing.type)) return;
        widgets.add(editing);
        editingIsNew = false;
        save();
        refreshAll();
    }

    private void removeEditing() {
        if (editing == null || editingIsNew) return;
        widgets.remove(editing);
        WidgetStore.deletePhoto(a, editing.id);
        editing = null;
        save();
        refreshAll();
    }

    /** Throws away a widget which was started but never added */
    private void discardDraft() {
        if (editing != null && editingIsNew) WidgetStore.deletePhoto(a, editing.id);
        if (editingIsNew) editing = null;
        editingIsNew = false;
    }

    /** Called after type, size or color of the edited widget changed */
    private void onEdited() {
        if (!editingIsNew) save();
        refreshAll();
    }

    private void save() {
        WidgetStore.save(a.getDataStoreEditor(), widgets, this::notifyLauncher);
    }

    private void notifyLauncher() {
        if (a.launcherService != null) a.launcherService.forEachActivity(LauncherActivity::refreshWidgets);
        else if (!a.isDestroyed()) a.refreshWidgets();
    }

    private void scrollToEditor() {
        ScrollView scroll = dialog.findViewById(R.id.widgetsScroll);
        View editor = dialog.findViewById(R.id.widgetEditor);
        scroll.postDelayed(() -> scroll.smoothScrollTo(0, editor.getTop()), 50);
    }

    // Updating the views
    private void refreshAll() {
        if (dialog == null) return;
        refreshList();
        refreshEditor();
    }

    private void refreshList() {
        LinearLayout list = dialog.findViewById(R.id.widgetList);
        list.removeAllViews();
        dialog.findViewById(R.id.widgetAddButton).setVisibility(
                editingIsNew ? View.GONE : View.VISIBLE);
        LayoutInflater inflater = LayoutInflater.from(a);

        for (WidgetConfig widget : widgets) {
            View row = inflater.inflate(R.layout.item_widget_row, list, false);
            row.setSelected(widget == editing);
            row.setOnClickListener(v -> startEditing(widget));

            ((TextView) row.findViewById(R.id.rowTitle))
                    .setText(WidgetConfig.TYPE_NAMES[widget.type]);
            boolean photo = widget.type == WidgetConfig.TYPE_PHOTO;
            ((TextView) row.findViewById(R.id.rowSubtitle)).setText(photo ? widget.sizeLabel()
                    : a.getString(R.string.widgets_row_subtitle, widget.sizeLabel(),
                            a.getString(WidgetConfig.THEME_NAMES[widget.theme])));

            FrameLayout holder = row.findViewById(R.id.rowPreview);
            float scale = Math.min(dp(112) / (float) LauncherWidgetView.widthPx(a, widget.cols),
                    dp(80) / (float) LauncherWidgetView.heightPx(a, widget.rows));
            addScaledPreview(holder, widget, scale);
            if (photo) {
                holder.setContentDescription(a.getString(R.string.widgets_choose_photo));
                holder.setOnClickListener(v -> a.pickWidgetPhoto(widget));
            }
            list.addView(row);
        }

        dialog.findViewById(R.id.widgetsEmpty)
                .setVisibility(widgets.isEmpty() && !editingIsNew ? View.VISIBLE : View.GONE);
    }

    private void refreshEditor() {
        View editor = dialog.findViewById(R.id.widgetEditor);
        if (editing == null) {
            editor.setVisibility(View.GONE);
            return;
        }
        editor.setVisibility(View.VISIBLE);
        ((TextView) dialog.findViewById(R.id.widgetEditorTitle)).setText(
                editingIsNew ? R.string.widgets_editor_new : R.string.widgets_editor_edit);

        // Only a new widget can change type
        dialog.findViewById(R.id.widgetTypeGroup).setVisibility(editingIsNew ? View.VISIBLE : View.GONE);
        for (int i = 0; i < typeChips.length; i++) {
            boolean available = WidgetStore.canAdd(widgets, WidgetConfig.TYPES[i]);
            typeChips[i].setEnabled(available);
            typeChips[i].setAlpha(available ? 1f : 0.4f);
            typeChips[i].setSelected(WidgetConfig.TYPES[i] == editing.type);
        }
        for (int i = 0; i < sizeChips.length; i++)
            sizeChips[i].setSelected(WidgetConfig.SIZES[i][0] == editing.cols
                    && WidgetConfig.SIZES[i][1] == editing.rows);
        int[] names = editing.type == WidgetConfig.TYPE_CONTROLLERS
                ? WidgetConfig.CHARGE_STYLES : editing.type == WidgetConfig.TYPE_ACTIVITY
                ? WidgetConfig.ACTIVITY_STYLES : WidgetConfig.STYLE_NAMES;
        for (int i = 0; i < styleChips.length; i++) {
            styleChips[i].setText(names[i]);
            styleChips[i].setSelected(i == editing.style);
        }
        for (int i = 0; i < swatches.length; i++) swatches[i].setSelected(i == editing.theme);

        hands.setVisibility(editing.type == WidgetConfig.TYPE_CONTROLLERS ? View.VISIBLE : View.GONE);
        hands.setSelected(editing.showHands);
        hands.setText((editing.showHands ? "✓  " : "") + a.getString(R.string.controller_labels));
        boolean photo = editing.type == WidgetConfig.TYPE_PHOTO;
        dialog.findViewById(R.id.widgetAppearance).setVisibility(photo ? View.GONE : View.VISIBLE);

        dialog.findViewById(R.id.widgetEditActions).setVisibility(editingIsNew ? View.GONE : View.VISIBLE);
        dialog.findViewById(R.id.widgetNewActions).setVisibility(editingIsNew ? View.VISIBLE : View.GONE);

        FrameLayout holder = dialog.findViewById(R.id.widgetPreviewHolder);
        holder.removeAllViews();
        float scale = Math.min(1f, Math.min(dp(370) / (float) LauncherWidgetView.widthPx(a, editing.cols),
                dp(240) / (float) LauncherWidgetView.heightPx(a, editing.rows)));
        addScaledPreview(holder, editing, scale);
        holder.setOnClickListener(photo ? v -> a.pickWidgetPhoto(editing) : null);
        holder.setClickable(photo);
        holder.setFocusable(photo);
        holder.setContentDescription(photo ? a.getString(R.string.widgets_choose_photo) : null);
    }

    /** Puts a non-interactive preview of the widget into a holder, scaled down to fit */
    private void addScaledPreview(FrameLayout holder, WidgetConfig widget, float scale) {
        int nativeW = LauncherWidgetView.widthPx(a, widget.cols);
        int nativeH = LauncherWidgetView.heightPx(a, widget.rows);

        LauncherWidgetView view = WidgetViewFactory.create(a, widget);
        view.setPreview(true);
        view.setPivotX(0);
        view.setPivotY(0);
        view.setScaleX(scale);
        view.setScaleY(scale);

        holder.removeAllViews();
        ViewGroupParams.apply(holder, Math.round(nativeW * scale), Math.round(nativeH * scale));
        holder.addView(view, new FrameLayout.LayoutParams(nativeW, nativeH));
        if (holder.getId() == R.id.widgetPreviewHolder) {
            View parent = (View) holder.getParent();
            parent.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View card, int l, int t, int r, int b,
                        int oldL, int oldT, int oldR, int oldB) {
                    if (view.getParent() != holder) {
                        card.removeOnLayoutChangeListener(this);
                        return;
                    }
                    int available = card.getWidth() - card.getPaddingLeft() - card.getPaddingRight();
                    if (available <= 0) return;
                    float fit = Math.min(scale, available / (float) nativeW);
                    if (fit == view.getScaleX()) return;
                    view.setScaleX(fit);
                    view.setScaleY(fit);
                    ViewGroupParams.apply(holder, Math.round(nativeW * fit), Math.round(nativeH * fit));
                }
            });
            parent.requestLayout();
        }
    }

    /** Sets the size of a holder, keeping its other layout params */
    private static abstract class ViewGroupParams {
        static void apply(View view, int width, int height) {
            android.view.ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (lp == null) lp = new android.view.ViewGroup.LayoutParams(width, height);
            lp.width = width;
            lp.height = height;
            view.setLayoutParams(lp);
        }
    }

    private int dp(float value) {
        return a.dp(value);
    }
}
