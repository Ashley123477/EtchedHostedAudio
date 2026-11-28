package com.ashley.etchedhostedaudio.audio;

import java.io.*;
import java.net.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Encoded audio download-through cache. A completion marker is the commit, never the data file. */
public final class ProgressiveCache implements AutoCloseable {
    private static final long MAX_FILE = 100L * 1024 * 1024;
    private final Path directory;
    private final List<URI> prefixes;
    private final long budget;
    private final int bufferBytes;
    private final long deadlineMillis;
    private final ThreadPoolExecutor downloads = pool("Etched hosted download", 2, 6);
    private final ExecutorService readers = pool("Etched hosted cache IO", 2, 16);
    private final ExecutorService aborts = pool("Etched hosted disconnect", 2, 6);
    private final Map<String, Transfer> transfers = new HashMap<>();
    private final Map<Path, Integer> leases = new HashMap<>();
    private final FileChannel lockChannel;
    private final FileLock directoryLock;
    private volatile boolean closed;
    /** Total download cap in deadlines: 30 minutes at the default 120 s deadline. */
    private static final long MAX_DURATION_FACTOR = 15;

    public ProgressiveCache(Path directory, List<URI> prefixes, long budget) throws IOException {
        this(directory, prefixes, budget, 65536, Duration.ofSeconds(120));
    }

    ProgressiveCache(Path directory, List<URI> prefixes, long budget, int bufferBytes, Duration deadline) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        this.prefixes = List.copyOf(prefixes);
        if (budget < MAX_FILE || bufferBytes < 4096 || deadline.isNegative() || deadline.isZero())
            throw new IllegalArgumentException("Invalid hosted cache limits");
        this.budget = budget;
        this.bufferBytes = bufferBytes;
        this.deadlineMillis = deadline.toMillis();
        Files.createDirectories(this.directory);
        lockChannel = FileChannel.open(this.directory.resolve("cache.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try { acquired = lockChannel.tryLock(); }
        catch (IOException | OverlappingFileLockException e) { lockChannel.close(); throw new IOException("Hosted cache is already in use"); }
        if (acquired == null) { lockChannel.close(); throw new IOException("Hosted cache is already in use"); }
        directoryLock = acquired;
        try { reserve(0); } catch (IOException e) { directoryLock.release(); lockChannel.close(); throw e; }
    }

    private static ThreadPoolExecutor pool(String name, int threads, int queue) {
        // Virtual-thread socket reads are interruptible on Java 21. Keep the same hard worker/queue limits.
        return new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(queue),
                Thread.ofVirtual().name(name + "-", 0).factory(), new ThreadPoolExecutor.AbortPolicy());
    }

    public boolean matches(String url) {
        try { return allowed(URI.create(url)); } catch (IllegalArgumentException e) { return false; }
    }

