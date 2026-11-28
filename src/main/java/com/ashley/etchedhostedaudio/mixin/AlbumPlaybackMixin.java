package com.ashley.etchedhostedaudio.mixin;

import com.ashley.etchedhostedaudio.client.AlbumPlayback;
import gg.moonflower.etched.api.sound.SoundTracker;
import gg.moonflower.etched.common.blockentity.AlbumJukeboxBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CommonLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SoundTracker.class, remap = false)
public abstract class AlbumPlaybackMixin {
    @Inject(method = "playAlbum", at = @At("HEAD"), cancellable = true)
    private static void etchedhostedaudio$handoff(AlbumJukeboxBlockEntity jukebox, BlockState state,
            CommonLevelAccessor level, BlockPos pos, boolean force, CallbackInfo ci) {
        AlbumPlayback.play(jukebox, state, level, pos, force);
        ci.cancel();
    }
}
