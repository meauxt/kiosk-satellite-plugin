// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.util.Locale;

/** Board wording, kept free of Android so it is covered by the JVM tests. */
final class Format {
    private Format() {}

    static final String OVERDUE = "Overdue";
    static final String LOADING = "Loading tasks…", REFRESHING = "Refreshing tasks…";

    /**
     * Whether a status is work in progress rather than something the user has to fix. Everything else — a missing
     * token, a bad URL, a failed fetch, an unconfirmed action — is an error the board states plainly and offers to retry.
     */
    static boolean isProgress(String status) {
        return status.isEmpty() || LOADING.equals(status) || REFRESHING.equals(status);
    }

    /** "Mo’s", avoiding a doubled s for names that already end in one. */
    static String possessive(String name) {
        if (name == null || name.isEmpty()) return "";
        char last = name.charAt(name.length() - 1);
        return name + (last == 's' || last == 'S' ? "’" : "’s");
    }

    /** The header's one-line answer to "whose tasks am I looking at". */
    static String filterTitle(int selected, String name) {
        if (selected == -1) return "Everyone’s tasks";
        if (selected == 0) return "Unassigned tasks";
        return possessive(name) + " tasks";
    }

    /** "12 tasks · 3 overdue", the counts a glance should land on. */
    static String counts(int total, int overdue) {
        String text = total + (total == 1 ? " task" : " tasks");
        return overdue > 0 ? text + " · " + overdue + " overdue" : text;
    }

    /** How late a task is, at the coarsest useful unit. Empty when it is not overdue. */
    static String lateFor(Long due, long now) {
        if (due == null || due >= now) return "";
        long minutes = (now - due) / 60000L;
        if (minutes < 1) return "Just now";
        if (minutes < 60) return minutes + " min late";
        long hours = minutes / 60;
        if (hours < 24) return hours + (hours == 1 ? " hour late" : " hours late");
        long days = hours / 24;
        if (days < 7) return days + (days == 1 ? " day late" : " days late");
        long weeks = days / 7;
        return weeks + (weeks == 1 ? " week late" : " weeks late");
    }

    /** The empty state's heading and detail, for a filter that has nothing left to do. */
    static String emptyTitle(int selected) { return selected == -1 ? "All clear" : "Nothing to do"; }

    static String emptyDetail(int selected, String name) {
        if (selected == -1) return "No incomplete tasks for anyone in this circle.";
        if (selected == 0) return "Every task has an owner.";
        return possessive(name) + " list is empty.";
    }

    /** Accessible label for a people-rail chip. */
    static String chipDescription(String name, int count, boolean active) {
        return name + ", " + count + (count == 1 ? " task" : " tasks") + (active ? ", showing" : "");
    }

    /** Short initial for an avatar fallback, respecting surrogate pairs. */
    static String initial(String name) {
        if (name == null || name.isEmpty()) return "?";
        return name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault());
    }
}
