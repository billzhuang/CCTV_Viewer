package com.eanyatonic.cctvViewer;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecUtil;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.video.VideoSize;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Hardware-accelerated live HLS player backed by ExoPlayer + bare SurfaceView.
 * Used for clear unencrypted HLS streams with locked 1.0x native audio clock
 * (zero Sonic pitch-shift resampling on Sony BRAVIA).
 */
final class NativeLivePlayer {

    private static final String TAG = "NativeLivePlayer";
    private static final long FIRST_FRAME_TIMEOUT_MS = 8000L;

    interface Callback {
        void onFirstFrameRendered(int generation);
        void onPlaybackFailed(int generation, boolean hadFirstFrame, String reason);
    }

    interface PlayerFactory {
        ExoPlayer create(Context appContext);
    }

    private final Context appContext;
    private final FrameLayout container;
    private final SurfaceView surfaceView;
    private final Callback callback;
    private final PlayerFactory playerFactory;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ExoPlayer player;
    private final AtomicLong decodedFrames = new AtomicLong(0);
    private final AtomicLong droppedFrames = new AtomicLong(0);
    private int activeGeneration = -1;
    private boolean firstFrameRendered = false;
    private boolean active = false;
    private int videoWidth = 16;
    private int videoHeight = 9;
    private float pixelAspect = 1f;
    private int scaleMode = VideoScaler.SCALE_FIT;

    private final Runnable firstFrameWatchdog;
    private final Runnable statsLogger = new Runnable() {
        @Override
        public void run() {
            if (!active || player == null) {
                return;
            }
            Log.i(TAG, "Stats gen=" + activeGeneration
                    + " state=" + player.getPlaybackState()
                    + " frames=" + decodedFrames.get()
                    + " dropped=" + droppedFrames.get()
                    + " posMs=" + player.getCurrentPosition());
            mainHandler.postDelayed(this, 5000L);
        }
    };

    NativeLivePlayer(Context context, FrameLayout container, SurfaceView surfaceView, Callback callback) {
        this(context, container, surfaceView, callback, NativeLivePlayer::buildDefaultExoPlayer);
    }

