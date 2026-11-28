package com.ashley.etchedhostedaudio.audio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class HostedSettingsTest {
    @TempDir Path directory;
    @Test void roundTripsMultipleHostsAtomicallyAndRetainsUnicode() throws Exception {
        Path file = directory.resolve("etched-hosted-audio.properties");
        HostedSettings settings = new HostedSettings("https://audio.example.com/audio/, https://other.example.com/música/", 1024);
        settings.save(file);
        assertEquals(settings, HostedSettings.load(file));
        assertEquals(2, settings.prefixes().size());
        new HostedSettings("", 512).save(file);
        assertTrue(HostedSettings.load(file).prefixes().isEmpty());
        try (var files = Files.list(directory)) { assertEquals(1, files.count()); }
    }
    @Test void invalidSettingsNeverReplaceWorkingConfiguration() throws Exception {
        Path file = directory.resolve("settings.properties");
        HostedSettings valid = new HostedSettings("https://audio.example.com/audio/", 512);
        valid.save(file);
        for (String prefix : new String[]{"http://public.example/audio/", "https://example.com/audio", "https://example.com/audio/?token=private", "https://example.com/audio/,", "https://example.com/../audio/"})
            assertThrows(IllegalArgumentException.class, () -> new HostedSettings(prefix, 512));
        assertThrows(IllegalArgumentException.class, () -> new HostedSettings("", 99));
        assertThrows(IllegalArgumentException.class, () -> new HostedSettings("", 16385));
        assertThrows(IllegalArgumentException.class, () -> new HostedSettings(String.join(",", java.util.Collections.nCopies(17, "https://example.com/audio/")), 512));
        assertEquals(valid, HostedSettings.load(file));
    }
    @Test void malformedAndOversizedFilesAreRejected() throws Exception {
        Path file = directory.resolve("settings.properties");
        Files.writeString(file, "cacheMiB=not-a-number\n");
        assertThrows(IllegalArgumentException.class, () -> HostedSettings.load(file));
        Files.writeString(file, "x".repeat(16385));
        assertThrows(java.io.IOException.class, () -> HostedSettings.load(file));
    }
    @Test void serializedSizeLimitPreservesExistingSettings() throws Exception {
        Path file = directory.resolve("settings.properties");
        HostedSettings valid = new HostedSettings("https://audio.example.com/audio/", 512);
        valid.save(file);
        HostedSettings oversized = new HostedSettings("https://example.com/" + "音".repeat(3000) + "/", 512);
        assertThrows(java.io.IOException.class, () -> oversized.save(file));
        assertEquals(valid, HostedSettings.load(file));
    }
}
