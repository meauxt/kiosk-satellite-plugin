// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** One bounded, private snapshot. No token is stored; a credential digest isolates accounts. */
final class TaskCache {
    private static final int LIMIT = 8 * 1024 * 1024;
    private final File file;
    private final String identity;
    TaskCache(String directory, String address, String token) throws Exception {
        file = new File(directory, "tasks-v1.json");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(
            (address + "\n" + token.trim()).getBytes(StandardCharsets.UTF_8));
        StringBuilder key = new StringBuilder();
        for (byte b : digest) key.append(String.format(Locale.ROOT, "%02x", b & 255));
        identity = key.toString();
    }
    TaskData load() {
        synchronized (TaskCache.class) {
            try {
                if (!file.isFile()) return null;
                if (file.length() > LIMIT) throw new IOException("Cache too large");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = new FileInputStream(file)) {
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (bytes.size() + count > LIMIT) throw new IOException("Cache too large");
                        bytes.write(buffer, 0, count);
                    }
                }
                JSONObject root = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                if (!identity.equals(root.getString("identity"))) throw new IOException("Different account");
                List<TaskData.Person> people = new ArrayList<>();
                List<TaskData.Task> tasks = new ArrayList<>();
                JSONArray users = root.getJSONArray("people"), chores = root.getJSONArray("tasks");
                for (int i = 0; i < users.length(); i++) {
                    JSONObject p = users.getJSONObject(i);
                    people.add(new TaskData.Person(p.getInt("id"), p.getString("name"), p.getString("image")));
                }
                for (int i = 0; i < chores.length(); i++) {
                    JSONObject t = chores.getJSONObject(i);
                    tasks.add(new TaskData.Task(t.getInt("id"), t.getInt("owner"), t.getString("name"),
                        t.isNull("due") ? null : t.getLong("due")));
                }
                return new TaskData(people, tasks, root.getLong("fetchedAt"));
            } catch (Exception ignored) {
                file.delete(); // Corrupt or another account: never display it.
                return null;
            }
        }
    }
    void save(TaskData data) {
        synchronized (TaskCache.class) {
            File temp = new File(file.getParentFile(), file.getName() + ".tmp");
            try {
                JSONArray people = new JSONArray(), tasks = new JSONArray();
                for (TaskData.Person p : data.people) people.put(new JSONObject()
                    .put("id", p.id).put("name", p.name).put("image", p.image));
                for (TaskData.Task t : data.tasks) tasks.put(new JSONObject().put("id", t.id)
                    .put("owner", t.owner).put("name", t.name).put("due", t.due == null ? JSONObject.NULL : t.due));
                byte[] bytes = new JSONObject().put("identity", identity).put("fetchedAt", data.fetchedAt)
                    .put("people", people).put("tasks", tasks).toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > LIMIT) return;
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(bytes); out.getFD().sync();
                }
                if (!temp.renameTo(file)) throw new IOException("Cache replacement failed");
            } catch (Exception ignored) { /* Caching must never prevent live updates. */ }
            finally { temp.delete(); }
        }
    }
}
