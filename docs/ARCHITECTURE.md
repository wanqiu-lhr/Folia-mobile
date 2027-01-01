# 架构说明 / Architecture

## 总览 / Overview

```
┌──────────────────────────── Folia-mobile APK (single process) ────────────────────────────┐
│                                                                                            │
│  MainActivity (WebView, landscape, immersive)                                              │
│      │  loads http://127.0.0.1:37821/                                                      │
│      ▼                                                                                     │
│  AppServer (Java, loopback HTTP :37821)                                                    │
│      ├── /               静态网页  assets/www/（Folia 0.8.4 网页构建 + shim 注入）              │
│      ├── /__fs/list|file 手机共享存储的文件桥（供 shim 的目录句柄使用）                          │
│      ├── /__diag/*       应用内诊断（Node 状态、日志、代理记录、JS 日志）                        │
│      ├── /__folia_sources/web.mjs  网易云网页音源模块（assets/native/web.mjs）                  │
│      ├── /kugou   → 127.0.0.1:3902   KuGouMusicApi                                         │
│      ├── /qq      → 127.0.0.1:3903   @yakult-green-tea/qq-music-api                         │
│      ├── /netease → 127.0.0.1:3901   @neteasecloudmusicapienhanced/api                     │
│      └── /api/lyric-proxy → 127.0.0.1:3904  本地歌词/封面白名单中转（relay-server.mjs）        │
│                                                                                            │
│  NodeRuntime + NodeBridge (JNI) + node_bridge.cpp                                          │
│      └── libnode.so (Node 22.23.2, nodejs-mobile/AtFlun)  ── nodeapp/main.js                │
│             ├── kugou   127.0.0.1:3902                                                     │
│             ├── qq      127.0.0.1:3903                                                     │
│             ├── netease 127.0.0.1:3901  (+ generateConfig 预热：匿名 token / xeapi / neapi)    │
│             └── relay   127.0.0.1:3904  (Folia shared/lyricRelay.mjs 等)                    │
│                                                                                            │
│  PlaybackService (foreground, mediaPlayback)                                               │
│      ├── android.media.session.MediaSession  元数据/封面/播放状态/控制回调/音频焦点             │
│      │      └── 自定义动作「桌面歌词 / 关闭桌面歌词」（供胶囊等列出会话自定义动作的媒体面板）      │
│      ├── MediaStyle 通知（封面、上一首/播放暂停/下一首、桌面歌词）                              │
│      │      └── 被 Honor 灵动胶囊 / vivo 原子岛 / OPPO 流体云 / 小米超级岛 等读取              │
│      └── LyricsOverlayWindow（桌面歌词悬浮窗：19 种歌词样式、颜色、字号、下一句、透明度、锁定点击穿透、点按播放/暂停、拖动记忆位置）│
│                                                                                            │
│  assets/native/shim.js  （由 AppServer 注入 index.html 的 <head>）                          │
│      ├── showDirectoryPicker  → /__fs/* 只读目录句柄                                        │
│      ├── IndexedDB 句柄重水合                                                               │
│      ├── MediaSession 桥 + polyfill → FoliaAndroid.updateMediaSession（标题/歌手/封面/进度/状态）│
│      ├── 下载桥：<a download> 的 blob/data 导出 → FoliaAndroid.saveDownload → Download/Folia │
│      ├── 诊断面板（设置页标题栏「诊断」按钮，/__diag/logs 与实时探测）                             │
│      ├── 时间 / 电量浮层（status_overlay 偏好，右下角小胶囊）                                  │
│      └── html.folia-android 类标记                                                          │
└────────────────────────────────────────────────────────────────────────────────────────────┘
```

## 为什么这样做 / Why this design

- Folia 的网页构建假定自己运行在桌面浏览器（或带 Electron 主进程的客户端）里，依赖 `showDirectoryPicker`、持久化目录句柄、`/api/lyric-proxy` 服务端函数，以及外部 Node 音源后端。这些在纯 WebView 里都不存在。
- 因此容器在**不修改 Folia 核心逻辑**（只做少量必要的源码补丁，见 `patches/`）的前提下提供：
  1. **同源 HTTP 服务**：网页、文件桥、音源反代、诊断都在同一 origin 下，避免 CORS 与混合内容问题。
  2. **同源相对 API 基址**：构建时 `VITE_KUGOU_API_BASE=/kugou`、`VITE_QQ_API_BASE=/qq`、`VITE_FOLIA_WEB_SOURCES=[{module:"/__folia_sources/web.mjs",apiBase:"/netease"}]`。
  3. **内置 Node 运行时**：三个音源库都是 Node 服务；`libnode.so` 通过 JNI `node::Start` 运行在应用进程内，监听 127.0.0.1。
  4. **固定 origin**：端口固定 37821（顺延），否则 origin（含端口）每次都变，localStorage/IndexedDB 会像是全新安装。

