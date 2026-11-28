package com.ashley.etchedhostedaudio;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import java.nio.file.*;

/** Development-only server construction check; exits before a server/world is started. */
@Mod(value = EtchedHostedAudio.MODID, dist = Dist.DEDICATED_SERVER)
public final class ServerSmoke {
    public ServerSmoke(IEventBus bus) {
        if (Boolean.getBoolean("etched.serverSmoke")) bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            try {
                if (Files.exists(Path.of("config/etched-hosted-audio.properties"))) throw new AssertionError("Client configuration created on dedicated server");
                Files.writeString(Path.of("server-integration-result.txt"), "PASS: NeoForge 21.1.255 + Etched 5.1.0 dedicated-server addon construction; no client settings initialized; exited before world start.");
                System.out.println("PASS: dedicated server loaded Etched Hosted Audio without client screen initialization");
                System.exit(0);
            } catch (Exception e) { throw new RuntimeException(e); }
        }));
    }
}
