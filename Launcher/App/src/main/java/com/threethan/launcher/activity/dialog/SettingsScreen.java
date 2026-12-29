package com.threethan.launcher.activity.dialog;

import android.content.Context;
import android.content.res.XmlResourceParser;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;

import com.threethan.launcher.BuildConfig;
import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.updater.LauncherUpdater;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launcher.helper.QuestGameTuner;
import com.threethan.launchercore.util.Platform;

import java.util.EnumMap;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A single settings surface inside the launcher, including all nested pages. */
final class SettingsScreen {
    enum Page {
        GENERAL(R.string.pref_general, R.drawable.ic_st_tune, R.layout.dialog_settings),
        STYLE(R.string.pref_style, R.drawable.ic_st_image, R.layout.settings_appearance),
        WIDGETS(R.string.widgets_title, R.drawable.ic_st_widgets, R.layout.dialog_widgets),
        BAR(R.string.customize_top_bar, R.drawable.ic_st_layout, R.layout.dialog_edit_top_bar),
        NAVIGATOR(R.string.pref_nav, R.drawable.ic_nav_compass, 0),
        LANGUAGE(R.string.pref_language, R.drawable.ic_st_globe, 0),
        ADVANCED(R.string.pref_more, R.drawable.ic_st_layers, R.layout.dialog_settings_advanced),
        VARIANTS(R.string.manage_variants, 0, R.layout.dialog_variants),
        GROUPS(R.string.group_defaults_button, 0, 0),
        ICONS(R.string.icons_settings_button, 0, 0);

        final int label, icon, layout;
        Page(int label, int icon, int layout) {
            this.label = label;
            this.icon = icon;
            this.layout = layout;
        }

        Page parent() {
            return switch (this) {
                case ICONS, GROUPS -> ADVANCED;
                case GENERAL -> null;
                default -> GENERAL;
            };
        }
    }

    private final LauncherActivity a;
    private final SettingsDialog settings;
    private final EnumMap<Page, TextView> tabs = new EnumMap<>(Page.class);
    private final EnumMap<Page, String> keywords = new EnumMap<>(Page.class);
    private LinearLayout root, sidebar, body;
    private View returnButton, closeWide, closeCompact;
    private boolean compact, showingList;
    private int lastWidth = -1;
    private FrameLayout content;
    private TextView title;
    private EditText search;
    private WidgetsDialog widgets;
    private Page page;
    private final EnumMap<Page, Integer> scrollPositions = new EnumMap<>(Page.class);
    private View launcher;
    private int launcherVisibility;
    private final OnBackPressedCallback callback = new OnBackPressedCallback(true) {
        @Override public void handleOnBackPressed() { back(); }
    };

    SettingsScreen(LauncherActivity activity, SettingsDialog settings) {
        a = activity;
        this.settings = settings;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(a);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(a.dp(radius));
        return bg;
    }

    private Drawable background(boolean selected) {
        if (selected) return shape(0xffefeff1, 24);
        StateListDrawable bg = new StateListDrawable();
        for (int state : new int[]{android.R.attr.state_pressed, android.R.attr.state_hovered,
                android.R.attr.state_focused})
            bg.addState(new int[]{state}, shape(0x20ffffff, 22));
        bg.addState(new int[]{}, shape(0, 22));
        return bg;
    }

    private Drawable icon(int id, int color) {
        if (id == 0) return null;
        Drawable drawable = a.getDrawable(id).mutate();
        drawable.setBounds(0, 0, a.dp(20), a.dp(20));
        drawable.setTint(color);
        return drawable;
    }

