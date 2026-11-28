# Dedicated audio hosting — implemented client behaviour

Status: the opt-in client feature is implemented in 1.1.0 and verified with isolated automated and real Etched decoder checks. See [verification](HOSTED-AUDIO-VERIFICATION.md) and [installation](../INSTALL.md). The server is Windows with AMP; actual hosting access and HTTPS/domain details are still pending. No production server, installed pack or world has been changed.

## Desired flow

1. The dedicated machine serves permitted MP3/OGG files over HTTPS through a web server separate from the Minecraft protocol.
2. A listening client requests a track on first encounter. It buffers enough encoded audio to start playback while a background worker continues downloading to a temporary file.
3. Playback reads the growing file, waiting for new bytes off the game/render thread. A temporary lack of bytes must not be treated as end-of-file.
4. After successful complete download and integrity validation, the temporary file becomes the reusable local cache entry. Truncated/failed files never become valid entries.
5. Later encounters use that client's complete cached file. Other players perform their own first download.

## What Etched 5.1.0 already does

Source inspected: `build/upstream/src/main/java/gg/moonflower/etched/api/sound/source/AudioSource.java`, `RawAudioSource.java`, and `client/sound/SoundCache.java`.

For ordinary cacheable files, `downloadTo` calls `SoundCache.updateCache` (which copies the entire stream) before returning the supplier that opens the local file. `RawAudioSource.openStream` waits for that supplier. Therefore ordinary direct-file playback starts after full download.

The non-cacheable streaming branch returns an asynchronous network stream, but does not simultaneously persist a reusable audio file. Changing HTTP headers to force this branch does not provide the requested combination of early playback and persistent caching.

## Client implementation and remaining scope

- Scope the new path to configured, explicitly approved audio hosts; preserve existing SoundCloud, Bandcamp and other direct-file handling by default.
- Keep existing disc URLs and components unchanged. If existing SoundCloud discs must use hosted replacements, supply an explicit URL-to-hosted-file mapping; do not guess replacement songs. Mapping is separate from cache functionality.
- Use bounded background downloads, request deadlines, a startup buffer and a growing-file reader that blocks only the audio/IO worker. Coalesce concurrent requests for the same cache key.
- Validate download length and record a SHA-256 before publishing a complete cache entry; verify that checksum when opening cached data. A trusted publisher manifest is not implemented. Early playback begins before whole-file decoding, so restrict sources to the configured host and keep transfer/resource limits.
- Interrupted playback must not leave unbounded work: limit active transfers, define cancellation behaviour, and remove incomplete cache files after failure or restart. A complete cache entry should survive reconnects and client restarts.
- Use a configurable disk budget and eviction. Use versioned filenames so changed audio does not silently reuse the old cache. There is no manifest update poll.
- Never treat server placement of a disc as a reason to prefetch all world audio. Fetch only when the client requests playback.

## Verification scope

Original generated tones on isolated gated HTTP hosts prove decoded PCM before the download finishes. Repeat playback and restart reuse, simultaneous listeners, distinct cache stores, truncation, stalls/timeouts, cancellation, corruption, logical disk budget exhaustion and incomplete-file cleanup are tested. WAV/OGG also pass through the actual Etched playback path in a real NeoForge client. Human-audible playback, all device interactions and deployment on the actual AMP server remain separate manual checks.

## Hosting prerequisites

Need the server OS/type, ability to run a separate HTTPS web server, available hostname/certificate and the permitted source audio directory. Keep HTTP delivery separate from Minecraft packets. Access controls must match distribution permissions. No production publishing or audio upload has been performed.