## 关键实现点 / Key implementation notes

### AppServer（本地回环服务）
- 仅绑定 `127.0.0.1`；线程池处理连接；响应带 `Connection: close`。
- 反代：读取请求体（`Content-Length` 或 chunked），转发除 hop-by-hop 外的请求头（去掉 `Host`/`Connection`/`Accept-Encoding`/`Origin`/`Referer` 等），用 `HttpURLConnection` 发到目标端口，原样回写状态码、响应头与响应体。`PATCH` 在 Android 的 `HttpURLConnection` 上回退为 `POST` + `X-HTTP-Method-Override`。
- `/__fs/list|file`：相对外部存储根目录解析（防路径穿越），`file` 支持 `Range`。
- `/__diag/logs`：汇总 `NodeRuntime` 静态状态、`nodeapp/.tmp/status.json`、`nodeapp/.tmp/node.log` 尾部、代理内存日志 `PROXY_LOG`、页面 JS 侧日志 `JS_LOG`（`POST /__diag/js`）。
- `/__folia_sources/web.mjs`：由 `assets/native/web.mjs` 提供（`aapt` 会忽略以下划线开头的 assets 子目录）。

### Node 后端（nodeapp/main.js）
- `os.tmpdir()` 被钉到 `filesDir/nodeapp/.tmp`，并把 `fs`/`fs.promises` 的常用方法包一层，把字面量 `/tmp/...` 路径重映射到 `.tmp/` —— 因为 Android 没有可写的 `/tmp`，而网易云 API 的 `util/request.js` 在模块加载时就会读取 `<tmpdir>/anonymous_token`。
- 所有 console 输出（含第三方库）同时追加到 `.tmp/node.log`（≤400KB）；各服务状态与端口探针结果写入 `.tmp/status.json`。
- 三个服务在同一 Node 进程内各自监听端口；`relay-server.mjs` 复用 Folia 的 `shared/lyric*.mjs` 白名单逻辑实现 `/api/lyric-proxy`。
- 网易云：启动时设置 `global.cnIp` 并异步执行 `generateConfig()`（匿名 token、xeapi 公钥、neapi 密钥），与上游 `app.js` 的预热一致。

### shim.js
- 在 `<head>` 同步执行，早于应用 bundle。
- `showDirectoryPicker` 返回基于 `/__fs/list`、`/__fs/file` 的只读目录/文件句柄；IndexedDB 里保存的句柄在读取时重水合成新句柄对象。
- 补齐并代理 `navigator.mediaSession`：Android WebView 没有 `window.MediaSession` / `window.MediaMetadata`，垫片先安装最小 polyfill，再包装 `metadata` / `playbackState` 的 setter、`setActionHandler`、`setPositionState`，把标题/歌手/专辑/封面（http URL 或 blob 转 dataURL）/时长/进度/状态通过 `FoliaAndroid.updateMediaSession(json)` 交给原生。`playbackState` 为 `'none'` 时按页面真实 `<audio>` 元素的播放状态推断是否在播；媒体桥事件记入 `window.__foliaMediaLog` 供诊断。
- 下载桥：拦截 `URL.createObjectURL` / `revokeObjectURL` 保留 blob 一段时间，捕获 `a[download]` 的点击，用 `FileReader` 转 dataURL 交给 `FoliaAndroid.saveDownload`。
- 诊断：捕获 JS 错误、`console.error/warn`、后端 API 的失败请求与媒体桥事件；在设置窗口标题栏注入「诊断」按钮打开报告浮层（含「测试胶囊」）。

