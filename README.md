<p align="center">
  <img src="app/src/main/res/drawable/logo.webp" width="360" alt="Telly logo" />
</p>

<h1 align="center">Telly</h1>

<p align="center">
  面向 Android TV / Sony BRAVIA 深度优化的极速电视直播播放器（零 X5 · 零埋点 · 硬件直出）
</p>

---

## 核心特性

- **极致性能（专为 Sony KD-65X9500H 等 Android TV 打造）**
  - **彻底移除腾讯 X5 内核**：删除 `X5.zip`、TBS SDK、`:dexopt` 进程、双 WebView、`Glide`、`Leanback`、`MultiDex` 与存储权限，杜绝低内存 TV 的 Swap 爆满与音频爆音（`onAudioServerDied`）。
  - **零埋点 / 零重试风暴**：在网络层直接拦截 `aatc-api`、`btrace`、`pcsite`、`kvcollect`、`h5trace`、`three.js`/`vr.js`、广告脚本、Web 字体与装饰图片，并返回兼容 `withCredentials` 的 CORS `200 OK {}`，彻底消除日志上报与重试。
  - **双引擎智能播放**：
    - **原生 ExoPlayer + `SurfaceView`**（`NativeLivePlayer`）：对明文 HLS（`.m3u8`）直接由硬件解码直出（锁定 `1.0x` 原生音频时钟，零 Sonic 重采样），并立刻冻结 WebView 释放 CPU。
    - **零 X5 极简 DOM 裁剪系统 WebView**：对央视频（`_web.m3u8` / `ysp.cctv.cn`）与央视网（`cdrm*`）等使用 WASM 切片解密的加密流，自动启用系统硬件 Chromium WebView，出画后立即裁剪全部非视频 DOM、禁用 CSS 动画/滤镜并无边框全屏铺满（无进度条、~120 MB PSS、0 KB Swap）。
- **央视频 1080p 与央视网双一等公民（自动兜底）**：通过统一 `StreamSource` 接口平等接入「央视频」与「央视网」；默认优先播放「央视频 · 1080P」高清源，若央视频连续加载异常或卡顿自动无缝回退到「央视网」兜底（CCTV-3/6/8 等 VIP 频道默认直连免费央视网，也可在底部菜单按台手动切换并记忆）。
  - **过期流与卡顿自动刷新**（`PlaybackWatchdog`）：内置 5 秒超轻量 `<video>` 心跳、`error`/`ended` 事件监听与 HTTP `401`/`403`/`410` CDN 鉴权过期检测；直播流长时间播放 Token 过期或冻结超过 20 秒时自动无感重载（支持指数退避防死循环，尊重用户手动暂停）。
- **现代 Android TV 10-foot 极简深色 UI（性能优先，兼容 Sony Android 9/10）**
  - 遵循 TV 过扫描安全边距（`48dp` 左右安全区），无重度高斯模糊/Leanback 冗余库，零根视图过度绘制（Overdraw）。
  - 底部浮层升级为带**频道编号胶囊 + 清晰度/源角标**的“正在播出”信息卡，底部功能栏升级为居中悬浮胶囊控制坞；设置页同步采用圆角深色 TV 卡片与高对比聚焦白环。
  - 换台抽屉支持「央视频道 / 地方频道 / 4K频道 / 网页菜单 / 设置」多栏联动，右侧展示前后 8 天 EPG 节目单与正在播出节目副标题。
  - 底部浮层显示当前节目进度条、剩余分钟、下一档节目与灰底骨架淡入；支持连续换台防抖（300 ms）、数字键直达换台、系统级静音、全局字体缩放与 8 套主题色。
- **独立共存安装**：应用名称为 `Telly`，包名为 `com.billzhuang.telly`，可与原版 `com.eanyatonic.cctvViewer` 同机并存。

---

## 系统 WebView 要求（重要）

由于央视频和央视网采用 WASM 对 H.264 视频切片加密，`Telly` 选择复用系统 **Android System WebView**（而非内置 41 MB 老旧 X5 内核）以保持 **2.2 MB 体积、0 KB Swap 与硬件解码流畅度**：

