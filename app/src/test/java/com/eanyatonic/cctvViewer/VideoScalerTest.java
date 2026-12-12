package com.eanyatonic.cctvViewer;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class VideoScalerTest {

    @Test
    public void cyclesModesAndLabels() {
        assertEquals(VideoScaler.SCALE_FILL, VideoScaler.nextMode(VideoScaler.SCALE_FIT));
        assertEquals(VideoScaler.SCALE_ZOOM, VideoScaler.nextMode(VideoScaler.SCALE_FILL));
        assertEquals(VideoScaler.SCALE_FIT, VideoScaler.nextMode(VideoScaler.SCALE_ZOOM));

        assertEquals("画面比例：原始比例", VideoScaler.modeLabel(VideoScaler.SCALE_FIT));
        assertEquals("画面比例：铺满", VideoScaler.modeLabel(VideoScaler.SCALE_FILL));
        assertEquals("画面比例：裁切全屏", VideoScaler.modeLabel(VideoScaler.SCALE_ZOOM));
    }

    @Test
    public void computesFitFillAndZoomSizes() {
        // 16:9 video in 1920x1080 container
        assertArrayEquals(new int[]{1920, 1080},
                VideoScaler.computeSize(1920, 1080, 1920, 1080, 1f, VideoScaler.SCALE_FIT));

        // 4:3 video in 1920x1080 container
        assertArrayEquals(new int[]{1440, 1080},
                VideoScaler.computeSize(1920, 1080, 1440, 1080, 1f, VideoScaler.SCALE_FIT));
        assertArrayEquals(new int[]{1920, 1080},
                VideoScaler.computeSize(1920, 1080, 1440, 1080, 1f, VideoScaler.SCALE_FILL));
        assertArrayEquals(new int[]{1920, 1440},
                VideoScaler.computeSize(1920, 1080, 1440, 1080, 1f, VideoScaler.SCALE_ZOOM));

        // Ultrawide 21:9 video in 1920x1080 container
        assertArrayEquals(new int[]{1920, 823},
                VideoScaler.computeSize(1920, 1080, 2520, 1080, 1f, VideoScaler.SCALE_FIT));
        assertArrayEquals(new int[]{2520, 1080},
                VideoScaler.computeSize(1920, 1080, 2520, 1080, 1f, VideoScaler.SCALE_ZOOM));

        // Non-square PAR & invalid inputs
        assertArrayEquals(new int[]{1920, 1080},
                VideoScaler.computeSize(1920, 1080, 960, 1080, 2.0f, VideoScaler.SCALE_FIT));
        assertArrayEquals(new int[]{1920, 1080},
                VideoScaler.computeSize(1920, 1080, 1920, 1080, 0f, VideoScaler.SCALE_FIT));
        assertArrayEquals(new int[]{1920, 1080},
                VideoScaler.computeSize(1920, 1080, 0, 1080, 1f, VideoScaler.SCALE_FIT));
        assertArrayEquals(new int[]{0, 0},
                VideoScaler.computeSize(-10, 0, 1920, 1080, 1f, VideoScaler.SCALE_FIT));
    }
}
