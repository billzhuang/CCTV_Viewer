package com.billzhuang.telly;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UiThemeHelperTest {

    @Test
    public void mapsTextSizeOptions() {
        assertEquals(18, UiThemeHelper.mapTextSizeOption("0"));
        assertEquals(22, UiThemeHelper.mapTextSizeOption("1"));
        assertEquals(25, UiThemeHelper.mapTextSizeOption("2"));
        assertEquals(30, UiThemeHelper.mapTextSizeOption("3"));
        assertEquals(22, UiThemeHelper.mapTextSizeOption("unknown"));
        assertEquals(22, UiThemeHelper.mapTextSizeOption(null));
    }

    @Test
    public void computesUiAndWebScales() {
        assertEquals(1.0f, UiThemeHelper.computeUiScale(1920, 1080), 0.001f);
        assertEquals(2.0f, UiThemeHelper.computeUiScale(3840, 2160), 0.001f);
        assertEquals(1.0f, UiThemeHelper.computeUiScale(0, 1080), 0.001f);

        assertEquals(100, UiThemeHelper.computeMinimumWebScale(1920, 1080));
        assertEquals(200, UiThemeHelper.computeMinimumWebScale(3840, 2160));
        assertEquals(67, UiThemeHelper.computeMinimumWebScale(1280, 720));
        assertEquals(100, UiThemeHelper.computeMinimumWebScale(0, 0));
    }

    @Test
    public void parsesHexColorsSafely() {
        assertEquals(0xFF5DA9E9, UiThemeHelper.parseHexColor("#FF5DA9E9", 0));
        assertEquals(0xFF4CAF50, UiThemeHelper.parseHexColor("#4CAF50", 0));
        assertEquals(0x12345678, UiThemeHelper.parseHexColor("bad", 0x12345678));
        assertEquals(0x12345678, UiThemeHelper.parseHexColor("#ZZZ", 0x12345678));
        assertEquals(0x12345678, UiThemeHelper.parseHexColor("#1234", 0x12345678));
        assertEquals(0x12345678, UiThemeHelper.parseHexColor(null, 0x12345678));
    }

    @Test
    public void parsesChannelNumbers() {
        assertEquals(0, UiThemeHelper.parseChannelNumber("1", 41));
        assertEquals(40, UiThemeHelper.parseChannelNumber("41", 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber("0", 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber("42", 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber("abc", 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber("", 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber(null, 41));
        assertEquals(-1, UiThemeHelper.parseChannelNumber("1", 0));

        assertEquals(66, UiThemeHelper.parseMajorVersion("66.0.3359.158"));
        assertEquals(119, UiThemeHelper.parseMajorVersion("119"));
        assertEquals(-1, UiThemeHelper.parseMajorVersion(""));
        assertEquals(-1, UiThemeHelper.parseMajorVersion(null));
        assertEquals(-1, UiThemeHelper.parseMajorVersion("abc.1"));
    }

    @Test
    public void formatsSystemInfoSummaryWithWebViewHint() {
        assertEquals(
                "Android 9 (armeabi-v7a) · WebView 133.0.6943.138",
                UiThemeHelper.formatSystemInfoSummary("9", "armeabi-v7a", "133.0.6943.138"));
        assertEquals(
                "Android 10 (arm64-v8a) · WebView 90.0.4430.210",
                UiThemeHelper.formatSystemInfoSummary("10", "arm64-v8a", "90.0.4430.210"));
        assertEquals(
                "Android 9 (armeabi-v7a) · WebView 66.0.3359.158（建议升级至 ≥90）",
                UiThemeHelper.formatSystemInfoSummary("9", "armeabi-v7a", "66.0.3359.158"));
        assertEquals(
                "Android 9 (armeabi-v7a) · WebView 89.0.4389.105（建议升级至 ≥90）",
                UiThemeHelper.formatSystemInfoSummary("9", "armeabi-v7a", "89.0.4389.105"));
        assertEquals(
                "Android 9 (armeabi-v7a) · WebView custom",
                UiThemeHelper.formatSystemInfoSummary("9", "armeabi-v7a", "custom"));
        assertEquals(
                "Android 9 (armeabi-v7a)",
                UiThemeHelper.formatSystemInfoSummary("9", "armeabi-v7a", null));
        assertEquals(
                "Android unknown (unknown)",
                UiThemeHelper.formatSystemInfoSummary(null, "", ""));
    }
}