### PlaybackService / MediaSession
- `onCreate` 创建 `MediaSession` 并 `setActive(true)`，`setSessionActivity` 指向 `MainActivity`；`Callback` 把 play/pause/next/prev/stop 通过 `window.__foliaNative.onMediaAction` 回传给页面。播放时申请音频焦点（`AudioFocusRequest`，`USAGE_MEDIA` / `CONTENT_TYPE_MUSIC`），暂停/销毁时释放。
- 元数据写入 `TITLE/ARTIST/ALBUM/DISPLAY_TITLE/DISPLAY_SUBTITLE/DURATION/ALBUM_ART/ART`；状态为 `STATE_PLAYING/STATE_PAUSED` 并带位置与速率，并带一个 `PlaybackState.CustomAction`（`ACTION_TOGGLE_LYRICS`：桌面歌词 / 关闭桌面歌词，`Callback.onCustomAction(String, Bundle)` 接管）。
- 「通知栏 / 灵动胶囊显示歌词」开关（`capsule_lyrics`）开启时，`secondaryLine()` 把 `ARTIST` / `DISPLAY_SUBTITLE` 与通知正文换成当前歌词（否则为歌手 / 专辑）。
- 封面：http(s) 由原生线程下载（最多 4MB、5 次重定向、按比例缩到最大边 360px，避免 MediaSession binder 事务过大）；data: 直接解码；无封面/下载中/失败时使用中性占位封面（`placeholderArtwork()`，音符 + Folia），保证 `MediaMetadata` 始终带图；`sArtKey` 防止旧封面覆盖新歌。
- 通知：`MediaStyle.setMediaSession(token)`、`setLargeIcon(封面)`、`showActionsInCompactView(0,1,2)`、`setOnlyAlertOnce`、低重要性静音渠道 `folia_playback_v2`、`FOREGROUND_SERVICE_IMMEDIATE`（API 31+）。

### 桌面歌词 / 手机专属功能
- **桌面歌词悬浮窗**（`LyricsOverlayWindow.java`，由 `PlaybackService` 持有）：`TYPE_APPLICATION_OVERLAY` + `WRAP_CONTENT` 的纵向 `LinearLayout`，当前句（`TextView` 跑马灯）+ 下一句（0.68×，`lyrics_overlay_next` 控制显隐）；拖动时更新 `WindowManager.LayoutParams` 并写入 `lyrics_overlay_x/y`；`resetPosition()` 清掉位置回默认。`applyLockState()` 按 `lyrics_overlay_locked` 加减 `FLAG_NOT_TOUCHABLE`（锁定后点击穿透、不能拖动或点按）；`applyStyle()` 按 `lyrics_overlay_opacity`（50/70/85/100）设置 `root.setAlpha`；触摸监听区分拖动（> 6dp）与点按（≤350ms 且未移动），点按在 `lyrics_overlay_tap_play` 开启时经 `onTap` → `PlaybackService.onLyricsOverlayTap()` 切换播放 / 暂停并与页面同步。
- **样式**：`lyrics_overlay_style` JSON `{font, color, size}`；`font` 是播放器 19 个歌词样式 id（tune…diorama、still 等，旧值 sans/light/heavy/serif/mono 映射），`applyStyle()` 为每个样式设定字体族 / 粗斜体 / 字距 / 字宽 / 字号倍率 / 光晕 / 底色·圆角·描边·内边距；`color` 5 档，`size` 4 档。
- **歌词推送**：网页 `useAndroidLyricsBridge` 按播放时钟用二分查找当前/下一句非空歌词，经 `FoliaAndroid.updateLyrics(json)` → `PlaybackService.updateLyricsOverlay` 更新悬浮窗（并在 `capsule_lyrics` 开启时刷新通知 / 会话）；页面滚动等状态经 `window.__foliaLyricPublish` 调试。
- **开关入口**：播放器面板「歌词」页签顶部 `SourceTab` 的「桌面歌词」开关（`useLyricsOverlayEnabled`，经 `folia-pref` 与设置页、通知、胶囊同步）；设置 → 播放控制 →「桌面歌词」分组提供同样开关 + 样式 / 颜色 / 字号 / 下一句 / 重置位置 / 复制当前歌词。无权限时 `setLyricsOverlay(true)` 打开 `ACTION_MANAGE_OVERLAY_PERMISSION` 并置 `pendingOverlayEnable`，`onResume` 授权后自动开启。
- **其他手机开关**（均存 SharedPreferences `folia_native`，设置页经 `androidPref/setAndroidPref` 读写）：`auto_pause_unplug`（`ACTION_AUDIO_BECOMING_NOISY` 广播暂停）、`shake_skip`（加速度传感器线性加速度 > 12 m/s²，冷却 1.2s）、`status_overlay`（shim 右下角时间+电量胶囊）、`volume_key_skip`（`onKeyDown` 拦截音量键切歌）、`keep_screen_on`（播放时 `FLAG_KEEP_SCREEN_ON`，`setPlaying`/`setPref` 重算）、`capsule_lyrics`、`player_gestures`（手势钩子在 touchstart 读 pref；垂直拖动左半屏亮度 / 右半屏音量）、`haptic_feedback`（触感反馈，默认开）、`lyrics_overlay_locked` / `lyrics_overlay_opacity` / `lyrics_overlay_tap_play`（桌面歌词锁定 / 透明度 / 点按播放）、`onboarding_tour_done`（新手指引已看过）、`login_prompt_done`。
- **JS 桥新增方法**（`MainActivity.NativeBridge`）：`getPref/setPref/getAllPrefs`（备份导出）、`getMediaVolume/setMediaVolume`、`getBrightness/setBrightness`（当前窗口亮度）、`vibrate(ms)`（`VibrationEffect.createOneShot` 1–60ms）、`isIgnoringBatteryOptimizations/requestIgnoreBatteryOptimizations`（后台保活）、`hasLyricsOverlayPermission/isLyricsOverlayEnabled/setLyricsOverlay/setLyricsOverlayStyle/updateLyrics/resetLyricsOverlayPosition`、`copyText`（剪贴板）、`getBattery`、`updateMediaSession/setPlaying/getMediaSessionState/testMediaSession`、`saveDownload`、`toast`、`openExternal`、`exitApp`。
- **网页侧新增模块（1.0.1 / 1.0.2）**：`src/components/onboarding/*` + `src/stores/useOnboardingTourStore.ts`（14 步聚光新手指引，`OnboardingTourHost` 挂载在 `App.tsx`，首启自动弹出，设置 → 通用「新手指引」重播，完成写 `onboarding_tour_done`）；`src/hooks/useGlobalTouchFeedback.ts`（全局触感反馈 + WAAPI 按压缩放，`touchFeedback.css` 仅保留 `:active` 回退）；`src/hooks/useAndroidPlayerGestures.ts`（双击 / 左右滑 / 左右半屏垂直亮度音量手势 + 玻璃胶囊 OSD）；`useAndroidLyricsOverlay.ts`（桌面歌词开关 / 样式 / 透明度 / 锁定 / 点按播放的 Android 偏好同步）。
- **返回键**：`onBackPressed` 先通过 `evaluateJavascript` 查 `.st-window,[role="dialog"],[aria-modal="true"]`，有则派发 Escape（在 `document` 上派发并冒泡，Sheet 在 document 监听并 stopPropagation，设置窗口在 window 监听），否则 1.5s 内双击退出。

