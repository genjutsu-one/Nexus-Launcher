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
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.metadata.IconLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DockBar extends FrameLayout {
    public static final String TAG = "dockBar";
    public static final int MAX = 5;
    public static final int MARGIN_BOTTOM_DP = 14;
    private static final String KEY = "KEY_DOCK_APPS";
    private static final int ICON_DP = 56;
    private static final int GAP_DP = 10;
    private static final int PADX_DP = 6;
    private static final int PADY_DP = 10;

    private final LauncherActivity a;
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

    public DockBar(LauncherActivity a) {
        super(a);
        this.a = a;
        setTag(TAG);
        setVisibility(GONE);
        setWillNotDraw(false);
        setClipChildren(false);
        setElevation(a.dp(12));
        setPadding(a.dp(PADX_DP) + a.dp(GAP_DP / 2f), a.dp(PADY_DP), 0, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x992A2A30);
        bg.setCornerRadius(a.dp(30));
        setBackground(bg);
        loadOrder();
        shownSlots = order.size();
    }

    private int slot() { return a.dp(ICON_DP + GAP_DP); }

    private void loadOrder() {
        order.clear();
        for (String p : a.getDataStoreEditor().getString(KEY, "").split("\n"))
            if (!p.isEmpty() && !order.contains(p) && order.size() < MAX) order.add(p);
    }

    private void save() {
        a.getDataStoreEditor().putString(KEY, String.join("\n", order));
    }

    private boolean shouldShow() {
        return !order.isEmpty() && !a.isSearching() && !a.isEditing();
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
        for (int p = 0; p < MAX; p++) {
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
            loadOrder();
            if (PlatformExt.installedApps != null && !PlatformExt.installedApps.isEmpty()
                    && order.removeIf(p -> !infos.containsKey(p))) save();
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
        float target = dragging ? MAX : order.size();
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
        for (String p : order) if (infos.containsKey(p)) want.add(p);
        for (String p : new ArrayList<>(views.keySet())) {
            if (want.contains(p)) continue;
            ImageView old = views.remove(p);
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
        List<String> preview = new ArrayList<>(order);
        if (dragPkg != null) preview.remove(dragPkg);
        boolean replace = dragging && !dragFromDock && dragPkg != null
                && !order.contains(dragPkg) && order.size() >= MAX;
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
        v.setOnClickListener(x -> LaunchExt.launchApp(a, app));
        v.setOnLongClickListener(x -> beginDrag(v, app.packageName, true, null));
        IconLoader.loadIcon(app, d -> a.runOnUiThread(() -> v.setImageDrawable(copy(d))));
        return v;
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
        hoverIdx = -1;
        dragging = true;
        updateState();
        boolean ok = source.startDragAndDrop(ClipData.newPlainText("dock", pkg),
                new View.DragShadowBuilder(source), this, 0);
        if (!ok) {
            dragging = false;
            dragPkg = null;
            dragFallback = null;
            updateState();
            return false;
        }
        animateWidth();
        layoutSlots(true);
        return true;
    }

    private int hoverFor(float x, float y) {
        int mw = a.mainView.getWidth();
        int mh = a.mainView.getHeight();
        float dockW = 2 * a.dp(PADX_DP) + MAX * slot();
        float dockH = a.dp(ICON_DP) + 2 * a.dp(PADY_DP);
        float left = (mw - dockW) / 2f;
        float bottom = mh - a.dp(MARGIN_BOTTOM_DP);
        float top = bottom - dockH;
        if (y < top - a.dp(40) || y > bottom + a.dp(40)
                || x < left - a.dp(30) || x > left + dockW + a.dp(30)) return -1;
        int idx = (int) Math.floor((x - left - a.dp(PADX_DP)) / slot());
        return Math.max(0, Math.min(MAX - 1, idx));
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
            case DragEvent.ACTION_DRAG_LOCATION:
                setHover(hoverFor(e.getX(), e.getY()));
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                setHover(-1);
                return true;
            case DragEvent.ACTION_DROP: {
                int idx = hoverFor(e.getX(), e.getY());
                if (idx < 0) return false;
                commitDrop(idx);
                dropped = true;
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                finishDrag();
                return true;
        }
        return false;
    }

    private void commitDrop(int idx) {
        order.remove(dragPkg);
        if (order.size() < MAX) order.add(Math.min(idx, order.size()), dragPkg);
        else order.set(Math.min(idx, order.size() - 1), dragPkg);
        save();
    }

    private void finishDrag() {
        if (!dragging) return;
        boolean wasFromDock = dragFromDock;
        String pkg = dragPkg;
        Runnable fallback = dragFallback;
        boolean wasDropped = dropped;
        dragging = false;
        dragPkg = null;
        dragFallback = null;
        dropped = false;
        hoverIdx = -1;
        if (!wasDropped) {
            if (wasFromDock) {
                order.remove(pkg);
                save();
            } else if (fallback != null) fallback.run();
        }
        rebuild();
        animateWidth();
        layoutSlots(true);
        updateState();
    }
}
