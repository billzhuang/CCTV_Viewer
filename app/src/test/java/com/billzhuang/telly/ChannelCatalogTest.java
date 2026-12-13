package com.billzhuang.telly;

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
    public void catalogHas44UniqueChannels() {
        assertEquals(44, ChannelCatalog.count());
        assertEquals(20, ChannelCatalog.CCTV_COUNT);
        assertEquals(21, ChannelCatalog.localCount());
        assertEquals(3, ChannelCatalog.uhdCount());
        assertEquals(44, ChannelCatalog.all().size());

        assertEquals(0, ChannelCatalog.categoryOffset(ChannelCatalog.Category.CCTV));
        assertEquals(20, ChannelCatalog.categoryOffset(ChannelCatalog.Category.LOCAL));
        assertEquals(41, ChannelCatalog.categoryOffset(ChannelCatalog.Category.UHD));
        assertEquals(20, ChannelCatalog.categoryCount(ChannelCatalog.Category.CCTV));
        assertEquals(21, ChannelCatalog.categoryCount(ChannelCatalog.Category.LOCAL));
        assertEquals(3, ChannelCatalog.categoryCount(ChannelCatalog.Category.UHD));
        assertEquals(ChannelCatalog.Category.CCTV, ChannelCatalog.categoryOf(-1));
        assertEquals(ChannelCatalog.Category.CCTV, ChannelCatalog.categoryOf(0));
        assertEquals(ChannelCatalog.Category.LOCAL, ChannelCatalog.categoryOf(20));
        assertEquals(ChannelCatalog.Category.UHD, ChannelCatalog.categoryOf(41));
        assertEquals(0, ChannelCatalog.indexInCategory(41));
        assertEquals(2, ChannelCatalog.indexInCategory(43));
        assertEquals(42, ChannelCatalog.globalIndex(ChannelCatalog.Category.UHD, 1));
        assertEquals("4K频道", ChannelCatalog.Category.UHD.title);

        assertEquals(0, ChannelCatalog.categoryOffset(null));
        assertEquals(ChannelCatalog.CCTV_COUNT, ChannelCatalog.categoryCount(null));
        assertEquals(ChannelCatalog.count(),
                ChannelCatalog.CCTV_COUNT + ChannelCatalog.LOCAL_COUNT + ChannelCatalog.UHD_COUNT);

        int expectedOffset = 0;
        for (ChannelCatalog.Category cat : ChannelCatalog.Category.values()) {
            assertEquals(expectedOffset, ChannelCatalog.categoryOffset(cat));
            int catCount = ChannelCatalog.categoryCount(cat);
            assertTrue(catCount > 0);
            for (int k = 0; k < catCount; k++) {
                assertEquals(cat, ChannelCatalog.get(expectedOffset + k).category);
            }
            expectedOffset += catCount;
        }
        assertEquals(ChannelCatalog.count(), expectedOffset);

        Set<String> names = new HashSet<>();
        for (int i = 0; i < ChannelCatalog.count(); i++) {
            ChannelCatalog.Channel ch = ChannelCatalog.get(i);
            assertNotNull(ch);
            assertEquals(i, ch.index);
            assertEquals((i + 1) + " " + ch.displayName, ch.numberedName);
            assertFalse(ch.displayName.isEmpty());
            assertFalse(ch.displayName.matches("^\\d+.*"));
            assertTrue(names.add(ch.displayName));
            assertNotNull(ch.epgCode);
            assertFalse(ch.epgCode.isEmpty());
            assertEquals(ch.epgCode, ChannelCatalog.epgCodeFor(i));
            assertEquals(ch.category == ChannelCatalog.Category.LOCAL, ch.local);
        }
    }

    @Test
    public void outOfBoundsReturnsSafeDefaults() {
        assertNull(ChannelCatalog.get(-1));
        assertNull(ChannelCatalog.get(44));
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
        int firstLocal = ChannelCatalog.categoryOffset(ChannelCatalog.Category.LOCAL);
        assertEquals(20, firstLocal);
        assertTrue(ChannelCatalog.yspAvailable(firstLocal));
        assertFalse(ChannelCatalog.hasBothSources(firstLocal));
        assertEquals(ChannelCatalog.SOURCE_YSP, ChannelCatalog.defaultSource(firstLocal));
        assertTrue(ChannelCatalog.usesYsp(firstLocal, ChannelCatalog.SOURCE_CCTV));
        assertEquals("https://www.yangshipin.cn/tv/home?pid=600002309",
                ChannelCatalog.resolveUrl(firstLocal, ChannelCatalog.SOURCE_CCTV));

        // UHD 4K/8K channels (41..43) are dedicated UHD-category Yangshipin-only streams
        for (int uhdIdx : new int[]{41, 42, 43}) {
            assertEquals(ChannelCatalog.Category.UHD, ChannelCatalog.get(uhdIdx).category);
            assertFalse(ChannelCatalog.get(uhdIdx).local);
            assertTrue(ChannelCatalog.yspAvailable(uhdIdx));
            assertFalse(ChannelCatalog.hasBothSources(uhdIdx));
            assertEquals(ChannelCatalog.SOURCE_YSP, ChannelCatalog.defaultSource(uhdIdx));
            assertTrue(ChannelCatalog.usesYsp(uhdIdx, ChannelCatalog.SOURCE_CCTV));
            assertTrue(ChannelCatalog.resolveUrl(uhdIdx, ChannelCatalog.SOURCE_CCTV).contains("yangshipin.cn"));
        }
    }

    @Test
    public void wrapIndexWrapsForwardAndBackward() {
        assertEquals(1, ChannelCatalog.wrapIndex(0, 1));
        assertEquals(43, ChannelCatalog.wrapIndex(0, -1));
        assertEquals(0, ChannelCatalog.wrapIndex(43, 1));
        assertEquals(42, ChannelCatalog.wrapIndex(43, -1));
        assertEquals(0, ChannelCatalog.wrapIndex(0, 44));
        assertEquals(0, ChannelCatalog.wrapIndex(0, -44));
    }
}
