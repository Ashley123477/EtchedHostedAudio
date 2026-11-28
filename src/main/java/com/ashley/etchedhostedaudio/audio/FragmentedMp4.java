package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Strict single-audio-track ISO BMFF demuxer for clear AAC HLS. Not a DRM implementation. */
public final class FragmentedMp4 {
    public record Audio(byte[] config, List<byte[]> frames) {}
    record Box(String type, int start, int data, int end) {}
    private final byte[] bytes;
    private byte[] config;
    private int trackId, defaultSize;
    private FragmentedMp4(byte[] bytes) { this.bytes = bytes; }
    public static Audio parse(byte[] bytes) throws IOException { return new FragmentedMp4(bytes).parse(); }
    private int i(int offset) throws IOException {
        if (offset < 0 || offset + 4 > bytes.length) throw new IOException("truncated MP4 field");
        return ByteBuffer.wrap(bytes, offset, 4).getInt();
    }
    private List<Box> boxes(int from, int to) throws IOException {
        List<Box> boxes = new ArrayList<>();
        for (int p = from; p < to;) {
            if (p + 8 > to) throw new IOException("truncated MP4 box");
            int size = i(p);
            if (size < 8 || (long)p + size > to) throw new IOException("unsupported MP4 box size");
            String type = new String(bytes, p + 4, 4, StandardCharsets.US_ASCII);
            if (Set.of("senc", "saiz", "saio", "sinf", "encv", "enca", "pssh").contains(type))
                throw new IOException("encrypted MP4 unsupported");
            boxes.add(new Box(type, p, p + 8, p + size)); p += size;
            if (boxes.size() > 100000) throw new IOException("MP4 box count limit");
        }
        return boxes;
    }
    private void init(List<Box> boxes, int depth) throws IOException {
        if (depth > 12) throw new IOException("MP4 nesting limit");
        for (Box b : boxes) {
            switch (b.type) {
                case "moov", "trak", "mdia", "minf", "stbl", "mvex" -> init(boxes(b.data, b.end), depth + 1);
                case "stsd" -> {
                    if (i(b.data + 4) != 1) throw new IOException("multiple MP4 sample descriptions unsupported");
                    init(boxes(b.data + 8, b.end), depth + 1);
                }
                case "mp4a" -> {
                    if (config != null) throw new IOException("multiple AAC tracks unsupported");
                    init(boxes(b.data + 28, b.end), depth + 1);
                }
                case "esds" -> descriptors(b.data + 4, b.end, 0);
                case "trex" -> {
                    if (trackId != 0) throw new IOException("multiple MP4 tracks unsupported");
                    trackId = i(b.data + 4); defaultSize = i(b.data + 16);
                }
                default -> { }
            }
        }
    }
    private void descriptors(int from, int to, int depth) throws IOException {
        if (depth > 4) throw new IOException("MP4 descriptor nesting limit");
        int p = from;
        while (p < to) {
            int tag = bytes[p++] & 255, len = 0, count = 0, part;
            do {
                if (p >= to || ++count > 4) throw new IOException("invalid AAC descriptor");
                part = bytes[p++] & 255; len = (len << 7) | (part & 127);
            } while ((part & 128) != 0);
            int end = p + len;
            if (len < 0 || end > to) throw new IOException("truncated AAC descriptor");
            if (tag == 3) {
                if (len < 3) throw new IOException("invalid ES descriptor");
                int flags = bytes[p + 2] & 255, start = p + 3;
                if ((flags & 128) != 0) start += 2;
                if ((flags & 64) != 0) { if (start >= end) throw new IOException("invalid ES URL"); start += 1 + (bytes[start] & 255); }
                if ((flags & 32) != 0) start += 2;
                if (start > end) throw new IOException("invalid ES descriptor flags");
                descriptors(start, end, depth + 1);
            } else if (tag == 4) {
                if (len < 13 || (bytes[p] & 255) != 0x40) throw new IOException("non-AAC MP4 unsupported");
                descriptors(p + 13, end, depth + 1);
            } else if (tag == 5) {
                if (len < 2 || len > 64 || config != null) throw new IOException("invalid AAC decoder config");
                config = Arrays.copyOfRange(bytes, p, end);
            }
            p = end;
        }
    }
    private Audio parse() throws IOException {
        List<Box> top = boxes(0, bytes.length);
        init(top, 0);
        if (config == null || trackId == 0) throw new IOException("missing fragmented AAC initialization");
        List<byte[]> frames = new ArrayList<>();
        for (int index = 0; index < top.size(); index++) {
            Box moof = top.get(index);
            if (!moof.type.equals("moof")) continue;
            Box mdat = index + 1 < top.size() ? top.get(index + 1) : null;
            if (mdat == null || !mdat.type.equals("mdat")) throw new IOException("MP4 fragment missing adjacent mdat");
            int cursor = mdat.data, size = defaultSize;
            List<Box> trafs = boxes(moof.data, moof.end).stream().filter(b -> b.type.equals("traf")).toList();
            if (trafs.size() != 1) throw new IOException("multi-track MP4 fragment unsupported");
            for (Box b : boxes(trafs.getFirst().data, trafs.getFirst().end)) {
                if (b.type.equals("tfhd")) {
                    int flags = i(b.data) & 0xffffff;
                    if (i(b.data + 4) != trackId || (flags & 1) != 0) throw new IOException("unsupported MP4 fragment base/track");
                    int p = b.data + 8;
                    if ((flags & 2) != 0) p += 4;
                    if ((flags & 8) != 0) p += 4;
                    if ((flags & 16) != 0) { size = i(p); p += 4; }
                    if (p > b.end) throw new IOException("truncated tfhd");
                } else if (b.type.equals("trun")) {
                    int flags = i(b.data) & 0xffffff, count = i(b.data + 4), p = b.data + 8;
                    if (count < 1 || count > 100000) throw new IOException("MP4 sample count limit");
                    if ((flags & 1) != 0) { cursor = moof.start + i(p); p += 4; }
                    if ((flags & 4) != 0) p += 4;
                    for (int n = 0; n < count; n++) {
                        if ((flags & 256) != 0) p += 4;
                        int sampleSize = size;
                        if ((flags & 512) != 0) { sampleSize = i(p); p += 4; }
                        if ((flags & 1024) != 0) p += 4;
                        if ((flags & 2048) != 0) p += 4;
                        if (p > b.end || sampleSize < 1 || sampleSize > 65536 || cursor < mdat.data ||
                                (long)cursor + sampleSize > mdat.end || frames.size() >= 100000)
                            throw new IOException("invalid MP4 sample bounds");
                        frames.add(Arrays.copyOfRange(bytes, cursor, cursor + sampleSize)); cursor += sampleSize;
                    }
                }
            }
            if (cursor != mdat.end) throw new IOException("unconsumed MP4 media bytes");
        }
        if (frames.isEmpty()) throw new IOException("empty fragmented AAC");
        return new Audio(config, List.copyOf(frames));
    }
}