- **Android 10+ / 多数近 5 年电视与盒子**：系统自带 WebView 通常已为 Chromium `90～130+`，安装 `Telly` 开箱即用。
- **老款国行 Android 8/9 电视**（如出厂停留在 Chromium `66` 的 Sony BRAVIA）：
  - `Telly` 已内置零运行时开销的 `LEGACY_MSE_DTS_FIX_JS`（仅在 WebView `< 75` 时激活）作为基础兜底；
  - 为获得最佳 1080P 流畅度与最新央视频 WASM 兼容性，建议通过 ADB 或 U 盘一次性安装官方 **Google Android System WebView**（推荐版本 **≥ 90**，如 `133+`，选择匹配电视架构的 `armeabi-v7a` 或 `arm64-v8a` APK）。
  - 可在 `Telly` 的 **「设置 → 操作系统信息」** 直接查看当前系统 WebView 版本号（低于 `90` 会自动提示建议升级）。

---

## 遥控器 / 键盘操作

| 按键（遥控器 / 键盘） | 功能 |
| --- | --- |
| `上` / `下` | 直接切换上 / 下一个频道（300 ms 连续翻台防抖；可在设置中改为打开抽屉） |
| `左` / `右` | 调节系统媒体音量（左减右加） |
| `确认` / `Enter` | 打开多栏换台抽屉与 8 天 EPG 节目单 |
| `菜单` / `M` | 打开底部快捷功能栏（切换源 / 刷新 / 播放暂停 / 画面比例或全屏 / 静音） |
| `数字键 0–9` | 输入 1–41 台号直达换台 |
| `返回` / `B` | 关闭浮层/抽屉；观看时 2 秒内双击退出 |

---

## 支持频道（共 41 个）

- **央视频道（1–20）**：CCTV-1 综合、CCTV-2 财经、CCTV-3 综艺、CCTV-4 中文国际（亚）、CCTV-5 体育、CCTV-6 电影、CCTV-7 国防军事、CCTV-8 电视剧、CCTV-9 纪录、CCTV-10 科教、CCTV-11 戏曲、CCTV-12 社会与法、CCTV-13 新闻、CCTV-14 少儿、CCTV-15 音乐、CCTV-16 奥林匹克、CCTV-17 农业农村、CCTV-5+ 体育赛事、CCTV-4 中文国际（欧）、CCTV-4 中文国际（美）
- **地方卫视（21–41）**：北京、江苏、东方、浙江、湖南、湖北、广东、广西、黑龙江、海南、重庆、深圳、四川、河南、福建东南、贵州、江西、辽宁、安徽、河北、山东卫视

---

## 本地构建、测试与模拟器验证

环境要求：JDK 17（`JAVA_HOME=/opt/homebrew/opt/openjdk@17`）与 Android SDK（`compileSdk 33`，仅包含 `armeabi-v7a` / `arm64-v8a`）。

```bash
# 一键运行全量质量门禁（Checkstyle + Android Lint + 单元测试 + JaCoCo 90%+ 校验）
./scripts/dev.sh check

# 构建 Debug APK（增量约 1–2 秒）
./scripts/dev.sh build

# 运行全部单元测试（JUnit + Robolectric + Mockito）
./scripts/dev.sh test

# 运行单元测试并生成 JaCoCo 覆盖率报告（目标 >= 90%）
./scripts/dev.sh coverage

# 启动本地无头 ARM64 Android TV 模拟器（sony_tv_sim；若手动调用 emulator，在后台/Agent 会话中务必保留 -no-audio 以免卡死在 macOS 麦克风权限）
./scripts/dev.sh emu-start

# 构建并一键安装启动到模拟器 / Sony TV
./scripts/dev.sh emu
./scripts/dev.sh tv

# 截屏验证播放画面
./scripts/dev.sh snap emulator-5554 /tmp/tv_snap.png
```

---

## 更新日志

### v3.0.1（2026-12-13）
1. **设置页展示系统 WebView 版本与升级提示**：在「设置 → 操作系统信息」中自动显示当前系统 WebView 版本，低于 `90` 时给出升级提示，方便排查老国行 Android 8/9 电视兼容问题。
2. **文档补充**：在 README 补充系统 WebView 版本要求与老电视升级指南。

