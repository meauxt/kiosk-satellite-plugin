// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.file.Files;

public final class DonetickTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void reply(HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) { out.write(bytes); }
    }
    private static void fails(Throwing action, String contains) throws Exception {
        try { action.run(); throw new AssertionError("Expected failure: " + contains); }
        catch (IOException error) { check(String.valueOf(error.getMessage()).contains(contains), "Unexpected error: " + error.getMessage()); }
    }
    private interface Throwing { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        model(); dates(); agendaGroups(); network(); faceFocus(); faceSwitch(); cache(); wording();
        System.out.println("Donetick: " + checks + " checks passed");
    }
    private static void agendaGroups() {
        long now = 100, tomorrow = 200, dayAfter = 300;
        List<TaskData.Task> tasks = Arrays.asList(
            new TaskData.Task(1, 1, "Late", 99L),
            new TaskData.Task(2, 1, "Now", 100L),
            new TaskData.Task(3, 1, "Tonight", 199L),
            new TaskData.Task(4, 1, "Tomorrow", 200L),
            new TaskData.Task(5, 1, "Tomorrow night", 299L),
            new TaskData.Task(6, 1, "Later", 300L),
            new TaskData.Task(7, 1, "Undated", null));
        List<AgendaGroups.Section> groups = AgendaGroups.build(tasks, now, tomorrow, dayAfter);
        check(groups.size() == 5, "Agenda has all five nonempty sections");
        for (int i = 0; i < groups.size(); i++)
            check(groups.get(i).name.equals(AgendaGroups.NAMES[i]), "Agenda sections follow due-date order");
        check(groups.get(0).tasks.get(0).id == 1, "Only times before now are overdue");
        check(groups.get(1).tasks.size() == 2 && groups.get(1).tasks.get(0).id == 2,
            "Now is today and task order is preserved");
        check(groups.get(2).tasks.size() == 2 && groups.get(2).tasks.get(0).id == 4,
            "Tomorrow starts at its local midnight boundary");
        check(groups.get(3).tasks.get(0).id == 6, "Later starts at day-after-tomorrow boundary");
        check(groups.get(4).tasks.get(0).id == 7, "Undated chores have their own section");
        check(AgendaGroups.build(Collections.emptyList(), now, tomorrow, dayAfter).isEmpty(),
            "Empty sections are omitted");
        check(AgendaGroups.build(Collections.singletonList(tasks.get(5)), now, tomorrow, dayAfter).size() == 1,
            "Filtered views contain only populated sections");
    }
    private static Map<String, Object> mapping(String person, String owner) {
        Map<String, Object> row = new HashMap<>();
        row.put("person", person); row.put("owner", owner);
        return row;
    }
    private static void faceFocus() {
        Map<String, Object> settings = new HashMap<>();
        FaceFocus off = new FaceFocus(settings);
        check(!off.enabled && off.resetMillis == 30000, "Face focus defaults off with 30s reset");
        Map<String, Object> state = new HashMap<>();
        state.put("enabled", true); state.put("person", "person.alex");
        check(off.person(state).isEmpty(), "Off ignores recognition");
        settings.put("faceFocus", true);
        settings.put("faceMappings", Arrays.asList(mapping("person.alex", "7"), mapping("person.sam", "8"),
            mapping("Alex", "9"), mapping("person.zero", "0"), mapping("person.bad", "oops"),
            mapping("person.huge", "2147483648"), "not a row"));
        FaceFocus focus = new FaceFocus(settings);
        check(focus.owners.size() == 2 && focus.owners.get("person.alex") == 7, "Only stable valid mappings");
        check(focus.person(state).equals("person.alex"), "Recognized stable person");
        state.put("present", false);
        check(focus.person(state).isEmpty(), "Absent ignores stale person");
        state.remove("present"); state.put("enabled", false);
        check(focus.person(state).isEmpty(), "Recognition disabled");
        state.put("enabled", true); state.put("person", 7);
        check(focus.person(state).isEmpty(), "Malformed person ignored");
        settings.put("faceMappings", Arrays.asList(mapping("person.alex", "7"), mapping("person.alex", "8")));
        check(new FaceFocus(settings).owners.isEmpty(), "Ambiguous mappings ignored");
        settings.put("faceResetSeconds", Double.NaN);
        check(new FaceFocus(settings).resetMillis == 30000, "Invalid timeout defaults");
        settings.put("faceResetSeconds", 1);
        check(new FaceFocus(settings).resetMillis == 5000, "Timeout minimum");
        settings.put("faceResetSeconds", 999);
        check(new FaceFocus(settings).resetMillis == 300000, "Timeout maximum");
    }
    private static FaceSwitch switchPolicy() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("faceFocus", true);
        settings.put("faceMappings", Arrays.asList(mapping("person.alex", "7"), mapping("person.sam", "8"), mapping("person.mo", "9")));
        return new FaceSwitch(new FaceFocus(settings));
    }
    private static void faceSwitch() {
        FaceSwitch policy = switchPolicy();
        policy.observe("person.alex", 0, true);
        check(policy.nextDeadline(true) == 3000, "Initial recognition schedules stability deadline");
        policy.advance(2999, true);
        check(policy.selected == -1, "Initial recognition does not select before three seconds");
        policy.advance(3000, true);
        check(policy.selected == 7 && policy.pending.isEmpty(), "Stable initial recognition selects automatically");
        check(policy.isAutomatic(), "Recognized selection is marked automatic for the board's badge");
        check(policy.promptRemaining(3000) == 0, "No countdown without a prompt");
        policy.observe("person.sam", 4000, true);
        policy.advance(6999, true);
        check(policy.selected == 7 && policy.pending.isEmpty(), "Passerby cannot replace active user immediately");
        policy.advance(7000, true);
        check(policy.selected == 7 && policy.pendingOwner() == 8, "Different stable user requires confirmation");
        check(policy.nextDeadline(true) == 12000, "Confirmation expires after five seconds");
        check(policy.promptRemaining(7000) == 5000, "Countdown starts at the full window");
        check(policy.promptRemaining(9500) == 2500, "Countdown runs down with the window");
        check(policy.promptRemaining(13000) == 0, "Countdown never goes negative");
        long firstPrompt = policy.promptVersion;
        policy.observe("person.sam", 8000, true);
        check(policy.nextDeadline(true) == 12000, "Repeated events do not extend prompt lifetime");
        policy.advance(12000, true);
        check(policy.pending.isEmpty() && policy.selected == 7, "Expiration dismisses without switching");
        policy.confirm("person.sam", firstPrompt, 12001, true);
        check(policy.selected == 7, "Late Yes is ignored");
        policy.observe("person.sam", 20000, true);
        check(policy.pending.isEmpty(), "Same person does not cause repeated prompts");
        policy.observe("person.alex", 21000, true);
        policy.observe("person.sam", 22000, true);
        policy.advance(25000, true);
        check(policy.pending.isEmpty(), "Brief primary-person flicker does not re-arm prompts");
        policy.observe("person.alex", 26000, true);
        policy.observe("person.sam", 30000, true);
        policy.advance(33000, true);
        check(policy.pendingOwner() == 8, "Leaving for three seconds and returning re-arms confirmation");
        policy.confirm("person.sam", firstPrompt, 33001, true);
        check(policy.selected == 7, "Stale Yes from an older prompt cannot accept a new prompt");
        policy.confirm("person.sam", policy.promptVersion, 33002, true);
        check(policy.selected == 8 && policy.pending.isEmpty(), "Explicit Yes switches to current candidate");
        policy.observe("person.alex", 45000, true);
        policy.advance(48000, true);
        check(policy.pendingOwner() == 7 && policy.selected == 8, "Switch after ten seconds still requires confirmation");
        long changedPrompt = policy.promptVersion;
        policy.observe("person.mo", 48001, true);
        check(policy.pending.isEmpty(), "Candidate change dismisses previous prompt immediately");
        policy.confirm("person.alex", changedPrompt, 48002, true);
        check(policy.selected == 8, "Yes cannot select someone who is no longer recognized");
        policy.advance(51001, true);
        check(policy.pendingOwner() == 9, "New candidate must pass its own stability delay");
        policy.observe("unknown", 52000, true);
        check(policy.pending.isEmpty() && policy.selected == 8, "Unknown face dismisses prompt without immediate selection reset");
        policy.advance(81999, true);
        check(policy.selected == 8, "Automatic selection survives departure grace period");
        policy.advance(82000, true);
        check(policy.selected == -1, "Automatic selection returns to All after departure delay");

        policy = switchPolicy();
        policy.observe("person.alex", 0, true);
        policy.observe("person.sam", 1000, true);
        policy.observe("person.alex", 2000, true);
        policy.advance(4999, true);
        check(policy.selected == -1, "Recognition flicker restarts initial dwell");
        policy.advance(5000, true);
        check(policy.selected == 7, "Only the stable candidate wins initial selection");
        policy.manual(0);
        policy.advance(6000, true);
        check(policy.selected == 0 && policy.pending.isEmpty(), "Manual Unassigned selection cancels automatic override");
        check(!policy.isAutomatic(), "A tapped filter is not badged as recognized");
        policy.observe("person.sam", 7000, true);
        policy.advance(10000, true);
        check(policy.pendingOwner() == 8 && policy.selected == 0, "Manual selection can only be replaced with confirmation");
        policy.manual(-1);
        check(policy.pending.isEmpty(), "Manual tap dismisses pending prompt");
        policy.advance(12000, true);
        check(policy.selected == -1 && policy.pending.isEmpty(), "Manual All is not treated as initial automatic selection");
        policy.observe("person.mo", 13000, true);
        policy.advance(16000, true);
        check(policy.pendingOwner() == 9 && policy.selected == -1, "Another person needs confirmation after manual All");
        policy.observe("", 17000, true);
        policy.advance(100000, true);
        check(policy.selected == -1 && policy.nextDeadline(true) == Long.MAX_VALUE, "Manual selection has no automatic reset timer");

        policy = switchPolicy();
        policy.observe("person.alex", 0, false);
        policy.advance(3000, false);
        check(policy.selected == 7, "Initial background recognition still prepares selection without opening board");
        policy.observe("person.sam", 4000, false);
        policy.advance(7000, false);
        check(policy.pending.isEmpty() && policy.selected == 7 && policy.nextDeadline(false) == Long.MAX_VALUE,
            "Hidden board neither prompts nor silently switches between users");
        policy.advance(8000, true);
        check(policy.pendingOwner() == 8, "Visible board can offer confirmation for stable candidate");
        long hiddenPrompt = policy.promptVersion;
        policy.advance(8001, false);
        policy.confirm("person.sam", hiddenPrompt, 8002, false);
        check(policy.pending.isEmpty() && policy.selected == 7, "Closing board cancels confirmation and rejects stale Yes");
        policy.advance(9000, true);
        check(policy.pending.isEmpty(), "Reopening board does not repeat a dismissed prompt");
        policy.observe("", 10000, true);
        policy.observe("person.alex", 11000, true);
        policy.advance(50000, true);
        check(policy.selected == 7, "Recognition recovery cancels pending departure reset");
        policy.observe("person.sam", 51000, true);
        policy.advance(54000, true);
        policy.dismiss();
        policy.advance(55000, true);
        check(policy.pending.isEmpty() && policy.selected == 7, "Explicit dismissal never switches or immediately re-prompts");

        FaceSwitch disabled = new FaceSwitch(new FaceFocus(Collections.emptyMap()));
        disabled.observe("person.alex", 0, true);
        disabled.advance(100000, true);
        check(disabled.selected == -1 && disabled.pending.isEmpty(), "Feature disabled has no recognition behavior");
    }
    private static void wording() {
        long hour = 3600000L, day = 24 * hour, now = 1700000000000L;
        check(Format.isProgress(""), "A cleared status is not an error");
        check(Format.isProgress(Format.LOADING) && Format.isProgress(Format.REFRESHING), "Loading states are progress");
        check(!Format.isProgress("Add your Donetick API token in plugin settings."), "Setup is something to fix");
        check(!Format.isProgress("Unable to load Donetick."), "A failed fetch is something to fix");
        check(!Format.isProgress("Unable to confirm task action. Refresh before trying again."), "A failed action offers Retry");

        check(Format.possessive("Mo").equals("Mo\u2019s"), "Possessive");
        check(Format.possessive("Chris").equals("Chris\u2019"), "No doubled s");
        check(Format.possessive("Lucas").equals("Lucas\u2019"), "Lowercase s");
        check(Format.possessive("").isEmpty(), "Empty name has no possessive");

        check(Format.filterTitle(-1, "").equals("Everyone\u2019s tasks"), "Everyone filter title");
        check(Format.filterTitle(0, "Unassigned").equals("Unassigned tasks"), "Unassigned filter title");
        check(Format.filterTitle(7, "Mo").equals("Mo\u2019s tasks"), "Person filter title");

        check(Format.counts(1, 0).equals("1 task"), "Singular task");
        check(Format.counts(12, 0).equals("12 tasks"), "Plural tasks");
        check(Format.counts(12, 3).equals("12 tasks \u00b7 3 overdue"), "Overdue count surfaced");
        check(Format.counts(0, 0).equals("0 tasks"), "Empty count");

        check(Format.lateFor(null, now).isEmpty(), "Undated is never late");
        check(Format.lateFor(now + 1, now).isEmpty(), "Future is never late");
        check(Format.lateFor(now - 30000, now).equals("Just now"), "Under a minute");
        check(Format.lateFor(now - 5 * 60000, now).equals("5 min late"), "Minutes");
        check(Format.lateFor(now - hour, now).equals("1 hour late"), "Singular hour");
        check(Format.lateFor(now - 5 * hour, now).equals("5 hours late"), "Plural hours");
        check(Format.lateFor(now - day, now).equals("1 day late"), "Singular day");
        check(Format.lateFor(now - 3 * day, now).equals("3 days late"), "Plural days");
        check(Format.lateFor(now - 7 * day, now).equals("1 week late"), "Singular week");
        check(Format.lateFor(now - 30 * day, now).equals("4 weeks late"), "Plural weeks");

        check(Format.emptyTitle(-1).equals("All clear"), "Empty title for everyone");
        check(Format.emptyTitle(7).equals("Nothing to do"), "Empty title for a person");
        check(Format.emptyDetail(7, "Mo").equals("Mo\u2019s list is empty."), "Empty detail names the person");
        check(Format.emptyDetail(0, "").equals("Every task has an owner."), "Empty detail for unassigned");

        check(Format.chipDescription("Mo", 1, true).equals("Mo, 1 task, showing"), "Active chip is announced");
        check(Format.chipDescription("Mo", 4, false).equals("Mo, 4 tasks"), "Inactive chip description");
        check(Format.initial("mo").equals("M"), "Initial is uppercase");
        check(Format.initial("\ud83d\ude00x").equals("\ud83d\ude00"), "Initial keeps a surrogate pair");
        check(Format.initial("").equals("?"), "Initial fallback");
    }
    private static void model() throws Exception {
        String members = "[{\"id\":99,\"userId\":7,\"displayName\":\"Alex\",\"image\":\"/photo.png\"},"
            + "{\"userId\":8,\"displayName\":\"\",\"username\":\"Sam\"},"
            + "{\"userId\":9,\"isActive\":false}, {\"userId\":7}]";
        String chores = "["
            + "{\"id\":1,\"name\":\"Undated\",\"assignedTo\":7},"
            + "{\"id\":2,\"name\":\"Future\",\"assignedTo\":8,\"assignees\":[{\"userId\":7}],\"nextDueDate\":\"2030-01-01T10:00:00Z\"},"
            + "{\"id\":3,\"name\":\"Overdue\",\"assignedTo\":7,\"nextDueDate\":\"2020-01-01T10:00:00Z\"},"
            + "{\"id\":4,\"isActive\":false}, {\"id\":5,\"isCompleted\":true},"
            + "{\"id\":6,\"isArchived\":true}, {\"id\":7,\"status\":3},"
            + "{\"id\":8,\"name\":\"Unassigned\",\"assignedTo\":null,\"nextDueDate\":null},"
            + "{\"id\":9,\"name\":\"Other owner\",\"assignedTo\":42,\"nextDueDate\":\"invalid\"}]";
        TaskData data = TaskData.parse(members, chores);
        check(data.people.size() == 3, "Inactive/duplicate people excluded, unknown owner retained");
        check(data.people.get(0).id == 7, "Membership ID is not user ID");
        check(data.people.get(1).name.equals("Sam"), "Username fallback");
        check(data.tasks.size() == 5, "Only incomplete, active, non-pending tasks");
        check(data.tasks.get(0).id == 3 && data.tasks.get(1).id == 2, "Due ascending, undated last");
        check(data.filtered(7).size() == 2, "Current owner, not assignee rotation pool");
        check(data.filtered(-1).size() == 5, "All filter");
        check(data.filtered(0).size() == 1, "Unassigned filter");
        check(data.ownerName(42).equals("User 42"), "Unknown user fallback");
        check(data.ownerName(0).equals("Unassigned"), "Unassigned label");
        check(TaskData.parse("{\"res\":" + members + "}", "{\"res\":[]}").tasks.isEmpty(), "Wrapped responses");
        check(TaskData.parse("null", "null").tasks.isEmpty(), "Go nil slices");
        check(TaskData.parse("[]", "[]").people.isEmpty(), "Empty account");
        boolean failed = false;
        try { TaskData.parse("{}", "[]"); } catch (Exception expected) { failed = true; }
        check(failed, "Unexpected format is an error, not an empty list");
    }
    private static void cache() throws Exception {
        File directory = Files.createTempDirectory("donetick-cache-test").toFile();
        File snapshot = new File(directory, "tasks-v1.json");
        try {
            TaskCache cache = new TaskCache(directory.toString(), "https://example.com/", "secret-a");
            check(cache.load() == null, "Missing cache is safe");
            TaskData data = TaskData.parse("[{\"userId\":1,\"displayName\":\"Mo\",\"image\":\"/avatar\"}]",
                "[{\"id\":7,\"name\":\"Test\",\"assignedTo\":1,\"nextDueDate\":\"2030-01-01T10:00:00Z\"},{\"id\":8}]");
            cache.save(data);
            TaskData restored = cache.load();
            check(restored != null && restored.fetchedAt == data.fetchedAt, "Cache preserves last successful update time");
            check(restored.people.get(0).name.equals("Mo") && restored.people.get(0).image.equals("/avatar"), "Cached member metadata");
            check(restored.tasks.get(0).due.equals(data.tasks.get(0).due) && restored.tasks.get(1).due == null, "Cached due and undated tasks");
            check(restored.count(1) == 1 && restored.count(0) == 1 && restored.count(-1) == 2, "Cached task counts rebuilt");
            check(restored.ownerIds()[0].equals("1") && restored.ownerLabels()[0].equals("Mo (id: 1)"), "Picker shows name, stores user ID");
            String disk = new String(Files.readAllBytes(snapshot.toPath()), StandardCharsets.UTF_8);
            check(!disk.contains("secret-a"), "Cache never stores API token");
            check(new TaskCache(directory.toString(), "https://example.com/", "secret-b").load() == null && !snapshot.exists(), "Credential change deletes old account cache");
            cache.save(data);
            check(new TaskCache(directory.toString(), "https://other.example/", "secret-a").load() == null, "Server change isolates cache");
            Files.write(snapshot.toPath(), "broken".getBytes(StandardCharsets.UTF_8));
            check(cache.load() == null && !snapshot.exists(), "Corrupt cache discarded");
            try (RandomAccessFile out = new RandomAccessFile(snapshot, "rw")) { out.setLength(8 * 1024 * 1024 + 1); }
            check(cache.load() == null && !snapshot.exists(), "Oversized cache discarded");
            cache.save(data);
            check(cache.load() != null, "Cache recovers after invalid data");
        } finally {
            for (File file : directory.listFiles()) file.delete();
            directory.delete();
        }
    }
    private static void dates() {
        Long epoch = TaskData.parseDue("2026-01-02T10:00:00Z");
        check(epoch != null, "RFC3339 UTC");
        check(epoch.equals(TaskData.parseDue("2026-01-02T12:00:00+02:00")), "Timezone offsets");
        check(TaskData.parseDue("2026-01-02T10:00:00.123456789Z") - epoch == 123, "Nanoseconds truncated");
        check(TaskData.parseDue("2026-01-02T10:00:00.1Z") - epoch == 100, "Tenths parsed correctly");
        check(TaskData.parseDue("2026-01-02T10:00:00.12Z") - epoch == 120, "Hundredths parsed correctly");
        check(TaskData.parseDue("2026-01-02") != null, "Date only");
        check(TaskData.parseDue("not a date") == null && TaskData.parseDue("null") == null, "Invalid dates");
        check(TaskData.parseDue("2026-02-30T00:00:00Z") == null, "Invalid calendar date");
        check(TaskData.parseDue("2026-01-02T00:00:00Zgarbage") == null, "Trailing text rejected");
    }
    private static void network() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        HttpServer external = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService handlers = Executors.newFixedThreadPool(4);
        server.setExecutor(handlers);
        CountDownLatch bothRequests = new CountDownLatch(2);
        AtomicBoolean probeParallel = new AtomicBoolean(true);
        AtomicInteger code = new AtomicInteger(200), tokenSeen = new AtomicInteger(), externalToken = new AtomicInteger(), redirectHits = new AtomicInteger();
        server.createContext("/prefix/eapi/v1/circle/members", e -> {
            if (probeParallel.get() && !awaitBoth(bothRequests)) { reply(e, 503, "Requests were sequential"); return; }
            if ("test-secret".equals(e.getRequestHeaders().getFirst("secretkey"))) tokenSeen.incrementAndGet();
            reply(e, code.get(), "[{\"userId\":1,\"displayName\":\"Alex\"}]");
        });
        server.createContext("/prefix/eapi/v1/chore", e -> {
            if (probeParallel.get() && !awaitBoth(bothRequests)) { reply(e, 503, "Requests were sequential"); return; }
            if ("test-secret".equals(e.getRequestHeaders().getFirst("secretkey"))) tokenSeen.incrementAndGet();
            reply(e, 200, "[{\"id\":1,\"name\":\"Test\",\"assignedTo\":1}]");
        });
        AtomicInteger writes = new AtomicInteger();
        server.createContext("/prefix/api/v1/chores/1/", e -> {
            boolean valid = "POST".equals(e.getRequestMethod())
                && "test-secret".equals(e.getRequestHeaders().getFirst("secretkey"))
                && "7".equals(e.getRequestHeaders().getFirst("X-Impersonate-User-ID"))
                && (e.getRequestURI().getPath().endsWith("/do") || e.getRequestURI().getPath().endsWith("/skip"));
            if (valid) writes.incrementAndGet();
            reply(e, valid ? code.get() : 400, "{}");
        });
        server.createContext("/avatar", e -> {
            if (e.getRequestHeaders().getFirst("secretkey") != null) tokenSeen.incrementAndGet();
            reply(e, 200, "image");
        });
        server.createContext("/redirect", e -> { e.getResponseHeaders().add("Location", "/target"); reply(e, 302, "moved"); });
        server.createContext("/target", e -> { redirectHits.incrementAndGet(); reply(e, 200, "image"); });
        server.createContext("/large", e -> reply(e, 200, new String(new char[1024 * 1024 + 1]).replace('\0', 'x')));
        external.createContext("/photo", e -> {
            if (e.getRequestHeaders().getFirst("secretkey") != null) externalToken.incrementAndGet();
            reply(e, 200, "image");
        });
        server.start(); external.start();
        try {
            String origin = "http://127.0.0.1:" + server.getAddress().getPort();
            DonetickClient client = new DonetickClient(origin + "/prefix/", "test-secret");
            check(client.fetch().tasks.size() == 1, "Token API fetch with reverse proxy prefix");
            check(bothRequests.getCount() == 0, "Members and chores requests overlap");
            probeParallel.set(false);
            check(tokenSeen.get() == 2, "secretkey header on both API endpoints");
            check(client.avatar("/avatar").length == 5 && tokenSeen.get() == 3, "Same-origin avatar authentication");
            client.avatar("http://127.0.0.1:" + external.getAddress().getPort() + "/photo");
            check(externalToken.get() == 0, "Never leak token to external avatar host");
            fails(() -> client.avatar("/redirect"), "302");
            check(redirectHits.get() == 0, "Redirects not followed");
            fails(() -> client.avatar("/large"), "too large");
            for (int status : new int[]{401, 403, 429, 500}) {
                code.set(status);
                fails(client::fetch, status == 429 ? "rate limit" : Integer.toString(status));
            }
            code.set(200);
            client.act(1, 7, false);
            client.act(1, 7, true);
            check(writes.get() == 2, "Complete and skip POST as selected user with proxy prefix");
            fails(() -> client.act(1, -1, false), "Select");
            fails(() -> client.act(1, 0, true), "Select");
            check(writes.get() == 2, "All and Unassigned never submit actions");
            code.set(403);
            fails(() -> client.act(1, 7, false), "impersonation");
            code.set(302);
            fails(() -> client.act(1, 7, true), "302");
            check(writes.get() == 4, "Failed writes are not retried");
            fails(() -> new DonetickClient("file:///etc/passwd", "t"), "valid http(s)");
            fails(() -> new DonetickClient("https://user:pass@example.com", "t"), "valid http(s)");
            fails(() -> new DonetickClient("https://example.com?token=t", "t"), "valid http(s)");
            fails(() -> new DonetickClient(origin, " "), "API token");
            fails(() -> new DonetickClient("https://example.com", "t").avatar("http://example.com/photo"), "Unsafe");
            fails(() -> client.avatar("file:///tmp/image.png"), "Unsafe");
            Thread.currentThread().interrupt();
            fails(client::fetch, "");
            Thread.interrupted();
        } finally { server.stop(0); external.stop(0); handlers.shutdownNow(); }
    }
    private static boolean awaitBoth(CountDownLatch requests) {
        requests.countDown();
        try { return requests.await(5, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }
}
