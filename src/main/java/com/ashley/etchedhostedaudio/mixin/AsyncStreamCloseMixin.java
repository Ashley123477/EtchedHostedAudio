package com.ashley.etchedhostedaudio.mixin;

import gg.moonflower.etched.api.util.AsyncInputStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import java.io.IOException;
import java.util.concurrent.*;

/** Channel.destroy catches IOException; an unchecked join failure corrupts its channel bookkeeping. */
@Mixin(value = AsyncInputStream.class, remap = false)
public abstract class AsyncStreamCloseMixin {
    @Redirect(method = "close", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object etchedhostedaudio$checkedClose(CompletableFuture<?> transfer) throws IOException {
        try { return transfer.join(); }
        catch (CompletionException | CancellationException error) {
            // Network causes can contain private URLs. Keep the checked failure diagnostic bounded and fixed.
            throw new IOException("Etched asynchronous audio transfer failed during cleanup");
        }
    }
}
