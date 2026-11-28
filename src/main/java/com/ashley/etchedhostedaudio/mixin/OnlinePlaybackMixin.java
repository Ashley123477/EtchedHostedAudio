package com.ashley.etchedhostedaudio.mixin;

import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import com.ashley.etchedhostedaudio.client.PreparedPlayback;
import com.ashley.etchedhostedaudio.client.PlaybackDownloadListener;
import com.ashley.etchedhostedaudio.client.EngineAudioStream;
import gg.moonflower.etched.api.sound.AbstractOnlineSoundInstance;
import gg.moonflower.etched.api.sound.source.AudioSource;
import gg.moonflower.etched.api.util.DownloadProgressListener;
import gg.moonflower.etched.client.sound.SoundCache;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.concurrent.CompletableFuture;

@Mixin(value = AbstractOnlineSoundInstance.class, remap = false)
public abstract class OnlinePlaybackMixin implements PreparedPlayback {
    @Unique private final PlaybackSession etchedhostedaudio$session = new PlaybackSession();
    @Unique private AudioStream etchedhostedaudio$prepared;
    @Unique private EngineAudioStream etchedhostedaudio$playback;

    @Override public PlaybackSession etchedhostedaudio$session() { return etchedhostedaudio$session; }
    @Override public synchronized void etchedhostedaudio$prime(AudioStream stream) {
        etchedhostedaudio$playback = new EngineAudioStream(stream, etchedhostedaudio$session);
        etchedhostedaudio$prepared = etchedhostedaudio$playback;
    }
    @Override public void etchedhostedaudio$cancel() {
        EngineAudioStream stream;
        synchronized (this) { stream = etchedhostedaudio$playback; etchedhostedaudio$prepared = null; }
        if (stream != null) stream.cancel();
        else etchedhostedaudio$session.cancel();
    }

    @Inject(method = "getStream(Lnet/minecraft/client/sounds/SoundBufferLibrary;Lnet/minecraft/client/resources/sounds/Sound;Z)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
    private synchronized void etchedhostedaudio$prepared(SoundBufferLibrary loader, Sound sound, boolean loop,
            CallbackInfoReturnable<CompletableFuture<AudioStream>> cir) {
        if (etchedhostedaudio$prepared != null) {
            AudioStream stream = etchedhostedaudio$prepared;
            etchedhostedaudio$prepared = null;
            cir.setReturnValue(CompletableFuture.completedFuture(stream));
        }
    }

    @ModifyArg(method = "resolve", at = @At(value = "INVOKE", target = "Lgg/moonflower/etched/api/sound/AbstractOnlineSoundInstance$OnlineSound;<init>(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/String;ILgg/moonflower/etched/api/util/DownloadProgressListener;Lgg/moonflower/etched/api/sound/source/AudioSource$AudioFileType;Z)V"), index = 3)
    private DownloadProgressListener etchedhostedaudio$listener(DownloadProgressListener listener) {
        return new PlaybackDownloadListener(etchedhostedaudio$session, listener);
    }

    @Redirect(method = "getStream(Lnet/minecraft/client/sounds/SoundBufferLibrary;Lnet/minecraft/client/resources/sounds/Sound;Z)Ljava/util/concurrent/CompletableFuture;", at = @At(value = "INVOKE", target = "Lgg/moonflower/etched/client/sound/SoundCache;getAudioStream(Ljava/lang/String;Lgg/moonflower/etched/api/util/DownloadProgressListener;Lgg/moonflower/etched/api/sound/source/AudioSource$AudioFileType;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<AudioSource> etchedhostedaudio$ownStream(String url, DownloadProgressListener listener, AudioSource.AudioFileType type) {
        return SoundCache.getAudioStream(url, listener, type).thenApply(source ->
                () -> etchedhostedaudio$session.track(source.openStream()));
    }
}
