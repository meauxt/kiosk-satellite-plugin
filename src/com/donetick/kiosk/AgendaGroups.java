// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.util.*;

/** Due-date buckets, using local-calendar boundaries supplied by the board. */
final class AgendaGroups {
    static final String[] NAMES = {"Overdue", "Today", "Tomorrow", "Later", "No due date"};
    static final class Section {
        final String name;
        final List<TaskData.Task> tasks = new ArrayList<>();
        Section(String name) { this.name = name; }
    }
    static List<Section> build(List<TaskData.Task> tasks, long now, long tomorrow, long dayAfter) {
        List<Section> sections = new ArrayList<>();
        for (String name : NAMES) sections.add(new Section(name));
        for (TaskData.Task task : tasks) {
            int index = task.due == null ? 4 : task.due < now ? 0 : task.due < tomorrow ? 1
                : task.due < dayAfter ? 2 : 3;
            sections.get(index).tasks.add(task);
        }
        sections.removeIf(section -> section.tasks.isEmpty());
        return sections;
    }
}
