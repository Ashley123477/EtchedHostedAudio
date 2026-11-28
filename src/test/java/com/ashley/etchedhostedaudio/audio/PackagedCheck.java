package com.ashley.etchedhostedaudio.audio;

import java.nio.file.*;
import java.util.zip.*;

/** Run with the release JAR rather than sourceSets.main.output. */
public final class PackagedCheck {
    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args[0]);
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.stream().anyMatch(e -> e.getName().startsWith("net/sourceforge/jaad/") || e.getName().startsWith("META-INF/services/")))
                throw new AssertionError("unrelocated decoder or global service provider");
            if (zip.getEntry("com/ashley/etchedhostedaudio/internal/jaad/aac/Decoder.class") == null)
                throw new AssertionError("missing bundled decoder");
            if (zip.getEntry("com/ashley/etchedhostedaudio/SmokeClient.class") != null || zip.getEntry("com/ashley/etchedhostedaudio/HostedSmoke.class") != null || zip.getEntry("com/ashley/etchedhostedaudio/ServerSmoke.class") != null || zip.getEntry("com/ashley/etchedhostedaudio/PlaybackSmoke.class") != null)
                throw new AssertionError("development smoke test in release");
            if (zip.getEntry("META-INF/neoforge.mods.toml") == null || zip.getEntry("etchedhostedaudio.mixins.json") == null)
                throw new AssertionError("missing loader metadata");
            for (String fix : new String[]{"AsyncStreamCloseMixin", "ChannelStreamOwnershipMixin"}) {
                if (zip.getEntry("com/ashley/etchedhostedaudio/mixin/" + fix + ".class") == null)
                    throw new AssertionError("missing stream cleanup fix " + fix);
            }
            String metadata = new String(zip.getInputStream(zip.getEntry("META-INF/neoforge.mods.toml")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!metadata.contains("modId=\"etchedhostedaudio\"") || !metadata.contains("displayName=\"Etched Hosted Audio\"") || !metadata.contains("versionRange=\"[5.1.0]\""))
                throw new AssertionError("incorrect renamed identity or Etched compatibility");
            if (zip.stream().anyMatch(e -> e.getName().contains("etchedsoundcloudfix") || e.getName().startsWith("audio/") || e.getName().startsWith("assets/etched/")))
                throw new AssertionError("old identity, audio fixtures or upstream assets in release");
            if (zip.getEntry("etched-hosted-audio.png") == null || zip.getEntry("com/ashley/etchedhostedaudio/client/HostedAudioScreen.class") == null || zip.getEntry("assets/etchedhostedaudio/lang/en_us.json") == null)
                throw new AssertionError("missing logo, client screen or translations");
        }
        for (String fixture : new String[]{"aac", "mp4"}) {
            byte[] bytes = Files.readAllBytes(Path.of("src/test/resources/audio/tone." + fixture));
            if (Aac.wav(bytes).length < 20000) throw new AssertionError("bundled AAC decode failed");
        }
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var requests=new java.util.concurrent.atomic.AtomicInteger();
        byte[] tone=Files.readAllBytes(Path.of("src/test/resources/audio/tone.mp3"));
        server.createContext("/audio/tone.mp3",exchange->{try(exchange){requests.incrementAndGet(); exchange.sendResponseHeaders(200,tone.length); exchange.getResponseBody().write(tone);}});
        server.start();
        String prefix="http://127.0.0.1:"+server.getAddress().getPort()+"/audio/";
        Path cachePath=Files.createTempDirectory(Path.of("build"),"packaged-hosted-cache-");
        try {
            for(int i=0;i<2;i++) try(var cache=new ProgressiveCache(cachePath,java.util.List.of(ProgressiveCache.prefix(prefix)),128L*1024*1024);
                    var stream=cache.open(prefix+"tone.mp3").get(3,java.util.concurrent.TimeUnit.SECONDS)) {
                if(!java.util.Arrays.equals(tone,stream.readAllBytes())) throw new AssertionError("packaged hosted cache audio mismatch");
            }
            if(requests.get()!=1) throw new AssertionError("packaged cache did not persist across restart");
        } finally { server.stop(0); }
        System.out.println("PASS: release JAR bundled ADTS/fMP4 decoder, hosted download/persistent reuse, loader metadata, no global SPI, no smoke code");
    }
}
