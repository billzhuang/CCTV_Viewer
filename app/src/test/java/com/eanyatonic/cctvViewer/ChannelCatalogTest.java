package com.eanyatonic.cctvViewer;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChannelCatalogTest {

    @Test
    public void catalogHas41UniqueChannels() {
        assertEquals(41, ChannelCatalog.count());
        assertEquals(20, ChannelCatalog.CCTV_COUNT);
        assertEquals(21, ChannelCatalog.localCount());
        assertEquals(41, ChannelCatalog.all().size());

        Set<String> codes = new HashSet<>();
        for (int i = 0; i < ChannelCatalog.count(); i++) {
            ChannelCatalog.Channel ch = ChannelCatalog.get(i);
            assertNotNull(ch);
            assertEquals(i, ch.index);
            assertFalse(ch.displayName.isEmpty());
            assertFalse(ch.displayName.matches("^\\d+.*"));
            assertTrue(codes.add(ch.epgCode));
            assertEquals(ch.epgCode, ChannelCatalog.epgCodeFor(i));
            assertEquals(i >= 20, ch.local);
        }
    }

    @Test
    public void outOfBoundsReturnsSafeDefaults() {
        assertNull(ChannelCatalog.get(-1));
        assertNull(ChannelCatalog.get(41));
        assertNull(ChannelCatalog.epgCodeFor(-1));
        assertNull(ChannelCatalog.epgCodeFor(99));
        assertFalse(ChannelCatalog.yspAvailable(-1));
        assertFalse(ChannelCatalog.hasBothSources(-1));
        assertFalse(ChannelCatalog.usesYsp(-1, "ysp"));
        assertEquals(ChannelCatalog.SOURCE_CCTV, ChannelCatalog.defaultSource(-1));
        assertEquals("", ChannelCatalog.resolveUrl(-1, null));
    }

    @Test
    public void sourcePriorityFavorsYangshipinExceptVipAndEuroAmerica() {
        // CCTV-1 defaults to Yangshipin
        assertTrue(ChannelCatalog.yspAvailable(0));
        assertTrue(ChannelCatalog.hasBothSources(0));
        assertEquals(ChannelCatalog.SOURCE_YSP, ChannelCatalog.defaultSource(0));
        assertTrue(ChannelCatalog.usesYsp(0, null));
        assertTrue(ChannelCatalog.usesYsp(0, ""));
        assertEquals("https://www.yangshipin.cn/tv/home?pid=600001859", ChannelCatalog.resolveUrl(0, null));
        assertEquals("央视频", ChannelCatalog.sourceLabel(0, null));

        // User can override CCTV-1 to CCTV.com
        assertFalse(ChannelCatalog.usesYsp(0, ChannelCatalog.SOURCE_CCTV));
        assertEquals("https://tv.cctv.com/live/cctv1/", ChannelCatalog.resolveUrl(0, ChannelCatalog.SOURCE_CCTV));
        assertEquals("央视网", ChannelCatalog.sourceLabel(0, ChannelCatalog.SOURCE_CCTV));

        // CCTV-3 (idx 2), CCTV-6 (idx 5), CCTV-8 (idx 7) are VIP on YSP -> default to free CCTV.com
        for (int vipIdx : new int[]{2, 5, 7}) {
            assertTrue(ChannelCatalog.hasBothSources(vipIdx));
            assertEquals(ChannelCatalog.SOURCE_CCTV, ChannelCatalog.defaultSource(vipIdx));
            assertFalse(ChannelCatalog.usesYsp(vipIdx, null));
            assertTrue(ChannelCatalog.resolveUrl(vipIdx, null).startsWith("https://tv.cctv.com/"));
            // User can still manually switch them to Yangshipin
            assertTrue(ChannelCatalog.usesYsp(vipIdx, ChannelCatalog.SOURCE_YSP));
            assertTrue(ChannelCatalog.resolveUrl(vipIdx, ChannelCatalog.SOURCE_YSP).contains("yangshipin.cn"));
        }

        // CCTV-4 Europe (18) & America (19) have no Yangshipin PID
        for (int noYspIdx : new int[]{18, 19}) {
            assertFalse(ChannelCatalog.yspAvailable(noYspIdx));
            assertFalse(ChannelCatalog.hasBothSources(noYspIdx));
            assertEquals(ChannelCatalog.SOURCE_CCTV, ChannelCatalog.defaultSource(noYspIdx));
            assertFalse(ChannelCatalog.usesYsp(noYspIdx, ChannelCatalog.SOURCE_YSP));
            assertTrue(ChannelCatalog.resolveUrl(noYspIdx, ChannelCatalog.SOURCE_YSP).startsWith("https://tv.cctv.com/"));
        }

        // Local channels (20..40) are Yangshipin-only
        assertTrue(ChannelCatalog.yspAvailable(20));
        assertFalse(ChannelCatalog.hasBothSources(20));
        assertEquals(ChannelCatalog.SOURCE_YSP, ChannelCatalog.defaultSource(20));
        assertTrue(ChannelCatalog.usesYsp(20, ChannelCatalog.SOURCE_CCTV));
        assertEquals("https://www.yangshipin.cn/tv/home?pid=600002309",
                ChannelCatalog.resolveUrl(20, ChannelCatalog.SOURCE_CCTV));
    }

    @Test
    public void wrapIndexWrapsForwardAndBackward() {
        assertEquals(1, ChannelCatalog.wrapIndex(0, 1));
        assertEquals(40, ChannelCatalog.wrapIndex(0, -1));
        assertEquals(0, ChannelCatalog.wrapIndex(40, 1));
        assertEquals(39, ChannelCatalog.wrapIndex(40, -1));
        assertEquals(0, ChannelCatalog.wrapIndex(0, 41));
        assertEquals(0, ChannelCatalog.wrapIndex(0, -41));
    }
}
