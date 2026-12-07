// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

final class DonetickClient {
    final URL base;
    private final String token;
    DonetickClient(String address, String token) throws IOException {
        try {
            URI uri = new URI(address.trim());
            String scheme = uri.getScheme();
            if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null)
                throw new Exception();
            this.base = new URL(address.trim().replaceAll("/+$", "") + "/");
        } catch (Exception e) { throw new IOException("Enter a valid http(s) Donetick server URL (without credentials or query)."); }
        if (token.trim().isEmpty()) throw new IOException("Add your Donetick API token in plugin settings.");
        this.token = token.trim();
    }
    TaskData fetch() throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        ExecutorService requests = Executors.newFixedThreadPool(2);
        Future<String> members = requests.submit(() -> json("eapi/v1/circle/members"));
        Future<String> chores = requests.submit(() -> json("eapi/v1/chore"));
        try {
            return TaskData.parse(members.get(), chores.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException("Unable to load Donetick", cause);
        } finally {
            members.cancel(true); chores.cancel(true);
            requests.shutdownNow();
        }
    }
    private String json(String path) throws IOException {
        return new String(request(new URL(base, path), true, 4 * 1024 * 1024), StandardCharsets.UTF_8);
    }
    void act(int task, int owner, boolean skip) throws IOException {
        if (task <= 0 || owner <= 0) throw new IOException("Select a Donetick user before changing a task.");
        request(new URL(base, "api/v1/chores/" + task + (skip ? "/skip" : "/do")), true,
                4 * 1024 * 1024, "POST", owner);
    }
    byte[] avatar(String path) throws IOException {
        URL url = new URL(base, path);
        if (!("https".equals(url.getProtocol()) || "http".equals(url.getProtocol()))
                || ("https".equals(base.getProtocol()) && !"https".equals(url.getProtocol())))
            throw new IOException("Unsafe avatar URL");
        return request(url, sameOrigin(base, url), 1024 * 1024);
    }
    static boolean sameOrigin(URL a, URL b) {
        return a.getProtocol().equalsIgnoreCase(b.getProtocol()) && a.getHost().equalsIgnoreCase(b.getHost())
                && (a.getPort() < 0 ? a.getDefaultPort() : a.getPort()) == (b.getPort() < 0 ? b.getDefaultPort() : b.getPort());
    }
    private byte[] request(URL url, boolean authenticated, int limit) throws IOException {
        return request(url, authenticated, limit, "GET", 0);
    }
    private byte[] request(URL url, boolean authenticated, int limit, String method, int owner) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod(method);
        if (owner > 0) connection.setRequestProperty("X-Impersonate-User-ID", Integer.toString(owner));
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        // Never forward an API token to a redirect target.
        connection.setInstanceFollowRedirects(false);
        if (authenticated) connection.setRequestProperty("secretkey", token);
        connection.setRequestProperty("Accept", "application/json, image/*");
        try {
            if ("POST".equals(method)) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(2);
                try (OutputStream out = connection.getOutputStream()) { out.write("{}".getBytes(StandardCharsets.UTF_8)); }
            }
            int code = connection.getResponseCode();
            if (code == 401) throw new IOException("Donetick rejected the API token (401). Check plugin settings.");
            if (code == 403) throw new IOException("Donetick denied access (403). Check Plus access, token permissions, and admin/manager impersonation rights.");
            if (code == 429) throw new IOException("Donetick rate limit reached. Increase the refresh interval.");
            if (code < 200 || code >= 300) throw new IOException("Donetick request failed (HTTP " + code + "). Check the server URL and API availability.");
            if (connection.getContentLengthLong() > limit) throw new IOException("Donetick response is too large.");
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (out.size() + count > limit) throw new IOException("Donetick response is too large.");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            }
        } finally { connection.disconnect(); }
    }
}
