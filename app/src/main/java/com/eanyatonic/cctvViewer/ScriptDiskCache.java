package com.eanyatonic.cctvViewer;

import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Local disk cache for large, slowly-changing CCTV.com and Yangshipin player scripts/WASM
 * bundles (e.g. {@code live.worker.js}, {@code liveplayer_controls.js}, {@code cmg.worker.js},
 * {@code hls.cmg.js}, and Yangshipin {@code .wasm} binaries) with 3-layer upstream freshness:
 * <ol>
 *   <li>Exact URL (including {@code ?ver=} query) recorded in a {@code .meta} sidecar — any
 *       upstream URL/version change invalidates immediately on the very first request.</li>
 *   <li>Background HTTP conditional revalidation ({@code If-None-Match} / {@code If-Modified-Since})
 *       every {@link #REVALIDATE_INTERVAL_MS} (10 min): {@code 304} touches TTL with zero body
 *       transfer; {@code 200} swaps in the updated asset atomically.</li>
 *   <li>Full cache wipe on manual refresh or playback watchdog reload ({@link #invalidateAll()}).</li>
 * </ol>
 *
 * <p>Also serves cached {@code .wasm} binaries with the standard {@code application/wasm} MIME
 * type so Chromium's streaming WASM compiler succeeds without ArrayBuffer fallback.
 */
public final class ScriptDiskCache {

    private static final String TAG = "ScriptDiskCache";
    static final long REVALIDATE_INTERVAL_MS = 10L * 60L * 1000L;
    static final int MIN_VALID_BYTES = 1024;
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final String YSP_ASSETS_PREFIX = "https://sapi.yangshipin.cn/assets/";

    private static final Map<String, String> EXACT_CACHEABLE_URLS;

    static {
        Map<String, String> map = new HashMap<>();
        map.put("https://js.player.cntv.cn/creator/live.worker.js", "live.worker.js");
        map.put("https://js.player.cntv.cn/creator/liveplayer_controls.js", "liveplayer_controls.js");
        map.put("https://js.player.cntv.cn/creator/liveplayer.js", "liveplayer.js");
        EXACT_CACHEABLE_URLS = Collections.unmodifiableMap(map);
    }

    /** Result of a conditional HTTP fetch against the upstream CDN. */
    static final class FetchResult {
        enum Status {
            UPDATED,
            NOT_MODIFIED,
            FAILED
        }

        final Status status;
        final String etag;
        final String lastModified;

        private FetchResult(Status status, String etag, String lastModified) {
            this.status = status;
            this.etag = etag == null ? "" : etag;
            this.lastModified = lastModified == null ? "" : lastModified;
        }

        static FetchResult updated(String etag, String lastModified) {
            return new FetchResult(Status.UPDATED, etag, lastModified);
        }

        static FetchResult notModified() {
            return new FetchResult(Status.NOT_MODIFIED, "", "");
        }

        static FetchResult failed() {
            return new FetchResult(Status.FAILED, "", "");
        }
    }

    /** Sidecar metadata pairing a cached file with its exact upstream URL and validators. */
    static final class CacheMeta {
        final String url;
        final String etag;
        final String lastModified;

        CacheMeta(String url, String etag, String lastModified) {
            this.url = url == null ? "" : url;
            this.etag = etag == null ? "" : etag;
            this.lastModified = lastModified == null ? "" : lastModified;
        }
    }

    /** Abstraction for conditional HTTP download, injectable for offline unit tests. */
    interface Fetcher {
        FetchResult fetch(String url, String etag, String lastModified, File destination) throws IOException;
    }

    /** Abstraction for wall-clock time, injectable for deterministic freshness tests. */
    interface Clock {
        long nowMs();
    }

    private final File cacheDir;
    private final Fetcher fetcher;
    private final Clock clock;
    private final ExecutorService refreshExecutor;
    private final Set<String> refreshingKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public ScriptDiskCache(File baseCacheDir) {
        this(baseCacheDir, ScriptDiskCache::defaultConditionalFetch, System::currentTimeMillis,
                Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "cctv-script-cache");
                    t.setDaemon(true);
                    return t;
                }));
    }

    ScriptDiskCache(File baseCacheDir, Fetcher fetcher, Clock clock, ExecutorService refreshExecutor) {
        this.cacheDir = baseCacheDir != null ? new File(baseCacheDir, "cctv_script_cache") : null;
        this.fetcher = fetcher;
        this.clock = clock;
        this.refreshExecutor = refreshExecutor;
    }

    /** Returns the safe local cache filename if {@code url} is allowlisted, or {@code null}. */
    public static String cacheKeyFor(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        String normalized = StreamSniffer.stripQuery(url.toLowerCase(Locale.US));
        String exact = EXACT_CACHEABLE_URLS.get(normalized);
        if (exact != null) {
            return exact;
        }
        if (normalized.startsWith(YSP_ASSETS_PREFIX)) {
            int lastSlash = normalized.lastIndexOf('/');
            if (lastSlash >= 0 && lastSlash + 1 < normalized.length()) {
                String fileName = normalized.substring(lastSlash + 1);
                if ("cmg.worker.js".equals(fileName)
                        || "hls.cmg.js".equals(fileName)
                        || "rjq7so71jf.js".equals(fileName)) {
                    return "ysp_" + fileName;
                }
                if (fileName.endsWith(".wasm") && isSafeFileName(fileName)) {
                    return "ysp_" + fileName;
                }
            }
        }
        return null;
    }

    private static boolean isSafeFileName(String name) {
        if (name.isEmpty() || name.contains("..")) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Intercepts allowlisted player scripts/WASM on WebView's IO thread without blocking on network.
     *
     * <p>If the upstream URL/query changed compared to the cached {@code .meta} record, invalidates
     * immediately and returns {@code null} so Chromium fetches the fresh version directly while
     * repopulating disk cache asynchronously.
     */
    public WebResourceResponse intercept(String url, WebResourceRequest request) {
        String key = cacheKeyFor(url);
        if (key == null || cacheDir == null) {
            return null;
        }
        File target = new File(cacheDir, key);
        File metaFile = metaFileFor(target);
        String origin = StreamSniffer.extractOriginHeader(request != null ? request.getRequestHeaders() : null);

        if (isValidCacheFile(target)) {
            CacheMeta meta = readMeta(metaFile);
            if (meta != null && url.equals(meta.url)) {
                if (needsRevalidation(target)) {
                    scheduleBackgroundRefresh(url, key, target, meta);
                }
                return fileResponse(target, key, origin);
            }
            // Upstream URL or version query changed (or legacy entry lacks .meta) -> invalidate immediately
            deleteQuietly(target);
            deleteQuietly(metaFile);
        }

        scheduleBackgroundRefresh(url, key, target, null);
        return null;
    }

    public void invalidateAll() {
        if (cacheDir == null || !cacheDir.isDirectory()) {
            return;
        }
        File[] files = cacheDir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            deleteQuietly(f);
        }
    }

    public void shutdown() {
        if (refreshExecutor != null) {
            refreshExecutor.shutdownNow();
        }
    }

    private File metaFileFor(File target) {
        return new File(target.getParentFile(), target.getName() + ".meta");
    }

    private boolean isValidCacheFile(File f) {
        return f != null && f.isFile() && f.length() >= MIN_VALID_BYTES;
    }

    private boolean needsRevalidation(File f) {
        long age = clock.nowMs() - f.lastModified();
        return age >= REVALIDATE_INTERVAL_MS;
    }

    private void scheduleBackgroundRefresh(String url, String key, File target, CacheMeta existingMeta) {
        if (refreshExecutor == null || refreshExecutor.isShutdown()) {
            return;
        }
        if (!refreshingKeys.add(key)) {
            return;
        }
        try {
            refreshExecutor.execute(() -> {
                try {
                    fetchAtomically(url, target, existingMeta);
                } finally {
                    refreshingKeys.remove(key);
                }
            });
        } catch (RuntimeException ignored) {
            refreshingKeys.remove(key);
        }
    }

    private boolean fetchAtomically(String url, File target, CacheMeta existingMeta) {
        if (!cacheDir.exists() && !cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            return false;
        }
        String reqEtag = existingMeta != null ? existingMeta.etag : "";
        String reqLastMod = existingMeta != null ? existingMeta.lastModified : "";
        File tmp = new File(cacheDir, target.getName() + "." + Thread.currentThread().getId() + ".tmp");
        try {
            FetchResult res = fetcher.fetch(url, reqEtag, reqLastMod, tmp);
            if (res == null || res.status == FetchResult.Status.FAILED) {
                deleteQuietly(tmp);
                return false;
            }
            long now = clock.nowMs();
            if (res.status == FetchResult.Status.NOT_MODIFIED) {
                deleteQuietly(tmp);
                if (now > 0L && target.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.setLastModified(now);
                }
                return true;
            }
            if (!isValidCacheFile(tmp)) {
                deleteQuietly(tmp);
                return false;
            }
            if (now > 0L) {
                //noinspection ResultOfMethodCallIgnored
                tmp.setLastModified(now);
            }
            if (!tmp.renameTo(target)) {
                deleteQuietly(target);
                if (!tmp.renameTo(target)) {
                    deleteQuietly(tmp);
                    return false;
                }
            }
            writeMeta(metaFileFor(target), new CacheMeta(url, res.etag, res.lastModified));
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Failed to cache script " + target.getName() + ": " + e.getMessage());
            deleteQuietly(tmp);
            return false;
        }
    }

    private WebResourceResponse fileResponse(File file, String key, String origin) {
        try {
            FileInputStream fis = new FileInputStream(file);
            boolean isWasm = key.endsWith(".wasm");
            String mime = isWasm ? "application/wasm" : "application/javascript";
            String encoding = isWasm ? null : "utf-8";
            return new WebResourceResponse(
                    mime,
                    encoding,
                    200,
                    "OK",
                    StreamSniffer.buildCorsHeaders(origin),
                    fis);
        } catch (IOException e) {
            return null;
        }
    }

    private static CacheMeta readMeta(File metaFile) {
        if (metaFile == null || !metaFile.isFile()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(metaFile), StandardCharsets.UTF_8))) {
            String url = reader.readLine();
            if (url == null || url.isEmpty()) {
                return null;
            }
            String etag = reader.readLine();
            String lastMod = reader.readLine();
            return new CacheMeta(url, etag, lastMod);
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeMeta(File metaFile, CacheMeta meta) throws IOException {
        File tmp = new File(metaFile.getParentFile(), metaFile.getName() + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            writer.write(meta.url);
            writer.write('\n');
            writer.write(meta.etag);
            writer.write('\n');
            writer.write(meta.lastModified);
            writer.write('\n');
        }
        if (!tmp.renameTo(metaFile)) {
            deleteQuietly(metaFile);
            if (!tmp.renameTo(metaFile)) {
                deleteQuietly(tmp);
            }
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    static String refererFor(String urlStr) {
        if (urlStr != null && urlStr.toLowerCase(Locale.US).contains("yangshipin.cn")) {
            return "https://www.yangshipin.cn/";
        }
        return "https://tv.cctv.com/";
    }

    static FetchResult defaultConditionalFetch(
            String urlStr, String etag, String lastModified, File destination) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", StreamSniffer.DESKTOP_UA);
        conn.setRequestProperty("Referer", refererFor(urlStr));
        if (etag != null && !etag.isEmpty()) {
            conn.setRequestProperty("If-None-Match", etag);
        }
        if (lastModified != null && !lastModified.isEmpty()) {
            conn.setRequestProperty("If-Modified-Since", lastModified);
        }
        try {
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return FetchResult.notModified();
            }
            if (code != HttpURLConnection.HTTP_OK) {
                return FetchResult.failed();
            }
            int expectedLen = conn.getContentLength();
            long written = 0L;
            byte[] buf = new byte[16_384];
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(destination)) {
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (n > 0) {
                        out.write(buf, 0, n);
                        written += n;
                    }
                }
                out.flush();
            }
            if (expectedLen > 0L && written != expectedLen) {
                return FetchResult.failed();
            }
            if (written < MIN_VALID_BYTES) {
                return FetchResult.failed();
            }
            return FetchResult.updated(
                    conn.getHeaderField("ETag"),
                    conn.getHeaderField("Last-Modified"));
        } finally {
            conn.disconnect();
        }
    }
}
