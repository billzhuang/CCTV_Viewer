package com.eanyatonic.cctvViewer;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * URL filter & HLS stream classifier for Yangshipin / CCTV.
 * - Drops all telemetry (aatc-api / btrace / pcsite / kvcollect), 3D/VR engines,
 *   ads, fonts, and decorative images with CORS-friendly 200 responses so JS SDKs
 *   never enter retry loops.
 * - Classifies unencrypted live .m3u8 streams for direct native ExoPlayer playback,
 *   while excluding known WASM-encrypted streams (Yangshipin _web.m3u8, CCTV cdrm).
 */
public final class StreamSniffer {

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36";

    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final byte[] EMPTY_JSON_BYTES = "{}".getBytes(StandardCharsets.UTF_8);

    private StreamSniffer() {
    }

    public static WebResourceResponse emptyResponse(String mime) {
        return corsOkResponse(mime, EMPTY_BYTES, null);
    }

    public static WebResourceResponse blockedResponseFor(String url, WebResourceRequest request) {
        boolean isJsonApi = isTelemetryApi(url);
        boolean isJs = stripQuery(url == null ? "" : url.toLowerCase(Locale.US)).endsWith(".js");
        String origin = extractOriginHeader(request != null ? request.getRequestHeaders() : null);
        String mime = isJsonApi ? "application/json" : (isJs ? "application/javascript" : "text/plain");
        return corsOkResponse(
                mime,
                isJsonApi ? EMPTY_JSON_BYTES : EMPTY_BYTES,
                origin);
    }

    public static boolean isTelemetryApi(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("kvcollect")
                || lower.contains("aatc-api")
                || lower.contains("btrace")
                || lower.contains("pcsite")
                || lower.contains("h5trace")
                || lower.contains("report");
    }

