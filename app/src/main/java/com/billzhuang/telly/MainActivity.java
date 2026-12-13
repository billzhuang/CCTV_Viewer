package com.billzhuang.telly;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.AudioManager;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.preference.PreferenceManager;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";

    private AudioManager audioManager;

    private WebView webView1; // 轻量嗅探 & 兜底系统 WebView（无 X5）
    private boolean webViewPaused = false;
    private boolean pendingWebViewPause = false;
    private static final long WEBVIEW_PAUSE_FALLBACK_MS = 300L;
    private String lastBuiltDateKey = "";

    private int currentLiveIndex;

    private static final String PREF_NAME = "MyPreferences";
    private static final String PREF_KEY_LIVE_INDEX = "currentLiveIndex";

    private boolean doubleBackToExitPressedOnce = false;
    private final Runnable resetDoubleBackRunnable = () -> doubleBackToExitPressedOnce = false;

    private StringBuilder digitBuffer = new StringBuilder(); // 用于缓存按下的数字键
    private static final long DIGIT_TIMEOUT = 1800; // 超时时间（毫秒）
    private final Runnable numericInputRunnable = this::handleNumericInput;

    private TextView inputTextView; // 用于显示正在输入的数字的 TextView

    // 初始化透明的View
    private View loadingOverlay;

    // 频道显示view（EPG 浮层）
    private LinearLayout epgOverlay;
    private TextView overlayChannelNum;
    private TextView overlayChannelText;
    private TextView overlaySourceBadge;
    private TextView overlayNowText;
    private ProgressBar overlayProgress;
    private TextView overlayRemainText;
    private TextView overlayNextText;

    // EPG 节目单数据层与抽屉右侧视图
    private EpgRepository epgRepo;
    private ScrollView EpgDateScroll;
    private LinearLayout EpgDateList;
    private ScrollView EpgScheduleScroll;
    private LinearLayout EpgScheduleList;

    private int epgChannelIndex = 0;       // 右侧 EPG 正在展示的频道
    private int epgDateOffset = 0;         // 日期列选中的相对天数偏移
    private int epgDateSelectedIndex = 0;  // 日期列焦点行
    private int epgScheduleSelectedIndex = 0;
    private boolean overlaySkeletonShowing = false;
    private static final int EPG_DAY_PAST = 6;   // 日期列范围：今天-6 .. 明天+1
    private static final int EPG_DAY_COUNT = 8;

    // 在 MainActivity 中添加一个 Handler
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideOverlayRunnable = () -> epgOverlay.setVisibility(View.GONE);
    private final PlaybackWatchdog playbackWatchdog = new PlaybackWatchdog();
    private static final long SILENT_WATCHDOG_INTERVAL_MS = 15_000L;
    private static final long SILENT_RENEW_NATIVE_TIMEOUT_MS = 12_000L;
    private Runnable proactiveRenewRunnable;
    private Runnable silentRenewTimeoutRunnable;
    private long proactiveRenewDeadlineMs = 0L;
    private int proactiveRenewGen = -1;
    private final Runnable silentWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (activityDestroyed || pausedInBackground) {
                return;
            }
            if (nativeLivePlayer == null || !nativeLivePlayer.isActive()) {
                PlaybackWatchdog.Action action = playbackWatchdog.onSilentCheck(SystemClock.elapsedRealtime());
                applyWatchdogAction(action, "silent-watchdog");
            }
            handler.postDelayed(this, SILENT_WATCHDOG_INTERVAL_MS);
        }
    };
    private boolean switchPending = false;
    private int webView1Index = -1;
    private boolean activityDestroyed = false;
    private boolean pausedInBackground = false;
    private final Runnable pendingWebViewPauseRunnable = () -> completePendingWebViewPause(webView1);
    private final Runnable pendingLoadRunnable = () -> {
        if (activityDestroyed || pausedInBackground) {
            switchPending = false;
            return;
        }
        switchPending = false;
        loadLiveUrl();
    };
    private SharedPreferences defaultPrefs;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    private boolean isMenuOverlayVisible = false;
    private boolean isDrawerOverlayVisible = false;

    private LinearLayout menuOverlay;
    private LinearLayout DrawerLayout;
    private LinearLayout DrawerLayoutDetailed;
    private LinearLayout SubMenuCCTV;
    private LinearLayout SubMenuLocal;
    private LinearLayout SubMenuUhd;
    private LinearLayout[] categorySubMenus;
    private View[] categoryScrolls;
    private TextView CoreText;

    private static final int MENU_PILL_SOURCE = 0;
    private static final int MENU_PILL_REFRESH = 1;
    private static final int MENU_PILL_PLAY = 2;
    private static final int MENU_PILL_FULLSCREEN = 3;
    private static final int MENU_PILL_MUTE = 4;

    private int menuOverlaySelectedIndex = 0;
    private int DrawerLayoutSelectedIndex = 0;
    private final int[] categorySelectedIndex = new int[ChannelCatalog.Category.values().length];

    // 可自定义设置项
    private int TEXT_SIZE = 22;
    private float uiScale = 1f; // 屏幕短边/1080，用于把字号换算成 px
    private float textScale = 1f; // 全局字体缩放（TEXT_SIZE / 22）
    private int accentColor = 0xFF5DA9E9; // 主题强调色（焦点/进度条等）
    private int activeCategory = 0; // 当前展开的一级类别：0 央视 / 1 地方 / 2 4K
    private boolean videoMuted = false;
    private Boolean enableDirectChannelChange = false;
    private volatile boolean enableNativePlayer = true;
    private NativeLivePlayer nativeLivePlayer;
    private FrameLayout fullscreenContainer;
    private View customFullscreenView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private final AtomicBoolean sniffedForGeneration = new AtomicBoolean(false);
    private volatile boolean skipNativeForCurrentLoad = false;
    private volatile String currentPageUrl = "";
    private StreamSource activeFallbackSource;
    private int nativeRefreshRetries = 0;
    private boolean legacyChromiumMse = false;
    private String webCoreLabel = "系统 WebView";
    private ScriptDiskCache scriptDiskCache;
    Runnable exitProcessAction = () -> System.exit(0);

    static EpgRepository testEpgRepositoryOverride = null;
    static NativeLivePlayer.PlayerFactory testPlayerFactoryOverride = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        // 以 1080p 短边为基准计算缩放，字号用 px 而非 sp，避免高密度屏（4K/手机）字体过大
        DisplayMetrics uiMetrics = getResources().getDisplayMetrics();
        uiScale = UiThemeHelper.computeUiScale(uiMetrics.widthPixels, uiMetrics.heightPixels);

        // 加载设置（缓存 SharedPreferences 引用，避免频繁查表）
        defaultPrefs = PreferenceManager.getDefaultSharedPreferences(this);

        // 读取字体大小
        TEXT_SIZE = UiThemeHelper.mapTextSizeOption(defaultPrefs.getString("text_size", "1"));
        textScale = TEXT_SIZE / 22f;

        // 读取直接频道切换设置
        enableDirectChannelChange = defaultPrefs.getBoolean("direct_channel_change", true);

        // 读取主题色
        accentColor = UiThemeHelper.parseHexColor(
                defaultPrefs.getString("theme_color", "#FF5DA9E9"),
                UiThemeHelper.DEFAULT_ACCENT_COLOR);

        // 读取原生播放器加速设置（零 X5、单轻量系统 WebView）
        enableNativePlayer = defaultPrefs.getBoolean("native_player", true);

        // 获取 AudioManager 实例
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        // 初始化原生硬件播放器与全屏容器
        FrameLayout nativePlayerContainer = findViewById(R.id.nativePlayerContainer);
        SurfaceView nativeSurfaceView = findViewById(R.id.nativeSurfaceView);
        fullscreenContainer = findViewById(R.id.fullscreenContainer);
        nativeLivePlayer = testPlayerFactoryOverride != null
                ? new NativeLivePlayer(this, nativePlayerContainer, nativeSurfaceView,
                        createNativeCallback(), testPlayerFactoryOverride)
                : new NativeLivePlayer(this, nativePlayerContainer, nativeSurfaceView,
                        createNativeCallback());

        // 仅保留单个轻量系统 WebView 用于 1 秒嗅探（捕获流后立即冻结释放 CPU）
        webView1 = findViewById(R.id.webView1);

        // 初始化显示正在输入的数字的 TextView
        inputTextView = findViewById(R.id.inputTextView);
        setTvTextSize(inputTextView, 48);
        setTvTextSize((TextView) findViewById(R.id.loadingText), 36);

        // 初始化 loadingOverlay
        loadingOverlay = findViewById(R.id.loadingOverlay);

        // 初始化 EPG 浮层
        epgOverlay = findViewById(R.id.epgOverlay);
        overlayChannelNum = findViewById(R.id.overlayChannelNum);
        overlayChannelText = findViewById(R.id.overlayChannelText);
        overlaySourceBadge = findViewById(R.id.overlaySourceBadge);
        overlayNowText = findViewById(R.id.overlayNowText);
        overlayProgress = findViewById(R.id.overlayProgress);
        overlayRemainText = findViewById(R.id.overlayRemainText);
        overlayNextText = findViewById(R.id.overlayNextText);
        // 10-foot Android TV 底部信息卡固定宽度，视觉稳重无跳动
        epgOverlay.getLayoutParams().width = (int) (820 * uiScale);
        setTvTextSize(overlayChannelNum, 18);
        setTvTextSize(overlayChannelText, 24);
        setTvTextSize(overlaySourceBadge, 15);
        setTvTextSize(overlayNowText, 20);
        setTvTextSize(overlayRemainText, 15);
        setTvTextSize(overlayNextText, 17);
        applyProgressTint();
        // 当前节目单行限宽，过长横向滚动；下一节目单行截断
        overlayNowText.setSingleLine(true);
        overlayNowText.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        overlayNowText.setMarqueeRepeatLimit(-1);
        overlayNowText.setHorizontallyScrolling(true);
        overlayNowText.setSelected(true);
        overlayNowText.setMaxWidth((int) (740 * uiScale));
        overlayNextText.setSingleLine(true);
        overlayNextText.setEllipsize(TextUtils.TruncateAt.END);
        overlayNextText.setMaxWidth((int) (740 * uiScale));

        // 初始化 EPG 数据层与抽屉右侧视图
        epgRepo = testEpgRepositoryOverride != null ? testEpgRepositoryOverride : new EpgRepository();
        EpgDateScroll = findViewById(R.id.EpgDateScroll);
        EpgDateList = findViewById(R.id.EpgDateList);
        EpgScheduleScroll = findViewById(R.id.EpgScheduleScroll);
        EpgScheduleList = findViewById(R.id.EpgScheduleList);
        buildDateColumn();

        // 初始化 菜单
        menuOverlay = findViewById(R.id.menuOverlay);
        for (int i = 0; i < menuOverlay.getChildCount(); i++) {
            LinearLayout pill = (LinearLayout) menuOverlay.getChildAt(i);
            pill.setBackground(pillBackground());
            setTvTextSize((TextView) pill.getChildAt(1), 18);
        }

        // 初始化 DrawerLayout
        DrawerLayout = findViewById(R.id.DrawerLayout);

        // 初始化 DrawerLayoutDetailed
        DrawerLayoutDetailed = findViewById(R.id.DrawerLayoutDetailed);

        // 初始化各频道分类子菜单（央视 / 地方 / 4K）
        SubMenuCCTV = findViewById(R.id.subMenuCCTV);
        SubMenuLocal = findViewById(R.id.subMenuLocal);
        SubMenuUhd = findViewById(R.id.subMenuUhd);
        categorySubMenus = new LinearLayout[]{SubMenuCCTV, SubMenuLocal, SubMenuUhd};
        categoryScrolls = new View[]{
                findViewById(R.id.CCTVScroll),
                findViewById(R.id.LocalScroll),
                findViewById(R.id.UhdScroll)
        };

        // 初始化 CoreText
        CoreText = findViewById(R.id.CoreText);
        setTvTextSize(CoreText, 14);

        // 一级分类菜单（分类标题由 ChannelCatalog.Category 驱动 + 网页菜单 + 设置）
        ChannelCatalog.Category[] categories = ChannelCatalog.Category.values();
        String[] firstDrawer = new String[categories.length + 2];
        for (int i = 0; i < categories.length; i++) {
            firstDrawer[i] = categories[i].title;
        }
        firstDrawer[categories.length] = "网页菜单";
        firstDrawer[categories.length + 1] = "设置";

        // 动态生成中央台按钮和地方台按钮
        for (String channel : firstDrawer) {
            Button button = new Button(this);
            button.setText(channel);
            button.setTag(channel);
            // 创建 LayoutParams 并设置 margin
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            layoutParams.setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4));
            // 设置按钮属性
            button.setLayoutParams(layoutParams);
            button.setPadding(dpToPx(18), dpToPx(14), dpToPx(18), dpToPx(14));
            button.setTextColor(ContextCompat.getColor(this, R.color.tv_text_primary));
            button.setBackground(channelItemBackground());
            setTvTextSize(button, 22);
            DrawerLayout.addView(button);
        }

        // 频道列与节目表列同宽；抽屉总宽由内容撑开（wrap_content），符合 Android TV 多栏导视比例
        int channelColWidth = (int) (420 * uiScale);
        for (View scroll : categoryScrolls) {
            scroll.getLayoutParams().width = channelColWidth;
        }
        EpgScheduleScroll.getLayoutParams().width = channelColWidth;

        // 动态生成各分类频道项（来源统一由 ChannelCatalog 管理）
        for (ChannelCatalog.Channel ch : ChannelCatalog.all()) {
            categorySubMenus[ch.category.ordinal()].addView(buildChannelItem(ch.index + 1, ch.displayName));
        }

        // 读取系统 WebView 版本（完全移除 X5 内核；Chromium < 75 开启负 DTS 兼容补丁）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PackageInfo pkgInfo = WebView.getCurrentWebViewPackage();
            if (pkgInfo != null) {
                webCoreLabel = "系统 WebView " + pkgInfo.versionName;
                int major = UiThemeHelper.parseMajorVersion(pkgInfo.versionName);
                legacyChromiumMse = major > 0 && major < 75;
            }
        }
        CoreText.setText(enableNativePlayer ? "原生 ExoPlayer（硬件直出）" : webCoreLabel);

        scriptDiskCache = new ScriptDiskCache(getCacheDir());
        configureWebView(webView1);

        // 仅 debug 构建开启 WebView 远程调试
        enableWebViewDebuggingIfDebuggable();

        // 监听设置变化，实时生效（无需重启）
        prefListener = (prefs, key) -> {
            if ("text_size".equals(key)) {
                TEXT_SIZE = UiThemeHelper.mapTextSizeOption(prefs.getString("text_size", "1"));
                textScale = TEXT_SIZE / 22f;
                applyTextSizes();
            } else if ("direct_channel_change".equals(key)) {
                enableDirectChannelChange = prefs.getBoolean(key, true);
            } else if ("theme_color".equals(key)) {
                accentColor = UiThemeHelper.parseHexColor(
                        prefs.getString("theme_color", "#FF5DA9E9"),
                        UiThemeHelper.DEFAULT_ACCENT_COLOR);
                applyThemeColor();
            } else if ("native_player".equals(key)) {
                enableNativePlayer = prefs.getBoolean(key, true);
                if (!pausedInBackground && !activityDestroyed) {
                    loadLiveUrl();
                }
            }
        };
        defaultPrefs.registerOnSharedPreferenceChangeListener(prefListener);

        // 加载上次保存的位置并启动流健康看门狗
        loadLastLiveIndex();
        handler.postDelayed(silentWatchdogRunnable, SILENT_WATCHDOG_INTERVAL_MS);

    }

    NativeLivePlayer.Callback createNativeCallback() {
        return new NativeLivePlayer.Callback() {
            @Override
            public void onFirstFrameRendered(int generation) {
                if (activityDestroyed || switchPending || generation != loadGeneration.get()) {
                    return;
                }
                nativeRefreshRetries = 0;
                loadingOverlay.setVisibility(View.GONE);
                if (webView1 != null) {
                    webView1.setVisibility(View.GONE);
                }
                showEpgOverlay(currentLiveIndex);
            }

            @Override
            public void onPlaybackFailed(int generation, boolean hadFirstFrame, String reason) {
                if (activityDestroyed || switchPending || generation != loadGeneration.get()) {
                    return;
                }
                if (hadFirstFrame && nativeRefreshRetries < 2) {
                    nativeRefreshRetries++;
                    Log.i(TAG, "Re-sniffing stream attempt " + nativeRefreshRetries + ": " + reason);
                    loadLiveUrlInternal(false);
                } else {
                    Log.w(TAG, "Falling back to WebView for ch=" + currentLiveIndex + ": " + reason);
                    loadLiveUrlInternal(true);
                }
            }
        };
    }

    private void configureWebView(WebView view) {
        view.addJavascriptInterface(new VideoBridge(), "CctvBridge");

        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(false);
        settings.setBlockNetworkImage(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(StreamSniffer.DESKTOP_UA);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        view.setFocusable(false);
        view.resumeTimers();

        view.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedSslError(WebView webView, SslErrorHandler handler, SslError error) {
                handler.proceed();
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView wv, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    WebResourceResponse res = interceptRequest(wv, request.getUrl().toString(), request);
                    if (res != null) {
                        return res;
                    }
                }
                return null;
            }

            @Override
            public void onReceivedHttpError(WebView wv, WebResourceRequest request, WebResourceResponse errorResponse) {
                super.onReceivedHttpError(wv, request, errorResponse);
                if (request == null || request.getUrl() == null || errorResponse == null) {
                    return;
                }
                final int gen = loadGeneration.get();
                int code = errorResponse.getStatusCode();
                String reqUrl = request.getUrl().toString();
                PlaybackWatchdog.Action action =
                        playbackWatchdog.onHttpError(code, reqUrl, SystemClock.elapsedRealtime());
                if (action == PlaybackWatchdog.Action.RELOAD_STREAM) {
                    handler.post(() -> {
                        if (gen == loadGeneration.get()) {
                            applyWatchdogAction(action, "http-" + code);
                        }
                    });
                }
            }

            @Override
            public void onReceivedError(WebView wv, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(wv, request, error);
                if (request != null && request.isForMainFrame()) {
                    final int gen = loadGeneration.get();
                    PlaybackWatchdog.Action action =
                            playbackWatchdog.onExplicitStall(SystemClock.elapsedRealtime());
                    handler.post(() -> {
                        if (gen == loadGeneration.get()) {
                            applyWatchdogAction(action, "main-frame-error");
                        }
                    });
                }
            }

            @Override
            public void onPageStarted(WebView wv, String url, Bitmap favicon) {
                if (!Objects.equals(url, "about:blank")) {
                    final int gen = loadGeneration.get();
                    if (legacyChromiumMse) {
                        wv.evaluateJavascript(PageScripts.LEGACY_MSE_DTS_FIX_JS, value -> { });
                    }
                    wv.evaluateJavascript(PageScripts.genAssignment(gen), null);
                    if (url != null && url.contains("yangshipin.cn")) {
                        wv.evaluateJavascript(PageScripts.YSP_RENEW_OBSERVER_JS, value -> { });
                    }
                    wv.evaluateJavascript(PageScripts.PAGE_CLEANUP_JS, value -> { });
                }
                super.onPageStarted(wv, url, favicon);
            }

            @Override
            public void onPageFinished(WebView wv, String url) {
                if (Objects.equals(url, "about:blank")) {
                    completePendingWebViewPause(wv);
                    return;
                }
                if (enableNativePlayer && !skipNativeForCurrentLoad && sniffedForGeneration.get()) {
                    return;
                }
                final int gen = loadGeneration.get();
                if (legacyChromiumMse) {
                    wv.evaluateJavascript(PageScripts.LEGACY_MSE_DTS_FIX_JS, null);
                }
                wv.evaluateJavascript(PageScripts.genAssignment(gen), null);
                if (url != null && url.contains("yangshipin.cn")) {
                    wv.evaluateJavascript(PageScripts.YSP_RENEW_OBSERVER_JS, value -> { });
                }
                wv.evaluateJavascript(PageScripts.VIDEO_READY_JS, value -> { });
            }
        });

        view.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                super.onProgressChanged(view, newProgress);
                if (activityDestroyed || pausedInBackground || switchPending || newProgress < 10) {
                    return;
                }
                if (enableNativePlayer && !skipNativeForCurrentLoad && sniffedForGeneration.get()) {
                    return;
                }
                if (currentPageUrl.contains("yangshipin.cn")) {
                    final int gen = loadGeneration.get();
                    view.evaluateJavascript(PageScripts.genAssignment(gen), null);
                    view.evaluateJavascript(PageScripts.YSP_RENEW_OBSERVER_JS, null);
                }
            }

            @Override
            public void onShowCustomView(View customView, CustomViewCallback cb) {
                if (customFullscreenView != null) {
                    cb.onCustomViewHidden();
                    return;
                }
                customFullscreenView = customView;
                customViewCallback = cb;
                if (fullscreenContainer != null) {
                    fullscreenContainer.removeAllViews();
                    fullscreenContainer.addView(customView, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    fullscreenContainer.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onHideCustomView() {
                clearCustomFullscreenView();
            }
        });
    }

    private void clearCustomFullscreenView() {
        if (customFullscreenView != null) {
            if (fullscreenContainer != null) {
                fullscreenContainer.removeAllViews();
                fullscreenContainer.setVisibility(View.GONE);
            }
            customFullscreenView = null;
        }
        if (customViewCallback != null) {
            try {
                customViewCallback.onCustomViewHidden();
            } catch (Exception ignored) {
            }
            customViewCallback = null;
        }
    }

    WebResourceResponse interceptRequest(WebView view, String url, WebResourceRequest request) {
        if (url == null) {
            return null;
        }
        if (StreamSniffer.shouldBlock(url)) {
            return StreamSniffer.blockedResponseFor(url, request);
        }
        if (scriptDiskCache != null) {
            WebResourceResponse cachedScript = scriptDiskCache.intercept(url, request);
            if (cachedScript != null) {
                return cachedScript;
            }
        }
        if (enableNativePlayer && !skipNativeForCurrentLoad) {
            if (sniffedForGeneration.get() && StreamSniffer.isMediaSegment(url)) {
                return StreamSniffer.emptyResponse("video/mp2t");
            }
            if (StreamSniffer.isNativePlayableHls(url)) {
                final int gen = loadGeneration.get();
                if (sniffedForGeneration.compareAndSet(false, true)) {
                    String cookie = null;
                    try {
                        cookie = CookieManager.getInstance().getCookie(url);
                    } catch (Exception ignored) {
                    }
                    final Map<String, String> headers = StreamSniffer.buildHeaders(request, currentPageUrl, cookie);
                    Log.i(TAG, "Sniffed clear HLS gen=" + gen + " url=" + url);
                    handler.post(() -> startNativeFromSniff(view, url, headers, gen));
                    return StreamSniffer.emptyResponse("application/vnd.apple.mpegurl");
                }
            }
        }
        return null;
    }

    private void freezeSnifferWebView(WebView wv) {
        if (wv == null) {
            return;
        }
        handler.removeCallbacks(pendingWebViewPauseRunnable);
        try {
            if (!webViewPaused) {
                wv.evaluateJavascript(PageScripts.TEARDOWN_JS, null);
            }
            wv.stopLoading();
            wv.loadUrl("about:blank");
            wv.clearHistory();
            wv.clearCache(false);
            currentPageUrl = "";
            wv.setVisibility(View.GONE);
            if (!webViewPaused) {
                pendingWebViewPause = true;
                handler.postDelayed(pendingWebViewPauseRunnable, WEBVIEW_PAUSE_FALLBACK_MS);
            }
        } catch (Exception ignored) {
        }
    }

    private void completePendingWebViewPause(WebView wv) {
        handler.removeCallbacks(pendingWebViewPauseRunnable);
        if (!pendingWebViewPause || activityDestroyed || wv == null) {
            return;
        }
        pendingWebViewPause = false;
        try {
            wv.clearHistory();
            if (!webViewPaused) {
                wv.onPause();
                webViewPaused = true;
            }
        } catch (Exception ignored) {
        }
    }

    private void resumeSnifferWebView(WebView wv) {
        pendingWebViewPause = false;
        handler.removeCallbacks(pendingWebViewPauseRunnable);
        if (wv == null) {
            return;
        }
        try {
            wv.resumeTimers();
            if (webViewPaused) {
                wv.onResume();
                webViewPaused = false;
            }
        } catch (Exception ignored) {
        }
    }

    private void startNativeFromSniff(WebView snifferView, String m3u8Url, Map<String, String> headers, int gen) {
        if (activityDestroyed || switchPending || gen != loadGeneration.get()) {
            return;
        }
        // 立刻停掉、清空并冻结嗅探 WebView（onPause + pauseTimers），将 Chromium CPU 压到 ~0%
        cancelProactiveRenew();
        freezeSnifferWebView(snifferView);
        if (CoreText != null) {
            CoreText.setText("原生 ExoPlayer（硬件直出）");
        }
        nativeLivePlayer.play(m3u8Url, headers, gen);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI);
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI);
            } else if (menuOverlay.hasFocus()) {
                // menuOverlay具有焦点
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                    // 按下返回键
                    showMenuOverlay();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    int delta = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                    menuOverlaySelectedIndex = TvStyleHelper.wrapIndex(
                            menuOverlaySelectedIndex, delta, menuOverlay.getChildCount());
                    menuOverlay.getChildAt(menuOverlaySelectedIndex).requestFocus();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                        || event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                    // 中间键,执行按钮操作
                    switch (menuOverlaySelectedIndex) {
                        case MENU_PILL_REFRESH:
                            // 刷新页面 / 重新嗅探流（手动刷新同步清脚本缓存，重置代际与看门狗）
                            if (scriptDiskCache != null) {
                                scriptDiskCache.invalidateAll();
                            }
                            playbackWatchdog.onManualChannelChange(SystemClock.elapsedRealtime());
                            loadLiveUrlInternal(false, false);
                            showMenuOverlay();
                            break;
                        case MENU_PILL_PLAY:
                            // 播放 / 暂停（央视频与央视网统一通过 StreamSource 接口执行）
                            if (nativeLivePlayer != null && nativeLivePlayer.isActive()) {
                                boolean playing = nativeLivePlayer.togglePlayPause();
                                playbackWatchdog.setUserPaused(!playing, SystemClock.elapsedRealtime());
                                if (!playing) {
                                    cancelProactiveRenew();
                                }
                                Toast.makeText(this, playing ? "继续播放" : "已暂停", Toast.LENGTH_SHORT).show();
                            } else {
                                boolean nextPaused = !playbackWatchdog.isUserPaused();
                                playbackWatchdog.setUserPaused(nextPaused, SystemClock.elapsedRealtime());
                                if (nextPaused) {
                                    pauseProactiveRenewForUserPause();
                                } else {
                                    resumeProactiveRenewAfterUserUnpause();
                                }
                                getCurrentWebview().evaluateJavascript(
                                        activeSource(currentLiveIndex).togglePlayJs(), null);
                            }
                            showMenuOverlay();
                            break;
                        case MENU_PILL_FULLSCREEN:
                            // 切换全屏 / 原生画面比例（央视频与央视网统一通过 StreamSource 接口执行）
                            if (nativeLivePlayer != null && nativeLivePlayer.isActive()) {
                                Toast.makeText(this, nativeLivePlayer.cycleScaleMode(), Toast.LENGTH_SHORT).show();
                                showMenuOverlay();
                                break;
                            }
                            final String fsJs = activeSource(currentLiveIndex).fullscreenJs();
                            handler.postDelayed(() -> {
                                if (!activityDestroyed && getCurrentWebview() != null) {
                                    getCurrentWebview().evaluateJavascript(fsJs, null);
                                }
                            }, 200);
                            break;
                        case MENU_PILL_SOURCE:
                            // 切换播放源（央视频 / 央视网），按台记忆
                            toggleCurrentSource();
                            if (StreamSource.alternateFor(ChannelCatalog.get(currentLiveIndex),
                                    activeSource(currentLiveIndex)) != null) {
                                showMenuOverlay();
                            }
                            break;
                        case MENU_PILL_MUTE:
                            // 静音切换
                            toggleMute();
                            showMenuOverlay();
                            break;
                        default:
                            break;
                    }
                    return true;
                }
                return true;
            }
            int focusedCat = focusedCategorySubMenu();
            if (DrawerLayout.hasFocus() && focusedCat < 0 && !DrawerLayoutDetailed.hasFocus()) {
                // DrawerLayout具有焦点
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT
                        || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                    // 按下返回键
                    showChannelList();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                    int delta = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                    DrawerLayoutSelectedIndex = TvStyleHelper.wrapIndex(
                            DrawerLayoutSelectedIndex, delta, DrawerLayout.getChildCount());
                    DrawerLayout.getChildAt(DrawerLayoutSelectedIndex).requestFocus();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                        || event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    int catCount = ChannelCatalog.Category.values().length;
                    if (DrawerLayoutSelectedIndex < catCount) {
                        ChannelCatalog.Category cat = ChannelCatalog.Category.values()[DrawerLayoutSelectedIndex];
                        openCategoryColumn(cat);
                    } else if (DrawerLayoutSelectedIndex == catCount) {
                        // 网页菜单：拉起底部功能菜单
                        showChannelList();
                        showMenuOverlay();
                    } else if (DrawerLayoutSelectedIndex == catCount + 1) {
                        // 设置：直接进入设置界面
                        showChannelList();
                        startActivity(new Intent(this, SettingsActivity.class));
                    }
                    return true;
                }
            } else if (focusedCat >= 0) {
                ChannelCatalog.Category cat = ChannelCatalog.Category.values()[focusedCat];
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                    // 返回键直接关闭抽屉
                    showChannelList();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) {
                    DrawerLayout.getChildAt(DrawerLayoutSelectedIndex).requestFocus();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                    int delta = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                    int next = TvStyleHelper.wrapIndex(
                            categorySelectedIndex[focusedCat], delta, ChannelCatalog.categoryCount(cat));
                    categorySelectedIndex[focusedCat] = next;
                    categorySubMenus[focusedCat].getChildAt(next).requestFocus();
                    populateEpg(ChannelCatalog.globalIndex(cat, next));
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                        || event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                    // 确认键换台
                    currentLiveIndex = ChannelCatalog.globalIndex(cat, categorySelectedIndex[focusedCat]);
                    loadLiveUrl();
                    saveCurrentLiveIndex();
                    showChannelList();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    // 右键进入 EPG 日期列
                    enterDateColumn();
                    return true;
                }
            } else if (DrawerLayoutDetailed.hasFocus()) {
                return true;
            } else if (EpgDateList.hasFocus()) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                    showChannelList();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) {
                    focusChannelFromEpg();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
                        epgDateSelectedIndex = (epgDateSelectedIndex - 1 + EPG_DAY_COUNT) % EPG_DAY_COUNT;
                    } else {
                        epgDateSelectedIndex = (epgDateSelectedIndex + 1) % EPG_DAY_COUNT;
                    }
                    epgDateOffset = epgDateSelectedIndex - EPG_DAY_PAST;
                    EpgDateList.getChildAt(epgDateSelectedIndex).requestFocus();
                    refreshDateSelection();
                    populateEpg(epgChannelIndex);
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                        || event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                    enterScheduleColumn();
                    return true;
                }
                return true;
            } else if (EpgScheduleList.hasFocus()) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                    showChannelList();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) {
                    enterDateColumn();
                    return true;
                } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                    int count = EpgScheduleList.getChildCount();
                    if (count > 0) {
                        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
                            epgScheduleSelectedIndex = (epgScheduleSelectedIndex - 1 + count) % count;
                        } else {
                            epgScheduleSelectedIndex = (epgScheduleSelectedIndex + 1) % count;
                        }
                        View v = EpgScheduleList.getChildAt(epgScheduleSelectedIndex);
                        if (v != null) {
                            v.requestFocus();
                        }
                    }
                    return true;
                }
                return true;
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
                // 执行上一个直播地址的操作
                navigateToPreviousLive();
                return true; // 返回 true 表示事件已处理，不传递给 WebView
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                // 执行下一个直播地址的操作
                navigateToNextLive();
                return true; // 返回 true 表示事件已处理，不传递给 WebView
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER) {
                // 换台菜单（加载遮罩期间也可打开）
                showChannelList();
                return true; // 返回 true 表示事件已处理，不传递给 WebView
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_MENU || event.getKeyCode() == KeyEvent.KEYCODE_M) {
                // 显示菜单（加载遮罩期间也可打开）
                showMenuOverlay();

                return true; // 返回 true 表示事件已处理，不传递给 WebView
            } else if (event.getKeyCode() >= KeyEvent.KEYCODE_0 && event.getKeyCode() <= KeyEvent.KEYCODE_9) {
                int numericKey = event.getKeyCode() - KeyEvent.KEYCODE_0;

                // 将按下的数字键追加到缓冲区（加载遮罩期间也可随时直接数字换台）
                digitBuffer.append(numericKey);

                // 重置防抖计时器，避免连续输入多位数字时重复触发
                handler.removeCallbacks(numericInputRunnable);
                handler.postDelayed(numericInputRunnable, DIGIT_TIMEOUT);

                // 更新显示正在输入的数字的 TextView
                updateInputTextView();

                return true; // 事件已处理，不传递给 WebView
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) {
                // 观看时左右键调整音量（左减）
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI);
                return true;
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT) {
                // 右加
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI);
                return true;
            } else if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_B) {
                // 浮层显示时，返回键先关掉浮层
                if (epgOverlay.getVisibility() == View.VISIBLE) {
                    handler.removeCallbacks(hideOverlayRunnable);
                    epgOverlay.setVisibility(View.GONE);
                    return true;
                }
                if (doubleBackToExitPressedOnce) {
                    finish();
                    exitProcessAction.run();
                    return true;
                }

                this.doubleBackToExitPressedOnce = true;
                Toast.makeText(this, "再按一次返回键退出应用", Toast.LENGTH_SHORT).show();

                handler.removeCallbacks(resetDoubleBackRunnable);
                handler.postDelayed(resetDoubleBackRunnable, 2000);
                // 如果两秒内再次按返回键，则退出应用
            }
        }
        return true; // 不处理其余事件
    }

    // 显示底部菜单
    private void showMenuOverlay() {
        if (!isMenuOverlayVisible) {
            updateSourcePill();
            updateMutePill();
            menuOverlay.getChildAt(menuOverlaySelectedIndex).requestFocus();
            menuOverlay.setVisibility(View.VISIBLE);
            isMenuOverlayVisible = true;
        } else {
            menuOverlay.setVisibility(View.GONE);
            menuOverlaySelectedIndex = 0;
            isMenuOverlayVisible = false;
        }
    }

    // 频道选择列表
    private void showChannelList() {
        showChannelListDPAD(currentLiveIndex);
    }

    private int focusedCategorySubMenu() {
        for (int i = 0; i < categorySubMenus.length; i++) {
            if (categorySubMenus[i].hasFocus()) {
                return i;
            }
        }
        return -1;
    }

    private void setVisibleCategoryColumn(ChannelCatalog.Category cat) {
        int target = cat.ordinal();
        for (int i = 0; i < categorySubMenus.length; i++) {
            int vis = (i == target) ? View.VISIBLE : View.GONE;
            categorySubMenus[i].setVisibility(vis);
            categoryScrolls[i].setVisibility(vis);
        }
    }

    private void openCategoryColumn(ChannelCatalog.Category cat) {
        int ord = cat.ordinal();
        DrawerLayoutDetailed.setVisibility(View.VISIBLE);
        setVisibleCategoryColumn(cat);
        categorySubMenus[ord].getChildAt(categorySelectedIndex[ord]).requestFocus();
        activeCategory = ord;
        refreshTopSelection();
        refreshChannelSelection();
        setEpgColumnsVisible(true);
        populateEpg(ChannelCatalog.globalIndex(cat, categorySelectedIndex[ord]));
        fetchSubtitles();
    }

    private void showChannelListDPAD(int selectIndex) {
        // 显示频道抽屉
        if (!isDrawerOverlayVisible) {
            DrawerLayoutDetailed.setVisibility(View.VISIBLE);
            DrawerLayout.setVisibility(View.VISIBLE);
            isDrawerOverlayVisible = true;
            ChannelCatalog.Category cat = ChannelCatalog.categoryOf(selectIndex);
            int ord = cat.ordinal();
            int localPos = ChannelCatalog.indexInCategory(selectIndex);
            categorySelectedIndex[ord] = localPos;
            DrawerLayoutSelectedIndex = ord;
            buildDateColumn();
            openCategoryColumn(cat);
        } else {
            DrawerLayout.setVisibility(View.GONE);
            for (int i = 0; i < categorySubMenus.length; i++) {
                categorySubMenus[i].setVisibility(View.GONE);
                categoryScrolls[i].setVisibility(View.GONE);
            }
            DrawerLayoutDetailed.setVisibility(View.GONE);
            setEpgColumnsVisible(false);
            isDrawerOverlayVisible = false;
        }
    }

    // 频道项：编号+名称一行 + 当前节目副标题一行（过长横向滚动）
    private LinearLayout buildChannelItem(int number, String name) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setTag(name);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4));
        item.setLayoutParams(lp);
        item.setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12));
        item.setBackground(channelItemBackground());
        item.setFocusable(true);

        TextView nameView = new TextView(this);
        nameView.setText(String.format(Locale.US, "%02d  %s", number, name));
        nameView.setTextColor(ContextCompat.getColor(this, R.color.tv_text_primary));
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        setTvTextSize(nameView, 22);
        item.addView(nameView);

        TextView subView = new TextView(this);
        subView.setTextColor(ContextCompat.getColor(this, R.color.tv_text_secondary));
        setTvTextSize(subView, 17);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        subView.setMarqueeRepeatLimit(-1);
        subView.setHorizontallyScrolling(true);
        subView.setSelected(true);
        subView.setTag("subtitle");
        item.addView(subView);
        return item;
    }

    // 构建日期列（今天-6 .. 明天+1）；同一自然日内复用已有视图避免每次开抽屉重建
    private void buildDateColumn() {
        String todayKey = EpgRepository.dateKey(0);
        if (!todayKey.equals(lastBuiltDateKey) || EpgDateList.getChildCount() != EPG_DAY_COUNT) {
            lastBuiltDateKey = todayKey;
            EpgDateList.removeAllViews();
            for (int i = 0; i < EPG_DAY_COUNT; i++) {
                int offset = i - EPG_DAY_PAST;
                Button b = new Button(this);
                b.setText(EpgRepository.dateWeekLabel(offset) + "\n" + EpgRepository.dateMdLabel(offset));
                b.setTag(offset);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4));
                b.setLayoutParams(lp);
                b.setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12));
                b.setTextColor(ContextCompat.getColor(this, R.color.tv_text_primary));
                b.setBackground(channelItemBackground());
                setTvTextSize(b, 20);
                b.setFocusable(true);
                EpgDateList.addView(b);
            }
        }
        epgDateOffset = 0;
        epgDateSelectedIndex = EPG_DAY_PAST;
        refreshDateSelection();
    }

    // 按当前选中日期填充某频道的节目表
    private void populateEpg(final int channelIndex) {
        epgChannelIndex = channelIndex;
        final int offset = epgDateOffset;
        final String date = EpgRepository.dateKey(offset);
        renderSchedule(epgRepo.cached(channelIndex, date));
        epgRepo.fetch(channelIndex, date, epg -> {
            if (!activityDestroyed && epgChannelIndex == channelIndex && epgDateOffset == offset) {
                renderSchedule(epg);
            }
        });
    }

    private void renderSchedule(EpgRepository.ChannelEpg epg) {
        epgScheduleSelectedIndex = 0;
        if (epg == null || epg.programs.isEmpty()) {
            EpgScheduleList.removeAllViews();
            TextView empty = new TextView(this);
            empty.setText("暂无节目信息");
            empty.setTextColor(ContextCompat.getColor(this, R.color.tv_text_secondary));
            setTvTextSize(empty, 20);
            empty.setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16));
            empty.setFocusable(true);
            empty.setTag(-1);
            EpgScheduleList.addView(empty);
            return;
        }
        int n = epg.programs.size();
        int curIdx = EpgRepository.dateKey(0).equals(epg.date) ? epg.currentIndex() : -1;
        // 清掉上次的空态占位
        if (EpgScheduleList.getChildCount() > 0) {
            Object t0 = EpgScheduleList.getChildAt(0).getTag();
            if (t0 instanceof Integer && (Integer) t0 == -1) {
                EpgScheduleList.removeAllViews();
            }
        }
        for (int i = 0; i < n; i++) {
            EpgRepository.Program p = epg.programs.get(i);
            TextView row;
            if (i < EpgScheduleList.getChildCount()) {
                row = (TextView) EpgScheduleList.getChildAt(i); // 复用已有行
            } else {
                row = createScheduleRow();
                EpgScheduleList.addView(row);
            }
            row.setText(p.showTime + "  " + p.title);
            int kind = (i == curIdx) ? 1 : 0;
            Object tag = row.getTag();
            if (!(tag instanceof Integer) || (Integer) tag != kind) {
                row.setBackground(kind == 1 ? focusBackground(6, 0xE6000000) : channelItemBackground());
                row.setTag(kind);
            }
            row.setSelected(kind == 1 || row.hasFocus());
        }
        while (EpgScheduleList.getChildCount() > n) {
            EpgScheduleList.removeViewAt(EpgScheduleList.getChildCount() - 1);
        }
        if (curIdx >= 0) {
            epgScheduleSelectedIndex = curIdx;
        }
        final int scrollIdx = epgScheduleSelectedIndex;
        EpgScheduleScroll.post(() -> {
            View v = EpgScheduleList.getChildAt(scrollIdx);
            if (v != null) {
                EpgScheduleScroll.smoothScrollTo(0, v.getTop());
            }
        });
    }

    private TextView createScheduleRow() {
        TextView row = new TextView(this);
        setTvTextSize(row, 20);
        row.setTextColor(ContextCompat.getColor(this, R.color.tv_text_primary));
        row.setFocusable(true);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        row.setMarqueeRepeatLimit(-1);
        row.setHorizontallyScrolling(true);
        row.setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4));
        row.setLayoutParams(lp);
        row.setBackground(channelItemBackground());
        row.setTag(0);
        row.setOnFocusChangeListener((v, hasFocus) -> {
            Object t = v.getTag();
            boolean cur = t instanceof Integer && (Integer) t == 1;
            v.setSelected(hasFocus || cur);
        });
        return row;
    }

    // 为当前子菜单的所有频道拉取当前节目，作为按钮副标题（无当前则取前一天最后一个节目）
    private void fetchSubtitles() {
        final String today = EpgRepository.dateKey(0);
        final String yesterday = EpgRepository.dateKey(-1);
        ChannelCatalog.Category cat = ChannelCatalog.categoryOf(epgChannelIndex);
        int start = ChannelCatalog.categoryOffset(cat);
        int end = start + ChannelCatalog.categoryCount(cat);
        for (int i = start; i < end; i++) {
            final int idx = i;
            epgRepo.fetch(idx, today, epg -> {
                EpgRepository.Program cur = epg == null ? null : epg.current();
                if (cur != null && cur.title != null && !cur.title.isEmpty()) {
                    updateChannelSubtitle(idx, cur.title);
                    return;
                }
                final String live = epg == null ? null : epg.isLive;
                epgRepo.fetch(idx, yesterday, prev -> {
                    String title = null;
                    if (prev != null && !prev.programs.isEmpty()) {
                        title = prev.programs.get(prev.programs.size() - 1).title;
                    } else if (live != null && !live.isEmpty()) {
                        title = live;
                    }
                    if (title != null && !title.isEmpty()) {
                        updateChannelSubtitle(idx, title);
                    }
                });
            });
        }
    }

    private void updateChannelSubtitle(int globalIndex, String live) {
        if (live == null || live.isEmpty()) {
            return;
        }
        ChannelCatalog.Category cat = ChannelCatalog.categoryOf(globalIndex);
        LinearLayout item = (LinearLayout) categorySubMenus[cat.ordinal()]
                .getChildAt(ChannelCatalog.indexInCategory(globalIndex));
        if (item == null) {
            return;
        }
        TextView sub = (TextView) item.findViewWithTag("subtitle");
        if (sub != null) {
            sub.setText(live);
        }
    }

    private void enterDateColumn() {
        epgDateSelectedIndex = Math.max(0, Math.min(EPG_DAY_COUNT - 1, epgDateOffset + EPG_DAY_PAST));
        View v = EpgDateList.getChildAt(epgDateSelectedIndex);
        if (v != null) {
            v.requestFocus();
        }
    }

    private void enterScheduleColumn() {
        if (epgScheduleSelectedIndex < 0 || epgScheduleSelectedIndex >= EpgScheduleList.getChildCount()) {
            epgScheduleSelectedIndex = 0;
        }
        View v = EpgScheduleList.getChildAt(epgScheduleSelectedIndex);
        if (v != null) {
            v.requestFocus();
        }
    }

    private void focusChannelFromEpg() {
        int ord = ChannelCatalog.categoryOf(epgChannelIndex).ordinal();
        categorySubMenus[ord].getChildAt(categorySelectedIndex[ord]).requestFocus();
    }

    // 字号按屏幕高度换算成 px（1080p 基准），并乘全局字体缩放
    private void setTvTextSize(TextView tv, float base) {
        TvStyleHelper.setTvTextSize(tv, base, uiScale, textScale);
    }

    // 字体大小改变后，实时重设已创建的各个菜单/节目单文字
    private void applyTextSizes() {
        if (menuOverlay == null) {
            return;
        }
        for (int i = 0; i < DrawerLayout.getChildCount(); i++) {
            View v = DrawerLayout.getChildAt(i);
            if (v instanceof Button) {
                setTvTextSize((Button) v, 22);
            }
        }
        for (LinearLayout subMenu : categorySubMenus) {
            applyChannelColTextSize(subMenu);
        }
        for (int i = 0; i < EpgDateList.getChildCount(); i++) {
            setTvTextSize((TextView) EpgDateList.getChildAt(i), 22);
        }
        for (int i = 0; i < EpgScheduleList.getChildCount(); i++) {
            setTvTextSize((TextView) EpgScheduleList.getChildAt(i), 22);
        }
        for (int i = 0; i < menuOverlay.getChildCount(); i++) {
            LinearLayout pill = (LinearLayout) menuOverlay.getChildAt(i);
            pill.setBackground(pillBackground());
            setTvTextSize((TextView) pill.getChildAt(1), 18);
        }
        setTvTextSize(overlayChannelNum, 18);
        setTvTextSize(overlayChannelText, 24);
        setTvTextSize(overlaySourceBadge, 15);
        setTvTextSize(overlayNowText, 20);
        setTvTextSize(overlayRemainText, 15);
        setTvTextSize(overlayNextText, 17);
        setTvTextSize(CoreText, 14);
        setTvTextSize((TextView) findViewById(R.id.loadingText), 32);
        setTvTextSize(inputTextView, 44);
    }

    private int dpToPx(float dp) {
        return TvStyleHelper.dpToPx(getResources(), dp);
    }

    // Android TV 10-foot 焦点样式：聚焦=主题色实心+白边 / 选中=深底+主题色描边 / 默认=深灰卡片
    private Drawable focusBackground(int radiusDp, int normalColor) {
        return TvStyleHelper.focusCardDrawable(getResources(), radiusDp, normalColor, accentColor, true);
    }

    // 频道列：当前正在播放的频道标记为选中
    private void refreshChannelSelection() {
        ChannelCatalog.Category[] categories = ChannelCatalog.Category.values();
        for (int c = 0; c < categories.length; c++) {
            int offset = ChannelCatalog.categoryOffset(categories[c]);
            LinearLayout sub = categorySubMenus[c];
            for (int i = 0; i < sub.getChildCount(); i++) {
                sub.getChildAt(i).setSelected((i + offset) == currentLiveIndex);
            }
        }
    }

    // 一级菜单：当前展开的类别标记为选中
    private void refreshTopSelection() {
        int catCount = ChannelCatalog.Category.values().length;
        LinearLayout first = findViewById(R.id.DrawerLayout);
        for (int i = 0; i < first.getChildCount(); i++) {
            first.getChildAt(i).setSelected(i == activeCategory && i < catCount);
        }
    }

    private void refreshDateSelection() {
        for (int i = 0; i < EpgDateList.getChildCount(); i++) {
            EpgDateList.getChildAt(i).setSelected(i == epgDateSelectedIndex);
        }
    }

    private Drawable channelItemBackground() {
        return focusBackground(10, 0xFF1B202C);
    }

    private Drawable pillBackground() {
        return focusBackground(28, 0xFF1B202C);
    }

    private void applyProgressTint() {
        if (overlayProgress != null && overlayProgress.getProgressDrawable() != null) {
            Drawable pd = overlayProgress.getProgressDrawable().mutate();
            if (pd instanceof LayerDrawable) {
                Drawable prog = ((LayerDrawable) pd).findDrawableByLayerId(android.R.id.progress);
                if (prog != null) {
                    DrawableCompat.setTint(DrawableCompat.wrap(prog), accentColor);
                }
            } else {
                DrawableCompat.setTint(DrawableCompat.wrap(pd), accentColor);
            }
        }
        if (overlayChannelNum != null) {
            GradientDrawable badge = new GradientDrawable();
            badge.setCornerRadius(dpToPx(16));
            badge.setColor(accentColor);
            overlayChannelNum.setBackground(badge);
        }
    }

    private void applyChannelBackground(LinearLayout col) {
        for (int i = 0; i < col.getChildCount(); i++) {
            col.getChildAt(i).setBackground(channelItemBackground());
        }
    }

    // 主题色变更后，重设所有已创建控件的焦点背景与进度条颜色
    private void applyThemeColor() {
        for (int i = 0; i < DrawerLayout.getChildCount(); i++) {
            View v = DrawerLayout.getChildAt(i);
            if (v instanceof Button) {
                v.setBackground(channelItemBackground());
            }
        }
        for (LinearLayout subMenu : categorySubMenus) {
            applyChannelBackground(subMenu);
        }
        for (int i = 0; i < EpgDateList.getChildCount(); i++) {
            EpgDateList.getChildAt(i).setBackground(channelItemBackground());
        }
        if (menuOverlay != null) {
            for (int i = 0; i < menuOverlay.getChildCount(); i++) {
                menuOverlay.getChildAt(i).setBackground(pillBackground());
            }
        }
        applyProgressTint();
        // 清掉行标记，强制按新主题色重建节目表背景
        for (int i = 0; i < EpgScheduleList.getChildCount(); i++) {
            EpgScheduleList.getChildAt(i).setTag(null);
        }
        if (epgChannelIndex >= 0 && epgChannelIndex < ChannelCatalog.count()) {
            populateEpg(epgChannelIndex);
        }
    }

    private void applyChannelColTextSize(LinearLayout col) {
        for (int i = 0; i < col.getChildCount(); i++) {
            LinearLayout item = (LinearLayout) col.getChildAt(i);
            setTvTextSize((TextView) item.getChildAt(0), 22);
            setTvTextSize((TextView) item.getChildAt(1), 18);
        }
    }

    private void setEpgColumnsVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        EpgDateScroll.setVisibility(v);
        EpgScheduleScroll.setVisibility(v);
    }

    private void handleNumericInput() {
        if (activityDestroyed || pausedInBackground) {
            digitBuffer.setLength(0);
            if (inputTextView != null) {
                inputTextView.setVisibility(View.INVISIBLE);
            }
            return;
        }
        if (digitBuffer.length() > 0) {
            int parsed = UiThemeHelper.parseChannelNumber(digitBuffer.toString(), ChannelCatalog.count());
            if (parsed >= 0) {
                currentLiveIndex = parsed;
                loadLiveUrl();
                saveCurrentLiveIndex();
            }
            digitBuffer.setLength(0);
            inputTextView.setVisibility(View.INVISIBLE);
        }
    }

    private void updateInputTextView() {
        // 在 TextView 中显示当前正在输入的数字
        inputTextView.setVisibility(View.VISIBLE);
        inputTextView.setText("换台：" + digitBuffer.toString());
    }

    private void loadLastLiveIndex() {
        SharedPreferences preferences = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        currentLiveIndex = preferences.getInt(PREF_KEY_LIVE_INDEX, 0); // 默认值为0
        loadLiveUrl(); // 加载上次保存的位置的直播地址
    }

    private void saveCurrentLiveIndex() {
        SharedPreferences preferences = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = preferences.edit();
        editor.putInt(PREF_KEY_LIVE_INDEX, currentLiveIndex);
        editor.apply();
    }

    private WebView getCurrentWebview() {
        return webView1;
    }

    private void loadLiveUrl() {
        switchPending = false;
        handler.removeCallbacks(pendingLoadRunnable);
        nativeRefreshRetries = 0;
        activeFallbackSource = null;
        playbackWatchdog.onManualChannelChange(SystemClock.elapsedRealtime());
        loadLiveUrlInternal(false, true);
    }

    private void loadLiveUrlInternal(boolean forceWebView) {
        loadLiveUrlInternal(forceWebView, false);
    }

    private void loadLiveUrlInternal(boolean forceWebView, boolean allowHotSwitch) {
        if (activityDestroyed) {
            return;
        }
        ChannelCatalog.Channel ch = ChannelCatalog.get(currentLiveIndex);
        if (ch != null) {
            cancelProactiveRenew();
            playbackWatchdog.onChannelLoadStarted(SystemClock.elapsedRealtime());
            final int gen = loadGeneration.incrementAndGet();
            sniffedForGeneration.set(false);
            skipNativeForCurrentLoad = forceWebView;
            clearCustomFullscreenView();
            if (nativeLivePlayer != null) {
                nativeLivePlayer.stop(true);
            }

            StreamSource source = activeSource(currentLiveIndex);
            ((TextView) findViewById(R.id.loadingText))
                    .setText("正在切换到 " + ch.displayName + "（" + source.label() + "）");
            if (CoreText != null) {
                CoreText.setText(enableNativePlayer && !forceWebView ? "原生 ExoPlayer / 极速硬件内核" : webCoreLabel);
            }
            handler.removeCallbacks(hideOverlayRunnable);
            epgOverlay.setVisibility(View.GONE);
            loadingOverlay.setVisibility(View.VISIBLE);

            String epgToday = EpgRepository.dateKey(0);
            epgRepo.fetch(currentLiveIndex, epgToday, epg -> { });
            epgRepo.fetch(ChannelCatalog.wrapIndex(currentLiveIndex, 1), epgToday, epg -> { });
            epgRepo.fetch(ChannelCatalog.wrapIndex(currentLiveIndex, -1), epgToday, epg -> { });

            webView1Index = currentLiveIndex;

            WebView wv = webView1;
            resumeSnifferWebView(wv);
            String targetUrl = source.buildUrl(ch);
            String nextUrl = targetUrl != null ? targetUrl : "";
            boolean canHotSwitch = allowHotSwitch
                    && !webViewPaused
                    && source == StreamSource.YANGSHIPIN
                    && ch.yspPid != null
                    && currentPageUrl.contains("yangshipin.cn/tv/home")
                    && !nextUrl.equals(currentPageUrl);
            currentPageUrl = nextUrl;
            wv.setVisibility(View.VISIBLE);
            if (canHotSwitch) {
                wv.evaluateJavascript(PageScripts.yspHotSwitchJs(ch.yspPid, gen), result -> {
                    if (activityDestroyed || gen != loadGeneration.get()) {
                        return;
                    }
                    if (!"\"ok\"".equals(result)) {
                        wv.setInitialScale(getMinimumScale());
                        wv.loadUrl(nextUrl);
                    }
                });
                return;
            }
            wv.setInitialScale(getMinimumScale());
            wv.loadUrl(currentPageUrl);
        }
    }

    private String savedSourcePref(int index) {
        return defaultPrefs != null ? defaultPrefs.getString("source_" + index, null) : null;
    }

    StreamSource activeSource(int index) {
        ChannelCatalog.Channel ch = ChannelCatalog.get(index);
        if (activeFallbackSource != null && activeFallbackSource.supports(ch)) {
            return activeFallbackSource;
        }
        return StreamSource.resolvePrimary(ch, savedSourcePref(index));
    }

    private void toggleCurrentSource() {
        int index = currentLiveIndex;
        ChannelCatalog.Channel ch = ChannelCatalog.get(index);
        StreamSource current = activeSource(index);
        StreamSource next = StreamSource.alternateFor(ch, current);
        if (next == null) {
            Toast.makeText(this, "当前频道仅一个源", Toast.LENGTH_SHORT).show();
            return;
        }
        activeFallbackSource = null;
        if (defaultPrefs != null) {
            defaultPrefs.edit().putString("source_" + index, next.id()).apply();
        }
        updateSourcePill();
        loadLiveUrl();
    }

    // 底部菜单「切换源」按钮文案显示当前源
    private void updateSourcePill() {
        if (menuOverlay == null || menuOverlay.getChildCount() <= MENU_PILL_SOURCE) {
            return;
        }
        LinearLayout pill = (LinearLayout) menuOverlay.getChildAt(MENU_PILL_SOURCE);
        TextView label = (TextView) pill.getChildAt(1);
        label.setText("源：" + activeSource(currentLiveIndex).label());
    }

    // 系统级静音（媒体流）
    private void toggleMute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            boolean mutedNow = audioManager.isStreamMute(AudioManager.STREAM_MUSIC);
            videoMuted = !mutedNow;
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    videoMuted ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE,
                    AudioManager.FLAG_SHOW_UI);
        } else {
            videoMuted = !videoMuted;
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,
                    videoMuted ? 0 : Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2),
                    AudioManager.FLAG_SHOW_UI);
        }
        updateMutePill();
    }

    private void updateMutePill() {
        if (menuOverlay == null || menuOverlay.getChildCount() <= MENU_PILL_MUTE) {
            return;
        }
        boolean muted = videoMuted;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            muted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC);
            videoMuted = muted;
        }
        LinearLayout pill = (LinearLayout) menuOverlay.getChildAt(MENU_PILL_MUTE);
        ((TextView) pill.getChildAt(1)).setText(muted ? "取消静音" : "静音");
    }

    private void navigateToPreviousLive() {
        int idx = ChannelCatalog.wrapIndex(currentLiveIndex, -1);
        if (enableDirectChannelChange) {
            zapToChannel(idx);
        } else {
            showChannelListDPAD(idx);
        }
    }

    private void navigateToNextLive() {
        int idx = ChannelCatalog.wrapIndex(currentLiveIndex, 1);
        if (enableDirectChannelChange) {
            zapToChannel(idx);
        } else {
            showChannelListDPAD(idx);
        }
    }

    // 连续换台：索引与提示立即更新，停手 300ms 后再真正加载最后选中的台
    private void zapToChannel(int idx) {
        ChannelCatalog.Channel ch = ChannelCatalog.get(idx);
        if (ch == null) {
            return;
        }
        currentLiveIndex = idx;
        activeFallbackSource = null;
        saveCurrentLiveIndex();
        switchPending = true;
        cancelProactiveRenew();
        String sourceLabel = activeSource(idx).label();
        ((TextView) findViewById(R.id.loadingText)).setText("正在切换到 " + ch.displayName + "（" + sourceLabel + "）");
        loadingOverlay.setVisibility(View.VISIBLE);
        epgOverlay.setVisibility(View.GONE);
        handler.removeCallbacks(hideOverlayRunnable);
        handler.removeCallbacks(pendingLoadRunnable);
        handler.postDelayed(pendingLoadRunnable, 180);
    }

    class VideoBridge {
        @android.webkit.JavascriptInterface
        public void onVideoReady(String genStr) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> {
                if (activityDestroyed || switchPending || g != loadGeneration.get()) {
                    return;
                }
                if (sniffedForGeneration.get() || (nativeLivePlayer != null && nativeLivePlayer.isActive())) {
                    return;
                }
                if (webView1 == null || webView1Index != currentLiveIndex) {
                    return;
                }
                playbackWatchdog.recordProgress(SystemClock.elapsedRealtime());
                finishChannelLoad(webView1, g);
            });
        }

        @android.webkit.JavascriptInterface
        public void onPlaybackHeartbeat(String genStr, double currentTimeSec,
                boolean paused, boolean ended, boolean hasError) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> {
                if (activityDestroyed || switchPending || pausedInBackground || g != loadGeneration.get()) {
                    return;
                }
                if (nativeLivePlayer != null && nativeLivePlayer.isActive()) {
                    return;
                }
                PlaybackWatchdog.Action action = playbackWatchdog.onHeartbeat(
                        currentTimeSec, paused, ended, hasError, SystemClock.elapsedRealtime());
                applyWatchdogAction(action, hasError ? "video-error" : (ended ? "video-ended" : "stall"));
            });
        }

        @android.webkit.JavascriptInterface
        public void onHotSwitchFallback(String genStr) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> {
                if (activityDestroyed || switchPending || g != loadGeneration.get()) {
                    return;
                }
                Log.w(TAG, "Hot-switch did not switch stream, falling back to full loadUrl gen=" + g);
                loadLiveUrlInternal(false, false);
            });
        }

        @android.webkit.JavascriptInterface
        public void onStreamStalled(String genStr, String reason) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> {
                if (activityDestroyed || switchPending || pausedInBackground || g != loadGeneration.get()) {
                    return;
                }
                if (nativeLivePlayer != null && nativeLivePlayer.isActive()) {
                    return;
                }
                PlaybackWatchdog.Action action = playbackWatchdog.onExplicitStall(SystemClock.elapsedRealtime());
                applyWatchdogAction(action, reason != null ? reason : "stalled");
            });
        }

        @android.webkit.JavascriptInterface
        public void onStreamRenewInterval(String genStr, long renewIntervalSec) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> scheduleProactiveRenew(g, renewIntervalSec));
        }

        @android.webkit.JavascriptInterface
        public void onSilentRenewResult(String genStr, boolean success, String reason) {
            final int g;
            try {
                g = Integer.parseInt(genStr);
            } catch (Exception e) {
                return;
            }
            handler.post(() -> handleSilentRenewOutcome(g, success, reason));
        }
    }

    private void cancelProactiveRenewTimer() {
        if (proactiveRenewRunnable != null) {
            handler.removeCallbacks(proactiveRenewRunnable);
            proactiveRenewRunnable = null;
        }
    }

    private void cancelSilentRenewTimeout() {
        if (silentRenewTimeoutRunnable != null) {
            handler.removeCallbacks(silentRenewTimeoutRunnable);
            silentRenewTimeoutRunnable = null;
        }
    }

    private void cancelProactiveRenew() {
        cancelProactiveRenewTimer();
        cancelSilentRenewTimeout();
        proactiveRenewDeadlineMs = 0L;
        proactiveRenewGen = -1;
    }

    private void pauseProactiveRenewForUserPause() {
        cancelProactiveRenewTimer();
        cancelSilentRenewTimeout();
    }

    private void resumeProactiveRenewAfterUserUnpause() {
        int gen = loadGeneration.get();
        if (activityDestroyed || switchPending || pausedInBackground
                || playbackWatchdog.isUserPaused()
                || (nativeLivePlayer != null && nativeLivePlayer.isActive())
                || activeSource(currentLiveIndex) != StreamSource.YANGSHIPIN) {
            return;
        }
        if (proactiveRenewDeadlineMs <= 0L || proactiveRenewGen != gen) {
            return;
        }
        long remainingMs = proactiveRenewDeadlineMs - SystemClock.elapsedRealtime();
        if (remainingMs <= 0L) {
            proactiveRenewDeadlineMs = 0L;
            triggerProactiveSilentRenew(gen);
            return;
        }
        cancelProactiveRenewTimer();
        Log.i(TAG, "Resuming proactive silent Yangshipin renewal gen=" + gen
                + " in " + (remainingMs / 1000L) + "s after user unpause");
        proactiveRenewRunnable = () -> {
            proactiveRenewRunnable = null;
            triggerProactiveSilentRenew(gen);
        };
        handler.postDelayed(proactiveRenewRunnable, remainingMs);
    }

    boolean hasPendingProactiveRenew() {
        return proactiveRenewRunnable != null;
    }

    boolean isSilentRenewInProgress() {
        return playbackWatchdog.isSilentRenewing(SystemClock.elapsedRealtime());
    }

    void scheduleProactiveRenew(int gen, long renewIntervalSec) {
        if (activityDestroyed || switchPending || pausedInBackground || gen != loadGeneration.get()) {
            return;
        }
        if (playbackWatchdog.isUserPaused() || (nativeLivePlayer != null && nativeLivePlayer.isActive())) {
            return;
        }
        if (activeSource(currentLiveIndex) != StreamSource.YANGSHIPIN) {
            return;
        }
        long delayMs = PlaybackWatchdog.computeProactiveRenewDelayMs(renewIntervalSec);
        if (delayMs < 0L) {
            Log.w(TAG, "Ignoring out-of-bounds vkey_renew_interval=" + renewIntervalSec
                    + "s gen=" + gen + "; relying on reactive watchdog");
            return;
        }
        cancelProactiveRenewTimer();
        proactiveRenewDeadlineMs = SystemClock.elapsedRealtime() + delayMs;
        proactiveRenewGen = gen;
        Log.i(TAG, "Captured Yangshipin vkey_renew_interval=" + renewIntervalSec
                + "s gen=" + gen + ", scheduling proactive silent renewal in " + (delayMs / 1000L) + "s");
        proactiveRenewRunnable = () -> {
            proactiveRenewRunnable = null;
            triggerProactiveSilentRenew(gen);
        };
        handler.postDelayed(proactiveRenewRunnable, delayMs);
    }

    void triggerProactiveSilentRenew(int gen) {
        if (activityDestroyed || switchPending || pausedInBackground || gen != loadGeneration.get()) {
            return;
        }
        if (playbackWatchdog.isUserPaused() || (nativeLivePlayer != null && nativeLivePlayer.isActive())) {
            return;
        }
        if (activeSource(currentLiveIndex) != StreamSource.YANGSHIPIN || webView1 == null || webViewPaused) {
            return;
        }
        proactiveRenewDeadlineMs = 0L;
        Log.i(TAG, "Triggering proactive silent Yangshipin renewal (tva.init) gen=" + gen);
        playbackWatchdog.onSilentRenewStarted(SystemClock.elapsedRealtime());
        cancelSilentRenewTimeout();
        silentRenewTimeoutRunnable = () -> {
            silentRenewTimeoutRunnable = null;
            handleSilentRenewOutcome(gen, false, "native-timeout");
        };
        handler.postDelayed(silentRenewTimeoutRunnable, SILENT_RENEW_NATIVE_TIMEOUT_MS);
        webView1.evaluateJavascript(PageScripts.yspSilentRenewJs(gen), result -> {
            if (activityDestroyed || gen != loadGeneration.get()) {
                return;
            }
            if (!"\"ok\"".equals(result)) {
                handleSilentRenewOutcome(gen, false, "init-unavailable");
            }
        });
    }

    void handleSilentRenewOutcome(int gen, boolean success, String reason) {
        if (activityDestroyed || switchPending || pausedInBackground || gen != loadGeneration.get()) {
            return;
        }
        cancelSilentRenewTimeout();
        if (success) {
            Log.i(TAG, "Proactive silent Yangshipin renewal succeeded in-place gen=" + gen);
            playbackWatchdog.onSilentRenewSucceeded(SystemClock.elapsedRealtime());
            return;
        }
        Log.w(TAG, "Proactive silent Yangshipin renewal failed (" + reason + ") gen=" + gen
                + ", falling back to watchdog reload");
        PlaybackWatchdog.Action action = playbackWatchdog.onSilentRenewFailed(SystemClock.elapsedRealtime());
        applyWatchdogAction(action, "silent-renew-" + (reason != null ? reason : "failed"));
    }

    void applyWatchdogAction(PlaybackWatchdog.Action action, String reason) {
        if (activityDestroyed || pausedInBackground || switchPending || action == PlaybackWatchdog.Action.NONE) {
            return;
        }
        if (action == PlaybackWatchdog.Action.TRY_PLAY) {
            if (webView1 != null) {
                Log.i(TAG, "Watchdog attempting soft play resume (" + reason + ")");
                webView1.evaluateJavascript(PageScripts.TRY_PLAY_JS, null);
            }
            return;
        }
        if (action == PlaybackWatchdog.Action.RELOAD_STREAM) {
            ChannelCatalog.Channel ch = ChannelCatalog.get(currentLiveIndex);
            StreamSource current = activeSource(currentLiveIndex);
            StreamSource fallback = current.fallbackFor(ch);
            if (playbackWatchdog.shouldFallbackToAlternate(fallback != null)) {
                Log.w(TAG, current.label() + " failed repeatedly (" + reason
                        + "), falling back to " + fallback.label() + " for ch=" + currentLiveIndex);
                activeFallbackSource = fallback;
                playbackWatchdog.onFallbackActivated(SystemClock.elapsedRealtime());
                Toast.makeText(this, current.label() + "加载异常，已自动切换至" + fallback.label(),
                        Toast.LENGTH_SHORT).show();
                loadLiveUrlInternal(false);
                return;
            }
            Log.w(TAG, "Stream expired/stalled (" + reason + "), auto-refreshing ch="
                    + currentLiveIndex + " recovery#" + playbackWatchdog.getConsecutiveRecoveries());
            if (scriptDiskCache != null) {
                scriptDiskCache.invalidateAll();
            }
            Toast.makeText(this, "直播流已过期，正在自动刷新…", Toast.LENGTH_SHORT).show();
            loadLiveUrlInternal(false);
        }
    }

    int currentLoadGeneration() {
        return loadGeneration.get();
    }

    boolean isWebViewPaused() {
        return webViewPaused;
    }

    boolean isSwitchPending() {
        return switchPending;
    }

    private void finishChannelLoad(WebView view, int gen) {
        if (activityDestroyed) {
            return;
        }
        if (switchPending || gen != loadGeneration.get()) {
            return;
        }
        loadingOverlay.setVisibility(View.GONE);
        view.setVisibility(View.VISIBLE);
        showEpgOverlay(currentLiveIndex);
    }

    private int getMinimumScale() {
        DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
        return UiThemeHelper.computeMinimumWebScale(displayMetrics.widthPixels, displayMetrics.heightPixels);
    }

    // 显示 EPG 浮层：当前节目时间段+进度条+剩余分钟，以及下一节目时间段
    private void showEpgOverlay(final int index) {
        epgOverlay.setVisibility(View.VISIBLE);
        renderOverlay(epgRepo.cached(index, EpgRepository.dateKey(0)), index);
        epgRepo.fetchForOverlay(index, epg -> {
            if (!activityDestroyed && index == currentLiveIndex) {
                renderOverlay(epg, index);
            }
        });
        handler.removeCallbacks(hideOverlayRunnable);
        handler.postDelayed(hideOverlayRunnable, 3000);
    }

    void renderOverlay(EpgRepository.ChannelEpg epg, int index) {
        ChannelCatalog.Channel ch = ChannelCatalog.get(index);
        String name = ch != null ? ch.displayName : "";
        if (overlayChannelNum != null) {
            overlayChannelNum.setText(String.format(Locale.US, "%02d", index + 1));
        }
        overlayChannelText.setText(name);
        if (overlaySourceBadge != null) {
            StreamSource src = activeSource(index);
            boolean isNative = nativeLivePlayer != null && nativeLivePlayer.isActive();
            overlaySourceBadge.setText(isNative ? (src.label() + " · 硬件直出") : src.qualityBadge());
        }
        if (epg == null) {
            showOverlaySkeleton();
            return;
        }
        clearSkeleton(overlayNowText);
        clearSkeleton(overlayNextText);
        EpgRepository.Program realCur = epg.current();
        EpgRepository.Program cur = realCur != null ? realCur : epg.fallbackCurrent;
        EpgRepository.Program nxt;
        if (cur != null) {
            overlayNowText.setText(cur.showTime + " — " + EpgRepository.hhmm(cur.end) + "  " + cur.title);
            if (realCur != null) {
                long now = System.currentTimeMillis() / 1000L;
                overlayProgress.setProgress(EpgParser.progressPercent(cur.start, cur.end, now));
                overlayRemainText.setText(EpgParser.remainingMinutes(cur.end, now) + "分钟");
                overlayProgress.setVisibility(View.VISIBLE);
                overlayRemainText.setVisibility(View.VISIBLE);
                int ci = epg.currentIndex();
                nxt = (ci >= 0 && ci + 1 < epg.programs.size()) ? epg.programs.get(ci + 1) : null;
            } else {
                // 前一天末档延续：不显示进度，下一档取今天第一个即将播出的节目
                overlayProgress.setVisibility(View.INVISIBLE);
                overlayRemainText.setVisibility(View.INVISIBLE);
                nxt = epg.upcoming();
            }
        } else {
            // 无当前也无前一天兜底：显示即将播出 / 正在播出 / 暂无
            EpgRepository.Program upcoming = epg == null ? null : epg.upcoming();
            if (upcoming != null) {
                overlayNowText.setText("即将播出 " + upcoming.showTime + "  " + upcoming.title);
                int ui = epg.upcomingIndex();
                nxt = (ui >= 0 && ui + 1 < epg.programs.size()) ? epg.programs.get(ui + 1) : null;
            } else {
                String live = epg == null ? null : epg.isLive;
                overlayNowText.setText(live != null && !live.isEmpty() ? "正在播出：" + live : "暂无节目信息");
                nxt = null;
            }
            overlayProgress.setVisibility(View.INVISIBLE);
            overlayRemainText.setVisibility(View.INVISIBLE);
        }
        if (nxt != null) {
            overlayNextText.setText(nxt.showTime + " — " + EpgRepository.hhmm(nxt.end) + "  " + nxt.title);
            overlayNextText.setVisibility(View.VISIBLE);
        } else {
            overlayNextText.setText("");
            overlayNextText.setVisibility(View.VISIBLE);
        }
        if (overlaySkeletonShowing) {
            overlaySkeletonShowing = false;
            fadeInOverlay();
        } else {
            overlayNowText.setAlpha(1f);
            overlayNextText.setAlpha(1f);
            overlayProgress.setAlpha(1f);
        }
    }

    // 未加载时用灰底骨架条占位
    private void showOverlaySkeleton() {
        overlaySkeletonShowing = true;
        overlayNowText.setAlpha(1f);
        overlayNextText.setAlpha(1f);
        overlayNowText.setBackgroundResource(R.drawable.skeleton_gray);
        overlayNowText.setText(" ");
        overlayNowText.setMinWidth((int) (400 * uiScale));
        overlayNextText.setBackgroundResource(R.drawable.skeleton_gray);
        overlayNextText.setText(" ");
        overlayNextText.setMinWidth((int) (300 * uiScale));
        overlayProgress.setVisibility(View.INVISIBLE);
        overlayRemainText.setVisibility(View.INVISIBLE);
    }

    private void clearSkeleton(TextView tv) {
        tv.setBackground(null);
        tv.setMinWidth(0);
    }

    private void fadeInOverlay() {
        overlayNowText.setAlpha(0f);
        overlayNextText.setAlpha(0f);
        overlayProgress.setAlpha(0f);
        overlayNowText.animate().alpha(1f).setDuration(250).start();
        overlayNextText.animate().alpha(1f).setDuration(250).start();
        overlayProgress.animate().alpha(1f).setDuration(250).start();
    }

    // 仅 debuggable（debug）构建开启 WebView 远程调试，release 不受影响
    private void enableWebViewDebuggingIfDebuggable() {
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
            return;
        }
        WebView.setWebContentsDebuggingEnabled(true);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) {
            pausedInBackground = true;
            switchPending = false;
            handler.removeCallbacks(pendingLoadRunnable);
            handler.removeCallbacks(numericInputRunnable);
            handler.removeCallbacks(hideOverlayRunnable);
            handler.removeCallbacks(resetDoubleBackRunnable);
            doubleBackToExitPressedOnce = false;
            digitBuffer.setLength(0);
            if (inputTextView != null) {
                inputTextView.setVisibility(View.INVISIBLE);
            }
            if (epgOverlay != null) {
                epgOverlay.setVisibility(View.GONE);
            }
            if (isMenuOverlayVisible) {
                showMenuOverlay();
            }
            if (isDrawerOverlayVisible) {
                showChannelList();
            }
            clearCustomFullscreenView();
            cancelProactiveRenew();
            handler.removeCallbacks(silentWatchdogRunnable);
            playbackWatchdog.onManualChannelChange(SystemClock.elapsedRealtime());
            loadGeneration.incrementAndGet();
            sniffedForGeneration.set(false);
            nativeRefreshRetries = 0;
            activeFallbackSource = null;
            if (nativeLivePlayer != null) {
                nativeLivePlayer.pauseForBackground();
            }
            freezeSnifferWebView(webView1);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (pausedInBackground && !activityDestroyed) {
            pausedInBackground = false;
            loadLiveUrl();
            handler.removeCallbacks(silentWatchdogRunnable);
            handler.postDelayed(silentWatchdogRunnable, SILENT_WATCHDOG_INTERVAL_MS);
        }
    }

    @Override
    protected void onDestroy() {
        activityDestroyed = true;
        pendingWebViewPause = false;
        cancelProactiveRenew();
        clearCustomFullscreenView();
        if (nativeLivePlayer != null) {
            nativeLivePlayer.release();
            nativeLivePlayer = null;
        }
        if (prefListener != null && defaultPrefs != null) {
            defaultPrefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        // 全量移除所有挂起回调（含匿名延时任务），避免持有 Activity 引用
        handler.removeCallbacksAndMessages(null);
        if (epgRepo != null) {
            epgRepo.shutdown();
            epgRepo = null;
        }
        if (scriptDiskCache != null) {
            scriptDiskCache.shutdown();
            scriptDiskCache = null;
        }
        // 释放 WebView：移出视图树 + 销毁
        ViewGroup webContainer = findViewById(R.id.webViewContainer);
        if (webContainer != null) {
            webContainer.removeAllViews();
        }
        if (webView1 != null) {
            webView1.destroy();
            webView1 = null;
        }
        super.onDestroy();
    }
}