    private TextView row(String label, int image, Runnable click) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(0xfff5f5f6);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(a.dp(48));
        t.setPadding(a.dp(14), a.dp(9), a.dp(14), a.dp(9));
        t.setCompoundDrawablePadding(a.dp(12));
        t.setCompoundDrawablesRelative(icon(image, -1), null, null, null);
        if (click != null) {
            t.setBackground(background(false));
            t.setFocusable(true);
            t.setOnClickListener(v -> click.run());
        }
        return t;
    }

    void show(Page first) {
        if (a.settingsVisible || a.isFinishing() || a.isDestroyed()) return;
        showingList = first == Page.GENERAL;
        root = new LinearLayout(a) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                if (width != lastWidth) {
                    if (lastWidth >= a.dp(800) && width < a.dp(800)) showingList = false;
                    lastWidth = width;
                    compact = width < a.dp(800);
                    updatePanes();
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setClickable(true);
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(0xff222224);
        root.setElevation(a.dp(16));
        sidebar = column();
        sidebar.setBackgroundColor(0xff2e2e31);
        sidebar.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(10));
        root.addView(sidebar, new LinearLayout.LayoutParams(a.dp(252), MATCH_PARENT));
        LinearLayout heading = new LinearLayout(a);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView exit = row(a.getString(R.string.settings_title), 0, null);
        exit.setTypeface(null, Typeface.BOLD);
        exit.setTextSize(19);
        heading.addView(exit, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        closeCompact = control(R.drawable.ic_settings_close, R.string.pref_close, this::close);
        heading.addView(closeCompact);
        sidebar.addView(heading);
        search = new EditText(a);
        search.setSingleLine();
        search.setTextSize(14);
        search.setHint(R.string.pref_search);
        search.setHintTextColor(0xffc7c7cb);
        search.setTextColor(-1);
        search.setCompoundDrawablesRelative(icon(R.drawable.ic_st_search, 0xffc7c7cb), null, null, null);
        search.setCompoundDrawablePadding(a.dp(8));
        search.setPadding(a.dp(14), 0, a.dp(12), 0);
        search.setBackground(shape(0xff414144, 22));
        sidebar.addView(search, MATCH_PARENT, a.dp(42));
        ScrollView scroll = new ScrollView(a);
        sidebar.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout list = column();
        list.setPadding(0, a.dp(14), 0, 0);
        scroll.addView(list);
        for (Page p : Page.values()) {
            if (p.icon == 0) continue;
            if (p == Page.NAVIGATOR && (!Platform.isQuest() || PlatformExt.censorUtilities()
                    || PlatformExt.censorLinking())) continue;
            TextView tab = row(a.getString(p.label), p.icon, () -> open(p));
            tabs.put(p, tab);
            list.addView(tab);
        }
        TextView empty = row(a.getString(R.string.pref_empty), 0, null);
        empty.setVisibility(View.GONE);
        list.addView(empty);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                String query = s.toString().trim().toLowerCase(Locale.ROOT);
                int hits = 0;
                for (Page p : tabs.keySet()) {
                    boolean match = query.isEmpty() || keywords.computeIfAbsent(p,
                            SettingsScreen.this::index).contains(query);
                    tabs.get(p).setVisibility(match ? View.VISIBLE : View.GONE);
                    if (match) hits++;
                }
                empty.setVisibility(hits == 0 ? View.VISIBLE : View.GONE);
            }
        });
        TextView version = row("Nexus Launcher  " + BuildConfig.VERSION_NAME, 0, null);
        version.setTextSize(12);
        version.setTextColor(0xffb6b6bb);
        sidebar.addView(version);
        body = column();
        root.addView(body, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1f));
        LinearLayout header = new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, a.dp(12), 0);
        title = row("", 0, null);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextSize(21);
        title.setMinHeight(a.dp(64));
        title.setPadding(a.dp(22), a.dp(10), a.dp(22), a.dp(10));
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        returnButton = control(R.drawable.ic_settings_back, R.string.pref_back, this::back);
        header.addView(returnButton);
        closeWide = control(R.drawable.ic_settings_close, R.string.pref_close, this::close);
        header.addView(closeWide);
        body.addView(header);
        content = new FrameLayout(a);
        body.addView(content, MATCH_PARENT, MATCH_PARENT);
        ViewGroup container = a.findViewById(android.R.id.content);
        launcher = a.findViewById(R.id.container);
        launcherVisibility = launcher.getVisibility();
        launcher.setVisibility(View.INVISIBLE);
        container.addView(root, MATCH_PARENT, MATCH_PARENT);
        root.requestFocus();
        a.settingsVisible = true;
        a.getOnBackPressedDispatcher().addCallback(callback);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) {
                callback.remove();
                disposePage();
                launcher.setVisibility(launcherVisibility);
                a.settingsVisible = false;
            }
        });
        open(first);
        showingList = first == Page.GENERAL;
        updatePanes();
    }

    private View control(int image, int description, Runnable click) {
        android.widget.ImageButton button = new android.widget.ImageButton(a);
        button.setPadding(0, 0, 0, 0);
        button.setImageDrawable(icon(image, -1));
        button.setContentDescription(a.getString(description));
        button.setBackground(background(false));
        button.setLayoutParams(new LinearLayout.LayoutParams(a.dp(46), a.dp(46)));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private void updatePanes() {
        sidebar.getLayoutParams().width = compact ? MATCH_PARENT : a.dp(252);
        sidebar.setVisibility(compact && !showingList ? View.GONE : View.VISIBLE);
        body.setVisibility(compact && showingList ? View.GONE : View.VISIBLE);
        closeCompact.setVisibility(compact ? View.VISIBLE : View.GONE);
        closeWide.setVisibility(compact ? View.GONE : View.VISIBLE);
        returnButton.setVisibility(compact || page != null && page.icon == 0 ? View.VISIBLE : View.GONE);
        tabs.forEach((p, tab) -> {
            boolean active = !compact && page != null && p == (page.icon == 0 ? page.parent() : page);
            int color = active ? 0xff1d1d1f : 0xffededf0;
            tab.setSelected(active);
            tab.setTextColor(color);
            tab.setCompoundDrawablesRelative(icon(p.icon, color), null,
                    compact ? icon(R.drawable.ic_st_chevron, 0xffb6b6bb) : null, null);
            tab.setBackground(background(active));
        });
    }

    private String index(Page p) {
        StringBuilder text = new StringBuilder(a.getString(p.label));
        if (p == Page.GENERAL) text.append(' ').append(a.getString(R.string.pref_updates)).append(" Toolkit Safe Mode Quest Game Tuner ").append(a.getString(R.string.pref_check));
        if (p == Page.BAR) text.append(" VPN Bluetooth Wi-Fi");
        if (p == Page.WIDGETS) text.append(' ').append(a.getString(R.string.pref_widget_terms));
        if (p == Page.LANGUAGE) for (String tag : Settings.LANGUAGE_TAGS)
            text.append(' ').append(nativeName(tag));
        int layout = p == Page.NAVIGATOR ? AddonManagerDialog.determineLayoutRes(a) : p.layout;
        if (layout != 0) try (XmlResourceParser parser = a.getResources().getLayout(layout)) {
            while (parser.next() != XmlResourceParser.END_DOCUMENT) {
                if (parser.getEventType() != XmlResourceParser.START_TAG) continue;
                int id = parser.getAttributeResourceValue("http://schemas.android.com/apk/res/android", "text", 0);
                if (id != 0) text.append(' ').append(a.getText(id));
            }
        } catch (java.io.IOException | org.xmlpull.v1.XmlPullParserException ignored) {}
        return text.toString().toLowerCase(Locale.ROOT);
    }

    private void disposePage() {
        if (widgets != null) widgets.dispose();
        widgets = null;
    }

    private void finishSearch() {
        if (search.hasFocus()) {
            a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
            root.requestFocus();
        }
        search.setText("");
    }

    void close() {
        finishSearch();
        if (root.getParent() instanceof ViewGroup parent) parent.removeView(root);
    }

    void back() {
        if (search.length() > 0) finishSearch();
        else if (compact && showingList) close();
        else if (page.icon == 0) open(page.parent());
        else if (compact) {
            showingList = true;
            updatePanes();
        } else close();
    }

    View inflate(int layout) {
        View view = a.getLayoutInflater().inflate(layout, content, false);
        content.addView(view, MATCH_PARENT, MATCH_PARENT);
        return view;
    }

    void open(Page next) {
        if (next == page && next != Page.NAVIGATOR) {
            finishSearch();
            showingList = false;
            updatePanes();
            return;
        }
        if (next == Page.NAVIGATOR && Platform.isVr() && !PlatformExt.validateVariantWithNotify()) return;
        finishSearch();
        if (content.getChildAt(0) instanceof ScrollView previous)
            scrollPositions.put(page, previous.getScrollY());
        disposePage();
        content.removeAllViews();
        page = next;
        title.setText(next.label);
        showingList = false;
        updatePanes();
        switch (next) {
            case GENERAL -> {
                View general = inflate(next.layout);
                settings.bindGeneral(general);
                LinearLayout links = general.findViewById(R.id.settingsLinks);
                if ("sideload".equals(BuildConfig.FLAVOR)) {
                    TextView check = link(links, a.getString(R.string.pref_check), R.drawable.ic_st_refresh,
                            () -> {});
                    check.setOnClickListener(v -> checkForUpdates(check, general));
                    divider(links);
                }
                link(links, a.getString(R.string.pref_updates), R.drawable.ic_nexus_github, this::history);
                divider(links);
                link(links, "Toolkit", R.drawable.ic_st_download, () -> Toolkit.show(a));
                divider(links);
                link(links, "Safe Mode", R.drawable.ic_nexus_lock, () -> com.threethan.launcher.activity.SafeSpace.settings(a));
                if (!PlatformExt.censorLinking()) {
                    divider(links);
                    link(links, "Quest Game Tuner", R.drawable.ic_st_tune, QuestGameTuner::openInfoDialog);
                }
            }
            case STYLE -> settings.bindAppearance(inflate(next.layout));
            case ADVANCED -> settings.bindAdvanced(inflate(next.layout));
            case WIDGETS -> {
                widgets = new WidgetsDialog(a);
                widgets.bind(inflate(next.layout));
            }
            case BAR -> new EditTopBarDialog(a).bind(inflate(next.layout));
            case NAVIGATOR -> new AddonManagerDialog(a).bind(
                    inflate(AddonManagerDialog.determineLayoutRes(a)), () -> open(next));
            case VARIANTS -> new VariantManagerDialog(a).bind(inflate(next.layout));
            case GROUPS -> settings.showGroupSettings();
            case ICONS -> settings.showIconSettings(a);
            case LANGUAGE -> languages();
        }
        if (content.getChildAt(0) instanceof ScrollView scroll && scrollPositions.containsKey(next)) {
            int position = scrollPositions.get(next);
            scroll.post(() -> scroll.scrollTo(0, position));
        }
    }

    private void checkForUpdates(TextView check, View general) {
        check.setEnabled(false);
        check.setText(R.string.pref_checking);
        new LauncherUpdater(a).checkManually(available -> {
            if (!check.isAttachedToWindow()) return;
            check.setEnabled(true);
            check.setText(available ? R.string.pref_found : R.string.pref_current);
            general.findViewById(R.id.updateButton).setVisibility(available ? View.VISIBLE : View.GONE);
        }, () -> {
            if (!check.isAttachedToWindow()) return;
            check.setEnabled(true);
            check.setText(R.string.pref_retry);
        });
    }

    private void history() {
        try {
            a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(a.getString(R.string.flipper_page_1_link)))
                    .addCategory(android.content.Intent.CATEGORY_BROWSABLE));
        } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(a, R.string.pref_no_browser, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void divider(LinearLayout links) {
        View line = new View(a);
        line.setBackgroundColor(0xff222224);
        links.addView(line, MATCH_PARENT, a.dp(1));
    }

    private TextView link(LinearLayout list, String text, int image, Runnable click) {
        TextView view = row(text, image, click);
        view.setMinHeight(a.dp(58));
        view.setBackgroundResource(R.drawable.st_row_bg);
        view.setCompoundDrawablesRelative(icon(image, -1), null, icon(R.drawable.ic_st_chevron, -1), null);
        list.addView(view);
        return view;
    }

    private String nativeName(String tag) {
        Locale locale = Locale.forLanguageTag(tag);
        String name = locale.getDisplayLanguage(locale);
        return name.substring(0, 1).toUpperCase(locale) + name.substring(1);
    }

    private void languages() {
        ScrollView scroll = new ScrollView(a);
        scroll.setPadding(a.dp(22), 0, a.dp(22), a.dp(20));
        content.addView(scroll);
        LinearLayout list = column();
        list.setBackgroundResource(R.drawable.st_card);
        list.setClipToOutline(true);
        scroll.addView(list);
        String selected = a.getSharedPreferences("interface", Context.MODE_PRIVATE).getString("language", "");
        language(list, "", a.getString(R.string.pref_system), selected);
        for (String tag : Settings.LANGUAGE_TAGS) language(list, tag, nativeName(tag), selected);
    }

    private void language(LinearLayout list, String tag, String name, String selected) {
        TextView item = row(name, 0, () -> {
            if (!tag.equals(selected)) {
                close();
                a.changeLanguage(tag);
            }
        });
        item.setBackgroundResource(R.drawable.st_row_bg);
        if (tag.equals(selected)) {
            item.setSelected(true);
            item.setCompoundDrawablesRelative(null, null, icon(R.drawable.ic_st_check, -1), null);
            item.setTypeface(null, Typeface.BOLD);
        }
        list.addView(item);
        if (tag.equals(selected) && !tag.isEmpty()) {
            list.post(() -> ((ScrollView) list.getParent()).scrollTo(0, item.getTop() - a.dp(48)));
        }
    }
}
