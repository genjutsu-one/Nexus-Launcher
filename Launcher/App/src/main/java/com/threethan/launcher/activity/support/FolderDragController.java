package com.threethan.launcher.activity.support;

import android.content.pm.ApplicationInfo;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.adapter.LauncherAppsAdapter;
import com.threethan.launcher.activity.view.DockBar;
import com.threethan.launcher.activity.view.FolderOverlay;
import com.threethan.launchercore.util.LcDialog;

import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;












public class FolderDragController implements DockBar.GridDropTarget {
    private static final long ARM_DELAY_MS = 350;
    private static final int EDGE_DP = 72;
    private static final int SCROLL_STEP_DP = 12;

    private final LauncherActivity a;
    
    @Nullable private String sourceFolder;

    @Nullable private View hoverView;
    @Nullable private String hoverPkg;
    private boolean armed = false;

    private String lastPkg;
    private float lastX = -1;
    private float lastY = -1;

    private boolean scrolling = false;
    private int scrollDx = 0;
    private int scrollDy = 0;

    public FolderDragController(LauncherActivity activity) {
        this.a = activity;
    }

    public boolean handleItemDrag(android.view.DragEvent event) {
        FolderOverlay overlay = a.getFolderOverlay();
        if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED) {
            if (overlay != null) overlay.clearDropTarget();
            onGridDragEnd();
            return true;
        }
        if (sourceFolder == null || overlay == null || !overlay.isOpen()) return false;
        if (event.getAction() == android.view.DragEvent.ACTION_DRAG_STARTED) return true;
        float x = event.getX(), y = event.getY();
        if (event.getAction() == android.view.DragEvent.ACTION_DRAG_LOCATION) {
            onGridDragMove(lastPkg, x, y);
            if (overlay.cardContains(x, y)) overlay.dragMember(lastPkg, x, y, false);
            else overlay.clearDropTarget();
        } else if (event.getAction() == android.view.DragEvent.ACTION_DROP) {
            String pkg = event.getClipData().getItemAt(0).getText().toString();
            if (overlay.cardContains(x, y)) overlay.dragMember(pkg, x, y, true);
            else {
                onGridDragMove(pkg, x, y);
                return onGridDrop(pkg, x, y);
            }
        }
        return true;
    }

    public void startMember(String folder, String pkg) {
        sourceFolder = folder;
        lastPkg = pkg;
    }

    public void setSourceFolder(@Nullable String folderId) {
        sourceFolder = folderId;
    }

    // ---------------------------------------------------------------------------------------------
    

    @Override
    public void onGridDragMove(String pkg, float x, float y) {
        lastPkg = pkg;
        lastX = x;
        lastY = y;

        final FolderOverlay overlay = a.getFolderOverlay();
        final boolean fromFolder = sourceFolder != null && overlay != null && overlay.isOpen();

        if (x < 0) { 
            clearHover();
            stopScroll();
            if (fromFolder) overlay.setDragOut(true);
            return;
        }
        if (fromFolder) {
            final boolean outside = !overlay.cardContains(x, y);
            overlay.setDragOut(outside);
            if (!outside) {
                clearHover();
                stopScroll();
                return;
            }
        }
        updateHover(pkg, x, y);
        updateScroll(x, y);
    }

    @Override
    public boolean onGridDrop(String pkg, float x, float y) {
        final String target = armed ? hoverPkg : null;
        final String source = sourceFolder;
        clearHover();
        stopScroll();

        final FolderOverlay overlay = a.getFolderOverlay();

        if (target != null) {
            if (!dropOn(pkg, target)) return false;
            if (source != null && overlay != null) overlay.close();
            return true;
        }

        
        if (source != null && overlay != null && overlay.isOpen() && !overlay.cardContains(x, y)) {
            FolderManager.removeApp(source, pkg);
            a.refreshAllAppLists();
            overlay.close();
            return true;
        }
        return false;
    }

    @Override
    public void onGridDragEnd() {
        clearHover();
        stopScroll();
        sourceFolder = null;
        final FolderOverlay overlay = a.getFolderOverlay();
        if (overlay != null) overlay.setDragOut(false);
    }

    // ---------------------------------------------------------------------------------------------
    

    private boolean dropOn(String pkg, String target) {
        final String defaultName = a.getString(R.string.folder_default_name);
        if (FolderManager.isFolder(target)) {
            FolderManager.addApps(target, Collections.singletonList(pkg));
            a.refreshAllAppLists();
            LcDialog.toast(a.getString(R.string.folder_added,
                    FolderManager.getName(target, defaultName)));
            return true;
        }

        final String id = FolderManager.create(defaultName, Arrays.asList(target, pkg),
                FolderManager.groupOfApp(target));
        if (id == null) return false;
        a.refreshAllAppLists();
        
        a.postDelayed(() -> a.openFolder(id), 220);
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    

    private final Runnable armRunnable = () -> {
        if (hoverView == null || hoverPkg == null) return;
        armed = true;
        hoverView.animate().scaleX(1.14f).scaleY(1.14f).setDuration(140).start();
    };

    private void clearHover() {
        if (hoverView != null) {
            hoverView.removeCallbacks(armRunnable);
            hoverView.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
        }
        hoverView = null;
        hoverPkg = null;
        armed = false;
    }

    
    private float[] toGrid(RecyclerView grid, float x, float y) {
        final int[] gridPos = new int[2];
        final int[] mainPos = new int[2];
        grid.getLocationInWindow(gridPos);
        a.mainView.getLocationInWindow(mainPos);
        return new float[]{x + mainPos[0] - gridPos[0], y + mainPos[1] - gridPos[1]};
    }

    private void updateHover(String draggedPkg, float x, float y) {
        final RecyclerView grid = a.getAppsRecycler();
        final LauncherAppsAdapter adapter = a.getAppAdapter();
        if (grid == null || adapter == null || a.mainView == null) {
            clearHover();
            return;
        }
        final float[] p = toGrid(grid, x, y);

        View child = null;
        if (p[0] >= 0 && p[1] >= 0 && p[0] <= grid.getWidth() && p[1] <= grid.getHeight())
            child = grid.findChildViewUnder(p[0], p[1]);

        String target = null;
        if (child != null) {
            
            final float fx = (p[0] - child.getLeft()) / Math.max(1, child.getWidth());
            final float fy = (p[1] - child.getTop()) / Math.max(1, child.getHeight());
            if (fx >= 0.18f && fx <= 0.82f && fy >= 0.12f && fy <= 0.82f) {
                final int pos = grid.getChildAdapterPosition(child);
                if (pos != RecyclerView.NO_POSITION && pos < adapter.getItemCount()) {
                    final ApplicationInfo item = adapter.getItem(pos);
                    if (item != null && item.packageName != null
                            && !LauncherAppsAdapter.isInjectedKey(item.packageName)
                            && !item.packageName.equals(draggedPkg)
                            && !item.packageName.equals(sourceFolder))
                        target = item.packageName;
                }
            }
        }

        if (Objects.equals(target, hoverPkg) && child == hoverView) return;
        clearHover();
        if (target != null) {
            hoverPkg = target;
            hoverView = child;
            child.postDelayed(armRunnable, ARM_DELAY_MS);
        }
    }

    // ---------------------------------------------------------------------------------------------
    

    private final Runnable scrollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!scrolling) return;
            final RecyclerView grid = a.getAppsRecycler();
            if (grid == null) {
                scrolling = false;
                return;
            }
            final int step = a.dp(SCROLL_STEP_DP);
            grid.scrollBy(scrollDx * step, scrollDy * step);
            
            if (lastPkg != null && lastX >= 0) updateHover(lastPkg, lastX, lastY);
            grid.postOnAnimation(this);
        }
    };

    private void updateScroll(float x, float y) {
        final RecyclerView grid = a.getAppsRecycler();
        if (grid == null || grid.getLayoutManager() == null || a.mainView == null) {
            stopScroll();
            return;
        }
        final float[] p = toGrid(grid, x, y);
        final int edge = a.dp(EDGE_DP);
        int dx = 0;
        int dy = 0;
        if (grid.getLayoutManager().canScrollVertically()) {
            if (p[1] < edge) dy = -1;
            else if (p[1] > grid.getHeight() - edge) dy = 1;
        }
        if (grid.getLayoutManager().canScrollHorizontally()) {
            if (p[0] < edge) dx = -1;
            else if (p[0] > grid.getWidth() - edge) dx = 1;
        }
        scrollDx = dx;
        scrollDy = dy;
        if (dx == 0 && dy == 0) {
            scrolling = false;
        } else if (!scrolling) {
            scrolling = true;
            grid.postOnAnimation(scrollRunnable);
        }
    }

    private void stopScroll() {
        scrolling = false;
        scrollDx = 0;
        scrollDy = 0;
    }
}
