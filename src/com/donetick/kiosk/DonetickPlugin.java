// SPDX-License-Identifier: Apache-2.0
package com.donetick.kiosk;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
        final AtomicBoolean acting = new AtomicBoolean();
        volatile boolean actionNeedsRefresh;
        int activeTask = -1; // main thread only
        boolean activeSkip;
        void cancel() { worker.shutdownNow(); imageWorker.shutdownNow(); }
        final Map<String, Bitmap> photos = new ConcurrentHashMap<>();
        volatile TaskData data;
        volatile String status = Format.LOADING;
        DonetickClient client;
        TaskCache cache;
        TaskData listedChoices; // main thread only
        FaceFocus focus;
        FaceSwitch faceSwitch; // main thread only
        boolean faceEventSeen;
        Runnable faceTimer;
    }
    @Override public void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        configure(settings);
        if (Boolean.TRUE.equals(settings.get("showOnStart"))) show();
    }
    @Override public void configure(Map<String, Object> settings) {
        Session old = session;
        Session next = new Session();
        next.focus = new FaceFocus(settings);
        next.faceSwitch = new FaceSwitch(next.focus);
        session = next;
        selected = -1;
        if (old != null) {
            old.cancel();
            main.post(() -> cancelFaceTimer(old));
        }
        configureFaceFocus(next);
        try {
            next.client = new DonetickClient(String.valueOf(settings.get("url")), String.valueOf(settings.get("token")));
        } catch (Exception e) { next.status = e.getMessage(); }
        // Host remembers choices across restarts; clear another account's names immediately.
        setOwnerChoices(null);
        publish(next);
        next.worker.execute(() -> {
            try {
                PluginHost h = host;
                if (h == null || session != next) return;
                String address = next.client == null ? String.valueOf(settings.get("url")) : next.client.base.toString();
                next.cache = new TaskCache(h.dataDirectory(), address, String.valueOf(settings.get("token")));
                TaskData cached = next.cache.load(); // Also discard another account's cache for invalid settings.
                if (cached != null && next.client != null && session == next) {
                    next.data = cached;
                    next.status = Format.REFRESHING;
                    publish(next);
                }
            } catch (Exception | LinkageError ignored) { /* Older hosts may lack private storage. */ }
        });
        if (next.client != null) {
            Object value = settings.get("refreshSeconds");
            double raw = value instanceof Number ? ((Number) value).doubleValue() : 60;
            long seconds = Double.isFinite(raw) ? (long) Math.max(30, Math.min(3600, raw)) : 60;
            next.worker.scheduleWithFixedDelay(() -> refresh(next), 0, seconds, TimeUnit.SECONDS);
        }
    }
    private void configureFaceFocus(Session s) {
        PluginHost h = host;
        if (h == null) return;
        // Subscribe before requesting a snapshot; ignore it if an event arrives first.
        try {
            h.unsubscribe("face.recognition");
            if (!s.focus.enabled) return;
            h.subscribe("face.recognition");
            h.executeCommand("getFaceRecognition", Collections.emptyMap(), (ok, data, error) -> {
                if (ok && data instanceof Map) {
                    Map<String, Object> state = new HashMap<>();
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) data).entrySet())
                        if (e.getKey() instanceof String) state.put((String) e.getKey(), e.getValue());
                    main.post(() -> { if (session == s && !s.faceEventSeen) applyFace(s, state); });
                }
            });
        } catch (RuntimeException ignored) { /* Manual filtering still works if host access is unavailable. */ }
    }
    private void cancelFaceTimer(Session s) {
        if (s.faceTimer != null) main.removeCallbacks(s.faceTimer);
        s.faceTimer = null;
    }
    private boolean faceInteractive() { return visible && board != null && board.isShown(); }
    private void applyFace(Session s, Map<String, Object> state) {
        if (session != s || host == null || !s.focus.enabled) return;
        s.faceSwitch.observe(s.focus.person(state), SystemClock.elapsedRealtime(), faceInteractive());
        syncFace(s);
    }
    private void syncFace(Session s) {
        if (session != s || host == null) return;
        long now = SystemClock.elapsedRealtime();
        s.faceSwitch.advance(now, faceInteractive());
        if (selected != s.faceSwitch.selected) {
            selected = s.faceSwitch.selected;
            publish(s);
        }
        updateFacePrompt(s);
        cancelFaceTimer(s);
        long deadline = s.faceSwitch.nextDeadline(faceInteractive());
        if (deadline != Long.MAX_VALUE) {
            s.faceTimer = () -> syncFace(s);
            main.postDelayed(s.faceTimer, Math.max(1, deadline - now));
        }
    }
    private void updateFacePrompt(Session s) {
        if (board == null) return;
        String candidate = s.faceSwitch.pending;
        long version = s.faceSwitch.promptVersion;
        int owner = s.faceSwitch.pendingOwner();
        String name = s.data == null ? "User " + owner : s.data.ownerName(owner);
        board.switchPrompt(candidate, name, owner, s.faceSwitch.promptRemaining(SystemClock.elapsedRealtime()), () -> {
            if (session != s || host == null) return;
            s.faceSwitch.confirm(candidate, version, SystemClock.elapsedRealtime(), faceInteractive());
            syncFace(s);
        }, () -> {
            // Declining by hand is the same as letting the window run out: the filter stays put.
            if (session != s || host == null) return;
            dismissFacePrompt();
        });
    }
    private void dismissFacePrompt() {
        Session s = session;
        if (s == null) return;
        s.faceSwitch.dismiss();
        syncFace(s);
    }
    private void manualSelection(int owner) {
        selected = owner;
        Session s = session;
        if (s != null) {
            s.faceSwitch.manual(owner);
            syncFace(s);
        }
    }
    private void act(TaskData.Task task, int owner, boolean skip) {
        Session s = session;
        if (s == null || s.client == null || s.actionNeedsRefresh || owner <= 0 || selected != owner || s.data == null
                || !s.data.tasks.contains(task) || !s.acting.compareAndSet(false, true)) return;
        s.activeTask = task.id; s.activeSkip = skip;
        final TaskBoard actionBoard = board;
        if (board != null) board.actionBusy(true, task.id, skip);
        try {
            s.worker.execute(() -> {
                try {
                    if (session != s || host == null) return;
                    s.actionNeedsRefresh = true;
                    s.client.act(task.id, owner, skip);
                    main.post(() -> {
                        if (session == s && host != null && board == actionBoard
                                && actionBoard != null && actionBoard.isShown())
                            actionBoard.actionSucceeded(task.name, skip);
                    });
                    refresh(s);
                    if (!s.status.isEmpty()) s.status = "Task " + (skip ? "skipped" : "completed")
                        + ", but refresh failed. Refresh before acting again.";
                } catch (Exception error) {
                    // Never retry a write: a timeout may happen after the server committed it.
                    s.status = "Unable to confirm task action. Refresh before trying again. "
                        + (error instanceof java.io.IOException ? error.getMessage() : "Check the server connection.");
                } finally {
                    s.acting.set(false);
                    publish(s);
                }
            });
        } catch (RejectedExecutionException ignored) { s.acting.set(false); publish(s); }
    }
    private void refresh(Session s) {
        if (session != s || host == null || !s.queued.compareAndSet(false, true)) return;
        publish(s); // Answer the tap: the board shows the fetch turning before any data lands.
        try {
            TaskData fetched = s.client.fetch();
            if (session != s || host == null) return;
            s.data = fetched;
            s.actionNeedsRefresh = false;
            s.status = "";
            publish(s); // Show chores before waiting for photos.
            if (s.imagesQueued.compareAndSet(false, true)) {
                try { s.imageWorker.execute(() -> loadPhotos(s)); }
                catch (RejectedExecutionException ignored) { s.imagesQueued.set(false); }
            }
            if (s.cache != null && session == s) s.cache.save(fetched);
        } catch (Exception error) {
            if (error instanceof java.io.IOException && error.getMessage() != null
                    && error.getMessage().startsWith("Donetick")) s.status = error.getMessage();
            else s.status = "Unable to load Donetick. Check the connection, server URL and API response.";
        } finally { s.queued.set(false); publish(s); }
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
            main.post(() -> {
                if (host != null && session == s && board != null) board.updatePhotos(s.photos);
            });
        } finally { s.imagesQueued.set(false); }
    }
    private void publish(Session s) {
        main.post(() -> {
            if (host == null || session != s) return;
            if (s.data != null && s.listedChoices != s.data) {
                setOwnerChoices(s.data);
                s.listedChoices = s.data;
            }
            if (board != null) {
                board.update(s.data, s.status, s.photos, selected, s.faceSwitch.isAutomatic(), s.queued.get());
                board.actionBusy(s.acting.get() || s.actionNeedsRefresh,
                    s.acting.get() ? s.activeTask : -1, s.activeSkip);
                updateFacePrompt(s);
            }
        });
    }
    private void setOwnerChoices(TaskData data) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.setSettingChoices("faceMappings.owner", data == null ? new String[0] : data.ownerIds(),
                data == null ? new String[0] : data.ownerLabels());
        } catch (RuntimeException | LinkageError ignored) { /* Numeric entry on older hosts. */ }
    }
    private void refreshChoices(Map<String, Object> payload) {
        Session s = session;
        PluginHost h = host;
        Object run = payload.get("run");
        if (s == null || h == null || !(run instanceof String)) return;
        try {
            s.worker.execute(() -> {
                if (session != s || host != h || !h.setupResult((String) run, "running", "Loading Donetick users…")) return;
                if (s.client != null) refresh(s);
                main.post(() -> {
                    if (session != s || host != h) return;
                    if (s.data != null && s.status.isEmpty()) {
                        setOwnerChoices(s.data);
                        h.setupResult((String) run, "success", "Donetick users updated.");
                    } else h.setupResult((String) run, "error", s.status);
                });
            });
        } catch (RejectedExecutionException ignored) { }
    }
    private void show() {
        PluginHost h = host;
        if (h == null) return;
        // Opening an overlay alone leaves it underneath an active screensaver.
        try {
            h.executeCommand("stopScreensaver", Collections.emptyMap(), (ok, data, error) -> {
                if (!ok && host == h) h.log("Unable to dismiss screensaver: " + error);
            });
        } catch (RuntimeException ignored) { /* Still allow the board on older hosts. */ }
        if (visible) { publish(session); return; }
        visible = true;
        try {
            OverlaySpec spec = OverlaySpec.fullScreen().layer(OverlaySpec.LAYER_VIEWS)
                .enter(OverlaySpec.FADE).exit(OverlaySpec.FADE).transitionDuration(220);
            h.showOverlay("tasks", spec, new OverlayFactory() {
                @Override public View create(Context context, KsTheme theme) {
                    TaskBoard view = new TaskBoard(context, theme, selected,
                        owner -> manualSelection(owner), () -> executeSafe("refresh"), () -> executeSafe("hide"),
                        (task, owner, skip) -> act(task, owner, skip));
                    board = view;
                    Session s = session;
                    if (s != null) {
                        view.update(s.data, s.status, s.photos, selected, s.faceSwitch.isAutomatic(), s.queued.get());
                        view.actionBusy(s.acting.get() || s.actionNeedsRefresh,
                            s.acting.get() ? s.activeTask : -1, s.activeSkip);
                        // Wait until attachment before offering a confirmation.
                        view.post(() -> { if (board == view) syncFace(s); });
                    }
                    return view;
                }
                @Override public void onThemeChanged(View view, KsTheme theme) { ((TaskBoard) view).restyle(theme); }
                @Override public void onDestroy(View view) {
                    if (board == view) { board = null; dismissFacePrompt(); }
                }
            });
        } catch (IllegalStateException ignored) { visible = false; }
    }
    private void executeSafe(String command) {
        try { execute(command, Collections.emptyMap()); } catch (IllegalStateException ignored) { }
    }
    @Override public void execute(String command, Map<String, Object> arguments) {
        PluginHost h = host;
        if (h == null) return;
        if ("toggle".equals(command)) {
            execute(visible ? "hide" : "show", arguments);
        }
        else if ("show".equals(command)) show();
        else if ("hide".equals(command)) {
            visible = false;
            main.post(this::dismissFacePrompt);
            h.hideOverlay("tasks");
        }
        else if ("refresh".equals(command)) {
            Session s = session;
            if (s != null && s.client != null && !s.queued.get()) {
                try { s.worker.execute(() -> refresh(s)); } catch (RejectedExecutionException ignored) { }
            }
        }
    }
    @Override public void onEvent(String event, Map<String, Object> payload) {
        if ("settings.choices".equals(event) && "faceMappings.owner".equals(payload.get("key"))) refreshChoices(payload);
        if ("overlay.closed".equals(event) && "tasks".equals(payload.get("key"))) {
            visible = false;
            main.post(this::dismissFacePrompt);
        }
        if ("ks.face.recognition".equals(event)) {
            Session s = session;
            if (s == null || !s.focus.enabled) return;
            Map<String, Object> state = new HashMap<>(payload);
            main.post(() -> {
                if (session != s) return;
                s.faceEventSeen = true;
                applyFace(s, state);
            });
        }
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
