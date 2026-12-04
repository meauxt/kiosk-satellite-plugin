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
    private LinearLayout chips, rows;
    private TextView notice, summary;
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
    void update(TaskData data, String status, Map<String, Bitmap> photos, int selected) {
        this.selected = selected;
        this.data = data; this.status = status; this.photos = photos;
        if (selected > 0 && data != null) {
            boolean exists = false;
            for (TaskData.Person p : data.people) if (p.id == selected) exists = true;
            if (!exists) { this.selected = -1; selection.accept(-1); }
        }
        render();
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
        ScrollView scroll = new ScrollView(getContext()); scroll.setFillViewport(true);
        rows = line(VERTICAL); scroll.addView(rows);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }
    private void render() {
        chips.removeAllViews();
        chip(-1, "All", "", data == null ? 0 : data.tasks.size());
        if (data != null) {
            for (TaskData.Person person : data.people)
                chip(person.id, person.name, person.image, data.filtered(person.id).size());
            if (!data.filtered(0).isEmpty()) chip(0, "Unassigned", "", data.filtered(0).size());
        }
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
        chip.setBackground(background(active ? blend(theme.color("surface"), color, theme.isDark() ? .36f : .28f)
            : theme.color("surface"), 40, !active));
        chip.setPadding(px(8), px(8), px(18), px(8));
        Bitmap bitmap = photos.get(image);
        View avatar;
        if (bitmap != null) {
            ImageView picture = new ImageView(getContext()); picture.setImageBitmap(bitmap);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP); avatar = picture;
        } else {
            TextView initial = text(id == -1 ? "☷" : name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault()), 20, 600, "onSurface");
            initial.setGravity(Gravity.CENTER); avatar = initial;
        }
        avatar.setBackground(background(blend(theme.color("surface"), color, .4f), 100, false));
        avatar.setClipToOutline(true);
        chip.addView(avatar, new LayoutParams(px(44), px(44)));
        TextView label = text(name + "  " + count, 17, 500, active ? "onSurface" : "onSurfaceVariant");
        label.setPadding(px(10), 0, 0, 0); chip.addView(label);
        chip.setContentDescription(name + ", " + count + " tasks" + (active ? ", selected" : ""));
        chip.setSelected(active); chip.setFocusable(true);
        chip.setOnClickListener(v -> { selected = id; selection.accept(id); render(); });
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, px(64));
        params.setMargins(px(4), 0, px(4), 0); chips.addView(chip, params);
    }
    private static boolean sameDay(long a, long b) {
        Calendar x = Calendar.getInstance(), y = Calendar.getInstance(); x.setTimeInMillis(a); y.setTimeInMillis(b);
        return x.get(Calendar.ERA) == y.get(Calendar.ERA) && x.get(Calendar.YEAR) == y.get(Calendar.YEAR)
            && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR);
    }
    private void renderRows() {
        if (rows == null) return;
        rows.removeAllViews();
        if (data == null) { summary.setText("Connect your Donetick account in Plugin Manager settings."); return; }
        List<TaskData.Task> tasks = data.filtered(selected);
        summary.setText(tasks.size() + (tasks.size() == 1 ? " task" : " tasks") + " · Soonest due first · Updated "
            + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(data.fetchedAt)));
        if (tasks.isEmpty()) {
            TextView empty = text("All clear!\nNo incomplete tasks" + (selected == -1 ? "." : " for this user."), 22, 500, "onSurfaceVariant");
            empty.setGravity(Gravity.CENTER); empty.setPadding(px(16), px(64), px(16), px(64)); rows.addView(empty); return;
        }
        long now = System.currentTimeMillis();
        String previous = "";
        for (TaskData.Task task : tasks) {
            String group = task.due == null ? "No due date" : task.due < now ? "Overdue"
                : sameDay(task.due, now) ? "Today" : "Upcoming";
            if (!previous.equals(group)) {
                TextView heading = text(group, 14, 600, group.equals("Overdue") ? "error" : "onSurfaceVariant");
                heading.setPadding(px(4), px(16), 0, px(10)); rows.addView(heading); previous = group;
            }
            LinearLayout row = line(HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(18), px(16), px(18), px(16));
            row.setBackground(background(theme.color("surfaceContainerHigh"), 14, false));
            View stripe = new View(getContext());
            stripe.setBackground(background(task.owner > 0 ? tint(task.owner) : theme.color("outline"), 4, false));
            LayoutParams stripeParams = new LayoutParams(px(4), px(42)); stripeParams.rightMargin = px(16); row.addView(stripe, stripeParams);
            LinearLayout title = line(VERTICAL);
            title.addView(text(task.name, 20, 500, "onSurface"));
            TextView owner = text(data.ownerName(task.owner), 13, 400, "onSurfaceVariant");
            owner.setPadding(0, px(5), 0, 0); title.addView(owner);
            row.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            String due = "No due date";
            if (task.due != null) {
                Calendar tomorrow = Calendar.getInstance(); tomorrow.add(Calendar.DAY_OF_YEAR, 1);
                due = sameDay(task.due, now) ? "Today" : sameDay(task.due, tomorrow.getTimeInMillis()) ? "Tomorrow"
                    : DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(task.due));
                due += "\n" + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(task.due));
            }
            TextView when = text(due, 15, 500, group.equals("Overdue") ? "error" : "onSurfaceVariant");
            when.setGravity(Gravity.END); when.setPadding(px(12), 0, 0, 0);
            row.addView(when, new LayoutParams(px(140), LayoutParams.WRAP_CONTENT));
            LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            params.bottomMargin = px(8); rows.addView(row, params);
        }
    }
}
