// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.*;

/** Immutable API snapshot. assignedTo is the current owner, not the rotation pool. */
final class TaskData {
    static final class Person {
        final int id;
        final String name, image;
        Person(int id, String name, String image) { this.id = id; this.name = name; this.image = image; }
    }
    static final class Task {
        final int id, owner;
        final String name;
        final Long due;
        Task(int id, int owner, String name, Long due) {
            this.id = id; this.owner = owner; this.name = name; this.due = due;
        }
    }
    final List<Person> people;
    final List<Task> tasks;
    final long fetchedAt;
    private final Map<Integer, Integer> counts = new HashMap<>();
    private final Map<Integer, String> names = new HashMap<>();
    TaskData(List<Person> people, List<Task> tasks) { this(people, tasks, System.currentTimeMillis()); }
    TaskData(List<Person> people, List<Task> tasks, long fetchedAt) {
        this.people = Collections.unmodifiableList(new ArrayList<>(people));
        this.tasks = Collections.unmodifiableList(new ArrayList<>(tasks));
        this.fetchedAt = fetchedAt;
        for (Person p : people) names.put(p.id, p.name);
        for (Task t : tasks) counts.put(t.owner, count(t.owner) + 1);
    }
    int count(int owner) { return owner == -1 ? tasks.size() : counts.getOrDefault(owner, 0); }
    String[] ownerIds() {
        String[] ids = new String[Math.min(people.size(), 200)];
        for (int i = 0; i < ids.length; i++) ids[i] = Integer.toString(people.get(i).id);
        return ids;
    }
    String[] ownerLabels() {
        String[] labels = new String[Math.min(people.size(), 200)];
        for (int i = 0; i < labels.length; i++) {
            Person p = people.get(i);
            String suffix = " (id: " + p.id + ")";
            labels[i] = p.name.substring(0, Math.min(p.name.length(), 80 - suffix.length())) + suffix;
        }
        return labels;
    }
    static JSONArray array(String body) throws Exception {
        Object value = new JSONTokener(body).nextValue();
        if (value instanceof JSONArray) return (JSONArray) value;
        if (value instanceof JSONObject && ((JSONObject) value).opt("res") instanceof JSONArray)
            return ((JSONObject) value).getJSONArray("res");
        // Go encodes a nil slice as null.
        if (value == JSONObject.NULL) return new JSONArray();
        throw new IllegalArgumentException("Unexpected Donetick response format");
    }
    static TaskData parse(String members, String chores) throws Exception {
        List<Person> people = new ArrayList<>();
        JSONArray users = array(members);
        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < users.length(); i++) {
            JSONObject u = users.getJSONObject(i);
            int id = u.optInt("userId", u.optInt("id", 0));
            if (id <= 0 || !u.optBoolean("isActive", true) || !ids.add(id)) continue;
            String name = u.optString("displayName", "").trim();
            if (name.isEmpty()) name = u.optString("username", "User " + id);
            people.add(new Person(id, name, u.optString("image", "")));
        }
        people.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        List<Task> tasks = new ArrayList<>();
        JSONArray list = array(chores);
        for (int i = 0; i < list.length(); i++) {
            JSONObject c = list.getJSONObject(i);
            if (!c.optBoolean("isActive", true) || c.optBoolean("isCompleted", false)
                    || c.optBoolean("isArchived", false) || c.optInt("status", 0) == 3) continue;
            int owner = c.optInt("assignedTo", 0);
            tasks.add(new Task(c.getInt("id"), owner, c.optString("name", "Untitled task"),
                    parseDue(c.optString("nextDueDate", ""))));
            if (owner > 0 && ids.add(owner)) people.add(new Person(owner, "User " + owner, ""));
        }
        tasks.sort((a, b) -> {
            int order = Long.compare(a.due == null ? Long.MAX_VALUE : a.due,
                                     b.due == null ? Long.MAX_VALUE : b.due);
            if (order == 0) order = a.name.compareToIgnoreCase(b.name);
            return order == 0 ? Integer.compare(a.id, b.id) : order;
        });
        return new TaskData(people, tasks);
    }
    static Long parseDue(String value) {
        if (value == null || value.isEmpty() || "null".equals(value)) return null;
        // RFC3339 nanoseconds from Go, reduced to Java's millisecond precision.
        java.util.regex.Matcher fraction = java.util.regex.Pattern.compile("\\.(\\d+)").matcher(value);
        if (fraction.find()) {
            String millis = (fraction.group(1) + "000").substring(0, 3);
            value = value.substring(0, fraction.start()) + "." + millis + value.substring(fraction.end());
        }
        for (String pattern : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd"}) {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            format.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date date = format.parse(value, position);
            if (date != null && position.getIndex() == value.length()) return date.getTime();
        }
        return null;
    }
    List<Task> filtered(int owner) {
        List<Task> result = new ArrayList<>();
        for (Task t : tasks) if (owner == -1 || t.owner == owner) result.add(t);
        return result;
    }
    String ownerName(int owner) {
        return names.getOrDefault(owner, "Unassigned");
    }
}
