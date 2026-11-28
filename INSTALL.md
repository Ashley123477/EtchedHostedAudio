# Installation

1. Use Minecraft 1.21.1, NeoForge 21.1.262 and the original Etched 5.1.0.
2. Replace any older patch JAR with `etchedhostedaudio-1.0.3.jar` in the **client** instance's `mods` folder alongside Etched. Do not keep both versions installed.
3. Restart Minecraft. Existing current-format Etched discs and saved SoundCloud URLs use the patch automatically.

The internal mod ID is `etchedhostedaudio`. Remove `etchedsoundcloudfix` JARs before installing; both intercept the same Etched path and must not coexist. Configuration and cache paths remain unchanged. Hosted discs continue using their existing file URLs.

Clients require the patch because Etched's sound cache, downloader, decoder and OpenAL playback run on each listening client. Dedicated servers do not need it. Installing it on a server is harmless but adds no playback functionality and still requires Etched 5.1.0. Other Etched versions fail the loader's explicit dependency check; do not widen it without re-auditing the API and bytecode. Newer NeoForge 21.1 releases are allowed by metadata but were not verified here.

No extra decoder installation, FFmpeg, item conversion or other patch mod is required. SoundCloud fixes require no configuration. Keep Etched's usual dependencies. Do not install the `-sources` or `-unbundled` development JARs.

## Optional dedicated-server audio

You can now use **Mods → Etched Hosted Audio → Config** to edit folder prefixes and cache size, see usage, and clear unused downloaded audio. Saving validates settings and writes the same properties file; restart Minecraft afterward. Clear Cache asks for confirmation and preserves playing tracks and active transfers. The usage shown covers completed encoded files; active downloads temporarily use additional reserved space. If caching is disabled/unavailable, clearing is disabled and existing files are retained.

Start the client once to generate `config/etched-hosted-audio.properties`. Close it, set your real audio URL prefix and restart:

```properties
allowedPrefixes=https://audio.your-domain.example/audio/
cacheMiB=512
```

The hostname above is a placeholder. Prefixes must end in `/`; separate multiple prefixes with commas. HTTPS is required except for loopback tests. Each listening client needs this configuration. Cache sizes from 100 to 16384 MiB are accepted. Complete files live under `<client-instance>/etched-hosted-audio-cache` and survive client restarts; eviction removes old entries when space is needed. Delete that folder only while Minecraft is closed if you want to clear the cache.

Host permitted MP3/OGG/WAV files through a separate HTTPS web server on your Windows/AMP machine. A generic [Caddy template](hosting/windows/README.md) and [Windows service setup](hosting/windows/SERVICE.md) are included. The operator must deploy them on the separate hosting machine. Audio must have a positive Content-Length and be no larger than 100 MiB. Use a direct link such as `https://YOUR-AUDIO-HOST/audio/example-v1.mp3` in Etched. Version filenames when replacing audio. No automatic conversion of existing SoundCloud URLs is performed.

The first playback begins after an initial 64 KiB buffer while the rest downloads. Later plays reuse a completed local file, until it is evicted or corrupted. Short files download fully before playback. An unfinished download is cancelled when its final listener stops; other listeners and completed files are preserved. Hosted caching only intercepts configured file URLs. Album-jukebox replacements are prepared before stopping the current song, and a new selection can retry a failed URL.

Use the public `forss/flickermood` SoundCloud track as a control. The patch cannot play DRM-only/restricted streams. `owlcityofficial/fireflies` remains blocked by its public stream offerings. Test disc, radio, boombox and album jukebox playback in a disposable world if you want audible confirmation; no such world is included or modified by this project.

Remove the patch JAR and restart to uninstall. Saved discs, albums and worlds require no reversal. Legacy 1.18.2 disc migration remains a separate task.
