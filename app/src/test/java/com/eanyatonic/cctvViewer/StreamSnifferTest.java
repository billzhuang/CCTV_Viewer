package com.eanyatonic.cctvViewer;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class StreamSnifferTest {

    @Test
    public void blocksAllTelemetryVrFontsAndImages() {
        assertFalse(StreamSniffer.shouldBlock(null));
        assertFalse(StreamSniffer.shouldBlock(""));

        // Telemetry & kvcollect
        assertTrue(StreamSniffer.shouldBlock("https://aatc-api.yangshipin.cn/kvcollect"));
        assertTrue(StreamSniffer.shouldBlock("https://btrace.yangshipin.cn/kvcollect?BossId=3101"));
        assertTrue(StreamSniffer.shouldBlock("https://pcsite.ysp.cctv.cn/kvcollect"));
        assertTrue(StreamSniffer.shouldBlock("https://p.data.cctv.com/beacon?v=1"));
        assertTrue(StreamSniffer.shouldBlock("https://example.com/h5trace/ping"));
        assertTrue(StreamSniffer.shouldBlock("https://js.player.cntv.cn/creator/html5player_analysis_lib.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.cctv.com/js/cntv_Advertise.js"));
        assertTrue(StreamSniffer.shouldBlock("https://beacon.cdn.qq.com/a"));
        assertTrue(StreamSniffer.shouldBlock("https://report.ysp.cctv.cn/log"));
        assertTrue(StreamSniffer.shouldBlock("https://hm.baidu.com/hm.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.google-analytics.com/g.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.googletagmanager.com/gtm.js"));
        assertTrue(StreamSniffer.shouldBlock("https://ad.doubleclick.net/pixel"));
        assertTrue(StreamSniffer.shouldBlock("https://sensorsdata.cn/track"));
        assertTrue(StreamSniffer.shouldBlock("https://umeng.com/sdk.js"));
        assertTrue(StreamSniffer.shouldBlock("https://o.alicdn.com/QTSDK/quicktracking-sdk/qt_web.umd.js"));
        assertTrue(StreamSniffer.shouldBlock("https://ydh5.yangshipin.cn/brochure/bannerYsw/"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/CCTVVideo/cctvh5-trace/cctvh5-trace.min.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/CCTVVideo/cctvh5-share/cctvh5-share.min.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/CCTVVideo/cctvh5-callapp/cctvh5-callapp.min.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/CCTVVideo/cctvh5-jsbridge/cctvh5-jsbridge.min.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.cctv.com/newcctv/containingPages/2019whitetop/index.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.cctv.com/newcctv/2019bar/2019dlbhyjs/index.js"));
        assertTrue(StreamSniffer.shouldBlock("https://tv.cctv.com/common/pc_nav/index.js"));
        assertTrue(StreamSniffer.shouldBlock("https://www.cctv.com/newcctv/containingPages/mapjs/index.js"));
        assertTrue(StreamSniffer.shouldBlock("https://p2.img.cctvpic.com/photoAlbum/templet/common/dianshibao.js"));
        assertTrue(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/common/top2023newindex.js"));
        assertTrue(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/common/daohang211126.js"));
        assertTrue(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/common/gray20221130.js"));
        assertTrue(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/common/md5login.js"));
        assertTrue(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/common/mylogin.js"));
        assertTrue(StreamSniffer.shouldBlock("https://js.player.cntv.cn/creator/hlsp2p.js"));
        assertTrue(StreamSniffer.shouldBlock("https://tracker-00.qvb.qcloud.com/api/tracker/v2/htbt"));
        assertFalse(StreamSniffer.shouldBlock("https://r.img.cctvpic.com/photoAlbum/templet/js/jquery.qrcode.min.js"));

        // xuexi.cn exception
        assertTrue(StreamSniffer.shouldBlock("https://mediadata.xuexi.cn/log?x=1"));
        assertFalse(StreamSniffer.shouldBlock("https://mediadata.xuexi.cn/rcfg/config.json"));

        // 3D / VR scripts
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/js/three.min.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/three.module.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/js/VR.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/vrplayer/core.js"));
        assertTrue(StreamSniffer.shouldBlock("https://s.yangshipin.cn/vr/scene.js"));

        // Fonts & images
        for (String ext : new String[]{".woff2", ".woff", ".ttf", ".otf", ".eot", ".ico",
                ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg"}) {
            assertTrue("Should block " + ext,
                    StreamSniffer.shouldBlock("https://s.yangshipin.cn/asset/file" + ext + "?v=2"));
        }

        // Core player JS & HLS must NOT be blocked
        assertFalse(StreamSniffer.shouldBlock("https://s.yangshipin.cn/CCTVVideo/cctvh5-openapicore/cctvh5-openapicore.min.js"));
        assertFalse(StreamSniffer.shouldBlock("https://hlsliveali-cdn.ysp.cctv.cn/abc/2024078203_web.m3u8"));
        assertFalse(StreamSniffer.shouldBlock("https://www.yangshipin.cn/tv/home?pid=600001859"));
    }

    @Test
    public void classifiesMediaSegmentsAndNativeHls() {
        assertFalse(StreamSniffer.isMediaSegment(null));
        assertFalse(StreamSniffer.isMediaSegment(""));
        assertTrue(StreamSniffer.isMediaSegment("https://cdn.example.com/seg-1.ts?token=1"));
        assertTrue(StreamSniffer.isMediaSegment("https://cdn.example.com/seg-1.m4s"));
        assertTrue(StreamSniffer.isMediaSegment("https://cdn.example.com/seg-1.aac#frag"));
        assertFalse(StreamSniffer.isMediaSegment("https://cdn.example.com/live.m3u8"));

        // Native playable HLS: only clear unencrypted HTTP/HTTPS .m3u8
        assertFalse(StreamSniffer.isNativePlayableHls(null));
        assertFalse(StreamSniffer.isNativePlayableHls(""));
        assertFalse(StreamSniffer.isNativePlayableHls("blob:https://www.yangshipin.cn/live.m3u8"));
        assertFalse(StreamSniffer.isNativePlayableHls("https://cdn.example.com/live.mp4"));
        assertFalse(StreamSniffer.isNativePlayableHls("https://cdn.example.com/ad/spot.m3u8"));
        assertFalse(StreamSniffer.isNativePlayableHls("https://cdn.example.com/advert/live.m3u8"));
        // WASM-scrambled streams must NOT be routed to raw ExoPlayer
        assertFalse(StreamSniffer.isNativePlayableHls("https://hlsliveali-cdn.ysp.cctv.cn/abc/2024078203_web.m3u8?pid=600001859"));
        assertFalse(StreamSniffer.isNativePlayableHls("https://cdn.example.com/stream_web.m3u8"));
        assertFalse(StreamSniffer.isNativePlayableHls("https://ldncctvwbcdbd.a.bdydns.com/ldncctvwbcd/cdrmldcctv1_1/index.m3u8?b=200-2100"));
        // Clear standard HLS IS playable natively
        assertTrue(StreamSniffer.isNativePlayableHls("https://live.example.com/hd/cctv1.m3u8?token=xyz"));
        assertTrue(StreamSniffer.isNativePlayableHls("http://192.168.1.10/iptv/ch1.m3u8"));
    }

    @Test
    public void buildsCorsHeadersAndBlockedResponsesCorrectly() throws Exception {
        assertFalse(StreamSniffer.isTelemetryApi(null));
        assertFalse(StreamSniffer.isTelemetryApi(""));
        assertTrue(StreamSniffer.isTelemetryApi("https://aatc-api.yangshipin.cn/kvcollect"));
        assertTrue(StreamSniffer.isTelemetryApi("https://btrace.yangshipin.cn/x"));
        assertTrue(StreamSniffer.isTelemetryApi("https://pcsite.ysp.cctv.cn/y"));
        assertTrue(StreamSniffer.isTelemetryApi("https://p.data.cctv.com/report"));
        assertFalse(StreamSniffer.isTelemetryApi("https://s.yangshipin.cn/logo.png"));

        // With explicit Origin -> echo origin + Allow-Credentials: true (required for withCredentials XHR)
        Map<String, String> withOrigin = StreamSniffer.buildCorsHeaders("https://www.yangshipin.cn");
        assertEquals("https://www.yangshipin.cn", withOrigin.get("Access-Control-Allow-Origin"));
        assertEquals("true", withOrigin.get("Access-Control-Allow-Credentials"));

        // Without Origin -> wildcard *
        Map<String, String> noOrigin = StreamSniffer.buildCorsHeaders(null);
        assertEquals("*", noOrigin.get("Access-Control-Allow-Origin"));
        assertNull(noOrigin.get("Access-Control-Allow-Credentials"));

        WebResourceRequest req = mock(WebResourceRequest.class);
        when(req.getRequestHeaders()).thenReturn(Collections.singletonMap("Origin", "https://www.yangshipin.cn"));
        WebResourceResponse jsonResp = StreamSniffer.blockedResponseFor("https://aatc-api.yangshipin.cn/kvcollect", req);
        assertEquals(200, jsonResp.getStatusCode());
        assertEquals("application/json", jsonResp.getMimeType());
        assertEquals("https://www.yangshipin.cn", jsonResp.getResponseHeaders().get("Access-Control-Allow-Origin"));
        String body = new BufferedReader(new InputStreamReader(jsonResp.getData(), StandardCharsets.UTF_8)).readLine();
        assertEquals("{}", body);

        WebResourceResponse jsResp = StreamSniffer.blockedResponseFor("https://tv.cctv.com/common/pc_nav/index.js", null);
        assertEquals("application/javascript", jsResp.getMimeType());

        WebResourceResponse imgResp = StreamSniffer.blockedResponseFor("https://s.yangshipin.cn/a.png", null);
        assertEquals("text/plain", imgResp.getMimeType());
        assertEquals("*", imgResp.getResponseHeaders().get("Access-Control-Allow-Origin"));

        WebResourceResponse empty = StreamSniffer.emptyResponse("video/mp2t");
        assertEquals(200, empty.getStatusCode());
        assertEquals("video/mp2t", empty.getMimeType());
    }

    @Test
    public void buildsStreamHeadersWithFallbacks() {
        Map<String, String> raw = new HashMap<>();
        raw.put("Referer", "https://www.yangshipin.cn/");
        raw.put("User-Agent", "CustomUA/1.0");
        raw.put("Cookie", "fromReq=1");
        raw.put(null, "ignored");
        raw.put("X-Null", null);

        Map<String, String> built = StreamSniffer.buildHeadersMap(raw, "https://tv.cctv.com/live/cctv1/", null);
        assertEquals("CustomUA/1.0", built.get("User-Agent"));
        assertEquals("https://www.yangshipin.cn/", built.get("Referer"));
        assertEquals("https://www.yangshipin.cn", built.get("Origin"));
        assertEquals("fromReq=1", built.get("Cookie"));

        // Explicit cookie parameter takes precedence; missing Referer derived from pageUrl
        Map<String, String> fallback = StreamSniffer.buildHeadersMap(null, "https://tv.cctv.com/live/cctv1/", "sid=abc");
        assertEquals(StreamSniffer.DESKTOP_UA, fallback.get("User-Agent"));
        assertEquals("https://tv.cctv.com/", fallback.get("Referer"));
        assertEquals("https://tv.cctv.com", fallback.get("Origin"));
        assertEquals("sid=abc", fallback.get("Cookie"));

        // Malformed pageUrl does not throw
        Map<String, String> bad = StreamSniffer.buildHeadersMap(null, "not a valid uri :::", "");
        assertEquals(StreamSniffer.DESKTOP_UA, bad.get("User-Agent"));
        assertNull(bad.get("Referer"));

        // WebResourceRequest overload
        WebResourceRequest req = mock(WebResourceRequest.class);
        when(req.getRequestHeaders()).thenReturn(Collections.singletonMap("Origin", "https://custom.origin"));
        Map<String, String> fromReq = StreamSniffer.buildHeaders(req, "https://www.yangshipin.cn/tv/home", null);
        assertEquals("https://custom.origin", fromReq.get("Origin"));
        assertEquals("https://www.yangshipin.cn/", fromReq.get("Referer"));
        assertEquals("https://custom.origin", StreamSniffer.extractOriginHeader(req.getRequestHeaders()));
        assertNull(StreamSniffer.extractOriginHeader(null));

        assertEquals("", StreamSniffer.stripQuery(null));
        assertEquals("https://a.com/x.m3u8", StreamSniffer.stripQuery("https://a.com/x.m3u8?a=1#b=2"));
    }
}
