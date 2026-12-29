package com.threethan.launcher.activity.dialog;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.threethan.launcher.BuildConfig;
import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.support.SettingsManager;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.helper.AppBackgroundHelper;
import com.threethan.launcher.helper.AppExt;
import com.threethan.launcher.helper.Compat;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launcher.helper.PlaytimeHelper;
import com.threethan.launcher.helper.SettingsSaver;
import com.threethan.launcher.helper.VariantHelper;
import com.threethan.launcher.updater.LauncherUpdater;
import com.threethan.launchercore.util.App;
import com.threethan.launchercore.util.LcDialog;
import com.threethan.launchercore.util.Platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
    SettingsDialog

    This class handles the main settings page, including setting/getting preferences, button states,
    and making sure settings are correctly applied to launcher activities
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")

public class SettingsDialog {
    private static boolean clearedLabel;
    private static boolean clearedIconCache;
    private static boolean clearedIconCustom;
    private static boolean clearedSort;
    private static boolean clearedGroups;
    private final LauncherActivity a;
    private final SettingsScreen screen;

    public SettingsDialog(LauncherActivity activity) {
        a = activity;
        screen = new SettingsScreen(a, this);
    }

    public void show() {
        screen.show(SettingsScreen.Page.GENERAL);
    }

    public void showLanguage() {
        screen.show(SettingsScreen.Page.LANGUAGE);
    }

    void bindGeneral(View dialog) {
        // Edit
        TextView editButton = dialog.findViewById(R.id.editModeButton);
        if (a.isEditing()) editButton.setText(R.string.edit_done);
        editButton.setOnClickListener(v -> {
            screen.close();
            if (!a.isEditing()) {
                ArrayList<String> groups = a.settingsManager.getAppGroupsSorted(true);
                if (groups.size() > 1)
                    a.settingsManager.setSelectedGroups(new HashSet<>(java.util.Collections.singleton(groups.get(0))));
            }
            a.setEditMode(!a.isEditing());
        });

        View addWebsite = dialog.findViewById(R.id.addWebsiteButton);
        addWebsite.setOnClickListener(v -> a.addWebsite());

        // Group enabled state
        if (a.canEdit()) {
            editButton.setVisibility(View.VISIBLE);
            addWebsite.setVisibility(View.GONE);
        } else {
            editButton.setVisibility(View.GONE);
            addWebsite.setVisibility(View.VISIBLE);
        }

        // Auto-Multitasking
        Switch multitaskSwitch = dialog.findViewById(R.id.multitaskSwitch);
        if (Platform.supportsNewVrOsMultiWindow()) {
            multitaskSwitch.setVisibility(View.VISIBLE);
            attachSwitchToSetting(multitaskSwitch, Settings.KEY_NEW_MULTITASK,
                    Settings.DEFAULT_NEW_MULTITASK, null, true);
        } else
            multitaskSwitch.setVisibility(View.GONE);

        // Update button
        View install = dialog.findViewById(R.id.updateButton);
        if (LauncherUpdater.isAppUpdateAvailable()) install.setVisibility(View.VISIBLE);
        install.setOnClickListener(v -> new LauncherUpdater(a).checkAppUpdateAndInstall());
        LauncherUpdater.getShouldNotifyUpdates(s -> {
            if (!s) {
                View notifyUpdatesButton = dialog.findViewById(R.id.notifyUpdateButton);
                notifyUpdatesButton.post(() -> {
                    notifyUpdatesButton.setVisibility(View.VISIBLE);
                    notifyUpdatesButton.setOnClickListener(v -> {
                        LauncherUpdater.setShouldNotifyUpdates(true);
                        notifyUpdatesButton.setVisibility(View.GONE);
                    });
                });
            }
        });

        // Variants button
        if (VariantHelper.hasVariants(a)) {
            dialog.findViewById(R.id.manageVariantsButton).setOnClickListener(view -> screen.open(SettingsScreen.Page.VARIANTS));
        } else {
            dialog.findViewById(R.id.manageVariantsButton).setVisibility(View.GONE);
        }

        // Refresh button
        dialog.findViewById(R.id.refreshButton).setOnClickListener(view -> {
            view.setEnabled(false);
            LauncherActivity fi = LauncherActivity.getForegroundInstance();
            if (fi != null) Compat.clearIconCacheNoRefresh(fi);
            a.launcherService.forEachActivity(LauncherActivity::forceRefreshPackages);
            a.launcherService.forEachActivity(LauncherActivity::refreshInterface);

            Compat.restartFully();
        });
    }

