package com.threethan.launcher.activity.dialog;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.view.widget.LauncherWidgetView;
import com.threethan.launcher.activity.view.widget.WidgetViewFactory;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.WidgetStore;
import com.threethan.launchercore.util.LcDialog;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Dialog for adding, editing, ordering and removing home screen widgets.
 * Changes to existing widgets apply immediately; a new widget is added with the Add button.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")
public class WidgetsDialog extends LcDialog<LauncherActivity> {
    private static WeakReference<AlertDialog> instance;
    private static WeakReference<WidgetsDialog> current;

    private AlertDialog dialog;
    private List<WidgetConfig> widgets;
    /** The widget shown in the editor, or null if the editor is closed */
    private WidgetConfig editing;
    private boolean editingIsNew;

    private TextView[] typeChips;
    private TextView[] sizeChips;
    private View[] swatches;

    public WidgetsDialog(LauncherActivity activity) {
        super(activity, R.layout.dialog_widgets);
    }

    /** Called when a photo widget's picture was changed, to update previews */
    public static void notifyPhotoChanged() {
        WidgetsDialog dialog = current == null ? null : current.get();
        if (dialog != null) dialog.a.runOnUiThread(dialog::refreshAll);
    }

    @Nullable
    @Override
    public AlertDialog show() {
        if (instance != null && instance.get() != null) try {
            instance.get().dismiss();
        } catch (Exception ignored) {}

        dialog = super.show();
        if (dialog == null) return null;
        SettingsDialog.applyModernWindow(dialog);
        instance = new WeakReference<>(dialog);
        current = new WeakReference<>(this);
        dialog.setOnDismissListener(d -> {
            discardDraft();
            if (current != null && current.get() == this) current = null;
        });

        View dismiss = dialog.findViewById(R.id.dismissButton);
        dismiss.post(dismiss::requestFocus);

        widgets = WidgetStore.load(a.getDataStoreEditor());

        Switch enabledSwitch = dialog.findViewById(R.id.widgetsEnabledSwitch);
        enabledSwitch.setChecked(WidgetStore.isEnabled(a.getDataStoreEditor()));
        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            a.getDataStoreEditor().putBoolean(Settings.KEY_WIDGETS_ENABLED, checked);
            notifyLauncher();
        });

        TextView sourceInfo = dialog.findViewById(R.id.widgetSourceInfo);
        dialog.findViewById(R.id.widgetSourceCheck).setOnClickListener(v -> {
            sourceInfo.setText(R.string.widgets_source_checking);
            final android.content.Context app = a.getApplicationContext();
            new Thread(() -> {
                final String text = com.threethan.launcher.helper.ControllerBatteryHelper.diagnose(app);
                sourceInfo.post(() -> sourceInfo.setText(text));
            }).start();
        });

        buildChips();
        dialog.findViewById(R.id.widgetAddButton).setOnClickListener(v -> startNew());
        dialog.findViewById(R.id.widgetPhotoButton).setOnClickListener(v -> {
            if (editing != null) a.pickWidgetPhoto(editing.id);
        });
        dialog.findViewById(R.id.widgetMoveUp).setOnClickListener(v -> move(-1));
        dialog.findViewById(R.id.widgetMoveDown).setOnClickListener(v -> move(1));
        dialog.findViewById(R.id.widgetRemove).setOnClickListener(v -> removeEditing());
        dialog.findViewById(R.id.widgetCancel).setOnClickListener(v -> {
            discardDraft();
            refreshAll();
        });
        dialog.findViewById(R.id.widgetConfirm).setOnClickListener(v -> confirmNew());

        refreshAll();
        return dialog;
    }

    // Building the pickers
    private void buildChips() {
        LinearLayout typeRow = dialog.findViewById(R.id.widgetTypeChips);
        typeChips = new TextView[WidgetConfig.TYPES.length];
        for (int i = 0; i < typeChips.length; i++) {
            final int type = WidgetConfig.TYPES[i];
            typeChips[i] = makeChip(a.getString(WidgetConfig.TYPE_NAMES[i]), i < typeChips.length - 1);
            typeChips[i].setOnClickListener(v -> {
                if (editing == null || !editingIsNew) return;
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
                if (editing == null) return;
                editing.cols = size[0];
                editing.rows = size[1];
                onEdited();
            });
            sizeRow.addView(sizeChips[i]);
        }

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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) swatch.setTooltipText(name);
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
        chip.setSingleLine();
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
        if (widgets.size() >= WidgetConfig.MAX_WIDGETS) {
            LcDialog.toast(a.getString(R.string.widgets_limit, WidgetConfig.MAX_WIDGETS));
            return;
        }
        discardDraft();
        editing = WidgetConfig.createNew(WidgetConfig.TYPE_ACTIVITY);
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

    private void move(int direction) {
        if (editing == null || editingIsNew) return;
        int from = widgets.indexOf(editing);
        int to = from + direction;
        if (from < 0 || to < 0 || to >= widgets.size()) return;
        widgets.remove(from);
        widgets.add(to, editing);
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
        WidgetStore.save(a.getDataStoreEditor(), widgets);
        notifyLauncher();
    }

    private void notifyLauncher() {
        a.launcherService.forEachActivity(LauncherActivity::refreshWidgets);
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
        LayoutInflater inflater = LayoutInflater.from(a);

        for (WidgetConfig widget : widgets) {
            View row = inflater.inflate(R.layout.item_widget_row, list, false);
            row.setSelected(widget == editing);
            row.setOnClickListener(v -> startEditing(widget));

            ((TextView) row.findViewById(R.id.rowTitle))
                    .setText(WidgetConfig.TYPE_NAMES[widget.type]);
            ((TextView) row.findViewById(R.id.rowSubtitle)).setText(a.getString(
                    R.string.widgets_row_subtitle, widget.sizeLabel(),
                    a.getString(WidgetConfig.THEME_NAMES[widget.theme])));

            FrameLayout holder = row.findViewById(R.id.rowPreview);
            float scale = Math.min(dp(112) / (float) LauncherWidgetView.widthPx(a, widget.cols),
                    dp(80) / (float) LauncherWidgetView.heightPx(a, widget.rows));
            addScaledPreview(holder, widget, scale);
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
        for (int i = 0; i < typeChips.length; i++)
            typeChips[i].setSelected(WidgetConfig.TYPES[i] == editing.type);
        for (int i = 0; i < sizeChips.length; i++)
            sizeChips[i].setSelected(WidgetConfig.SIZES[i][0] == editing.cols
                    && WidgetConfig.SIZES[i][1] == editing.rows);
        for (int i = 0; i < swatches.length; i++) swatches[i].setSelected(i == editing.theme);

        TextView photoButton = dialog.findViewById(R.id.widgetPhotoButton);
        photoButton.setVisibility(editing.type == WidgetConfig.TYPE_PHOTO ? View.VISIBLE : View.GONE);
        photoButton.setText(WidgetStore.hasPhoto(a, editing.id)
                ? R.string.widgets_change_photo : R.string.widgets_choose_photo);

        dialog.findViewById(R.id.widgetEditActions).setVisibility(editingIsNew ? View.GONE : View.VISIBLE);
        dialog.findViewById(R.id.widgetNewActions).setVisibility(editingIsNew ? View.VISIBLE : View.GONE);

        FrameLayout holder = dialog.findViewById(R.id.widgetPreviewHolder);
        holder.removeAllViews();
        float scale = Math.min(1f, Math.min(dp(370) / (float) LauncherWidgetView.widthPx(a, editing.cols),
                dp(240) / (float) LauncherWidgetView.heightPx(a, editing.rows)));
        addScaledPreview(holder, editing, scale);
    }

    /** Puts a non-interactive example of the widget into a holder, scaled down to fit */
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
