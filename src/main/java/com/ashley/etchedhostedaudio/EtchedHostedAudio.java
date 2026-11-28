package com.ashley.etchedhostedaudio;

import com.ashley.etchedhostedaudio.audio.HostedAudio;
import com.ashley.etchedhostedaudio.client.ClientRegistration;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;

@Mod(EtchedHostedAudio.MODID)
public final class EtchedHostedAudio {
    public static final String MODID = "etchedhostedaudio";

    public EtchedHostedAudio(ModContainer container) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            HostedAudio.configure(FMLPaths.CONFIGDIR.get(), FMLPaths.GAMEDIR.get());
            ClientRegistration.register(container);
        }
    }
}
