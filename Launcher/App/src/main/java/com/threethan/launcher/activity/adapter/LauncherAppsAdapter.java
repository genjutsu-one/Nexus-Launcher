package com.threethan.launcher.activity.adapter;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.MotionEvent;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.BaseInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.threethan.launcher.BuildConfig;
import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.dialog.AppDetailsDialog;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launcher.activity.support.AppListCache;
import com.threethan.launcher.activity.support.SettingsManager;
import com.threethan.launcher.activity.support.SortHandler;
import com.threethan.launcher.activity.view.FocusDirectionAwareContainer;
import com.threethan.launcher.activity.view.LauncherAppImageView;
import com.threethan.launcher.activity.view.LauncherAppListContainer;
import com.threethan.launcher.activity.view.widget.LauncherWidgetView;
import com.threethan.launcher.activity.view.widget.WidgetGapView;
import com.threethan.launcher.activity.view.widget.WidgetSlotView;
import com.threethan.launcher.activity.view.widget.WidgetViewFactory;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.data.WidgetConfig;
import com.threethan.launcher.helper.WidgetStore;
import com.threethan.launcher.helper.AppBackgroundHelper;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launcher.helper.PlaytimeHelper;
import com.threethan.launchercore.util.App;
import com.threethan.launchercore.adapter.AppsAdapter;
import com.threethan.launchercore.metadata.IconLoader;
import com.threethan.launchercore.lib.StringLib;
import com.threethan.launchercore.util.Platform;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 *     The adapter for the main app grid.
 * <p>
 *     Only app views matching the current search term or group filter will be shown.
 *     When a view is requested for an app, it gets cached, and will be reused if displayed again.
 *     This massively speeds up group-switching and makes search possible without immense lag.
 * <p>
 *     This class also handles clicking and long clicking apps, including the app settings dialog.
 *     It also handles displaying/updating the views of an app (hover interactions, background website)
 */
public class LauncherAppsAdapter extends AppsAdapter<LauncherAppsAdapter.AppViewHolderExt> {
    private LauncherActivity launcherActivity;
    private List<ApplicationInfo> fullSortedAppList = Collections.emptyList();
    protected ApplicationInfo topSearchResult = null;
    private LauncherAppListContainer container;
    private SortHandler.SortMode sortMode = null;
    private Runnable onListReadyEveryTime;
    private Runnable onListReadyOneShot;
    private Set<ApplicationInfo> completeAppSet;
    private final static Set<View> imageViews = Collections.newSetFromMap(new WeakHashMap<>());
    public void setImageViewBackgrounds(Supplier<Drawable> backgroundSupplier) {
        for (View iv : imageViews) {
            iv.setBackground(backgroundSupplier.get());
        }
    }

    // Widgets sit in the grid as items of their own, in front of the apps.
    // A widget is taller than a row, so the cells below it are held by invisible "gap" items,
    // which lets the apps flow around the widget instead of leaving a hole.
    /** Package name prefix of the placeholder entries that stand for widgets */
    private static final String WIDGET_PREFIX = "nexus.widget:";
    /** Package name prefix of the placeholder entries that stand for empty cells */
    private static final String GAP_PREFIX = "nexus.widget.gap:";
    /** View type of widget items. 1 and 2 are the square and banner apps. */
    public static final int VIEW_TYPE_WIDGET = 3;
    public static final int VIEW_TYPE_GAP = 4;
    private final Map<String, WidgetConfig> widgetsByKey = new HashMap<>();
    private final Map<String, Gap> gapsByKey = new HashMap<>();
    private final Map<String, LauncherWidgetView> activeWidgets = new HashMap<>();
    /** Columns of the vertical grid, which the widgets are arranged for. 0 until known. */
    private int gridSpanCount = 0;

    private static class Gap {
        final int span;
        @Nullable final String ownerId;
        Gap(int span, @Nullable String ownerId) {
            this.span = span;
            this.ownerId = ownerId;
        }
    }

    public static boolean isWidgetKey(@Nullable String packageName) {
        return packageName != null && packageName.startsWith(WIDGET_PREFIX);
    }
    /** Widgets and the gaps around them, which are not apps */
    public static boolean isInjectedKey(@Nullable String packageName) {
        return packageName != null && (packageName.startsWith(WIDGET_PREFIX)
                || packageName.startsWith(GAP_PREFIX));
    }

    /** Tells the adapter how many columns the grid has, which decides how widgets are arranged */
    public void setGridSpanCount(int spanCount) {
        if (spanCount == gridSpanCount) return;
        gridSpanCount = spanCount;
        refresh();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        recyclerView.setOnDragListener((v, event) -> handleWidgetDrag(recyclerView, event));
        recyclerView.post(() -> {
            if (recyclerView.getLayoutManager() instanceof GenericGridLayoutManager manager
                    && !LauncherActivity.layoutHorizontal) setGridSpanCount(manager.getSpanCount());
        });
    }

    // Moving a widget: hold it, and drop it between the apps
    private static final Object WIDGET_DRAG = new Object();
    private static final int DRAG_SCROLL_EDGE_DP = 90;
    private static final int DRAG_SCROLL_STEP_DP = 14;
    @Nullable private String draggingWidgetId = null;
    /** Where the dragged widget would land right now, so the apps can already make room for it */
    @Nullable private Integer previewAnchor = null;
    /** The list entry of the dragged widget stays the same, so its view isn't rebuilt while moving */
    private final Map<String, ApplicationInfo> dragEntries = new HashMap<>();

    private boolean startWidgetDrag(@NonNull View view, @NonNull String widgetId) {
        draggingWidgetId = widgetId;
        previewAnchor = null;
        final ClipData data = ClipData.newPlainText("widget", widgetId);
        final boolean started = view.startDragAndDrop(data, new View.DragShadowBuilder(view), WIDGET_DRAG, 0);
        if (started) view.setAlpha(0.35f);
        else draggingWidgetId = null;
        return started;
    }

