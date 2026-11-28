package com.ashley.etchedhostedaudio.mixin;

import gg.moonflower.etched.api.sound.SoundTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CommonLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
import java.util.Set;

@Mixin(value = SoundTracker.class, remap = false)
public interface SoundTrackerAccess {
    @Accessor("FAILED_URLS")
    static Set<String> etchedhostedaudio$failedUrls() { throw new AssertionError(); }
    @Invoker("setRecordPlayingNearby")
    static void etchedhostedaudio$notifyNearby(CommonLevelAccessor level, BlockPos pos, boolean playing) { throw new AssertionError(); }
}
