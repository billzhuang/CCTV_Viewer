package com.billzhuang.telly;

/**
 * Pure UI scaling, color parsing, and numeric input helpers for TV screens.
 */
public final class UiThemeHelper {

    public static final int DEFAULT_ACCENT_COLOR = 0xFF5DA9E9;
    public static final int RECOMMENDED_WEBVIEW_MAJOR = 90;

    private UiThemeHelper() {
    }

    public static int mapTextSizeOption(String option) {
        if (option == null) {
            return 22;
        }
        switch (option) {
            case "0":
                return 18;
            case "2":
                return 25;
            case "3":
                return 30;
            default:
                return 22;
        }
    }

    public static float computeUiScale(int widthPx, int heightPx) {
        int shortEdge = Math.min(widthPx, heightPx);
        return shortEdge > 0 ? shortEdge / 1080f : 1f;
    }

    public static int computeMinimumWebScale(int widthPx, int heightPx) {
        if (widthPx <= 0 || heightPx <= 0) {
            return 100;
        }
        double scale = Math.min((double) widthPx / 1920.0, (double) heightPx / 1080.0) * 100.0;
        return (int) Math.round(scale);
    }

    /**
     * Parses #RRGGBB or #AARRGGBB hex strings without requiring Android Color runtime.
     */
    public static int parseHexColor(String hex, int fallback) {
        if (hex == null || !hex.startsWith("#")) {
            return fallback;
        }
        String raw = hex.substring(1);
        try {
            if (raw.length() == 6) {
                return (int) (0xFF000000L | Long.parseLong(raw, 16));
            }
            if (raw.length() == 8) {
                return (int) Long.parseLong(raw, 16);
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    /**
     * Parses 1-based user digit input ("1".."41") into 0-based channel index, or -1 if invalid.
     */
    public static int parseChannelNumber(String digits, int channelCount) {
        if (digits == null || digits.isEmpty() || channelCount <= 0) {
            return -1;
        }
        try {
            int num = Integer.parseInt(digits);
            if (num >= 1 && num <= channelCount) {
                return num - 1;
            }
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    /**
     * Parses leading major version number from strings like "66.0.3359.158", or -1 if invalid.
     */
    public static int parseMajorVersion(String versionName) {
        if (versionName == null || versionName.isEmpty()) {
            return -1;
        }
        int dot = versionName.indexOf('.');
        String major = dot >= 0 ? versionName.substring(0, dot) : versionName;
        try {
            return Integer.parseInt(major.trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /**
     * Formats the Settings "System Info" summary with Android version, ABI, and system WebView version,
     * appending an upgrade hint when the system WebView is older than {@link #RECOMMENDED_WEBVIEW_MAJOR}.
     */
    public static String formatSystemInfoSummary(String androidRelease, String abi, String webViewVersion) {
        String base = "Android " + (androidRelease != null ? androidRelease : "unknown")
                + " (" + (abi != null && !abi.isEmpty() ? abi : "unknown") + ")";
        if (webViewVersion == null || webViewVersion.isEmpty()) {
            return base;
        }
        int major = parseMajorVersion(webViewVersion);
        String suffix = (major > 0 && major < RECOMMENDED_WEBVIEW_MAJOR)
                ? "（建议升级至 ≥" + RECOMMENDED_WEBVIEW_MAJOR + "）"
                : "";
        return base + " · WebView " + webViewVersion + suffix;
    }
}
