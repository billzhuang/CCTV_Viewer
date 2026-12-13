package com.eanyatonic.cctvViewer;

/**
 * Pure state machine that detects expired HLS tokens, frozen video frames,
 * unexpected pauses, and CDN 401/403/410 auth errors, deciding when to
 * soft-resume or reload the live stream with exponential cooldown backoff.
 */
public final class PlaybackWatchdog {

    public enum Action {
        NONE,
        TRY_PLAY,
        RELOAD_STREAM
    }

    static final long STALL_TIMEOUT_MS = 20_000L;
    static final long HEALTHY_RESET_MS = 30_000L;
    static final long AUTH_ERROR_WINDOW_MS = 30_000L;
    static final int AUTH_ERROR_THRESHOLD = 2;
    static final int FALLBACK_AFTER_RECOVERIES = 2;
    static final long MIN_RENEW_INTERVAL_SEC = 300L;
    static final long MAX_RENEW_INTERVAL_SEC = 86_400L;
    static final long RENEW_LEAD_TIME_SEC = 120L;
    static final long SILENT_RENEW_SUPPRESS_MAX_MS = 15_000L;
    private static final long[] COOLDOWNS_MS = {5_000L, 15_000L, 30_000L, 60_000L};

    private double lastMediaTimeSec = -1.0;
    private long lastProgressWallMs = 0L;
    private long healthySinceWallMs = 0L;
    private long lastRecoveryWallMs = 0L;
    private int consecutiveRecoveries = 0;
    private int recentAuthErrors = 0;
    private long firstAuthErrorWallMs = 0L;
    private boolean userPaused = false;
    private boolean streamStarted = false;
    private boolean silentRenewing = false;
    private long silentRenewStartedWallMs = 0L;

    /**
     * Validates a server-provided stream token renewal interval (e.g. Yangshipin
     * {@code vkey_renew_interval}) against sane bounds and returns the proactive renewal
     * delay in milliseconds ({@link #RENEW_LEAD_TIME_SEC} seconds before expiry), or
     * {@code -1L} when missing/out-of-bounds so callers rely on reactive HTTP-403 recovery.
     */
    public static long computeProactiveRenewDelayMs(long renewIntervalSec) {
        if (renewIntervalSec < MIN_RENEW_INTERVAL_SEC || renewIntervalSec > MAX_RENEW_INTERVAL_SEC) {
            return -1L;
        }
        return (renewIntervalSec - RENEW_LEAD_TIME_SEC) * 1000L;
    }

    public void onChannelLoadStarted(long nowMs) {
        lastMediaTimeSec = -1.0;
        lastProgressWallMs = nowMs;
        healthySinceWallMs = 0L;
        recentAuthErrors = 0;
        firstAuthErrorWallMs = 0L;
        userPaused = false;
        streamStarted = false;
        silentRenewing = false;
        silentRenewStartedWallMs = 0L;
    }

    public void onSilentRenewStarted(long nowMs) {
        silentRenewing = true;
        silentRenewStartedWallMs = nowMs;
        recentAuthErrors = 0;
        firstAuthErrorWallMs = 0L;
    }

    public void onSilentRenewSucceeded(long nowMs) {
        silentRenewing = false;
        silentRenewStartedWallMs = 0L;
        lastMediaTimeSec = -1.0;
        recentAuthErrors = 0;
        firstAuthErrorWallMs = 0L;
        recordProgress(nowMs);
    }

    public Action onSilentRenewFailed(long nowMs) {
        silentRenewing = false;
        silentRenewStartedWallMs = 0L;
        if (userPaused) {
            return Action.NONE;
        }
        return triggerReloadIfAllowed(nowMs);
    }

    public boolean isSilentRenewing(long nowMs) {
        if (!silentRenewing) {
            return false;
        }
        if (nowMs - silentRenewStartedWallMs >= SILENT_RENEW_SUPPRESS_MAX_MS) {
            silentRenewing = false;
            silentRenewStartedWallMs = 0L;
            return false;
        }
        return true;
    }

    public void onManualChannelChange(long nowMs) {
        consecutiveRecoveries = 0;
        lastRecoveryWallMs = 0L;
        onChannelLoadStarted(nowMs);
    }

    public boolean shouldFallbackToAlternate(boolean hasFallback) {
        return hasFallback && consecutiveRecoveries >= FALLBACK_AFTER_RECOVERIES;
    }

    public void onFallbackActivated(long nowMs) {
        consecutiveRecoveries = 0;
        lastRecoveryWallMs = 0L;
        onChannelLoadStarted(nowMs);
    }

    public void setUserPaused(boolean paused, long nowMs) {
        this.userPaused = paused;
        if (!paused) {
            lastProgressWallMs = nowMs;
        }
    }

    public boolean isUserPaused() {
        return userPaused;
    }

