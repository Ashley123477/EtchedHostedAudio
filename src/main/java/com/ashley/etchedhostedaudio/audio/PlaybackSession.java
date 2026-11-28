package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Per-playback ownership: shared downloads must never imply shared cancellation. */
public final class PlaybackSession {
    private final Set<InputStream> streams = new HashSet<>();
    private final Set<CompletableFuture<InputStream>> waiting = new HashSet<>();
    private volatile boolean cancelled;
    private boolean handedOff;

    public boolean cancelled() { return cancelled; }
    public Runnable guard(Runnable action) { return () -> { if (!cancelled) action.run(); }; }

    /** Called on the sound thread when its channel actually attaches the prepared decoder. */
    public synchronized boolean handoff() {
        if (cancelled) return false;
        handedOff = true;
        streams.clear();
        return true;
    }

    public CompletableFuture<InputStream> track(CompletableFuture<InputStream> opened) {
        CompletableFuture<InputStream> result = new CompletableFuture<>();
        synchronized (this) {
            if (cancelled) result.completeExceptionally(new CancellationException("Playback replaced"));
            else waiting.add(result);
        }
        opened.whenComplete((stream, error) -> {
            InputStream owned = null;
            synchronized (this) {
                waiting.remove(result);
                if (!cancelled && error == null) {
                    owned = new FilterInputStream(stream) {
                        private final AtomicBoolean closed = new AtomicBoolean();
                        @Override public void close() throws IOException {
                            if (!closed.compareAndSet(false, true)) return;
                            synchronized (PlaybackSession.this) { streams.remove(this); }
                            super.close();
                        }
                    };
                    if (!handedOff) streams.add(owned);
                }
            }
            if (owned != null) {
                if (!result.complete(owned)) closeQuietly(owned);
            } else {
                closeQuietly(stream);
                result.completeExceptionally(error != null ? error : new CancellationException("Playback replaced"));
            }
        });
        return result;
    }

    public void cancel() {
        List<InputStream> closing;
        List<CompletableFuture<InputStream>> pending;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            closing = List.copyOf(streams);
            pending = List.copyOf(waiting);
            streams.clear(); waiting.clear();
        }
        pending.forEach(f -> f.completeExceptionally(new CancellationException("Playback replaced")));
        closing.forEach(PlaybackSession::closeQuietly);
    }

    public static void closeQuietly(AutoCloseable value) {
        if (value != null) try { value.close(); } catch (Exception ignored) { }
    }
}
