package com.eanyatonic.cctvViewer;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class TvStyleHelperTest {

    @Test
    public void wrapsIndicesAcrossBoundsAndHandlesZero() {
        assertEquals(0, TvStyleHelper.wrapIndex(0, 1, 0));
        assertEquals(0, TvStyleHelper.wrapIndex(4, 1, 5));
        assertEquals(4, TvStyleHelper.wrapIndex(0, -1, 5));
        assertEquals(2, TvStyleHelper.wrapIndex(1, 1, 5));
        assertEquals(19, TvStyleHelper.wrapIndex(0, -1, 20));
    }

    @Test
    public void buildsCardDrawablesAndScalesText() {
        Context ctx = RuntimeEnvironment.getApplication();
        Drawable withSel = TvStyleHelper.focusCardDrawable(
                ctx.getResources(), 10, TvStyleHelper.CARD_BG_DARK, 0xFF5DA9E9, true);
        Drawable withoutSel = TvStyleHelper.focusCardDrawable(
                ctx.getResources(), 12, TvStyleHelper.CARD_BG_DARK, 0xFF5DA9E9, false);
        assertTrue(withSel instanceof StateListDrawable);
        assertTrue(withoutSel instanceof StateListDrawable);
        assertTrue(TvStyleHelper.dpToPx(ctx.getResources(), 8) >= 0);

        DisplayMetrics dm = new DisplayMetrics();
        dm.widthPixels = 1920;
        dm.heightPixels = 1080;
        assertEquals(1.0f, TvStyleHelper.computeScaleFromMetrics(dm), 0.001f);

        TextView tv = new TextView(ctx);
        TvStyleHelper.setTvTextSize(tv, 20f, 1.0f, 1.5f);
        assertEquals(30f, tv.getTextSize(), 0.5f);
    }
}
