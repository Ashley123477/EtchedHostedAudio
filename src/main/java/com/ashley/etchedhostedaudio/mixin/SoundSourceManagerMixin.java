package com.ashley.etchedhostedaudio.mixin;
import com.ashley.etchedhostedaudio.audio.SoundCloudAudio;
import com.ashley.etchedhostedaudio.audio.HostedAudio;
import gg.moonflower.etched.api.sound.download.SoundSourceManager;
import gg.moonflower.etched.api.sound.source.AudioSource;
import gg.moonflower.etched.api.util.DownloadProgressListener;
import net.minecraft.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.ashley.etchedhostedaudio.audio.AudioData;
import java.net.Proxy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = SoundSourceManager.class, remap = false)
public abstract class SoundSourceManagerMixin {
    @Unique private static final ThreadPoolExecutor etchedhostedaudio$workers = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), task -> {
                Thread thread = new Thread(task, "Etched Hosted Audio IO");
                thread.setDaemon(true); return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    @Inject(method = "getAudioSource", at = @At("HEAD"), cancellable = true, require = 1)
    private static void etchedHostedAudio$resolve(String url, DownloadProgressListener listener, Proxy proxy,
            AudioSource.AudioFileType type, CallbackInfoReturnable<CompletableFuture<AudioSource>> cir) {
        if (type.isFile() && HostedAudio.matches(url)) {
            cir.setReturnValue(CompletableFuture.completedFuture((AudioSource) () -> HostedAudio.open(url,proxy)));
            return;
        }
        if (!SoundCloudAudio.matches(url)) return;
        try { cir.setReturnValue(CompletableFuture.supplyAsync(() -> {
            try {
                if (listener != null) listener.progressStartRequest(Component.literal("Preparing SoundCloud audio"));
                AudioData audio = SoundCloudAudio.load(url, proxy);
                return (AudioSource) () -> CompletableFuture.completedFuture(audio.open());
            } catch (Exception e) {
                throw new CompletionException("SoundCloud playback: " + e.getMessage(), null);
            }
        }, etchedhostedaudio$workers)); }
        catch (RejectedExecutionException e) {
            cir.setReturnValue(CompletableFuture.failedFuture(new java.io.IOException("SoundCloud playback queue full; retry later")));
        }
    }
}
