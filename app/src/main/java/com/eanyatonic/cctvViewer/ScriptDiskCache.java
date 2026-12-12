package com.eanyatonic.cctvViewer;

import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight local disk cache for large, slowly-changing CCTV.com player scripts
 * (e.g. {@code live.worker.js} 4.87 MB WASM bundle, {@code liveplayer_controls.js} 2 MB)
 * whose short CDN {@code max-age=600} and large size cause repeated multi-second
 * re-downloads on Android TV WebView.
 *
 * <p>Serves hits directly from flash with CORS headers, refreshes stale entries
 * (&gt; 24h) asynchronously in the background, and falls back transparently to
 * WebView's own network stack on any fetch or I/O error.
 */
public final class ScriptDiskCache {

    private static final String TAG = "ScriptDiskCache";
    static final long TTL_MS = 24L * 60L * 60L * 1000L;
    static final int MIN_VALID_BYTES = 1024;
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    private static final Map<String, String> CACHEABLE_URLS;

    static {
        Map<String, String> map = new HashMap<>();
        map.put("https://js.player.cntv.cn/creator/live.worker.js", "live.worker.js");
        map.put("https://js.player.cntv.cn/creator/liveplayer_controls.js", "liveplayer_controls.js");
        map.put("https://js.player.cntv.cn/creator/liveplayer.js", "liveplayer.js");
        CACHEABLE_URLS = Collections.unmodifiableMap(map);
    }

    /** Abstraction for HTTP download, injectable for offline unit tests. */
    interface Fetcher {
        boolean downloadToFile(String url, File destination) throws IOException;
    }

    /** Abstraction for wall-clock time, injectable for deterministic TTL tests. */
    interface Clock {
        long nowMs();
    }

    private final File cacheDir;
    private final Fetcher fetcher;
    private final Clock clock;
    private final ExecutorService refreshExecutor;
    private final Set<String> refreshingKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public ScriptDiskCache(File baseCacheDir) {
        this(baseCacheDir, ScriptDiskCache::defaultDownloadToFile, System::currentTimeMillis,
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
        return CACHEABLE_URLS.get(normalized);
    }

    /**
     * Intercepts allowlisted CCTV player scripts on WebView's IO thread.
     *
     * <p>Never blocks {@code shouldInterceptRequest} with synchronous network I/O:
     * on cache hit serves directly from flash (triggering async refresh if stale),
     * and on cache miss schedules an async background download while immediately
     * returning {@code null} so Chromium's native HTTP stack loads the first visit
     * without starving WebView's IO thread.
     */
    public WebResourceResponse intercept(String url, WebResourceRequest request) {
        String key = cacheKeyFor(url);
        if (key == null || cacheDir == null) {
            return null;
        }
        File target = new File(cacheDir, key);
        String origin = StreamSniffer.extractOriginHeader(request != null ? request.getRequestHeaders() : null);

        if (isValidCacheFile(target)) {
            if (isStale(target)) {
                scheduleBackgroundRefresh(url, key, target);
            }
            return fileResponse(target, origin);
        }

        scheduleBackgroundRefresh(url, key, target);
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

    private boolean isValidCacheFile(File f) {
        return f != null && f.isFile() && f.length() >= MIN_VALID_BYTES;
    }

    private boolean isStale(File f) {
        long age = clock.nowMs() - f.lastModified();
        return age >= TTL_MS;
    }

    private void scheduleBackgroundRefresh(String url, String key, File target) {
        if (refreshExecutor == null || refreshExecutor.isShutdown()) {
            return;
        }
        if (!refreshingKeys.add(key)) {
            return;
        }
        try {
            refreshExecutor.execute(() -> {
                try {
                    fetchAtomically(url, target);
                } finally {
                    refreshingKeys.remove(key);
                }
            });
        } catch (RuntimeException ignored) {
            refreshingKeys.remove(key);
        }
    }

    private boolean fetchAtomically(String url, File target) {
        if (!cacheDir.exists() && !cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            return false;
        }
        File tmp = new File(cacheDir, target.getName() + "." + Thread.currentThread().getId() + ".tmp");
        try {
            boolean ok = fetcher.downloadToFile(url, tmp);
            if (!ok || !isValidCacheFile(tmp)) {
                deleteQuietly(tmp);
                return false;
            }
            long now = clock.nowMs();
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
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Failed to cache script " + target.getName() + ": " + e.getMessage());
            deleteQuietly(tmp);
            return false;
        }
    }

    private WebResourceResponse fileResponse(File file, String origin) {
        try {
            FileInputStream fis = new FileInputStream(file);
            return new WebResourceResponse(
                    "application/javascript",
                    "utf-8",
                    200,
                    "OK",
                    StreamSniffer.buildCorsHeaders(origin),
                    fis);
        } catch (IOException e) {
            return null;
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    static boolean defaultDownloadToFile(String urlStr, File destination) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", StreamSniffer.DESKTOP_UA);
        conn.setRequestProperty("Referer", "https://tv.cctv.com/");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                return false;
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
                return false;
            }
            return written >= MIN_VALID_BYTES;
        } finally {
            conn.disconnect();
        }
    }
}
