package com.eanyatonic.cctvViewer;

import android.content.Context;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.video.VideoFrameMetadataListener;
import com.google.android.exoplayer2.video.VideoSize;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class NativeLivePlayerTest {

    @Test
    public void filterDecodersPrefersSoftwareOnRanchuEmulatorOnly() {
        MediaCodecInfo hw = MediaCodecInfo.newInstance("c2.goldfish.h264.decoder", "video/avc",
                "video/avc", null, false, false, false, false, false);
        MediaCodecInfo sw1 = MediaCodecInfo.newInstance("c2.android.avc.decoder", "video/avc",
                "video/avc", null, false, false, false, false, false);
        MediaCodecInfo sw2 = MediaCodecInfo.newInstance("OMX.google.h264.decoder", "video/avc",
                "video/avc", null, false, false, false, false, false);
        List<MediaCodecInfo> all = Arrays.asList(hw, sw1, sw2);

        // Ranchu + video/avc -> software decoders only
        List<MediaCodecInfo> filtered = NativeLivePlayer.filterDecoders("video/avc", "ranchu", all);
        assertEquals(2, filtered.size());
        assertEquals("c2.android.avc.decoder", filtered.get(0).name);
        assertEquals("OMX.google.h264.decoder", filtered.get(1).name);

        // Ranchu with no software decoder -> keeps original list
        List<MediaCodecInfo> onlyHw = Collections.singletonList(hw);
        assertSame(onlyHw, NativeLivePlayer.filterDecoders("video/avc", "ranchu", onlyHw));

        // Real hardware (MediaTek Sony TV) -> keeps original list
        assertSame(all, NativeLivePlayer.filterDecoders("video/avc", "mt5895", all));
        assertSame(all, NativeLivePlayer.filterDecoders("video/avc", null, all));

        // Audio MIME -> keeps original list
        assertSame(all, NativeLivePlayer.filterDecoders("audio/mp4a-latm", "ranchu", all));
    }

    @Test
    public void buildsDefaultExoPlayerAndReleasesCleanly() {
        Context base = RuntimeEnvironment.getApplication();
        Context safeCtx = new android.content.ContextWrapper(base) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public Object getSystemService(String name) {
                if (Context.WIFI_SERVICE.equals(name) || "media_metrics".equals(name)) {
                    return null;
                }
                return super.getSystemService(name);
            }
        };
        ExoPlayer realPlayer = NativeLivePlayer.buildDefaultExoPlayer(safeCtx);
        assertNotNull(realPlayer);
        realPlayer.release();
    }

    @Test
    public void fullPlaybackLifecycleListenersWatchdogScalingAndErrors() {
        Context ctx = RuntimeEnvironment.getApplication();
        FrameLayout container = new FrameLayout(ctx);
        SurfaceView surfaceView = new SurfaceView(ctx);
        container.addView(surfaceView);
        container.layout(0, 0, 1920, 1080);

        ExoPlayer mockPlayer = mock(ExoPlayer.class);
        when(mockPlayer.getPlayWhenReady()).thenReturn(true);
        when(mockPlayer.getPlaybackState()).thenReturn(Player.STATE_READY);
        when(mockPlayer.getCurrentPosition()).thenReturn(1234L);

        AtomicInteger firstFrameGen = new AtomicInteger(-1);
        AtomicInteger failedGen = new AtomicInteger(-1);
        AtomicBoolean failedHadFrame = new AtomicBoolean(false);
        AtomicReference<String> failedReason = new AtomicReference<>();

        NativeLivePlayer.Callback cb = new NativeLivePlayer.Callback() {
            @Override
            public void onFirstFrameRendered(int generation) {
                firstFrameGen.set(generation);
            }

            @Override
            public void onPlaybackFailed(int generation, boolean hadFirstFrame, String reason) {
                failedGen.set(generation);
                failedHadFrame.set(hadFirstFrame);
                failedReason.set(reason);
            }
        };

        NativeLivePlayer nlp = new NativeLivePlayer(ctx, container, surfaceView, cb, appCtx -> mockPlayer);
        assertFalse(nlp.isActive());
        assertFalse(nlp.togglePlayPause());

        container.setVisibility(View.GONE);
        surfaceView.setVisibility(View.GONE);

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "TestUA/1.0");
        headers.put("Referer", "https://example.com/");
        nlp.play("https://live.example.com/ch1.m3u8", headers, 7);

        assertTrue(nlp.isActive());
        assertEquals(View.VISIBLE, container.getVisibility());
        assertEquals(View.VISIBLE, surfaceView.getVisibility());
        verify(mockPlayer).prepare();

        // Capture Player.Listener, AnalyticsListener, and VideoFrameMetadataListener
        ArgumentCaptor<Player.Listener> listenerCaptor = ArgumentCaptor.forClass(Player.Listener.class);
        verify(mockPlayer).addListener(listenerCaptor.capture());
        Player.Listener listener = listenerCaptor.getValue();

        ArgumentCaptor<AnalyticsListener> analyticsCaptor = ArgumentCaptor.forClass(AnalyticsListener.class);
        verify(mockPlayer).addAnalyticsListener(analyticsCaptor.capture());
        AnalyticsListener analytics = analyticsCaptor.getValue();

        ArgumentCaptor<VideoFrameMetadataListener> metaCaptor =
                ArgumentCaptor.forClass(VideoFrameMetadataListener.class);
        verify(mockPlayer).setVideoFrameMetadataListener(metaCaptor.capture());
        metaCaptor.getValue().onVideoFrameAboutToBeRendered(0L, 0L, null, null);

        AnalyticsListener.EventTime et = mock(AnalyticsListener.EventTime.class);
        analytics.onVideoDecoderInitialized(et, "OMX.MTK.VIDEO.DECODER.AVC", 10L, 5L);
        analytics.onDroppedVideoFrames(et, 2, 100L);

        // Video size change + layout resize + scale cycling
        listener.onVideoSizeChanged(new VideoSize(1280, 720, 0, 1.0f));
        listener.onVideoSizeChanged(new VideoSize(0, 0, 0, 1.0f)); // ignored
        container.layout(0, 0, 1280, 720);
        assertEquals("画面比例：铺满", nlp.cycleScaleMode());
        assertEquals("画面比例：裁切全屏", nlp.cycleScaleMode());
        assertEquals("画面比例：原始比例", nlp.cycleScaleMode());

        // First frame rendered (and idempotent duplicate)
        listener.onRenderedFirstFrame();
        listener.onRenderedFirstFrame();
        assertEquals(7, firstFrameGen.get());

        // Advance 5s so statsLogger runs
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        verify(mockPlayer, atLeastOnce()).getPlaybackState();

        // Toggle play/pause
        assertFalse(nlp.togglePlayPause());
        verify(mockPlayer).setPlayWhenReady(false);

        // Error after first frame -> stop(false) + callback(hadFirstFrame=true)
        PlaybackException err = new PlaybackException(
                "boom", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED);
        listener.onPlayerError(err);
        assertFalse(nlp.isActive());
        assertEquals(7, failedGen.get());
        assertTrue(failedHadFrame.get());
        assertTrue(failedReason.get().contains("boom"));
        assertEquals(View.VISIBLE, container.getVisibility());

        // Listener guards when inactive
        listener.onRenderedFirstFrame();
        listener.onPlayerError(err);

        // Watchdog timeout when no first frame arrives (with null headers -> default UA)
        nlp.play("https://live.example.com/ch2.m3u8", null, 8);
        ShadowLooper.idleMainLooper(9, TimeUnit.SECONDS);
        assertFalse(nlp.isActive());
        assertEquals(8, failedGen.get());
        assertFalse(failedHadFrame.get());
        assertEquals("first-frame timeout", failedReason.get());
        assertEquals(View.GONE, container.getVisibility());

        // pauseForBackground resets active state, hides container, and releases ExoPlayer;
        // subsequent play lazily recreates the player cleanly.
        nlp.play("https://live.example.com/ch3.m3u8", Collections.emptyMap(), 9);
        assertTrue(nlp.isActive());
        assertEquals(View.VISIBLE, container.getVisibility());
        nlp.pauseForBackground();
        assertFalse(nlp.isActive());
        assertEquals(View.GONE, container.getVisibility());
        verify(mockPlayer).release();

        // stop, pauseForBackground, and release handle exceptions gracefully
        nlp.play("https://live.example.com/ch4.m3u8", Collections.emptyMap(), 10);
        doThrow(new RuntimeException("stop err")).when(mockPlayer).stop();
        nlp.stop(true);
        assertFalse(nlp.isActive());
        doThrow(new RuntimeException("release err")).when(mockPlayer).release();
        nlp.pauseForBackground();
        assertFalse(nlp.isActive());
        doNothing().when(mockPlayer).stop();
        nlp.play("https://live.example.com/ch5.m3u8", Collections.emptyMap(), 11);
        nlp.release();
        assertFalse(nlp.isActive());
    }
}