    void bindAppearance(View dialog) {
        ImageView[] views = {
                dialog.findViewById(R.id.background0),
                dialog.findViewById(R.id.background1),
                dialog.findViewById(R.id.background2),
                dialog.findViewById(R.id.background3),
                dialog.findViewById(R.id.background4),
                dialog.findViewById(R.id.background5),
                dialog.findViewById(R.id.background6),
                dialog.findViewById(R.id.background7),
                dialog.findViewById(R.id.background8),
                dialog.findViewById(R.id.background9),
                dialog.findViewById(R.id.background_custom)
        };

        ImageView transBg;
        if (PlatformExt.supportsTransparentBackgroundOpt()) {
            transBg = views[views.length - 2];
            transBg.setImageResource(R.drawable.bg_trans_icon);
        } else {
            transBg = null;
        }

        int background = a.getDataStoreEditor().getInt(Settings.KEY_BACKGROUND,
                Platform.isTv()
                        ? Settings.DEFAULT_BACKGROUND_TV
                        : Settings.DEFAULT_BACKGROUND_VR);
        if (background < 0 || background >= views.length) background = views.length - 1;

        for (ImageView image : views) {
            image.setClipToOutline(true);
        }
        // The selected wallpaper is marked with an accent ring (state_selected)
        final HorizontalScrollView wallpaperScroll = dialog.findViewById(R.id.wallpaperScroll);
        final View initiallySelected = views[background];
        initiallySelected.setSelected(true);
        wallpaperScroll.post(() -> scrollToCenter(wallpaperScroll, initiallySelected, false));

        for (int i = 0; i < views.length; i++) {
            int index = i;
            views[i].setOnClickListener(view -> {
                int lastIndex = a.getDataStoreEditor().getInt(Settings.KEY_BACKGROUND,
                        Platform.isTv()
                                ? Settings.DEFAULT_BACKGROUND_TV
                                : Settings.DEFAULT_BACKGROUND_VR);
                if (lastIndex >= SettingsManager.BACKGROUND_DRAWABLES.length || lastIndex < 0)
                    lastIndex = SettingsManager.BACKGROUND_DRAWABLES.length;
                ImageView last = views[lastIndex];

                if (index == views.length-1) {
                    if (!a.showFilePicker(LauncherActivity.FilePickerTarget.WALLPAPER)) {
                        return;
                    }
                }

                if (PlatformExt.supportsTransparentBackgroundOpt()) {
                    if (view == transBg) {
                        // Set non-zero alpha to prevent compositing issues
                        if (a.getDataStoreEditor().getInt(Settings.KEY_BACKGROUND_ALPHA, Settings.DEFAULT_ALPHA) == 0) {
                            a.getDataStoreEditor().putInt(Settings.KEY_BACKGROUND_ALPHA, 1);
                            a.postDelayed(a::refreshBackground, 500);
                        }
                    } else {
                        // Revert
                        if (a.getDataStoreEditor().getInt(Settings.KEY_BACKGROUND_ALPHA, Settings.DEFAULT_ALPHA) == 1) {
                            a.getDataStoreEditor().putInt(Settings.KEY_BACKGROUND_ALPHA, 0);
                        }
                    }
                }

                if (last == view) return;

                last.setSelected(false);
                view.setSelected(true);
                scrollToCenter(wallpaperScroll, view, true);

                // Set the background
                a.setBackground(index);

            });
        }

        // Icons & Layout
        SeekBar scale = dialog.findViewById(R.id.scaleSeekBar);
        IconPreview preview = new IconPreview(a, dialog);

        Runnable updateScale = () -> {
            int scaleValue = a.getDataStoreEditor().getInt(
                    LauncherActivity.layoutHorizontal ? Settings.KEY_SCALE_HORIZONTAL : Settings.KEY_SCALE_VERTICAL,
                    LauncherActivity.layoutHorizontal ? Settings.DEFAULT_SCALE_HORIZONTAL : Settings.DEFAULT_SCALE_VERTICAL);
            scale.setProgress(scaleValue);
        };
        updateScale.run();

        scale.post(() -> scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int value, boolean b) {
                a.getDataStoreEditor().putInt(LauncherActivity.layoutHorizontal
                        ? Settings.KEY_SCALE_HORIZONTAL
                        : Settings.KEY_SCALE_VERTICAL, value);
                LauncherActivity.iconScale = value;
                preview.update();
                AppBackgroundHelper.invalidateIconCornerRadius(a);
                a.refreshAdapters();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                a.launcherService.forEachActivity(LauncherActivity::refreshInterface);
            }
        }));
        scale.setMax(Settings.MAX_SCALE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) scale.setMin(Settings.MIN_SCALE);

        SeekBar margin = dialog.findViewById(R.id.marginSeekBar);

        Runnable updateMargin = () -> {
            int marginValue = a.getDataStoreEditor().getInt(
                    LauncherActivity.layoutHorizontal
                        ? Settings.KEY_MARGIN_HORIZONTAL
                        : Settings.KEY_MARGIN_VERTICAL,
                    LauncherActivity.layoutHorizontal
                            ? Settings.DEFAULT_MARGIN_HORIZONTAL
                            : Settings.DEFAULT_MARGIN_VERTICAL);
            margin.setProgress(marginValue);
        };
        updateMargin.run();
        margin.post(() -> margin.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int value, boolean b) {
                a.getDataStoreEditor().putInt(LauncherActivity.layoutHorizontal
                        ? Settings.KEY_MARGIN_HORIZONTAL
                        : Settings.KEY_MARGIN_VERTICAL, value);
                LauncherActivity.iconMargin = value;
                preview.update();
                a.refreshAdapters();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                a.launcherService.forEachActivity(LauncherActivity::refreshInterface);
            }
        }));
        margin.setMax(40);
        Runnable updateCornerRadius = () -> {};
        if (Platform.isPhone()) {
            dialog.findViewById(R.id.cornerRow).setVisibility(View.GONE);
        } else {
            SeekBar cornerRadius = dialog.findViewById(R.id.cornerSeekBar);
            updateCornerRadius = () -> {
                int radius = a.getDataStoreEditor().getInt(
                        LauncherActivity.layoutHorizontal ?
                                Settings.KEY_ICON_CORNER_RADIUS_HORIZONTAL :
                                Settings.KEY_ICON_CORNER_RADIUS_VERTICAL,
                        LauncherActivity.layoutHorizontal ?
                                Settings.DEFAULT_ICON_CORNER_RADIUS_HORIZONTAL :
                                Settings.DEFAULT_ICON_CORNER_RADIUS_VERTICAL);
                cornerRadius.setProgress(radius);
            };
            updateCornerRadius.run();
            cornerRadius.post(() -> cornerRadius.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int value, boolean b) {
                    a.getDataStoreEditor().putInt(
                            LauncherActivity.layoutHorizontal ?
                                    Settings.KEY_ICON_CORNER_RADIUS_HORIZONTAL :
                                    Settings.KEY_ICON_CORNER_RADIUS_VERTICAL, value);
                    preview.update();
                    AppBackgroundHelper.invalidateIconCornerRadius(a);
                    a.postDelayed(() -> AppBackgroundHelper.invalidateIconCornerRadius(a), 250);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    a.launcherService.forEachActivity(LauncherActivity::refreshInterface);
                }
            }));
            cornerRadius.setMax(30);
        }

        preview.update();
        Runnable finalUpdateCornerRadius = updateCornerRadius;
        attachSwitchToSetting(dialog.findViewById(R.id.iconHorizontalSwitch),
                Settings.KEY_LIST_HORIZONTAL, Settings.DEFAULT_LIST_HORIZONTAL,
                v -> {
                    LauncherActivity.layoutHorizontal = v;
                    a.launcherService.forEachActivity(LauncherActivity::resetAdapters);
                    finalUpdateCornerRadius.run();
                    updateScale.run();
                    updateMargin.run();
                    preview.update();
                }, false);

    }

    void bindAdvanced(View dialog) {
        dialog.findViewById(R.id.alphaGroup)
                .setVisibility(Platform.isQuest() ? View.VISIBLE : View.GONE);

        if (Platform.isQuest()) {
            SeekBar alpha = dialog.findViewById(R.id.alphaSeekBar);
            alpha.setProgress(255 - a.getDataStoreEditor().getInt(Settings.KEY_BACKGROUND_ALPHA, Settings.DEFAULT_ALPHA));
            alpha.post(() -> alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int value, boolean b) {
                    a.getDataStoreEditor().putInt(Settings.KEY_BACKGROUND_ALPHA, 255 - value);
                    a.post(a::refreshBackground);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    a.postDelayed(() -> a.launcherService.forEachActivity(LauncherActivity::refreshBackground), 50);
                }
            }));
            Switch alphaPreserve = dialog.findViewById(R.id.alphaPreserveSwitch);
            Switch alphaClamp = dialog.findViewById(R.id.alphaClampSwitch);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Platform.isQuest()) {
                attachSwitchToSetting(alphaPreserve, Settings.KEY_BACKGROUND_ALPHA_PRESERVE,
                        Settings.DEFAULT_BACKGROUND_ALPHA_PRESERVE, v ->
                                a.postDelayed(() -> a.launcherService
                                        .forEachActivity(LauncherActivity::refreshBackground), 500), false);
                alphaPreserve.setVisibility(View.VISIBLE);

                if (PlatformExt.doesSupportBlendEffects()) {
                    attachSwitchToSetting(alphaClamp, Settings.KEY_BACKGROUND_BLUR,
                            Settings.DEFAULT_BACKGROUND_BLUR, v -> a.postDelayed(() -> a.launcherService
                                    .forEachActivity(LauncherActivity::refreshBackground), 500), false);
                    alphaClamp.setVisibility(View.VISIBLE);
                }
            } else if (Platform.isQuest()) {
                // Quest 1 supports alpha but not alpha preserve: only the slider row is shown
            }
            if (PlatformExt.supportsTransparentBackgroundOpt() && a.getDataStoreEditor().getInt(
                    Settings.KEY_BACKGROUND, -1) == SettingsManager.BACKGROUND_DRAWABLES.length - 1) {
                dialog.findViewById(R.id.alphaBlockedMessage).setVisibility(View.VISIBLE);
                dialog.findViewById(R.id.alphaSection).setVisibility(View.GONE);
            }
        }

        // Advanced
        attachSwitchToSetting(dialog.findViewById(R.id.longPressEditSwitch),
                Settings.KEY_DETAILS_LONG_PRESS, Settings.DEFAULT_DETAILS_LONG_PRESS, null, true);

        dialog.findViewById(R.id.playtimeSection).setVisibility(!Platform.isTv()
                && !PlatformExt.isMetastoreBuild()
                ? View.VISIBLE : View.GONE);

        attachSwitchToSetting(dialog.findViewById(R.id.showPlaytimesSwitch),
                Settings.KEY_SHOW_TIMES_BANNER, Settings.DEFAULT_SHOW_TIMES_BANNER,
                b -> a.launcherService.forEachActivity(LauncherActivity::refreshInterface), false);
        dialog.findViewById(R.id.openUsageSettings).setOnClickListener(v -> PlaytimeHelper.requestPermission());

        attachSwitchToSetting(dialog.findViewById(R.id.reduceMotionSwitch),
                Settings.KEY_REDUCE_MOTION, Settings.DEFAULT_REDUCE_MOTION, v
                        -> a.launcherService.forEachActivity(a
                        -> a.postDelayed(a::refreshInterface, 500)
                ), false);

        // New label duration spinner
        LauncherActivity ctx = LauncherActivity.getForegroundInstance();
        if (ctx != null) {
            final Spinner newLabelDurationSpinner = dialog.findViewById(R.id.newLabelDurationSpinner);
            final int newLabelValue = a.getDataStoreEditor().getInt(
                    Settings.KEY_TAG_MAX_DURATION,
                    Settings.DEFAULT_KEY_TAG_MAX_DURATION);
            final int newLabelIndex = Settings.NEWLY_ADDED_DURATION_OPTIONS.indexOf(newLabelValue);

            List<String> items = new ArrayList<>();
            for (Integer n : Settings.NEWLY_ADDED_DURATION_OPTIONS)
                items.add(n == 0 ? ctx.getString(R.string.new_label_duration_zero)
                        : ctx.getString(R.string.new_label_duration_template, n));

            ArrayAdapter<String> adapter
                    = new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, items);
            newLabelDurationSpinner.setAdapter(adapter);
            if (newLabelIndex >= 0) newLabelDurationSpinner.setSelection(newLabelIndex);
            newLabelDurationSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    ctx.getDataStoreEditor().putInt(Settings.KEY_TAG_MAX_DURATION,
                            Settings.NEWLY_ADDED_DURATION_OPTIONS.get(position));
                }
                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });
        }

        // Launch Section
        final Spinner defaultBrowserSpinner = dialog.findViewById(R.id.launchBrowserSpinner);

        final int defaultBrowserSelection = a.getDataStoreEditor().getInt(
                Settings.KEY_DEFAULT_BROWSER,
                SettingsManager.getDefaultBrowser());
        LcDialog.initSpinner(defaultBrowserSpinner,
                Platform.isQuest()
                        ? R.array.advanced_launch_browsers_quest
                        : R.array.advanced_launch_browsers,
                p -> a.getDataStoreEditor().putInt(Settings.KEY_DEFAULT_BROWSER, p),
                defaultBrowserSelection);

        dialog.findViewById(R.id.fullyCloseButton).setOnClickListener(v -> {
            LauncherActivity foregroundInstance = LauncherActivity.getForegroundInstance();
            LcDialog.closeAll();
            if (foregroundInstance != null && foregroundInstance.launcherService != null) {
                foregroundInstance.launcherService.forEachActivity(Activity::finishAffinity);
                foregroundInstance.finishAffinity();
            }
        });

        if (BuildConfig.DEBUG) {
            View crashButton = dialog.findViewById(R.id.forceCrashButton);
            crashButton.setVisibility(View.VISIBLE);
            crashButton.setOnClickListener(v -> {
                throw new RuntimeException("Forced crash from settings dialog");
            });
        }

        // Search settings
        attachSwitchToSetting(dialog.findViewById(R.id.searchWebSwitch),
                Settings.KEY_SEARCH_WEB, Settings.DEFAULT_SEARCH_WEB);
        attachSwitchToSetting(dialog.findViewById(R.id.searchHiddenSwitch),
                Settings.KEY_SEARCH_HIDDEN, Settings.DEFAULT_SEARCH_HIDDEN);

        // Save/load settings
        View loadSettings = dialog.findViewById(R.id.loadSettingsButton);
        loadSettings.setAlpha(SettingsSaver.canLoad(a) ? 1F : 0.5F);
        loadSettings.setOnClickListener((view) -> {
            if (SettingsSaver.canLoad(a)) {
                screen.close();
                SettingsSaver.load(a);
            } else {
                LcDialog.toast(a.getString(R.string.pref_missing_backup));
            }
        });

        View saveSettings = dialog.findViewById(R.id.saveSettingsButton);
        saveSettings.setOnClickListener((view) -> {
            SettingsSaver.save(a);
            loadSettings.setAlpha(1F);
        });

        // Save/load settings
        View loadGroupings = dialog.findViewById(R.id.loadGroupingsButton);
        loadGroupings.setAlpha(SettingsSaver.canLoadSort(a) ? 1F : 0.5F);
        loadGroupings.setOnClickListener((view) -> {
            if (SettingsSaver.canLoadSort(a)) {
                screen.close();
                SettingsSaver.loadSort(a);
            } else {
                LcDialog.toast(a.getString(R.string.pref_missing_backup));
            }
        });

        View saveGroupings = dialog.findViewById(R.id.saveGroupingsButton);
        saveGroupings.setOnClickListener((view) -> {
            SettingsSaver.saveSort(a);
            loadGroupings.setAlpha(1F);
        });


        // Banner mode
        final Map<App.Type, Switch> switchByType = new HashMap<>();
        switchByType.put(App.Type.PHONE, dialog.findViewById(R.id.bannerPhoneSwitch));
        switchByType.put(App.Type.VR, dialog.findViewById(R.id.bannerVrSwitch));
        switchByType.put(App.Type.TV, dialog.findViewById(R.id.bannerTvSwitch));
        switchByType.put(App.Type.PANEL, dialog.findViewById(R.id.bannerPanelSwitch));
        switchByType.put(App.Type.WEB, dialog.findViewById(R.id.bannerWebsiteSwitch));

        for (App.Type type : switchByType.keySet()) {
            if (PlatformExt.getSupportedAppTypes().contains(type)) {
                Objects.requireNonNull(switchByType.get(type)).setVisibility(View.VISIBLE);

                final Switch bSwitch = switchByType.get(type);
                if (bSwitch == null) continue;
                bSwitch.setChecked(SettingsManager.isTypeBanner(type));
                bSwitch.setOnCheckedChangeListener((switchView, value)
                        -> SettingsManager.setTypeBanner(type, value));
            } else {
                Objects.requireNonNull(switchByType.get(type)).setVisibility(View.GONE);
            }
        }

        // Names
        attachSwitchToSetting(dialog.findViewById(R.id.namesSquareSwitch),
                Settings.KEY_SHOW_NAMES_SQUARE, Settings.DEFAULT_SHOW_NAMES_SQUARE,
                v -> a.postDelayed(() ->
                        a.launcherService.forEachActivity(LauncherActivity::forceRefreshPackages), 500),
                false);

        attachSwitchToSetting(dialog.findViewById(R.id.namesBannerSwitch),
                Settings.KEY_SHOW_NAMES_BANNER, Settings.DEFAULT_SHOW_NAMES_BANNER,
                v -> a.postDelayed(() ->
                        a.launcherService.forEachActivity(LauncherActivity::forceRefreshPackages), 500),
                false);

        // Clear buttons (limited to one use to prevent bugs due to spamming)
        clearedLabel = false;

        View clearLabel = dialog.findViewById(R.id.clearLabelButton);
        clearLabel.setOnClickListener(view -> {
            if (!clearedLabel) {
                Compat.clearLabels(a);
                clearLabel.setAlpha(0.5f);
                clearedLabel = true;
            }
        });
        View iconSettings = dialog.findViewById(R.id.iconSettingsButton);
        iconSettings.setOnClickListener(view -> screen.open(SettingsScreen.Page.ICONS));

        View groupSettings = dialog.findViewById(R.id.groupDefaultsInfoButton);
        groupSettings.setOnClickListener(view -> screen.open(SettingsScreen.Page.GROUPS));

    }

    /** Applies the modern dark-glass window background to a settings-style dialog. */
    public static void applyModernWindow(AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawableResource(R.drawable.st_dialog_bg);
    }

    private static void scrollToCenter(HorizontalScrollView scroll, View child, boolean smooth) {
        int target = Math.max(0, child.getLeft() + child.getWidth() / 2 - scroll.getWidth() / 2);
        if (smooth) scroll.smoothScrollTo(target, 0);
        else scroll.scrollTo(target, 0);
    }

    /**
     * Attaches a toggle switch to a specific setting
     * @param toggle Switch ui element
     * @param setting Setting string key
     * @param def Default setting value
     */
    private void attachSwitchToSetting(CompoundButton toggle, String setting,
                                       boolean def) {
        attachSwitchToSetting(toggle, setting, def, null, false);
    }

    /**
     * Attaches a toggle switch to a specific setting
     * @param toggle Switch ui element
     * @param setting Setting string key
     * @param def Default setting value
     * @param onSwitch Consumes the new value when it is changed, after writing to the datastore
     * @param inverted If true, inverts the setting
     */
    private void attachSwitchToSetting(CompoundButton toggle, String setting,
                                       boolean def, Consumer<Boolean> onSwitch, boolean inverted) {
        toggle.setChecked(inverted != a.getDataStoreEditor().getBoolean(setting, def));
        toggle.setOnCheckedChangeListener((compoundButton, value) -> {
            a.getDataStoreEditor().putBoolean(setting, inverted != value);
            if (onSwitch != null) onSwitch.accept(inverted != value);
            a.launcherService.forEachActivity(LauncherActivity::refreshInterface);
        });
    }

    void showGroupSettings() {
        clearedSort = false;
        clearedGroups = false;

        View dialog = screen.inflate(R.layout.dialog_setting_reset_groups);

        View clearSort = dialog.findViewById(R.id.resortOnly);
        clearSort.setOnClickListener(view -> {
            if (!clearedSort) {
                Compat.clearSort(a);
                clearSort.setAlpha(0.5f);
                clearedSort = true;

                LcDialog.toast(a.getText(R.string.default_groups_resort_only_toast_main),
                        a.getString(R.string.default_groups_resort_only_toast_bold),
                        false);
            }
        });

        StringBuilder builder = new StringBuilder();
        for (App.Type type : PlatformExt.getSupportedAppTypes()) {
            builder.append(AppExt.getTypeString(a, type))
                    .append(" : ")
                    .append(SettingsManager.groupLabel(a, SettingsManager.getDefaultGroupFor(type)))
                    .append("\n");
        }

        TextView info = dialog.findViewById(R.id.infoText);
        info.setText(a.getString(R.string.default_groups_info, builder.toString()));


        View clearDefaults = dialog.findViewById(R.id.resetGroups);
        clearDefaults.setOnClickListener(view -> {
            if (!clearedGroups) {
                Compat.resetDefaultGroups(a);
                clearDefaults.setAlpha(0.5f);
                clearedGroups = true;
                clearSort.setAlpha(0.5f);
                clearedSort = true;

                LcDialog.toast(a.getString(R.string.default_groups_reset_groups_toast_main),
                        a.getString(R.string.default_groups_reset_groups_toast_bold),
                        false);

                StringBuilder builder2 = new StringBuilder();
                for (App.Type type : PlatformExt.getSupportedAppTypes()) {
                    builder2.append(AppExt.getTypeString(a, type))
                            .append(" : ")
                            .append(SettingsManager.groupLabel(a, SettingsManager.getDefaultGroupFor(type)))
                            .append("\n");
                }

                info.setText(a.getString(R.string.default_groups_info, builder2.toString()));
            }
        });

        dialog.findViewById(R.id.cancel).setOnClickListener(v -> screen.back());
    }
    public void showIconSettings(LauncherActivity a) {
        clearedIconCache = false;
        clearedIconCustom = false;

        View dialog = screen.inflate(R.layout.dialog_setting_reset_icons);

        View clearCache = dialog.findViewById(R.id.clearCache);
        clearCache.setOnClickListener(view -> {
            if (!clearedIconCache) {
                Compat.clearIconCache(a);
                clearCache.setAlpha(0.5f);
                clearedSort = true;

                LcDialog.toast(a.getString(R.string.toast_cleared_icon_cache));
            }
        });

        View clearAll = dialog.findViewById(R.id.clearAll);
        clearAll.setOnClickListener(view -> {
            if (!clearedIconCustom) {
                Compat.clearIcons(a);
                clearAll.setAlpha(0.5f);
                clearedIconCustom = true;
                clearCache.setAlpha(0.5f);
                clearedIconCache = true;

                LcDialog.toast(a.getString(R.string.toast_cleared_icon_all));
            }
        });

        dialog.findViewById(R.id.cancel).setOnClickListener(v -> screen.back());
    }


}
