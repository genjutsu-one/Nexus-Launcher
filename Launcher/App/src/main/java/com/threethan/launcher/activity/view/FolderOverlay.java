package com.threethan.launcher.activity.view;

import android.animation.ValueAnimator;
import android.content.pm.ApplicationInfo;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.threethan.launcher.R;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launcher.activity.support.SettingsManager;
import com.threethan.launcher.helper.LaunchExt;
import com.threethan.launchercore.metadata.IconLoader;
import com.threethan.launchercore.util.Keyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;














public class FolderOverlay extends FrameLayout {
    public static final String TAG = "folderOverlay";

    /** Blur radius (dp) applied to everything behind the open folder */
    private static final float BLUR_DP = 20f;
    /** How much the dock fades while a folder is open (0 = untouched, 1 = invisible) */
    private static final float DOCK_FADE = 0.7f;

    private final LauncherActivity a;
    private final View scrim;
    private final LinearLayout card;
    private final EditText title;
    private final RecyclerView grid;
    private final TextView dissolveButton;
    private final ItemAdapter adapter = new ItemAdapter();
    private final List<ApplicationInfo> items = new ArrayList<>();
    private final Typeface font;

    private String folderId;
    private boolean open = false;
    private boolean dragOut = false;
    private int textColor = 0xFFFFFFFF;
    private ValueAnimator blurAnim;
    private float blurNow = 0f;