    public static String extractOriginHeader(Map<String, String> headers) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if ("origin".equalsIgnoreCase(e.getKey()) && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue();
            }
        }
        return null;
    }

    public static Map<String, String> buildCorsHeaders(String origin) {
        Map<String, String> headers = new HashMap<>(5);
        if (origin != null && !origin.isEmpty()) {
            headers.put("Access-Control-Allow-Origin", origin);
            headers.put("Access-Control-Allow-Credentials", "true");
        } else {
            headers.put("Access-Control-Allow-Origin", "*");
        }
        headers.put("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        headers.put("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Requested-With");
        headers.put("Cache-Control", "no-store");
        return headers;
    }

    private static WebResourceResponse corsOkResponse(String mime, byte[] body, String origin) {
        return new WebResourceResponse(
                mime, "utf-8", 200, "OK", buildCorsHeaders(origin), new ByteArrayInputStream(body));
    }

    public static boolean shouldBlock(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String lower = url.toLowerCase(Locale.US);

        if (lower.contains("mediadata.xuexi.cn") && !lower.contains("rcfg")) {
            return true;
        }

        if (lower.contains("kvcollect")
                || lower.contains("btrace.yangshipin.cn")
                || lower.contains("aatc-api.yangshipin.cn")
                || lower.contains("pcsite.ysp.cctv.cn")
                || lower.contains("h5trace")
                || lower.contains("html5player_analysis")
                || lower.contains("cntv_advertise")
                || lower.contains("beacon.cdn")
                || lower.contains("report.ysp")
                || lower.contains("hm.baidu.com")
                || lower.contains("google-analytics")
                || lower.contains("googletagmanager")
                || lower.contains("doubleclick.net")
                || lower.contains("sensorsdata")
                || lower.contains("umeng.com")
                || lower.contains("quicktracking")
                || lower.contains("o.alicdn.com/qtsdk")
                || lower.contains("ydh5.yangshipin.cn/brochure")
                || lower.contains("cctvh5-share")
                || lower.contains("cctvh5-callapp")
                || lower.contains("cctvh5-jsbridge")
                || lower.contains("2019whitetop/")
                || lower.contains("2019dlbhyjs/")
                || lower.contains("/pc_nav/")
                || lower.contains("/mapjs/")
                || lower.contains("dianshibao.js")
                || lower.contains("top2023newindex.js")
                || lower.contains("daohang211126.js")
                || lower.contains("gray20221130.js")
                || lower.contains("md5login.js")
                || lower.contains("mylogin.js")
                || lower.contains("hlsp2p.js")
                || lower.contains("qvb.qcloud.com")) {
            return true;
        }

        if (lower.contains("/three.")
                || lower.contains("three.min.js")
                || lower.contains("/vr.js")
                || lower.contains("vrplayer")
                || lower.contains("/vr/")) {
            return true;
        }

        String path = stripQuery(lower);
        return path.endsWith(".woff2")
                || path.endsWith(".woff")
                || path.endsWith(".ttf")
                || path.endsWith(".otf")
                || path.endsWith(".eot")
                || path.endsWith(".ico")
                || path.endsWith(".png")
                || path.endsWith(".jpg")
                || path.endsWith(".jpeg")
                || path.endsWith(".webp")
                || path.endsWith(".gif")
                || path.endsWith(".svg");
    }

    public static boolean isMediaSegment(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String path = stripQuery(url.toLowerCase(Locale.US));
        return path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".aac");
    }

    /**
     * Returns true ONLY for clear unencrypted live HLS playlists that ExoPlayer can decode
     * directly. Known WASM-scrambled streams (Yangshipin _web.m3u8, CCTV cdrm) return false
     * so they stay in our stripped WebView with in-process WASM decryptor.
     */
    public static boolean isNativePlayableHls(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return false;
        }
        String lower = url.toLowerCase(Locale.US);
        String path = stripQuery(lower);
        if (!path.endsWith(".m3u8")) {
            return false;
        }
        if (lower.contains("/ad/") || lower.contains("advert")) {
            return false;
        }
        if (lower.contains("ysp.cctv.cn") || path.endsWith("_web.m3u8")) {
            return false;
        }
        if (lower.contains("cdrm")) {
            return false;
        }
        return true;
    }

    public static Map<String, String> buildHeaders(WebResourceRequest request, String pageUrl, String cookie) {
        return buildHeadersMap(request != null ? request.getRequestHeaders() : null, pageUrl, cookie);
    }

    public static Map<String, String> buildHeadersMap(
            Map<String, String> reqHeaders, String pageUrl, String cookie) {
        Map<String, String> out = new HashMap<>();
        String referer = null;
        String origin = null;
        String ua = null;

        if (reqHeaders != null) {
            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) {
                    continue;
                }
                String k = e.getKey();
                if ("referer".equalsIgnoreCase(k)) {
                    referer = e.getValue();
                } else if ("origin".equalsIgnoreCase(k)) {
                    origin = e.getValue();
                } else if ("user-agent".equalsIgnoreCase(k)) {
                    ua = e.getValue();
                } else if ("cookie".equalsIgnoreCase(k) && (cookie == null || cookie.isEmpty())) {
                    cookie = e.getValue();
                }
            }
        }

        if ((referer == null || referer.isEmpty()) && pageUrl != null && !pageUrl.isEmpty()) {
            try {
                URI u = URI.create(pageUrl);
                if (u.getScheme() != null && u.getHost() != null) {
                    referer = u.getScheme() + "://" + u.getHost() + "/";
                }
            } catch (Exception ignored) {
            }
        }
        if ((origin == null || origin.isEmpty()) && referer != null && !referer.isEmpty()) {
            origin = referer.endsWith("/") ? referer.substring(0, referer.length() - 1) : referer;
        }

        out.put("User-Agent", (ua == null || ua.isEmpty()) ? DESKTOP_UA : ua);
        if (referer != null && !referer.isEmpty()) {
            out.put("Referer", referer);
        }
        if (origin != null && !origin.isEmpty()) {
            out.put("Origin", origin);
        }
        if (cookie != null && !cookie.isEmpty()) {
            out.put("Cookie", cookie);
        }
        return out;
    }

    public static String stripQuery(String url) {
        if (url == null) {
            return "";
        }
        int q = url.indexOf('?');
        if (q >= 0) {
            url = url.substring(0, q);
        }
        int h = url.indexOf('#');
        if (h >= 0) {
            url = url.substring(0, h);
        }
        return url;
    }
}
