package com.ashley.etchedhostedaudio.client;

import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import net.minecraft.client.sounds.AudioStream;

/** Implemented on Etched's online sounds by the client mixin. */
public interface PreparedPlayback {
    PlaybackSession etchedhostedaudio$session();
    void etchedhostedaudio$prime(AudioStream stream);
    void etchedhostedaudio$cancel();
}
