package com.ashley.etchedhostedaudio;

import com.ashley.etchedhostedaudio.audio.HostedAudio;
import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import com.ashley.etchedhostedaudio.client.AlbumPlayback;
import com.ashley.etchedhostedaudio.client.EngineAudioStream;
import com.ashley.etchedhostedaudio.mixin.SoundTrackerAccess;
import com.ashley.etchedhostedaudio.mixin.SoundManagerAccess;
import com.google.common.cache.Cache;
import com.sun.net.httpserver.HttpServer;
import gg.moonflower.etched.api.record.TrackData;
import gg.moonflower.etched.api.sound.*;
import gg.moonflower.etched.api.sound.source.AudioSource;
import gg.moonflower.etched.api.util.AsyncInputStream;
import gg.moonflower.etched.client.sound.SoundCache;
import gg.moonflower.etched.common.block.AlbumJukeboxBlock;
import gg.moonflower.etched.common.blockentity.AlbumJukeboxBlockEntity;
import gg.moonflower.etched.common.component.MusicTrackComponent;
import gg.moonflower.etched.core.mixin.client.render.LevelRendererAccessor;
import gg.moonflower.etched.core.registry.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Real loader, mixins and sound engine, with a synthetic level; never opens or edits a saved world. */
public final class PlaybackSmoke {
    private static final BlockPos POS = new BlockPos(100000, 64, 100000); // Outside audible range.