### v3.0.0（2026-12-13）
1. **正式更名为 `Telly` & 全新包名**：应用名升级为 **`Telly`**，`applicationId` 与 Java `namespace` 全部迁移至 `com.billzhuang.telly`（彻底脱离旧包名 `com.eanyatonic.cctvViewer`）。
2. **全新 `Telly LIVE` 超轻 WebP 横幅与图标**：Nano Banana 定制深海暗玻璃 `Telly LIVE` 横幅与图标，转为原生 WebP（横幅 `4.0 KB` + 图标 `1.9 KB`，合计 `5.9 KB`），Release APK 保持极速 **`2.2 MB`**。

### v2.0.0（2026-12-13）
1. **全新视觉图标与 Android TV 桌面横幅**：全新深海暗玻璃 + 电视直播信号风格应用图标与 16:9 Leanback 横幅。
2. **新增独立「4K频道」分类标签（共 44 个频道）**：不改变现有央视（1～20）/ 地方卫视（21～41）频道编号，抽屉新增独立 `4K频道` 分类，收录免登录可播的 `42 CCTV-4K 超高清`、`43 CCTV-16(4K) 奥林匹克`、`44 CCTV-8K 超高清`（网页端 1080P 蓝光 + 完整 EPG 节目单），并彻底消除 `MainActivity` 里的频道偏移硬编码。
3. **央视频零硬编码静默预续签**：动态读取服务端 `get_live_info` 返回的 `vkey_renew_interval`，到期前 2 分钟通过 `tva.init()` 原地热续签（~0.6s 换新 token，无黑屏重载、无过期弹窗）；支持暂停/恢复自动重装定时器、请求发起时刻快照代际号防串包，异常时无缝退回 403 看门狗。
4. **WASM / JS 磁盘缓存与三层新鲜度保障**：`ScriptDiskCache` 扩展覆盖央视频 `cmg.worker.js` / `hls.cmg.js` / `*.wasm`，支持 URL 变更瞬时失效、10 分钟后台 `ETag` / `Last-Modified` 校验与手动刷新全量清缓。
5. **R8 极致瘦身与更多埋点屏蔽**：开启 `minifyEnabled` + `shrinkResources`（Release APK 缩至 **2.2 MB**，Sony TV 实测主进程 ~74 MB PSS / 0 KB Swap），新增拦截 `cctvh5-trace` 与央视网 `p.data.cctv.com` 播放埋点。
6. **稳定性修复与每日契约巡检**：修复 SPA 热切台后的假“直播流已过期”与退后台生命周期释放；新增 GitHub Actions 每日 09:00 自动巡检（`site-optimization-monitor.yml`）监控央视频/央视网前端契约变动。

### v1.9.1（2026-12-12）
1. **彻底移除 X5 与冗余依赖**：删除 `X5.zip`、TBS SDK、`:dexopt`、双 WebView、`Glide`、`Leanback`、`MultiDex` 与冗余布局/权限，重构为现代 `FrameLayout` 布局与深色 `Theme.TvPlayer`。
2. **修复部分频道仅出声音无画面问题**：识别央视频 `_web.m3u8` / 央视网 `cdrm` 的 WASM 视频切片加密机制，仅将明文 HLS 交给原生 ExoPlayer，加密流自动走零 X5 极简 DOM 裁剪硬件 WebView。
3. **彻底消除埋点上报与重试风暴**：拦截 `aatc-api` / `btrace` / `pcsite` / `kvcollect` / 3D VR 脚本 / 字体 / 图片，并返回兼容 `withCredentials` 的 CORS `200 OK {}`。
4. **现代 Android TV UI & 过期流自动刷新**：按 Android TV 10-foot 规范重绘浮层、居中控制坞、多栏 EPG 导视与设置页；新增 `PlaybackWatchdog` 检测 CDN Token 过期与播放卡死并自动刷新。
5. **工程质量门禁与高覆盖率测试**：拆分 11 个模块化类，配置 Checkstyle + Android Lint + `-Xlint` + JaCoCo 90%+ 强制校验（`./gradlew qualityCheck`，实测覆盖率 95%+），并新增 `AGENTS.md` 开发与排障指南。

### v1.9.0（2026-11-19）
- 新增 8 天 EPG 节目单、频道当前节目副标题、换台骨架浮层、央视频高清源、系统级静音、8 套主题色、全局字体缩放与连续换台防抖。
