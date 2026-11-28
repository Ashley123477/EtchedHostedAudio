package com.ashley.etchedhostedaudio.client;

import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import net.minecraft.client.sounds.AudioStream;
import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/** Once attached, the sound engine alone closes the decoder and its underlying input. */
public final class EngineAudioStream implements AudioStream {
    private final AudioStream delegate;
    private final PlaybackSession session;
    private final AudioFormat format;
    private final AtomicBoolean closed = new AtomicBoolean();
    private boolean attached;
    private volatile boolean abandoned;

    public EngineAudioStream(AudioStream delegate, PlaybackSession session) {
        this.delegate = delegate; this.session = session; this.format = delegate.getFormat();
    }
    public synchronized void attach() {
        if (!abandoned && session.handoff()) attached = true;
        else abandoned = true;
    }
    public void cancel() {
        boolean closeNow;
        synchronized (this) { closeNow = !attached; if (closeNow) abandoned = true; }
        session.cancel();
        if (closeNow) PlaybackSession.closeQuietly(this);
    }
    @Override public AudioFormat getFormat() { return format; }
    @Override public ByteBuffer read(int size) throws IOException {
        if (abandoned || closed.get()) return ByteBuffer.allocate(0);
        try { return delegate.read(size); }
        catch (RuntimeException error) { throw new IOException("Etched audio decoder failed while reading"); }
    }
    @Override public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) return;
        try { delegate.close(); }
        catch (RuntimeException error) { throw new IOException("Etched audio decoder failed during cleanup"); }
    }
}
