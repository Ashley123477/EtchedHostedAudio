package com.ashley.etchedhostedaudio.mixin;

import com.google.common.cache.Cache;
import gg.moonflower.etched.api.sound.source.AudioSource;
import gg.moonflower.etched.api.util.DownloadProgressListener;
import gg.moonflower.etched.client.sound.SoundCache;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.concurrent.CompletableFuture;

@Mixin(value = SoundCache.class, remap = false)
public abstract class SoundCacheMixin {
    @Shadow @Final private static Cache<String, CompletableFuture<AudioSource>> SOURCE_CACHE;

    @Inject(method = "getAudioStream", at = @At("HEAD"))
    private static void etchedhostedaudio$retryFailedSource(String url, DownloadProgressListener listener,
            AudioSource.AudioFileType type, CallbackInfoReturnable<CompletableFuture<AudioSource>> cir) {
        CompletableFuture<AudioSource> previous = SOURCE_CACHE.getIfPresent(url);
        if (previous != null && previous.isCompletedExceptionally()) SOURCE_CACHE.asMap().remove(url, previous);
    }
}
