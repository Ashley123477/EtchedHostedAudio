# Support and troubleshooting

Use the CurseForge project's comments for support when it is published. No issue tracker or account has been created automatically. If you later publish this source to GitHub, the included bug-report template and optional build workflow can be used there.

For reports include Minecraft, NeoForge, Etched and addon versions; file format and approximate size; whether it fails on first download or cache reuse; the screen's enabled/disabled/error state; and relevant lines from `logs/latest.log`. Redact account tokens, signed URL queries, private domains/addresses and credentials. Do not attach songs, entire caches, worlds or installed packs. A generated test tone is preferable to sharing music.

## Common problems

- Config button: Mods → Etched Hosted Audio → Config. Hosted caching is opt-in. Enter the HTTPS folder prefix ending in `/`, save and restart Minecraft. You do not list individual songs.
- Caching disabled: no prefix is configured. Other Etched behavior still applies. Unconfigured URLs are not cached by this addon.
- Check configuration: verify prefix syntax, cache budget (100–16384 MiB), directory permissions and that another client is not using the same instance/cache. Invalid settings are not logged verbatim.
- File fails to download: check that the same direct link plays/downloads in a browser, has the correct extension and Content-Length, and is at most 100 MiB. HTML sharing pages and signed query links are not supported hosted-file URLs.
- HTTP works but HTTPS does not: verify public DNS, TCP 80/443 forwarding, firewall rules and Caddy certificate logs. Test from mobile data to distinguish router loopback behavior.
- An updated song still sounds old: use a new filename and disc URL. Cache entries are immutable per URL; the addon does not poll the host for changes.
- Clear Cache removes fewer files than expected: playing files and downloads are protected. Stop playback, allow transfers to finish and try again. Disabled/unavailable caches are not deleted by the screen.
- Offline playback fails: only a completed cached entry works offline. A partial download, eviction, corruption, changed URL or another client instance needs a fresh download.
- Other Etched version: only 5.1.0 is supported. The loader rejects unsupported versions explicitly. Do not override the version range.
- SoundCloud DRM/restricted track: unsupported. Hosted audio is a separate direct-file path, not a restriction bypass or automatic URL conversion.

The dedicated Minecraft server does not need this addon. The separate HTTPS host must remain available for uncached files. First playback may wait for the initial buffer; small files download completely before starting. Unfinished downloads are cancelled when their final listener stops; completed cached files remain available.

## Optional GitHub automation

The workflow intentionally skips until the repository variable `ETCHED_510_URL` is configured with an authorized HTTPS download of the exact original Etched JAR. Its pinned SHA-256 is checked before the dependency is used. The source bundle does not redistribute that JAR. Local builds use `Prepare-Libs.ps1` with your own Etched 5.1.0 file. GitHub automation has not been remotely run because no repository has been created.
