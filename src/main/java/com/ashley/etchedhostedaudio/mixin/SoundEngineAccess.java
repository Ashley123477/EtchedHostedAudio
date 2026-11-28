package com.ashley.etchedhostedaudio.mixin;

import net.minecraft.client.sounds.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundEngine.class)
public interface SoundEngineAccess {
    @Accessor("soundBuffers") SoundBufferLibrary etchedhostedaudio$buffers();
}
