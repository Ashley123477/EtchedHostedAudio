package com.ashley.etchedhostedaudio.mixin;

import com.ashley.etchedhostedaudio.audio.SoundCloudAudio;
import gg.moonflower.etched.api.sound.AbstractOnlineSoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import java.net.URI;

/** Etched also logs the saved URL when preparation fails; remove query/fragment credentials. */
@Mixin(value = AbstractOnlineSoundInstance.class, remap = false)
public abstract class PlaybackDiagnosticMixin {
    @ModifyArg(method = "*", at = @At(value = "INVOKE", target = "Lorg/apache/logging/log4j/Logger;error(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"), index = 1, require = 1)
    private static Object redactSoundCloudUrl(Object value) {
        if (!(value instanceof String url) || !SoundCloudAudio.matches(url)) return value;
        try {
            URI u = URI.create(url);
            return new URI(u.getScheme(), u.getAuthority(), u.getPath(), null, null).toString();
        } catch (Exception e) { return "SoundCloud [URL redacted]"; }
    }
}