    private boolean handleWidgetDrag(@NonNull RecyclerView recycler, @NonNull DragEvent event) {
        if (event.getLocalState() == this) return handleFolderMove(recycler, event);
        if (event.getLocalState() != WIDGET_DRAG) return false;
        final float density = recycler.getResources().getDisplayMetrics().density;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_LOCATION: {
                // Scroll when the widget is held near the top or bottom edge
                final float edge = DRAG_SCROLL_EDGE_DP * density;
                final int step = Math.round(DRAG_SCROLL_STEP_DP * density);
                if (event.getY() < edge) recycler.scrollBy(0, -step);
                else if (event.getY() > recycler.getHeight() - edge) recycler.scrollBy(0, step);

                // The apps move aside right away, to show where the widget will land
                final int anchor = anchorAt(recycler, event.getX(), event.getY());
                if (anchor >= 0 && draggingWidgetId != null
                        && (previewAnchor == null || previewAnchor != anchor)) {
                    previewAnchor = anchor;
                    refresh();
                }
                return true;
            }
            case DragEvent.ACTION_DROP: {
                if (draggingWidgetId != null && previewAnchor != null)
                    moveWidget(draggingWidgetId, previewAnchor);
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED: {
                final LauncherWidgetView widget = draggingWidgetId == null
                        ? null : activeWidgets.get(draggingWidgetId);
                if (widget != null) widget.setAlpha(1f);
                final boolean wasPreviewing = previewAnchor != null;
                draggingWidgetId = null;
                previewAnchor = null;
                dragEntries.clear();
                if (wasPreviewing) refresh(); // Puts everything back if nothing was dropped
                return true;
            }
            default:
                return true;
        }
    }

    /**
     * How many apps lie before the app under the point, which is where a dropped widget is put.
     * -1 if the point isn't over an app (over the widget itself it just stays where it is).
     */
    private int anchorAt(@NonNull RecyclerView recycler, float x, float y) {
        final View child = recycler.findChildViewUnder(x, y);
        if (child == null) {
            // Below the last item: put it at the end
            final View last = recycler.getChildCount() > 0
                    ? recycler.getChildAt(recycler.getChildCount() - 1) : null;
            if (last == null || y < last.getBottom()) return -1;
            if (recycler.getChildAdapterPosition(last) != getItemCount() - 1) return -1;
            return countApps(getItemCount());
        }
        final int position = recycler.getChildAdapterPosition(child);
        if (position == RecyclerView.NO_POSITION) return -1;
        final ApplicationInfo item = getItem(position);
        if (item == null || isInjectedKey(item.packageName)) return -1;
        return countApps(position);
    }

    private String movingFolder;
    private View folderTarget;

    private void restoreFolderPositions(List<ApplicationInfo> list) {
        Map<String, Integer> positions = new HashMap<>();
        List<ApplicationInfo> moved = new ArrayList<>();
        for (ApplicationInfo item : list) {
            if (!FolderManager.isFolder(item.packageName)) continue;
            int pos = launcherActivity.getDataStoreEditor().getInt("folderPosition." + item.packageName, -1);
            if (pos >= 0) {
                positions.put(item.packageName, pos);
                moved.add(item);
            }
        }
        if (moved.isEmpty()) return;
        list.removeAll(moved);
        moved.sort(java.util.Comparator.comparingInt(item -> positions.get(item.packageName)));
        for (ApplicationInfo item : moved)
            list.add(Math.min(list.size(), positions.get(item.packageName)), item);
    }

    private boolean handleFolderMove(RecyclerView grid, DragEvent event) {
        int action = event.getAction();
        if (action == DragEvent.ACTION_DRAG_STARTED) return movingFolder != null;
        if (folderTarget != null) {
            folderTarget.setAlpha(1f);
            folderTarget = null;
        }
        if (action == DragEvent.ACTION_DRAG_ENDED) movingFolder = null;
        if (movingFolder == null || (action != DragEvent.ACTION_DRAG_LOCATION
                && action != DragEvent.ACTION_DROP)) return true;
        float x = event.getX(), y = event.getY();
        if (action == DragEvent.ACTION_DRAG_LOCATION) {
            boolean horizontal = LauncherActivity.layoutHorizontal;
            float offset = horizontal ? x : y;
            int extent = horizontal ? grid.getWidth() : grid.getHeight();
            int delta = offset < launcherActivity.dp(56) ? -12 :
                    offset > extent - launcherActivity.dp(56) ? 12 : 0;
            grid.scrollBy(horizontal ? delta : 0, horizontal ? 0 : delta);
        }
        int index = anchorAt(grid, x, y);
        if (index < 0) return false;
        if (action == DragEvent.ACTION_DRAG_LOCATION) {
            folderTarget = grid.findChildViewUnder(x, y);
            if (folderTarget != null) folderTarget.setAlpha(0.55f);
            return true;
        }
        List<String> order = new ArrayList<>();
        for (ApplicationInfo item : getCurrentList())
            if (!isInjectedKey(item.packageName)) order.add(item.packageName);
        if (!order.remove(movingFolder)) return false;
        order.add(Math.min(index, order.size()), movingFolder);
        for (int i = 0; i < order.size(); i++)
            if (FolderManager.isFolder(order.get(i)))
                launcherActivity.getDataStoreEditor().putThenRefresh("folderPosition." + order.get(i), i, this::refresh);
        return true;
    }

    private int countApps(int before) {
        int apps = 0;
        for (int i = 0; i < Math.min(before, getItemCount()); i++) {
            final ApplicationInfo item = getItem(i);
            if (item != null && !isInjectedKey(item.packageName)) apps++;
        }
        return apps;
    }

