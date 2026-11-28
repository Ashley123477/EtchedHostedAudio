package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.util.*;

/**
 * Immutable audio bytes held as a list of chunks. Avoids the doubling growth and the final full copy of
 * ByteArrayOutputStream, so a 100 MiB track costs roughly 100 MiB of heap instead of several times that.
 */
public final class AudioData {
    private static final int BLOCK = 1024 * 1024;
    private final List<byte[]> chunks;
    private final long size;

    private AudioData(List<byte[]> chunks, long size) { this.chunks = List.copyOf(chunks); this.size = size; }
    public static AudioData of(byte[] bytes) { return new AudioData(List.of(bytes), bytes.length); }
    public long size() { return size; }

    /** A fresh independent stream over the chunks; available() reports all remaining bytes, not just the current chunk. */
    public InputStream open() {
        return new InputStream() {
            int index, offset; long remaining = size;
            @Override public int read() {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
            }
            @Override public int read(byte[] b, int off, int len) {
                Objects.checkFromIndexSize(off, len, b.length);
                if (len == 0) return 0;
                while (index < chunks.size() && offset >= chunks.get(index).length) { index++; offset = 0; }
                if (index >= chunks.size()) return -1;
                byte[] chunk = chunks.get(index);
                int n = Math.min(len, chunk.length - offset);
                System.arraycopy(chunk, offset, b, off, n);
                offset += n; remaining -= n;
                return n;
            }
            @Override public int available() { return (int) Math.min(Integer.MAX_VALUE, remaining); }
        };
    }

    /** A single array for read-only parsers; shares the backing array when there is only one chunk. */
    byte[] contiguous() throws IOException { return chunks.size() == 1 ? chunks.get(0) : toArray(); }

    /** One contiguous copy; only for callers that genuinely need a single array. */
    public byte[] toArray() throws IOException {
        if (size > Integer.MAX_VALUE - 8) throw new IOException("audio too large");
        if (chunks.size() == 1) return chunks.get(0).clone();
        byte[] out = new byte[(int) size];
        int at = 0;
        for (byte[] chunk : chunks) { System.arraycopy(chunk, 0, out, at, chunk.length); at += chunk.length; }
        return out;
    }

    public static final class Builder {
        private final List<byte[]> chunks = new ArrayList<>();
        private byte[] block;
        private int used;
        private long size;
        public long size() { return size; }
        /** Takes ownership of the array without copying it; the caller must not modify it afterwards. */
        public Builder add(byte[] bytes) {
            flush();
            if (bytes.length > 0) { chunks.add(bytes); size += bytes.length; }
            return this;
        }
        /** Appends another (immutable) AudioData's chunks without copying them. */
        public Builder addAll(AudioData data) {
            flush();
            chunks.addAll(data.chunks); size += data.size;
            return this;
        }
        /** Copies into fixed 1 MiB blocks, for producers that reuse their buffer (decoders). */
        public Builder write(byte[] bytes, int off, int len) {
            Objects.checkFromIndexSize(off, len, bytes.length);
            while (len > 0) {
                if (block == null) { block = new byte[BLOCK]; used = 0; }
                int n = Math.min(len, BLOCK - used);
                System.arraycopy(bytes, off, block, used, n);
                used += n; off += n; len -= n; size += n;
                if (used == BLOCK) flush();
            }
            return this;
        }
        private void flush() {
            if (block != null && used > 0) chunks.add(used == block.length ? block : Arrays.copyOf(block, used));
            block = null; used = 0;
        }
        public AudioData build() { flush(); return new AudioData(chunks, size); }
    }
}
