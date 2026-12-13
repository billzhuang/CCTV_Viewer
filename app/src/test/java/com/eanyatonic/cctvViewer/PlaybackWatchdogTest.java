package com.eanyatonic.cctvViewer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaybackWatchdogTest {

    @Test
    public void detectsProgressStallsErrorsUserPauseAndCooldownBackoff() {
        PlaybackWatchdog wd = new PlaybackWatchdog();
        long t = 10_000L;
        wd.onManualChannelChange(t);
        assertFalse(wd.isUserPaused());
        assertEquals(0, wd.getConsecutiveRecoveries());
        assertEquals(5_000L, wd.currentCooldownMs());

        // Normal advancing playback -> NONE
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(1.0, false, false, false, t + 1_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(6.0, false, false, false, t + 6_000L));

        // Unexpected pause for >= 5s -> TRY_PLAY
        assertEquals(PlaybackWatchdog.Action.TRY_PLAY, wd.onHeartbeat(6.0, true, false, false, t + 11_500L));

        // User-initiated pause -> never stalls or soft-plays
        wd.setUserPaused(true, t + 12_000L);
        assertTrue(wd.isUserPaused());
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(6.0, true, false, false, t + 50_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onSilentCheck(t + 100_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onExplicitStall(t + 100_000L));

        // User resumes -> stalled >= 20s triggers RELOAD_STREAM with escalating cooldown
        wd.setUserPaused(false, t + 100_000L);
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM,
                wd.onHeartbeat(6.0, false, false, false, t + 121_000L));
        assertEquals(1, wd.getConsecutiveRecoveries());
        assertEquals(15_000L, wd.currentCooldownMs());

        // Within 15s cooldown -> suppressed (NONE)
        assertEquals(PlaybackWatchdog.Action.NONE,
                wd.onHeartbeat(6.0, false, false, true, t + 125_000L));

        // After 15s cooldown -> ended triggers second RELOAD_STREAM -> fallback threshold reached
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM,
                wd.onHeartbeat(6.0, false, true, false, t + 140_000L));
        assertEquals(2, wd.getConsecutiveRecoveries());
        assertEquals(30_000L, wd.currentCooldownMs());
        assertTrue(wd.shouldFallbackToAlternate(true));
        assertFalse(wd.shouldFallbackToAlternate(false));

        // Activating fallback resets consecutive recovery count for the fallback source
        wd.onFallbackActivated(t + 140_000L);
        assertEquals(0, wd.getConsecutiveRecoveries());
        assertFalse(wd.shouldFallbackToAlternate(true));

        // Healthy playback for >= 30s also resets consecutiveRecoveries to 0
        wd.onHeartbeat(1.0, false, false, false, t + 145_000L);
        wd.onHeartbeat(32.0, false, false, false, t + 176_000L);
        assertEquals(0, wd.getConsecutiveRecoveries());
    }

    @Test
    public void detectsHttpAuthTokenExpiryAndSilentFreeze() {
        PlaybackWatchdog wd = new PlaybackWatchdog();
        long t = 1_000L;
        wd.onManualChannelChange(t);

        // Non-auth codes & non-stream URLs ignored
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(500, "https://cdn.x/a.m3u8", t + 100L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(403, "https://cdn.x/logo.png", t + 200L));
        assertFalse(PlaybackWatchdog.isLiveStreamUrl(null));
        assertFalse(PlaybackWatchdog.isLiveStreamUrl(""));
        assertTrue(PlaybackWatchdog.isLiveStreamUrl("https://cdn.x/live.m3u8?txTime=123"));
        assertTrue(PlaybackWatchdog.isLiveStreamUrl("https://cdn.x/seg.ts"));
        assertTrue(PlaybackWatchdog.isLiveStreamUrl("https://cdn.x/seg.m4s"));
        assertTrue(PlaybackWatchdog.isLiveStreamUrl("https://cdn.x/seg.aac"));
        assertTrue(PlaybackWatchdog.isLiveStreamUrl("https://cdn.x/live.flv"));

        // First 403 -> wait for second within 30s window
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(403, "https://cdn.x/live.m3u8", t + 1_000L));
        // Second 401 outside 30s window -> resets count to 1
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(401, "https://cdn.x/seg1.ts", t + 40_000L));
        // Second 410 within window -> RELOAD_STREAM
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM,
                wd.onHttpError(410, "https://cdn.x/seg2.ts", t + 45_000L));

        // Silent watchdog triggers after 2x STALL_TIMEOUT_MS without heartbeats
        PlaybackWatchdog silent = new PlaybackWatchdog();
        assertEquals(PlaybackWatchdog.Action.NONE, silent.onSilentCheck(1_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, silent.onSilentCheck(20_000L));
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM, silent.onSilentCheck(45_000L));

        // Explicit stall triggers reload when not paused
        PlaybackWatchdog exp = new PlaybackWatchdog();
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM, exp.onExplicitStall(50_000L));
    }

    @Test
    public void rebaselinesAfterTimelineResetWithoutMaskingRealStalls() {
        PlaybackWatchdog wd = new PlaybackWatchdog();
        long t = 10_000L;
        wd.onManualChannelChange(t);

        // Stale pre-switch or pre-reset media time (e.g. 883s from previous channel)
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(883.0, false, false, false, t + 1_000L));

        // New stream starts at 4.0s -> re-baselines lastMediaTimeSec without false stall
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(4.0, false, false, false, t + 6_000L));
        // Subsequent forward beats prove healthy playback well beyond STALL_TIMEOUT_MS
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(9.0, false, false, false, t + 11_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(14.0, false, false, false, t + 16_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(19.0, false, false, false, t + 21_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(24.0, false, false, false, t + 26_000L));
        assertEquals(0, wd.getConsecutiveRecoveries());

        // Repeated backward resets without forward progress must still time out after STALL_TIMEOUT_MS
        PlaybackWatchdog loop = new PlaybackWatchdog();
        loop.onManualChannelChange(t);
        assertEquals(PlaybackWatchdog.Action.NONE, loop.onHeartbeat(100.0, false, false, false, t + 1_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, loop.onHeartbeat(50.0, false, false, false, t + 6_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, loop.onHeartbeat(20.0, false, false, false, t + 11_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, loop.onHeartbeat(5.0, false, false, false, t + 16_000L));
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM, loop.onHeartbeat(1.0, false, false, false, t + 22_000L));
    }

    @Test
    public void validatesProactiveRenewIntervalAndSuppressesAlarmsDuringSilentRenewal() {
        // Out-of-bounds / invalid intervals must not schedule proactive renewal
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(-10L));
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(0L));
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(120L));
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(299L));
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(86_401L));
        assertEquals(-1L, PlaybackWatchdog.computeProactiveRenewDelayMs(Long.MAX_VALUE));

        // Valid intervals schedule 120s prior to expiry
        assertEquals(180_000L, PlaybackWatchdog.computeProactiveRenewDelayMs(300L));
        assertEquals(14_280_000L, PlaybackWatchdog.computeProactiveRenewDelayMs(14_400L));
        assertEquals(86_280_000L, PlaybackWatchdog.computeProactiveRenewDelayMs(86_400L));

        PlaybackWatchdog wd = new PlaybackWatchdog();
        long t = 50_000L;
        wd.onManualChannelChange(t);
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(120.0, false, false, false, t + 1_000L));
        assertFalse(wd.isSilentRenewing(t + 2_000L));

        // During silent renewal, heartbeat errors, HTTP 403s, silent checks, and explicit stalls are suppressed
        wd.onSilentRenewStarted(t + 2_000L);
        assertTrue(wd.isSilentRenewing(t + 3_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(0.0, true, true, true, t + 4_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(403, "https://cdn.x/a.m3u8", t + 4_100L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHttpError(403, "https://cdn.x/b.ts", t + 4_200L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onSilentCheck(t + 5_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onExplicitStall(t + 5_100L));
        assertEquals(0, wd.getConsecutiveRecoveries());

        // Successful renewal clears suppression and re-baselines media time cleanly
        wd.onSilentRenewSucceeded(t + 6_000L);
        assertFalse(wd.isSilentRenewing(t + 6_100L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(0.5, false, false, false, t + 7_000L));
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onHeartbeat(5.5, false, false, false, t + 12_000L));
        assertEquals(0, wd.getConsecutiveRecoveries());

        // Failed renewal falls back to RELOAD_STREAM (unless user-paused)
        wd.onSilentRenewStarted(t + 20_000L);
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM, wd.onSilentRenewFailed(t + 25_000L));
        assertFalse(wd.isSilentRenewing(t + 25_100L));
        assertEquals(1, wd.getConsecutiveRecoveries());

        wd.setUserPaused(true, t + 50_000L);
        wd.onSilentRenewStarted(t + 51_000L);
        assertEquals(PlaybackWatchdog.Action.NONE, wd.onSilentRenewFailed(t + 52_000L));

        // Suppression safety cap auto-expires after SILENT_RENEW_SUPPRESS_MAX_MS
        wd.onManualChannelChange(t + 60_000L);
        wd.onSilentRenewStarted(t + 61_000L);
        assertTrue(wd.isSilentRenewing(t + 70_000L));
        assertFalse(wd.isSilentRenewing(t + 76_000L));
        assertEquals(PlaybackWatchdog.Action.RELOAD_STREAM, wd.onExplicitStall(t + 76_500L));
    }
}
