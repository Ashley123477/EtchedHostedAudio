# Etched Hosted Audio 1.3.0 verification — 2026-10-06

## Automated tests and packaged artifact

37 tests cover the original supported SoundCloud/AAC/HLS behaviors, progressive cache failures/reuse/cancellation, valid/invalid/oversized settings, atomic persistence, cache clearing with playing readers, and clearing while a download is growing. Test audio is generated original tones. Tests do not fetch SoundCloud or third-party music.

The packaged-JAR check loads the release's cache and privately relocated AAC decoder, verifies ADTS/fMP4 decoding and one-request download/reuse across independent cache-engine lifetimes, checks loader identity and exact Etched 5.1.0 compatibility, and checks the packaged config screen, translation file and logo. It rejects test/smoke classes, old package names, global decoder service registration, test audio and upstream assets.

## Minecraft integration and UI

The isolated NeoForge 21.1.255 client with Etched 5.1.0 produces nonzero WAV and OGG PCM through the actual Etched getStream path before its loopback HTTP response finishes. Subsequent playback makes no second request. No world is opened and no music is submitted as an audible song.

The actual config screen was opened in that client. The Save button was exercised, and the IO worker returned the persisted HTTPS prefix and 256 MiB budget. A screenshot was captured and visually inspected for layout/text before copying to `branding/settings-screen.png`. These settings belong only to the separate automated client's directory, not the user's normal test-client configuration. Result files: `run/isolated-hosted-client/hosted-integration-result.txt` and `settings-screen-result.txt`.

A dedicated-server construction check loaded Etched and the addon, verified that client settings were not initialized, and exited during common setup before world start. The separate `run/isolated-hosted-server` contains no world. Client-only screen registration is guarded by physical distribution. Server smoke code is excluded from the release.

## Live requests and human audible evidence

The earlier 1.1.0 hosted OGG test was performed by the user against their own Windows/Caddy host. The user heard playback, closed/restarted Minecraft with Caddy stopped, and heard the same disc again. That is the human audible/persistent offline-cache evidence. New 1.3.0 checks are automated integration/UI checks; no new human audible test or production multiplayer stress test is claimed.

The earlier public SoundCloud controls and failure investigation remain documented separately. The tested restricted Fireflies SoundCloud offering is unsupported; playing a separate hosted OGG does not fix that URL or bypass SoundCloud restrictions.

## Windows deployment tooling

The service installer's PowerShell syntax and non-mutating plan were checked. Its generated Caddyfile was validated successfully with the official standard Windows Caddy v2.11.6 binary using storage/log paths inside `build/caddy-validation`. This did not bind ports, create a Windows service or edit any AMP installation. Actual LocalService installation, ACL behavior, public certificate issuance and automatic startup/recovery across a hosting-machine reboot still need the operator's remote deployment check.

The installer copies a user-supplied official binary, refuses existing services/directories and occupied ports, limits the service account's permissions, protects private certificate storage, and provides automatic startup/recovery and bounded log rotation. The official validation binary is a local test tool under `build/`, not part of the addon or public source bundle.

## Publication and limitations

The public JAR contains code, an original logo, translations and license notices, not music. The corresponding source ZIP includes unchanged JAAD sources/rebuild instructions and full notices. The bundle includes a CurseForge description, support instructions, original icon source and actual screenshot. The operator-specific Caddyfile, cache/runtime data, installed dependency JARs and worlds are excluded. No CurseForge project or public repository has been created/uploaded.

First public release is recommended as Beta pending broader devices, multiplayer concurrency and physical radio/boombox/album-jukebox checks. Cache controls preserve active files but do not cancel ongoing downloads; disabled/unavailable cache clearing is disabled. Settings changes require restart. Existing 100 MiB/file, 120-second deadline, Content-Length, format and URL restrictions remain. Automatic server-supplied host configuration is deferred. No world data, item identifiers, original installed pack or production machine is changed by this build.
