package com.ashley.etchedhostedaudio.audio;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.ArrayDeque;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PlaybackSessionTest {
    static class TrackedStream extends ByteArrayInputStream {
        final AtomicInteger closes = new AtomicInteger();
        TrackedStream() { super(new byte[]{1, 2, 3}); }
        @Override public void close() { closes.incrementAndGet(); }
    }
    @Test void queuedCompletionCannotAdvanceAfterReplacement() {
        var events = new ArrayDeque<Runnable>();
        var advances = new AtomicInteger();
        var old = new PlaybackSession();
        events.add(old.guard(advances::incrementAndGet));
        old.cancel();
        var replacement = new PlaybackSession();
        events.add(replacement.guard(advances::incrementAndGet));
        events.forEach(Runnable::run);
        assertEquals(1, advances.get());
    }
    @Test void cancellationClosesExistingReaderOnce() throws Exception {
        var session = new PlaybackSession();
        var raw = new TrackedStream();
        InputStream owned = session.track(CompletableFuture.completedFuture(raw)).get();
        session.cancel(); session.cancel(); owned.close();
        assertEquals(1, raw.closes.get());
    }
    @Test void streamArrivingAfterCancellationIsClosedAndNotDelivered() {
        var session = new PlaybackSession();
        var pending = new CompletableFuture<InputStream>();
        var reader = session.track(pending);
        session.cancel();
        assertThrows(CancellationException.class, reader::join);
        var raw = new TrackedStream();
        pending.complete(raw);
        assertEquals(1, raw.closes.get());
    }
    @Test void cancellingOnePlaybackLeavesOtherPlaybackOpen() throws Exception {
        var first = new PlaybackSession(); var second = new PlaybackSession();
        var a = new TrackedStream(); var b = new TrackedStream();
        first.track(CompletableFuture.completedFuture(a)).get();
        try (InputStream playing = second.track(CompletableFuture.completedFuture(b)).get()) {
            first.cancel();
            assertEquals(1, a.closes.get()); assertEquals(0, b.closes.get());
            assertEquals(1, playing.read());
        }
        second.cancel(); assertEquals(1, b.closes.get());
    }
    @Test void failedOpenDoesNotPreventAnotherSelection() throws Exception {
        var failed = new PlaybackSession();
        assertThrows(CompletionException.class, () -> failed.track(CompletableFuture.failedFuture(new IOException("offline"))).join());
        failed.cancel();
        var next = new PlaybackSession();
        try (InputStream stream = next.track(CompletableFuture.completedFuture(new TrackedStream())).get()) {
            assertEquals(1, stream.read());
        }
    }
    @Test void attachedDecoderRetainsInputUntilSoundEngineClosesIt() throws Exception {
        var session = new PlaybackSession(); var raw = new TrackedStream();
        InputStream input = session.track(CompletableFuture.completedFuture(raw)).get();
        assertTrue(session.handoff());
        session.cancel();
        assertEquals(0, raw.closes.get());
        assertEquals(1, input.read());
        input.close(); assertEquals(1, raw.closes.get());
    }
    @Test void cancelledPreparationCannotTransferItsClosedInputToSoundEngine() throws Exception {
        var session = new PlaybackSession(); var raw = new TrackedStream();
        session.track(CompletableFuture.completedFuture(raw)).get();
        session.cancel();
        assertFalse(session.handoff());
        assertEquals(1, raw.closes.get());
    }
}
