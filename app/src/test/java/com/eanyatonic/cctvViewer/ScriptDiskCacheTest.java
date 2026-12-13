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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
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
    private static final String YSP_WORKER_V1 =
            "https://sapi.yangshipin.cn/assets/2025/wasm/cmg.worker.js?ver=250813";
    private static final String YSP_WORKER_V2 =
            "https://sapi.yangshipin.cn/assets/2025/wasm/cmg.worker.js?ver=260101";
    private static final String YSP_WASM_URL =
            "https://sapi.yangshipin.cn/assets/2024/wasm/decoder.wasm?ver=1";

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
    public void recognizesOnlyAllowlistedUrlsAndReferers() {
        assertNull(ScriptDiskCache.cacheKeyFor(null));
        assertNull(ScriptDiskCache.cacheKeyFor(""));
        assertNull(ScriptDiskCache.cacheKeyFor("https://example.com/live.worker.js"));
        assertEquals("live.worker.js", ScriptDiskCache.cacheKeyFor(WORKER_URL));
        assertEquals("live.worker.js", ScriptDiskCache.cacheKeyFor(WORKER_URL + "?v=1"));
        assertEquals("liveplayer_controls.js", ScriptDiskCache.cacheKeyFor(CONTROLS_URL));
        assertEquals("liveplayer.js",
                ScriptDiskCache.cacheKeyFor("https://js.player.cntv.cn/creator/liveplayer.js"));

        assertEquals("ysp_cmg.worker.js", ScriptDiskCache.cacheKeyFor(YSP_WORKER_V1));
        assertEquals("ysp_hls.cmg.js",
                ScriptDiskCache.cacheKeyFor("https://sapi.yangshipin.cn/assets/2025/wasm/hls.cmg.js?ver=250813"));
        assertEquals("ysp_rjq7so71jf.js",
                ScriptDiskCache.cacheKeyFor("https://sapi.yangshipin.cn/assets/2024/wasm/RJq7sO71JF.js"));
        assertEquals("ysp_decoder.wasm", ScriptDiskCache.cacheKeyFor(YSP_WASM_URL));
        assertNull(ScriptDiskCache.cacheKeyFor("https://sapi.yangshipin.cn/assets/2024/wasm/other.js"));
        assertNull(ScriptDiskCache.cacheKeyFor("https://sapi.yangshipin.cn/assets/2024/wasm/..evil.wasm"));
        assertNull(ScriptDiskCache.cacheKeyFor("https://sapi.yangshipin.cn/assets/2024/wasm/bad$name.wasm"));

        assertEquals("https://www.yangshipin.cn/", ScriptDiskCache.refererFor(YSP_WORKER_V1));
        assertEquals("https://tv.cctv.com/", ScriptDiskCache.refererFor(WORKER_URL));
        assertEquals("https://tv.cctv.com/", ScriptDiskCache.refererFor(null));
    }

    @Test
    public void cachesServesRevalidatesWith304AndInvalidatesOnVersionChange() throws Exception {
        File baseDir = tempFolder.newFolder("cache");
        AtomicLong clock = new AtomicLong(1_000_000L);
        AtomicInteger fetches = new AtomicInteger(0);
        AtomicReference<String> seenEtag = new AtomicReference<>("");
        AtomicReference<String> seenLastMod = new AtomicReference<>("");
        ExecutorService exec = Executors.newSingleThreadExecutor();

        ScriptDiskCache cache = new ScriptDiskCache(
                baseDir,
                (url, etag, lastMod, dest) -> {
                    int call = fetches.incrementAndGet();
                    seenEtag.set(etag);
                    seenLastMod.set(lastMod);
                    if (call == 2) {
                        return ScriptDiskCache.FetchResult.notModified();
                    }
                    try (FileOutputStream fos = new FileOutputStream(dest)) {
                        fos.write(makeJsPayload("//v" + call + ":" + url).getBytes(StandardCharsets.UTF_8));
                    }
                    return ScriptDiskCache.FetchResult.updated("\"e" + call + "\"", "Mon, 01 Jan 2026 00:00:00 GMT");
                },
                clock::get,
                exec);

        try {
            // Non-allowlisted URL passes through
            assertNull(cache.intercept("https://tv.cctv.com/live/cctv3/", null));

            // First call: cache miss -> non-blocking null & caches v1 asynchronously with .meta
            WebResourceRequest req = mock(WebResourceRequest.class);
            when(req.getRequestHeaders()).thenReturn(
                    Collections.singletonMap("Origin", "https://www.yangshipin.cn"));
            assertNull(cache.intercept(YSP_WORKER_V1, req));
            exec.submit(() -> { }).get();
            assertEquals(1, fetches.get());

            // Second call within 10m interval: cache hit -> serves v1 with CORS, no network fetch
            clock.addAndGet(1000L);
            WebResourceResponse r1 = cache.intercept(YSP_WORKER_V1, req);
            assertNotNull(r1);
            assertEquals(200, r1.getStatusCode());
            assertEquals("application/javascript", r1.getMimeType());
            assertEquals("https://www.yangshipin.cn",
                    r1.getResponseHeaders().get("Access-Control-Allow-Origin"));
            assertTrue(readAll(r1.getData()).startsWith("//v1:"));
            assertEquals(1, fetches.get());

            // Advance past 10m revalidate interval: serves cached v1 and sends conditional ETag/Last-Modified -> 304
            clock.addAndGet(ScriptDiskCache.REVALIDATE_INTERVAL_MS + 1_000L);
            WebResourceResponse r2 = cache.intercept(YSP_WORKER_V1, null);
            assertNotNull(r2);
            assertTrue(readAll(r2.getData()).startsWith("//v1:"));
            exec.submit(() -> { }).get();
            assertEquals(2, fetches.get());
            assertEquals("\"e1\"", seenEtag.get());
            assertEquals("Mon, 01 Jan 2026 00:00:00 GMT", seenLastMod.get());

            // Advance past another 10m: server returns 200 (v3) -> atomically updates cached body
            clock.addAndGet(ScriptDiskCache.REVALIDATE_INTERVAL_MS + 1_000L);
            WebResourceResponse r3 = cache.intercept(YSP_WORKER_V1, null);
            assertNotNull(r3);
            assertTrue(readAll(r3.getData()).startsWith("//v1:"));
            exec.submit(() -> { }).get();
            assertEquals(3, fetches.get());

            WebResourceResponse r4 = cache.intercept(YSP_WORKER_V1, null);
            assertNotNull(r4);
            assertTrue(readAll(r4.getData()).startsWith("//v3:"));

            // Upstream bumps ?ver= query: IMMEDIATE cache miss (returns null, does NOT serve stale v1/v3)
            assertNull(cache.intercept(YSP_WORKER_V2, req));
            exec.submit(() -> { }).get();
            assertEquals(4, fetches.get());
            WebResourceResponse r5 = cache.intercept(YSP_WORKER_V2, req);
            assertNotNull(r5);
            assertTrue(readAll(r5.getData()).startsWith("//v4:" + YSP_WORKER_V2));

            // .wasm asset is served with application/wasm MIME and null encoding
            assertNull(cache.intercept(YSP_WASM_URL, req));
            exec.submit(() -> { }).get();
            WebResourceResponse wasmResp = cache.intercept(YSP_WASM_URL, req);
            assertNotNull(wasmResp);
            assertEquals("application/wasm", wasmResp.getMimeType());
            assertNull(wasmResp.getEncoding());
            assertNotNull(readAll(wasmResp.getData()));

            // invalidateAll removes all cached files & sidecar .meta
            cache.invalidateAll();
            assertNull(cache.intercept(YSP_WORKER_V2, null));
            exec.submit(() -> { }).get();
            assertEquals(6, fetches.get());
        } finally {
            cache.shutdown();
        }
    }

    @Test
    public void fallsBackToNullOnNullDirFetchFailureOrTruncatedBody() throws Exception {
        ScriptDiskCache nullDirCache = new ScriptDiskCache(
                null, (u, e, l, d) -> ScriptDiskCache.FetchResult.updated("", ""), () -> 1000L, null);
        assertNull(nullDirCache.intercept(WORKER_URL, null));
        nullDirCache.shutdown();

        File baseDir = tempFolder.newFolder("failcache");
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            // Fetcher throws IOException
            ScriptDiskCache throwingCache = new ScriptDiskCache(
                    baseDir,
                    (url, etag, lastMod, dest) -> {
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
                    (url, etag, lastMod, dest) -> {
                        try (FileOutputStream fos = new FileOutputStream(dest)) {
                            fos.write("short".getBytes(StandardCharsets.UTF_8));
                        }
                        return ScriptDiskCache.FetchResult.updated("", "");
                    },
                    () -> 1000L,
                    exec);
            assertNull(tinyCache.intercept(CONTROLS_URL, null));
            exec.submit(() -> { }).get();
            assertNull(tinyCache.intercept(CONTROLS_URL, null));

            // Fetcher returns FAILED
            ScriptDiskCache failedCache = new ScriptDiskCache(
                    baseDir, (u, e, l, d) -> ScriptDiskCache.FetchResult.failed(), () -> 1000L, exec);
            assertNull(failedCache.intercept(CONTROLS_URL, null));
            exec.submit(() -> { }).get();
            assertNull(failedCache.intercept(CONTROLS_URL, null));
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    public void defaultConstructorAndConditionalHttpFetchWorkAgainstLocalSocket() throws Exception {
        File baseDir = tempFolder.newFolder("httpcache");
        ScriptDiskCache defaultCache = new ScriptDiskCache(baseDir);
        assertNull(defaultCache.intercept("https://example.com/other.js", null));
        defaultCache.shutdown();

        String body = makeJsPayload("//http-ok");
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);

        // 200 OK with ETag & Last-Modified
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
                            + "ETag: \"abc123\"\r\nLast-Modified: Tue, 02 Jan 2026 00:00:00 GMT\r\n"
                            + "Content-Length: " + bodyBytes.length + "\r\nConnection: close\r\n\r\n";
                    out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                    out.write(bodyBytes);
                    out.flush();
                } catch (IOException ignored) {
                }
            });
            okServer.start();

            File dst = tempFolder.newFile("downloaded.js");
            ScriptDiskCache.FetchResult res = ScriptDiskCache.defaultConditionalFetch(
                    "http://127.0.0.1:" + port + "/test.js", "", "", dst);
            assertEquals(ScriptDiskCache.FetchResult.Status.UPDATED, res.status);
            assertEquals("\"abc123\"", res.etag);
            assertEquals("Tue, 02 Jan 2026 00:00:00 GMT", res.lastModified);
            assertEquals(bodyBytes.length, dst.length());
            okServer.join(2000);
        }

        // 304 Not Modified when sending If-None-Match & If-Modified-Since
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            AtomicReference<String> rawReq = new AtomicReference<>("");
            Thread notModServer = new Thread(() -> {
                try (Socket client = server.accept()) {
                    InputStream in = client.getInputStream();
                    byte[] reqBuf = new byte[2048];
                    int n = in.read(reqBuf);
                    if (n > 0) {
                        rawReq.set(new String(reqBuf, 0, n, StandardCharsets.US_ASCII));
                    }
                    OutputStream out = client.getOutputStream();
                    out.write("HTTP/1.1 304 Not Modified\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                } catch (IOException ignored) {
                }
            });
            notModServer.start();

            File dst = tempFolder.newFile("notmod.js");
            ScriptDiskCache.FetchResult res = ScriptDiskCache.defaultConditionalFetch(
                    "http://127.0.0.1:" + port + "/test.js",
                    "\"abc123\"",
                    "Tue, 02 Jan 2026 00:00:00 GMT",
                    dst);
            assertEquals(ScriptDiskCache.FetchResult.Status.NOT_MODIFIED, res.status);
            notModServer.join(2000);
            assertTrue(rawReq.get().contains("If-None-Match: \"abc123\""));
            assertTrue(rawReq.get().contains("If-Modified-Since: Tue, 02 Jan 2026 00:00:00 GMT"));
        }

        // 500 error -> FAILED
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
            ScriptDiskCache.FetchResult res = ScriptDiskCache.defaultConditionalFetch(
                    "http://127.0.0.1:" + port + "/err.js", "", "", dst);
            assertEquals(ScriptDiskCache.FetchResult.Status.FAILED, res.status);
            errServer.join(2000);
        }
    }
}
