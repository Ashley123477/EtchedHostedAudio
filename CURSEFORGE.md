# CurseForge listing

**Publication status:** current build is 1.0.3. ARR licensing is unresolved; do not upload this build as ARR. See `licensing/RELEASE-LICENSING.md`.

## Summary

Play hosted audio through Etched and cache it locally for future playback.

## Description

Etched Hosted Audio adds a persistent client cache for audio played through Etched. Host your MP3, OGG and WAV files on an HTTPS server, configure the folder URL once, then use individual file links in Etched discs.

The first playback starts after a short buffer while the rest downloads. Once complete, later plays use the local copy—even after restarting Minecraft. Adding songs under the same configured folder does not require a modpack update.

Open **Mods → Etched Hosted Audio → Config** to set allowed audio folders and the cache limit, view usage, or clear unused downloads. Settings changes require a restart. Playing tracks and active downloads are kept when clearing the cache.

Install on each listening client alongside **Etched 5.1.0**. Built for **Minecraft 1.21.1 and NeoForge 21.1.262**. The Minecraft server does not need the addon. Your HTTPS host can run on the same machine as Minecraft or elsewhere.

```properties
allowedPrefixes=https://audio.example.com/audio/
cacheMiB=512
```

Use your own hostname and a prefix ending in `/`. Each disc needs the full filename, such as `https://audio.example.com/audio/song-v1.ogg`. Use a new filename when replacing a song so clients fetch the updated file.

Hosted files must provide Content-Length and be at most 100 MiB. Live radio is not cached. The addon includes fallback for supported public SoundCloud streams and ordinary AAC HLS decoding. Encrypted and restricted streams are unsupported.

No music is bundled. Host files you own or have permission to distribute. Existing Etched discs, metadata and artwork are preserved. SoundCloud URLs are not replaced with hosted files.

Built for [Etched](https://github.com/jacksonhardaway/etched). Third-party decoder credits and licences are included with the mod.

## Upload files

- Main file: `etchedhostedaudio-1.0.3.jar`.
- Tags: Minecraft 1.21.1, NeoForge; first public release recommended as Beta.
- Required dependency: Etched; supported version 5.1.0.
- Avatar: `branding/etched-hosted-audio-400.png`.
- Gallery: `branding/settings-screen.png` (actual Minecraft screenshot).
- Support: enable project comments and use `SUPPORT.md` for reporting instructions.

Choose the licence only after resolving the licensing notes. The local source bundle is retained for build/review purposes and has not been published. A closed-source release cannot be prepared by simply removing third-party notices or source obligations.
