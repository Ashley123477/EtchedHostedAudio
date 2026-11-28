package com.ashley.etchedhostedaudio.audio;

import net.sourceforge.jaad.SampleBuffer;
import net.sourceforge.jaad.aac.Decoder;
import net.sourceforge.jaad.adts.ADTSDemultiplexer;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;

/** ADTS AAC -> bounded PCM WAV for Etched's existing WAV/mono/stereo path. */
public final class Aac {
    public static byte[] wav(byte[] bytes) throws IOException { return wav(AudioData.of(bytes)).toArray(); }
    /** PCM is collected in fixed blocks and returned as chunks, so the WAV is never copied into one big array. */
    public static AudioData wav(AudioData data) throws IOException {
        InputStream in = data.open();
        AudioData.Builder pcm = new AudioData.Builder();
        int rate = 0, channels = 0, frames = 0;
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
        try {
            // SoundCloud ordinary AAC segments are ADTS (possibly timed ID3), not necessarily MP4.
            // Inspect the container instead of interpreting a MIME label as a container guarantee.
            byte[] head = data.open().readNBytes(8);
            boolean mp4 = head.length == 8 && new String(head, 4, 4, StandardCharsets.US_ASCII).equals("ftyp");
            FragmentedMp4.Audio fragmented = mp4 ? FragmentedMp4.parse(data.contiguous()) : null;
            ADTSDemultiplexer demux = mp4 ? null : new ADTSDemultiplexer(in);
            Decoder decoder = mp4 ? Decoder.create(fragmented.config()) : Decoder.create(demux.getDecoderInfo());
            java.util.Iterator<byte[]> samples = mp4 ? fragmented.frames().iterator() : null;
            SampleBuffer buffer = new SampleBuffer();
            while (mp4 ? samples.hasNext() : in.available() > 0) {
                if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline || ++frames > 100000) throw new IOException("AAC frame/time limit");
                byte[] frame;
                if (mp4) frame = samples.next();
                else {
                    // A trailing tag or a cut-off final frame ends the ADTS stream; keep the audio decoded so far.
                    try { frame = demux.readNextFrame(); }
                    catch (java.io.EOFException end) { if (rate == 0) throw end; break; }
                }
                decoder.decodeFrame(frame, buffer);
                buffer.setBigEndian(false);
                if (rate == 0) { rate = buffer.getSampleRate(); channels = buffer.getChannels(); }
                if (buffer.getSampleRate() != rate || buffer.getChannels() != channels ||
                        channels < 1 || channels > 2 || buffer.getBitsPerSample() != 16)
                    throw new IOException("unsupported AAC PCM format change");
                byte[] decoded = buffer.getData();
                if (pcm.size() + decoded.length > SoundCloudAudio.MAX_BYTES - 44)
                    throw new IOException("decoded PCM size limit");
                pcm.write(decoded, 0, decoded.length);
            }
        } catch (IOException e) { throw new IOException("AAC data invalid or exceeds limits"); }
        catch (RuntimeException e) { throw new IOException("AAC decoder rejected container/profile"); }
        if (frames == 0 || pcm.size() == 0) throw new IOException("empty AAC audio");
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) pcm.size() + 36);
        header.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short)1);
        header.putShort((short)channels).putInt(rate).putInt(rate * channels * 2);
        header.putShort((short)(channels * 2)).putShort((short)16);
        header.put("data".getBytes(StandardCharsets.US_ASCII)).putInt((int) pcm.size());
        AudioData samples = pcm.build();
        return new AudioData.Builder().add(header.array()).addAll(samples).build();
    }
}
