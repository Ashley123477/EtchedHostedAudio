package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

/** Validated, atomically saved settings; no game classes needed. */
public record HostedSettings(String allowedPrefixes, long cacheMiB) {
    public HostedSettings {
        allowedPrefixes = allowedPrefixes.trim();
        if (allowedPrefixes.length() > 8192 || cacheMiB < 100 || cacheMiB > 16384)
            throw new IllegalArgumentException("Invalid hosted audio settings");
        if (!allowedPrefixes.isEmpty()) {
            String[] values = allowedPrefixes.split(",", -1);
            if (values.length > 16) throw new IllegalArgumentException("Too many audio prefixes");
            for (String value : values) ProgressiveCache.prefix(value.trim());
            allowedPrefixes = String.join(",", Arrays.stream(values).map(String::trim).toList());
        }
    }
    public List<URI> prefixes() {
        return allowedPrefixes.isEmpty() ? List.of() : Arrays.stream(allowedPrefixes.split(",")).map(ProgressiveCache::prefix).toList();
    }
    public static HostedSettings load(Path path) throws IOException {
        if (Files.size(path) > 16384) throw new IOException("Hosted settings too large");
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) { properties.load(input); }
        return new HostedSettings(properties.getProperty("allowedPrefixes", ""), Long.parseLong(properties.getProperty("cacheMiB", "512")));
    }
    public void save(Path path) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temporary = Files.createTempFile(path.toAbsolutePath().getParent(), "etched-hosted-settings-", ".tmp");
        try {
            Properties properties = new Properties();
            properties.setProperty("allowedPrefixes", allowedPrefixes);
            properties.setProperty("cacheMiB", Long.toString(cacheMiB));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            properties.store(output, "Hosted audio: comma-separated HTTPS folder prefixes ending in /. Empty disables caching. Restart Minecraft after changes.");
            if (output.size() > 16384) throw new IOException("Hosted settings too large");
            Files.write(temporary, output.toByteArray());
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
    }
}
