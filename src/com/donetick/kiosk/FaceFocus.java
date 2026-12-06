// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.util.*;

/** Pure configuration and recognition policy; never receives camera data. */
final class FaceFocus {
    final boolean enabled;
    final long resetMillis;
    final Map<String, Integer> owners = new HashMap<>();

    FaceFocus(Map<String, Object> settings) {
        enabled = Boolean.TRUE.equals(settings.get("faceFocus"));
        Object delay = settings.get("faceResetSeconds");
        double seconds = delay instanceof Number ? ((Number) delay).doubleValue() : 30;
        resetMillis = (long) ((Double.isFinite(seconds) ? Math.max(5, Math.min(300, seconds)) : 30) * 1000);
        Object rows = settings.get("faceMappings");
        Set<String> duplicates = new HashSet<>();
        if (rows instanceof List) for (Object row : (List<?>) rows) {
            if (!(row instanceof Map)) continue;
            Map<?, ?> mapping = (Map<?, ?>) row;
            Object person = mapping.get("person"), owner = mapping.get("owner");
            if (!(person instanceof String) || !(owner instanceof String)) continue;
            String key = ((String) person).trim();
            if (!key.matches("person\\.[a-z0-9_]+")) continue;
            try {
                int id = Integer.parseInt(((String) owner).trim());
                if (id <= 0) continue;
                if (owners.containsKey(key)) duplicates.add(key);
                owners.put(key, id);
            } catch (NumberFormatException ignored) { }
        }
        for (String key : duplicates) owners.remove(key); // Ambiguous mappings never select a person.
    }

    String person(Map<String, Object> state) {
        if (!enabled || !Boolean.TRUE.equals(state.get("enabled")) || Boolean.FALSE.equals(state.get("present"))) return "";
        Object person = state.get("person");
        return person instanceof String ? (String) person : "";
    }
}