    private void moveWidget(@NonNull String widgetId, int anchor) {
        final List<WidgetConfig> widgets = new ArrayList<>(
                WidgetStore.load(launcherActivity.getDataStoreEditor()));
        boolean changed = false;
        for (WidgetConfig widget : widgets) {
            if (widget.id.equals(widgetId) && widget.anchor != anchor) {
                widget.anchor = anchor;
                changed = true;
            }
        }
        previewAnchor = null;
        if (!changed) {
            refresh();
            return;
        }
        WidgetStore.save(launcherActivity.getDataStoreEditor(), widgets, this::refresh);
    }

    /** Widgets are only shown on the plain app list of the vertical layout */
    private boolean shouldShowWidgets() {
        return launcherActivity != null && !launcherActivity.isPrivateSpace() && !LauncherActivity.layoutHorizontal && gridSpanCount >= 2
                && prevFilterText.isEmpty() && !launcherActivity.isEditing()
                && isAppsTabOnly()
                && WidgetStore.isEnabled(launcherActivity.getDataStoreEditor());
    }

    /** Widgets belong to the "Apps" tab only, not to games or media */
    private boolean isAppsTabOnly() {
        if (!Boolean.TRUE.equals(LauncherActivity.groupsEnabled)) return true;
        final java.util.Set<String> selected = launcherActivity.settingsManager.getSelectedGroups();
        final String apps = SettingsManager.getDefaultGroupFor(App.Type.PHONE);
        return selected.size() == 1 && selected.contains(apps);
    }

    private static ApplicationInfo placeholder(String key) {
        final ApplicationInfo entry = new ApplicationInfo();
        entry.packageName = key;
        return entry;
    }

    private ApplicationInfo widgetEntry(WidgetConfig widget) {
        ApplicationInfo entry = widget.id.equals(draggingWidgetId) ? dragEntries.get(widget.id) : null;
        if (entry == null) {
            entry = placeholder(WIDGET_PREFIX + widget.id);
            if (widget.id.equals(draggingWidgetId)) dragEntries.put(widget.id, entry);
        }
        widgetsByKey.put(entry.packageName, widget);
        return entry;
    }

    private ApplicationInfo newGap(int span, @Nullable String ownerId, int index) {
        final ApplicationInfo entry = placeholder(GAP_PREFIX + index);
        gapsByKey.put(entry.packageName, new Gap(span, ownerId));
        return entry;
    }

    private int widthOf(ApplicationInfo item, int spanCount) {
        final WidgetConfig widget = widgetsByKey.get(item.packageName);
        if (widget != null) return Math.min(widget.cols, spanCount);
        return Math.min(App.isBanner(item) ? 2 : 1, spanCount);
    }

    private static boolean hasReserved(List<String[]> owners, int row, int fromCol) {
        for (int r = row; r < owners.size(); r++) {
            final String[] own = owners.get(r);
            for (int c = r == row ? fromCol : 0; c < own.length; c++) if (own[c] != null) return true;
        }
        return false;
    }

    /**
     * Puts the widgets in front of the apps, and fills in the gaps. The result is in the order in
     * which the grid lays out its items, row by row. The apps move up beside the widgets.
     */
    private List<ApplicationInfo> packWidgets(List<ApplicationInfo> apps) {
        final int n = gridSpanCount;
        widgetsByKey.clear();
        gapsByKey.clear();

        // Widgets go in front of the app they were dropped before
        final List<WidgetConfig> widgets = new ArrayList<>(
                WidgetStore.load(launcherActivity.getDataStoreEditor()));
        if (draggingWidgetId != null && previewAnchor != null)
            for (WidgetConfig widget : widgets)
                if (widget.id.equals(draggingWidgetId)) widget.anchor = previewAnchor;
        widgets.sort((a, b) -> Integer.compare(a.anchor, b.anchor)); // Stable, keeps the saved order
        final Deque<ApplicationInfo> queue = new ArrayDeque<>();
        int nextWidget = 0;
        int appIndex = 0;
        for (ApplicationInfo ai : apps) {
            if (isInjectedKey(ai.packageName)) continue;
            while (nextWidget < widgets.size() && widgets.get(nextWidget).anchor <= appIndex)
                queue.add(widgetEntry(widgets.get(nextWidget++)));
            queue.add(ai);
            appIndex++;
        }
        while (nextWidget < widgets.size()) queue.add(widgetEntry(widgets.get(nextWidget++)));

        final List<ApplicationInfo> out = new ArrayList<>(apps.size() + 16);
        final List<String[]> owners = new ArrayList<>(); // Which widget holds each cell below it
        int gaps = 0;
        int row = 0;
        while (true) {
            while (owners.size() <= row) owners.add(new String[n]);
            final String[] own = owners.get(row);
            int col = 0;
            while (col < n) {
                if (own[col] != null) {
                    // Cells which the widget above reaches into
                    int run = 1;
                    while (col + run < n && own[col].equals(own[col + run])) run++;
                    out.add(newGap(run, own[col], gaps++));
                    col += run;
                    continue;
                }
                int free = 0;
                while (col + free < n && own[col + free] == null) free++;

                final ApplicationInfo next = queue.peek();
                if (next == null) {
                    if (!hasReserved(owners, row, col)) return out;
                    out.add(newGap(free, null, gaps++));
                    col += free;
                } else if (widthOf(next, n) <= free) {
                    queue.poll();
                    out.add(next);
                    final int width = widthOf(next, n);
                    final WidgetConfig widget = widgetsByKey.get(next.packageName);
                    if (widget != null) {
                        for (int r = 1; r < widget.rows; r++) {
                            while (owners.size() <= row + r) owners.add(new String[n]);
                            for (int c = col; c < col + width; c++) owners.get(row + r)[c] = widget.id;
                        }
                    }
                    col += width;
                } else {
                    // Doesn't fit here: leave the rest of the cells before it empty
                    out.add(newGap(free, null, gaps++));
                    col += free;
                }
            }
            row++;
            if (queue.isEmpty() && !hasReserved(owners, row, 0)) return out;
        }
    }

