package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Finite ordinary media playlists only; never fetch encryption keys. */
public final class Hls {
    public record Playlist(List<URI> segments, List<URI> variants, URI init) {}
    public static Playlist parse(URI base, byte[] bytes) throws IOException {
        String text = new String(bytes, StandardCharsets.UTF_8).strip();
        if (!text.startsWith("#EXTM3U")) throw new IOException("invalid HLS header");
        List<URI> segments = new ArrayList<>(), variants = new ArrayList<>();
        boolean variant = false, end = false;
        URI init = null;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.strip();
            if (line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:")) {
                if (!line.matches("#EXT-X-KEY:METHOD=NONE\\s*"))
                    throw new IOException("encrypted HLS unsupported (no keys requested)");
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                var m = java.util.regex.Pattern.compile("^#EXT-X-MAP:URI=\"([^\"]+)\"$").matcher(line);
                if (!m.matches() || init != null) throw new IOException("unsupported HLS initialization map");
                try { init = SoundCloudAudio.safeUri(base.resolve(m.group(1)).toString()); }
                catch (RuntimeException e) { throw new IOException("malformed HLS map"); }
            }
            if (line.startsWith("#EXT-X-BYTERANGE") ||
                line.startsWith("#EXT-X-DISCONTINUITY") || line.startsWith("#EXT-X-GAP"))
                throw new IOException("unsupported HLS container/range/discontinuity");
            if (line.startsWith("#EXT-X-STREAM-INF:")) { variant = true; continue; }
            if (line.equals("#EXT-X-ENDLIST")) end = true;
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                URI uri = base.resolve(line);
                if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                    throw new IOException("unsafe HLS URI");
                (variant ? variants : segments).add(uri);
                variant = false;
            } catch (IllegalArgumentException e) { throw new IOException("malformed HLS URI"); }
            if (segments.size() > 400 || variants.size() > 8) throw new IOException("HLS entry limit");
        }
        if (!variants.isEmpty() && !segments.isEmpty()) throw new IOException("mixed HLS playlist");
        if (variants.isEmpty() && (!end || segments.isEmpty())) throw new IOException("non-finite or empty HLS unsupported");
        if (variant) throw new IOException("missing HLS variant");
        return new Playlist(List.copyOf(segments), List.copyOf(variants), init);
    }
    public static byte[] download(URI uri, SoundCloudAudio.Transport http, int depth) throws IOException {
        return audio(uri, http, depth).toArray();
    }
    /** Segments are kept as separate chunks: no growing buffer and no final concatenation copy. */
    public static AudioData audio(URI uri, SoundCloudAudio.Transport http, int depth) throws IOException {
        if (depth > 2) throw new IOException("HLS nesting limit");
        Playlist p = parse(uri, http.get(uri, 1024 * 1024));
        if (!p.variants().isEmpty()) {
            for (URI variant : p.variants()) {
                try { return audio(variant, http, depth + 1); }
                catch (IOException ignored) { }
            }
            throw new IOException("no supported HLS variant");
        }
        AudioData.Builder out = new AudioData.Builder();
        if (p.init() != null) out.add(http.get(p.init(), 1024 * 1024));
        for (URI segment : p.segments()) {
            long left = SoundCloudAudio.MAX_BYTES - out.size();
            if (left <= 0) throw new IOException("response size limit");
            out.add(http.get(segment, (int) Math.min(16 * 1024 * 1024, left)));
        }
        return out.build();
    }
}
