package com.threethan.launcher.activity.adapter;

import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.threethan.launcher.R;
import com.threethan.launcher.data.Settings;
import com.threethan.launcher.activity.LauncherActivity;
import com.threethan.launcher.activity.dialog.GroupDetailsDialog;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launcher.activity.support.SettingsManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The adapter for the groups grid view.
 * <p>
 * It handles the appearance of groups and the edit group dialog.
 * Notably, it does not handle group selection; that's done in LauncherActivity
 */
public class GroupsAdapter extends RecyclerView.Adapter<GroupsAdapter.GroupViewHolder> {
    private static final long TEXT_ANIM_MS = 260;
    private static final Object PAYLOAD_SELECTION = "selection";

    private LauncherActivity launcherActivity;
    private final List<String> appGroups;
    private Set<String> selectedGroups;
    
    private Set<String> previousSelection = null;
    private final boolean isEditMode;

    
    private static List<String> buildGroupList(LauncherActivity activity, boolean editMode) {
        final SettingsManager settings = SettingsManager.getInstance(activity);
        final List<String> groups = Collections.synchronizedList(settings.getAppGroupsSorted(false));
        if (!editMode) groups.remove(Settings.HIDDEN_GROUP);
        if (editMode && groups.size() <= Settings.MAX_GROUPS)
            groups.add("+ " + activity.getString(R.string.add_group));
        return groups;
    }

    private static Set<String> readSelection(LauncherActivity activity, boolean editMode, List<String> groups) {
        final Set<String> selected = SettingsManager.getInstance(activity).getSelectedGroups();
        if (!editMode) selected.remove(Settings.HIDDEN_GROUP);
        if (selected.isEmpty()) selected.addAll(groups);
        return selected;
    }

    public GroupsAdapter(LauncherActivity activity, boolean editMode) {
        launcherActivity = activity;
        isEditMode = editMode;
        appGroups = buildGroupList(activity, editMode);
        selectedGroups = readSelection(activity, editMode, appGroups);

        if (appGroups.isEmpty()) {
            Log.w("GroupsAdapter", "No app groups found!");
            activity.postDelayed(() -> {
                if (appGroups.isEmpty() && launcherActivity != null) {
                    Log.i("GroupsAdapter", "Refreshing app list to hopefully populate groups...");
                    launcherActivity.refreshAppList();
                }
            }, 500);
        }
    }

    
    public boolean hasSameGroups(LauncherActivity activity, boolean editMode) {
        return editMode == isEditMode && buildGroupList(activity, editMode).equals(appGroups);
    }

    



    public void refreshSelection() {
        previousSelection = selectedGroups;
        selectedGroups = readSelection(launcherActivity, isEditMode, appGroups);
        notifyItemRangeChanged(0, appGroups.size(), PAYLOAD_SELECTION);
    }

    public void setLauncherActivity(LauncherActivity val) {
        launcherActivity = val;
    }

    public int getCount() {
        return appGroups.size();
    }

    /** @noinspection ClassEscapesDefinedScope*/
    @NonNull
    @Override
    public GroupViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        View view = inflater.inflate(R.layout.item_group, parent, false);

