// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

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
        model(); dates(); network();
        System.out.println("Donetick: " + checks + " checks passed");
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
        AtomicInteger code = new AtomicInteger(200), tokenSeen = new AtomicInteger(), externalToken = new AtomicInteger(), redirectHits = new AtomicInteger();
        server.createContext("/prefix/eapi/v1/circle/members", e -> {
            if ("test-secret".equals(e.getRequestHeaders().getFirst("secretkey"))) tokenSeen.incrementAndGet();
            reply(e, code.get(), "[{\"userId\":1,\"displayName\":\"Alex\"}]");
        });
        server.createContext("/prefix/eapi/v1/chore", e -> {
            if ("test-secret".equals(e.getRequestHeaders().getFirst("secretkey"))) tokenSeen.incrementAndGet();
            reply(e, 200, "[{\"id\":1,\"name\":\"Test\",\"assignedTo\":1}]");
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
            fails(() -> new DonetickClient("file:///etc/passwd", "t"), "valid http(s)");
            fails(() -> new DonetickClient("https://user:pass@example.com", "t"), "valid http(s)");
            fails(() -> new DonetickClient("https://example.com?token=t", "t"), "valid http(s)");
            fails(() -> new DonetickClient(origin, " "), "API token");
            fails(() -> new DonetickClient("https://example.com", "t").avatar("http://example.com/photo"), "Unsafe");
            fails(() -> client.avatar("file:///tmp/image.png"), "Unsafe");
            Thread.currentThread().interrupt();
            fails(client::fetch, "");
            Thread.interrupted();
        } finally { server.stop(0); external.stop(0); }
    }
}