    /** Number of grid spans an item takes up, given the current span count */
    public int getSpanSize(int position, int spanCount) {
        final ApplicationInfo item = getItem(position);
        if (item != null && isInjectedKey(item.packageName)) {
            final WidgetConfig widget = widgetsByKey.get(item.packageName);
            if (widget != null) return Math.max(1, Math.min(spanCount, widget.cols));
            final Gap gap = gapsByKey.get(item.packageName);
            return gap == null ? 1 : Math.max(1, Math.min(spanCount, gap.span));
        }
        return getItemViewType(position);
    }

    /** Rebuilds the widgets in the list after they were added, removed or changed */
    public void refreshWidgets() {
        refresh();
    }

    /** Reloads the data shown by the widgets that are on screen */
    public void refreshWidgetData(@Nullable ViewGroup recycler) {
        if (recycler == null) return;
        for (int i = 0; i < recycler.getChildCount(); i++) {
            if (recycler.getChildAt(i) instanceof ViewGroup group && group.getChildCount() > 0
                    && group.getChildAt(0) instanceof LauncherWidgetView widget)
                widget.refreshData();
        }
    }

    @Override
    public int getItemViewType(int position) {
        final ApplicationInfo item = getItem(position);
        if (item != null && isWidgetKey(item.packageName)) return VIEW_TYPE_WIDGET;
        if (item != null && isInjectedKey(item.packageName)) return VIEW_TYPE_GAP;
        return super.getItemViewType(position);
    }