    public int getConsecutiveRecoveries() {
        return consecutiveRecoveries;
    }

    public void recordProgress(long nowMs) {
        streamStarted = true;
        lastProgressWallMs = nowMs;
        if (healthySinceWallMs == 0L) {
            healthySinceWallMs = nowMs;
        } else if (nowMs - healthySinceWallMs >= HEALTHY_RESET_MS) {
            consecutiveRecoveries = 0;
        }
    }

    /**
     * Evaluates periodic playback telemetry from HTML5 {@code <video>} or native player.
     */
    public Action onHeartbeat(double mediaTimeSec, boolean paused, boolean ended, boolean hasError, long nowMs) {
        if (isSilentRenewing(nowMs)) {
            return Action.NONE;
        }
        if (userPaused && !hasError && !ended) {
            lastProgressWallMs = nowMs;
            return Action.NONE;
        }
        if (hasError || ended) {
            return triggerReloadIfAllowed(nowMs);
        }
        if (mediaTimeSec > 0.0) {
            if (lastMediaTimeSec < 0.0 || mediaTimeSec > lastMediaTimeSec + 0.05) {
                lastMediaTimeSec = mediaTimeSec;
                recordProgress(nowMs);
                return Action.NONE;
            }
            // Re-baseline after SPA hot-switch or MSE live-edge timeline reset (e.g. 883s -> 4s)
            // without resetting lastProgressWallMs, so the next beat must advance to prove health.
            if (mediaTimeSec < lastMediaTimeSec - 1.0) {
                lastMediaTimeSec = mediaTimeSec;
            }
        }
        if (lastProgressWallMs == 0L) {
            lastProgressWallMs = nowMs;
        }
        long stalledMs = nowMs - lastProgressWallMs;
        if (stalledMs >= STALL_TIMEOUT_MS) {
            return triggerReloadIfAllowed(nowMs);
        }
        if (paused && streamStarted && stalledMs >= 5_000L) {
            return Action.TRY_PLAY;
        }
        return Action.NONE;
    }

    /**
     * Called when WebView reports an HTTP error on a playlist or media segment (e.g. 401/403/410 token expiry).
     */
    public Action onHttpError(int statusCode, String url, long nowMs) {
        if (isSilentRenewing(nowMs)) {
            return Action.NONE;
        }
        if (statusCode != 401 && statusCode != 403 && statusCode != 410) {
            return Action.NONE;
        }
        if (!isLiveStreamUrl(url)) {
            return Action.NONE;
        }
        if (firstAuthErrorWallMs == 0L || nowMs - firstAuthErrorWallMs > AUTH_ERROR_WINDOW_MS) {
            firstAuthErrorWallMs = nowMs;
            recentAuthErrors = 1;
        } else {
            recentAuthErrors++;
        }
        if (recentAuthErrors >= AUTH_ERROR_THRESHOLD) {
            recentAuthErrors = 0;
            firstAuthErrorWallMs = 0L;
            return triggerReloadIfAllowed(nowMs);
        }
        return Action.NONE;
    }

    /**
     * Native-side wall-clock check in case the page or JS timer completely froze without sending heartbeats.
     */
    public Action onSilentCheck(long nowMs) {
        if (userPaused || isSilentRenewing(nowMs)) {
            return Action.NONE;
        }
        if (lastProgressWallMs == 0L) {
            lastProgressWallMs = nowMs;
            return Action.NONE;
        }
        if (nowMs - lastProgressWallMs >= STALL_TIMEOUT_MS * 2L) {
            return triggerReloadIfAllowed(nowMs);
        }
        return Action.NONE;
    }

    public Action onExplicitStall(long nowMs) {
        if (userPaused || isSilentRenewing(nowMs)) {
            return Action.NONE;
        }
        return triggerReloadIfAllowed(nowMs);
    }

    private Action triggerReloadIfAllowed(long nowMs) {
        long cooldown = currentCooldownMs();
        if (lastRecoveryWallMs > 0L && nowMs - lastRecoveryWallMs < cooldown) {
            return Action.NONE;
        }
        lastRecoveryWallMs = nowMs;
        consecutiveRecoveries++;
        healthySinceWallMs = 0L;
        lastProgressWallMs = nowMs;
        return Action.RELOAD_STREAM;
    }

    long currentCooldownMs() {
        int idx = Math.min(consecutiveRecoveries, COOLDOWNS_MS.length - 1);
        return COOLDOWNS_MS[Math.max(0, idx)];
    }

    static boolean isLiveStreamUrl(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String path = StreamSniffer.stripQuery(url.toLowerCase(java.util.Locale.US));
        return path.endsWith(".m3u8")
                || path.endsWith(".ts")
                || path.endsWith(".m4s")
                || path.endsWith(".aac")
                || path.endsWith(".flv");
    }
}
