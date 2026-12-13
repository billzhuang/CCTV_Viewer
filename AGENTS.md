# AGENTS.md — `Telly` Engineering & Debugging Guide

This document equips future coding agents and contributors with the architecture, commands, testing standards, and hard-won debugging lessons for `Telly` (`com.billzhuang.telly`, forked from `CCTV_Viewer`, tailored for Sony BRAVIA KD-65X9500H and Android TV).

---

## 1. Repository & Module Layout

Package & `applicationId`: `com.billzhuang.telly` (`minSdk 21`, `targetSdk 28`, `compileSdk 33`, ABIs `armeabi-v7a` + `arm64-v8a`).

| File | Responsibility |
| --- | --- |
| `app/src/main/java/com/billzhuang/telly/ChannelCatalog.java` | Single source of truth for all 44 channels (20 CCTV + 21 Local Satellite + 3 UHD 4K/8K), `Category` enum, EPG codes, and index wrapping. |
| `app/src/main/java/com/billzhuang/telly/StreamSource.java` | First-class stream provider interface shared equally by `YANGSHIPIN` (1080p primary) and `CCTV` (automatic fallback & free source for VIP-locked channels), exposing uniform `buildUrl`, `togglePlayJs`, `fullscreenJs`, `qualityBadge`, and `fallbackFor`. |
| `app/src/main/java/com/billzhuang/telly/StreamSniffer.java` | Network request filter & HLS classifier. Blocks telemetry (`aatc-api`, `btrace`, `pcsite`, `p.data.cctv.com`, `kvcollect`, `h5trace`), ads, 3D/VR engines, fonts, and images with CORS-compliant `200 OK` responses; classifies clear unencrypted `.m3u8` for ExoPlayer while keeping WASM-scrambled streams in WebView. |
| `app/src/main/java/com/billzhuang/telly/NativeLivePlayer.java` | Hardware ExoPlayer + bare `SurfaceView` wrapper for clear HLS streams. Locks playback speed to `1.0x` (prevents Sonic audio pitch-shift resampling on Sony BRAVIA), handles first-frame watchdog, aspect-ratio scaling, and emulator software-decoder fallback. |
| `app/src/main/java/com/billzhuang/telly/VideoScaler.java` | Pure aspect-ratio scaling math (`SCALE_FIT`, `SCALE_FILL`, `SCALE_ZOOM`) and labels. |
| `app/src/main/java/com/billzhuang/telly/PageScripts.java` | Injected JS constants: `PAGE_CLEANUP_JS` (CSS animation/filter/shadow killer), `VIDEO_READY_JS` (DOM pruning + borderless `100vw x 100vh` pin + `CctvBridge.onVideoReady` + 5s playback heartbeat & `error`/`ended` stall hooks), `YSP_RENEW_OBSERVER_JS` & `yspSilentRenewJs`, and `TRY_PLAY_JS`. |
| `app/src/main/java/com/billzhuang/telly/PlaybackWatchdog.java` | Pure stream-expiry & stall auto-refresh state machine: tracks `currentTime` progress, HTTP 401/403/410 token-expiry errors, proactive renewal delay validation (`300..86400s`), user-initiated pause, silent freezes, and exponential cooldown backoff (`5s -> 15s -> 30s -> 60s`). |
| `app/src/main/java/com/billzhuang/telly/UiThemeHelper.java` | Pure TV UI scaling (`1080p` baseline), WebView initial scale, `#RRGGBB`/`#AARRGGBB` parsing, text-size option mapping, and numeric channel input parsing. |
| `app/src/main/java/com/billzhuang/telly/EpgParser.java` | Pure CNTV EPG JSON parser (`"null"` cleanup), `+0800` broadcast-day date/time formatting, progress %, and remaining minutes. |
| `app/src/main/java/com/billzhuang/telly/EpgRepository.java` | In-memory EPG cache, concurrent request deduplication, and midnight cross-day fallback to yesterday's last program. Constructor supports dependency injection (`Fetcher`, `Executor`, `Dispatcher`, `Clock`) for offline deterministic tests. |
| `app/src/main/java/com/billzhuang/telly/MainActivity.java` | TV shell: playback layers (`WebView` + `SurfaceView` + fullscreen container), D-pad/remote key routing, 4-column channel/EPG drawer (`央视频道`/`地方频道`/`4K频道`), bottom quick-action pills, floating EPG HUD, and live preference updates. |
| `app/src/main/java/com/billzhuang/telly/SettingsActivity.java` | Dark TV `PreferenceFragmentCompat` screen with live theme accent and text-scale styling. |
| `app/src/main/res/layout/activity_main.xml` | Modern `FrameLayout`-rooted TV layout (no legacy RelativeLayout / X5 / dual WebView). |
| `scripts/dev.sh` | Fast macOS developer helper (`build`, `test`, `coverage`, `emu-start`, `emu`, `tv`, `snap`). |