### 存储与权限
- `MANAGE_EXTERNAL_STORAGE`：本地曲库只读扫描共享存储（首次「添加文件夹」时引导授权）。
- `POST_NOTIFICATIONS`（Android 13+）：首次播放时请求，供播放通知/胶囊使用。
- `SYSTEM_ALERT_WINDOW`：桌面歌词悬浮窗（`Settings.ACTION_MANAGE_OVERLAY_PERMISSION` 引导授权）。
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`：设置 → 播放控制 →「后台保活（忽略电池优化）」引导加入系统白名单。
- `VIBRATE`：触感反馈（`FoliaAndroid.vibrate(ms)`）。
- `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE (≤32)`、`WRITE_EXTERNAL_STORAGE (≤28)`（导出到公共下载目录的旧系统路径）。
- 网页数据（localStorage/IndexedDB）保存在 WebView 数据目录，origin 为 `http://127.0.0.1:37821`。
- 原生偏好保存在 SharedPreferences `folia_native`（`release_notes_seen`、`entry_prompt_done`、`login_prompt_done` 以及上面的手机开关 / 桌面歌词样式与位置等）。
- 视频层视频库保存在 IndexedDB 独立表 `video_layer_videos`（Dexie schema 1.1，`name/size/type/addedAt/blob`），清理缓存不会误删。

### 原生构建
- 纯 Java，`android.useAndroidX=false`；唯一本地原生库是 CMake 构建的 `libfolia-node-bridge.so`（JNI 调 `node::Start`，把 stdout/stderr 重定向到 logcat 标签 `FoliaNode`）。
- `libnode.so`、`libc++_shared.so`、`libfolia-node-bridge.so` 以 `useLegacyPackaging false`（不压缩、页对齐）打包，仅 `arm64-v8a`。
