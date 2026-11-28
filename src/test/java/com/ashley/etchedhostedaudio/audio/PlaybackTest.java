package com.ashley.etchedhostedaudio.audio;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sound.sampled.*;
import static org.junit.jupiter.api.Assertions.*;

class PlaybackTest {
    static byte[] text(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] fixture(String name) throws IOException {
        try (InputStream in = PlaybackTest.class.getResourceAsStream("/audio/tone." + name)) { return in.readAllBytes(); }
    }
    static String candidate(String endpoint, String mime, String protocol) {
        return "{\"url\":\"https://api.soundcloud.com/" + endpoint + "\",\"format\":{\"mime_type\":\"" + mime + "\",\"protocol\":\"" + protocol + "\"}}";
    }
    static byte[] metadata(String... candidates) {
        return text("{\"kind\":\"track\",\"streamable\":true,\"policy\":\"MONETIZE\",\"track_authorization\":\"secret\",\"media\":{\"transcodings\":[" + String.join(",", candidates) + "]}}");
    }
    @Test void failedEndpointFallsBackToSecondRealMp3() throws Exception {
        List<String> calls = new ArrayList<>();
        byte[] mp3 = fixture("mp3");
        SoundCloudAudio.Transport t = (u, max) -> {
            calls.add(u.getPath());
            return switch (u.getPath()) {
                case "/resolve" -> metadata(candidate("bad", "audio/mpeg", "progressive"), candidate("good", "audio/mpeg", "progressive"));
                case "/bad" -> throw new BoundedHttp.Status(404);
                case "/good" -> text("{\"url\":\"https://cdn.soundcloud.com/audio?signature=secret\"}");
                default -> mp3;
            };
        };
        assertArrayEquals(mp3, SoundCloudAudio.load("https://soundcloud.com/test/track", "id", t, Mp3::decode).toArray());
        assertEquals(List.of("/resolve", "/bad", "/good", "/audio"), calls);
    }
    @Test void successfulResolutionButBadAudioFallsBackToAac() throws Exception {
        byte[] aac = fixture("mp4");
        SoundCloudAudio.Transport t = (u, max) -> switch(u.getPath()) {
            case "/resolve" -> metadata(candidate("bad", "audio/mpeg", "progressive"), candidate("aac", "audio/mp4", "hls"));
            case "/bad" -> text("{\"url\":\"https://cdn.soundcloud.com/bad-audio\"}");
            case "/bad-audio" -> text("not audio despite 200");
            case "/aac" -> text("{\"url\":\"https://cdn.soundcloud.com/list\"}");
            case "/list" -> text("#EXTM3U\npart.mp4\n#EXT-X-ENDLIST\n");
            default -> aac;
        };
        byte[] wav = SoundCloudAudio.load("https://soundcloud.com/test/track", "id", t, Mp3::decode).toArray();
        assertTrue(wav.length > 44);
        assertEquals("RIFF", new String(wav,0,4,StandardCharsets.US_ASCII));
    }
    @Test void expiredSignedUrlGetsFreshMetadataOnce() throws Exception {
        AtomicInteger generations = new AtomicInteger();
        byte[] mp3 = fixture("mp3");
        SoundCloudAudio.Transport t = (u, max) -> switch(u.getPath()) {
            case "/resolve" -> { generations.incrementAndGet(); yield metadata(candidate("endpoint", "audio/mpeg", "progressive")); }
            case "/endpoint" -> text("{\"url\":\"https://cdn.soundcloud.com/" + (generations.get() == 1 ? "expired" : "fresh") + "\"}");
            case "/expired" -> throw new BoundedHttp.Status(403);
            default -> mp3;
        };
        assertArrayEquals(mp3, SoundCloudAudio.load("https://soundcloud.com/test/track", "id", t, Mp3::decode).toArray());
        assertEquals(2, generations.get());
    }
    @Test void permanent404IsBoundedAndRedacted() {
        AtomicInteger endpoints = new AtomicInteger();
        SoundCloudAudio.Transport t = (u, max) -> {
            if (u.getPath().equals("/resolve")) return metadata(candidate("secret", "audio/mpeg", "progressive"));
            endpoints.incrementAndGet(); throw new BoundedHttp.Status(404);
        };
        IOException error = assertThrows(IOException.class, () -> SoundCloudAudio.load("https://soundcloud.com/test/track", "token", t, Mp3::decode));
        assertEquals(2, endpoints.get());
        assertTrue(error.getMessage().contains("HTTP 404"));
        assertFalse(error.getMessage().contains("secret")); assertFalse(error.getMessage().contains("token"));
        assertNull(error.getCause());
    }
    @Test void restrictedAndPreviewTracksNeverFetchAudio() {
        for (String policy : List.of("BLOCK", "SNIP", "SUB_HIGH_TIER", "UNKNOWN")) {
            AtomicInteger count = new AtomicInteger();
            SoundCloudAudio.Transport t = (u, max) -> { count.incrementAndGet(); return text(new String(metadata(candidate("audio", "audio/mpeg", "hls")),StandardCharsets.UTF_8).replace("MONETIZE",policy)); };
            assertThrows(IOException.class, () -> SoundCloudAudio.load("https://soundcloud.com/test/track", "id", t, Mp3::decode));
            assertEquals(1,count.get());
        }
    }
    @Test void missingMalformedAndUnavailableMetadata() {
        for (String json : List.of("{}", "[]", "null", "bad json", "{\"kind\":\"track\",\"streamable\":false}",
                "{\"kind\":\"track\",\"streamable\":true,\"policy\":\"ALLOW\"}"))
            assertThrows(IOException.class, () -> SoundCloudAudio.load("https://soundcloud.com/test/track", "id", (u,max)->text(json), Mp3::decode));
    }
    @Test void malformedCandidateDoesNotDiscardValidCandidate() throws Exception {
        JsonObject obj = SoundCloudAudio.json(metadata(candidate("ok", "audio/mpeg", "hls")));
        obj.getAsJsonObject("media").getAsJsonArray("transcodings").add(new JsonPrimitive("bad"));
        assertEquals(1, SoundCloudAudio.candidates(obj).size());
    }
    @Test void encryptedProtocolNeverRequestsEndpointOrKey() {
        AtomicInteger requests = new AtomicInteger();
        SoundCloudAudio.Transport t = (u,max)-> { requests.incrementAndGet(); return metadata(candidate("drm", "audio/mp4", "cbc-encrypted-hls")); };
        assertThrows(IOException.class, () -> SoundCloudAudio.load("https://soundcloud.com/test/track", "id", t, Mp3::decode));
        assertEquals(1, requests.get());
    }
    @Test void encryptedOrdinaryPlaylistFailsBeforeAnySegmentOrKeyFetch() {
        AtomicInteger requests = new AtomicInteger();
        IOException error = assertThrows(IOException.class, () -> Hls.download(URI.create("https://cdn.soundcloud.com/list"), (u,max)-> {
            requests.incrementAndGet(); return text("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"https://drm.example/key\"\npart\n#EXT-X-ENDLIST");
        },0));
        assertTrue(error.getMessage().contains("encrypted")); assertEquals(1,requests.get());
    }
    @Test void relativeSegmentsAndMapPreserveOrder() throws Exception {
        List<String> calls = new ArrayList<>();
        byte[] bytes = Hls.download(URI.create("https://cdn.soundcloud.com/a/list"),(u,max)-> {
            calls.add(u.getPath());
            return u.getPath().endsWith("list") ? text("#EXTM3U\n#EXT-X-MAP:URI=\"../init\"\n1\n2\n#EXT-X-ENDLIST") : text(u.getPath());
        },0);
        assertEquals(List.of("/a/list","/init","/a/1","/a/2"),calls);
        assertEquals("/init/a/1/a/2",new String(bytes,StandardCharsets.UTF_8));
    }
    @Test void masterPlaylistCanFallBackFromFailedVariant() throws Exception {
        byte[] bytes = Hls.download(URI.create("https://cdn.soundcloud.com/master"),(u,max)-> switch(u.getPath()) {
            case "/master" -> text("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000\nbad\n#EXT-X-STREAM-INF:BANDWIDTH=64000\ngood");
            case "/bad" -> throw new BoundedHttp.Status(404);
            case "/good" -> text("#EXTM3U\nsegment\n#EXT-X-ENDLIST");
            default -> text("audio");
        },0);
        assertArrayEquals(text("audio"),bytes);
    }
    @Test void unsupportedOrMalformedHlsFails() {
        for (String body : List.of("not a playlist", "#EXTM3U\nsegment", "#EXTM3U\n#EXT-X-ENDLIST", "#EXTM3U\nfile:///private\n#EXT-X-ENDLIST", "#EXTM3U\n#EXT-X-BYTERANGE:1@0\nsegment\n#EXT-X-ENDLIST", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1"))
            assertThrows(IOException.class,()->Hls.parse(URI.create("https://cdn.soundcloud.com/list"),text(body)));
    }
    @Test void adtsAndFragmentedMp4DecodeActualToneToPcmWav() throws Exception {
        for (String container : List.of("aac","mp4")) {
            byte[] wav = Aac.wav(fixture(container));
            try (AudioInputStream pcm = gg.moonflower.etched.api.util.WaveDataReader.getAudioInputStream(new ByteArrayInputStream(wav))) {
                assertEquals(44100,pcm.getFormat().getSampleRate()); assertEquals(2,pcm.getFormat().getChannels());
                assertEquals(16,pcm.getFormat().getSampleSizeInBits());
                byte[] samples = pcm.readAllBytes(); assertTrue(samples.length > 20000);
                assertTrue(Arrays.stream(toInts(samples)).anyMatch(n -> n != 0));
            }
        }
    }
    static int[] toInts(byte[] bytes) { int[] out=new int[bytes.length]; for(int n=0;n<bytes.length;n++)out[n]=bytes[n];return out; }
    @Test void adtsWithTrailingTagOrCutOffLastFrameKeepsDecodedAudio() throws Exception {
        byte[] adts = fixture("aac"), full = Aac.wav(adts);
        byte[] tagged = Arrays.copyOf(adts, adts.length + 128);
        System.arraycopy("TAG".getBytes(StandardCharsets.US_ASCII), 0, tagged, adts.length, 3);
        assertEquals(full.length, Aac.wav(tagged).length);
        byte[] cut = Aac.wav(Arrays.copyOf(adts, adts.length - 50));
        assertTrue(cut.length > 20000 && cut.length < full.length);
        assertThrows(IOException.class,()->Aac.wav(Arrays.copyOf(adts, 40)));
    }
    @Test void malformedTruncatedAndNonAudioAacRejected() throws Exception {
        assertThrows(IOException.class,()->Aac.wav(text("not AAC")));
        byte[] mp4 = fixture("mp4");
        assertThrows(IOException.class,()->Aac.wav(Arrays.copyOf(mp4,mp4.length-20)));
        assertThrows(IOException.class,()->Mp3.decode(text("not MP3"),false));
    }
    @Test void urlScopeDoesNotCaptureOtherProvidersOrLookalikeHosts() {
        assertTrue(SoundCloudAudio.matches("http://soundcloud.com/test/song"));
        assertTrue(SoundCloudAudio.matches("https://soundcloud.com/test/song?si=abc"));
        for(String url : List.of("https://notsoundcloud.com/x", "https://soundcloud.com.evil/x", "https://bandcamp.com/x", "file:///x", "bad URL")) assertFalse(SoundCloudAudio.matches(url));
    }
    @Test void hlsMapAndFragmentDecodeTogether() throws Exception {
        byte[] mp4 = fixture("mp4"); int split = 0;
        while (split < mp4.length && !new String(mp4,split+4,4,StandardCharsets.US_ASCII).equals("moof"))
            split += java.nio.ByteBuffer.wrap(mp4,split,4).getInt();
        assertTrue(split > 0 && split < mp4.length);
        byte[] init = Arrays.copyOfRange(mp4,0,split), media = Arrays.copyOfRange(mp4,split,mp4.length);
        byte[] joined = Hls.download(URI.create("https://cdn.soundcloud.com/list"),(u,max)->switch(u.getPath()) {
            case "/list" -> text("#EXTM3U\n#EXT-X-MAP:URI=\"init\"\nfragment\n#EXT-X-ENDLIST");
            case "/init" -> init;
            default -> media;
        },0);
        assertArrayEquals(mp4,joined);
        assertTrue(Aac.wav(joined).length > 20000);
    }
}
