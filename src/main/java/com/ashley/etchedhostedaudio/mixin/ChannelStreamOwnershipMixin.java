package com.ashley.etchedhostedaudio.mixin;

import com.ashley.etchedhostedaudio.client.EngineAudioStream;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.sounds.AudioStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Channel.class)
public abstract class ChannelStreamOwnershipMixin {
    @Inject(method = "attachBufferStream", at = @At("HEAD"))
    private void etchedhostedaudio$attach(AudioStream stream, CallbackInfo ci) {
        if (stream instanceof EngineAudioStream owned) owned.attach();
    }
}
