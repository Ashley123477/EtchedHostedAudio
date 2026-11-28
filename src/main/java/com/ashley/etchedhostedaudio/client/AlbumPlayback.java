package com.ashley.etchedhostedaudio.client;

import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import com.ashley.etchedhostedaudio.mixin.*;
import gg.moonflower.etched.api.record.PlayableRecord;
import gg.moonflower.etched.api.sound.*;
import gg.moonflower.etched.client.sound.EmptyAudioStream;
import gg.moonflower.etched.common.block.AlbumJukeboxBlock;
import gg.moonflower.etched.common.blockentity.AlbumJukeboxBlockEntity;
import gg.moonflower.etched.core.mixin.client.render.LevelRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.CommonLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** Main-thread album handoffs. A failed preparation never stops the existing sound. */
public final class AlbumPlayback {
    private static final Logger LOGGER = LoggerFactory.getLogger("Etched album playback");
    private static final Map<BlockPos, Slot> SLOTS = new HashMap<>();
    private static ClientLevel world;
    private AlbumPlayback() { }

    private static final class Slot {
        final AlbumJukeboxBlockEntity jukebox;
        final BlockPos pos;
        Request pending, active;
        long revision;
        Slot(AlbumJukeboxBlockEntity jukebox, BlockPos pos) { this.jukebox = jukebox; this.pos = pos.immutable(); }
    }
    private static final class Request {
        final SoundInstance source;
        final int index, track;
        final ItemStack disc;
        SoundInstance playing;
        Request(SoundInstance source, AlbumJukeboxBlockEntity jukebox, int track) {
            this.source = source; this.index = jukebox.getPlayingIndex(); this.track = track;
            this.disc = jukebox.getItem(index).copy();
        }
    }

    private static Map<BlockPos, SoundInstance> records() {
        return ((LevelRendererAccessor) Minecraft.getInstance().levelRenderer).getPlayingJukeboxSongs();
    }

    public static void play(AlbumJukeboxBlockEntity jukebox, BlockState state, CommonLevelAccessor level, BlockPos pos, boolean force) {
        Minecraft client = Minecraft.getInstance();
        tick();
        if (level != client.level || !state.hasProperty(AlbumJukeboxBlock.POWERED)) return;
        Slot slot = SLOTS.computeIfAbsent(pos.immutable(), p -> new Slot(jukebox, p));
        if (state.getValue(AlbumJukeboxBlock.POWERED)) {
            stop(slot); jukebox.stopPlaying(); SLOTS.remove(pos);
            return;
        }
        if (!force && !jukebox.recalculatePlayingIndex(false)) return;
        if (jukebox.getPlayingIndex() < 0) { stop(slot); SLOTS.remove(pos); return; }

        ItemStack disc = jukebox.getItem(jukebox.getPlayingIndex());
        var tracks = PlayableRecord.getTracks(level.registryAccess(), disc);
        int track = jukebox.getTrack() < 0 || jukebox.getTrack() >= tracks.size() ? 0 : jukebox.getTrack();
        if (slot.pending != null && slot.pending.index == jukebox.getPlayingIndex() && slot.pending.track == track && ItemStack.matches(slot.pending.disc, disc)) return;
        slot.revision++;
        cancel(slot.pending); slot.pending = null;
        // A new selection is an explicit retry, including after a transient queue/network failure.
        if (track < tracks.size()) SoundTrackerAccess.etchedhostedaudio$failedUrls().remove(tracks.get(track).url());
        Optional<SoundInstance> candidate = PlayableRecord.createBlockSound(disc, level, pos, track);
        if (candidate.isEmpty()) { restoreSelection(slot); return; }
        Request request = new Request(candidate.get(), jukebox, track);
        slot.pending = request;
        if (!(request.source instanceof AbstractOnlineSoundInstance online) || !(online instanceof PreparedPlayback)) {
            commit(slot, request, null);
            return;
        }
        try {
            SoundManager manager = client.getSoundManager();
            online.resolve(manager);
            SoundBufferLibrary buffers = ((SoundEngineAccess) ((SoundManagerAccess) manager).etchedhostedaudio$engine()).etchedhostedaudio$buffers();
            online.getStream(buffers, online.getSound(), false).whenComplete((stream, error) -> client.execute(() -> {
                if (slot.pending != request || SLOTS.get(pos) != slot || level != client.level || client.level != world || level.getBlockEntity(pos) != jukebox) {
                    PlaybackSession.closeQuietly(stream); cancel(request); return;
                }
                if (error != null || stream == EmptyAudioStream.INSTANCE || stream == null) {
                    PlaybackSession.closeQuietly(stream); fail(slot, request); return;
                }
                if (jukebox.getBlockState().getValue(AlbumJukeboxBlock.POWERED)) {
                    PlaybackSession.closeQuietly(stream); stop(slot); jukebox.stopPlaying(); return;
                }
                commit(slot, request, stream);
            }));
        } catch (RuntimeException error) { fail(slot, request); }
    }

