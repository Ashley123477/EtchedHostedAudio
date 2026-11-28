# Hosted audio verification — 1.1.0 / renamed 1.2.0 — 2026-10-06

## Renamed release verification

Version 1.2.0 is Etched Hosted Audio (`etchedhostedaudio`). The package, entry point, mixin configuration, decoder relocation namespace, generated loader metadata and artifact names were renamed together. Configuration and cache paths remain unchanged. All 31 automated tests passed again with zero failures/errors, and the packaged-JAR check verified the new identity, exact Etched version dependency, decoder decoding and persistent cache reuse; it also rejected old namespace entries, test audio and upstream assets in the release.

The isolated NeoForge 21.1.255 + Etched 5.1.0 client check was rerun under the new mod ID. Actual Etched WAV and OGG decoding produced nonzero PCM before HTTP EOF and subsequent plays reused the cache. The client exited normally. This is automated decoder integration, not human audible verification of the renamed release.

## Automated offline checks

**31 tests passed, zero failures/errors/skips:** 16 existing SoundCloud/AAC/HLS tests and 15 new progressive-cache tests. Tests use loopback HTTP servers and original generated tones, not songs or production infrastructure.

New checks prove WAV and MP3 produce nonzero decoded samples before the HTTP server releases its remaining bytes. The host waits on a latch released only after PCM is read, so this is stronger than observing successful headers or an initialized decoder.

Additional checks cover complete cache reuse after engine restart; concurrent listeners sharing one transfer with independent stream positions; separate clients each downloading once; failed/truncated download rejection and retry; HTML disguised as audio; HTTP errors; stalled response time limits; redirects outside the configured path without contacting their destination; local cache corruption recovery; safe path matching; removal of orphaned incomplete files; exclusive cache directory ownership; closing an initial reader unblocking its pending read while another listener continues; finishing a bounded cache fill after playback closes; active-download disk reservations; least-recently-used eviction; oversized responses and unavailable cache directory errors.

Disk tests exercise logical budget exhaustion and filesystem path errors, not a physically full disk. A completed marker verifies downloaded length and a locally computed SHA-256; it is not an authenticated publisher manifest. Signature checks reject obvious non-audio responses, but do not validate every sample before early playback or prove all codec variants work.

## Release artifact checks

`test build packagedCheck` succeeded with JDK 21. The packaged check loads classes from the shaded **1.1.0 release JAR**, confirms existing AAC decoding/private decoder relocation and absence of Java Sound SPI/development smoke classes, then downloads an original MP3 tone using its hosted-cache implementation. A new cache instance reuses the complete file with exactly one HTTP request across both plays.

## Real NeoForge / Etched integration

`runClient -PhostedSmoke --no-configuration-cache` used **NeoForge 21.1.255 and the installed original Etched 5.1.0** in `run/isolated-hosted-client`, separate from the existing test client and all installed packs/worlds.

The test calls Etched's actual `AbstractOnlineSoundInstance.getStream` path, which traverses its `SoundCache`, injected source manager and existing decoders. WAV and OGG produce nonzero PCM while a loopback host is still withholding the tail. Complete decoded streams finish, and second plays decode from the cache with exactly one audio HTTP request per track. The local server and client then stop automatically. No world was opened. Final evidence: `run/isolated-hosted-client/hosted-integration-result.txt`.

An initial development smoke exited during client initialization and produced shutdown/resource-load errors despite the PCM checks succeeding. The smoke was corrected to stop on a later client tick. The subsequent run passed and exited normally with the sound engine initialized. That initial run is not counted as a clean integration result.

The integration launch used development classes; the separate packaged-JAR check verifies the release's cache code and archive. Two independent cache stores are tested automatically; two full multiplayer clients connected to a production AMP server were not run.

## Audible playback and live deployment

The user confirmed audible hosted OGG playback in the 1.1.0 test client, followed by successful audible replay of the same disc after saving, closing and restarting Minecraft with Caddy shut down. The screenshot showed the completed `.data` file, `.properties` marker and cache lock. This establishes persistent cached playback for that file without the running host. It is user-reported evidence, distinct from automated checks. Individual radio/boombox/album-jukebox interactions and the renamed release's audible playback still need manual checks.

The user manually deployed Caddy on their separate Windows/AMP machine, configured DNS and firewall/router forwarding, obtained a public HTTPS certificate, and reported browser and in-game playback of a hosted OGG file. The assistant supplied configuration instructions; it did not remotely modify that machine. Caddy startup as a persistent Windows service is still a deployment task. No original worlds or installed packs were edited by this project. Loopback HTTP remains a special test exception; configured public audio hosts require HTTPS. Operator-specific hosting details are omitted from the public source/release bundle.

## Limits

The feature is disabled until client host prefixes are configured. It applies to direct `.mp3`, `.ogg` and `.wav` URLs in file-capable playback paths. Live radio, non-cacheable streams, query-bearing/signed URLs and unsupported formats keep their original path or do not match. No SoundCloud-to-hosted-file mapping or migration is performed.

Two active downloads, six queued transfers, a 64 KiB startup buffer, 100 MiB file ceiling, 120-second transfer deadline and 512 MiB default cache budget are intentional bounds. Stopping playback can leave a bounded transfer running to completion. Cache eviction can cause later re-downloads. URLs must identify immutable/versioned files; there is no background update poll, partial-download resumption or cryptographically trusted server manifest. Decoder-specific malformed content can be rejected after early playback has begun.

The original SoundCloud full-track preparation path is unchanged and **Fireflies remains unresolved**. The addon is needed on listening clients; the dedicated server only needs the separately configured audio web host. It contains no songs and adds no dependency on other workspace mods.
