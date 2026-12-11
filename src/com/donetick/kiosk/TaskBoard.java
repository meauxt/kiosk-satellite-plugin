// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.function.IntConsumer;
import me.jxl.kiosk.plugins.KsTheme;

/** Native, theme-aware board: a horizontally scrolling people rail over a due-date agenda. */
final class TaskBoard extends LinearLayout {
    private KsTheme theme;
    private TaskData data;
    private String status = Format.LOADING;
    private Map<String, Bitmap> photos = Collections.emptyMap();
    private int selected;
    private boolean automatic, busy;
    private final IntConsumer selection;
    interface TaskAction { void run(TaskData.Task task, int owner, boolean skip); }
    private final TaskAction action;
    private boolean actionBusy;
    private int activeTask = -1;
    private boolean activeSkip;
    private final Set<String> collapsed = new HashSet<>();
    private LinearLayout jumps;
    private HorizontalScrollView jumpRail;
    private final Runnable refresh, close;
    private boolean compact;
    private LinearLayout chips;
    private HorizontalScrollView chipRail;
    private final List<Chip> chipViews = new ArrayList<>();
    private List<String> chipKeys = Collections.emptyList();
    private int shownSelection = Integer.MIN_VALUE;
    private ListView taskList;
    private TaskAdapter adapter;
    private TextView notice, summary, switchMessage, filterText, badge;
    private LinearLayout noticeCard;
    private Button refreshButton, retryButton;
    private View countdown;
    private ValueAnimator promptTimer;
    private FrameLayout switchAvatar;
    private LinearLayout switchBar, successBar;
    private TextView successHeading, successMessage;
    private String successTitle = "", successTask = "";
    private final Runnable hideSuccess = () -> {
        successTitle = ""; successTask = ""; renderFeedback();
    };
    private int promptOwner;
    private String promptPerson = "", promptName = "";
    private long promptRemaining;
    private Runnable promptYes, promptNo;
    private final Runnable clock = new Runnable() {
        @Override public void run() { renderRows(); postDelayed(this, 60000); }
    };
    TaskBoard(Context context, KsTheme theme, int selected, IntConsumer selection, Runnable refresh, Runnable close, TaskAction action) {
        super(context);
        this.theme = theme; this.selected = selected;
        this.selection = selection; this.refresh = refresh; this.close = close; this.action = action;
        build();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(clock, 60000); }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(clock); removeCallbacks(hideSuccess);
        successTitle = ""; successTask = ""; renderFeedback();
        stopCountdown();
        super.onDetachedFromWindow();
    }
    void actionSucceeded(String task, boolean skip) {
        successTitle = skip ? "Task skipped" : "Task completed";
        successTask = task;
        removeCallbacks(hideSuccess);
        renderFeedback();
        postDelayed(hideSuccess, 5000);
    }
    private void renderFeedback() {
        if (successBar == null) return;
        boolean visible = !successTitle.isEmpty();
        successBar.setVisibility(visible ? VISIBLE : GONE);
        successHeading.setText(successTitle); successMessage.setText(successTask);
        int cards = (visible ? 1 : 0) + (promptPerson.isEmpty() ? 0 : 1);
        taskList.setPadding(0, 0, 0, px(cards * 124));
    }
    void restyle(KsTheme theme) { this.theme = theme; build(); render(); }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // Use the actual overlay space and host UI scale, not physical screen inches.
        boolean next = (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                && MeasureSpec.getSize(widthSpec) < px(600))
            || (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED
                && MeasureSpec.getSize(heightSpec) < px(480));
        if (next != compact) {
            compact = next;
            build(); render();
        }
        super.onMeasure(widthSpec, heightSpec);
    }
    /** The pending confirmation, with the time left so the card can show the window closing. */
    void switchPrompt(String person, String name, int owner, long remainingMillis, Runnable yes, Runnable no) {
        promptYes = yes; promptNo = no;
        promptRemaining = remainingMillis;
        if (promptPerson.equals(person) && promptName.equals(name) && promptOwner == owner) return;
        promptPerson = person; promptName = name; promptOwner = owner;
        renderPrompt();
        // Only a new candidate slides the card in and restarts its window; a refresh must not.
        if (!promptPerson.isEmpty()) animatePrompt();
    }
    /** Slide the card up and run its countdown down, so the five-second window is visible. */
    private void animatePrompt() {
        switchBar.animate().cancel();
        switchBar.setAlpha(0f); switchBar.setTranslationY(px(16));
        switchBar.animate().alpha(1f).translationY(0f).setDuration(220)
            .setInterpolator(new DecelerateInterpolator()).start();
        countdown.setPivotX(0f);
        countdown.setScaleX(1f);
        promptTimer = ValueAnimator.ofFloat(1f, 0f);
        promptTimer.setDuration(Math.max(1, promptRemaining));
        promptTimer.setInterpolator(new LinearInterpolator());
        promptTimer.addUpdateListener(a -> countdown.setScaleX((Float) a.getAnimatedValue()));
        promptTimer.start();
    }
    private void stopCountdown() {
        if (promptTimer != null) { promptTimer.cancel(); promptTimer = null; }
    }
    private void renderPrompt() {
        boolean visible = !promptPerson.isEmpty();
        if (!visible) stopCountdown();
        switchBar.setVisibility(visible ? VISIBLE : GONE);
        // Let the final task scroll clear of the floating feedback cards.
        renderFeedback();
        switchMessage.setText(visible ? promptName : "");
        switchBar.setContentDescription(visible ? promptName + " recognized. Switch to their tasks?" : "");
        switchAvatar.removeAllViews();
        if (!visible) return;
        String image = "";
        if (data != null) for (TaskData.Person person : data.people)
            if (person.id == promptOwner) { image = person.image; break; }
        switchAvatar.setBackground(background(tint(promptOwner), 100, false));
        Bitmap bitmap = photos.get(image);
        View avatar;
        if (bitmap != null) {
            ImageView picture = new ImageView(getContext()); picture.setImageBitmap(bitmap);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP); avatar = picture;
        } else {
            TextView initial = text(promptName.isEmpty() ? "?" : promptName.substring(0,
                promptName.offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault()), 22, 600, "onSurface");
            initial.setGravity(Gravity.CENTER); avatar = initial;
        }
        avatar.setBackground(background(theme.color("surfaceContainerHigh"), 100, false));
        avatar.setClipToOutline(true);
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        switchAvatar.addView(avatar, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
    void updatePhotos(Map<String, Bitmap> photos) {
        this.photos = photos;
        // Photo downloads never invalidate the task list, and never rebuild the rail.
        for (Chip chip : chipViews) chip.applyPhoto();
        if (!promptPerson.isEmpty()) renderPrompt();
    }
    void update(TaskData data, String status, Map<String, Bitmap> photos, int selected, boolean automatic, boolean busy) {
        boolean unchanged = this.data == data && this.status.equals(status) && this.selected == selected
            && this.automatic == automatic && this.busy == busy;
        boolean switched = this.selected != selected && this.data != null;
        this.selected = selected; this.automatic = automatic; this.busy = busy;
        this.data = data; this.status = status; this.photos = photos;
        if (selected > 0 && data != null) {
            boolean exists = false;
            for (TaskData.Person p : data.people) if (p.id == selected) exists = true;
            if (!exists) { this.selected = -1; selection.accept(-1); }
        }
        if (unchanged) updatePhotos(photos);
        else {
            render();
            // A recognized switch changes the list under the user's eyes; fade it the way a tap does.
            if (switched) fadeList();
        }
    }
    /** A short cross-fade so a changed filter reads as a new list, not a redraw. */
    private void fadeList() {
        taskList.animate().cancel();
        taskList.setAlpha(0f);
        taskList.animate().alpha(1f).setDuration(190).setInterpolator(new DecelerateInterpolator()).start();
    }
    void actionBusy(boolean busy, int taskId, boolean skip) {
        actionBusy = busy; activeTask = taskId; activeSkip = skip; renderRows();
    }
    private void confirm(TaskData.Task task, boolean skip) {
        if (actionBusy || selected <= 0 || data == null) return;
        final int actor = selected;
        new android.app.AlertDialog.Builder(getContext())
            .setTitle((skip ? "Skip" : "Complete") + " task?")
            .setMessage(task.name + "\nAs " + data.ownerName(actor))
            .setNegativeButton("Cancel", null)
            .setPositiveButton(skip ? "Skip" : "Complete", (dialog, which) -> {
                if (!actionBusy && selected == actor) action.run(task, actor, skip);
            }).show();
    }
    private int px(float value) { return theme.px(value); }
    private LinearLayout line(int orientation) {
        LinearLayout layout = new LinearLayout(getContext()); layout.setOrientation(orientation); return layout;
    }
    private TextView text(String value, float size, int weight, String role) {
        TextView view = new TextView(getContext()); view.setText(value); theme.styleText(view, size, weight, role); return view;
    }
    private GradientDrawable background(int color, float radius, boolean border) {
        GradientDrawable shape = new GradientDrawable(); shape.setColor(color); shape.setCornerRadius(px(radius));
        if (border) shape.setStroke(px(1), theme.color("outlineVariant")); return shape;
    }
    private Button button(String title, Runnable action) {
        return button(title, false, action);
    }
    private Button button(String title, boolean filled, Runnable action) {
        Button button = new Button(getContext());
        theme.stylePill(button, filled);
        button.setText(title); button.setSingleLine(true); button.setIncludeFontPadding(false);
        button.setMinHeight(px(48)); button.setMinimumHeight(px(48));
        button.setPadding(px(16), 0, px(16), 0);
        if (!filled) {
            GradientDrawable shape = background(Color.TRANSPARENT, 24, true);
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(
                blend(theme.color("surface"), theme.color("primary"), .18f)), shape,
                background(Color.WHITE, 24, false)));
        }
        button.setOnClickListener(v -> action.run()); return button;
    }
    private void build() {
        removeAllViews(); setOrientation(VERTICAL);
        setBackgroundColor(theme.color("surface"));
        setPadding(px(compact ? 12 : 20), px(compact ? 4 : 16), px(compact ? 12 : 20), px(compact ? 4 : 12));
        LinearLayout header = line(HORIZONTAL); header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout title = line(VERTICAL);
        title.addView(text("Donetick", compact ? 20 : 26, 600, "onSurface"));
        // The active filter, named in words rather than left to the chip tint alone.
        LinearLayout filterLine = line(HORIZONTAL); filterLine.setGravity(Gravity.CENTER_VERTICAL);
        filterText = text("", compact ? 14 : 16, 600, "onSurface");
        filterText.setSingleLine(true); filterText.setEllipsize(TextUtils.TruncateAt.END);
        filterText.setIncludeFontPadding(false);
        filterLine.addView(filterText);
        badge = text("Recognized", 11, 600, "primary");
        badge.setIncludeFontPadding(false);
        badge.setLetterSpacing(.04f);
        badge.setPadding(px(9), px(3), px(9), px(3));
        badge.setBackground(background(blend(theme.color("surface"), theme.color("primary"), theme.isDark() ? .30f : .20f), 100, false));
        badge.setVisibility(GONE);
        LayoutParams badgeParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = px(8); filterLine.addView(badge, badgeParams);
        summary = text("", 12, 400, "onSurfaceVariant");
        summary.setMaxLines(2); summary.setEllipsize(TextUtils.TruncateAt.END);
        if (compact) {
            title.addView(filterLine);
            title.addView(summary);
        } else {
            filterLine.setPadding(0, px(3), 0, 0);
            title.addView(filterLine);
        }
        header.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        if (!compact) {
            summary.setGravity(Gravity.END); summary.setPadding(0, 0, px(16), 0);
            header.addView(summary, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        refreshButton = button("Refresh", refresh);
        // Room for "Refreshing…" too, so the toolbar does not shift when a fetch starts.
        refreshButton.setMinWidth(px(132)); refreshButton.setMinimumWidth(px(132));
        header.addView(refreshButton, new LayoutParams(LayoutParams.WRAP_CONTENT, px(48)));
        TextView closeButton = button("Close", close);
        LayoutParams closeParams = new LayoutParams(LayoutParams.WRAP_CONTENT, px(48));
        closeParams.leftMargin = px(8); header.addView(closeButton, closeParams);
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        chipRail = new HorizontalScrollView(getContext());
        chipRail.setHorizontalScrollBarEnabled(false); chipRail.setFillViewport(true);
        chipRail.setClipToPadding(false);
        // A theme or layout change rebuilds every view, so the rail's reuse bookkeeping starts over with it.
        chipViews.clear(); chipKeys = Collections.emptyList();
        chips = line(HORIZONTAL); chips.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        chips.setPadding(0, px(compact ? 8 : 14), 0, px(compact ? 8 : 12)); chipRail.addView(chips);
        // On phones these controls scroll with the agenda, leaving only the toolbar fixed.
        LinearLayout agendaHeader = compact ? line(VERTICAL) : this;
        agendaHeader.addView(chipRail, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        // A failure states itself and offers the way out, instead of reading like another loading line.
        noticeCard = line(HORIZONTAL); noticeCard.setGravity(Gravity.CENTER_VERTICAL);
        noticeCard.setPadding(px(14), px(compact ? 8 : 10), px(10), px(compact ? 8 : 10));
        notice = text(status, 14, 400, "onSurfaceVariant");
        noticeCard.addView(notice, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        retryButton = button("Retry", refresh);
        noticeCard.addView(retryButton, new LayoutParams(LayoutParams.WRAP_CONTENT, px(48)));
        LayoutParams noticeParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        noticeParams.bottomMargin = px(8);
        agendaHeader.addView(noticeCard, noticeParams);
        jumpRail = new HorizontalScrollView(getContext());
        jumpRail.setHorizontalScrollBarEnabled(false);
        jumps = line(HORIZONTAL); jumps.setPadding(0, px(4), 0, px(4)); jumpRail.addView(jumps);
        addView(jumpRail, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        taskList = new ListView(getContext());
        taskList.setDivider(null); taskList.setDividerHeight(0);
        taskList.setCacheColorHint(Color.TRANSPARENT);
        if (compact) taskList.addHeaderView(agendaHeader, null, false);
        adapter = new TaskAdapter(); taskList.setAdapter(adapter);
        taskList.setOnItemClickListener((parent, view, position, id) -> {
            int index = position - taskList.getHeaderViewsCount();
            if (index < 0 || index >= adapter.items.size()) return;
            Object item = adapter.items.get(index);
            if (item instanceof AgendaGroups.Section) {
                String name = ((AgendaGroups.Section) item).name;
                if (!collapsed.add(name)) collapsed.remove(name);
                renderRows();
                taskList.setSelectionFromTop(position, 0);
            }
        });
        FrameLayout agenda = new FrameLayout(getContext());
        agenda.addView(taskList, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(agenda, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        // Plugin-owned recognition card, floating bottom-left like the host's face toast.
        switchBar = line(VERTICAL);
        switchBar.setPadding(px(10), px(12), px(14), px(10));
        switchBar.setBackground(background(theme.color("surfaceContainerHigh"), 36, true));
        switchBar.setElevation(px(8));
        LinearLayout switchRow = line(HORIZONTAL); switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchBar.addView(switchRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        switchAvatar = new FrameLayout(getContext());
        switchAvatar.setPadding(px(3), px(3), px(3), px(3));
        switchRow.addView(switchAvatar, new LayoutParams(px(56), px(56)));
        LinearLayout identity = line(VERTICAL);
        identity.setPadding(px(12), 0, px(12), 0);
        switchMessage = text("", 20, 600, "onSurface");
        switchMessage.setSingleLine(true); switchMessage.setEllipsize(TextUtils.TruncateAt.END);
        switchMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        identity.addView(switchMessage);
        identity.addView(text("Switch tasks?", 13, 400, "onSurfaceVariant"));
        switchRow.addView(identity, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button decline = button("Not now", () -> { if (promptNo != null) promptNo.run(); });
        switchRow.addView(decline, new LayoutParams(LayoutParams.WRAP_CONTENT, px(48)));
        Button accept = button("Switch", true, () -> { if (promptYes != null) promptYes.run(); });
        LayoutParams acceptParams = new LayoutParams(LayoutParams.WRAP_CONTENT, px(48));
        acceptParams.leftMargin = px(8); switchRow.addView(accept, acceptParams);
        // The window the confirmation is valid for, drawn running out rather than expiring invisibly.
        countdown = new View(getContext());
        countdown.setBackground(background(theme.color("primary"), 2, false));
        countdown.setPivotX(0f);
        LayoutParams countdownParams = new LayoutParams(LayoutParams.MATCH_PARENT, px(3));
        countdownParams.topMargin = px(10);
        countdownParams.leftMargin = px(4); countdownParams.rightMargin = px(4);
        switchBar.addView(countdown, countdownParams);
        LinearLayout feedback = line(VERTICAL);
        successBar = line(HORIZONTAL); successBar.setGravity(Gravity.CENTER_VERTICAL);
        successBar.setPadding(px(14), px(12), px(18), px(12));
        successBar.setBackground(background(theme.color("surfaceContainerHigh"), 36, true));
        successBar.setElevation(px(8));
        TextView check = text("✓", 24, 600, "onPrimary");
        check.setGravity(Gravity.CENTER);
        check.setBackground(background(theme.color("primary"), 100, false));
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        successBar.addView(check, new LayoutParams(px(48), px(48)));
        LinearLayout message = line(VERTICAL); message.setPadding(px(12), 0, 0, 0);
        successHeading = text("", 18, 600, "onSurface"); message.addView(successHeading);
        successMessage = text("", 14, 400, "onSurfaceVariant");
        successMessage.setMaxLines(2); successMessage.setEllipsize(TextUtils.TruncateAt.END);
        message.addView(successMessage);
        successBar.addView(message, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        successBar.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams successParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        successParams.bottomMargin = px(8); feedback.addView(successBar, successParams);
        feedback.addView(switchBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams promptParams = new FrameLayout.LayoutParams(
            compact ? LayoutParams.MATCH_PARENT : px(420), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        promptParams.setMargins(px(4), px(8), px(4), px(12));
        agenda.addView(feedback, promptParams);
        renderPrompt();
    }
    private void renderChips() {
        List<String> keys = chipKeys();
        boolean rebuild = !keys.equals(chipKeys);
        if (rebuild) {
            chipKeys = keys;
            chips.removeAllViews(); chipViews.clear();
            addChip(-1, "Everyone", "");
            if (data != null) {
                for (TaskData.Person person : data.people) addChip(person.id, person.name, person.image);
                if (data.count(0) > 0) addChip(0, "Unassigned", "");
            }
        }
        // Only a real change moves or animates the rail: a background refresh must not scroll or bounce it.
        boolean changed = selected != shownSelection || rebuild;
        shownSelection = selected;
        // Restyling in place keeps the rail from flashing and holds its scroll position on every tap.
        for (Chip chip : chipViews) chip.apply(chip.id == selected, !changed || rebuild);
        if (changed) revealSelectedChip();
    }
    /** Who the rail shows. Only a change here rebuilds it; counts and selection restyle in place. */
    private List<String> chipKeys() {
        List<String> keys = new ArrayList<>();
        keys.add("-1");
        if (data != null) {
            for (TaskData.Person person : data.people) keys.add(person.id + "|" + person.name + "|" + person.image);
            if (data.count(0) > 0) keys.add("0");
        }
        return keys;
    }
    private void addChip(int id, String name, String image) {
        Chip chip = new Chip(id, name, image);
        chipViews.add(chip);
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, px(compact ? 48 : 64));
        // No outer inset: the first chip lines up with the toolbar and task cards.
        params.leftMargin = chips.getChildCount() == 0 ? 0 : px(12);
        chips.addView(chip, params);
    }
    /** An automatic selection is often off-screen, so bring the active chip into view. */
    private void revealSelectedChip() {
        for (Chip chip : chipViews) {
            if (chip.id != selected) continue;
            chipRail.post(() -> {
                int target = chip.getLeft() - Math.max(0, (chipRail.getWidth() - chip.getWidth()) / 2);
                if (Math.abs(chipRail.getScrollX() - target) > px(4)) chipRail.smoothScrollTo(Math.max(0, target), 0);
            });
            return;
        }
    }
    private int chipColor(int id) {
        return id == -1 ? theme.color("primary") : id == 0 ? theme.color("outline") : tint(id);
    }
    /** A background that answers a touch the way the host's own surfaces do. */
    private Drawable pressable(Drawable content, float radius, int tint) {
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(56, Color.red(tint), Color.green(tint),
            Color.blue(tint))), content, background(Color.WHITE, radius, false));
    }
    private void render() {
        renderChips();
        boolean failed = !Format.isProgress(status);
        noticeCard.setVisibility(status.isEmpty() ? GONE : VISIBLE);
        notice.setText(status + (data != null && !status.isEmpty() ? " Showing last successful update." : ""));
        theme.styleText(notice, 14, 400, failed ? "error" : "onSurfaceVariant");
        GradientDrawable card = background(failed
            ? blend(theme.color("surface"), theme.color("error"), theme.isDark() ? .20f : .10f)
            : theme.color("surfaceContainerHigh"), 14, false);
        card.setStroke(Math.max(1, px(1)), failed
            ? blend(theme.color("surface"), theme.color("error"), .35f) : theme.color("outlineVariant"));
        noticeCard.setBackground(card);
        retryButton.setVisibility(failed ? VISIBLE : GONE);
        refreshButton.setText(busy ? "Refreshing…" : "Refresh");
        refreshButton.setEnabled(!busy);
        refreshButton.setAlpha(busy ? .7f : 1f);
        renderRows();
        renderPrompt();
    }
    private int tint(int id) {
        int[] colors = {0xff81b3e8, 0xffb69adf, 0xff7cc7ad, 0xffe4ae77, 0xffdf91aa, 0xff83c5d3};
        return colors[Math.floorMod(id, colors.length)];
    }
    private int blend(int base, int overlay, float amount) {
        return Color.rgb((int) (Color.red(base) * (1 - amount) + Color.red(overlay) * amount),
            (int) (Color.green(base) * (1 - amount) + Color.green(overlay) * amount),
            (int) (Color.blue(base) * (1 - amount) + Color.blue(overlay) * amount));
    }
    /** A people-rail chip that owns its views, so selection restyles instead of rebuilding the rail. */
    private final class Chip extends LinearLayout {
        final int id;
        private final String name, image;
        private final TextView label, total, check;
        private final ImageView picture;
        private final TextView initial;
        Chip(int id, String name, String image) {
            super(TaskBoard.this.getContext());
            this.id = id; this.name = name; this.image = image;
            setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL);
            int size = px(compact ? 32 : 44);
            FrameLayout avatar = new FrameLayout(getContext());
            picture = new ImageView(getContext());
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            initial = text("", compact ? 16 : 20, 600, "onSurface");
            initial.setGravity(Gravity.CENTER);
            initial.setTextColor(Color.WHITE);
            avatar.addView(picture, new FrameLayout.LayoutParams(size, size));
            avatar.addView(initial, new FrameLayout.LayoutParams(size, size));
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(avatar, new LayoutParams(size, size));
            label = text(name, compact ? 15 : 18, 500, "onSurface");
            label.setSingleLine(true); label.setIncludeFontPadding(false);
            label.setPadding(px(compact ? 8 : 14), 0, 0, 0); addView(label);
            total = text("", 12, 600, "onSurfaceVariant");
            total.setGravity(Gravity.CENTER); total.setIncludeFontPadding(false);
            total.setMinWidth(px(24)); total.setPadding(px(7), 0, px(7), 0);
            LayoutParams totalParams = new LayoutParams(LayoutParams.WRAP_CONTENT, px(22));
            totalParams.leftMargin = px(8); addView(total, totalParams);
            check = text("✓", compact ? 16 : 20, 600, "primary");
            check.setGravity(Gravity.CENTER); check.setIncludeFontPadding(false);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams checkParams = new LayoutParams(px(20), LayoutParams.WRAP_CONTENT);
            checkParams.leftMargin = px(6); addView(check, checkParams);
            setPadding(px(8), px(compact ? 6 : 8), px(compact ? 10 : 12), px(compact ? 6 : 8));
            setFocusable(true);
            setOnClickListener(v -> {
                if (selected == id) { revealSelectedChip(); return; }
                selected = id;
                selection.accept(id);
                automatic = false;
                render();
                fadeList();
            });
            applyPhoto();
        }
        void applyPhoto() {
            Bitmap bitmap = image.isEmpty() ? null : photos.get(image);
            picture.setImageBitmap(bitmap);
            picture.setVisibility(bitmap == null ? GONE : VISIBLE);
            initial.setVisibility(bitmap == null ? VISIBLE : GONE);
            initial.setText(id == -1 ? "☷" : id == 0 ? "?" : Format.initial(name));
            GradientDrawable disc = background(blend(Color.BLACK, chipColor(id), .62f), 100, false);
            picture.setBackground(disc);
            picture.setClipToOutline(true);
            initial.setBackground(background(blend(Color.BLACK, chipColor(id), .62f), 100, false));
        }
        void apply(boolean active, boolean quiet) {
            int color = chipColor(id);
            int surface = theme.color("surface");
            // Active reads as a filled, outlined, raised, checked pill: never a tint shift alone.
            float fill = theme.isDark() ? (active ? .46f : .14f) : (active ? .34f : .10f);
            GradientDrawable pill = background(blend(surface, color, fill), 32, false);
            pill.setStroke(Math.max(1, px(active ? 2 : 1)), active
                ? blend(surface, color, theme.isDark() ? .95f : .80f) : theme.color("outlineVariant"));
            setBackground(pressable(pill, 32, color));
            setElevation(active ? px(5) : 0);
            setTranslationZ(active ? px(1) : 0);
            theme.styleText(label, compact ? 15 : 18, active ? 700 : 500, active ? "onSurface" : "onSurfaceVariant");
            int count = data == null ? 0 : data.count(id);
            total.setText(String.valueOf(count));
            // Padding stays put between states so selecting a chip never nudges its neighbours along the rail.
            total.setBackground(active ? background(blend(surface, color, theme.isDark() ? .80f : .62f), 100, false) : null);
            theme.styleText(total, 12, 600, active ? "onSurface" : "onSurfaceVariant");
            if (active) total.setTextColor(theme.isDark() ? Color.BLACK : Color.WHITE);
            check.setVisibility(active ? VISIBLE : INVISIBLE);
            initial.setAlpha(active ? 1f : .85f);
            setContentDescription(Format.chipDescription(name, count, active));
            setSelected(active);
            if (active && !quiet) {
                // A small settle on the chip that just took over, so an automatic switch is felt.
                setScaleX(.94f); setScaleY(.94f);
                animate().cancel();
                animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
            }
        }
    }
    private void renderRows() {
        if (adapter == null) return;
        List<Object> items = new ArrayList<>();
        adapter.now = System.currentTimeMillis();
        Calendar day = Calendar.getInstance(); day.setTimeInMillis(adapter.now);
        day.set(Calendar.HOUR_OF_DAY, 0); day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0); day.set(Calendar.MILLISECOND, 0);
        adapter.today = day.getTimeInMillis();
        day.add(Calendar.DAY_OF_YEAR, 1); adapter.tomorrow = day.getTimeInMillis();
        day.add(Calendar.DAY_OF_YEAR, 1); adapter.dayAfter = day.getTimeInMillis();
        adapter.date.setTimeZone(TimeZone.getDefault()); adapter.time.setTimeZone(TimeZone.getDefault());
        List<AgendaGroups.Section> sections = Collections.emptyList();
        String name = data == null ? "" : data.ownerName(selected);
        filterText.setText(data == null ? "Donetick tasks" : Format.filterTitle(selected, name));
        badge.setVisibility(automatic && selected > 0 ? VISIBLE : GONE);
        if (data == null) {
            // Placeholder rows while the first snapshot loads; a failure leaves the notice to speak for itself.
            boolean loading = Format.isProgress(status);
            summary.setText(loading ? "Loading your circle…" : "No tasks loaded");
            summary.setContentDescription(loading ? "Loading your circle…"
                : "Connect your Donetick account in Plugin Manager settings.");
            if (loading) for (int i = 0; i < 5; i++) items.add(SKELETON);
        } else {
            List<TaskData.Task> tasks = data.filtered(selected);
            int overdue = 0;
            for (TaskData.Task task : tasks) if (task.due != null && task.due < adapter.now) overdue++;
            summary.setText(Format.counts(tasks.size(), overdue)
                + "\nUpdated " + adapter.time.format(new Date(data.fetchedAt)));
            summary.setContentDescription(summary.getText()
                + (selected <= 0 ? ". Select a person to complete or skip tasks." : ""));
            if (tasks.isEmpty()) items.add(new Empty(Format.emptyTitle(selected), Format.emptyDetail(selected, name)));
            sections = AgendaGroups.build(tasks, adapter.now, adapter.tomorrow, adapter.dayAfter);
            for (AgendaGroups.Section section : sections) {
                items.add(section);
                if (!collapsed.contains(section.name)) items.addAll(section.tasks);
            }
        }
        adapter.items = items;
        adapter.notifyDataSetChanged();
        renderJumps(sections);
    }
    private void renderJumps(List<AgendaGroups.Section> sections) {
        jumps.removeAllViews(); jumpRail.setVisibility(sections.isEmpty() ? GONE : VISIBLE);
        for (AgendaGroups.Section section : sections) {
            Button jump = button(section.name + " " + section.tasks.size(), () -> {
                collapsed.remove(section.name); renderRows();
                for (int i = 0; i < adapter.items.size(); i++) {
                    Object item = adapter.items.get(i);
                    if (item instanceof AgendaGroups.Section && ((AgendaGroups.Section) item).name.equals(section.name)) {
                        taskList.setSelectionFromTop(i + taskList.getHeaderViewsCount(), 0); break;
                    }
                }
            });
            jump.setContentDescription("Jump to " + section.name + ", " + section.tasks.size() + " tasks");
            LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, px(48));
            params.rightMargin = px(8); jumps.addView(jump, params);
        }
    }
    private static final Object SKELETON = new Object();
    private static final class Empty {
        final String title, detail;
        Empty(String title, String detail) { this.title = title; this.detail = detail; }
    }

    /** Centered mark, heading and detail: an answer, not a blank list. */
    private final class EmptyView extends LinearLayout {
        private final TextView mark, title, detail;
        EmptyView() {
            super(TaskBoard.this.getContext());
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setPadding(px(24), px(compact ? 32 : 56), px(24), px(compact ? 28 : 48));
            mark = text("✓", 30, 600, "primary");
            mark.setGravity(Gravity.CENTER);
            mark.setIncludeFontPadding(false);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams markParams = new LayoutParams(px(72), px(72));
            markParams.bottomMargin = px(18);
            addView(mark, markParams);
            title = text("", 22, 600, "onSurface");
            title.setGravity(Gravity.CENTER);
            addView(title);
            detail = text("", 14, 400, "onSurfaceVariant");
            detail.setGravity(Gravity.CENTER);
            detail.setPadding(0, px(8), 0, 0);
            addView(detail);
        }
        void bind(Empty empty) {
            mark.setBackground(background(blend(theme.color("surface"), theme.color("primary"),
                theme.isDark() ? .26f : .16f), 100, false));
            theme.styleText(mark, 30, 600, "primary");
            theme.styleText(title, 22, 600, "onSurface");
            theme.styleText(detail, 14, 400, "onSurfaceVariant");
            title.setText(empty.title);
            detail.setText(empty.detail);
            setContentDescription(empty.title + ". " + empty.detail);
        }
    }

    /** Row-shaped placeholders that breathe while the first snapshot loads. */
    private final class SkeletonRow extends FrameLayout {
        private final LinearLayout card;
        private final View title, meta, right;
        private ValueAnimator pulse;
        SkeletonRow() {
            super(TaskBoard.this.getContext());
            setPadding(0, 0, 0, px(8));
            card = line(HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(px(compact ? 12 : 16), px(18), px(compact ? 12 : 16), px(18));
            card.setBackground(background(theme.color("surfaceContainerHigh"), 22, true));
            int bar = placeholder();
            View dot = new View(getContext());
            dot.setBackground(background(bar, 100, false));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(px(28), px(28));
            dotParams.rightMargin = px(12);
            card.addView(dot, dotParams);
            LinearLayout stack = line(VERTICAL);
            title = new View(getContext());
            title.setBackground(background(bar, 6, false));
            stack.addView(title, new LinearLayout.LayoutParams(px(compact ? 140 : 180), px(14)));
            meta = new View(getContext());
            meta.setBackground(background(bar, 6, false));
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(px(96), px(10));
            metaParams.topMargin = px(8);
            stack.addView(meta, metaParams);
            card.addView(stack, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            right = new View(getContext());
            right.setBackground(background(bar, 6, false));
            card.addView(right, new LinearLayout.LayoutParams(px(64), px(12)));
            addView(card, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        /** Host themes differ in which container roles they publish, so fall back to the outline. */
        private int placeholder() {
            try { return theme.color("surfaceContainerHighest"); }
            catch (RuntimeException ignored) { return theme.color("outlineVariant"); }
        }
        void start(int position) {
            card.setAlpha(1f - Math.min(.5f, position * .12f));
            if (pulse != null) return;
            pulse = ValueAnimator.ofFloat(.45f, 1f);
            pulse.setDuration(900);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.addUpdateListener(a -> {
                float value = (Float) a.getAnimatedValue();
                title.setAlpha(value); meta.setAlpha(value); right.setAlpha(value);
            });
            pulse.start();
        }
        @Override protected void onDetachedFromWindow() {
            if (pulse != null) { pulse.cancel(); pulse = null; }
            super.onDetachedFromWindow();
        }
    }

    /** Native ListView recycling: only visible rows allocate views and format dates. */
    private final class TaskAdapter extends BaseAdapter {
        List<Object> items = Collections.emptyList();
        long now, today, tomorrow, dayAfter;
        final DateFormat date = DateFormat.getDateInstance(DateFormat.MEDIUM);
        final DateFormat time = DateFormat.getTimeInstance(DateFormat.SHORT);
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 4; }
        @Override public int getItemViewType(int position) {
            Object item = getItem(position);
            if (item instanceof TaskData.Task) return 1;
            if (item == SKELETON) return 2;
            return item instanceof Empty ? 3 : 0;
        }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return getItem(position) instanceof AgendaGroups.Section; }
        @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
            Object item = getItem(position);
            if (item == SKELETON) {
                SkeletonRow row = recycled instanceof SkeletonRow ? (SkeletonRow) recycled : new SkeletonRow();
                row.start(position);
                return row;
            }
            if (item instanceof Empty) {
                EmptyView view = recycled instanceof EmptyView ? (EmptyView) recycled : new EmptyView();
                view.bind((Empty) item);
                return view;
            }
            if (!(item instanceof TaskData.Task)) {
                TextView heading = recycled instanceof TextView ? (TextView) recycled : text("", 14, 600, "onSurfaceVariant");
                AgendaGroups.Section section = (AgendaGroups.Section) item;
                String label = section.name;
                boolean folded = collapsed.contains(label);
                theme.styleText(heading, 13, 700, Format.OVERDUE.equals(label) ? "error" : "onSurfaceVariant");
                heading.setLetterSpacing(.06f);
                heading.setText((folded ? "▸  " : "▾  ") + label.toUpperCase(Locale.getDefault())
                    + "  ·  " + section.tasks.size());
                heading.setContentDescription(label + ", " + section.tasks.size()
                    + " tasks, " + (folded ? "collapsed. Tap to expand" : "expanded. Tap to collapse"));
                heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                heading.setMinHeight(px(48));
                heading.setPadding(px(4), px(8), 0, px(8));
                return heading;
            }
            TaskRow row = recycled instanceof TaskRow ? (TaskRow) recycled : new TaskRow();
            TaskData.Task task = (TaskData.Task) item;
            row.name.setText(task.name);
            boolean late = task.due != null && task.due < now;
            int color = task.owner > 0 ? tint(task.owner) : theme.color("outline");
            // An overdue row carries an error wash, so the red is not only in its date.
            GradientDrawable card = background(late
                ? blend(theme.color("surface"), theme.color("error"), theme.isDark() ? .20f : .11f)
                : blend(theme.color("surface"), color, theme.isDark() ? .18f : .16f), 22, false);
            if (late) card.setStroke(Math.max(1, px(1)), blend(theme.color("surface"), theme.color("error"), .35f));
            row.card.setBackground(card);
            row.stripe.setBackground(background(late ? theme.color("error") : color, 4, false));
            String due = "No due date";
            if (task.due != null) {
                due = task.due >= today && task.due < tomorrow ? "Today"
                    : task.due >= tomorrow && task.due < dayAfter ? "Tomorrow" : date.format(new Date(task.due));
                due += " · " + time.format(new Date(task.due));
            }
            String lateness = Format.lateFor(task.due, now);
            row.when.setText(data.ownerName(task.owner) + " · " + due
                + (lateness.isEmpty() ? "" : " · " + lateness));
            row.complete.setOnClickListener(v -> confirm(task, false));
            row.skip.setOnClickListener(v -> confirm(task, true));
            boolean submitting = activeTask == task.id;
            row.complete.setText(submitting && !activeSkip ? "Completing…" : "Complete");
            row.skip.setText(submitting && activeSkip ? "Skipping…" : "Skip");
            row.setAccessibilityLiveRegion(submitting ? View.ACCESSIBILITY_LIVE_REGION_POLITE : View.ACCESSIBILITY_LIVE_REGION_NONE);
            for (TextView control : new TextView[]{row.complete, row.skip}) {
                control.setEnabled(selected > 0 && !actionBusy);
                control.setAlpha(control.isEnabled() || submitting ? 1f : .4f);
                control.setContentDescription(control.getText() + " " + task.name);
            }
            theme.styleText(row.when, 14, 400, task.due != null && task.due < now ? "error" : "onSurfaceVariant");
            return row;
        }
    }
    private final class TaskRow extends FrameLayout {
        final TextView name, when, complete, skip;
        final View stripe;
        final LinearLayout card;
        TaskRow() {
            super(TaskBoard.this.getContext());
            setPadding(0, 0, 0, px(8));
            LinearLayout row = line(HORIZONTAL); card = row; row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(compact ? 12 : 16), px(12), px(compact ? 12 : 16), px(12));
            row.setBackground(background(theme.color("surfaceContainerHigh"), 14, false));
            stripe = new View(getContext());
            LinearLayout.LayoutParams stripeParams = new LinearLayout.LayoutParams(px(4), px(36));
            stripeParams.rightMargin = px(12); row.addView(stripe, stripeParams);
            LinearLayout title = line(VERTICAL);
            name = text("", compact ? 18 : 20, 500, "onSurface");
            name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END); title.addView(name);
            row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            when = text("", 14, 400, "onSurfaceVariant");
            when.setGravity(Gravity.START);
            when.setPadding(0, px(4), 0, 0);
            title.addView(when);
            LinearLayout actions = line(HORIZONTAL); actions.setGravity(Gravity.CENTER_VERTICAL);
            complete = button("Complete", true, () -> {});
            actions.addView(complete, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(48)));
            skip = button("Skip", () -> {});
            LinearLayout.LayoutParams skipParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(48));
            skipParams.leftMargin = px(8); actions.addView(skip, skipParams);
            if (compact) {
                actions.setPadding(0, px(8), 0, 0);
                title.addView(actions);
            } else {
                LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                actionParams.leftMargin = px(16); row.addView(actions, actionParams);
            }
            addView(row, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        }
    }
}
