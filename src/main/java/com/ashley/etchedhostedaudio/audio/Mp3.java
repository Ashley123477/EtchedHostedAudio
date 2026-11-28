package com.ashley.etchedhostedaudio.audio;

import javazoom.jl.decoder.*;
import java.io.*;

/** Validate MP3 decoding before accepting a candidate, including late failures. */
public final class Mp3 {
    public static byte[] decode(byte[] bytes, boolean aac) throws IOException {
        return decode(AudioData.of(bytes), aac).toArray();
    }
    /** Returns the same encoded data (MP3) or PCM WAV chunks (AAC); never concatenates the input. */
    public static AudioData decode(AudioData data, boolean aac) throws IOException {
        if (aac) return Aac.wav(data);
        Bitstream stream = new Bitstream(data.open());
        try {
            Decoder decoder = new Decoder();
            int frames = 0;
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
            for (Header h; (h = stream.readFrame()) != null;) {
                if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline || ++frames > 100000) throw new IOException("MP3 frame/time limit");
                decoder.decodeFrame(h, stream);
                stream.closeFrame();
            }
            if (frames == 0) throw new IOException("empty MP3 audio");
            return data;
        } catch (Exception e) { throw new IOException("MP3 decode failed"); }
        finally { try { stream.close(); } catch (Exception ignored) { } }
    }
}
