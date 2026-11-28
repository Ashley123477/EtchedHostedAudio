package com.ashley.etchedhostedaudio.client;

import com.ashley.etchedhostedaudio.audio.PlaybackSession;
import gg.moonflower.etched.api.util.DownloadProgressListener;
import net.minecraft.network.chat.Component;

/** Cancelled preparation is not a download failure and must not blacklist the URL. */
public record PlaybackDownloadListener(PlaybackSession session, DownloadProgressListener delegate) implements DownloadProgressListener {
    @Override public void progressStartRequest(Component text) { if (!session.cancelled()) delegate.progressStartRequest(text); }
    @Override public void progressStartDownload(float size) { if (!session.cancelled()) delegate.progressStartDownload(size); }
    @Override public void progressStagePercentage(int percent) { if (!session.cancelled()) delegate.progressStagePercentage(percent); }
    @Override public void progressStartLoading() { if (!session.cancelled()) delegate.progressStartLoading(); }
    @Override public void onSuccess() { if (!session.cancelled()) delegate.onSuccess(); }
    @Override public void onFail() { if (!session.cancelled()) delegate.onFail(); }
}
