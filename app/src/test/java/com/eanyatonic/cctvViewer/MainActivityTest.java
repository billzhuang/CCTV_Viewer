package com.eanyatonic.cctvViewer;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.net.http.SslError;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.ShadowWebView;

import java.util.concurrent.TimeUnit;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class MainActivityTest {

    private ExoPlayer mockPlayer;
    private EpgRepository fakeRepo;

    private static String buildEpgJson(String code, long nowSec) {
        return "{\"data\":{\"" + code + "\":{\"isLive\":\"新闻联播\",\"list\":["
                + "{\"title\":\"当前节目\",\"startTime\":" + (nowSec - 600)
                + ",\"endTime\":" + (nowSec + 600) + ",\"showTime\":\"10:00\"},"
                + "{\"title\":\"下档节目\",\"startTime\":" + (nowSec + 600)
                + ",\"endTime\":" + (nowSec + 1800) + ",\"showTime\":\"10:20\"}"
                + "]}}}";
    }

    @Before
    public void setUp() {
        mockPlayer = mock(ExoPlayer.class);
        when(mockPlayer.getPlayWhenReady()).thenReturn(true);
        long nowMs = System.currentTimeMillis();
        long nowSec = nowMs / 1000L;
        fakeRepo = new EpgRepository(
                (code, date) -> buildEpgJson(code, nowSec),
                Runnable::run,
                new EpgRepository.Dispatcher() {
                    @Override
                    public void post(Runnable r) {
                        r.run();
                    }

                    @Override
                    public void clear() {
                    }
                },
                () -> nowMs);
        MainActivity.testEpgRepositoryOverride = fakeRepo;
        MainActivity.testPlayerFactoryOverride = ctx -> mockPlayer;
    }

    @After
    public void tearDown() {
        MainActivity.testEpgRepositoryOverride = null;
        MainActivity.testPlayerFactoryOverride = null;
    }

    private void press(MainActivity activity, int keyCode) {
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    @Test
    public void handlesVolumeZappingNumericInputAndDoubleBackExit() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        MainActivity activity = controller.get();
        AtomicBoolean exited = new AtomicBoolean(false);
        activity.exitProcessAction = () -> exited.set(true);

        // Volume keys & left/right
        press(activity, KeyEvent.KEYCODE_VOLUME_UP);
        press(activity, KeyEvent.KEYCODE_VOLUME_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);

        // Direct channel zap UP / DOWN with 300ms debounce
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);

        // Simulate video ready via VideoBridge using monotonic loadGeneration token
        MainActivity.VideoBridge bridge = activity.new VideoBridge();
        bridge.onVideoReady("not-a-number");
        bridge.onVideoReady("999"); // stale generation ignored
        bridge.onHotSwitchFallback("bad");
        bridge.onHotSwitchFallback("999");
        int genBeforeFallback = activity.currentLoadGeneration();
        bridge.onHotSwitchFallback(String.valueOf(genBeforeFallback));
        ShadowLooper.idleMainLooper();
        // Old generation after fallback must be ignored
        bridge.onVideoReady(String.valueOf(genBeforeFallback));
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.loadingOverlay).getVisibility());
        // Current generation finishes channel load
        bridge.onVideoReady(String.valueOf(activity.currentLoadGeneration()));
        ShadowLooper.idleMainLooper();
        assertEquals(View.GONE, activity.findViewById(R.id.loadingOverlay).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.epgOverlay).getVisibility());

        // Numeric channel input ("2" -> CCTV-2, index 1)
        press(activity, KeyEvent.KEYCODE_2);
        TextView inputTv = activity.findViewById(R.id.inputTextView);
        assertEquals(View.VISIBLE, inputTv.getVisibility());
        assertEquals("换台：2", inputTv.getText().toString());
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS);
        assertEquals(View.INVISIBLE, inputTv.getVisibility());

        // Mark video ready on channel 1, then test BACK dismisses EPG overlay first
        bridge.onVideoReady(String.valueOf(activity.currentLoadGeneration()));
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.epgOverlay).getVisibility());
        press(activity, KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, activity.findViewById(R.id.epgOverlay).getVisibility());

        // First BACK -> toast, wait 2.1s -> resets; then two BACKs -> exit
        press(activity, KeyEvent.KEYCODE_BACK);
        assertEquals("再按一次返回键退出应用", ShadowToast.getTextOfLatestToast());
        assertFalse(exited.get());
        ShadowLooper.idleMainLooper(2100, TimeUnit.MILLISECONDS);

        press(activity, KeyEvent.KEYCODE_BACK);
        press(activity, KeyEvent.KEYCODE_BACK);
        assertTrue(exited.get());

        // Background stop + foreground resume + destroy
        controller.pause().stop().start().resume().pause().stop().destroy();
    }

    @Test
    public void navigatesDrawerChannelListsEpgDatesAndScheduleAndSettings() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        MainActivity activity = controller.get();

        // Open channel drawer via DPAD_CENTER
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        LinearLayout drawer = activity.findViewById(R.id.DrawerLayout);
        LinearLayout cctv = activity.findViewById(R.id.subMenuCCTV);
        LinearLayout local = activity.findViewById(R.id.subMenuLocal);
        LinearLayout dates = activity.findViewById(R.id.EpgDateList);
        LinearLayout schedule = activity.findViewById(R.id.EpgScheduleList);

        assertEquals(View.VISIBLE, drawer.getVisibility());
        assertTrue(cctv.hasFocus());

        // Navigate SubMenuCCTV up (wraps to 19), down (wraps to 0), down (1)
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);

        // Right -> EpgDateList: up/down dates, right -> EpgScheduleList
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(dates.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(schedule.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        // Back to date column -> back to CCTV channel column -> back to Drawer top level
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(dates.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(cctv.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(drawer.hasFocus());

        // Drawer top-level navigation: wrap UP (0->3), DOWN (3->0), DOWN (0->1 = Local), RIGHT -> Local list
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(local.hasFocus());

        // Local list: UP (wrap 0->20), DOWN (20->0), RIGHT -> Date -> BACK closes drawer
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_BACK);
        assertEquals(View.GONE, drawer.getVisibility());

        // Reopen, switch to local channel via CENTER
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // picks first local channel (idx 20)
        assertEquals(View.GONE, drawer.getVisibility());

        // Reopen while on local channel (idx 20) -> focuses Local directly;
        // then test Drawer -> UHD (2), CCTV (0), Menu (3), Settings (4)
        LinearLayout uhd = activity.findViewById(R.id.subMenuUhd);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(local.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN); // idx 2 (4K频道)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(uhd.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN); // wrap within 4K channels
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // select 4K channel (idx 42)
        assertEquals(View.GONE, drawer.getVisibility());

        // Reopen while on 4K channel -> focuses UHD directly, then switch back to CCTV
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(uhd.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_UP); // idx 1 (Local)
        press(activity, KeyEvent.KEYCODE_DPAD_UP); // idx 0 (CCTV)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(cctv.hasFocus());
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // select CCTV channel
        assertEquals(View.GONE, drawer.getVisibility());

        // Open drawer -> index 3 (网页菜单) -> launches menuOverlay
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN); // 1 (Local)
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN); // 2 (4K)
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN); // 3 (网页菜单)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.menuOverlay).getVisibility());
        press(activity, KeyEvent.KEYCODE_BACK);

        // Open drawer -> index 4 (设置) -> starts SettingsActivity
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_UP); // 0 -> 4 (设置)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        ShadowActivity shadowActivity = Shadows.shadowOf(activity);
        Intent started = shadowActivity.getNextStartedActivity();
        assertNotNull(started);
        assertEquals(SettingsActivity.class.getName(), started.getComponent().getClassName());

        // Disable direct channel change -> UP/DOWN opens drawer directly
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().putBoolean("direct_channel_change", false).apply();
        press(activity, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(View.VISIBLE, drawer.getVisibility());
        press(activity, KeyEvent.KEYCODE_BACK);
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(View.VISIBLE, drawer.getVisibility());
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_BACK);

        controller.destroy();
    }

    @Test
    public void exercisesMenuOverlayWebViewSniffingNativePlayerAndPreferences() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        MainActivity activity = controller.get();
        WebView wv = activity.findViewById(R.id.webView1);
        ShadowWebView shadowWv = Shadows.shadowOf(wv);
        WebViewClient wvc = shadowWv.getWebViewClient();
        WebChromeClient wcc = shadowWv.getWebChromeClient();

        // WebViewClient callbacks: SSL, page start/finish, telemetry block, WASM passthrough
        SslErrorHandler sslHandler = mock(SslErrorHandler.class);
        wvc.onReceivedSslError(wv, sslHandler, mock(SslError.class));
        verify(sslHandler).proceed();

        wvc.onPageStarted(wv, "about:blank", null);
        wvc.onPageStarted(wv, "https://www.yangshipin.cn/tv/home?pid=600001859", null);
        wvc.onPageFinished(wv, "about:blank");
        wvc.onPageFinished(wv, "https://www.yangshipin.cn/tv/home?pid=600001859");

        // Blocked telemetry returns 200 JSON
        WebResourceRequest telemetryReq = mock(WebResourceRequest.class);
        when(telemetryReq.getUrl()).thenReturn(Uri.parse("https://aatc-api.yangshipin.cn/kvcollect"));
        when(telemetryReq.getRequestHeaders()).thenReturn(Collections.singletonMap("Origin", "https://www.yangshipin.cn"));
        WebResourceResponse blocked = wvc.shouldInterceptRequest(wv, telemetryReq);
        assertNotNull(blocked);
        assertEquals(200, blocked.getStatusCode());

        // WASM-scrambled Yangshipin stream is NOT intercepted for raw ExoPlayer
        WebResourceRequest wasmReq = mock(WebResourceRequest.class);
        when(wasmReq.getUrl()).thenReturn(Uri.parse("https://hlsliveali-cdn.ysp.cctv.cn/abc/2024078203_web.m3u8"));
        assertNull(wvc.shouldInterceptRequest(wv, wasmReq));

        // WebChromeClient fullscreen custom view
        View customView = new View(activity);
        WebChromeClient.CustomViewCallback cb1 = mock(WebChromeClient.CustomViewCallback.class);
        WebChromeClient.CustomViewCallback cb2 = mock(WebChromeClient.CustomViewCallback.class);
        wcc.onShowCustomView(customView, cb1);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.fullscreenContainer).getVisibility());
        wcc.onShowCustomView(new View(activity), cb2);
        verify(cb2).onCustomViewHidden();
        wcc.onHideCustomView();
        assertEquals(View.GONE, activity.findViewById(R.id.fullscreenContainer).getVisibility());
        verify(cb1).onCustomViewHidden();

        // Bottom menu pills in WebView mode (YSP -> toggle source to CCTV -> refresh -> play -> fullscreen -> mute)
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // pill 0: switch source YSP -> CCTV
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT); // pill 1: refresh
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT); // pill 2: play/pause (CCTV simulateTouch)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT); // wraps 0 -> 4 (mute)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
        press(activity, KeyEvent.KEYCODE_DPAD_LEFT); // 4 -> 3 (fullscreen CCTV)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_BACK);

        // Switch source back to YSP and test YSP play & fullscreen pills
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // CCTV -> YSP
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT); // pill 2 (YSP toggle play)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT); // pill 3 (YSP fullscreen delayed 500ms)
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS);
        press(activity, KeyEvent.KEYCODE_BACK);

        // Now sniff a CLEAR unencrypted HLS stream -> switches to native ExoPlayer
        WebResourceRequest clearHlsReq = mock(WebResourceRequest.class);
        when(clearHlsReq.getUrl()).thenReturn(Uri.parse("https://live.example.com/clear/cctv1.m3u8"));
        when(clearHlsReq.getRequestHeaders()).thenReturn(Collections.emptyMap());
        WebResourceResponse intercepted = wvc.shouldInterceptRequest(wv, clearHlsReq);
        assertNotNull(intercepted);
        // Subsequent media segment after sniff is blocked from WebView
        WebResourceRequest segReq = mock(WebResourceRequest.class);
        when(segReq.getUrl()).thenReturn(Uri.parse("https://live.example.com/clear/seg1.ts"));
        assertNotNull(wvc.shouldInterceptRequest(wv, segReq));

        ShadowLooper.idleMainLooper();
        // Capture ExoPlayer listener and fire first frame rendered
        ArgumentCaptor<Player.Listener> cap = ArgumentCaptor.forClass(Player.Listener.class);
        verify(mockPlayer, atLeastOnce()).addListener(cap.capture());
        Player.Listener playerListener = cap.getValue();
        playerListener.onRenderedFirstFrame();
        assertEquals(View.GONE, activity.findViewById(R.id.loadingOverlay).getVisibility());

        // Menu pills while native player is active: play/pause (2), scale mode (3), refresh (1)
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // native togglePlayPause
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // native cycleScaleMode
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // native refresh

        // Trigger native playback failure -> fallback to WebView
        wvc.shouldInterceptRequest(wv, clearHlsReq);
        ShadowLooper.idleMainLooper();
        playerListener.onPlayerError(new PlaybackException("err", null, PlaybackException.ERROR_CODE_UNSPECIFIED));

        // Live preference changes (text_size, theme_color, native_player)
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().putString("text_size", "2").apply();
        prefs.edit().putString("theme_color", "#FFFF9800").apply();
        prefs.edit().putBoolean("native_player", false).apply();

        // Overlay rendering states: null -> skeleton, fallbackCurrent, upcoming, isLive, empty
        activity.renderOverlay(null, 0);
        EpgRepository.ChannelEpg withFallback = new EpgRepository.ChannelEpg();
        EpgRepository.Program fb = new EpgRepository.Program();
        fb.title = "昨夜节目";
        fb.showTime = "23:30";
        fb.end = 1700000000L;
        withFallback.fallbackCurrent = fb;
        activity.renderOverlay(withFallback, 0);

        EpgRepository.ChannelEpg withUpcoming = new EpgRepository.ChannelEpg();
        EpgRepository.Program up = new EpgRepository.Program();
        up.title = "即将节目";
        up.showTime = "12:00";
        up.start = System.currentTimeMillis() / 1000L + 3600;
        up.end = up.start + 1800;
        withUpcoming.programs.add(up);
        activity.renderOverlay(withUpcoming, 0);

        EpgRepository.ChannelEpg withIsLive = new EpgRepository.ChannelEpg();
        withIsLive.isLive = "特别直播";
        activity.renderOverlay(withIsLive, 0);

        activity.renderOverlay(new EpgRepository.ChannelEpg(), 0);

        // Also exercise default EpgRepository production constructor + shutdown under Robolectric Looper
        EpgRepository defaultRepo = new EpgRepository();
        defaultRepo.fetch(-1, "20261212", res -> { });
        ShadowLooper.idleMainLooper();
        defaultRepo.shutdown();

        // Exercise watchdog heartbeat, explicit stall, automatic Yangshipin -> CCTV fallback, HTTP 403 & error
        MainActivity.VideoBridge bridge = activity.new VideoBridge();
        bridge.onPlaybackHeartbeat("bad", 1.0, false, false, false);
        bridge.onPlaybackHeartbeat(String.valueOf(activity.currentLoadGeneration()), 5.0, false, false, false);
        bridge.onStreamStalled("bad", "error");
        assertEquals(StreamSource.YANGSHIPIN, activity.activeSource(0));
        // 1st failure -> reloads Yangshipin (increments loadGeneration)
        bridge.onStreamStalled(String.valueOf(activity.currentLoadGeneration()), "ended");
        ShadowLooper.idleMainLooper();
        assertEquals("直播流已过期，正在自动刷新…", ShadowToast.getTextOfLatestToast());
        assertEquals(StreamSource.YANGSHIPIN, activity.activeSource(0));

        // 2nd failure after cooldown -> automatically falls back from Yangshipin to CCTV.com
        ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS);
        bridge.onStreamStalled(String.valueOf(activity.currentLoadGeneration()), "error");
        ShadowLooper.idleMainLooper();
        assertEquals(StreamSource.CCTV, activity.activeSource(0));
        assertEquals("央视频加载异常，已自动切换至央视网", ShadowToast.getTextOfLatestToast());

        activity.applyWatchdogAction(PlaybackWatchdog.Action.TRY_PLAY, "paused");
        activity.applyWatchdogAction(PlaybackWatchdog.Action.NONE, "none");

        WebResourceRequest expiredReq = mock(WebResourceRequest.class);
        when(expiredReq.getUrl()).thenReturn(Uri.parse("https://hlsliveali-cdn.ysp.cctv.cn/abc/live.m3u8"));
        when(expiredReq.isForMainFrame()).thenReturn(true);
        WebResourceResponse forbidden = new WebResourceResponse(
                "text/plain", "utf-8", 403, "Forbidden", Collections.emptyMap(), null);
        wvc.onReceivedHttpError(wv, expiredReq, forbidden);
        wvc.onReceivedHttpError(wv, expiredReq, forbidden);
        android.webkit.WebResourceError mockWebErr = mock(android.webkit.WebResourceError.class);
        when(mockWebErr.getDescription()).thenReturn("ERR_TIMED_OUT");
        wvc.onReceivedError(wv, expiredReq, mockWebErr);
        ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS);

        controller.destroy();
    }

    @Test
    public void schedulesAndExecutesProactiveSilentRenewalWithGuardsAndFallback() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        MainActivity activity = controller.get();
        WebView wv = activity.findViewById(R.id.webView1);
        ShadowWebView shadowWv = Shadows.shadowOf(wv);
        WebViewClient wvc = shadowWv.getWebViewClient();
        WebChromeClient wcc = shadowWv.getWebChromeClient();
        MainActivity.VideoBridge bridge = activity.new VideoBridge();

        // Exercise progress callback early injection on Yangshipin
        wcc.onProgressChanged(wv, 5);
        wcc.onProgressChanged(wv, 30);

        // Invalid / stale / out-of-bounds intervals must not schedule
        int gen = activity.currentLoadGeneration();
        bridge.onStreamRenewInterval("not-a-number", 14_400L);
        bridge.onStreamRenewInterval(String.valueOf(gen + 99), 14_400L);
        bridge.onStreamRenewInterval(String.valueOf(gen), 0L);
        bridge.onStreamRenewInterval(String.valueOf(gen), 299L);
        bridge.onStreamRenewInterval(String.valueOf(gen), 86_401L);
        ShadowLooper.idleMainLooper();
        assertFalse(activity.hasPendingProactiveRenew());

        // Valid interval schedules proactive silent renewal, pauses timer on user pause,
        // and re-arms with remaining delay when user unpauses
        bridge.onStreamRenewInterval(String.valueOf(gen), 360L);
        ShadowLooper.idleMainLooper();
        assertTrue(activity.hasPendingProactiveRenew());

        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // user pause -> pauses timer
        assertFalse(activity.hasPendingProactiveRenew());
        // Interval reported while user-paused is ignored
        bridge.onStreamRenewInterval(String.valueOf(gen), 360L);
        ShadowLooper.idleMainLooper();
        assertFalse(activity.hasPendingProactiveRenew());
        // Unpause before deadline -> timer automatically re-armed
        ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(activity.hasPendingProactiveRenew());

        // Pause past deadline -> unpausing triggers silent renewal immediately
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // user pause
        assertFalse(activity.hasPendingProactiveRenew());
        ShadowLooper.idleMainLooper(240, TimeUnit.SECONDS);
        assertFalse(activity.isSilentRenewInProgress());
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // unpause past deadline -> immediate renew
        assertTrue(activity.isSilentRenewInProgress());
        bridge.onSilentRenewResult(String.valueOf(gen), true, "ok");
        ShadowLooper.idleMainLooper();
        assertFalse(activity.isSilentRenewInProgress());

        // Switching channel cancels scheduled renewal
        bridge.onStreamRenewInterval(String.valueOf(gen), 300L);
        ShadowLooper.idleMainLooper();
        assertTrue(activity.hasPendingProactiveRenew());
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(activity.hasPendingProactiveRenew());
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        gen = activity.currentLoadGeneration();

        // CCTV.com source does not need proactive renewal and ignores renew intervals
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // switch YSP -> CCTV
        assertEquals(StreamSource.CCTV, activity.activeSource(1));
        bridge.onStreamRenewInterval(String.valueOf(activity.currentLoadGeneration()), 14_400L);
        ShadowLooper.idleMainLooper();
        assertFalse(activity.hasPendingProactiveRenew());

        // Switch back to Yangshipin
        press(activity, KeyEvent.KEYCODE_MENU);
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER); // CCTV -> YSP
        assertEquals(StreamSource.YANGSHIPIN, activity.activeSource(1));
        gen = activity.currentLoadGeneration();

        // Happy path: proactive renewal fires 120s before expiry, suppresses alarms, completes silently
        ShadowToast.reset();
        bridge.onStreamRenewInterval(String.valueOf(gen), 300L);
        ShadowLooper.idleMainLooper();
        assertTrue(activity.hasPendingProactiveRenew());

        // Simulate healthy playback advancing across 180s until proactive renewal fires
        double mediaTime = 1.0;
        for (int sec = 0; sec < 180; sec += 10) {
            bridge.onPlaybackHeartbeat(String.valueOf(gen), mediaTime, false, false, false);
            mediaTime += 10.0;
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
        }
        assertFalse(activity.hasPendingProactiveRenew());
        assertTrue(activity.isSilentRenewInProgress());

        // False stall & HTTP 403 alarms during renewal are suppressed
        bridge.onStreamStalled(String.valueOf(gen), "error");
        WebResourceRequest expiredReq = mock(WebResourceRequest.class);
        when(expiredReq.getUrl()).thenReturn(Uri.parse("https://hlsliveali-cdn.ysp.cctv.cn/abc/live.m3u8"));
        WebResourceResponse forbidden = new WebResourceResponse(
                "text/plain", "utf-8", 403, "Forbidden", Collections.emptyMap(), null);
        wvc.onReceivedHttpError(wv, expiredReq, forbidden);
        wvc.onReceivedHttpError(wv, expiredReq, forbidden);
        ShadowLooper.idleMainLooper();
        assertEquals(gen, activity.currentLoadGeneration());

        // Renewal completes in-place with zero toast and zero reload
        bridge.onSilentRenewResult("bad", true, "ok");
        bridge.onSilentRenewResult(String.valueOf(gen + 99), true, "ok");
        bridge.onSilentRenewResult(String.valueOf(gen), true, "ok");
        ShadowLooper.idleMainLooper();
        assertFalse(activity.isSilentRenewInProgress());
        assertEquals(gen, activity.currentLoadGeneration());
        assertNull(ShadowToast.getTextOfLatestToast());

        // Failure path: JS reports failure -> falls back to watchdog reload
        bridge.onStreamRenewInterval(String.valueOf(gen), 300L);
        ShadowLooper.idleMainLooper();
        for (int sec = 0; sec < 180; sec += 10) {
            bridge.onPlaybackHeartbeat(String.valueOf(gen), mediaTime, false, false, false);
            mediaTime += 10.0;
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
        }
        assertTrue(activity.isSilentRenewInProgress());
        bridge.onSilentRenewResult(String.valueOf(gen), false, "resume-timeout");
        ShadowLooper.idleMainLooper();
        assertTrue(activity.currentLoadGeneration() > gen);
        assertEquals("直播流已过期，正在自动刷新…", ShadowToast.getTextOfLatestToast());

        // Native timeout fallback when JS never calls back
        gen = activity.currentLoadGeneration();
        bridge.onStreamRenewInterval(String.valueOf(gen), 300L);
        ShadowLooper.idleMainLooper();
        for (int sec = 0; sec < 180; sec += 10) {
            bridge.onPlaybackHeartbeat(String.valueOf(gen), mediaTime, false, false, false);
            mediaTime += 10.0;
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
        }
        assertTrue(activity.isSilentRenewInProgress());
        ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
        assertTrue(activity.currentLoadGeneration() > gen);

        // Background stop cancels pending proactive renewal
        gen = activity.currentLoadGeneration();
        bridge.onStreamRenewInterval(String.valueOf(gen), 300L);
        ShadowLooper.idleMainLooper();
        assertTrue(activity.hasPendingProactiveRenew());
        controller.pause().stop();
        assertFalse(activity.hasPendingProactiveRenew());

        controller.destroy();
    }

    @Test
    public void cleansUpPendingZapsOverlaysNativePlayerAndWebViewAcrossStopStart() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        MainActivity activity = controller.get();
        WebView wv = activity.findViewById(R.id.webView1);
        ShadowWebView shadowWv = Shadows.shadowOf(wv);
        WebViewClient wvc = shadowWv.getWebViewClient();
        WebChromeClient wcc = shadowWv.getWebChromeClient();
        MainActivity.VideoBridge bridge = activity.new VideoBridge();

        // Queue a pending zap, numeric input, menu overlay, and custom fullscreen view right before onStop
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(activity.isSwitchPending());
        press(activity, KeyEvent.KEYCODE_2);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.inputTextView).getVisibility());
        press(activity, KeyEvent.KEYCODE_MENU);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.menuOverlay).getVisibility());
        WebChromeClient.CustomViewCallback fsCb = mock(WebChromeClient.CustomViewCallback.class);
        wcc.onShowCustomView(new View(activity), fsCb);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.fullscreenContainer).getVisibility());

        controller.pause().stop();
        int genAfterStop = activity.currentLoadGeneration();

        // Everything transient must be cleared synchronously on onStop
        assertFalse(activity.isSwitchPending());
        assertEquals(View.INVISIBLE, activity.findViewById(R.id.inputTextView).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.menuOverlay).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.fullscreenContainer).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.epgOverlay).getVisibility());
        assertEquals(View.GONE, wv.getVisibility());
        assertEquals("about:blank", shadowWv.getLastLoadedUrl());
        verify(fsCb).onCustomViewHidden();

        // WebView waits for about:blank commit before calling onPause()
        assertFalse(activity.isWebViewPaused());
        wvc.onPageFinished(wv, "about:blank");
        assertTrue(activity.isWebViewPaused());

        // Pending zap (180ms) and numeric input (1.8s) must NOT revive playback in background
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertEquals(genAfterStop, activity.currentLoadGeneration());
        assertEquals("about:blank", shadowWv.getLastLoadedUrl());

        // Returning to foreground resets cleanly and reloads a fresh stream
        controller.start().resume();
        assertFalse(activity.isWebViewPaused());
        assertFalse(activity.isSwitchPending());
        assertTrue(activity.currentLoadGeneration() > genAfterStop);
        assertTrue(shadowWv.getLastLoadedUrl().contains("yangshipin.cn"));
        bridge.onVideoReady(String.valueOf(activity.currentLoadGeneration()));
        ShadowLooper.idleMainLooper();
        assertEquals(View.GONE, activity.findViewById(R.id.loadingOverlay).getVisibility());

        // Open channel drawer and trigger fallback WebView pause timer (300ms) when onPageFinished does not fire
        press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.DrawerLayout).getVisibility());
        controller.pause().stop();
        assertEquals(View.GONE, activity.findViewById(R.id.DrawerLayout).getVisibility());
        assertFalse(activity.isWebViewPaused());
        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS);
        assertTrue(activity.isWebViewPaused());

        // Rapid stop -> start before 300ms fallback cancels pending pause cleanly
        controller.start().resume();
        assertFalse(activity.isWebViewPaused());
        controller.pause().stop();
        assertFalse(activity.isWebViewPaused());
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
        controller.start().resume();
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
        assertFalse(activity.isWebViewPaused());

        // Active native player is cleanly released on onStop
        WebResourceRequest clearHlsReq = mock(WebResourceRequest.class);
        when(clearHlsReq.getUrl()).thenReturn(Uri.parse("https://live.example.com/clear/test.m3u8"));
        when(clearHlsReq.getRequestHeaders()).thenReturn(Collections.emptyMap());
        assertNotNull(wvc.shouldInterceptRequest(wv, clearHlsReq));
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.nativePlayerContainer).getVisibility());
        controller.pause().stop();
        assertEquals(View.GONE, activity.findViewById(R.id.nativePlayerContainer).getVisibility());
        verify(mockPlayer, atLeastOnce()).release();

        controller.destroy();
    }
}
