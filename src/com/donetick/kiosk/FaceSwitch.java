// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.util.*;

/** Main-thread policy with an injected monotonic clock; no Android or camera dependency. */
final class FaceSwitch {
    static final long STABLE_MILLIS = 3000, PROMPT_MILLIS = 5000;
    private final FaceFocus focus;
    private final Map<String, Long> suppressed = new HashMap<>();
    private String person = "";
    private long since, resetAt = -1;
    private boolean automatic, manualHold;
    int selected = -1;
    String pending = "";
    long promptVersion;
    private long pendingUntil = -1;

    FaceSwitch(FaceFocus focus) { this.focus = focus; }

    void observe(String recognized, long now, boolean interactive) {
        String next = focus.enabled && focus.owners.containsKey(recognized) ? recognized : "";
        if (!next.equals(person)) {
            if (suppressed.containsKey(person)) suppressed.put(person, now);
            Long absentSince = suppressed.get(next);
            // Brief primary-person flicker must not re-arm a dismissed prompt.
            if (absentSince != null && absentSince >= 0 && now - absentSince >= STABLE_MILLIS)
                suppressed.remove(next);
            else if (absentSince != null) suppressed.put(next, -1L);
            person = next;
            since = now;
            clearPrompt();
            resetAt = person.isEmpty() && automatic ? now + focus.resetMillis : -1;
        }
        advance(now, interactive);
    }

    void advance(long now, boolean interactive) {
        if (!focus.enabled) return;
        if (!pending.isEmpty() && (!interactive || now >= pendingUntil)) clearPrompt();
        if (resetAt >= 0 && now >= resetAt) {
            resetAt = -1;
            if (automatic) { selected = -1; automatic = false; suppressed.clear(); }
        }
        Integer owner = focus.owners.get(person);
        if (owner == null || owner == selected || now - since < STABLE_MILLIS || suppressed.containsKey(person)) return;
        if (selected == -1 && !manualHold) {
            selected = owner;
            automatic = true;
        } else if (interactive) {
            pending = person;
            promptVersion++;
            pendingUntil = now + PROMPT_MILLIS;
            suppressed.put(person, -1L); // Expiration is a decline, never an automatic switch.
        }
    }

    void manual(int owner) {
        selected = owner;
        automatic = false;
        manualHold = true;
        resetAt = -1;
        clearPrompt();
        if (!person.isEmpty()) suppressed.put(person, -1L);
    }

    void confirm(String expected, long version, long now, boolean interactive) {
        advance(now, interactive);
        if (pending.isEmpty() || promptVersion != version || !pending.equals(expected) || !person.equals(expected)) return;
        Integer owner = focus.owners.get(expected);
        if (owner == null) return;
        selected = owner;
        automatic = true;
        manualHold = false;
        clearPrompt();
    }

    void dismiss() { clearPrompt(); }
    int pendingOwner() { return focus.owners.getOrDefault(pending, -1); }
    /** Whether the current selection came from recognition rather than a tap, for the board's badge. */
    boolean isAutomatic() { return automatic; }
    /** Milliseconds left on the confirmation window, for the board's countdown. 0 when nothing is pending. */
    long promptRemaining(long now) { return pending.isEmpty() ? 0 : Math.max(0, pendingUntil - now); }

    long nextDeadline(boolean interactive) {
        long deadline = resetAt >= 0 ? resetAt : Long.MAX_VALUE;
        if (!pending.isEmpty()) deadline = Math.min(deadline, pendingUntil);
        Integer owner = focus.owners.get(person);
        if (owner != null && owner != selected && !suppressed.containsKey(person)
                && (interactive || (selected == -1 && !manualHold)))
            deadline = Math.min(deadline, since + STABLE_MILLIS);
        return deadline;
    }

    private void clearPrompt() { pending = ""; pendingUntil = -1; }
}
