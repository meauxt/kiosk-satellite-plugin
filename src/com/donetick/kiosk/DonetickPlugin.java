// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.content.Context;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import me.jxl.kiosk.plugins.*;

public final class DonetickPlugin implements KioskPlugin {
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile PluginHost host;
    private volatile Session session;
    private TaskBoard board; // main thread only
    private volatile boolean visible;
    private volatile int selected = -1;

    private static final class Session {
        final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
        final ExecutorService imageWorker = Executors.newSingleThreadExecutor();
        final AtomicBoolean imagesQueued = new AtomicBoolean();
        final AtomicBoolean queued = new AtomicBoolean();
        void cancel() { worker.shutdownNow(); imageWorker.shutdownNow(); }
        final Map<String, Bitmap> photos = new ConcurrentHashMap<>();
        volatile TaskData data;
        volatile String status = "Loading tasks…";
        DonetickClient client;
    }
    @Override public void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        configure(settings);
        if (Boolean.TRUE.equals(settings.get("showOnStart"))) show();
    }
    @Override public void configure(Map<String, Object> settings) {
        Session old = session;
        Session next = new Session();
        session = next;
        selected = -1;
        if (old != null) old.cancel();
        try {
            next.client = new DonetickClient(String.valueOf(settings.get("url")), String.valueOf(settings.get("token")));
        } catch (Exception e) { next.status = e.getMessage(); }
        publish(next);
        if (next.client != null) {
            Object value = settings.get("refreshSeconds");
            double raw = value instanceof Number ? ((Number) value).doubleValue() : 60;
            long seconds = Double.isFinite(raw) ? (long) Math.max(30, Math.min(3600, raw)) : 60;
            next.worker.scheduleWithFixedDelay(() -> refresh(next), 0, seconds, TimeUnit.SECONDS);
        }
    }
    private void refresh(Session s) {
        if (session != s || host == null || !s.queued.compareAndSet(false, true)) return;
        try {
            s.data = s.client.fetch();
            s.status = "";
            publish(s); // Show chores before waiting for photos.
            if (s.imagesQueued.compareAndSet(false, true)) {
                try { s.imageWorker.execute(() -> loadPhotos(s)); }
                catch (RejectedExecutionException ignored) { s.imagesQueued.set(false); }
            }
        } catch (Exception error) {
            if (error instanceof java.io.IOException && error.getMessage() != null
                    && error.getMessage().startsWith("Donetick")) s.status = error.getMessage();
            else s.status = "Unable to load Donetick. Check the connection, server URL and API response.";
            publish(s);
        } finally { s.queued.set(false); }
    }
    private void loadPhotos(Session s) {
        try {
            Set<String> wanted = new HashSet<>();
            for (TaskData.Person p : s.data.people) if (!p.image.isEmpty() && wanted.size() < 32) wanted.add(p.image);
            s.photos.keySet().retainAll(wanted);
            for (String image : wanted) {
                if (session != s || Thread.currentThread().isInterrupted()) return;
                if (s.photos.containsKey(image)) continue;
                try {
                    byte[] bytes = s.client.avatar(image);
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    if (options.outWidth <= 0 || options.outHeight <= 0) continue;
                    options.inSampleSize = 1;
                    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 128) options.inSampleSize *= 2;
                    options.inJustDecodeBounds = false;
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    if (bitmap != null) s.photos.put(image, bitmap);
                } catch (Exception ignored) { /* Initials remain if an image is unavailable. */ }
            }
            publish(s);
        } finally { s.imagesQueued.set(false); }
    }
    private void publish(Session s) {
        main.post(() -> {
            if (host == null || session != s || board == null) return;
            board.update(s.data, s.status, s.photos, selected);
        });
    }
    private void show() {
        PluginHost h = host;
        if (h == null) return;
        if (visible) { publish(session); return; }
        visible = true;
        try {
            h.showOverlay("tasks", OverlaySpec.fullScreen().layer(OverlaySpec.LAYER_VIEWS), new OverlayFactory() {
                @Override public View create(Context context, KsTheme theme) {
                    TaskBoard view = new TaskBoard(context, theme, selected,
                        owner -> selected = owner, () -> executeSafe("refresh"), () -> executeSafe("hide"));
                    board = view;
                    Session s = session;
                    if (s != null) view.update(s.data, s.status, s.photos, selected);
                    return view;
                }
                @Override public void onThemeChanged(View view, KsTheme theme) { ((TaskBoard) view).restyle(theme); }
                @Override public void onDestroy(View view) { if (board == view) board = null; }
            });
        } catch (IllegalStateException ignored) { visible = false; }
    }
    private void executeSafe(String command) {
        try { execute(command, Collections.emptyMap()); } catch (IllegalStateException ignored) { }
    }
    @Override public void execute(String command, Map<String, Object> arguments) {
        PluginHost h = host;
        if (h == null) return;
        if ("show".equals(command)) show();
        else if ("hide".equals(command)) { visible = false; h.hideOverlay("tasks"); }
        else if ("refresh".equals(command)) {
            Session s = session;
            if (s != null && s.client != null && !s.queued.get()) {
                try { s.worker.execute(() -> refresh(s)); } catch (RejectedExecutionException ignored) { }
            }
        }
    }
    @Override public void onEvent(String event, Map<String, Object> payload) {
        if ("overlay.closed".equals(event) && "tasks".equals(payload.get("key"))) visible = false;
    }
    @Override public void stop() {
        host = null;
        visible = false;
        Session s = session;
        session = null;
        if (s != null) s.cancel();
        main.removeCallbacksAndMessages(null);
        main.post(() -> board = null);
    }
}
