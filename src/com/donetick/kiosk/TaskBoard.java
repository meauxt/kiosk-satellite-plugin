// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.function.IntConsumer;
import me.jxl.kiosk.plugins.KsTheme;

/** Native, theme-aware board: a horizontally scrolling people rail over a due-date agenda. */
final class TaskBoard extends LinearLayout {
    private KsTheme theme;
    private TaskData data;
    private String status = "Loading tasks…";
    private Map<String, Bitmap> photos = Collections.emptyMap();
    private int selected;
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
    private ListView taskList;
    private TaskAdapter adapter;
    private TextView notice, summary, switchMessage;
    private FrameLayout switchAvatar;
    private LinearLayout switchBar, successBar;
    private TextView successHeading, successMessage;
    private String successTitle = "", successTask = "";
    private final Runnable hideSuccess = () -> {
        successTitle = ""; successTask = ""; renderFeedback();
    };
    private int promptOwner;
    private String promptPerson = "", promptName = "";
    private Runnable promptYes;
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
        taskList.setPadding(0, 0, 0, px(cards * 112));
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
    void switchPrompt(String person, String name, int owner, Runnable yes) {
        promptYes = yes;
        if (promptPerson.equals(person) && promptName.equals(name) && promptOwner == owner) return;
        promptPerson = person; promptName = name; promptOwner = owner;
        renderPrompt();
    }
    private void renderPrompt() {
        boolean visible = !promptPerson.isEmpty();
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
        renderChips(); // Photo downloads never invalidate the task list.
        if (!promptPerson.isEmpty()) renderPrompt();
    }
    void update(TaskData data, String status, Map<String, Bitmap> photos, int selected) {
        boolean unchanged = this.data == data && this.status.equals(status) && this.selected == selected;
        this.selected = selected;
        this.data = data; this.status = status; this.photos = photos;
        if (selected > 0 && data != null) {
            boolean exists = false;
            for (TaskData.Person p : data.people) if (p.id == selected) exists = true;
            if (!exists) { this.selected = -1; selection.accept(-1); }
        }
        if (unchanged) updatePhotos(photos); else render();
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
        summary = text("", 12, 400, "onSurfaceVariant");
        summary.setMaxLines(2); summary.setEllipsize(TextUtils.TruncateAt.END);
        if (compact) title.addView(summary);
        header.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        if (!compact) {
            summary.setGravity(Gravity.END); summary.setPadding(0, 0, px(16), 0);
            header.addView(summary, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        header.addView(button("Refresh", refresh), new LayoutParams(LayoutParams.WRAP_CONTENT, px(48)));
        TextView closeButton = button("Close", close);
        LayoutParams closeParams = new LayoutParams(LayoutParams.WRAP_CONTENT, px(48));
        closeParams.leftMargin = px(8); header.addView(closeButton, closeParams);
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        HorizontalScrollView rail = new HorizontalScrollView(getContext());
        rail.setHorizontalScrollBarEnabled(false); rail.setFillViewport(true);
        chips = line(HORIZONTAL); chips.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        chips.setPadding(0, px(compact ? 6 : 12), 0, px(compact ? 6 : 8)); rail.addView(chips);
        // On phones these controls scroll with the agenda, leaving only the toolbar fixed.
        LinearLayout agendaHeader = compact ? line(VERTICAL) : this;
        agendaHeader.addView(rail, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        notice = text(status, 14, 400, "onSurfaceVariant");
        notice.setPadding(px(14), px(compact ? 6 : 12), px(14), px(compact ? 6 : 12)); agendaHeader.addView(notice);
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
        switchBar = line(HORIZONTAL); switchBar.setGravity(Gravity.CENTER_VERTICAL);
        switchBar.setPadding(px(10), px(12), px(14), px(12));
        switchBar.setBackground(background(theme.color("surfaceContainerHigh"), 36, true));
        switchBar.setElevation(px(8));
        switchAvatar = new FrameLayout(getContext());
        switchAvatar.setPadding(px(3), px(3), px(3), px(3));
        switchBar.addView(switchAvatar, new LayoutParams(px(56), px(56)));
        LinearLayout identity = line(VERTICAL);
        identity.setPadding(px(12), 0, px(12), 0);
        switchMessage = text("", 20, 600, "onSurface");
        switchMessage.setSingleLine(true); switchMessage.setEllipsize(TextUtils.TruncateAt.END);
        switchMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        identity.addView(switchMessage);
        identity.addView(text("Switch tasks?", 13, 400, "onSurfaceVariant"));
        switchBar.addView(identity, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        switchBar.addView(button("Switch", true, () -> { if (promptYes != null) promptYes.run(); }));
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
        chips.removeAllViews();
        chip(-1, "All", "", data == null ? 0 : data.count(-1));
        if (data != null) {
            for (TaskData.Person person : data.people)
                chip(person.id, person.name, person.image, data.count(person.id));
            if (data.count(0) > 0) chip(0, "Unassigned", "", data.count(0));
        }
    }
    private void render() {
        renderChips();
        notice.setVisibility(status.isEmpty() ? GONE : VISIBLE);
        notice.setText(status + (data != null && !status.isEmpty() ? " Showing last successful update." : ""));
        notice.setBackground(background(theme.color("surfaceContainerHigh"), 14, false));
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
    private void chip(int id, String name, String image, int count) {
        boolean active = selected == id;
        LinearLayout chip = line(HORIZONTAL); chip.setGravity(Gravity.CENTER_VERTICAL);
        int color = id == -1 ? theme.color("primary") : tint(id);
        // Keep person tints, but make selection explicit rather than relying on color alone.
        float fill = theme.isDark() ? (active ? .38f : .22f) : (active ? .30f : .17f);
        GradientDrawable pill = background(blend(theme.color("surface"), color, fill), 32, false);
        if (active) pill.setStroke(px(2), theme.color("primary"));
        chip.setBackground(pill);
        chip.setPadding(px(8), px(compact ? 6 : 8), px(compact ? 12 : 22), px(compact ? 6 : 8));
        Bitmap bitmap = photos.get(image);
        View avatar;
        if (bitmap != null) {
            ImageView picture = new ImageView(getContext()); picture.setImageBitmap(bitmap);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP); avatar = picture;
        } else {
            TextView initial = text(id == -1 ? "☷" : name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault()), 20, 600, "onSurface");
            initial.setGravity(Gravity.CENTER);
            initial.setTextColor(Color.WHITE); avatar = initial;
        }
        avatar.setBackground(background(blend(Color.BLACK, color, .62f), 100, false));
        avatar.setClipToOutline(true);
        chip.addView(avatar, new LayoutParams(px(compact ? 32 : 44), px(compact ? 32 : 44)));
        TextView label = text(name, compact ? 15 : 18, active ? 600 : 500, "onSurface");
        label.setSingleLine(true); label.setIncludeFontPadding(false);
        label.setPadding(px(compact ? 8 : 14), 0, 0, 0); chip.addView(label);
        TextView total = text(String.valueOf(count), 13, 400, "onSurfaceVariant");
        total.setSingleLine(true); total.setIncludeFontPadding(false);
        total.setPadding(px(10), 0, 0, 0); chip.addView(total);
        TextView check = text("✓", compact ? 16 : 20, 600, "primary");
        check.setGravity(Gravity.CENTER); check.setIncludeFontPadding(false);
        check.setVisibility(active ? VISIBLE : INVISIBLE);
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams checkParams = new LayoutParams(px(20), LayoutParams.WRAP_CONTENT);
        checkParams.leftMargin = px(6); chip.addView(check, checkParams);
        chip.setContentDescription(name + ", " + count + " tasks" + (active ? ", selected" : ""));
        chip.setSelected(active); chip.setFocusable(true);
        chip.setOnClickListener(v -> { selected = id; selection.accept(id); render(); });
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, px(compact ? 48 : 60));
        // No outer inset: the first chip lines up with the toolbar and task cards.
        params.leftMargin = chips.getChildCount() == 0 ? 0 : px(12);
        chips.addView(chip, params);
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
        if (data == null) {
            summary.setText("No tasks loaded");
            summary.setContentDescription("Connect your Donetick account in Plugin Manager settings.");
        } else {
            List<TaskData.Task> tasks = data.filtered(selected);
            summary.setText(tasks.size() + (tasks.size() == 1 ? " task" : " tasks")
                + "\nUpdated " + adapter.time.format(new Date(data.fetchedAt)));
            summary.setContentDescription(summary.getText()
                + (selected <= 0 ? ". Select a person to complete or skip tasks." : ""));
            if (tasks.isEmpty()) items.add("All clear!\nNo incomplete tasks" + (selected == -1 ? "." : " for this user."));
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
    /** Native ListView recycling: only visible rows allocate views and format dates. */
    private final class TaskAdapter extends BaseAdapter {
        List<Object> items = Collections.emptyList();
        long now, today, tomorrow, dayAfter;
        final DateFormat date = DateFormat.getDateInstance(DateFormat.MEDIUM);
        final DateFormat time = DateFormat.getTimeInstance(DateFormat.SHORT);
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return getItem(position) instanceof TaskData.Task ? 1 : 0; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return getItem(position) instanceof AgendaGroups.Section; }
        @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
            Object item = getItem(position);
            if (!(item instanceof TaskData.Task)) {
                TextView heading = recycled == null ? text("", 14, 600, "onSurfaceVariant") : (TextView) recycled;
                boolean empty = item instanceof String;
                AgendaGroups.Section section = empty ? null : (AgendaGroups.Section) item;
                String label = empty ? (String) item : section.name;
                boolean folded = !empty && collapsed.contains(label);
                theme.styleText(heading, empty ? 22 : 14, empty ? 500 : 600,
                    label.equals("Overdue") ? "error" : "onSurfaceVariant");
                heading.setText(empty ? label : (folded ? "▸  " : "▾  ") + label + " · " + section.tasks.size());
                heading.setContentDescription(empty ? label : label + ", " + section.tasks.size()
                    + " tasks, " + (folded ? "collapsed. Tap to expand" : "expanded. Tap to collapse"));
                heading.setGravity(empty ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
                heading.setMinHeight(px(48));
                heading.setPadding(px(empty ? 16 : 4), px(empty ? 64 : 8), 0, px(empty ? 64 : 8));
                return heading;
            }
            TaskRow row = recycled == null ? new TaskRow() : (TaskRow) recycled;
            TaskData.Task task = (TaskData.Task) item;
            row.name.setText(task.name);
            int color = task.owner > 0 ? tint(task.owner) : theme.color("outline");
            row.card.setBackground(background(blend(theme.color("surface"), color, theme.isDark() ? .18f : .16f), 22, false));
            row.stripe.setBackground(background(color, 4, false));
            String due = "No due date";
            if (task.due != null) {
                due = task.due >= today && task.due < tomorrow ? "Today"
                    : task.due >= tomorrow && task.due < dayAfter ? "Tomorrow" : date.format(new Date(task.due));
                due += " · " + time.format(new Date(task.due));
            }
            row.when.setText(data.ownerName(task.owner) + " · " + due);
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
