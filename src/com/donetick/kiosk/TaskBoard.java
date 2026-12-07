// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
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
    private final Runnable refresh, close;
    private LinearLayout chips;
    private ListView taskList;
    private TaskAdapter adapter;
    private TextView notice, summary, switchMessage;
    private LinearLayout switchBar;
    private String promptPerson = "", promptName = "";
    private Runnable promptYes;
    private final Runnable clock = new Runnable() {
        @Override public void run() { renderRows(); postDelayed(this, 60000); }
    };
    TaskBoard(Context context, KsTheme theme, int selected, IntConsumer selection, Runnable refresh, Runnable close) {
        super(context);
        this.theme = theme; this.selected = selected;
        this.selection = selection; this.refresh = refresh; this.close = close;
        build();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(clock, 60000); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(clock); super.onDetachedFromWindow(); }
    void restyle(KsTheme theme) { this.theme = theme; build(); render(); }
    void switchPrompt(String person, String name, Runnable yes) {
        promptYes = yes;
        if (promptPerson.equals(person) && promptName.equals(name)) return;
        promptPerson = person; promptName = name;
        renderPrompt();
    }
    private void renderPrompt() {
        switchBar.setVisibility(promptPerson.isEmpty() ? GONE : VISIBLE);
        switchMessage.setText(promptPerson.isEmpty() ? "" : "Switch to " + promptName + "’s tasks?");
    }
    void updatePhotos(Map<String, Bitmap> photos) {
        this.photos = photos;
        renderChips(); // Photo downloads never invalidate the task list.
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
    private TextView button(String title, Runnable action) {
        TextView button = text(title, 15, 500, "primary");
        button.setGravity(Gravity.CENTER); button.setMinHeight(px(48));
        button.setPadding(px(16), 0, px(16), 0);
        button.setBackground(background(theme.color("surfaceContainerHigh"), 24, false));
        button.setOnClickListener(v -> action.run()); button.setFocusable(true); return button;
    }
    private void build() {
        removeAllViews(); setOrientation(VERTICAL);
        setBackgroundColor(theme.color("surface")); setPadding(px(20), px(16), px(20), px(12));
        LinearLayout header = line(HORIZONTAL); header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("Donetick", 26, 600, "onSurface"), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        header.addView(button("Refresh", refresh));
        TextView closeButton = button("Close", close);
        LayoutParams closeParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        closeParams.leftMargin = px(8); header.addView(closeButton, closeParams);
        addView(header);
        HorizontalScrollView rail = new HorizontalScrollView(getContext());
        rail.setHorizontalScrollBarEnabled(false); rail.setFillViewport(true);
        chips = line(HORIZONTAL); chips.setGravity(Gravity.CENTER);
        chips.setPadding(0, px(20), 0, px(20)); rail.addView(chips);
        addView(rail, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        notice = text(status, 14, 400, "onSurfaceVariant");
        notice.setPadding(px(14), px(12), px(14), px(12)); addView(notice);
        summary = text("", 13, 400, "onSurfaceVariant"); summary.setPadding(0, px(8), 0, px(12)); addView(summary);
        taskList = new ListView(getContext());
        taskList.setDivider(null); taskList.setDividerHeight(0);
        taskList.setCacheColorHint(Color.TRANSPARENT);
        adapter = new TaskAdapter(); taskList.setAdapter(adapter);
        addView(taskList, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        // The SDK has no stock snackbar API; use the host theme for an in-board bottom snackbar.
        switchBar = line(HORIZONTAL); switchBar.setGravity(Gravity.CENTER_VERTICAL);
        switchBar.setPadding(px(16), px(8), px(8), px(8));
        switchBar.setBackground(background(theme.color("surfaceContainerHigh"), 14, true));
        switchBar.setElevation(px(6));
        switchMessage = text("", 16, 500, "onSurface");
        switchMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        switchBar.addView(switchMessage, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        switchBar.addView(button("Yes", () -> { if (promptYes != null) promptYes.run(); }));
        LayoutParams promptParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        promptParams.topMargin = px(8); addView(switchBar, promptParams);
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
        // Like the host calendar, every person gets a softly filled pill, not an outline.
        float fill = theme.isDark() ? (active ? .38f : .22f) : (active ? .30f : .17f);
        GradientDrawable pill = background(blend(theme.color("surface"), color, fill), 32, false);
        if (active) pill.setStroke(px(1), blend(theme.color("surface"), color, .55f));
        chip.setBackground(pill);
        chip.setPadding(px(8), px(8), px(22), px(8));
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
        chip.addView(avatar, new LayoutParams(px(44), px(44)));
        TextView label = text(name, 18, 500, "onSurface");
        label.setSingleLine(true); label.setIncludeFontPadding(false);
        label.setPadding(px(14), 0, 0, 0); chip.addView(label);
        TextView total = text(String.valueOf(count), 13, 400, "onSurfaceVariant");
        total.setSingleLine(true); total.setIncludeFontPadding(false);
        total.setPadding(px(10), 0, 0, 0); chip.addView(total);
        chip.setContentDescription(name + ", " + count + " tasks" + (active ? ", selected" : ""));
        chip.setSelected(active); chip.setFocusable(true);
        chip.setOnClickListener(v -> { selected = id; selection.accept(id); render(); });
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, px(60));
        params.setMargins(px(6), 0, px(6), 0); chips.addView(chip, params);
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
        if (data == null) {
            summary.setText("Connect your Donetick account in Plugin Manager settings.");
        } else {
            List<TaskData.Task> tasks = data.filtered(selected);
            summary.setText(tasks.size() + (tasks.size() == 1 ? " task" : " tasks") + " · Soonest due first · Updated "
                + adapter.time.format(new Date(data.fetchedAt)));
            if (tasks.isEmpty()) items.add("All clear!\nNo incomplete tasks" + (selected == -1 ? "." : " for this user."));
            String previous = "";
            for (TaskData.Task task : tasks) {
                String group = task.due == null ? "No due date" : task.due < adapter.now ? "Overdue"
                    : task.due < adapter.tomorrow ? "Today" : "Upcoming";
                if (!previous.equals(group)) { items.add(group); previous = group; }
                items.add(task);
            }
        }
        adapter.items = items;
        adapter.notifyDataSetChanged();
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
        @Override public int getItemViewType(int position) { return getItem(position) instanceof String ? 0 : 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return false; }
        @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
            Object item = getItem(position);
            if (item instanceof String) {
                TextView heading = recycled == null ? text("", 14, 600, "onSurfaceVariant") : (TextView) recycled;
                String label = (String) item;
                boolean empty = label.startsWith("All clear!");
                theme.styleText(heading, empty ? 22 : 14, empty ? 500 : 600,
                    label.equals("Overdue") ? "error" : "onSurfaceVariant");
                heading.setText(label); heading.setGravity(empty ? Gravity.CENTER : Gravity.START);
                heading.setPadding(px(empty ? 16 : 4), px(empty ? 64 : 16), 0, px(empty ? 64 : 10));
                return heading;
            }
            TaskRow row = recycled == null ? new TaskRow() : (TaskRow) recycled;
            TaskData.Task task = (TaskData.Task) item;
            row.name.setText(task.name); row.owner.setText(data.ownerName(task.owner));
            row.stripe.setBackground(background(task.owner > 0 ? tint(task.owner) : theme.color("outline"), 4, false));
            String due = "No due date";
            if (task.due != null) {
                due = task.due >= today && task.due < tomorrow ? "Today"
                    : task.due >= tomorrow && task.due < dayAfter ? "Tomorrow" : date.format(new Date(task.due));
                due += "\n" + time.format(new Date(task.due));
            }
            row.when.setText(due);
            theme.styleText(row.when, 15, 500, task.due != null && task.due < now ? "error" : "onSurfaceVariant");
            return row;
        }
    }
    private final class TaskRow extends FrameLayout {
        final TextView name, owner, when;
        final View stripe;
        TaskRow() {
            super(TaskBoard.this.getContext());
            setPadding(0, 0, 0, px(8));
            LinearLayout row = line(HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(18), px(16), px(18), px(16));
            row.setBackground(background(theme.color("surfaceContainerHigh"), 14, false));
            stripe = new View(getContext());
            LinearLayout.LayoutParams stripeParams = new LinearLayout.LayoutParams(px(4), px(42));
            stripeParams.rightMargin = px(16); row.addView(stripe, stripeParams);
            LinearLayout title = line(VERTICAL);
            name = text("", 20, 500, "onSurface"); title.addView(name);
            owner = text("", 13, 400, "onSurfaceVariant");
            owner.setPadding(0, px(5), 0, 0); title.addView(owner);
            row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            when = text("", 15, 500, "onSurfaceVariant");
            when.setGravity(Gravity.END); when.setPadding(px(12), 0, 0, 0);
            row.addView(when, new LinearLayout.LayoutParams(px(140), LinearLayout.LayoutParams.WRAP_CONTENT));
            addView(row, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        }
    }
}
