package com.ashley.etchedhostedaudio.audio;

import com.google.gson.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Opt-in real requests. No signed URLs, IDs, authorization values or audio are persisted. */
public final class LiveCheck {
    public static void main(String[] args) throws Exception {
        for (String name : new String[]{"owlcityofficial/fireflies", "forss/flickermood"}) {
            BoundedHttp http = new BoundedHttp(Proxy.NO_PROXY);
            String id = SoundCloudAudio.publicClientId(http);
            String url = "https://soundcloud.com/" + name;
            JsonObject metadata = SoundCloudAudio.json(http.get(URI.create("https://api-v2.soundcloud.com/resolve?url=" + SoundCloudAudio.encode(url) + "&client_id=" + SoundCloudAudio.encode(id)), 2 * 1024 * 1024));
            System.out.println(name + " metadata=200 policy=" + SoundCloudAudio.string(metadata,"policy", "missing"));
            for (JsonElement entry : metadata.getAsJsonObject("media").getAsJsonArray("transcodings")) {
                JsonObject t = entry.getAsJsonObject(), f = t.getAsJsonObject("format");
                String format = SoundCloudAudio.string(f,"protocol", "?") + " " + SoundCloudAudio.string(f,"mime_type", "?");
                try {
                    URI endpoint = SoundCloudAudio.query(SoundCloudAudio.safeUri(t.get("url").getAsString()), "client_id=" + SoundCloudAudio.encode(id));
                    JsonObject resolved = SoundCloudAudio.json(http.get(endpoint, 1024 * 1024));
                    System.out.println("  " + format + " resolution=200");
                    if (!format.startsWith("progressive")) {
                        byte[] manifest = http.get(SoundCloudAudio.safeUri(resolved.get("url").getAsString()), 1024 * 1024);
                        String text = new String(manifest, StandardCharsets.UTF_8);
                        for (String line : text.split("\\r?\\n")) {
                            if (line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-MAP:")) {
                                System.out.println("    " + line.replaceAll("URI=\"[^\"]*\"", "URI=\"[redacted]\""));
                            }
                        }
                        try {
                            Hls.Playlist p = Hls.parse(URI.create("https://example.com/playlist"), manifest);
                            System.out.println("    ordinary playlist segments=" + p.segments().size() + " variants=" + p.variants().size());
                        } catch (Exception e) { System.out.println("    playlist=" + e.getMessage()); }
                    }
                } catch (Exception e) { System.out.println("  " + format + " " + e.getMessage()); }
            }
            try {
                AudioData audio = SoundCloudAudio.load(url, Proxy.NO_PROXY);
                System.out.println("  full download + decoder validation PASS bytes=" + audio.size());
            } catch (Exception e) { System.out.println("  full playback preparation FAIL " + e.getMessage()); }
            // Force AAC on ordinary control stream, independent of MP3 preference.
            if (name.startsWith("forss")) {
                try {
                    JsonArray ts = metadata.getAsJsonObject("media").getAsJsonArray("transcodings");
                    ts.asList().removeIf(e -> !e.getAsJsonObject().getAsJsonObject("format").get("mime_type").getAsString().startsWith("audio/mp4") ||
                            !e.getAsJsonObject().getAsJsonObject("format").get("protocol").getAsString().equals("hls"));
                    BoundedHttp aacHttp = new BoundedHttp(Proxy.NO_PROXY);
                    AudioData audio = SoundCloudAudio.load(url, id, (uri, max) -> uri.getPath().equals("/resolve") ? metadata.toString().getBytes(StandardCharsets.UTF_8) : aacHttp.get(uri, max), Mp3::decode);
                    System.out.println("  forced ordinary AAC decode PASS WAV bytes=" + audio.size());
                } catch (Exception e) { System.out.println("  forced ordinary AAC decode FAIL " + e.getMessage()); }
            }
        }
    }
}
