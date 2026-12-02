# Etched Hosted Audio

Play audio from your own HTTPS host through Etched and keep a local copy for later playback.

Requires **Minecraft 1.21.1**, **Etched 5.1.0** and **NeoForge 21.1.262**. Install on each listening client. The Minecraft server does not need the addon; audio files are served by a separate web server.

## Setup

Open **Mods → Etched Hosted Audio → Config**, enter your audio folder's HTTPS prefix, save and restart Minecraft. You can also edit `config/etched-hosted-audio.properties`:

```properties
allowedPrefixes=https://audio.example.com/audio/
cacheMiB=512
```

Replace the example with your host. Prefixes must end in `/`. Separate multiple prefixes with commas. This setting covers the whole folder, including files added later.

Use the full URL in an Etched disc, for example `https://audio.example.com/audio/song-v1.ogg`. The addon buffers the beginning while the rest downloads. Completed files are reused across client restarts, including while the host is offline. Use a new filename when replacing a song.

## Features

- Hosted MP3, OGG and WAV playback with a persistent client cache.
- Configurable disk limit and eviction of older unused files.
- In-game settings, cache usage and confirmed clearing of unused downloads.
- Shared downloads for the same URL, with independent playback positions.
- Supported public SoundCloud fallback and ordinary AAC HLS decoding.

Etched items, URLs, metadata and artwork remain unchanged. SoundCloud URLs are not converted into hosted-file URLs. Encrypted and restricted streams are unsupported.

## Limits

Hosted files must provide Content-Length and be at most 100 MiB. The default cache limit is 512 MiB. Transfers have bounded workers, queues, redirects and timeouts. Live radio is not cached. Query strings, URL credentials and fragments are not accepted for hosted files. Settings changes require a restart.

The cache is stored in `etched-hosted-audio-cache` inside the client instance. Clearing unused files leaves playing audio and active downloads alone. Cached files have opaque names; do not rename them.

See [installation](INSTALL.md), [support](SUPPORT.md), [Windows hosting](hosting/windows/README.md), [changelog](CHANGELOG.md) and [third-party notices](THIRD-PARTY-NOTICES.md).

## Build

Use JDK 21 and supply the original Etched 5.1.0 JAR. Copy it to `libs/etched-5.1.0.jar`, extract `META-INF/jarjar/jlayer-1.0.3.jar` from it into `libs/`, then run:

```
./gradlew test build packagedCheck --no-configuration-cache
```

The playable artifact is `etchedhostedaudio-1.0.3.jar` in `build/libs`. Etched itself is not bundled. Tests use original generated tones. Verification reports are kept under `reports/`.

Inside the author's workspace, successful `build` runs also copy the playable JAR to the shared `LATEST BUILT JARS` folder next to the project, keeping only the latest JAR for this mod. A standalone clone skips that step; the JAR is in `build/libs`.

## Release licence

Closed-source ARR publication is pending resolution of Etched's GPL integration and bundled decoder obligations. The current build retains its existing licence and notices; it is not an ARR release. See [licensing notes](licensing/RELEASE-LICENSING.md).
