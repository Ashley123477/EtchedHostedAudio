# Stream cleanup crash fix — 1.0.2, 2026-10-23

Inspected the supplied client crash report and the corresponding instance log. The first sound-executor failure was a `CompletionException` from Etched's `AsyncInputStream` after a socket connection reset at 16:41:59. Its `close()` joins the failed transfer without converting the unchecked exception. Minecraft removes the channel from its pool before destroying it, but only catches `IOException` during stream closure. The unchecked failure interrupts the remaining handle cleanup; subsequent ticks repeatedly report an unknown channel, and the disconnect at 17:00:26 encounters that damaged state.

- A standalone reproducer against the original Etched 5.1.0 JAR confirmed the unchecked close failure after an injected socket reset.
- The client fix converts failed/cancelled transfer joins during stream closure into a fixed, checked IO diagnostic so Minecraft completes normal channel cleanup. It does not suppress unknown-channel errors globally.
- Album decoders now transfer input ownership when actually attached on the sound thread. Replacement invalidates the old session but leaves attached inputs open until normal channel destruction; unclaimed preparations still cancel promptly.
- All 45 unit tests passed, including attached-input ownership and cancellation before handoff.
- A real NeoForge 21.1.262 + Etched 5.1.0 client passed the injected failed-transfer/actual-channel-release/subsequent-tick/stop-all regression, stream ownership checks, and the existing album handoff checks. The injected cleanup failure produces one expected checked-error log entry, with no unknown-channel errors.
- This verification uses generated audio and a synthetic client level; it does not launch the installed modpack or modify its worlds/configuration.

# Playback fixes — 1.0.1, 2026-10-20

The 1.0.1 client addon prepares album-jukebox replacements before stopping existing audio, validates queued completion callbacks against the current playback and selection revision, retries failed source futures on a new selection, and cancels unfinished hosted transfers after their final reader closes. Other listeners sharing a transfer and completed cache files are preserved.

- All 43 JUnit tests passed, including cancellation of stalled/queued transfers, independent shared listeners, late stream disposal and invalidated callbacks.
- The final `test`, `build` and `packagedCheck` tasks passed. The checked `etchedhostedaudio-1.0.1.jar` was copied to `../LATEST BUILT JARS`; release checks verified bundled decoder operation, persistent cache reuse, loader metadata, and exclusion of development smoke classes.
- A real NeoForge 21.1.262 client with Etched 5.1.0 applied all required mixins. Its sound engine exercised first playback after a blacklisted URL and cached failed future, an injected HTTP 503 replacement failure, successful retry, a delayed replacement superseded by another song, a queued old completion callback, and block-unload cleanup.
- The client integration uses a synthetic level and generated WAV tones outside audible range. It does not open a saved world or reproduce Billy's exact NPC script. Injected HTTP failures and cancelled preparations produce expected upstream decoder-error log entries.
- Reproduce the integration with `./gradlew runClient -PplaybackSmoke --no-configuration-cache`; inspect `run/isolated-playback-client/playback-integration-result.txt` for explicit PASS/FAIL. A successful Gradle client exit alone is insufficient.

The earlier verification below is historical evidence for the original decoder work.

# Verification — 2026-10-06

This report records the original 1.0.0 SoundCloud work. Version 1.1.0 adds opt-in hosted audio; its current tests and limits are documented in [HOSTED-AUDIO-VERIFICATION.md](HOSTED-AUDIO-VERIFICATION.md).

## Evidence inspected before implementation

Read the supplied BlockMigrator `ETCHED-FORMAT-AND-DOWNLOAD-AUDIT.md` as context only. No BlockMigrator runtime/code is required. Fetched upstream 1.21.x source at commit `9cecd797bdb81615111b8fc46fdea6b1092a459d`, inspected the installed Etched 5.1.0 JAR's metadata and bytecode, and copied it to local build dependencies. The original installed artifact SHA-256 is recorded in THIRD-PARTY-NOTICES.md. Upstream and installed signatures show HashSet/first-match selection, MP3-only parsing, no candidate IOException fallback and the client sound cache/decoder path. Etched's existing data components and registries were not patched.

## Automated offline tests

**16 tests passed, zero skipped/failed.** JUnit fixtures are original 440 Hz tones, not downloaded songs. Coverage includes:

- HTTP 404 endpoint fallback to a second real MP3 stream.
- Successful resolution JSON followed by invalid MP3 audio, then fallback to decoded AAC HLS.
- Expired signed-stream HTTP 403 followed by one fresh metadata/resolution pass.
- Permanent 404 bounded to two endpoint attempts with redacted diagnostic text.
- Restricted/preview/unknown policy rejection before audio requests.
- Missing/malformed/unstreamable metadata and one malformed candidate beside a valid candidate.
- Encrypted transcoding rejection without requesting the endpoint/key.
- Encrypted ordinary HLS rejection before segment/key fetch.
- Relative HLS segments and initialization-map ordering, and master-variant fallback.
- Empty, malformed, live, unsafe and range HLS rejection.
- Actual ADTS and fragmented-MP4 AAC tone decoding, with rate/channels/16-bit nonzero PCM verified through **Etched's actual WaveDataReader**.
- Truncated MP4 and invalid AAC/MP3 rejection.
- Host scoping preserving other providers and rejecting lookalike hosts, including legacy HTTP SoundCloud dispatch.
- Initialization map plus fragmented media downloaded separately and decoded together.

`packagedCheck` passed against the **shaded release JAR**, rather than unbundled source output: ADTS/fMP4 decoding works, private decoder classes and loader metadata exist, no global Java Sound service provider/original JAAD namespace is present, and the development SmokeClient is absent.

