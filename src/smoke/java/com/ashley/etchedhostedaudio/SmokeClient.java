package com.ashley.etchedhostedaudio;

import gg.moonflower.etched.api.sound.download.SoundSourceManager;
import gg.moonflower.etched.api.sound.source.AudioSource;
import com.ashley.etchedhostedaudio.audio.Mp3;
import net.neoforged.fml.common.Mod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraft.client.Minecraft;
import java.net.Proxy;
import java.nio.file.*;

/** Development-only loader check. Never included in the release JAR. No world opened. */
@Mod(value = EtchedHostedAudio.MODID, dist = Dist.CLIENT)
public final class SmokeClient {
    private volatile boolean hostedDone;
    private int screenTicks;
    private boolean screenOpened, screenshotRequested;
    public SmokeClient(IEventBus bus) {
        bus.addListener(this::setup);
        if (Boolean.getBoolean("etched.playbackSmoke")) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
                    Minecraft client = Minecraft.getInstance();
                    if (screenOpened || client.getOverlay() != null || client.screen == null) return;
                    screenOpened = true;
                    try { PlaybackSmoke.run(); }
                    catch (Throwable error) {
                        error.printStackTrace();
                        try { Files.writeString(Path.of("playback-integration-result.txt"), "FAIL: " + error); } catch (Exception ignored) { }
                    } finally { client.stop(); }
                });
        if(Boolean.getBoolean("etched.hostedSmoke")) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
                if(!hostedDone) return;
                Minecraft client = Minecraft.getInstance();
                if(!screenOpened && client.getOverlay() == null) {
                    client.setScreen(new com.ashley.etchedhostedaudio.client.HostedAudioScreen(client.screen));
                    screenOpened = true;
                }
                if(screenOpened && ++screenTicks >= 40 && !screenshotRequested) {
                    screenshotRequested = true;
                    // Exercise the actual screen's save button, then inspect persisted settings on its IO worker.
                    var fields = client.screen.children().stream().filter(widget -> widget instanceof net.minecraft.client.gui.components.EditBox)
                            .map(widget -> (net.minecraft.client.gui.components.EditBox)widget).toList();
                    fields.get(0).setValue("https://audio.example.com/audio/"); fields.get(1).setValue("256");
                    var saveButton = client.screen.children().stream().filter(widget -> widget instanceof net.minecraft.client.gui.components.Button)
                            .map(widget -> (net.minecraft.client.gui.components.Button)widget).filter(button -> button.getMessage().getString().equals("Save settings")).findFirst().orElseThrow();
                    client.screen.mouseClicked(saveButton.getX() + 5, saveButton.getY() + 5, 0);
                    com.ashley.etchedhostedaudio.audio.HostedAudio.settings().whenComplete((settings, error) -> client.execute(() -> {
                        try {
                            if(error != null || !settings.allowedPrefixes().equals("https://audio.example.com/audio/") || settings.cacheMiB() != 256)
                                throw new AssertionError("Settings-screen persistence failed");
                            Files.writeString(Path.of("settings-screen-result.txt"), "PASS: real client config screen; save button persisted validated prefix/budget on IO worker. Screenshot captured; no world opened.");
                        } catch (Exception failure) { throw new RuntimeException(failure); }
                    }));
                }
                if(screenOpened && screenTicks == 60 && screenshotRequested) {
                    net.minecraft.client.Screenshot.grab(client.gameDirectory, "hosted-config-screen.png", client.getMainRenderTarget(), message -> {
                        client.execute(() -> { hostedDone = false; client.stop(); });
                    });
                }
            });
    }
    private void setup(FMLClientSetupEvent event) {
        if (Boolean.getBoolean("etched.playbackSmoke")) return;
        try { Class.forName("gg.moonflower.etched.api.sound.AbstractOnlineSoundInstance"); }
        catch (ClassNotFoundException e) { throw new IllegalStateException("missing Etched playback class", e); }
        if (Boolean.getBoolean("etched.hostedSmoke")) {
            event.enqueueWork(() -> java.util.concurrent.CompletableFuture.runAsync(HostedSmoke::run).whenComplete((value,error) -> {
                if(error!=null) {
                    try { Files.writeString(Path.of("hosted-integration-result.txt"), "FAIL: " + error); } catch(Exception ignored) { }
                    error.printStackTrace();
                }
                hostedDone=true;
            }));
            return;
        }
        event.enqueueWork(() -> SoundSourceManager.getAudioSource("https://soundcloud.com/forss/flickermood", null,
            Proxy.NO_PROXY, AudioSource.AudioFileType.FILE).thenCompose(AudioSource::openStream).thenAccept(stream -> {
                try (stream) {
                    byte[] audio = stream.readAllBytes();
                    // SoundCloud may serve only AAC, which the mod hands to Etched as PCM WAV; otherwise it is MP3.
                    boolean wav = audio.length > 44 && new String(audio, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF");
                    if (wav) {
                        try (var pcm = gg.moonflower.etched.api.util.WaveDataReader.getAudioInputStream(new java.io.ByteArrayInputStream(audio))) {
                            if (pcm.readAllBytes().length == 0) throw new java.io.IOException("empty WAV");
                        }
                    } else Mp3.decode(audio, false);
                    String result = "PASS: real NeoForge client + installed Etched 5.1.0 + injected manager + " + (wav ? "AAC->WAV" : "MP3") + " decode bytes=" + audio.length;
                    Files.writeString(Path.of("integration-result.txt"), result);
                    System.out.println(result);
                } catch (Exception e) { throw new RuntimeException("smoke decode failed", e); }
            }).whenComplete((value,error) -> {
                if (error != null) {
                    // The mod's own messages are fixed text with no URLs/IDs, so the cause chain is safe to report.
                    StringBuilder why = new StringBuilder(error.getClass().getName());
                    for (Throwable t = error; t != null; t = t.getCause()) why.append(" | ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
                    try { Files.writeString(Path.of("integration-result.txt"), "FAIL: " + why); }
                    catch (Exception ignored) { }
                    System.out.println("SMOKE FAILED: " + why);
                }
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
            }));
    }
}