    private static void commit(Slot slot, Request request, AudioStream stream) {
        Minecraft client = Minecraft.getInstance();
        if (request.source instanceof PreparedPlayback prepared) prepared.etchedhostedaudio$prime(stream);
        Runnable advance = () -> {
            long revision = slot.revision;
            client.tell(() -> {
                if (world != client.level || SLOTS.get(slot.pos) != slot || slot.revision != revision || slot.pending != null || slot.active != request || records().get(slot.pos) != request.playing) return;
                if (request.source instanceof PreparedPlayback prepared && prepared.etchedhostedaudio$session().cancelled()) return;
                slot.jukebox.next();
                play(slot.jukebox, slot.jukebox.getBlockState(), world, slot.pos, true);
            });
        };
        request.playing = StopListeningSound.create(request.source, advance::run);
        try {
            client.getSoundManager().play(request.playing);
            if (!client.getSoundManager().isActive(request.playing)) { fail(slot, request); return; }
        } catch (RuntimeException error) { fail(slot, request); return; }
        SoundInstance old = records().put(slot.pos, request.playing);
        Request previous = slot.active;
        slot.active = request; slot.pending = null;
        if (old != null && old != request.playing) stopSound(old);
        cancel(previous);
        SoundTrackerAccess.etchedhostedaudio$notifyNearby(world, slot.pos, true);
        if (world.getBlockState(slot.pos.above()).isAir() && PlayableRecord.canShowMessage(slot.pos.getX() + 0.5, slot.pos.getY() + 0.5, slot.pos.getZ() + 0.5)) {
            var tracks = PlayableRecord.getTracks(world.registryAccess(), request.disc);
            if (request.track < tracks.size()) client.gui.setNowPlaying(tracks.get(request.track).getDisplayName());
        }
    }

    private static void fail(Slot slot, Request request) {
        if (slot.pending != request) return;
        slot.pending = null; cancel(request); restoreSelection(slot);
        LOGGER.warn("Album jukebox replacement failed at {}; existing audio was preserved when available", slot.pos);
    }

    private static void restoreSelection(Slot slot) {
        slot.jukebox.stopPlaying();
        Request active = slot.active;
        if (active != null && ItemStack.matches(active.disc, slot.jukebox.getItem(active.index))) {
            // Etched recalculates the disc on the first call and resets its track to zero.
            slot.jukebox.setPlayingIndex(active.index, 0);
            slot.jukebox.setPlayingIndex(active.index, active.track);
        }
    }

    private static void cancel(Request request) {
        if (request == null) return;
        if (request.playing != null) stopSound(request.playing);
        if (request.source instanceof PreparedPlayback prepared) prepared.etchedhostedaudio$cancel();
    }
    private static void stopSound(SoundInstance sound) {
        if (sound instanceof StopListeningSound listening) listening.stopListening();
        Minecraft.getInstance().getSoundManager().stop(sound);
    }
    private static void stop(Slot slot) {
        cancel(slot.pending); cancel(slot.active);
        slot.pending = null; slot.active = null;
        SoundInstance old = records().remove(slot.pos);
        if (old != null) stopSound(old);
        if (world != null) SoundTrackerAccess.etchedhostedaudio$notifyNearby(world, slot.pos, false);
    }

    public static void reset() {
        for (Slot slot : SLOTS.values()) { cancel(slot.pending); cancel(slot.active); }
        SLOTS.clear(); world = null;
    }
    public static void tick() {
        ClientLevel current = Minecraft.getInstance().level;
        if (current != world) { reset(); world = current; }
        if (world == null) return;
        var iterator = SLOTS.values().iterator();
        while (iterator.hasNext()) {
            Slot slot = iterator.next();
            if (world.getBlockEntity(slot.pos) != slot.jukebox) { stop(slot); iterator.remove(); }
        }
    }
}
