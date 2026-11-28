package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Per-playback budget. Never include remote URL/body/exception text in errors. */
public final class BoundedHttp implements SoundCloudAudio.Transport {
    private final Proxy proxy;
    private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
    private int requests;
    public BoundedHttp(Proxy proxy) { this.proxy = proxy; }
    @Override public byte[] get(URI uri, int max) throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            URI current = uri;
            for (int redirect = 0; redirect <= 4; redirect++) {
                check();
                if (++requests > 512) throw new IOException("request budget exceeded");
                if (!"https".equals(current.getScheme()) || current.getUserInfo() != null || current.getHost() == null)
                    throw new IOException("unsafe stream URI");
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) current.toURL().openConnection(proxy);
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(10000);
                    c.setInstanceFollowRedirects(false);
                    c.setRequestProperty("User-Agent", "Minecraft Java/1.21.1");
                    c.setRequestProperty("Accept", "*/*");
                    int status = c.getResponseCode();
                    if (status >= 300 && status <= 399) {
                        String location = c.getHeaderField("Location");
                        if (location == null) throw new IOException("missing redirect location");
                        current = current.resolve(location);
                        continue;
                    }
                    if (status != 200) {
                        if (attempt == 0 && (status == 429 || status >= 500)) break;
                        throw new Status(status);
                    }
                    long length = c.getContentLengthLong();
                    if (length > max) throw new IOException("response size limit");
                    if (length >= 0) try (InputStream in = c.getInputStream()) {
                        // Known length: read straight into the final array (no growth doubling, no copy).
                        byte[] out = new byte[(int) length];
                        for (int at = 0, n; at < out.length; at += n) {
                            check();
                            n = in.read(out, at, Math.min(16384, out.length - at));
                            if (n < 0) throw new IOException("truncated response");
                        }
                        if (in.read() >= 0) throw new IOException("response size limit");
                        return out;
                    }
                    try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[16384];
                        for (int n; (n = in.read(buffer)) >= 0;) {
                            check();
                            if (out.size() + n > max) throw new IOException("response size limit");
                            out.write(buffer, 0, n);
                        }
                        return out.toByteArray();
                    }
                } catch (Status e) { throw e; }
                catch (IOException e) {
                    // Timeout/transport failures do not retry indefinitely or disclose signed URLs.
                    throw new IOException("network request failed");
                } catch (RuntimeException e) { throw new IOException("malformed stream URI"); }
                finally { if (c != null) c.disconnect(); }
            }
        }
        throw new IOException("redirect or transient retry limit");
    }
    public void check() throws IOException {
        if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline)
            throw new IOException("playback deadline exceeded");
    }
    public static final class Status extends IOException {
        public final int code;
        public Status(int code) { super("HTTP " + code); this.code = code; }
    }
}
