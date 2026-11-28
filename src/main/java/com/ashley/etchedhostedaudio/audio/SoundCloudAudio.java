package com.ashley.etchedhostedaudio.audio;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

public final class SoundCloudAudio {
    public static final int MAX_BYTES = 100 * 1024 * 1024;
    public interface Transport { byte[] get(URI uri, int max) throws IOException; }
    public interface AudioValidator { AudioData decode(AudioData audio, boolean aac) throws IOException; }
    public record Candidate(URI endpoint, boolean hls, boolean aac, boolean encrypted) {}
    private static volatile String clientId;
    private static volatile long idExpires;
    private static final Pattern SCRIPTS = Pattern.compile("https://[A-Za-z0-9.-]+/assets/[a-f0-9-]+\\.js");
    private static final Pattern ID = Pattern.compile("[,\\{]client_id:\"([A-Za-z0-9_-]+)\"");

    public static boolean matches(String url) {
        try {
            URI uri = URI.create(url);
            String h = uri.getHost();
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) && uri.getUserInfo() == null && h != null &&
                    (h.equalsIgnoreCase("soundcloud.com") || h.toLowerCase(Locale.ROOT).endsWith(".soundcloud.com"));
        } catch (RuntimeException e) { return false; }
    }
    public static AudioData load(String url, Proxy proxy) throws IOException {
        BoundedHttp http = new BoundedHttp(proxy);
        try {
            String id = publicClientId(http);
            AudioData audio;
            try { audio = load(url, id, http, Mp3::decode); }
            catch (BoundedHttp.Status e) {
                if (e.code != 401 && e.code != 403) throw e;
                clientId = null; idExpires = 0;
                audio = load(url, publicClientId(http), http, Mp3::decode);
            }
            http.check();
            return audio;
        } catch (BoundedHttp.Status e) {
            if (e.code == 401 || e.code == 403) { clientId = null; idExpires = 0; }
            throw e;
        } catch (RuntimeException e) { throw new IOException("malformed SoundCloud data"); }
    }
    /** No account cookies, OAuth credentials, restricted-stream transformations or key retrieval. */
    public static synchronized String publicClientId(Transport http) throws IOException {
        if (clientId != null && System.currentTimeMillis() < idExpires) return clientId;
        String page = new String(http.get(URI.create("https://soundcloud.com"), 2 * 1024 * 1024), StandardCharsets.UTF_8);
        Matcher scripts = SCRIPTS.matcher(page);
        List<String> urls = new ArrayList<>();
        while (scripts.find() && urls.size() < 16) urls.add(scripts.group());
        Collections.reverse(urls);
        for (String script : urls) {
            Matcher m = ID.matcher(new String(http.get(URI.create(script), 8 * 1024 * 1024), StandardCharsets.UTF_8));
            if (m.find()) {
                clientId = m.group(1); idExpires = System.currentTimeMillis() + 3600000;
                return clientId;
            }
        }
        throw new IOException("public client ID unavailable");
    }
    public static AudioData load(String url, String id, Transport http, AudioValidator validator) throws IOException {
        URI metadata = URI.create("https://api-v2.soundcloud.com/resolve?url=" + encode(url) + "&client_id=" + encode(id));
        List<String> errors = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            JsonObject track = json(http.get(metadata, 2 * 1024 * 1024));
            List<Candidate> candidates = candidates(track);
            boolean expired = false;
            for (Candidate c : candidates) {
                if (c.encrypted) { if (pass == 0) errors.add("encrypted HLS unsupported"); continue; }
                String kind = (c.aac ? "AAC" : "MP3") + (c.hls ? " HLS" : " progressive");
                try {
                    String auth = string(track, "track_authorization", "");
                    URI endpoint = query(c.endpoint, "client_id=" + encode(id) +
                            (auth.isEmpty() ? "" : "&track_authorization=" + encode(auth)));
                    JsonObject resolution = json(http.get(endpoint, 1024 * 1024));
                    URI stream = safeUri(string(resolution, "url", ""));
                    AudioData bytes = c.hls ? Hls.audio(stream, http, 0) : AudioData.of(http.get(stream, MAX_BYTES));
                    return validator.decode(bytes, c.aac);
                } catch (BoundedHttp.Status e) {
                    expired |= e.code == 401 || e.code == 403 || e.code == 404 || e.code == 410;
                    errors.add(kind + " HTTP " + e.code);
                } catch (IOException e) { errors.add(kind + " " + safeDiagnostic(e)); }
                catch (RuntimeException e) { errors.add(kind + " malformed response"); }
            }
            // Refresh original metadata/resolution once; never retry a persisted signed URL.
            if (!expired) break;
        }
        throw new IOException("no playable public stream: " + String.join("; ", errors));
    }
    private static String safeDiagnostic(IOException e) {
        // Only internal errors have fixed text; arbitrary third-party messages are suppressed.
        String s = e.getMessage();
        if (s == null || s.contains("://") || s.contains("?") || s.length() > 100) return "download/decode failed";
        return s;
    }
    public static List<Candidate> candidates(JsonObject track) throws IOException {
        try {
            if (!"track".equals(string(track, "kind", ""))) throw new IOException("metadata is not a track");
            if (!track.has("streamable") || !track.get("streamable").isJsonPrimitive() ||
                !track.get("streamable").getAsJsonPrimitive().isBoolean() || !track.get("streamable").getAsBoolean())
                throw new IOException("track unavailable or not streamable");
            String policy = string(track, "policy", "");
            if (!Set.of("ALLOW", "MONETIZE").contains(policy)) throw new IOException("restricted or unknown track policy");
            JsonArray transcodings = track.getAsJsonObject("media").getAsJsonArray("transcodings");
            if (transcodings == null || transcodings.size() > 64) throw new IOException("invalid transcoding metadata");
            List<Candidate> out = new ArrayList<>();
            for (JsonElement item : transcodings) {
                try {
                    JsonObject t = item.getAsJsonObject(), f = t.getAsJsonObject("format");
                    if (t.has("snipped") && t.get("snipped").getAsBoolean()) continue;
                    String mime = string(f, "mime_type", "").toLowerCase(Locale.ROOT);
                    String protocol = string(f, "protocol", "").toLowerCase(Locale.ROOT);
                    boolean aac = mime.startsWith("audio/mp4") || mime.startsWith("audio/aac");
                    if (!aac && !mime.startsWith("audio/mpeg")) continue;
                    boolean encrypted = protocol.equals("encrypted_hls") || protocol.startsWith("ctr-") || protocol.startsWith("cbc-");
                    boolean hls = protocol.equals("hls") || encrypted;
                    if (!hls && !protocol.equals("progressive")) continue;
                    out.add(new Candidate(safeUri(string(t, "url", "")), hls, aac, encrypted));
                } catch (RuntimeException | IOException ignored) { /* skip one malformed transcoding */ }
            }
            out.sort(Comparator.comparingInt(c -> (c.encrypted ? 4 : c.aac ? 2 : 0) + (c.hls ? 1 : 0)));
            if (out.isEmpty()) throw new IOException("no supported transcoding metadata");
            return out.stream().distinct().limit(12).toList();
        } catch (RuntimeException e) { throw new IOException("missing or malformed metadata"); }
    }
    public static JsonObject json(byte[] bytes) throws IOException {
        try { return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject(); }
        catch (RuntimeException e) { throw new IOException("malformed JSON response"); }
    }
    static String string(JsonObject obj, String key, String fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : fallback;
    }
    static URI safeUri(String url) throws IOException {
        try {
            URI u = URI.create(url);
            if (!"https".equals(u.getScheme()) || u.getHost() == null || u.getUserInfo() != null) throw new IOException("unsafe stream URI");
            return u;
        } catch (RuntimeException e) { throw new IOException("malformed stream URI"); }
    }
    static URI query(URI uri, String query) { return URI.create(uri + (uri.getRawQuery() == null ? "?" : "&") + query); }
    static String encode(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