    NativeLivePlayer(Context context, FrameLayout container, SurfaceView surfaceView,
            Callback callback, PlayerFactory playerFactory) {
        this.appContext = context.getApplicationContext();
        this.container = container;
        this.surfaceView = surfaceView;
        this.callback = callback;
        this.playerFactory = playerFactory;
        this.firstFrameWatchdog = () -> {
            if (active && !firstFrameRendered) {
                Log.w(TAG, "First frame watchdog expired for gen=" + activeGeneration);
                int gen = activeGeneration;
                stop(true);
                callback.onPlaybackFailed(gen, false, "first-frame timeout");
            }
        };
        container.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                applySurfaceAspectRatio();
            }
        });
    }

    static List<MediaCodecInfo> filterDecoders(String mimeType, String hardware, List<MediaCodecInfo> list) {
        if ("video/avc".equals(mimeType) && hardware != null && hardware.contains("ranchu")) {
            List<MediaCodecInfo> sw = new ArrayList<>();
            for (MediaCodecInfo info : list) {
                if (info.name.startsWith("c2.android.") || info.name.startsWith("OMX.google.")) {
                    sw.add(info);
                }
            }
            if (!sw.isEmpty()) {
                return sw;
            }
        }
        return list;
    }

    static ExoPlayer buildDefaultExoPlayer(Context appContext) {
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(5_000, 20_000, 1_500, 2_500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();

        DefaultTrackSelector trackSelector = new DefaultTrackSelector(appContext);
        trackSelector.setParameters(trackSelector.buildUponParameters()
                .setForceHighestSupportedBitrate(true)
                .build());

        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(appContext)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector((mimeType, requiresSecureDecoder, requiresTunnelingDecoder) ->
                        filterDecoders(mimeType, Build.HARDWARE,
                                MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)));

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();

        return new ExoPlayer.Builder(appContext, renderersFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttributes, true)
                .setWakeMode(C.WAKE_MODE_NONE)
                .build();
    }

    private void ensurePlayer() {
        if (player != null) {
            return;
        }
        player = playerFactory.create(appContext);

        player.setSkipSilenceEnabled(false);
        player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
        player.setVideoSurfaceView(surfaceView);
        player.setVideoFrameMetadataListener((pts, rel, fmt, mf) -> decodedFrames.incrementAndGet());
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onVideoDecoderInitialized(@NonNull EventTime eventTime,
                    @NonNull String decoderName, long initializedTimestampMs, long initializationDurationMs) {
                Log.i(TAG, "VideoDecoder: " + decoderName + " initMs=" + initializationDurationMs);
            }

            @Override
            public void onDroppedVideoFrames(@NonNull EventTime eventTime, int droppedCount, long elapsedMs) {
                droppedFrames.addAndGet(droppedCount);
            }
        });
        player.addListener(new Player.Listener() {
            @Override
            public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width;
                    videoHeight = videoSize.height;
                    pixelAspect = videoSize.pixelWidthHeightRatio > 0f
                            ? videoSize.pixelWidthHeightRatio : 1f;
                    applySurfaceAspectRatio();
                }
            }

            @Override
            public void onRenderedFirstFrame() {
                if (!active) {
                    return;
                }
                mainHandler.removeCallbacks(firstFrameWatchdog);
                if (!firstFrameRendered) {
                    firstFrameRendered = true;
                    Log.i(TAG, "First hardware frame rendered gen=" + activeGeneration
                            + " (" + videoWidth + "x" + videoHeight + ")");
                    callback.onFirstFrameRendered(activeGeneration);
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (!active) {
                    return;
                }
                mainHandler.removeCallbacks(firstFrameWatchdog);
                int gen = activeGeneration;
                boolean hadFrame = firstFrameRendered;
                String msg = error.getErrorCodeName() + ": " + error.getMessage();
                Log.w(TAG, "Playback error gen=" + gen + " hadFrame=" + hadFrame + " -> " + msg);
                stop(!hadFrame);
                callback.onPlaybackFailed(gen, hadFrame, msg);
            }
        });
    }

    void play(String m3u8Url, Map<String, String> headers, int generation) {
        ensurePlayer();
        mainHandler.removeCallbacks(firstFrameWatchdog);
        mainHandler.removeCallbacks(statsLogger);

        activeGeneration = generation;
        firstFrameRendered = false;
        active = true;
        decodedFrames.set(0);
        droppedFrames.set(0);

        if (container.getVisibility() != View.VISIBLE) {
            container.setVisibility(View.VISIBLE);
        }
        if (surfaceView.getVisibility() != View.VISIBLE) {
            surfaceView.setVisibility(View.VISIBLE);
        }

        String ua = headers != null && headers.containsKey("User-Agent")
                ? headers.get("User-Agent")
                : StreamSniffer.DESKTOP_UA;

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(10_000)
                .setAllowCrossProtocolRedirects(true);
        if (headers != null && !headers.isEmpty()) {
            httpFactory.setDefaultRequestProperties(headers);
        }

        MediaItem mediaItem = new MediaItem.Builder()
                .setUri(Uri.parse(m3u8Url))
                .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                        .setMinPlaybackSpeed(1.0f)
                        .setMaxPlaybackSpeed(1.0f)
                        .build())
                .build();

        HlsMediaSource hlsSource = new HlsMediaSource.Factory(httpFactory)
                .setAllowChunklessPreparation(false)
                .createMediaSource(mediaItem);

        Log.i(TAG, "Starting native HLS gen=" + generation + " url=" + m3u8Url);
        player.stop();
        player.clearMediaItems();
        player.setMediaSource(hlsSource);
        player.setPlayWhenReady(true);
        player.prepare();

        mainHandler.postDelayed(firstFrameWatchdog, FIRST_FRAME_TIMEOUT_MS);
        mainHandler.postDelayed(statsLogger, 5000L);
    }

    void stop(boolean hideContainer) {
        mainHandler.removeCallbacks(firstFrameWatchdog);
        mainHandler.removeCallbacks(statsLogger);
        active = false;
        firstFrameRendered = false;
        if (player != null) {
            try {
                player.stop();
                player.clearMediaItems();
            } catch (Exception ignored) {
            }
        }
        if (hideContainer) {
            container.setVisibility(View.GONE);
        }
    }

    void pauseForBackground() {
        mainHandler.removeCallbacks(firstFrameWatchdog);
        mainHandler.removeCallbacks(statsLogger);
        if (player != null) {
            try {
                player.setPlayWhenReady(false);
                player.stop();
                player.clearMediaItems();
            } catch (Exception ignored) {
            }
        }
    }

    boolean isActive() {
        return active;
    }

    boolean togglePlayPause() {
        if (player == null || !active) {
            return false;
        }
        boolean nextPlay = !player.getPlayWhenReady();
        player.setPlayWhenReady(nextPlay);
        return nextPlay;
    }

    String cycleScaleMode() {
        scaleMode = VideoScaler.nextMode(scaleMode);
        applySurfaceAspectRatio();
        return VideoScaler.modeLabel(scaleMode);
    }

    private void applySurfaceAspectRatio() {
        int cw = container.getWidth();
        int ch = container.getHeight();
        if (cw <= 0 || ch <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        int[] sz = VideoScaler.computeSize(cw, ch, videoWidth, videoHeight, pixelAspect, scaleMode);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (lp == null || lp.width != sz[0] || lp.height != sz[1]) {
            lp = new FrameLayout.LayoutParams(sz[0], sz[1], Gravity.CENTER);
            surfaceView.setLayoutParams(lp);
        }
    }

    void release() {
        mainHandler.removeCallbacks(firstFrameWatchdog);
        mainHandler.removeCallbacks(statsLogger);
        active = false;
        firstFrameRendered = false;
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }
}
