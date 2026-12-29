package com.threethan.launcher.activity.view;

import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.pm.ApplicationInfo;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.metadata.IconLoader;
import com.threethan.launchercore.util.Platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DockBar extends FrameLayout {
    public static final String TAG = "dockBar";
    
    public static final int MAX = 9;
    
    public static final int MIN_VISIBLE = 4;
    public static final int MARGIN_BOTTOM_DP = 14;
    private static final String KEY = "KEY_DOCK_APPS";
    private static final int ICON_DP = 56;
    private static final int GAP_DP = 10;
    private static final int PADX_DP = 6;
    private static final int PADY_DP = 10;
    /** Movement (dp) after which a long press counts as a real drag (finger / touch) */
    private static final int MOVE_SLOP_TOUCH_DP = 18;
    /** Same for a hand or controller pointer, which always jitters a little more */
    private static final int MOVE_SLOP_POINTER_DP = 40;
    /** Holding still this long after the drag started opens the actions menu */
    private static final long DWELL_MS = 350;

    



    public interface GridDropTarget {
        void onGridDragMove(String pkg, float x, float y);
        
        boolean onGridDrop(String pkg, float x, float y);
        void onGridDragEnd();
    }

    private final LauncherActivity a;
    private GridDropTarget gridTarget;
    private final List<String> order = new ArrayList<>();
    private final Map<String, ImageView> views = new HashMap<>();
    private final Map<String, ApplicationInfo> infos = new HashMap<>();
    private final Paint slotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF slotRect = new RectF();

    private float shownSlots;
    private ValueAnimator widthAnimator;
    private boolean dragging;
    private boolean dragFromDock;
    private boolean dropped;
    private String dragPkg;
    private Runnable dragFallback;
    private int hoverIdx = -1;
    private int gapIdx = -1;
    private boolean reserved;
    private boolean moved;
    private View dragSource;
    private boolean hasOrigin;
    private float originX;
    private float originY;
    
    private int cap = MAX;

    /**
     * The pointer stayed in place after the long press: cancel the drag and show the menu while
     * it is still held. Together with the release-in-place case in finishDrag this gives every
     * input (finger, pinch, controller) a way to open the menu without blocking real drags.
     */
    private final Runnable dwell = () -> {
        if (!dragging || moved || dropped || hoverIdx >= 0
                || dragFallback == null || dragSource == null) return;
        final Runnable menu = dragFallback;
        final View source = dragSource;
        dragFallback = null;
        source.cancelDragAndDrop();
        menu.run();
    };

    private final OnLayoutChangeListener parentListener = (v, l, t, r, b, ol, ot, or, ob) -> {
        if (r - l != or - ol) updateCapacity();
    };

    public DockBar(LauncherActivity a) {
        super(a);
        this.a = a;
        setTag(TAG);
        setVisibility(GONE);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(a.dp(12));
        
        
        setClickable(true);
        setFocusable(false);
        setPadding(a.dp(PADX_DP) + a.dp(GAP_DP / 2f), a.dp(PADY_DP), 0, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x992A2A30);
        bg.setCornerRadius(a.dp(30));
        setBackground(bg);
        loadOrder();
        shownSlots = order.size();
    }

    public void setGridDropTarget(GridDropTarget target) { gridTarget = target; }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getParent() instanceof View) {
            View parent = (View) getParent();
            parent.addOnLayoutChangeListener(parentListener);
            updateCapacity();
        }
        
        android.view.ViewParent vp = getParent();
        for (int i = 0; i < 3 && vp instanceof android.view.ViewGroup; i++, vp = vp.getParent()) {
            ((android.view.ViewGroup) vp).setClipChildren(false);
            ((android.view.ViewGroup) vp).setClipToPadding(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (getParent() instanceof View) ((View) getParent()).removeOnLayoutChangeListener(parentListener);
        super.onDetachedFromWindow();
    }

    
    private void updateCapacity() {
        if (!(getParent() instanceof View)) return;
        int w = ((View) getParent()).getWidth();
        if (w <= 0) return;
        int avail = w - 2 * a.dp(24) - 2 * a.dp(PADX_DP) - (a.isPrivateSpace() ? slot() : 0);
        int n = Math.max(MIN_VISIBLE, Math.min(MAX, avail / slot()));
        if (n == cap) return;
        cap = n;
        refreshGrid();
        rebuild();
        animateWidth();
        layoutSlots(false);
        invalidate();
    }

    public boolean showsPackage(String pkg) {
        int index = order.indexOf(pkg);
        return index >= 0 && index < shownCount();
    }

    private void refreshGrid() {
        a.post(() -> {
            if (isAttachedToWindow() && !a.isSearching() && a.getAppAdapter() != null)
                a.getAppAdapter().refresh();
        });
    }

    private int shownCount() { return Math.min(order.size(), cap); }

    private int slot() { return a.dp(ICON_DP + GAP_DP); }

    private ImageView plus;
    private String dockKey() { return a.isPrivateSpace() ? KEY + "_private" : KEY; }
    private void loadOrder() {
        order.clear();
        for (String p : a.getDataStoreEditor().getString(dockKey(), "").split("\n"))
            if (!p.isEmpty() && com.threethan.launcher.activity.SafeSpace.hidden(p) == a.isPrivateSpace() && !order.contains(p) && order.size() < MAX) order.add(p);
    }

    private void save() {
        a.getDataStoreEditor().putString(dockKey(), String.join("\n", order));
    }

    private boolean shouldShow() {
        return (a.isPrivateSpace() || !order.isEmpty()) && !a.isSearching() && !a.isEditing();
    }

    public int getReservedHeight() {
        return shouldShow() ? a.dp(ICON_DP + PADY_DP * 2 + MARGIN_BOTTOM_DP + 8) : 0;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int icon = a.dp(ICON_DP);
        int cs = MeasureSpec.makeMeasureSpec(icon, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(cs, cs);
        setMeasuredDimension((int) (2 * a.dp(PADX_DP) + shownSlots * slot()), icon + 2 * a.dp(PADY_DP));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (!dragging) return;
        float r = a.dp(14);
        float icon = a.dp(ICON_DP);
        for (int p = 0; p < cap; p++) {
            float l = a.dp(PADX_DP) + p * slot() + a.dp(GAP_DP / 2f);
            float t = a.dp(PADY_DP);
            slotRect.set(l, t, l + icon, t + icon);
            slotPaint.setColor(p == gapIdx ? 0x44FFFFFF : 0x14FFFFFF);
            c.drawRoundRect(slotRect, r, r, slotPaint);
        }
    }

    public void refresh() {
        infos.clear();
        for (ApplicationInfo i : PlatformExt.listInstalledApps(a)) infos.put(i.packageName, i);
        if (!dragging) {
            List<String> previous = new ArrayList<>(order);
            loadOrder();
            updateCapacity();
            if (PlatformExt.installedApps != null && !PlatformExt.installedApps.isEmpty()
                    && order.removeIf(p -> !infos.containsKey(p))) save();
            if (!previous.equals(order)) refreshGrid();
        }
        rebuild();
        animateWidth();
        layoutSlots(false);
        updateState();
    }

    private void updateState() {
        setVisibility(shouldShow() || dragging ? VISIBLE : GONE);
        boolean now = shouldShow();
        if (now != reserved) {
            reserved = now;
            a.post(() -> a.updateGridLayouts(true));
        }
    }

    private void animateWidth() {
        float target = (dragging ? cap : shownCount()) + (a.isPrivateSpace() ? 1 : 0);
        if (target == shownSlots) return;
        if (widthAnimator != null) widthAnimator.cancel();
        widthAnimator = ValueAnimator.ofFloat(shownSlots, target);
        widthAnimator.setDuration(220);
        widthAnimator.setInterpolator(new DecelerateInterpolator());
        widthAnimator.addUpdateListener(v -> {
            shownSlots = (float) v.getAnimatedValue();
            requestLayout();
            invalidate();
        });
        widthAnimator.start();
    }

    private void rebuild() {
        Set<String> want = new LinkedHashSet<>();
        for (String p : order.subList(0, shownCount())) if (infos.containsKey(p)) want.add(p);
        for (String p : new ArrayList<>(views.keySet())) {
            if (want.contains(p)) continue;
            ImageView old = views.remove(p);
            if (com.threethan.launcher.activity.SafeSpace.hidden(p) != a.isPrivateSpace()) {
                removeView(old);
                continue;
            }
            old.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(160)
                    .withEndAction(() -> removeView(old)).start();
        }
        for (String p : want) if (!views.containsKey(p)) {
            ImageView v = createIcon(infos.get(p));
            v.setTranslationX(order.indexOf(p) * slot());
            v.setAlpha(0f);
            addView(v);
            views.put(p, v);
        }
    }

    private void layoutSlots(boolean animate) {
        if (a.isPrivateSpace()) {
            if (plus == null) {
                plus = new ImageView(a);
                plus.setImageResource(android.R.drawable.ic_input_add);
                plus.setColorFilter(0xFFFFFFFF);
                plus.setBackgroundResource(com.threethan.launcher.R.drawable.st_btn_tonal);
                plus.setContentDescription("Safe Mode");
                plus.setFocusable(true);
                plus.setOnClickListener(v -> a.privateMenu());
                addView(plus,new LayoutParams(a.dp(ICON_DP),a.dp(ICON_DP)));
            }
            plus.setTranslationX((dragging ? cap : shownCount()) * slot());
        } else if (plus != null) {
            removeView(plus);
            plus = null;
        }
        List<String> preview = new ArrayList<>(order.subList(0, shownCount()));
        if (dragPkg != null) preview.remove(dragPkg);
        boolean replace = dragging && !dragFromDock && dragPkg != null
                && !order.contains(dragPkg) && order.size() >= cap;
        gapIdx = -1;
        if (dragging && hoverIdx >= 0 && !replace) gapIdx = Math.min(hoverIdx, preview.size());

        for (int i = 0, p = 0; i < preview.size(); i++, p++) {
            if (p == gapIdx) p++;
            ImageView v = views.get(preview.get(i));
            if (v == null) continue;
            float x = p * slot();
            float alpha = replace && i == hoverIdx ? 0.35f : 1f;
            if (animate || v.getAlpha() == 0f) {
                v.animate().translationX(x).alpha(alpha).setDuration(200)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else {
                v.animate().cancel();
                v.setTranslationX(x);
                v.setAlpha(alpha);
            }
        }
        if (dragging && dragPkg != null) {
            ImageView dv = views.get(dragPkg);
            if (dv != null) {
                dv.animate().cancel();
                dv.setAlpha(0f);
            }
        }
        invalidate();
    }

    private ImageView createIcon(ApplicationInfo app) {
        ImageView v = new ImageView(a);
        v.setLayoutParams(new LayoutParams(a.dp(ICON_DP), a.dp(ICON_DP)));
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), a.dp(14));
            }
        });
        v.setFocusable(true);
        v.setOnHoverListener((x, e) -> {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_HOVER_ENTER) pop(x, true);
            else if (act == MotionEvent.ACTION_HOVER_EXIT) pop(x, x.isFocused());
            return false;
        });
        v.setOnFocusChangeListener((x, focused) -> pop(x, focused));
        v.setOnTouchListener((x, e) -> {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.92f).scaleY(0.92f)
                    .setDuration(90).start();
            else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) pop(x, x.isHovered() || x.isFocused());
            return false;
        });
        v.setOnClickListener(x -> LaunchExt.launchApp(a, app));
        v.setOnLongClickListener(x -> beginDrag(v, app.packageName, true, null));
        IconLoader.loadIcon(app, d -> a.runOnUiThread(() -> v.setImageDrawable(copy(d))));
        return v;
    }

    
    private void pop(View v, boolean up) {
        if (dragging) up = false;
        if (up) v.bringToFront();
        v.setElevation(up ? a.dp(10) : 0);
        v.setTranslationZ(up ? a.dp(10) : 0);
        v.animate().scaleX(up ? 1.3f : 1f).scaleY(up ? 1.3f : 1f)
                .translationY(up ? -a.dp(16) : 0)
                .setDuration(180).setInterpolator(new OvershootInterpolator(2f)).start();
    }

    private static Drawable copy(Drawable d) {
        if (d == null || d.getConstantState() == null) return d;
        return d.getConstantState().newDrawable().mutate();
    }

    public boolean beginDrag(View source, String pkg, boolean fromDock, Runnable fallback) {
        if (dragging) return false;
        dragPkg = pkg;
        dragFromDock = fromDock;
        dragFallback = fallback;
        dropped = false;
        moved = false;
        hasOrigin = false;
        dragSource = source;
        hoverIdx = -1;
        dragging = true;
        updateState();
        boolean ok = source.startDragAndDrop(ClipData.newPlainText("dock", pkg),
                new View.DragShadowBuilder(source), this, 0);
        if (!ok) {
            dragging = false;
            dragPkg = null;
            dragFallback = null;
            dragSource = null;
            updateState();
            return false;
        }
        // Not for items dragged out of an open folder: there the fallback asks to remove the app
        final FolderOverlay folder = a.getFolderOverlay();
        if (!fromDock && fallback != null && (folder == null || !folder.isOpen()))
            postDelayed(dwell, DWELL_MS);
        animateWidth();
        layoutSlots(true);
        return true;
    }

    private int hoverFor(float x, float y) {
        int mw = a.mainView.getWidth();
        int mh = a.mainView.getHeight();
        float dockW = 2 * a.dp(PADX_DP) + cap * slot();
        float dockH = a.dp(ICON_DP) + 2 * a.dp(PADY_DP);
        float left = (mw - dockW) / 2f;
        float bottom = mh - a.dp(MARGIN_BOTTOM_DP);
        float top = bottom - dockH;
        if (y < top - a.dp(40) || y > bottom + a.dp(40)
                || x < left - a.dp(30) || x > left + dockW + a.dp(30)) return -1;
        int idx = (int) Math.floor((x - left - a.dp(PADX_DP)) / slot());
        return Math.max(0, Math.min(cap - 1, idx));
    }

    /** Remembers whether the pointer travelled far enough for this to be a real drag */
    private void trackMove(float x, float y) {
        if (moved) return;
        if (!hasOrigin) {
            originX = x;
            originY = y;
            hasOrigin = true;
            return;
        }
        final int slop = a.dp(Platform.isPhone() ? MOVE_SLOP_TOUCH_DP : MOVE_SLOP_POINTER_DP);
        if (Math.hypot(x - originX, y - originY) > slop) moved = true;
    }

    private void setHover(int idx) {
        if (idx == hoverIdx) return;
        hoverIdx = idx;
        layoutSlots(true);
    }

    public boolean handleDrag(DragEvent e) {
        if (e.getLocalState() != this) return false;
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_ENTERED:
            case DragEvent.ACTION_DRAG_LOCATION: {
                trackMove(e.getX(), e.getY());
                int h = hoverFor(e.getX(), e.getY());
                setHover(h);
                if (!dragFromDock && gridTarget != null && dragPkg != null) {
                    if (h >= 0) gridTarget.onGridDragMove(dragPkg, -1f, -1f);
                    else gridTarget.onGridDragMove(dragPkg, e.getX(), e.getY());
                }
                return true;
            }
            case DragEvent.ACTION_DRAG_EXITED:
                setHover(-1);
                if (!dragFromDock && gridTarget != null && dragPkg != null)
                    gridTarget.onGridDragMove(dragPkg, -1f, -1f);
                return true;
            case DragEvent.ACTION_DROP: {
                int idx = hoverFor(e.getX(), e.getY());
                if (idx < 0) {
                    
                    if (!dragFromDock && gridTarget != null && dragPkg != null
                            && gridTarget.onGridDrop(dragPkg, e.getX(), e.getY())) {
                        dropped = true;
                        return true;
                    }
                    return false;
                }
                commitDrop(idx);
                dropped = true;
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                finishDrag();
                if (gridTarget != null) gridTarget.onGridDragEnd();
                return true;
        }
        return false;
    }

    private void commitDrop(int idx) {
        order.remove(dragPkg);
        
        if (order.size() < cap || (dragFromDock && order.size() < MAX))
            order.add(Math.min(idx, order.size()), dragPkg);
        else order.set(Math.min(idx, cap - 1), dragPkg);
        save();
    }

    private void finishDrag() {
        if (!dragging) return;
        removeCallbacks(dwell);
        dragSource = null;
        boolean wasFromDock = dragFromDock;
        String pkg = dragPkg;
        Runnable fallback = dragFallback;
        boolean wasDropped = dropped;
        boolean wasMoved = moved;
        dragging = false;
        dragPkg = null;
        dragFallback = null;
        dropped = false;
        hoverIdx = -1;
        if (!wasDropped) {
            if (wasFromDock) {
                order.remove(pkg);
                save();
            } else if (fallback != null && !wasMoved) {
                // Held and released in place: that is a long press, so show the actions.
                // After a real drag that ended nowhere useful, the app just stays put.
                fallback.run();
            }
        }
        rebuild();
        animateWidth();
        layoutSlots(true);
        updateState();
        if (wasFromDock || wasDropped) refreshGrid();
    }
}
