package com.eanyatonic.cctvViewer;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ScriptDiskCacheTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String WORKER_URL = "https://js.player.cntv.cn/creator/live.worker.js";
    private static final String CONTROLS_URL = "https://js.player.cntv.cn/creator/liveplayer_controls.js";

    private static String makeJsPayload(String marker) {
        StringBuilder sb = new StringBuilder(marker);
        while (sb.length() < ScriptDiskCache.MIN_VALID_BYTES + 64) {
            sb.append("/*pad*/");
        }
        return sb.toString();
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toString(StandardCharsets.UTF_8.name());
    }

    @Test
    public void recognizesOnlyAllowlistedUrls() {
        assertNull(ScriptDiskCache.cacheKeyFor(null));
        assertNull(ScriptDiskCache.cacheKeyFor(""));
        assertNull(ScriptDiskCache.cacheKeyFor("https://example.com/live.worker.js"));
        assertEquals("live.worker.js", ScriptDiskCache.cacheKeyFor(WORKER_URL));
        assertEquals("live.worker.js", ScriptDiskCache.cacheKeyFor(WORKER_URL + "?v=1"));
        assertEquals("liveplayer_controls.js", ScriptDiskCache.cacheKeyFor(CONTROLS_URL));
        assertEquals("liveplayer.js",
                ScriptDiskCache.cacheKeyFor("https://js.player.cntv.cn/creator/liveplayer.js"));
    }

    @Test
    public void cachesOnMissServesOnHitAndRefreshesWhenStale() throws Exception {
        File baseDir = tempFolder.newFolder("cache");
        AtomicLong clock = new AtomicLong(1_000_000L);
        AtomicInteger fetches = new AtomicInteger(0);
        ExecutorService exec = Executors.newSingleThreadExecutor();

        ScriptDiskCache cache = new ScriptDiskCache(
                baseDir,
                (url, dest) -> {
                    int call = fetches.incrementAndGet();
                    try (FileOutputStream fos = new FileOutputStream(dest)) {
                        fos.write(makeJsPayload("//v" + call).getBytes(StandardCharsets.UTF_8));
                    }
                    return true;
                },
                clock::get,
                exec);

        try {
            // Non-allowlisted URL passes through
            assertNull(cache.intercept("https://tv.cctv.com/live/cctv3/", null));

            // First call: cache miss -> returns null immediately (non-blocking) & caches v1 asynchronously
            WebResourceRequest req = mock(WebResourceRequest.class);
            when(req.getRequestHeaders()).thenReturn(Collections.singletonMap("Origin", "https://tv.cctv.com"));
            assertNull(cache.intercept(WORKER_URL, req));
            exec.submit(() -> { }).get();
            assertEquals(1, fetches.get());

            // Second call within TTL: cache hit -> serves v1 from disk with CORS, no network fetch
            clock.addAndGet(1000L);
            WebResourceResponse r1 = cache.intercept(WORKER_URL, req);
            assertNotNull(r1);
            assertEquals(200, r1.getStatusCode());
            assertEquals("application/javascript", r1.getMimeType());
            assertEquals("https://tv.cctv.com", r1.getResponseHeaders().get("Access-Control-Allow-Origin"));
            assertTrue(readAll(r1.getData()).startsWith("//v1"));
            assertEquals(1, fetches.get());

            WebResourceResponse r2 = cache.intercept(WORKER_URL, null);
            assertNotNull(r2);
            assertEquals("*", r2.getResponseHeaders().get("Access-Control-Allow-Origin"));
            assertTrue(readAll(r2.getData()).startsWith("//v1"));
            assertEquals(1, fetches.get());

            // Advance past 24h TTL: serves stale v1 immediately and refreshes to v2 in background
            clock.addAndGet(ScriptDiskCache.TTL_MS + 10_000L);
            WebResourceResponse r3 = cache.intercept(WORKER_URL, null);
            assertNotNull(r3);
            assertTrue(readAll(r3.getData()).startsWith("//v1"));

            // Wait for background refresh executor to finish
            exec.submit(() -> { }).get();
            assertEquals(2, fetches.get());

            // Next call serves refreshed v2
            WebResourceResponse r4 = cache.intercept(WORKER_URL, null);
            assertNotNull(r4);
            assertTrue(readAll(r4.getData()).startsWith("//v2"));

            // invalidateAll removes cached files so next call returns null & caches v3 in background
            cache.invalidateAll();
            assertNull(cache.intercept(WORKER_URL, null));
            exec.submit(() -> { }).get();
            assertEquals(3, fetches.get());
            WebResourceResponse r5 = cache.intercept(WORKER_URL, null);
            assertNotNull(r5);
            assertTrue(readAll(r5.getData()).startsWith("//v3"));
        } finally {
            cache.shutdown();
        }
    }

    @Test
    public void fallsBackToNullOnNullDirFetchFailureOrTruncatedBody() throws Exception {
        ScriptDiskCache nullDirCache = new ScriptDiskCache(null, (u, d) -> true, () -> 1000L, null);
        assertNull(nullDirCache.intercept(WORKER_URL, null));
        nullDirCache.shutdown();

        File baseDir = tempFolder.newFolder("failcache");
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            // Fetcher throws IOException
            ScriptDiskCache throwingCache = new ScriptDiskCache(
                    baseDir,
                    (url, dest) -> {
                        throw new IOException("offline");
                    },
                    () -> 1000L,
                    exec);
            assertNull(throwingCache.intercept(WORKER_URL, null));
            exec.submit(() -> { }).get();
            assertNull(throwingCache.intercept(WORKER_URL, null));

            // Fetcher writes truncated (< MIN_VALID_BYTES) file
            ScriptDiskCache tinyCache = new ScriptDiskCache(
                    baseDir,
                    (url, dest) -> {
                        try (FileOutputStream fos = new FileOutputStream(dest)) {
                            fos.write("short".getBytes(StandardCharsets.UTF_8));
                        }
                        return true;
                    },
                    () -> 1000L,
                    exec);
            assertNull(tinyCache.intercept(CONTROLS_URL, null));
            exec.submit(() -> { }).get();
            assertNull(tinyCache.intercept(CONTROLS_URL, null));

            // Fetcher returns false
            ScriptDiskCache falseCache = new ScriptDiskCache(baseDir, (url, dest) -> false, () -> 1000L, exec);
            assertNull(falseCache.intercept(CONTROLS_URL, null));
            exec.submit(() -> { }).get();
            assertNull(falseCache.intercept(CONTROLS_URL, null));
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    public void defaultConstructorAndHttpDownloadWorkAgainstLocalSocket() throws Exception {
        File baseDir = tempFolder.newFolder("httpcache");
        ScriptDiskCache defaultCache = new ScriptDiskCache(baseDir);
        assertNull(defaultCache.intercept("https://example.com/other.js", null));
        defaultCache.shutdown();

        String body = makeJsPayload("//http-ok");
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread okServer = new Thread(() -> {
                try (Socket client = server.accept()) {
                    InputStream in = client.getInputStream();
                    byte[] reqBuf = new byte[1024];
                    //noinspection ResultOfMethodCallIgnored
                    in.read(reqBuf);
                    OutputStream out = client.getOutputStream();
                    String hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/javascript\r\n"
                            + "Content-Length: " + bodyBytes.length + "\r\nConnection: close\r\n\r\n";
                    out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                    out.write(bodyBytes);
                    out.flush();
                } catch (IOException ignored) {
                }
            });
            okServer.start();

            File dst = tempFolder.newFile("downloaded.js");
            assertTrue(ScriptDiskCache.defaultDownloadToFile("http://127.0.0.1:" + port + "/test.js", dst));
            assertEquals(bodyBytes.length, dst.length());
            okServer.join(2000);
        }

        // Non-200 response returns false
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread errServer = new Thread(() -> {
                try (Socket client = server.accept()) {
                    InputStream in = client.getInputStream();
                    byte[] reqBuf = new byte[1024];
                    //noinspection ResultOfMethodCallIgnored
                    in.read(reqBuf);
                    OutputStream out = client.getOutputStream();
                    out.write("HTTP/1.1 500 Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                } catch (IOException ignored) {
                }
            });
            errServer.start();

            File dst = tempFolder.newFile("err.js");
            assertFalse(ScriptDiskCache.defaultDownloadToFile("http://127.0.0.1:" + port + "/err.js", dst));
            errServer.join(2000);
        }
    }
}