    public static final class TestLevel extends ClientLevel {
        AlbumJukeboxBlockEntity entity;
        BlockState state;
        private TestLevel() { super(null, null, null, null, 0, 0, null, null, false, 0); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return POS.equals(pos) ? entity : null; }
        @Override public BlockState getBlockState(BlockPos pos) { return POS.equals(pos) ? state : Blocks.AIR.defaultBlockState(); }
        @Override public boolean setBlock(BlockPos pos, BlockState state, int flags) { this.state = state; return true; }
        @Override public RegistryAccess registryAccess() { return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY); }
        @Override public void sendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags) { }
        @Override public void blockEntityChanged(BlockPos pos) { }
        @Override public void updateNeighbourForOutputSignal(BlockPos pos, Block block) { }
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type, AABB range) { return List.of(); }
    }

    private static SoundInstance current() {
        return ((LevelRendererAccessor) Minecraft.getInstance().levelRenderer).getPlayingJukeboxSongs().get(POS);
    }
    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            while (Minecraft.getInstance().pollTask()) { }
            Thread.sleep(10);
        }
        if (!condition.getAsBoolean()) throw new AssertionError("Playback condition timed out");
    }
    private static void select(TestLevel level, int index) {
        level.entity.setPlayingIndex(index, 0);
        SoundTracker.playAlbum(level.entity, level.state, level, POS, true);
    }
    private static byte[] wav() {
        int size = 16000 * 30 * 2;
        ByteBuffer data = ByteBuffer.allocate(size + 44).order(ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes()).putInt(size + 36).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1);
        data.putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(size);
        for (int i = 0; i < size / 2; i++) data.putShort((short) (Math.sin(i * 2 * Math.PI * 440 / 16000) * 12000));
        return data.array();
    }

    /** Reproduces the crash's network-failure -> channel-release -> stopAll chain on the real sound thread. */
    private static void verifyFailedTransferCleanup() throws Exception {
        var blocked = new CountDownLatch(1); var fail = new CountDownLatch(1);
        var worker = Executors.newSingleThreadExecutor();
        try {
            AsyncInputStream input = new AsyncInputStream(() -> new java.io.InputStream() {
                boolean first = true;
                @Override public int read() { throw new AssertionError(); }
                @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
                    if (first) { first = false; return len; }
                    blocked.countDown();
                    try { fail.await(3, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    throw new java.net.SocketException("Connection reset");
                }
            }, 1024, 1, worker);
            if (!blocked.await(2, TimeUnit.SECONDS)) throw new AssertionError("Network-failure reader did not start");
            fail.countDown();
            SoundEngine engine = ((SoundManagerAccess) Minecraft.getInstance().getSoundManager()).etchedhostedaudio$engine();
            var accessField = SoundEngine.class.getDeclaredField("channelAccess"); accessField.setAccessible(true);
            var executorField = SoundEngine.class.getDeclaredField("executor"); executorField.setAccessible(true);
            ChannelAccess access = (ChannelAccess) accessField.get(engine);
            SoundEngineExecutor executor = (SoundEngineExecutor) executorField.get(engine);
            var handle = access.createHandle(com.mojang.blaze3d.audio.Library.Pool.STREAMING).get(3, TimeUnit.SECONDS);
            if (handle == null) throw new AssertionError("Could not allocate cleanup-test channel");
            var attached = new CompletableFuture<Void>();
            handle.execute(channel -> {
                try {
                    channel.attachBufferStream(new AudioStream() {
                        public javax.sound.sampled.AudioFormat getFormat() { return new javax.sound.sampled.AudioFormat(16000, 16, 1, true, false); }
                        public ByteBuffer read(int size) { return ByteBuffer.allocateDirect(512); }
                        public void close() throws java.io.IOException { input.close(); }
                    });
                    channel.play(); channel.stop(); attached.complete(null);
                } catch (Throwable error) { attached.completeExceptionally(error); }
            });
            attached.get(3, TimeUnit.SECONDS);
            access.scheduleTick();
            executor.submit(() -> { }).get(3, TimeUnit.SECONDS);
            var channelField = ChannelAccess.ChannelHandle.class.getDeclaredField("channel"); channelField.setAccessible(true);
            if (channelField.get(handle) != null) throw new AssertionError("Failed transfer left an incompletely released channel");
            access.scheduleTick(); executor.submit(() -> { }).get(3, TimeUnit.SECONDS);
            Minecraft.getInstance().getSoundManager().stop();
            System.out.println("PASS: failed Etched asynchronous transfer closes with IOException; actual channel release, later sound tick and stopAll remain safe.");
        } finally { fail.countDown(); worker.shutdownNow(); }
    }

    private static void verifyStreamOwnership() throws Exception {
        for (boolean attachFirst : new boolean[]{false, true}) {
            var session = new PlaybackSession(); var closes = new AtomicInteger();
            var input = session.track(CompletableFuture.completedFuture(new java.io.ByteArrayInputStream(new byte[]{42}) {
                @Override public void close() { closes.incrementAndGet(); }
            })).get();
            var owned = new EngineAudioStream(new AudioStream() {
                public javax.sound.sampled.AudioFormat getFormat() { return new javax.sound.sampled.AudioFormat(16000, 16, 1, true, false); }
                public ByteBuffer read(int size) throws java.io.IOException { return ByteBuffer.wrap(new byte[]{(byte) input.read()}); }
                public void close() throws java.io.IOException { input.close(); }
            }, session);
            if (attachFirst) owned.attach();
            owned.cancel();
            if (attachFirst) {
                if (closes.get() != 0 || owned.read(1).get() != 42) throw new AssertionError("Replacement closed a sound-engine-owned input");
            } else {
                owned.attach();
                if (closes.get() != 1 || owned.read(1).hasRemaining()) throw new AssertionError("Cancelled preparation reattached its input");
            }
            owned.close(); owned.close();
            if (closes.get() != 1) throw new AssertionError("Input closed more than once");
        }
    }

    @SuppressWarnings("unchecked")
    public static void run() throws Exception {
        Minecraft client = Minecraft.getInstance();
        verifyStreamOwnership();
        verifyFailedTransferCleanup();
        ClientLevel previousLevel = client.level;
        var releaseSlow = new CountDownLatch(1);
        var slowStarted = new AtomicInteger();
        var retries = new AtomicInteger();
        var workers = Executors.newCachedThreadPool();
        var server = HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] wave = wav();
        server.setExecutor(workers);
        server.createContext("/audio/", exchange -> {
            try (exchange) {
                String name = exchange.getRequestURI().getPath();
                if (name.endsWith("retry.wav") && retries.incrementAndGet() == 1) { exchange.sendResponseHeaders(503, -1); return; }
                exchange.sendResponseHeaders(200, wave.length);
                if (name.endsWith("slow.wav")) {
                    slowStarted.incrementAndGet();
                    try { releaseSlow.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                exchange.getResponseBody().write(wave);
            }
        });
        server.start();
        try {
            Files.createDirectories(Path.of("etched-sounds"));
            String prefix = "http://127.0.0.1:" + server.getAddress().getPort() + "/audio/";
            Path config = Path.of("playback-smoke-config"); Files.createDirectories(config);
            Files.writeString(config.resolve("etched-hosted-audio.properties"), "allowedPrefixes=" + prefix + "\ncacheMiB=128\n");
            HostedAudio.configure(config, Path.of("playback-smoke-cache-" + UUID.randomUUID()));

            var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); unsafeField.setAccessible(true);
            var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
            TestLevel level = (TestLevel) unsafe.allocateInstance(TestLevel.class);
            level.state = EtchedBlocks.ALBUM_JUKEBOX.get().defaultBlockState().setValue(AlbumJukeboxBlock.HAS_RECORD, true);
            level.entity = new AlbumJukeboxBlockEntity(POS, level.state);
            for (int i = 0; i < 4; i++) {
                String name = List.of("first.wav", "retry.wav", "third.wav", "slow.wav").get(i);
                ItemStack disc = new ItemStack(EtchedItems.ETCHED_MUSIC_DISC.get());
                disc.set(EtchedComponents.MUSIC, new MusicTrackComponent(List.of(new TrackData(prefix + name, "Smoke", Component.literal(name)))));
                level.entity.setItem(i, disc);
            }
            level.entity.setLevel(level);
            client.level = level;

            // Verify both blacklist recovery and failed source-future invalidation in the transformed classes.
            SoundTrackerAccess.etchedhostedaudio$failedUrls().add(prefix + "first.wav");
            var cacheField = SoundCache.class.getDeclaredField("SOURCE_CACHE"); cacheField.setAccessible(true);
            var sources = (Cache<String, CompletableFuture<AudioSource>>) cacheField.get(null);
            sources.put(prefix + "first.wav", CompletableFuture.failedFuture(new java.io.IOException("previous failure")));
            select(level, 0);
            await(() -> current() != null);
            SoundInstance first = current();
            if (!client.getSoundManager().isActive(first)) throw new AssertionError("First song not active");

            // Queue the old completion immediately before selecting a replacement that will fail.
            ((SoundStopListener) first).onStop();
            select(level, 1);
            if (current() != first) throw new AssertionError("Old song stopped before preparation");
            await(() -> retries.get() == 1 && level.entity.getPlayingIndex() == 0);
            if (current() != first || !client.getSoundManager().isActive(first)) throw new AssertionError("Failed replacement stopped old song");
            select(level, 1);
            await(() -> current() != first);
            SoundInstance second = current();
            if (retries.get() != 2 || level.entity.getPlayingIndex() != 1) throw new AssertionError("Retry did not recover");

            select(level, 3);
            await(() -> slowStarted.get() == 1);
            select(level, 3); // Duplicate selection must reuse the pending preparation.
            if (current() != second) throw new AssertionError("Pending download stopped current song");
            select(level, 2);
            await(() -> current() != second);
            SoundInstance third = current();
            releaseSlow.countDown();
            ((SoundStopListener) first).onStop();
            while (client.pollTask()) { }
            if (current() != third || level.entity.getPlayingIndex() != 2) throw new AssertionError("Stale completion changed replacement");
            level.entity = null;
            AlbumPlayback.tick();
            if (current() != null) throw new AssertionError("Block unload retained playback");
            String result = "PASS: NeoForge 21.1.262 + Etched 5.1.0; failed async transfer/channel release/stopAll regression; transformed album handoff; failed URL/source retry; old song preserved on failure and during download; stale callback ignored; pending selection superseded; unload cleanup. Synthetic client level, no saved world.";
            Files.writeString(Path.of("playback-integration-result.txt"), result);
            System.out.println(result);
        } finally {
            AlbumPlayback.reset(); client.level = previousLevel;
            releaseSlow.countDown(); server.stop(0); workers.shutdownNow();
        }
    }
}
