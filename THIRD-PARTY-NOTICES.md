# Third-party notices

The patch source is GPL-3.0-only. No Etched art, sounds, resources or original mod JAR are included in the release or source archive.

## Etched 5.1.0

Copyright Moonflower Studio and contributors. Upstream code is GPLv3; designated resource directories are All Rights Reserved. Original license is preserved in `licenses/Etched-LICENSE.txt`. The patch uses Etched's public API, class and method names and integration signatures; it does not copy its assets or register replacement items. Upstream inspected: https://github.com/jacksonhardaway/etched at commit `9cecd797bdb81615111b8fc46fdea6b1092a459d` (1.21.x). Installed artifact SHA-256: `be4fa9704e3621acd55e738d7dd4d9bb229c13d4b82482044f8c3cba58e1f516`.

## JAAD 0.9.4

Coordinates: `com.tianscar.javasound:jaad:0.9.4`. Published Maven POM declares Apache-2.0 (Karstian Lee / Tianscar). The source archive also retains LGPL-3.0-or-later notices, including Copyright (C) 2011 in-somnia, in several MP4 sample entry files. Both notices and license texts are preserved rather than treating the POM as overriding those headers. See `licenses/Apache-2.0.txt`, `licenses/LGPL-3.0.txt`, GPL text in `LICENSE`, and the complete unchanged `licenses/jaad-0.9.4-sources.jar` supplied in the source/release bundle. No upstream NOTICE file was present in the source JAR.

Binary: https://repo.maven.apache.org/maven2/com/tianscar/javasound/jaad/0.9.4/jaad-0.9.4.jar

Source: https://repo.maven.apache.org/maven2/com/tianscar/javasound/jaad/0.9.4/jaad-0.9.4-sources.jar

Binary SHA-256: `22f9fba52e328bdda2bb01935c5c32fa0625d31fd557b909b5d138b188c8afca`.

Source SHA-256: `edde955a8958744038145b2edee4fbc0e63eb1e24afc7f57175a98048752107f`.

Release modifications: Shadow relocates `net.sourceforge.jaad` into `com.ashley.etchedhostedaudio.internal.jaad` and removes `META-INF/services` entries. Decoder algorithms are unchanged. Removal of the Java Sound SPI avoids affecting other providers; this patch calls the decoder directly. The build script is the reproducible modification recipe. Decoder source and build files are distributed alongside the JAR; retain that source offer/bundle when redistributing.

## JLayer and test tooling

MP3 validation uses Etched's already bundled `com.github.umjammer:jlayer:1.0.3` (`javazoom.jl.decoder`), without redistributing a second copy. JLayer is LGPL-2.1-or-later; its upstream is https://github.com/umjammer/jlayer. Compile/test copies are extracted only into local `libs/` from the supplied Etched JAR.

JUnit, Gradle, NeoForge tooling and Shadow are build/test tools, not included in the playable JAR. Gson is supplied by Minecraft, not bundled by this patch. The original tone fixtures were generated for this project with FFmpeg via imageio-ffmpeg 0.6.0 (test-only, not shipped); the tone files may be used under CC0. No SoundCloud music or stream URLs are included in fixtures or the release.

The supplied decoder can also be recompiled directly: run `licenses/Rebuild-JAAD.ps1` with JDK 21, then build the patch with `-PdecoderJar=build/jaad-rebuild/jaad-rebuilt.jar`. This allows replacing/modifying the LGPL-covered library without relying on the published binary. The NeoForged MDK template files retain their MIT notice in `TEMPLATE_LICENSE.txt`.
