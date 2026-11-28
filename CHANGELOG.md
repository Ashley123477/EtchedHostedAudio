# Changelog

## 1.0.3

- Verify cached hosted files (SHA-256) without holding the cache lock, so closing or starting other hosted sounds no longer waits behind hashing a file of up to 100 MiB.
- Cut SoundCloud memory use: downloads with a known length are read straight into a single array, HLS segments and decoded AAC audio are kept as chunks instead of growing buffers that are then copied whole. A 100 MiB track now peaks at about its own size rather than several times it.
- Hosted downloads now time out only when no data arrives for 120 s (with a 30-minute overall cap), instead of failing any download, and the playback reading from it, that takes longer than 120 s in total on a slow but working connection.
- Keep SoundCloud AAC audio that ends with a trailing tag or a cut-off last frame instead of rejecting the whole track.

## 1.0.2

- Fix a client crash after a streamed-audio connection fails: Etched's asynchronous stream cleanup now reports a checked IO failure so Minecraft can finish releasing the sound channel.
- Prevent the resulting repeated "Tried to release unknown channel" errors and disconnect crash for this failure path.
- Keep attached album-jukebox streams under the sound engine's ownership until channel cleanup, avoiding early input closure when switching songs or unloading players.
- Preserve cancellation of preparations that have not yet attached to a sound channel.

## 1.0.1

- Prepare album-jukebox replacement audio before stopping the current song; preserve the current song when preparation fails.
- Ignore completion callbacks belonging to replaced songs and cancel preparation on block unload or disconnect.
- Allow a new album selection to retry a previously failed URL and discard failed source-cache futures.
- Cancel unfinished hosted downloads when their final listener closes, freeing queued requests while preserving other listeners and completed files.

## 1.0.0

- Update the NeoForge build target and minimum dependency to 21.1.262.
- Copy successful builds to the configured latest-JAR folder, replacing older JARs for this mod.

Initial release of Etched Hosted Audio for Minecraft 1.21.1 and Etched 5.1.0.

- Play hosted MP3, OGG and WAV files while downloading.
- Cache completed files locally for later playback and client restarts.
- Configure audio hosts and disk limits from the Mods menu.
- View cache usage and clear unused files without interrupting playing audio.
- Bound downloads, redirects, file sizes and retries.
- Fall back between supported public SoundCloud streams and decode ordinary AAC HLS.
- Preserve Etched's existing items, saved URLs, metadata and artwork.
