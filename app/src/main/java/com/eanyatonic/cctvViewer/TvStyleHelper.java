package com.eanyatonic.cctvViewer;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Shared Android TV 10-foot UI styling helpers (px text scaling, dp conversion,
 * and focus/selection card drawables) reused by {@link MainActivity} and {@link SettingsActivity}.
 */
public final class TvStyleHelper {

    public static final int CARD_BG_DARK = 0xFF1B202C;
    public static final int CARD_BG_SELECTED = 0xFF222836;
    public static final int STROKE_FOCUSED = 0xE6FFFFFF;
    public static final int STROKE_NORMAL = 0x1AFFFFFF;

    private TvStyleHelper() {
    }

    public static int dpToPx(Resources res, float dp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, res.getDisplayMetrics());
    }

    public static void setTvTextSize(TextView tv, float basePx, float uiScale, float textScale) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, basePx * uiScale * textScale);
    }

    public static float computeScaleFromMetrics(DisplayMetrics dm) {
        return UiThemeHelper.computeUiScale(dm.widthPixels, dm.heightPixels);
    }

    /**
     * Builds a 3-state TV card drawable: focused (solid accent + crisp white border),
     * selected (elevated dark surface + accent outline), and normal (dark card + subtle border).
     */
    public static Drawable focusCardDrawable(
            Resources res, int radiusDp, int normalColor, int accentColor, boolean includeSelected) {
        int radius = dpToPx(res, radiusDp);
        int focusStroke = dpToPx(res, 2);
        int normalStroke = dpToPx(res, 1);

        StateListDrawable sld = new StateListDrawable();

        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(radius);
        focused.setColor(accentColor);
        focused.setStroke(focusStroke, STROKE_FOCUSED);
        sld.addState(new int[]{android.R.attr.state_focused}, focused);

        if (includeSelected) {
            GradientDrawable selected = new GradientDrawable();
            selected.setCornerRadius(radius);
            selected.setColor(CARD_BG_SELECTED);
            selected.setStroke(focusStroke, accentColor);
            sld.addState(new int[]{android.R.attr.state_selected}, selected);
        }

        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(radius);
        normal.setColor(normalColor);
        normal.setStroke(normalStroke, STROKE_NORMAL);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    public static int wrapIndex(int current, int delta, int count) {
        if (count <= 0) {
            return 0;
        }
        return ((current + delta) % count + count) % count;
    }
}
