package com.eanyatonic.cctvViewer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class StreamSourceTest {

    @Test
    public void bothYangshipinAndCctvAreFirstClassSourcesWithUnifiedInterface() {
        ChannelCatalog.Channel cctv1 = ChannelCatalog.get(0);
        ChannelCatalog.Channel cctv3 = ChannelCatalog.get(2);
        ChannelCatalog.Channel cctv4Eu = ChannelCatalog.get(18);
        ChannelCatalog.Channel cctv4k = ChannelCatalog.get(ChannelCatalog.categoryOffset(ChannelCatalog.Category.UHD));
        ChannelCatalog.Channel btv = ChannelCatalog.get(ChannelCatalog.categoryOffset(ChannelCatalog.Category.LOCAL));

        // Yangshipin source metadata & support
        assertEquals("ysp", StreamSource.YANGSHIPIN.id());
        assertEquals("央视频", StreamSource.YANGSHIPIN.label());
        assertEquals("央视频 · 1080P", StreamSource.YANGSHIPIN.qualityBadge());
        assertTrue(StreamSource.YANGSHIPIN.supports(cctv1));
        assertTrue(StreamSource.YANGSHIPIN.supports(cctv4k));
        assertTrue(StreamSource.YANGSHIPIN.supports(btv));
        assertFalse(StreamSource.YANGSHIPIN.supports(cctv4Eu));
        assertFalse(StreamSource.YANGSHIPIN.supports(null));
        assertEquals("https://www.yangshipin.cn/tv/home?pid=600001859", StreamSource.YANGSHIPIN.buildUrl(cctv1));
        assertNull(StreamSource.YANGSHIPIN.buildUrl(cctv4Eu));
        assertNotNull(StreamSource.YANGSHIPIN.togglePlayJs());
        assertNotNull(StreamSource.YANGSHIPIN.fullscreenJs());

        // CCTV.com source metadata & support
        assertEquals("cctv", StreamSource.CCTV.id());
        assertEquals("央视网", StreamSource.CCTV.label());
        assertEquals("央视网", StreamSource.CCTV.qualityBadge());
        assertTrue(StreamSource.CCTV.supports(cctv1));
        assertTrue(StreamSource.CCTV.supports(cctv4Eu));
        assertFalse(StreamSource.CCTV.supports(cctv4k));
        assertFalse(StreamSource.CCTV.supports(btv));
        assertFalse(StreamSource.CCTV.supports(null));
        assertEquals("https://tv.cctv.com/live/cctv1/", StreamSource.CCTV.buildUrl(cctv1));
        assertNull(StreamSource.CCTV.buildUrl(btv));
        assertTrue(StreamSource.CCTV.togglePlayJs().contains("querySelector('video')"));
        assertTrue(StreamSource.CCTV.fullscreenJs().contains("player_pagefullscreen_yes_player"));

        // Fallback chain: Yangshipin -> CCTV when supported; CCTV has no fallback; Local has no CCTV fallback
        assertSame(StreamSource.CCTV, StreamSource.YANGSHIPIN.fallbackFor(cctv1));
        assertSame(StreamSource.CCTV, StreamSource.YANGSHIPIN.fallbackFor(cctv3));
        assertNull(StreamSource.YANGSHIPIN.fallbackFor(cctv4k));
        assertNull(StreamSource.YANGSHIPIN.fallbackFor(btv));
        assertNull(StreamSource.CCTV.fallbackFor(cctv1));
    }

    @Test
    public void resolvesPrimaryAlternateAndFromIdSafely() {
        assertSame(StreamSource.YANGSHIPIN, StreamSource.fromId("ysp"));
        assertSame(StreamSource.CCTV, StreamSource.fromId("cctv"));
        assertNull(StreamSource.fromId("unknown"));
        assertNull(StreamSource.fromId(null));

        ChannelCatalog.Channel cctv1 = ChannelCatalog.get(0);
        ChannelCatalog.Channel cctv3 = ChannelCatalog.get(2);
        ChannelCatalog.Channel cctv4Eu = ChannelCatalog.get(18);
        ChannelCatalog.Channel btv = ChannelCatalog.get(ChannelCatalog.CCTV_COUNT);

        // Primary resolution: Yangshipin 1080p first, CCTV-3/6/8 default CCTV, user override honored
        assertSame(StreamSource.CCTV, StreamSource.resolvePrimary(null, null));
        assertSame(StreamSource.YANGSHIPIN, StreamSource.resolvePrimary(cctv1, null));
        assertSame(StreamSource.CCTV, StreamSource.resolvePrimary(cctv1, "cctv"));
        assertSame(StreamSource.CCTV, StreamSource.resolvePrimary(cctv3, null));
        assertSame(StreamSource.YANGSHIPIN, StreamSource.resolvePrimary(cctv3, "ysp"));
        assertSame(StreamSource.CCTV, StreamSource.resolvePrimary(cctv4Eu, "ysp"));
        assertSame(StreamSource.YANGSHIPIN, StreamSource.resolvePrimary(btv, "cctv"));

        // Alternate source resolution for manual toggle
        assertSame(StreamSource.CCTV, StreamSource.alternateFor(cctv1, StreamSource.YANGSHIPIN));
        assertSame(StreamSource.YANGSHIPIN, StreamSource.alternateFor(cctv1, StreamSource.CCTV));
        assertNull(StreamSource.alternateFor(btv, StreamSource.YANGSHIPIN));
        assertNull(StreamSource.alternateFor(cctv4Eu, StreamSource.CCTV));
        assertNull(StreamSource.alternateFor(null, StreamSource.CCTV));
        assertNull(StreamSource.alternateFor(cctv1, null));
    }
}
