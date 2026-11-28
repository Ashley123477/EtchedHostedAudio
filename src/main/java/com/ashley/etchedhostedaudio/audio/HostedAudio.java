package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Opt-in client configuration. Empty prefixes preserve all original direct-file behaviour. */
public final class HostedAudio {
    private static final Logger LOGGER = LoggerFactory.getLogger("Etched hosted audio");
    private static volatile ProgressiveCache cache;
    private static Path settingsPath;
    private static volatile String state = "disabled";
    private static final ExecutorService controls = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> { Thread t = new Thread(task, "Etched hosted settings IO"); t.setDaemon(true); return t; },
            new ThreadPoolExecutor.AbortPolicy());
    private HostedAudio() { }

    public static void configure(Path configDirectory, Path gameDirectory) {
        Path config = configDirectory.resolve("etched-hosted-audio.properties");
        settingsPath = config;
        try {
            Files.createDirectories(configDirectory);
            if (!Files.exists(config)) Files.writeString(config,
                    "# Optional progressive playback + persistent cache for your own audio host.\n" +
                    "# Comma-separated HTTPS URL prefixes ending in /. Empty disables this feature.\n" +
                    "# Example: allowedPrefixes=https://audio.example.com/audio/\n" +
                    "allowedPrefixes=\ncacheMiB=512\n");
            HostedSettings settings = HostedSettings.load(config);
            if(settings.allowedPrefixes().isEmpty()) return;
            cache = new ProgressiveCache(gameDirectory.resolve("etched-hosted-audio-cache"),settings.prefixes(),settings.cacheMiB()*1024*1024);
            state = "enabled";
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { cache.close(); } catch(IOException ignored) { }
            }, "Etched hosted cache shutdown"));
            LOGGER.info("Hosted audio cache enabled for {} configured prefix(es)", settings.prefixes().size());
        } catch(Exception e) {
            // Configuration may contain private URLs; do not log values or exception causes.
            LOGGER.error("Hosted audio cache disabled: invalid configuration, unavailable directory or cache already in use");
            state = "error";
        }
    }
    public static String state() { return state; }
    public static CompletableFuture<HostedSettings> settings() { return control(() -> HostedSettings.load(settingsPath)); }
    public static CompletableFuture<Void> save(HostedSettings settings) { return control(() -> { settings.save(settingsPath); return null; }); }
    public static CompletableFuture<ProgressiveCache.Status> status() {
        ProgressiveCache current = cache;
        return current == null ? CompletableFuture.completedFuture(new ProgressiveCache.Status(0, 0, 0, 0)) : current.status();
    }
    public static CompletableFuture<Integer> clearUnused() {
        ProgressiveCache current = cache;
        return current == null ? CompletableFuture.failedFuture(new IOException("Hosted cache disabled")) : current.clearUnused();
    }
    private static <T> CompletableFuture<T> control(Callable<T> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try { controls.execute(() -> {
            try { result.complete(action.call()); }
            catch (Exception e) { result.completeExceptionally(new IOException("Hosted settings IO failed")); }
        }); } catch (RejectedExecutionException e) { result.completeExceptionally(new IOException("Hosted settings busy")); }
        return result;
    }
    public static boolean matches(String url) { ProgressiveCache c=cache; return c!=null && c.matches(url); }
    public static CompletableFuture<InputStream> open(String url, java.net.Proxy proxy) {
        ProgressiveCache c=cache;
        return c==null ? CompletableFuture.failedFuture(new IOException("Hosted audio cache disabled")) : c.open(url,proxy);
    }
}