    @NonNull
    @Override
    public AppViewHolderExt onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType != VIEW_TYPE_WIDGET && viewType != VIEW_TYPE_GAP)
            return super.onCreateViewHolder(parent, viewType);

        final FrameLayout cell = viewType == VIEW_TYPE_WIDGET
                ? new WidgetSlotView(parent.getContext()) : new WidgetGapView(parent.getContext());
        final AppViewHolderExt holder = new AppViewHolderExt(cell);
        holder.container = cell;
        holder.createdType = viewType;
        holder.view = cell;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull AppViewHolderExt holder, int position) {
        final ApplicationInfo app = getItem(position);
        if (!isInjectedKey(app.packageName)) {
            super.onBindViewHolder(holder, position);
            return;
        }
        holder.app = app;
        if (holder.itemView instanceof WidgetSlotView slot) {
            final WidgetConfig config = widgetsByKey.get(app.packageName);
            if (config == null) return;
            final LauncherWidgetView widget = WidgetViewFactory.create(slot.getContext(), config);
            slot.bind(widget);
            widget.setOnLongClickListener(v -> startWidgetDrag(v, config.id));
            if (config.id.equals(draggingWidgetId)) widget.setAlpha(0.35f);
            activeWidgets.put(config.id, widget);
        } else if (holder.itemView instanceof WidgetGapView gap) {
            final Gap info = gapsByKey.get(app.packageName);
            if (info == null) return;
            final String ownerId = info.ownerId;
            gap.setup(info.span, ownerId == null ? null : () -> activeWidgets.get(ownerId));
        }
    }

    private int privateRevision;

    @Override
    public synchronized void submitList(@Nullable List<ApplicationInfo> list) {
        int revision = ++privateRevision;
        if (list != null && launcherActivity != null) {
            if (!prevFilterText.isEmpty() && launcherActivity.isSearching()) return;
            // Keep the full sorted list intact for search and for returning apps from the dock.
            if (launcherActivity.isPrivateSpace()) {
                list = privateApps();
                list.removeIf(app -> launcherActivity.isOnDock(app.packageName));
                SortHandler.sortPrivate(list,sortMode == null ? SortHandler.SortMode.STANDARD : sortMode, sorted -> {
                    if (revision == privateRevision && launcherActivity.isPrivateSpace()
                            && prevFilterText.isEmpty()) submitListInternal(sorted);
                });
                return;
            }
            list = new ArrayList<>(list);
            list.removeIf(app -> com.threethan.launcher.activity.SafeSpace.hidden(app.packageName) || launcherActivity.isOnDock(app.packageName));
            restoreFolderPositions(list);
            if (shouldShowWidgets()) {
                list = packWidgets(list);
            } else {
                final List<ApplicationInfo> apps = new ArrayList<>(list.size());
                for (ApplicationInfo ai : list) if (!isInjectedKey(ai.packageName)) apps.add(ai);
                list = apps;
            }
        }
        submitListInternal(list);
    }

    private boolean getEditMode() {
        return launcherActivity.isEditing();
    }
    public LauncherAppsAdapter(LauncherActivity activity) {
        super(LauncherActivity.layoutHorizontal ? R.layout.item_app_horiz : R.layout.item_app);
        launcherActivity = activity;
    }

    public synchronized void setSortModeForced(SortHandler.SortMode mode) {
        sortMode = mode;
        updateSortAndGroupsInternal();
    }

    public synchronized void setSortMode(SortHandler.SortMode mode) {
        if (mode == sortMode) return;
        setSortModeForced(mode);
    }
    protected void updateSortAndGroupsInternal() {
        if (sortMode == null || completeAppSet == null) return;
        if (launcherActivity.isPrivateSpace()) refresh();
        final SettingsManager sm = SettingsManager.getInstance(launcherActivity);
        final SortHandler.SortMode mode = sortMode;
        final Set<ApplicationInfo> appSet = completeAppSet;

        
        final boolean cacheable = mode == SortHandler.SortMode.STANDARD;
        final String key = cacheable ? AppListCache.key(mode, sm.getAppGroupsSorted(true), appSet) : null;
        final int version = AppListCache.version();

        
        if (cacheable && !launcherActivity.isEditing()) {
            final List<ApplicationInfo> cached = AppListCache.get(key);
            if (cached != null) {
                fullSortedAppList = cached;
                setAppList(cached);
            }
        }

        
        SortHandler.getVisibleAppsSorted(
                sm,
                true,
                appSet,
                mode,
                newItems -> {
                    if (cacheable) AppListCache.put(key, newItems, version);
                    
                    if (cacheable && !key.equals(AppListCache.key(
                            sortMode, sm.getAppGroupsSorted(true), completeAppSet))) return;
                    fullSortedAppList = newItems;
                    setAppList(newItems);
                    if (cacheable) schedulePrewarm(sm, mode, appSet, version);
                }
        );
    }

    
    private void schedulePrewarm(SettingsManager sm, SortHandler.SortMode mode,
                                 Set<ApplicationInfo> appSet, int version) {
        final String token = mode.name() + '|' + System.identityHashCode(appSet) + '|' + version;
        if (!AppListCache.claimPrewarm(token)) return;
        launcherActivity.postDelayed(() -> {
            if (version != AppListCache.version()) return;
            for (String group : sm.getAppGroupsSorted(false)) {
                if (Settings.HIDDEN_GROUP.equals(group)) continue;
                final List<String> single = Collections.singletonList(group);
                final String groupKey = AppListCache.key(mode, single, appSet);
                if (AppListCache.get(groupKey) != null) continue;
                SortHandler.getVisibleAppsSortedForGroups(sm, single, appSet, mode,
                        list -> AppListCache.put(groupKey, list, version));
            }
            IconLoader.prewarmLocal(appSet);
        }, 800);
    }

    public synchronized void setOnListReadyOneShot(Runnable onListReadyOneShot) {
        this.onListReadyOneShot = onListReadyOneShot;
    }
    public synchronized void setOnListReadyEveryTime(Runnable onListReadyEveryTime) {
        this.onListReadyEveryTime = onListReadyEveryTime;
    }
    public synchronized void setActivity(LauncherActivity activity) {
        launcherActivity = activity;

        topSearchResult = null;
        prevFilterText = "";

        setAppList(fullSortedAppList);

        layoutInflater = activity.getLayoutInflater();
    }

    private List<ApplicationInfo> privateApps() {
        List<ApplicationInfo> apps = new ArrayList<>();
        if (completeAppSet == null) return apps;
        var selected = launcherActivity.settingsManager.getSelectedGroups();
        for (ApplicationInfo app : completeAppSet) {
            if (!com.threethan.launcher.activity.SafeSpace.hidden(app.packageName)) continue;
            String group = SettingsManager.getDefaultGroupFor(App.getType(app));
            if (!Boolean.TRUE.equals(LauncherActivity.groupsEnabled) || selected.isEmpty() || selected.contains(group))
                apps.add(app);
        }

        return apps;
    }

    public void refreshPrivateApps() {
        ++searchRevision;
        topSearchResult = null;
        if (launcherActivity.isSearching() && !prevFilterText.isEmpty()) filterBy(prevFilterText);
        else refresh();
        notifyAllChanged();
    }

    private String prevFilterText = "";
    private int searchRevision;

    public synchronized void filterBy(String text) {
        final int revision = ++searchRevision;
        boolean hadQuery = !prevFilterText.isEmpty();
        prevFilterText = text;
        topSearchResult = null;
        if (text.isEmpty()) {
            if (hadQuery) {
                updateAppFocus(null, true, FocusSource.SEARCH);
                refresh();
            }
            return;
        }

        SettingsManager settingsManager = SettingsManager.getInstance(launcherActivity);
        boolean showHidden = launcherActivity.getDataStoreEditor().getBoolean(
                Settings.KEY_SEARCH_HIDDEN, Settings.DEFAULT_SEARCH_HIDDEN);

        Consumer<List<ApplicationInfo>> onSearchableListReady = results -> {
            if (revision != searchRevision || !launcherActivity.isSearching()) return;
            List<ApplicationInfo> newItems = new ArrayList<>(results);
            newItems.removeIf(ai -> com.threethan.launcher.activity.SafeSpace.hidden(ai.packageName) || isInjectedKey(ai.packageName));
            newItems.removeIf(new SortableFilterPredicate(text).negate());


            if (!showHidden) {
                Set<String> hg = SettingsManager.getGroupAppsMap().get(Settings.HIDDEN_GROUP);
                if (hg != null) newItems.removeIf(ai -> hg.contains(ai.packageName));
            }

            if (launcherActivity.isPrivateSpace()) {
                newItems = privateApps();
                newItems.removeIf(new SortableFilterPredicate(text).negate());
            }
            boolean showWeb = !launcherActivity.isPrivateSpace() && !text.isEmpty() && launcherActivity.getDataStoreEditor()
                    .getBoolean(Settings.KEY_SEARCH_WEB, Settings.DEFAULT_SEARCH_WEB);

            // Add search queries
            if (showWeb && !launcherActivity.isEditing()) {
                // Remove existing search entries
                newItems.removeIf(app
                        -> app.packageName != null && StringLib.isSearchUrl(app.packageName));

                final ApplicationInfo googleProxy = new ApplicationInfo();
                googleProxy.packageName = StringLib.googleSearchForUrl(text);
                newItems.add(googleProxy);

                final ApplicationInfo youTubeProxy = new ApplicationInfo();
                youTubeProxy.packageName = StringLib.youTubeSearchForUrl(text);
                newItems.add(youTubeProxy);

                //noinspection ConstantValue
                if (BuildConfig.FLAVOR.equals("playstore")) {
                    final ApplicationInfo playStoreProxy = new ApplicationInfo();
                    playStoreProxy.packageName = StringLib.playStoreSearchForUrl(text);
                    newItems.add(playStoreProxy);
                }
            }

            topSearchResult = newItems.isEmpty() ? null : newItems.get(0);
            submitListInternal(newItems);
        };

        // Search all installed apps without changing the saved selection or grid sort order.
        if (completeAppSet != null) SortHandler.getVisibleAppsSorted(
                settingsManager, false, completeAppSet, SortHandler.SortMode.SEARCH, onSearchableListReady);
    }

    public void setLauncherActivity(LauncherActivity val) {
        launcherActivity = val;
    }

    private void submitListInternal(@Nullable List<ApplicationInfo> list) {
        if (container != null) {
            container.setAllowLayout(false);
        }
        super.submitList(list, () -> {
            if (container != null) {
                container.setAllowLayout(true);
            }
            if (onListReadyEveryTime != null) onListReadyEveryTime.run();
            if (onListReadyOneShot != null) {
                onListReadyOneShot.run();
                onListReadyOneShot = null;
            }
        });
    }


    public ApplicationInfo getTopSearchResult() {
        return topSearchResult;
    }

    public void setContainer(LauncherAppListContainer container) {
        this.container = container;
    }

    public void clearAppFocus() {
        updateAppFocus(null, true, FocusSource.CURSOR);
        updateAppFocus(null, true, FocusSource.SEARCH);
    }

    public void updateSelectedGroups() {
        if (launcherActivity.isPrivateSpace()) refresh();
        updateSortAndGroupsInternal();
    }

    public void setCompleteAppSet(Set<ApplicationInfo> items) {
        if (items.equals(completeAppSet)) return;
        completeAppSet = Collections.unmodifiableSet(items);
        updateSortAndGroupsInternal();
    }
    protected static class AppViewHolderExt extends AppsAdapter.AppViewHolder {
        Button moreButton;
        Button playtimeButton;
        boolean hovered = false;
        public AppViewHolderExt(@NonNull View itemView) {
            super(itemView);
        }
    }

    @Override
    protected AppViewHolderExt newViewHolder(View itemView) {
        return new AppViewHolderExt(itemView);
    }

    protected void setupViewHolder(AppViewHolderExt holder) {
        holder.moreButton = holder.view.findViewById(R.id.moreButton);
        holder.playtimeButton = holder.view.findViewById(R.id.playtimeButton);
        holder.imageView.setClipToOutline(true);

        imageViews.add(holder.imageView);

        // Launch app on click
        holder.view.setOnClickListener(view -> {
            if (holder.app != null && holder.app.packageName != null) {
                if (FolderManager.isFolder(holder.app.packageName)) {
                    
                    if (getEditMode() && launcherActivity.hasSelectedApps())
                        launcherActivity.addSelectedAppsToFolder(holder.app.packageName);
                    else launcherActivity.openFolder(holder.app.packageName);
                } else if (getEditMode()) {
                    launcherActivity.selectApp(holder.app.packageName);
                    updateSelected(holder);
                } else {
                    boolean fullAnimation = LaunchExt.launchApp(launcherActivity, holder.app);
                    animateOpen(holder, fullAnimation);
                }
            }
        });
        holder.view.setOnLongClickListener(view -> {
            if (holder.app == null || holder.app.packageName == null) return false;
            if (FolderManager.isFolder(holder.app.packageName)) {
                movingFolder = holder.app.packageName;
                boolean started = view.startDragAndDrop(ClipData.newPlainText("folder", movingFolder),
                        new View.DragShadowBuilder(view), this, 0);
                if (!started) movingFolder = null;
                return started;
            }
            // Edit mode: a long press opens the details editor directly
            if (getEditMode()) {
                new AppDetailsDialog(launcherActivity, holder.app).show();
                return true;
            }
            // Otherwise a long press only starts dragging the app to the dock.
            // The actions live in the menu behind the "more" (three dots) button.
            if (!Platform.isTv())
                launcherActivity.startDockDrag(view, holder.app.packageName, null);
            return true;
        });

        // Hover
        View.OnHoverListener hoverListener = (view, event) -> {
            boolean hovered;
            if (event.getAction() == MotionEvent.ACTION_HOVER_ENTER) hovered = true;
            else if (event.getAction() == MotionEvent.ACTION_HOVER_EXIT) {
                for (View subView : new View[] {holder.playtimeButton, holder.moreButton})
                    if (view != subView && subView != null && subView.isHovered()) return false;
                hovered = false;
            } else {
                if (event.getAction() == MotionEvent.ACTION_HOVER_MOVE
                        && !LauncherActivity.shouldReduceMotion()) {
                    // Depth effect on hover
                    float oy = view == holder.view ? 0f : view.getY();
                    float ox = view == holder.view ? 0f : view.getX();
                    float y = (event.getY() + oy - holder.view.getHeight() / 2f);
                    float x = (event.getX() + ox - holder.view.getWidth() / 2f);
                    holder.view.setRotationY(-x / holder.view.getHeight() * -5);
                    holder.view.setRotationX(y / holder.view.getHeight() * -5);
                    holder.imageView.invalidate(); // redraw parallax
                }
                return false;
            }
            if (view == holder.view || event.getAction() == MotionEvent.ACTION_HOVER_ENTER)
                updateAppFocus(holder, hovered, FocusSource.CURSOR);
            return false;
        };

        holder.view.setOnHoverListener(hoverListener);
        holder.moreButton.setOnHoverListener(hoverListener);
        holder.playtimeButton.setOnHoverListener(hoverListener);
        holder.view.setOnFocusChangeListener((view, hasFocus) -> {
            updateAppFocus(holder, hasFocus, FocusSource.CURSOR);
            if (LauncherActivity.shouldReduceMotion()) return;
            if (view instanceof FocusDirectionAwareContainer fView) {
                Consumer<Integer> animate = (fDir) -> {
                    final float intensity = 6f;
                    int xSign = 0;
                    int ySign = 0;
                    switch (fDir) {
                        case View.FOCUS_UP -> ySign = -1;
                        case View.FOCUS_DOWN -> ySign = 1;
                        case View.FOCUS_LEFT -> xSign = -1;
                        case View.FOCUS_RIGHT -> xSign = 1;
                    }
                    float tension = hasFocus ? 1f : -3f;
                    if (hasFocus) {
                        xSign *= -1;
                        ySign *= -1;
                    }
                    view.animate().rotationX(ySign * intensity).rotationY(-xSign * intensity)
                            .setDuration(50).setInterpolator(new OvershootInterpolator(tension))
                            .withEndAction(() -> view.animate().rotationX(0).rotationY(0)
                                    .setDuration(hasFocus ? 60 : 120).setInterpolator(new OvershootInterpolator(tension))
                                    .start())
                            .start();
                    ValueAnimator va = ValueAnimator.ofFloat(0, 1);
                    va.setInterpolator(new OvershootInterpolator());
                    va.addUpdateListener(anim -> holder.imageView.invalidate());
                    va.setDuration(300);
                    va.start();
                };
                view.post(() -> {
                    int fDir = fView.getFocusDirection();
                    if (fDir != 0) {
                        lastKnownFocusDirection = fDir;
                        animate.accept(fView.getFocusDirection());
                    } else {
                        fView.post(() -> animate.accept(lastKnownFocusDirection));
                    }
                });
            }
        });


        holder.view.findViewById(R.id.moreButton).setOnClickListener(
                view -> {
                    if (FolderManager.isFolder(holder.app.packageName))
                        launcherActivity.openFolder(holder.app.packageName);
                    else new AppDetailsDialog(launcherActivity, holder.app).show();
                });

        holder.view.findViewById(R.id.playtimeButton).setOnClickListener(v
                -> PlaytimeHelper.openFor(holder.app.packageName));
    }
    private static int lastKnownFocusDirection = 0;

    @Override
    protected void onViewHolderReady(AppViewHolderExt holder) {
        super.onViewHolderReady(holder);
        if (!Platform.isTv())
            holder.playtimeButton.post(() -> holder.playtimeButton.setText("--:--"));
        holder.view.post(() -> updateSelected(holder));
    }

    public void notifySelectionChange(String packageName) {
        for (int i=0; i<getItemCount(); i++)
            if (Objects.equals(getItem(i).packageName, packageName))
                notifyItemChanged(i, getItem(i));
    }

    private void updateSelected(AppViewHolderExt holder) {
        if (holder.app == null || holder.app.packageName == null) return;
        boolean selected = launcherActivity.isSelected(holder.app.packageName);
        holder.view.setAlpha(1f);
        holder.imageView.setForeground(selected ? holder.view.getContext().getDrawable(
                R.drawable.edit_selected_icon) : null);

        // Top search result
        if (topSearchResult != null && holder.app != null
                && Objects.equals(topSearchResult.packageName, holder.app.packageName)) {
            updateAppFocus(holder, true, FocusSource.SEARCH);
        }
    }
    // Only one focused app is allowed per source at a time.
    private enum FocusSource { CURSOR, SEARCH }

    @Override
    protected ViewGroup newContainer(ViewGroup parent) {
        return new FocusDirectionAwareContainer(parent.getContext());
    }

    private final Map<FocusSource, AppViewHolderExt> focusedHolderBySource = new HashMap<>();
    /** @noinspection ClassEscapesDefinedScope*/
    public synchronized void updateAppFocus(AppViewHolderExt holder, boolean focused, FocusSource source) {
        // Handle focus sources
        if (focused) {
            AppViewHolderExt prevHolder = focusedHolderBySource.getOrDefault(source, null);
            focusedHolderBySource.put(source, holder);
            // If not focused by another source, remove prev. hover
            if (!focusedHolderBySource.containsValue(prevHolder) && prevHolder != null)
                updateAppFocus(prevHolder, false, source);
        } else if (focusedHolderBySource.containsValue(holder)) {
            focusedHolderBySource.remove(source);
            // Return early if focused by another source
            if (focusedHolderBySource.containsValue(holder)) return;
        }

        try {
            if (holder.hovered == focused) return;

            if (!Platform.isTv())
                holder.moreButton.setVisibility(focused ? View.VISIBLE : View.INVISIBLE);

            if (!Platform.isTv() && !PlatformExt.censorLinking()
                    && LauncherActivity.timesBanner) {
                if (focused) {
                    // Show and update view holder
                    holder.playtimeButton.setVisibility(holder.banner
                            && !holder.app.packageName.contains("://")
                            ? View.VISIBLE : View.INVISIBLE);
                    if (holder.banner
                            && !holder.app.packageName.contains("://")) {
                        PlaytimeHelper.getPlaytime(holder.app.packageName,
                                t -> launcherActivity.runOnUiThread(()
                                        -> holder.playtimeButton.setText(t)));
                    }
                } else holder.playtimeButton.setVisibility(View.INVISIBLE);
            }
            try {
                View view = holder.view;
                view.setZ(focused ? 10000 : 1);
                holder.hovered = focused;
            } catch (Exception e) {
                Log.w("LauncherAppsAdapter", "Failed to update z-order", e);
            }

            if (LauncherActivity.shouldReduceMotion()) {
                if (holder.app == null || launcherActivity.isSelected(holder.app.packageName)) return;
                holder.imageView.setForeground(focused ?
                        holder.view.getContext().getDrawable(R.drawable.lc_fg_focused) : null);
                return;
            }

            final boolean tv = Platform.isTv();
            final float newScaleOuter = focused ? (tv ? 1.250f : 1.085f) : 1.005f;

            final float newElevation = focused ? 20f : 3f;
            final float newZ = focused ? (Platform.isTv() ? -0.5f : (holder.banner ? 1f : 0f)) : 0f;

            final float textScale = 1 - (1 - (1 / newScaleOuter)) * 0.7f;
            final int duration = tv ? 200 : 250;
            BaseInterpolator interpolator = Platform.isTv() ?
                    new DecelerateInterpolator() : new OvershootInterpolator();

            holder.view.animate().scaleX(newScaleOuter).scaleY(newScaleOuter)
                    .setDuration(duration).setInterpolator(interpolator).start();
            if (!focused) {
                holder.view.animate().rotationX(0).rotationY(0)
                    .setDuration(duration).setInterpolator(new OvershootInterpolator(-3)).start();
            }
            if (!tv) {
            holder.moreButton.animate().alpha(focused ? 1f : 0f)
                    .setDuration(duration).setInterpolator(interpolator).start();
            }
            holder.playtimeButton.animate().alpha(focused ? 1f : 0f)
                    .setDuration(duration).setInterpolator(interpolator).start();
            holder.textView.animate().scaleX(textScale).scaleY(textScale)
                    .setDuration(duration).setInterpolator(interpolator).start();

            ObjectAnimator aE = ObjectAnimator.ofFloat(holder.imageView, "elevation",
                    newElevation);
            ObjectAnimator tz = ObjectAnimator.ofFloat(holder.imageView, "translationZ", newZ);

            aE.setInterpolator(interpolator);
            tz.setInterpolator(interpolator);

            aE.setDuration(duration).start();
            tz.setDuration(duration).start();

            boolean banner = holder.banner;
            if (banner && !LauncherActivity.namesBanner || !banner && !LauncherActivity.namesSquare)
                holder.textView.setVisibility(focused ? View.VISIBLE : View.INVISIBLE);

            if (holder.imageView instanceof LauncherAppImageView li)
                li.setTranslationParent(holder.view);

            // Force correct state, even if interrupted
            holder.view.postDelayed(() -> {
                if (Objects.equals(focusedHolderBySource.get(source), holder)) {
                    holder.view.setScaleX(newScaleOuter);
                    holder.view.setScaleY(newScaleOuter);
                    holder.imageView.setElevation(newElevation);
                    holder.imageView.setTranslationZ(newZ);
                    holder.view.setActivated(false);
                }
            }, tv ? 200 : 300);
        } catch (Exception ignored) {}
    }

    // Animation

    private void animateOpen(AppViewHolderExt holder, boolean fullAnimation) {
        // If reduced motion is enabled, use an alternate fade anim
        boolean srm = LauncherActivity.shouldReduceMotion();
        if (srm) fullAnimation = false;
        try {
            int[] l = new int[2];
            int[] lw = new int[2];
            holder.imageView.getLocationInWindow(l);
            launcherActivity.rootView.getLocationInWindow(lw);
            l[0] -= lw[0];
            l[1] -= lw[1];

            int w = holder.imageView.getWidth();
            int h = holder.imageView.getHeight();

            View openAnim = launcherActivity.rootView.findViewById(R.id.openAnim);
            if (Platform.isPhone()) openAnim.setBackground(null); // Allow for icon masks
            else openAnim.setBackground(AppBackgroundHelper.getAppBackgroundDrawable(launcherActivity));

            ImageView openIcon = openAnim.findViewById(R.id.openIcon);
            openIcon.setImageDrawable(holder.imageView.getDrawable());
            openIcon.setBackground(holder.imageView.getBackground());
            openIcon.setAlpha(1F);
            openAnim.setScaleX(holder.view.getScaleX());
            openAnim.setScaleY(holder.view.getScaleY());
            openAnim.setX(l[0] + (w * holder.view.getScaleX() - w) / 2f);
            openAnim.setY(l[1] + (h * holder.view.getScaleY() - h) / 2f);
            ViewGroup.LayoutParams layoutParams = new FrameLayout.LayoutParams(w, h);
            openAnim.setLayoutParams(layoutParams);

            openAnim.setVisibility(View.VISIBLE);
            openAnim.setAlpha(1F);
            openIcon.setClipToOutline(true);

            ObjectAnimator aX = ObjectAnimator.ofFloat(openAnim, "ScaleX", fullAnimation ? 50f : 3f);
            ObjectAnimator aY = ObjectAnimator.ofFloat(openAnim, "ScaleY", fullAnimation ? 50f : 3f);
            @SuppressLint("ObjectAnimatorBinding")
            ObjectAnimator aA = ObjectAnimator.ofFloat(fullAnimation ? openIcon : openAnim, "Alpha", 0f);
            aX.setDuration(fullAnimation ? 800 : 300);
            aY.setDuration(fullAnimation ? 800 : 300);
            aA.setDuration(fullAnimation ? 400 : 300);

            if (srm) {
                openAnim.setScaleX(1.1f);
                openAnim.setScaleY(1.1f);
                openAnim.setAlpha(0.5f);
            } else {
                aX.start();
                aY.start();
            }
            aA.start();

            ObjectAnimator aFade = ObjectAnimator.ofFloat(openAnim, "Alpha", 0f);
            aFade.setStartDelay(1000);
            aFade.setDuration(400);
            aFade.start();

            openAnim.postDelayed(() -> {
                openAnim.setVisibility(View.GONE);
                openIcon.setImageDrawable(null);
            }, 1000);
        } catch (Exception ignored) {}
    }
    public static void animateClose(LauncherActivity launcherActivity) {
        View openAnim = launcherActivity.rootView.findViewById(R.id.openAnim);
        openAnim.post(() -> openAnim.setVisibility(View.GONE));
    }
}