    public FolderOverlay(LauncherActivity activity) {
        super(activity);
        this.a = activity;
        setTag(TAG);
        setVisibility(GONE);
        
        setElevation(a.dp(60));
        setClipChildren(false);
        font = ResourcesCompat.getFont(a, R.font.sansserif);

        scrim = new View(a);
        
        scrim.setBackgroundColor(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 0x4D000000 : 0xCC000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(12), 0, a.dp(12), 0);
        
        card.setClipChildren(false);
        addView(card, new LayoutParams(a.dp(480), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        title = new EditText(a);
        title.setBackground(null);
        title.setSingleLine(true);
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        title.setImeOptions(EditorInfo.IME_ACTION_DONE);
        title.setGravity(Gravity.CENTER);
        title.setTextSize(30);
        title.setShadowLayer(a.dp(8), 0, a.dp(1), 0x66000000);
        title.setTypeface(font, Typeface.BOLD);
        title.setHint(R.string.folder_name_hint);
        title.setSelectAllOnFocus(true);
        title.setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(22));
        
        title.setFocusableInTouchMode(false);
        title.setClickable(true);
        title.setOnClickListener(v -> startRename());
        title.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                stopRename();
                return true;
            }
            return false;
        });
        title.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) stopRename();
        });
        card.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        grid = new RecyclerView(a);
        grid.setLayoutManager(new GridLayoutManager(a, 4));
        grid.setAdapter(adapter);
        grid.setOverScrollMode(OVER_SCROLL_NEVER);
        var moves = new androidx.recyclerview.widget.DefaultItemAnimator();
        moves.setMoveDuration(175);
        moves.setSupportsChangeAnimations(false);
        grid.setItemAnimator(moves);
        card.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(108)));

        dissolveButton = new TextView(a);
        dissolveButton.setText(R.string.folder_dissolve);
        dissolveButton.setTextSize(15);
        dissolveButton.setTypeface(font);
        dissolveButton.setGravity(Gravity.CENTER);
        dissolveButton.setPadding(a.dp(22), a.dp(10), a.dp(22), a.dp(10));
        dissolveButton.setFocusable(true);
        dissolveButton.setClickable(true);
        dissolveButton.setOnClickListener(v -> {
            final String id = folderId;
            if (id == null) return;
            FolderManager.dissolve(id);
            close();
            a.refreshAllAppLists();
        });
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.CENTER_HORIZONTAL;
        dlp.topMargin = a.dp(10);
        card.addView(dissolveButton, dlp);
    }

    // ---------------------------------------------------------------------------------------------
    

    public boolean isOpen() { return open; }

    public String getFolderId() { return folderId; }

    public void show(String id) {
        final FolderManager.Folder folder = FolderManager.get(id);
        if (folder == null) return;
        folderId = id;
        applyTheme();
        bindFolder(folder, true);

        scrim.animate().cancel();
        card.animate().cancel();
        setVisibility(VISIBLE);
        open = true;
        dragOut = false;
        animateBlur(true, 260);

        if (LauncherActivity.shouldReduceMotion()) {
            scrim.setAlpha(1f);
            card.setAlpha(1f);
            card.setScaleX(1f);
            card.setScaleY(1f);
        } else {
            scrim.setAlpha(0f);
            card.setAlpha(0f);
            card.setScaleX(0.92f);
            card.setScaleY(0.92f);
            scrim.animate().alpha(1f).setDuration(240).start();
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }

    public void close() {
        if (!open) return;
        open = false;
        dragOut = false;
        stopRename();
        folderId = null;

        scrim.animate().cancel();
        card.animate().cancel();
        animateBlur(false, 180);
        if (LauncherActivity.shouldReduceMotion()) {
            setVisibility(GONE);
            return;
        }
        scrim.animate().alpha(0f).setDuration(150).start();
        card.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(150)
                .withEndAction(() -> {
                    if (!open) setVisibility(GONE);
                }).start();
    }

    
    public void refresh() {
        if (!open || folderId == null) return;
        final FolderManager.Folder folder = FolderManager.get(folderId);
        if (folder == null) {
            close();
            return;
        }
        applyTheme();
        bindFolder(folder, false);
    }

    



    public void setDragOut(boolean out) {
        if (!open || out == dragOut) return;
        dragOut = out;
        final float alpha = out ? 0f : 1f;
        animateBlur(!out, 140);
        scrim.animate().alpha(alpha).setDuration(140).start();
        card.animate().alpha(alpha).setDuration(140).start();
    }

    
    private boolean previewMove;

    public void clearDropTarget() {
        if (previewMove) {
            previewMove = false;
            refresh();
        }
    }

    public void dragMember(String pkg, float x, float y, boolean drop) {
        int[] origin = new int[2], offset = new int[2];
        getLocationInWindow(origin);
        grid.getLocationInWindow(offset);
        x += origin[0] - offset[0];
        y += origin[1] - offset[1];
        if (!drop && y < a.dp(24)) grid.scrollBy(0, -a.dp(8));
        if (!drop && y > grid.getHeight() - a.dp(24)) grid.scrollBy(0, a.dp(8));
        // Use final layout bounds, so an animating neighbour cannot steal the target.
        int target = RecyclerView.NO_POSITION;
        for (int i = 0; i < grid.getChildCount(); i++) {
            View cell = grid.getChildAt(i);
            if (x >= cell.getLeft() && x < cell.getRight() && y >= cell.getTop() && y < cell.getBottom())
                target = grid.getChildAdapterPosition(cell);
        }
        if (target < 0 && y >= 0 && y <= grid.getHeight() && grid.getChildCount() > 0) {
            View last = grid.getChildAt(grid.getChildCount() - 1);
            if (y >= last.getTop() && x >= last.getRight()) target = items.size() - 1;
        }
        int from = 0;
        while (from < items.size() && !items.get(from).packageName.equals(pkg)) from++;
        if (from == items.size()) return;
        if (target < 0 || target >= items.size()) target = from;
        if (target != from && !grid.isComputingLayout()) {
            items.add(target, items.remove(from));
            adapter.notifyItemMoved(from, target);
            from = target;
            previewMove = true;
        }
        if (drop && previewMove) {
            previewMove = false;
            FolderManager.reorder(folderId, pkg, from);
            if (a.getAppAdapter() != null) a.getAppAdapter().notifySelectionChange(folderId);
        }
    }

    public boolean cardContains(float x, float y) {
        return x >= card.getLeft() && x <= card.getRight()
                && y >= card.getTop() && y <= card.getBottom();
    }

    // ---------------------------------------------------------------------------------------------
    

    private void applyTheme() {
        
        textColor = 0xFFFFFFFF;
        card.setBackground(null);

        title.setTextColor(textColor);
        title.setHintTextColor(0x99FFFFFF);

        final GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(a.dp(22));
        pill.setColor(0x26FFFFFF);
        dissolveButton.setBackground(pill);
        dissolveButton.setTextColor(0xFFFF9B9B);
    }

    // ---------------------------------------------------------------------------------------------
    

    
    private void animateBlur(boolean on, int duration) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        if (blurAnim != null) blurAnim.cancel();
        final float to = on ? a.dp(BLUR_DP) : 0f;
        if (duration <= 0 || LauncherActivity.shouldReduceMotion()) {
            applyBlur(to);
            return;
        }
        blurAnim = ValueAnimator.ofFloat(blurNow, to);
        blurAnim.setDuration(duration);
        blurAnim.addUpdateListener(v -> applyBlur((float) v.getAnimatedValue()));
        blurAnim.start();
    }

    @RequiresApi(api = Build.VERSION_CODES.S)
    private void applyBlur(float radius) {
        blurNow = radius;
        if (!(getParent() instanceof ViewGroup)) return;
        final ViewGroup parent = (ViewGroup) getParent();
        final float progress = Math.max(0f, Math.min(1f, radius / a.dp(BLUR_DP)));
        final RenderEffect fx = radius < 0.5f ? null
                : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
        for (int i = 0; i < parent.getChildCount(); i++) {
            final View child = parent.getChildAt(i);
            if (child == this) continue;
            if (child instanceof DockBar) {
                // Blurring the small translucent dock smears it into a big hazy rectangle,
                // so it stays crisp and simply fades back while the folder is open
                child.setRenderEffect(null);
                child.setAlpha(1f - DOCK_FADE * progress);
                continue;
            }
            child.setRenderEffect(fx);
        }
    }

    private void bindFolder(FolderManager.Folder folder, boolean force) {
        if (force || !title.hasFocus())
            title.setText(FolderManager.getName(folder.id, ""));

        items.clear();
        items.addAll(FolderManager.resolve(folder.apps));
        layoutCard();
        adapter.notifyDataSetChanged();
    }

    private void layoutCard() {
        final int mw = a.mainView != null && a.mainView.getWidth() > 0
                ? a.mainView.getWidth() : a.getResources().getDisplayMetrics().widthPixels;
        final int mh = a.mainView != null && a.mainView.getHeight() > 0
                ? a.mainView.getHeight() : a.getResources().getDisplayMetrics().heightPixels;

        final int cardW = Math.min(mw - a.dp(32), a.dp(560));
        final int cols = cardW >= a.dp(440) ? 4 : 3;
        ((GridLayoutManager) Objects.requireNonNull(grid.getLayoutManager())).setSpanCount(cols);

        final int rowH = a.dp(108);
        final int rows = Math.max(1, (items.size() + cols - 1) / cols);
        final int maxGridH = Math.max(rowH, (int) (mh * 0.55f));
        final int gridH = Math.min(rows * rowH, maxGridH);

        
        final int cardH = a.dp(70) + gridH + a.dp(70);
        final int minTop = a.dp(40);
        final int top = Math.max(minTop, Math.min((int) (mh * 0.18f), mh - cardH - a.dp(32)));
        final LayoutParams clp = new LayoutParams(cardW,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = top;
        card.setLayoutParams(clp);
        final LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, gridH);
        grid.setLayoutParams(glp);
    }

    // ---------------------------------------------------------------------------------------------
    

    private void startRename() {
        title.setFocusableInTouchMode(true);
        title.requestFocus();
        title.selectAll();
        Keyboard.show(title);
    }

    private void stopRename() {
        final boolean wasEditing = title.isFocusableInTouchMode();
        title.setFocusableInTouchMode(false);
        if (title.hasFocus()) title.clearFocus();
        if (!wasEditing) return;
        try {
            Keyboard.hide(title);
        } catch (Exception ignored) {}
        commitTitle();
    }

    private void commitTitle() {
        final String id = folderId;
        if (id == null) return;
        final FolderManager.Folder folder = FolderManager.get(id);
        if (folder == null) return;

        final String text = title.getText().toString().trim();
        if (text.isEmpty()) {
            title.setText(folder.name);
            return;
        }
        if (!text.equals(folder.name)) {
            FolderManager.rename(id, text);
            a.refreshAllAppLists();
        }
    }

    // ---------------------------------------------------------------------------------------------
    

    private void launch(ApplicationInfo app) {
        close();
        LaunchExt.launchApp(a, app);
    }

    private static final class ItemHolder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView label;
        String pkg;

        ItemHolder(@NonNull LinearLayout root, ImageView icon, TextView label) {
            super(root);
            this.icon = icon;
            this.label = label;
        }
    }

    private Drawable hoverBackground() {
        final GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(a.dp(16));
        d.setColor(0x33FFFFFF);
        return d;
    }

    private class ItemAdapter extends RecyclerView.Adapter<ItemHolder> {
        @NonNull
        @Override
        public ItemHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final LinearLayout root = new LinearLayout(a);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setPadding(a.dp(4), a.dp(8), a.dp(4), a.dp(6));
            root.setFocusable(true);
            root.setClickable(true);
            root.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, a.dp(108)));

            final ImageView icon = new ImageView(a);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            icon.setClipToOutline(true);
            icon.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), a.dp(16));
                }
            });
            root.addView(icon, new LinearLayout.LayoutParams(a.dp(68), a.dp(68)));

            final TextView label = new TextView(a);
            label.setTypeface(font);
            label.setTextSize(13);
            label.setShadowLayer(a.dp(4), 0, a.dp(1), 0x99000000);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            final LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = a.dp(6);
            root.addView(label, llp);

            final ItemHolder holder = new ItemHolder(root, icon, label);

            root.setOnFocusChangeListener((v, focused) ->
                    v.setBackground(focused || v.isHovered() ? hoverBackground() : null));
            root.setOnHoverListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_HOVER_ENTER)
                    v.setBackground(hoverBackground());
                else if (event.getAction() == MotionEvent.ACTION_HOVER_EXIT && !v.isFocused())
                    v.setBackground(null);
                return false;
            });
            root.setOnClickListener(v -> {
                final int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) launch(items.get(pos));
            });
            root.setOnLongClickListener(v -> {
                final int pos = holder.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || folderId == null) return false;
                final ApplicationInfo app = items.get(pos);
                return a.startFolderItemDrag(v, folderId, app.packageName);
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull ItemHolder holder, int position) {
            final ApplicationInfo app = items.get(position);
            final String pkg = app.packageName;
            holder.pkg = pkg;
            holder.label.setTextColor(textColor);
            holder.label.setText(SettingsManager.getAppLabel(app));
            holder.icon.setImageDrawable(null);
            holder.itemView.setBackground(null);

            final Drawable fast = IconLoader.peekIcon(app);
            if (fast != null) holder.icon.setImageDrawable(copy(fast));
            else IconLoader.loadIcon(app, d -> a.runOnUiThread(() -> {
                if (Objects.equals(holder.pkg, pkg)) holder.icon.setImageDrawable(copy(d));
            }));

            
            SettingsManager.getAppLabel(app, l -> a.runOnUiThread(() -> {
                if (Objects.equals(holder.pkg, pkg)) holder.label.setText(l);
            }));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static Drawable copy(Drawable d) {
        if (d == null || d.getConstantState() == null) return d;
        return d.getConstantState().newDrawable().mutate();
    }
}