---

## 2. Standard Commands

Always set JDK 17 and the local Android SDK:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/Users/bill/Library/Android/sdk
```

| Goal | Command |
| --- | --- |
| Run Full Quality Gate (Checkstyle + Lint + Tests + 90%+ JaCoCo) | `sh ./gradlew qualityCheck` (or `./scripts/dev.sh check`) |
| Build Debug APK | `sh ./gradlew assembleDebug` (or `./scripts/dev.sh build`) |
| Build R8 Release APK | `sh ./gradlew assembleRelease` (`app/build/outputs/apk/release/app-release.apk`) |
| Run Unit Tests | `sh ./gradlew testDebugUnitTest` (or `./scripts/dev.sh test`) |
| Run Tests + JaCoCo Coverage | `sh ./gradlew testDebugUnitTest jacocoTestReport` (or `./scripts/dev.sh coverage`) |
| Boot Headless ARM64 TV Emulator | `./scripts/dev.sh emu-start` (AVD: `sony_tv_sim`, `1920x1080`, `arm64-v8a`; always keep `-no-audio`) |
| Install & Launch on Emulator | `adb -s emulator-5554 install -r --no-streaming app/build/outputs/apk/debug/app-debug.apk && adb -s emulator-5554 shell am start -n com.billzhuang.telly/com.billzhuang.telly.MainActivity` |
| Deploy R8 Release + Full ART AOT to Sony TV | `adb connect 192.168.52.111:5555 && adb -s 192.168.52.111:5555 install -r app/build/outputs/apk/release/app-release.apk && adb -s 192.168.52.111:5555 shell cmd package compile -m speed -f com.billzhuang.telly && adb -s 192.168.52.111:5555 shell am start -n com.billzhuang.telly/com.billzhuang.telly.MainActivity` (or `./scripts/dev.sh tv`) |
| Capture Visual Verification Frame | `adb -s emulator-5554 exec-out screencap -p > /tmp/emu_check.png` |

Coverage report locations:
- XML: `app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml`
- HTML: `app/build/reports/jacoco/jacocoTestReport/html/index.html`

---

## 3. Hard-Won Debugging Lessons & Engineering Guardrails

Follow these rules strictly so you never re-introduce previously solved bugs or waste time on dead ends:

### 3.1 WASM H.264 Video-Slice Scrambling ("Radio Mode" Trap)
- **Symptom:** Audio plays clearly while video is black, frozen, or solid green with corrupted macroblocks at the top 10% — even though ExoPlayer & MediaTek `OMX.MTK.VIDEO.DECODER.AVC` log `First hardware frame rendered (1920x1080)` and `dropped=0`.
- **Root Cause:** Both `www.yangshipin.cn` (`hlsliveali-cdn.ysp.cctv.cn/.../*_web.m3u8`) and `tv.cctv.com` (`cdrm*`) keep **AAC audio and H.264 SPS/PPS/AUD headers unencrypted**, while **scrambling H.264 video slice payloads**. The web page decrypts video slices inside a WebAssembly worker (`cctvh5-openapicore [wasm]` / `live.worker.js`) before appending decrypted fMP4 to MSE `<video>`.
- **Guardrail:** `StreamSniffer.isNativePlayableHls(url)` MUST reject `ysp.cctv.cn`, `_web.m3u8`, and `cdrm` URLs so they stay in our DOM-pruned system WebView. Only clear unencrypted HTTP/HTTPS `.m3u8` streams go to `NativeLivePlayer`.
- **Do NOT retry dead ends:**
  - Stripping inline SPS/PPS on non-IDR frames (`CleanH264HlsExtractorFactory`) does NOT fix scrambled video slices.
  - Swapping `SurfaceView` to `TextureView` does NOT fix scrambled video slices.
  - Loading `m.yangshipin.cn` with an iOS Safari User-Agent redirects to an "打开央视频" app-download prompt rather than exposing clear HLS.

### 3.2 CORS `withCredentials` Retry-Storm Trap
- **Symptom:** Blocking `aatc-api.yangshipin.cn/kvcollect`, `btrace.yangshipin.cn`, or `pcsite.ysp.cctv.cn` with `Access-Control-Allow-Origin: *` causes Chromium console errors and continuous JS retry loops.
- **Root Cause:** Yangshipin's telemetry SDK sets `xhr.withCredentials = true`; Chromium forbids wildcard `*` when credentials are enabled.
- **Guardrail:** `StreamSniffer.blockedResponseFor(url, request)` MUST echo the exact request `Origin` header alongside `Access-Control-Allow-Credentials: true` and return `200 OK` with `{}` (JSON for telemetry APIs).

### 3.3 Never Re-Add Tencent X5 or Heavy Dependencies
- **Root Cause on Sony KD-65X9500H:** The TV has 2.5 GB RAM and only 99 MB Swap. Legacy 43 MB 32-bit X5 (`tbs_sdk` + `:dexopt`) caused Swap pressure (81/99 MB), frame drops, and `onAudioServerDied` audio crackles.
- **Guardrail:** Keep zero X5, zero `:dexopt`, zero `Glide`, zero `Leanback`, zero `MultiDex`, and zero dual-WebView. Sony BRAVIA Android 9/10 already ships modern hardware-accelerated Chromium WebView (~120 MB PSS, 0 KB Swap after DOM pruning).
- **Coexistence Rule:** Never modify or uninstall the original `com.eanyatonic.cctvViewer` app on the user's TV; only deploy `com.billzhuang.telly`.

### 3.4 Yangshipin DOM Fullscreen vs. Synthetic Touch
- **Trap 1:** Dispatching synthetic center touches (`simulateTouch`) on `yangshipin.cn` `<video>` toggles **pause**.
- **Trap 2:** Calling `video.requestFullscreen()` shows Chromium's built-in bottom seekbar (`0:00 / 0:17`).
- **Guardrail:** Use `PageScripts.VIDEO_READY_JS` to prune all non-video sibling DOM subtrees **ONLY AFTER** `readyState >= 2 && videoWidth > 0` (never prune on the 10-second timeout while `readyState === 0`, or `tv.cctv.com`'s player detects hidden ancestors and calls `pause()` causing `AbortError`), and pin `<video>` full-bleed with `position:fixed; inset:0; width:100vw; height:100vh; z-index:2147483647`. Also block `ydh5.yangshipin.cn/brochure` and `o.alicdn.com/qtsdk`/`quicktracking` in `StreamSniffer` so `tv.cctv.com` never wastes 7s loading its hidden promo iframe & analytics SDK.

### 3.5 ARM64 Emulator (`sony_tv_sim` / `ranchu`) Decoder & CoreAudio Traps
- **Software decoder quirk (`-gpu swiftshader_indirect`):** `c2.goldfish.h264.decoder` outputs solid grey to `SurfaceView`.
  - **Guardrail:** `NativeLivePlayer.filterDecoders()` prefers `c2.android.*` / `OMX.google.*` ONLY when `Build.HARDWARE` contains `"ranchu"` (the Android emulator). Real TVs (e.g., MediaTek `mt5895`) keep their hardware decoder untouched.
- **macOS CoreAudio microphone deadlock (`SIGSEGV` after ~15s):** When launched from background agent sessions (`agy`, `Rex`, SSH, CI) without `-no-audio` (for example, custom windowed `-gpu host` runs), QEMU's `MainLoopThread` calls `AUD_open_in` (`CoreAudio` `AudioDeviceCreateIOProcID`) while holding the global QEMU mutex, blocks on macOS TCC microphone authorization, and is killed by `HangDetector::LooperWatcher` (`CrashReporter::GenerateDumpAndDie`).
  - **Guardrail:** Always launch via `./scripts/dev.sh emu-start` or pass `-no-audio` whenever invoking `$ANDROID_HOME/emulator/emulator -avd sony_tv_sim` directly (even with `-gpu host`). Never execute `emulator/qemu/darwin-aarch64/qemu-system-aarch64` directly (or click "Reopen" on a macOS crash dialog) — it relies on the `emulator` wrapper to set `DYLD_LIBRARY_PATH` for `@rpath/libandroid-emu-tracing.dylib`.

### 3.6 ADB Install & Signing Pitfalls
- **Emulator install hangs:** Google Play Protect (`PackageWarningDialog`) blocks streamed installs on headless emulators. Always pass `--no-streaming` and ensure `verifier_verify_adb_installs=0` and `package_verifier_enable=0` on the AVD.
- **Signature mismatch (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`):** GitHub Actions uses an ephemeral debug keystore while local builds use `~/.android/debug.keystore`. Uninstall once (`adb uninstall com.billzhuang.telly`) when switching between CI and local APKs.
- **Mandatory Full ART AOT Compilation on Every Sony TV Deploy:** Whenever deploying an APK to the physical Sony TV (`192.168.52.111:5555`), always install the R8 Release APK (`assembleRelease`) and **immediately run full ART AOT compilation**:
  ```bash
  adb -s 192.168.52.111:5555 shell cmd package compile -m speed -f com.billzhuang.telly
  ```
  Verify `dumpsys package com.billzhuang.telly | grep status=` reports `[status=speed]` (a fresh `adb install -r` resets the package to `speed-profile` / `quicken` until compiled).

### 3.7 Mandatory Visual Verification Before Deploying to Physical TV
Never trust `First frame rendered` logs alone! Before considering any playback change complete:
1. Install on `emulator-5554` and launch `MainActivity`.
2. Wait ~10–12 seconds for stream startup, capture `/tmp/emu_v1.png`, wait 5 seconds, capture `/tmp/emu_v2.png`.
3. Visually inspect **both** PNGs to confirm crisp, full-bleed, borderless **moving** video (no green/black screen, no seekbar, no stuck loading overlay).
4. Verify `adb logcat` shows **0 CORS / telemetry errors** and `adb shell dumpsys meminfo com.billzhuang.telly` shows low PSS (~70–120 MB) and `0 KB` Swap.

### 3.8 Legacy Chromium WebView (< 75) Negative-DTS MSE Crash on Sony BRAVIA
- **Symptom:** On Sony BRAVIA KD-65X9500H (ships system WebView **Chromium `66.0.3359.158`**), Yangshipin's fMP4 B-frame segments fail MSE `appendBuffer` with:
  `video frame with PTS 20000us has negative DTS -20000us after applying timestampOffset ... Append: stream parsing failed`.
  (Modern Android 12 emulator Chrome 91+ does NOT reproduce this!)
- **Root Cause:** Chromium < 69's MSE `FrameProcessor` strictly rejected frames with `DTS < 0`. Furthermore, injecting JS only in `onPageStarted` can be wiped out before the new document commits.
- **Guardrail:** When `UiThemeHelper.parseMajorVersion(WebView.getCurrentWebViewPackage().versionName) < 75`, `MainActivity` injects `PageScripts.LEGACY_MSE_DTS_FIX_JS` in **both** `onPageStarted` and `onPageFinished` (idempotent). It shifts every `SourceBuffer.timestampOffset` by `+1.0s` (keeping audio & video 100% locked in sync while guaranteeing strictly positive DTS) and `VIDEO_READY_JS` seeks `video.currentTime` to `buffered.start(0) + 0.05` once data buffers. Zero X5 required!

---

## 4. Testing & Coverage Standard (Target: >= 90%)

- Keep business logic in pure-Java helpers (`ChannelCatalog`, `StreamSniffer`, `VideoScaler`, `UiThemeHelper`, `PageScripts`, `EpgParser`) for fast JVM tests.
- For Android classes (`MainActivity`, `SettingsActivity`, `NativeLivePlayer`), use Robolectric (`@Config(sdk = 33)`) + Mockito:
  - Inject offline `MainActivity.testEpgRepositoryOverride` and `MainActivity.testPlayerFactoryOverride` (reset in `@After`) so unit tests never touch real networks or hardware codecs.
  - When instantiating real `ExoPlayer.Builder` under Robolectric SDK 33, wrap `Context` to return `null` for `WIFI_SERVICE` and `"media_metrics"` (and override `getApplicationContext()` to return `this`) to avoid Robolectric `WifiManager$LocalOnlyConnectionFailureListener` `NoClassDefFoundError`.
  - Never call `RecyclerView.addView(...)` directly in Robolectric tests (causes missing `ViewHolder` NPE on layout pass).
- Run `sh ./gradlew qualityCheck` (Checkstyle `config/checkstyle/checkstyle.xml`, Android Lint `app/lint.xml`, `-Xlint:deprecation -Xlint:unchecked`, all unit tests, and `jacocoTestCoverageVerification` >= 90%) before every commit.

---

## 5. Versioning (Semantic Versioning)

Manage `versionName` (`MAJOR.MINOR.PATCH`, SemVer) and `versionCode` in `app/build.gradle`. Update the version on releases and meaningful changes (including small fixes/tweaks via PATCH), always incrementing `versionCode` by 1:

- **MAJOR (`X.0.0`)**: Breaking changes, major architectural overhauls, or landmark feature/UI releases.
- **MINOR (`x.Y.0`)**: Backwards-compatible new features or meaningful user-facing enhancements (e.g., new channel category, new playback capability).
- **PATCH (`x.y.Z`)**: Small updates, bug fixes, stability/lifecycle hardening, and minor optimizations.

Keep `versionCode` strictly monotonic so `adb install -r` upgrades cleanly in place.
