package com.ashley.etchedhostedaudio.mixin;

import net.minecraft.client.sounds.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundManager.class)
public interface SoundManagerAccess {
    @Accessor("soundEngine") SoundEngine etchedhostedaudio$engine();
}