    private boolean allowed(URI uri) {
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null) return false;
        String path = uri.getPath();
        if (path == null || path.contains("\\") || Arrays.stream(path.split("/", -1)).anyMatch(p -> p.equals(".") || p.equals(".."))) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".wav"))) return false;
        return prefixes.stream().anyMatch(p -> Objects.equals(p.getScheme(), uri.getScheme()) &&
                p.getHost().equalsIgnoreCase(uri.getHost()) && port(p) == port(uri) && path.startsWith(p.getPath()));
    }

    public static URI prefix(String text) {
        URI uri = URI.create(text);
        boolean local = uri.getHost() != null && Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost());
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) && local) || uri.getHost() == null ||
                uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null || !uri.getPath().endsWith("/") ||
                uri.getPath().contains("\\") || Arrays.stream(uri.getPath().split("/", -1)).anyMatch(p -> p.equals(".") || p.equals("..")))
            throw new IllegalArgumentException("Use an HTTPS audio URL prefix ending in / (HTTP only for loopback tests)");
        return uri;
    }

    private static int port(URI uri) { return uri.getPort() < 0 ? ("https".equals(uri.getScheme()) ? 443 : 80) : uri.getPort(); }

    public record Status(int completedFiles, long completedBytes, int pendingDownloads, int protectedFiles) { }

    /** Management disk IO uses the bounded cache workers, never the render thread. */
    public CompletableFuture<Status> status() {
        return manage(() -> {
            int files = 0; long bytes = 0;
            try (var entries = Files.list(directory)) {
                for (Path marker : entries.filter(p -> p.getFileName().toString().matches("[a-f0-9]{64}\\.properties")).toList()) {
                    Path data = dataPath(metadata(marker));
                    if (Files.isRegularFile(data, LinkOption.NOFOLLOW_LINKS)) { files++; bytes += Files.size(data); }
                }
            }
            return new Status(files, bytes, transfers.size(), leases.size());
        });
    }
    public CompletableFuture<Integer> clearUnused() {
        return manage(() -> {
            int removed = 0;
            Set<Path> active = new HashSet<>(leases.keySet());
            transfers.values().forEach(t -> active.add(t.data));
            try (var entries = Files.list(directory)) {
                for (Path marker : entries.filter(p -> p.getFileName().toString().matches("[a-f0-9]{64}\\.properties")).toList()) {
                    Path data = dataPath(metadata(marker));
                    if (!active.contains(data)) {
                        Files.deleteIfExists(marker);
                        Files.deleteIfExists(data);
                        removed++;
                    }
                }
            }
            clean();
            return removed;
        });
    }
    private <T> CompletableFuture<T> manage(Callable<T> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try { readers.execute(() -> {
            synchronized (this) {
                try {
                    if (closed) throw new IOException("Hosted cache is closed");
                    result.complete(action.call());
                } catch (Exception e) { result.completeExceptionally(safe(e)); }
            }
        }); } catch (RejectedExecutionException e) { result.completeExceptionally(new IOException("Hosted cache IO busy; retry later")); }
        return result;
    }

    /** The future and all disk/network work run on bounded workers, never on the caller thread. */
    public CompletableFuture<InputStream> open(String url) {
        return open(url, Proxy.NO_PROXY);
    }
    public CompletableFuture<InputStream> open(String url, Proxy proxy) {
        CompletableFuture<InputStream> result = new CompletableFuture<>();
        if (!matches(url)) return CompletableFuture.failedFuture(new IOException("Hosted audio URL is outside configured prefixes"));
        try { readers.execute(() -> {
            try {
                InputStream stream = openBlocking(URI.create(url), proxy);
                if (!result.complete(stream)) stream.close();
            } catch (Exception e) { result.completeExceptionally(safe(e)); }
        }); } catch (RejectedExecutionException e) { result.completeExceptionally(new IOException("Hosted cache IO queue full; retry later")); }
        return result;
    }

    private record Cached(Path data, long size, String sha256) { }

    private InputStream openBlocking(URI uri, Proxy proxy) throws IOException {
        String key = hex(digest().digest(uri.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Path marker = directory.resolve(key + ".properties");
        // Second pass: while this thread hashed a bad file, another may already have re-downloaded and committed it.
        for (int attempt = 0; attempt < 2; attempt++) {
            Cached cached = claimCached(marker);
            if (cached == null) break;
            // Hash up to 100 MiB WITHOUT the cache monitor: release()/retain() run on client threads (stream
            // close) and must never wait behind disk hashing. The lease taken in claimCached stops eviction meanwhile.
            boolean valid = false;
            InputStream input = null;
            try {
                valid = Files.size(cached.data()) == cached.size() && checksum(cached.data()).equals(cached.sha256());
                if (valid) {
                    input = Files.newInputStream(cached.data());
                    try { Files.setLastModifiedTime(marker, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())); }
                    catch (IOException ignored) { /* LRU hint only */ }
                }
            } catch (Exception e) { valid = false; }
            if (valid && input != null) return leased(input, cached.data());
            invalidate(marker, cached.data());
        }
        return startOrJoin(key, uri, proxy);
    }

    /** Reads the marker and leases its data file, or discards a malformed marker. Short; holds the monitor. */
    private synchronized Cached claimCached(Path marker) throws IOException {
        if (closed) throw new IOException("Hosted cache is closed");
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return null;
        try {
            Properties meta = metadata(marker);
            Path data = dataPath(meta);
            long size = Long.parseLong(meta.getProperty("size"));
            String sha = meta.getProperty("sha256");
            if (size <= 0 || size > MAX_FILE || sha == null || !Files.isRegularFile(data, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Cache integrity mismatch");
            retain(data);
            return new Cached(data, size, sha);
        } catch (Exception e) { Files.deleteIfExists(marker); clean(); return null; }
    }

    /** Drops a marker that failed verification (only if it still names the same file), then the lease. */
    private synchronized void invalidate(Path marker, Path data) {
        try {
            try { if (dataPath(metadata(marker)).equals(data)) Files.deleteIfExists(marker); }
            catch (NoSuchFileException ignored) { }
            catch (Exception e) { deleteQuietly(marker); }
        } finally { release(data); }
        try { clean(); } catch (IOException ignored) { }
    }

    private synchronized InputStream startOrJoin(String key, URI uri, Proxy proxy) throws IOException {
        if (closed) throw new IOException("Hosted cache is closed");
        Transfer transfer = transfers.get(key);
        if (transfer == null) {
            if (transfers.size() >= 8) throw new IOException("Hosted download queue full; retry later");
            transfer = new Transfer(key, uri, proxy);
            transfers.put(key, transfer);
            Transfer task = transfer;
            task.task = new FutureTask<>(() -> { download(task); return null; });
            try { downloads.execute(task.task); }
            catch (RejectedExecutionException e) { transfers.remove(key); throw new IOException("Hosted download queue full; retry later"); }
        }
        // Never hold the cache monitor while waiting for a network producer.
        return new DeferredStream(transfer);
    }

    private final class DeferredStream extends InputStream {
        private final Transfer transfer;
        private volatile InputStream delegate;
        private volatile boolean streamClosed;
        private final CompletableFuture<Void> closedSignal = new CompletableFuture<>();
        DeferredStream(Transfer transfer) { this.transfer = transfer; retain(transfer.data); }
        private InputStream stream() throws IOException {
            if (streamClosed) throw new IOException("Hosted audio stream closed");
            if (delegate == null) {
                try { CompletableFuture.anyOf(transfer.ready,closedSignal).get(deadlineMillis + 1000, TimeUnit.MILLISECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Hosted playback interrupted"); }
                catch (ExecutionException e) { throw e.getCause() instanceof IOException io ? safe(io) : new IOException("Hosted audio did not become ready"); }
                catch (TimeoutException e) { throw new IOException("Hosted audio startup deadline exceeded"); }
                synchronized (this) {
                    if (streamClosed) throw new IOException("Hosted audio stream closed");
                    if (delegate == null) synchronized (ProgressiveCache.this) { delegate = growing(transfer); }
                }
            }
            return delegate;
        }
        @Override public int read() throws IOException { return stream().read(); }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            return len == 0 ? 0 : stream().read(b, off, len);
        }
        @Override public synchronized void close() throws IOException {
            if(streamClosed) return;
            streamClosed = true;
            closedSignal.complete(null);
            try { if (delegate != null) delegate.close(); } finally { release(transfer.data); }
        }
    }

    private final class Transfer {
        final String key;
        final URI uri;
        final Proxy proxy;
        final Path data = directory.resolve(UUID.randomUUID() + ".data");
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        final long started = System.nanoTime();
        /** Last time bytes arrived; the deadline limits stalls, not the length of a healthy download. */
        volatile long progressed = started;
        volatile HttpURLConnection connection;
        FutureTask<Void> task;
        volatile boolean cancelled;
        boolean committed;
        long published;
        long reserved;
        boolean done;
        IOException failure;
        Transfer(String key, URI uri, Proxy proxy) { this.key = key; this.uri = uri; this.proxy=proxy==null ? Proxy.NO_PROXY : proxy; }
    }

    private void download(Transfer t) {
        boolean committed = false;
        try {
            URI uri = t.uri;
            for (int redirect = 0; ; redirect++) {
                checkDeadline(t);
                if (!allowed(uri)) throw new IOException("Hosted redirect outside configured prefixes");
                HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection(t.proxy);
                t.connection = connection;
                checkDeadline(t);
                connection.setConnectTimeout((int)Math.min(5000, deadlineMillis));
                connection.setReadTimeout((int)Math.min(10000, deadlineMillis));
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                if (Set.of(301, 302, 303, 307, 308).contains(status)) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    if (redirect >= 3 || location == null) throw new IOException("Hosted redirect limit exceeded");
                    uri = uri.resolve(location);
                    continue;
                }
                if (status != 200) throw new IOException("Hosted audio HTTP " + status);
                long length = connection.getContentLengthLong();
                if (length <= 0 || length > MAX_FILE) throw new IOException("Hosted audio requires Content-Length of 1–100 MiB");
                synchronized (this) { reserve(length); t.reserved=length; }
                MessageDigest hash = digest();
                long count = 0;
                byte[] bytes = new byte[8192];
                ByteArrayOutputStream signature = new ByteArrayOutputStream(16);
                boolean checked = false;
                try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(t.data, StandardOpenOption.CREATE_NEW)) {
                    int n;
                    while ((n = input.read(bytes)) != -1) {
                        checkDeadline(t);
                        count += n;
                        if (count > length || count > MAX_FILE) throw new IOException("Hosted audio exceeds declared size");
                        if (!checked) {
                            signature.write(bytes, 0, Math.min(n, 16 - signature.size()));
                            if (signature.size() >= 12) { sniff(t.uri, signature.toByteArray()); checked = true; }
                        }
                        output.write(bytes, 0, n);
                        hash.update(bytes, 0, n);
                        t.progressed = System.nanoTime();
                        synchronized (t) {
                            t.published = count;
                            if (checked && count >= Math.min(bufferBytes, length)) t.ready.complete(null);
                            t.notifyAll();
                        }
                    }
                }
                if (count != length || !checked) throw new IOException("Hosted audio download incomplete");
                checkDeadline(t);
                Properties meta = new Properties();
                meta.setProperty("file", t.data.getFileName().toString());
                meta.setProperty("size", Long.toString(count));
                meta.setProperty("sha256", hex(hash.digest()));
                Path temp = directory.resolve(t.key + ".tmp");
                synchronized (this) {
                    checkDeadline(t);
                    try (OutputStream out = Files.newOutputStream(temp)) { meta.store(out, "Completed encoded audio cache"); }
                    Files.move(temp, directory.resolve(t.key + ".properties"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    committed = true;
                    t.committed = true;
                }
                synchronized (t) { t.done = true; t.ready.complete(null); t.notifyAll(); }
                break;
            }
        } catch (Exception e) {
            synchronized (t) { t.failure = safe(e); t.done = true; t.ready.completeExceptionally(t.failure); t.notifyAll(); }
        } finally {
            if (t.connection != null) t.connection.disconnect();
            synchronized (this) {
                transfers.remove(t.key, t);
                if (!committed && !leases.containsKey(t.data)) deleteQuietly(t.data);
                deleteQuietly(directory.resolve(t.key + ".tmp"));
            }
        }
    }

    private void checkDeadline(Transfer t) throws IOException {
        if (closed || t.cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Hosted audio download stopped");
        long now = System.nanoTime(), limit = TimeUnit.MILLISECONDS.toNanos(deadlineMillis);
        // A healthy but slow link may take longer than one deadline for a large file; only a stall (no bytes for a
        // whole deadline) or a trickle running past MAX_DURATION_FACTOR deadlines in total ends the download.
        if (now - t.progressed > limit || now - t.started > limit * MAX_DURATION_FACTOR)
            throw new IOException("Hosted audio download deadline exceeded");
    }

    private static void sniff(URI uri, byte[] b) throws IOException {
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        boolean valid = path.endsWith(".ogg") ? b[0]=='O' && b[1]=='g' && b[2]=='g' && b[3]=='S' :
                path.endsWith(".wav") ? b[0]=='R' && b[1]=='I' && b[2]=='F' && b[3]=='F' && b[8]=='W' && b[9]=='A' && b[10]=='V' && b[11]=='E' :
                b[0]=='I' && b[1]=='D' && b[2]=='3' || (b[0]&255)==255 && (b[1]&224)==224;
        if (!valid) throw new IOException("Hosted response is not the advertised audio format");
    }

    private InputStream growing(Transfer t) throws IOException {
        RandomAccessFile file = new RandomAccessFile(t.data.toFile(), "r");
        retain(t.data);
        return new InputStream() {
            long position;
            volatile boolean ended;
            @Override public int read() throws IOException { byte[] one = new byte[1]; return read(one,0,1)<0 ? -1 : one[0]&255; }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                Objects.checkFromIndexSize(off,len,b.length);
                if (len == 0) return 0;
                synchronized (t) {
                    while (!ended && t.failure == null && position >= t.published && !t.done) {
                        checkDeadline(t);
                        try { t.wait(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Hosted playback interrupted"); }
                    }
                    if (ended) throw new IOException("Hosted audio stream closed");
                    if (t.failure != null) throw t.failure;
                    if (position >= t.published && t.done) return -1;
                    int n = file.read(b, off, (int)Math.min(len, t.published-position));
                    if (n <= 0) throw new IOException("Hosted audio cache read failed");
                    position += n;
                    return n;
                }
            }
            @Override public void close() throws IOException {
                synchronized (t) { if (ended) return; ended=true; t.notifyAll(); }
                try { file.close(); } finally { release(t.data); }
            }
        };
    }

    private synchronized void retain(Path file) { leases.merge(file, 1, Integer::sum); }
    private synchronized void release(Path file) {
        leases.computeIfPresent(file, (p,n) -> n == 1 ? null : n-1);
        if (!leases.containsKey(file)) {
            Transfer abandoned = transfers.values().stream().filter(t -> t.data.equals(file)).findFirst().orElse(null);
            if (abandoned != null && !abandoned.committed) {
                abandoned.cancelled = true;
                transfers.remove(abandoned.key, abandoned);
                synchronized (abandoned) {
                    abandoned.failure = new IOException("Hosted audio playback stopped");
                    abandoned.done = true;
                    abandoned.ready.completeExceptionally(abandoned.failure);
                    abandoned.notifyAll();
                }
                abandoned.task.cancel(true);
                downloads.remove(abandoned.task);
                // HttpURLConnection.disconnect may wait for an active read; never do that on the client thread.
                HttpURLConnection connection = abandoned.connection;
                if (connection != null) try { aborts.execute(connection::disconnect); }
                catch (RejectedExecutionException ignored) { /* Read timeout bounds the remaining worker. */ }
            }
        }
        // Failed or evicted data becomes removable after its final reader closes.
        if (!closed) try { readers.execute(() -> { synchronized (ProgressiveCache.this) {
            try { clean(); } catch (IOException ignored) { }
        } }); } catch (RejectedExecutionException ignored) { }
    }
    /** Wraps a stream whose lease on {@code file} the caller already holds; close() gives the lease back. */
    private InputStream leased(InputStream input, Path file) {
        return new FilterInputStream(input) {
            boolean ended;
            @Override public void close() throws IOException {
                if (ended) return; ended=true;
                try { super.close(); } finally { release(file); }
            }
        };
    }

    private Properties metadata(Path marker) throws IOException {
        Properties p = new Properties();
        if (Files.size(marker)>4096) throw new IOException("Invalid cache marker");
        try (InputStream in = Files.newInputStream(marker)) { p.load(in); }
        return p;
    }
    private Path dataPath(Properties p) throws IOException {
        String name = p.getProperty("file", "");
        if (!name.matches("[a-f0-9-]{36}\\.data")) throw new IOException("Invalid cache filename");
        return directory.resolve(name);
    }
    private synchronized void clean() throws IOException {
        Set<Path> referenced = new HashSet<>(leases.keySet());
        transfers.values().forEach(t -> referenced.add(t.data));
        try (var entries = Files.list(directory)) {
            for (Path p : entries.filter(p -> p.getFileName().toString().endsWith(".properties")).toList()) {
                try { referenced.add(dataPath(metadata(p))); } catch (Exception e) { deleteQuietly(p); }
            }
        }
        try (var entries = Files.list(directory)) {
            for (Path p : entries.toList()) {
                String n = p.getFileName().toString();
                if (n.endsWith(".tmp") || n.endsWith(".data") && !referenced.contains(p)) deleteQuietly(p);
            }
        }
    }
    private void reserve(long bytes) throws IOException {
        clean();
        long used;
        List<Path> markers;
        try (var entries = Files.list(directory)) {
            markers = new ArrayList<>(entries.filter(p -> p.getFileName().toString().endsWith(".properties")).toList());
        }
        markers.sort(Comparator.comparingLong(p -> { try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0L; } }));
        used = completedDiskBytes();
        // Reserve the entire size of other active downloads, including bytes not yet written.
        long reserved = transfers.values().stream().mapToLong(t -> t.reserved).sum();
        for (Path marker : markers) {
            if (used + reserved + bytes <= budget) break;
            Path data = dataPath(metadata(marker));
            if (!leases.containsKey(data)) { Files.deleteIfExists(marker); Files.deleteIfExists(data); used=completedDiskBytes(); }
        }
        if (used + reserved + bytes > budget) throw new IOException("Hosted cache disk budget exhausted");
    }
    private long completedDiskBytes() throws IOException {
        long total=0;
        try (var entries = Files.list(directory)) {
            Set<Path> active = new HashSet<>();
            transfers.values().forEach(t -> active.add(t.data));
            for (Path p : entries.filter(p -> p.getFileName().toString().endsWith(".data")).toList()) if(!active.contains(p)) total += Files.size(p);
        }
        return total;
    }
    private static MessageDigest digest() { try { return MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); } }
    private static String hex(byte[] bytes) { return HexFormat.of().formatHex(bytes); }
    private static String checksum(Path file) throws IOException {
        MessageDigest hash=digest(); byte[] b=new byte[8192];
        try (InputStream in=Files.newInputStream(file)) { int n; while((n=in.read(b))!=-1) hash.update(b,0,n); }
        return hex(hash.digest());
    }
    private static IOException safe(Exception e) {
        // Never retain URL-bearing network exception causes.
        if (e instanceof IOException && e.getMessage()!=null && e.getMessage().startsWith("Hosted ")) return new IOException(e.getMessage());
        return new IOException("Hosted audio IO failed");
    }
    private static void deleteQuietly(Path p) { try { Files.deleteIfExists(p); } catch (IOException ignored) { } }

    @Override public void close() throws IOException {
        closed=true;
        synchronized (this) {
            for (Transfer t: List.copyOf(transfers.values())) {
                synchronized (t) { t.failure=new IOException("Hosted cache is closed"); t.done=true; t.ready.completeExceptionally(t.failure); t.notifyAll(); }
                if(t.connection!=null) t.connection.disconnect();
            }
        }
        downloads.shutdownNow(); readers.shutdownNow(); aborts.shutdownNow();
        try { downloads.awaitTermination(12,TimeUnit.SECONDS); readers.awaitTermination(2,TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        directoryLock.release(); lockChannel.close();
    }
}