        GroupViewHolder holder = new GroupViewHolder(view);
        setActions(holder);
        return holder;
    }

    private void setActions(GroupViewHolder holder) {
        holder.textView.setOnClickListener((view)
                -> launcherActivity.clickGroup(holder.position, view));
        holder.textView.setOnLongClickListener((view) -> {
            if (launcherActivity.longClickGroup(holder.position)) holder.menu.callOnClick();
            return true;
        });

        holder.textView.setOnHoverListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_HOVER_ENTER)
                holder.textView.setBackgroundResource(R.drawable.tab_hovered);
            else if (event.getAction() == MotionEvent.ACTION_HOVER_EXIT)
                holder.textView.setBackground(null);
            return false;
        });
        holder.textView.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus || view.isHovered()) holder.textView.setBackgroundResource(R.drawable.tab_focused);
            else holder.textView.setBackground(null);
        });
        holder.menu.setOnClickListener(view ->
                new GroupDetailsDialog(launcherActivity, holder.position).show());
    }
    /** @noinspection ClassEscapesDefinedScope*/
    @Override
    public void onBindViewHolder(@NonNull GroupViewHolder holder,
                                 @SuppressLint("RecyclerView") int position) {
        bind(holder, position, false);
    }

    /** @noinspection ClassEscapesDefinedScope*/
    @Override
    public void onBindViewHolder(@NonNull GroupViewHolder holder, int position,
                                 @NonNull List<Object> payloads) {
        
        bind(holder, position, payloads.contains(PAYLOAD_SELECTION));
    }

    private void bind(GroupViewHolder holder, int position, boolean animateSelection) {
        setLook(position, holder, animateSelection);
        TextView textView = holder.view.findViewById(R.id.itemLabel);
        setTextViewValue(textView, appGroups.get(position));

        if (!animateSelection && Objects.equals(launcherActivity.lastSelectedGroup, position))
            holder.view.post(holder.view::requestFocus);

        holder.position = position;
    }

    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getItemCount() {
        return appGroups.size();
    }

    static class GroupViewHolder extends RecyclerView.ViewHolder {
        final TextView textView;
        final View menu;
        final View view;
        int position;
        
        ObjectAnimator colorAnimator;
        ObjectAnimator menuAnimator;

        GroupViewHolder(View view) {
            super(view);
            this.view = view;
            this.textView = view.findViewById(R.id.itemLabel);
            this.menu = view.findViewById(R.id.menu);
        }
    }

    private void setTextViewValue(TextView textView, String value) {
        if (Settings.HIDDEN_GROUP.equals(value)) textView.setText(launcherActivity.getString(R.string.apps_hidden));
        else textView.setText(SettingsManager.groupLabel(launcherActivity, value));
    }

    public void moveAppToGroup(String packageName, String to) {
        if (Settings.HIDDEN_GROUP.equals(to)) {
            moveToHiddenGroup(packageName);
            return;
        }
        ConcurrentHashMap<String, Set<String>> gam = SettingsManager.getGroupAppsMap();

        // Remove from old group(s)
        for (String group : gam.keySet()) {
            Objects.requireNonNull(gam.get(group)).remove(packageName);
        }

        // Add to new group
        gam.computeIfAbsent(to, k -> new HashSet<>());
        Objects.requireNonNull(SettingsManager.getGroupAppsMap().get(to)).add(packageName);

        SettingsManager.setGroupAppsMap(gam);
    }

    public void copyAppToGroup(String packageName, String to) {
        if (Settings.HIDDEN_GROUP.equals(to)) {
            moveToHiddenGroup(packageName);
            return;
        }
        ConcurrentHashMap<String, Set<String>> gam = SettingsManager.getGroupAppsMap();

        // Add to new group
        gam.computeIfAbsent(to, k -> new HashSet<>());
        Objects.requireNonNull(SettingsManager.getGroupAppsMap().get(to)).add(packageName);

        SettingsManager.setGroupAppsMap(gam);
    }

    private void moveToHiddenGroup(String packageName) {
        FolderManager.forgetApp(packageName);
        ConcurrentHashMap<String, Set<String>> gam = SettingsManager.getGroupAppsMap();

        // Remove from old group(s)
        for (String group : gam.keySet())
            Objects.requireNonNull(gam.get(group)).remove(packageName);

        Set<String> hg = SettingsManager.getGroupAppsMap().get(Settings.HIDDEN_GROUP);
        if (hg != null) hg.add(packageName);
    }

    
    public String getSelectionSignature() {
        final StringBuilder sb = new StringBuilder();
        for (String g : appGroups) if (selectedGroups.contains(g)) sb.append(g).append('\u0001');
        return sb.toString();
    }

    



    public boolean isPositionSelected(int position) {
        if (position < 0 || position >= appGroups.size()) return false;
        return selectedGroups.contains(appGroups.get(position));
    }

    private static int textColor(boolean selected) {
        final boolean dm = LauncherActivity.darkMode;
        if (selected) return dm ? 0xFFFFFFFF : 0xFF000000;
        return dm ? 0x99FFFFFF : 0x99000000;
    }

    private void setLook(int position, GroupViewHolder holder, boolean animateSelection) {
        final String group = appGroups.get(position);
        final boolean isSelected = selectedGroups.contains(group);
        final TextView textView = holder.textView;
        final View menu = holder.menu;

        
        
        holder.view.setBackgroundColor(Color.TRANSPARENT);

        if (holder.colorAnimator != null) holder.colorAnimator.cancel();
        if (holder.menuAnimator != null) holder.menuAnimator.cancel();

        final boolean wasSelected = previousSelection != null && previousSelection.contains(group);
        final boolean changed = animateSelection && previousSelection != null && wasSelected != isSelected;

        
        final int target = textColor(isSelected);
        if (changed) {
            textView.setTextColor(textColor(wasSelected));
            holder.colorAnimator = ObjectAnimator.ofArgb(textView, "textColor", textColor(wasSelected), target);
            holder.colorAnimator.setDuration(TEXT_ANIM_MS);
            holder.colorAnimator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
            holder.colorAnimator.start();
        } else {
            textView.setTextColor(target);
        }

        if (isSelected) {
            textView.setTypeface(textView.getTypeface(), Typeface.BOLD);
        } else {
            textView.setTypeface(Typeface.create(textView.getTypeface(), Typeface.NORMAL));
        }

        
        final boolean showMenu = isSelected && isEditMode && (position < getCount() - 2);
        menu.setAlpha(1f);
        if (showMenu) {
            menu.setVisibility(View.VISIBLE);
            if (changed) {
                menu.setAlpha(0f);
                holder.menuAnimator = ObjectAnimator.ofFloat(menu, View.ALPHA, 0f, 1f);
                holder.menuAnimator.setStartDelay(120);
                holder.menuAnimator.setDuration(TEXT_ANIM_MS);
                holder.menuAnimator.start();
            }
        } else {
            menu.setVisibility(View.GONE);
        }
    }
}