These tests exercise the new fallback, demuxing/decoding and access decisions. They are not tests of SoundCloud availability, all media containers, every timeout path or every Etched block interaction.

## Isolated live requests and decoder checks

Public requests used no account login or subscription credentials. Full public control audio was held in memory and discarded. No DRM keys/licenses were requested; no signed URLs, client IDs or track-authorization tokens were persisted in evidence.

`owlcityofficial/fireflies`: metadata HTTP 200; policy MONETIZE; MP3 HLS resolution HTTP 404. AAC CBC/CTR resolution JSON HTTP 200 and manifest retrieval HTTP 200. CBC manifest: SAMPLE-AES with FairPlay key-delivery format. CTR manifest: Widevine and PlayReady key formats, with SAMPLE-AES/SAMPLE-AES-CTR. Both use MP4 initialization maps. Those successful JSON requests do not establish access to playable clear AAC. Patched preparation correctly fails with MP3 404 and unsupported encrypted-HLS diagnostics. **Fireflies is not fixed.**

`forss/flickermood`: metadata HTTP 200; policy MONETIZE; ordinary MP3 HLS/progressive and AAC HLS endpoints HTTP 200. Ordinary AAC includes an initialization map and fragmented MP4 media. MP3 full download and decoder validation succeeded (3,422,666 bytes). Forced AAC-only selection downloaded ordinary HLS and decoded a complete PCM WAV (37,732,396 bytes). The `audio/mpegurl` ABR endpoint still returned 404.

MONETIZE is accepted alongside ALLOW because the control track demonstrates publicly accessible clear audio under that policy. BLOCK/SNIP/subscription/unknown policies, snippets and encrypted formats remain rejected.

## NeoForge integration and side checks

An isolated **real NeoForge 21.1.255 client** with the installed Etched 5.1.0 loaded the required Mixin successfully. Mixin export/log shows `SoundSourceManagerMixin` applied to the real manager and `PlaybackDiagnosticMixin` applied to the real playback class; SoundCloud query/fragment credentials are stripped from its playback error URL argument. Calling the real `getAudioSource`/`openStream` path for the public control track returned 3,422,666 bytes and passed MP3 decode validation. The client exited automatically. No client world was opened. This smoke used development classes; the separate packaged check verifies decoder relocation/archive contents.

A dedicated development server also loaded Etched and the patch without client-class errors, demonstrating client-side Mixin exclusion. Gradle's development launch automatically started a **new disposable world under this workspace's `run/isolated-server`**, despite the intended loader-only check; it was stopped after successful startup. No existing world or installed pack was changed. The server run did not test audio, which runs on clients. No test server remains running.

Disc, radio, boombox and album-jukebox audio all call the same client manager according to source inspection. Their physical in-world interactions, metadata/artwork UI and saved-item round trips were not separately tested. The patch introduces no item/component/NBT hooks or registrations, so saved data remains owned by Etched.

## Audible playback

**User-confirmed for Flickermood.** The user subsequently reported that Flickermood works in their test environment. This is separate from the automated decoding and manager checks. Audible Fireflies playback remains unverified and its download still fails. Individual disc/radio/boombox/album-jukebox interactions were not all independently verified.

## Follow-up: SoundCloud-only Fireflies playback

The user requires audio from SoundCloud; no local-file substitution or alternate-upload remapping was added.

The user also reported that Fireflies fails in their normal browser. This corroborates failure outside the patched Minecraft client, but does not identify whether the cause is regional availability, account access or a SoundCloud stream outage. A browser-player integration therefore has no demonstrated working Fireflies source in this environment.

On 2026-10-06, clicking Play on the official Fireflies webpage in the anonymous Codex in-app browser opened a sign-in prompt. The official widget for track 46352948 loaded metadata, but clicking its Play button did not show playback progression. This is an unsuccessful browser check, not proof that Fireflies fails in every browser or account, and not an audible playback verification. No account was created, credentials entered, or DRM license acquired. The temporary test tab was closed.

A bounded anonymous request to the official API route `https://api.soundcloud.com/tracks/soundcloud%3Atracks%3A46352948/streams` returned **HTTP 401**. This confirms an authentication prerequisite; it does not establish the authenticated track's access level or available formats.

SoundCloud's [official API guide](https://developers.soundcloud.com/docs/api/guide) requires a registered application and OAuth token, including for public playback through the client-credentials flow. It also explicitly distinguishes playable, preview and blocked off-platform access. No registered application credentials were supplied, so the authenticated API route remains untested. Application registration is not a guarantee of Fireflies playback and must not be presented as a fix or a reason to purchase a subscription.

The next concrete investigation is an authorized official-API request with a registered application's token, followed by full stream download and decoder validation if SoundCloud offers clear playable audio. If that route is blocked or supplies only DRM-protected media, native Etched PCM decoding cannot consume it. An authorized player integration would require a separate browser/media engine with the relevant supported DRM system, legitimate license/session handling, playback controls and device volume/lifecycle integration. SoundCloud's widget alone does not provide Etched with PCM audio or prove such integration is feasible. That work is beyond the current small decoder/downloader patch; no implementation or success is claimed.

## Build and scope

JDK 21; NeoForge 21.1.255; exact Etched dependency `[5.1.0]`; GPL-3.0-only patch with separate bundled decoder notices/source. Build, tests and packaged check succeeded. Original packs and original worlds were read-only. The new disposable server world is a build-test artifact, not a migrated user world. This mod has no BlockMigrator/CrimeAdditions/CalemiCrime/CEconomy/CPlots dependency and performs no migration.

