# Initial release cleanup

Version set to 1.0.0 for Etched Hosted Audio's first public release. Earlier prototype artifacts are retained locally and have not been published.

README, listing copy and changelog were shortened. Removed unused build-template guidance and simplified the entry point. The Mixin handler name now describes the shared hosted/SoundCloud interception. Playback, cache paths, configuration, image assets and third-party notices are unchanged.

37 automated tests and the packaged-JAR check pass after these edits. The isolated hosted client integration also passed after the edits: actual Etched WAV/OGG decoding before response completion, persistent cache reuse, and the settings screen Save action. The client exited normally without opening a world. Previous audible tests remain recorded in the verification reports.

ARR publication is unresolved. The current JAR retains GPL-3.0-only metadata and third-party notices. See `licensing/RELEASE-LICENSING.md` and the unsent permission-request draft. A local source bundle is not a public source release; no repository or CurseForge upload was made.
