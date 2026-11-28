package com.ashley.etchedhostedaudio;

import com.ashley.etchedhostedaudio.audio.HostedAudio;
import com.sun.net.httpserver.HttpServer;
import gg.moonflower.etched.api.sound.AbstractOnlineSoundInstance;
import gg.moonflower.etched.api.sound.source.AudioSource;
import gg.moonflower.etched.api.util.DownloadProgressListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Development-only test: real Etched getStream and decoded PCM before server EOF. No world or audible sound. */
public final class HostedSmoke {
    private static final DownloadProgressListener LISTENER=new DownloadProgressListener() {
        public void progressStartRequest(Component c) { }
        public void progressStartDownload(float size) { }
        public void progressStagePercentage(int p) { }
        public void progressStartLoading() { }
        public void onSuccess() { }
        public void onFail() { throw new IllegalStateException("Etched audio preparation failed"); }
    };
    public static void run() {
        HttpServer server=null;
        CountDownLatch decoded=new CountDownLatch(1), finished=new CountDownLatch(1);
        try {
            Files.createDirectories(Path.of("etched-sounds"));
            int dataSize=16000*8*2;
            ByteBuffer data=ByteBuffer.allocate(dataSize+44).order(ByteOrder.LITTLE_ENDIAN);
            data.put("RIFF".getBytes()).putInt(dataSize+36).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1);
            data.putInt(16000).putInt(32000).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(dataSize);
            for(int i=0;i<dataSize/2;i++) data.putShort((short)(Math.sin(i*2*Math.PI*440/16000)*12000));
            byte[] wav=data.array(); AtomicInteger requests=new AtomicInteger();
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/audio/tone.wav",exchange->{
                requests.incrementAndGet();
                try(exchange) {
                    exchange.sendResponseHeaders(200,wav.length);
                    exchange.getResponseBody().write(wav,0,81920); exchange.getResponseBody().flush();
                    try { if(!decoded.await(8,TimeUnit.SECONDS)) throw new java.io.IOException("decoder did not consume early audio"); }
                    catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new java.io.IOException(e); }
                    exchange.getResponseBody().write(wav,81920,wav.length-81920);
                } finally { finished.countDown(); }
            });
            server.start();
            String prefix="http://127.0.0.1:"+server.getAddress().getPort()+"/audio/";
            Path config=Path.of("hosted-smoke-config"); Files.createDirectories(config);
            Files.writeString(config.resolve("etched-hosted-audio.properties"),"allowedPrefixes="+prefix+"\ncacheMiB=128\n");
            Path isolatedCache=Path.of("hosted-smoke-cache-"+java.util.UUID.randomUUID());
            HostedAudio.configure(config,isolatedCache);
            String url=prefix+"tone.wav";
            var instance=new AbstractOnlineSoundInstance(url,"Original tone",16,SoundSource.RECORDS,LISTENER,AudioSource.AudioFileType.FILE,false) { };
            var sound=new AbstractOnlineSoundInstance.OnlineSound(ResourceLocation.fromNamespaceAndPath("etchedhostedaudio","test_tone"),url,16,LISTENER,AudioSource.AudioFileType.FILE,false);
            try(var stream=instance.getStream(null,sound,false).get(10,TimeUnit.SECONDS)) {
                ByteBuffer first=stream.read(8192);
                if(!first.hasRemaining() || finished.getCount()!=1) throw new AssertionError("not progressive");
                boolean nonzero=false; while(first.hasRemaining()) nonzero |= first.get()!=0;
                if(!nonzero) throw new AssertionError("no decoded PCM");
                decoded.countDown();
                while(stream.read(8192).hasRemaining()) { }
            }
            if(!finished.await(3,TimeUnit.SECONDS)) throw new AssertionError("host did not finish");
            try(var stream=instance.getStream(null,sound,false).get(10,TimeUnit.SECONDS)) {
                if(!stream.read(8192).hasRemaining()) throw new AssertionError("cached decode empty");
            }
            if(requests.get()!=1) throw new AssertionError("second playback downloaded again");
            byte[] ogg;
            try(var fixture=HostedSmoke.class.getResourceAsStream("/audio/tone.ogg")) { ogg=fixture.readAllBytes(); }
            CountDownLatch oggDecoded=new CountDownLatch(1), oggFinished=new CountDownLatch(1);
            AtomicInteger oggRequests=new AtomicInteger();
            server.createContext("/audio/tone.ogg",exchange->{
                oggRequests.incrementAndGet();
                try(exchange) {
                    exchange.sendResponseHeaders(200,ogg.length); exchange.getResponseBody().write(ogg,0,81920); exchange.getResponseBody().flush();
                    try { if(!oggDecoded.await(8,TimeUnit.SECONDS)) throw new java.io.IOException("OGG did not decode early"); }
                    catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new java.io.IOException(e); }
                    exchange.getResponseBody().write(ogg,81920,ogg.length-81920);
                } finally { oggFinished.countDown(); }
            });
            String oggUrl=prefix+"tone.ogg";
            var oggSound=new AbstractOnlineSoundInstance.OnlineSound(ResourceLocation.fromNamespaceAndPath("etchedhostedaudio","test_ogg"),oggUrl,16,LISTENER,AudioSource.AudioFileType.FILE,false);
            try(var stream=instance.getStream(null,oggSound,false).get(10,TimeUnit.SECONDS)) {
                ByteBuffer first=stream.read(8192); boolean nonzero=false;
                while(first.hasRemaining()) nonzero|=first.get()!=0;
                if(!nonzero || oggFinished.getCount()!=1) throw new AssertionError("OGG not progressive");
                oggDecoded.countDown(); while(stream.read(8192).hasRemaining()) { }
            }
            try(var stream=instance.getStream(null,oggSound,false).get(10,TimeUnit.SECONDS)) {
                if(!stream.read(8192).hasRemaining()) throw new AssertionError("cached OGG decode empty");
            }
            if(oggRequests.get()!=1) throw new AssertionError("OGG downloaded again");
            String result="PASS: NeoForge 21.1.255 + Etched 5.1.0 actual getStream; WAV and OGG nonzero PCM before HTTP EOF; repeated playback uses cache (one HTTP request per track). Not audible playback.";
            Files.writeString(Path.of("hosted-integration-result.txt"),result); System.out.println(result);
        } catch(Exception e) { throw new RuntimeException("Hosted integration smoke failed",e); }
        finally { decoded.countDown(); if(server!=null) server.stop(0); }
    }
}
