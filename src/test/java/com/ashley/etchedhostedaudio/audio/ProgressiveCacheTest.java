package com.ashley.etchedhostedaudio.audio;

import com.sun.net.httpserver.*;
import gg.moonflower.etched.api.util.WaveDataReader;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class ProgressiveCacheTest {
    @TempDir Path root;
    HttpServer server;
    ExecutorService serverWorkers;
    AtomicInteger requests = new AtomicInteger();
    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        serverWorkers=Executors.newCachedThreadPool(); server.setExecutor(serverWorkers); server.start();
    }
    @AfterEach void stop() { server.stop(0); serverWorkers.shutdownNow(); }
    String url(String path) { return "http://127.0.0.1:"+server.getAddress().getPort()+"/audio/"+path; }
    ProgressiveCache cache() throws IOException { return new ProgressiveCache(root,List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024); }
    void serve(String path, byte[] data) {
        server.createContext("/audio/"+path,e -> { requests.incrementAndGet(); try(e) { e.sendResponseHeaders(200,data.length); e.getResponseBody().write(data); } });
    }
    static byte[] wav() {
        int samples=16000*8, dataSize=samples*2;
        ByteBuffer b=ByteBuffer.allocate(44+dataSize).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36+dataSize).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1);
        b.putInt(16000).putInt(32000).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(dataSize);
        for(int i=0;i<samples;i++) b.putShort((short)(Math.sin(i*2*Math.PI*440/16000)*12000));
        return b.array();
    }
    static byte[] read(ProgressiveCache cache,String url) throws Exception {
        try(InputStream in=cache.open(url).get(3,TimeUnit.SECONDS)) { return in.readAllBytes(); }
    }
    long markers() throws IOException { try(var files=Files.list(root)) { return files.filter(p->p.toString().endsWith(".properties")).count(); } }

    @Test void clearingUnusedCacheProtectsPlayingFileAndPreservesOtherFiles() throws Exception {
        String prefix = url("");
        byte[] wave = wav();
        server.createContext("/audio/tone.wav", e -> { try(e) { requests.incrementAndGet(); e.sendResponseHeaders(200, wave.length); e.getResponseBody().write(wave); } });
        Path unrelated = root.resolve("operator-note.txt"); Files.writeString(unrelated, "keep");
        try (var cache = new ProgressiveCache(root, java.util.List.of(ProgressiveCache.prefix(prefix)), 128L*1024*1024)) {
            assertArrayEquals(wave, read(cache, prefix+"tone.wav"));
            assertEquals(1, cache.status().get(3, TimeUnit.SECONDS).completedFiles());
            try (InputStream playing = cache.open(prefix+"tone.wav").get(3, TimeUnit.SECONDS)) {
                assertEquals(0, cache.clearUnused().get(3, TimeUnit.SECONDS));
                assertArrayEquals(wave, playing.readAllBytes());
            }
            assertEquals(1, cache.clearUnused().get(3, TimeUnit.SECONDS));
            assertEquals(0, cache.status().get(3, TimeUnit.SECONDS).completedFiles());
            assertEquals("keep", Files.readString(unrelated));
            assertTrue(Files.exists(root.resolve("cache.lock")));
            assertArrayEquals(wave, read(cache, prefix+"tone.wav"));
            assertEquals(2, requests.get());
        }
    }

    @Test void clearingCacheDoesNotDeleteGrowingActiveDownload() throws Exception {
        byte[] wave = wav(); CountDownLatch releaseTail = new CountDownLatch(1);
        server.createContext("/audio/tone.wav", e -> {
            try(e) {
                e.sendResponseHeaders(200, wave.length); e.getResponseBody().write(wave, 0, 81920); e.getResponseBody().flush();
                try { releaseTail.await(5, TimeUnit.SECONDS); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                e.getResponseBody().write(wave, 81920, wave.length-81920);
            }
        });
        try (var cache = cache(); InputStream playing = cache.open(url("tone.wav")).get(3, TimeUnit.SECONDS)) {
            assertEquals(wave[0]&255, playing.read());
            assertEquals(1, cache.status().get(3, TimeUnit.SECONDS).pendingDownloads());
            assertEquals(0, cache.clearUnused().get(3, TimeUnit.SECONDS));
            releaseTail.countDown();
            assertArrayEquals(Arrays.copyOfRange(wave, 1, wave.length), playing.readAllBytes());
        } finally { releaseTail.countDown(); }
    }

    @Test void decodesPcmBeforeDownloadFinishesThenReusesCacheAfterRestart() throws Exception {
        byte[] wave=wav(); CountDownLatch decoded=new CountDownLatch(1), finished=new CountDownLatch(1);
        AtomicBoolean releasedByDecode=new AtomicBoolean();
        server.createContext("/audio/tone.wav",e -> {
            requests.incrementAndGet();
            try(e) {
                e.sendResponseHeaders(200,wave.length); OutputStream out=e.getResponseBody();
                out.write(wave,0,81920); out.flush();
                try { releasedByDecode.set(decoded.await(5,TimeUnit.SECONDS)); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                out.write(wave,81920,wave.length-81920);
            } finally { finished.countDown(); }
        });
        try(ProgressiveCache cache=cache(); InputStream raw=cache.open(url("tone.wav")).get(3,TimeUnit.SECONDS);
                var pcm=WaveDataReader.getAudioInputStream(new BufferedInputStream(raw))) {
            byte[] first=pcm.readNBytes(8192);
            assertEquals(8192,first.length); assertTrue(java.util.stream.IntStream.range(0,first.length).anyMatch(i->first[i]!=0));
            assertEquals(1,finished.getCount(),"The host must still be waiting when PCM is decoded");
            decoded.countDown();
            byte[] rest=pcm.readAllBytes(); assertEquals(wave.length-44,first.length+rest.length);
            assertTrue(finished.await(3,TimeUnit.SECONDS)); assertTrue(releasedByDecode.get());
            // Wait until the completion marker is published, then reread without a request.
            awaitMarker(); assertArrayEquals(wave,read(cache,url("tone.wav"))); assertEquals(1,requests.get());
        }
        try(ProgressiveCache restarted=cache()) { assertArrayEquals(wave,read(restarted,url("tone.wav"))); }
        assertEquals(1,requests.get(),"A new cache instance must reuse completed data without HTTP");
    }
    void awaitMarker() throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(markers()==0 && System.nanoTime()<deadline) Thread.sleep(10);
        assertEquals(1,markers());
    }
    @Test void concurrentListenersShareOneTransferAndHaveIndependentPositions() throws Exception {
        byte[] wave=wav(); CountDownLatch opened=new CountDownLatch(1), release=new CountDownLatch(1);
        server.createContext("/audio/shared.wav",e -> {
            requests.incrementAndGet();
            try(e) { e.sendResponseHeaders(200,wave.length); opened.countDown();
                try { release.await(3,TimeUnit.SECONDS); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                e.getResponseBody().write(wave);
            }
        });
        try(ProgressiveCache cache=cache(); InputStream a=cache.open(url("shared.wav")).get(); InputStream b=cache.open(url("shared.wav")).get()) {
            assertTrue(opened.await(3,TimeUnit.SECONDS)); release.countDown();
            assertArrayEquals(wave,a.readAllBytes()); assertArrayEquals(wave,b.readAllBytes()); assertEquals(1,requests.get());
        }
    }
    @Test void truncatedDownloadFailsDoesNotCommitAndCanRetry() throws Exception {
        byte[] wave=wav();
        server.createContext("/audio/truncated.wav",e -> {
            int attempt=requests.incrementAndGet();
            try(e) { e.sendResponseHeaders(200,wave.length); e.getResponseBody().write(wave,0,attempt==1?81920:wave.length); }
        });
        try(ProgressiveCache cache=cache()) {
            assertThrows(IOException.class,()->read(cache,url("truncated.wav"))); assertEquals(0,markers());
            assertArrayEquals(wave,read(cache,url("truncated.wav"))); awaitMarker(); assertEquals(2,requests.get());
        }
    }
    @Test void rejectsHtmlDisguisedAsAudioAndHttpErrors() throws Exception {
        serve("bad.mp3","<html>this is not audio</html>".getBytes());
        server.createContext("/audio/missing.wav",e->{try(e){e.sendResponseHeaders(404,-1);}});
        try(ProgressiveCache cache=cache()) {
            assertThrows(IOException.class,()->read(cache,url("bad.mp3")));
            assertThrows(IOException.class,()->read(cache,url("missing.wav")));
            assertEquals(0,markers());
        }
    }
    @Test void stalledResponseIsBoundedAndNeverCommitted() throws Exception {
        server.createContext("/audio/stalled.wav",e -> {
            try(e) { e.sendResponseHeaders(200,wav().length);
                try { Thread.sleep(3000); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
        });
        try(ProgressiveCache cache=new ProgressiveCache(root,List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024,65536,Duration.ofMillis(500))) {
            assertTimeoutPreemptively(Duration.ofSeconds(3),()->assertThrows(IOException.class,()->read(cache,url("stalled.wav"))));
            assertEquals(0,markers());
        }
    }
    @Test void slowButSteadyDownloadOutlastsTheStallDeadline() throws Exception {
        byte[] wave=wav();
        server.createContext("/audio/steady.wav",e -> {
            try(e) { e.sendResponseHeaders(200,wave.length);
                int piece=wave.length/12+1;
                for(int at=0;at<wave.length;at+=piece) {
                    e.getResponseBody().write(wave,at,Math.min(piece,wave.length-at)); e.getResponseBody().flush();
                    try { Thread.sleep(100); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
                }
            }
        });
        // About 1.2 s in total, well past the 400 ms deadline, but bytes arrive every 100 ms.
        try(ProgressiveCache cache=new ProgressiveCache(root,List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024,4096,Duration.ofMillis(400))) {
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->assertArrayEquals(wave,read(cache,url("steady.wav"))));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(markers()==0 && System.nanoTime()<deadline) Thread.sleep(10);
            assertEquals(1,markers());
        }
    }
    @Test void refusesOutOfScopeRedirectWithoutRequestingDestination() throws Exception {
        AtomicInteger outside=new AtomicInteger();
        server.createContext("/audio/redirect.wav",e->{try(e){e.getResponseHeaders().set("Location","/private/file.wav?secret=do-not-log");e.sendResponseHeaders(302,-1);}});
        server.createContext("/private/file.wav",e->{outside.incrementAndGet();try(e){e.sendResponseHeaders(404,-1);}});
        try(ProgressiveCache cache=cache()) {
            IOException error=assertThrows(IOException.class,()->read(cache,url("redirect.wav")));
            assertFalse(error.toString().contains("secret")); assertEquals(0,outside.get()); assertEquals(0,markers());
        }
    }
    @Test void corruptionIsDetectedAndRefetched() throws Exception {
        byte[] wave=wav(); serve("tone.wav",wave);
        try(ProgressiveCache cache=cache()) { assertArrayEquals(wave,read(cache,url("tone.wav"))); awaitMarker(); }
        try(var files=Files.list(root)) {
            Path data=files.filter(p->p.toString().endsWith(".data")).findFirst().orElseThrow();
            byte[] corrupt=Files.readAllBytes(data); corrupt[100]^=1; Files.write(data,corrupt);
        }
        try(ProgressiveCache cache=cache()) { assertArrayEquals(wave,read(cache,url("tone.wav"))); }
        assertEquals(2,requests.get());
    }
    @Test void scopeAndStartupCleanupAndExclusiveLock() throws Exception {
        Path incomplete=root.resolve(UUID.randomUUID()+".data"); Files.writeString(incomplete,"unfinished");
        try(ProgressiveCache cache=cache()) {
            assertFalse(Files.exists(incomplete)); assertTrue(cache.matches(url("tone.mp3")));
            assertFalse(cache.matches(url("../private.wav"))); assertFalse(cache.matches(url("%2e%2e/private.wav")));
            assertFalse(cache.matches(url("tone.mp3?token=secret"))); assertFalse(cache.matches(url("other.json")));
            assertThrows(IOException.class,this::cache);
        }
        assertThrows(IllegalArgumentException.class,()->ProgressiveCache.prefix("http://example.com/audio/"));
        assertThrows(IllegalArgumentException.class,()->ProgressiveCache.prefix("not-a-url"));
    }
    @Test void closingFinalListenersFreesQueuedTransfersForReplacement() throws Exception {
        byte[] wave = wav(); CountDownLatch started = new CountDownLatch(2), releaseTail = new CountDownLatch(1);
        server.createContext("/audio/slow", e -> {
            try(e) {
                e.sendResponseHeaders(200, wave.length);
                e.getResponseBody().write(wave, 0, 81920); e.getResponseBody().flush(); started.countDown();
                try { releaseTail.await(8, TimeUnit.SECONDS); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                e.getResponseBody().write(wave, 81920, wave.length - 81920);
            }
        });
        serve("replacement.wav", wave);
        List<InputStream> stopped = new ArrayList<>();
        try (ProgressiveCache cache = cache()) {
            for (int i = 0; i < 8; i++) stopped.add(cache.open(url("slow" + i + ".wav")).get(2, TimeUnit.SECONDS));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertEquals(8, cache.status().get(2, TimeUnit.SECONDS).pendingDownloads());
            for (InputStream stream : stopped) stream.close();
            assertEquals(0, cache.status().get(2, TimeUnit.SECONDS).pendingDownloads());
            ExecutorService decoder = Executors.newSingleThreadExecutor();
            try {
                assertArrayEquals(wave, decoder.submit(() -> read(cache, url("replacement.wav"))).get(3, TimeUnit.SECONDS));
            } finally { decoder.shutdownNow(); }
        } finally { releaseTail.countDown(); for (InputStream stream : stopped) stream.close(); }
    }

    @Test void closingOnlyOneSharedReaderKeepsDownloadAndOtherListenerAlive() throws Exception {
        byte[] wave = wav(); CountDownLatch headers = new CountDownLatch(1), release = new CountDownLatch(1);
        server.createContext("/audio/shared.wav", e -> {
            try(e) {
                requests.incrementAndGet(); e.sendResponseHeaders(200, wave.length); headers.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                e.getResponseBody().write(wave);
            }
        });
        try (ProgressiveCache cache = cache(); InputStream first = cache.open(url("shared.wav")).get(); InputStream second = cache.open(url("shared.wav")).get()) {
            assertTrue(headers.await(2, TimeUnit.SECONDS));
            first.close();
            assertEquals(1, cache.status().get(2, TimeUnit.SECONDS).pendingDownloads());
            assertEquals(0, second.read(new byte[0]));
            release.countDown(); assertArrayEquals(wave, second.readAllBytes());
            assertEquals(1, requests.get());
        } finally { release.countDown(); }
    }

    @Test void realMp3DecoderProducesSamplesWhileHostWaitsForListener() throws Exception {
        byte[] tone=PlaybackTest.fixture("mp3");
        ByteArrayOutputStream source=new ByteArrayOutputStream();
        for(int i=0;i<80;i++) source.write(tone);
        byte[] mp3=source.toByteArray(); assertTrue(mp3.length>81920);
        CountDownLatch decoded=new CountDownLatch(1), finished=new CountDownLatch(1);
        server.createContext("/audio/tone.mp3",e->{try(e){
            e.sendResponseHeaders(200,mp3.length); e.getResponseBody().write(mp3,0,81920); e.getResponseBody().flush();
            try { decoded.await(5,TimeUnit.SECONDS); } catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            e.getResponseBody().write(mp3,81920,mp3.length-81920);
        } finally { finished.countDown(); }});
        try(ProgressiveCache cache=cache(); InputStream raw=cache.open(url("tone.mp3")).get();
                var pcm=new gg.moonflower.etched.api.util.Mp3InputStream(new BufferedInputStream(raw))) {
            byte[] first=pcm.readNBytes(32768); assertEquals(32768,first.length);
            assertTrue(java.util.stream.IntStream.range(0,first.length).anyMatch(i->first[i]!=0));
            assertEquals(1,finished.getCount()); decoded.countDown();
            assertTrue(pcm.readAllBytes().length>4096); awaitMarker();
        }
    }

    @Test void diskReservationRejectsAnotherLargeActiveTransfer() throws Exception {
        CountDownLatch held=new CountDownLatch(1), release=new CountDownLatch(1);
        server.createContext("/audio/large.wav",e->{try(e){
            e.sendResponseHeaders(200,90L*1024*1024); e.getResponseBody().write(wav(),0,81920); e.getResponseBody().flush(); held.countDown();
            try { release.await(4,TimeUnit.SECONDS); } catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
        }});
        server.createContext("/audio/second.wav",e->{try(e){e.sendResponseHeaders(200,90L*1024*1024);}});
        try(ProgressiveCache cache=cache(); InputStream first=cache.open(url("large.wav")).get()) {
            assertTrue(held.await(3,TimeUnit.SECONDS)); assertEquals('R',first.read());
            IOException error=assertThrows(IOException.class,()->read(cache,url("second.wav")));
            assertTrue(error.getMessage().contains("budget")); release.countDown();
        } finally { release.countDown(); }
        assertEquals(0,markers());
    }

    @Test void cachedLeastRecentlyUsedFileCanBeEvictedToReserveSpace() throws Exception {
        byte[] wave=wav(); serve("tone.wav",wave);
        server.createContext("/audio/reserve.wav",e->{try(e){e.sendResponseHeaders(200,100L*1024*1024);}});
        try(ProgressiveCache cache=new ProgressiveCache(root,List.of(ProgressiveCache.prefix(url(""))),100L*1024*1024)) {
            assertArrayEquals(wave,read(cache,url("tone.wav"))); awaitMarker();
            assertThrows(IOException.class,()->read(cache,url("reserve.wav"))); assertEquals(0,markers());
            assertArrayEquals(wave,read(cache,url("tone.wav"))); assertEquals(2,requests.get());
        }
    }

    @Test void distinctClientsEachDownloadOnceAndThenReuseTheirOwnFiles() throws Exception {
        byte[] wave=wav(); serve("tone.wav",wave);
        try(ProgressiveCache a=new ProgressiveCache(root.resolve("client-a"),List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024);
                ProgressiveCache b=new ProgressiveCache(root.resolve("client-b"),List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024)) {
            assertArrayEquals(wave,read(a,url("tone.wav"))); assertArrayEquals(wave,read(b,url("tone.wav")));
            assertArrayEquals(wave,read(a,url("tone.wav"))); assertArrayEquals(wave,read(b,url("tone.wav")));
            assertEquals(2,requests.get());
        }
    }

    @Test void closingReaderUnblocksPendingInitialReadWithoutCancellingOtherListeners() throws Exception {
        CountDownLatch sentHeaders=new CountDownLatch(1), release=new CountDownLatch(1);
        byte[] wave=wav();
        server.createContext("/audio/wait.wav",e->{try(e){
            e.sendResponseHeaders(200,wave.length); sentHeaders.countDown();
            try { release.await(4,TimeUnit.SECONDS); } catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            e.getResponseBody().write(wave);
        }});
        ExecutorService listener=Executors.newSingleThreadExecutor();
        try(ProgressiveCache cache=cache(); InputStream a=cache.open(url("wait.wav")).get(); InputStream b=cache.open(url("wait.wav")).get()) {
            assertTrue(sentHeaders.await(3,TimeUnit.SECONDS));
            Future<?> pending=listener.submit(()->assertThrows(IOException.class,a::read));
            assertTimeoutPreemptively(Duration.ofMillis(500),a::close); pending.get(1,TimeUnit.SECONDS);
            release.countDown(); assertArrayEquals(wave,b.readAllBytes());
        } finally { release.countDown(); listener.shutdownNow(); }
    }

    @Test void oversizedResponsesAndUnavailableCacheDirectoryFailCleanly() throws Exception {
        server.createContext("/audio/oversized.wav",e->{try(e){e.sendResponseHeaders(200,101L*1024*1024);}});
        try(ProgressiveCache cache=cache()) { assertThrows(IOException.class,()->read(cache,url("oversized.wav"))); assertEquals(0,markers()); }
        Path notDirectory=root.resolve("regular-file"); Files.writeString(notDirectory,"not a directory");
        assertThrows(IOException.class,()->new ProgressiveCache(notDirectory,List.of(ProgressiveCache.prefix(url(""))),128L*1024*1024));
    }
    @Test void concurrentCacheHitsAllVerifyAndReleaseTheirLeases() throws Exception {
        byte[] wave=wav(); serve("tone.wav",wave);
        try(ProgressiveCache cache=cache()) {
            assertArrayEquals(wave,read(cache,url("tone.wav"))); awaitMarker();
            ExecutorService pool=Executors.newFixedThreadPool(6);
            try {
                List<Future<byte[]>> reads=new ArrayList<>();
                for(int i=0;i<6;i++) reads.add(pool.submit(()->read(cache,url("tone.wav"))));
                for(Future<byte[]> f:reads) assertArrayEquals(wave,f.get(10,TimeUnit.SECONDS));
            } finally { pool.shutdownNow(); }
            assertEquals(1,requests.get());
            assertEquals(0,cache.status().get(3,TimeUnit.SECONDS).protectedFiles());
            assertEquals(1,cache.clearUnused().get(3,TimeUnit.SECONDS));
        }
    }
    @Test void concurrentOpensOfCorruptFileRefetchOnceAndDeleteBadData() throws Exception {
        byte[] wave=wav(); serve("tone.wav",wave);
        try(ProgressiveCache cache=cache()) { assertArrayEquals(wave,read(cache,url("tone.wav"))); awaitMarker(); }
        Path bad;
        try(var files=Files.list(root)) { bad=files.filter(p->p.toString().endsWith(".data")).findFirst().orElseThrow(); }
        byte[] corrupt=Files.readAllBytes(bad); corrupt[200]^=1; Files.write(bad,corrupt);
        try(ProgressiveCache cache=cache()) {
            ExecutorService pool=Executors.newFixedThreadPool(2);
            try {
                Future<byte[]> a=pool.submit(()->read(cache,url("tone.wav"))), b=pool.submit(()->read(cache,url("tone.wav")));
                assertArrayEquals(wave,a.get(10,TimeUnit.SECONDS)); assertArrayEquals(wave,b.get(10,TimeUnit.SECONDS));
            } finally { pool.shutdownNow(); }
            awaitMarker();
            assertArrayEquals(wave,read(cache,url("tone.wav")));
            assertEquals(2,requests.get(),"corrupt file is re-downloaded once, shared by both readers");
            assertEquals(0,cache.status().get(3,TimeUnit.SECONDS).protectedFiles());
        }
        try(ProgressiveCache cache=cache()) { assertFalse(Files.exists(bad)); assertEquals(1,markers()); }
    }
}
