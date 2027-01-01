# 相对上游 Folia 的改动 / Changes vs upstream Folia

Base: `chthollyphile/folia-major` **0.8.4**, main @ `a5e21ea224109b714782c855e3498c132630b546` (2026-12-24).

所有网页端改动都保存在 [`patches/folia-0.8.4-android.patch`](../patches/folia-0.8.4-android.patch)（71 个文件，+5361 / −263 行），可用 `git apply` 重放；网易云网页模块的改动在 [`patches/folium-netease-1.0.0-selfcheck.patch`](../patches/folium-netease-1.0.0-selfcheck.patch)。

## 1. 功能删减（按维护者要求）

- **移除「思索（Ponder）」**：不再挂载 `PonderHost` 与 `UserGuideModal`，启动流程跳过思索引导；设置页 / 帮助页 / 命令面板里的思索条目移除（`App.tsx`、`HelpPage.tsx`、`settingsNavModel.ts` 等）。
- **移除「速记簿（Scratchpad）」**：不再挂载 `ScratchpadHost` / `SongNotePinHost`；曲库套件去掉 `collect` 能力（`bravais/entry.ts`、`grid/entry.ts`、`bravaisSeamQuickCells.ts` 等）；命令面板、队列面板、壁纸工具栏、搜索页、首页模型里的入口一并去掉；首页设置里残留的三个速记簿选项从设置搜索中隐藏。

## 2. 手机界面适配

- **设置页两列**：`kit.css` 的 `.st-two-col` 多列布局（< 700px 退回单列），设置弹窗外边距 / 高度 / 内边距按手机横屏压缩，`@media (max-height: 520px)` 下页头、行高（≥44px）、组间距紧凑化。
- **设置页内容裁剪**：安卓应用（`window.FoliaAndroid` 存在）隐藏「快捷操作（键盘快捷键）」与「开发者」两页；通用页隐藏窗口按钮行；播放页隐藏鼠标光标两行与 OBS 歌曲卡片行；图形页隐藏 Linux 专用 glow 修复。
- **播放页面板放大**：`PanelShell` 宽度 `360px → min(600px, 100vw − 2rem)`，顶部留白 56→12px，把手净空 60→46px。
- **首页窄书脊收窄**：`BRAVAIS_SEAM_HOME_WIDTH 120→92`、`BRAVAIS_SEAM_SPINE_WIDTH 64→44`，`bravaisHome.css` 末尾追加紧凑尺寸覆盖（图标、按钮、头像、内边距缩小）。
- **触屏基础样式**（`src/index.css`，仅 `html.folia-android`）：禁止整页回弹、去点击高亮、界面文字默认不可选（输入框等除外）、去长按菜单、4px 细滚动条、`touch-action: manipulation`；`max-height: 420px` 时缩小 `.text-3xl~6xl` 超大标题。
- **视口**：`index.html` viewport 增加 `maximum-scale=1.0, user-scalable=no, viewport-fit=cover`；WebView 关闭缩放控件。

## 3. 首次启动引导与设置持久化

- 新增 `src/utils/platform.ts`：`isAndroidApp()`、`androidPref()/setAndroidPref()`（桥接原生 SharedPreferences）。
- **「版本更新」与「点击播放后进入哪个视图（含选择资料库界面）」只在第一次打开时出现**：`useStartupExperienceGate.ts` 读取原生标记 `release_notes_seen` / `entry_prompt_done`，`PlaybackEntryViewPrompt.tsx` 关闭时写入 `entry_prompt_done=1`。标记存在原生，即使 WebView 存储被清空也不会重复弹。

## 4. 在线音源自检放行（网页端 + 网易云模块）

- 应用内在线音源都使用同源相对路径（`/kugou`、`/qq`、`/netease`），由本地回环服务反代到设备上的 Node 后端。原版网页音源在移动端 UA 下会把指向 `127.0.0.1` 的 API 误判为「错配的本地地址（ELOOPBACK）」，导致登录窗一闪而过。
- `sources/qq/core/qqSelfCheck.ts`：`isMisplacedLoopbackApi` 对与页面同源的 API 直接放行。
- `folium-netease/netease/core/neteaseSelfCheck.ts`：同样的 3 行放行逻辑（见对应补丁）。

## 5. 安卓容器侧（本仓库新代码，不修改 Folia）

- 本地回环 HTTP 服务（`AppServer`）：静态资源、`/__fs/*` 文件桥、`/kugou` `/qq` `/netease` `/api/lyric-proxy` 反向代理（任意方法）、`/__folia_sources/web.mjs` 网页音源模块、`/__diag/*` 诊断。
- 固定回环端口 `37821`（顺延 12 个，再不行回退随机），让 WebView 的 origin 固定，localStorage / IndexedDB 得以持久化（登录状态、设置、本地曲库）。
- `shim.js`：`showDirectoryPicker` 只读目录句柄、IndexedDB 句柄重水合、MediaSession 桥（元数据/封面/进度/控制）与 WebView 缺失的 Media Session API polyfill（`window.MediaSession` / `window.MediaMetadata` / `navigator.mediaSession`；`playbackState` 为 `'none'` 时按真实 audio 元素状态推断是否在播，`window.__foliaMediaLog` 记录媒体桥事件）、下载桥（blob 导出保存到 `Download/Folia`）、应用内诊断面板（「诊断」按钮注入设置窗口标题栏，不再占用右侧悬浮标签）、`html.folia-android` 标记。
- `NodeRuntime` + `node_bridge.cpp`：首次启动解压 `nodeapp.zip`，通过 JNI 调 `node::Start` 在应用进程内启动 Node 22。
- `PlaybackService`：前台播放服务、系统 `MediaSession`（标题/歌手/专辑/封面/状态/进度/控制回调、音频焦点、无封面时的占位封面）与 `MediaStyle` 通知；适配 Honor 灵动胶囊、vivo 原子岛、OPPO 流体云、小米超级岛等。
- `MainActivity`：沉浸式全屏、强制横屏、系统文件选择器、SharedPreferences 桥、下载保存、返回键映射、通知权限请求；不在 `onPause/onResume` 暂停 WebView（修复暂停后无法继续播放、后台媒体控制异常）。

## 6. 安卓触控 UI 与组件打磨（0.8.4-android.21）

- **设置窗口**：Android 上始终使用紧凑顶栏（40px 菜单 / 关闭按钮 + 40px 搜索框）并占满屏宽，不再在 768px 以上退回 212px 侧栏挤压内容；设置内容区从 600px 宽起即为双列（每列约 282–358px），`html.folia-android .st-settings-window` 强制列布局。
- **组件触控尺寸**：选项卡片 16px 圆角 + 轻阴影；设置行最小高度 48px；页签 42px 高、激活下划线加粗；分段控件 34px；设置按钮 36px（quiet 32px）；下拉触发 38px、选项 36px；滑块 22px 拇指 + 4px 轨道、34px 触控高度；开关与信息图标加透明点击热区；菜单项 40px、筛选 Chips 36px；对话框关闭 / 底部按钮 38px。
- **信息架构**：帮助页在 Android 上隐藏桌面键盘快捷键表；紧凑顶栏抽屉加宽至 288px、分类行高 44px；底部留白与滚动条细化。
- **滚动高亮修复**：双列布局下同一高度有多个分组，`useSettingsScrollSpy` 改为优先取 DOM 顺序中第一个跨过激活线的分组（单列行为不变），页签初始高亮不再跳到右侧分组。
- **主页书脊**：工具按钮 34px（紧凑）/ 36px，分组按钮内边距加大，增加按压反馈。
- **新增类名钩子**（仅用于 Android CSS，不影响桌面/网页行为）：`st-tabs` / `st-tab-btn` / `st-tab-mark`、`st-seg` / `st-seg-btn`、`st-toggle` / `st-toggle-knob`、`st-btn` / `st-btn-quiet`、`st-info-btn`、`st-search-field` / `st-search-clear`、`st-compact-nav` / `st-nav-btn`、`st-select-trigger` / `st-select-option` / `st-select-menu`、`st-menu-item`、`st-chips` / `st-chip`、`st-settings-window` / `st-content-scroll` / `st-page-summary`、`st-sheet-close` / `st-sheet-btn`；自定义下拉紧凑项行高 30→36px（同步 `COMPACT_METRICS`）。
- 版本 `0.8.4-android.21`（versionCode 21）；重新构建 `assets/www` 与 APK。

## 7. 视频层：持久化视频库 + 多视频随机切换（0.8.4-android.22）

- **持久化视频库**（Android 应用 / 不支持 File System Access 的环境）：
  - `AppDatabase` 新增 Dexie schema `1.1`，独立对象仓库 `video_layer_videos`（`id, addedAt`，记录含 `name/size/type/addedAt/blob`），与缓存表分开，清理歌词/封面/缓存不会误删视频；已有数据库从 1/0.9 无损升级。
  - 新增 `src/services/videoLayerLibrary.ts`：列出、保存、读取 Blob、删除；`pickVideoLayerFiles()` 使用 `<input type=file multiple accept=video/*>` 一次选多个视频。
  - `useVideoLayerSettingsStore` 增加 `libraryMode / videoLibrary / activeVideoId / randomVideoEnabled` 与 `addLocalVideos / selectLocalVideo / removeLocalVideo / switchToRandomVideo / setRandomVideoEnabled`；视频以 Blob 存入 IndexedDB，启动时由 `ensureVideoLayerFileRestored()` 自动恢复上次当前视频（本地仅保存元数据与当前 id）；桌面 Chromium 原来的单文件句柄逻辑保持不变。
  - 存储不足（`QuotaExceededError`）单独识别并提示；对象 URL 延迟 1.6s 释放以支持淡出过渡。
- **播放页设置（视频层分组）**：移除单文件「选择视频」在 Android 上的会话级限制，改为「视频库」：`添加视频`（可多选，保存后自动启用并设为当前）、每个视频一行（文件名、大小、「当前」标签、设为当前按钮、删除按钮）、`随机切换` 开关（至少 2 个视频时可用）；添加成功/部分失败/空间不足通过状态提示反馈。
- **播放层**：`VideoLayer` 用双 `<video>`（当前 + 上一段残影）实现 650ms 淡入淡出切换，封装层透明度实时跟随「不透明度」设置；在随机模式、视频层开启、已保存 ≥2 个视频且音乐播放中时，按 45–90 秒随机间隔切换到另一个随机视频（暂停/隐藏时停止计时）。
- 新增 i18n 文案（zh-CN / en / in / vi 键齐全），版本 `0.8.4-android.22`（versionCode 22）。
- 验证：headless Chrome (800×360) 真页面操作：添加 `beach.mp4` + `city.mp4` → IndexedDB 出现 2 条记录、设置列表显示 2 行与「当前」标签、Toast「已保存 2 个视频」；刷新页面后仍显示 2 个视频并恢复当前选择；点「设为当前」切换成功；删除非当前视频后 IndexedDB 与列表剩余 1 条。`tsc` 无新增错误。

## 8. Android 手机专属实用功能：睡眠定时器、拔出耳机自动暂停、摇一摇切歌（0.8.4-android.23）

- **设置 → 播放控制 →「手机（Android）」**（仅 APK 内显示，桌面/网页不出现）：
  - **睡眠定时器**：复用原有 `useSleepTimerStore` / `useSleepTimer`（此前只有桌面命令面板有入口）。两行：开关 + 时长滑块（5–240 分钟，5 分钟步进，默认 15）；开启后显示实时剩余时间（`m:ss`，超 1 小时 `h:mm:ss`），到点自动暂停播放；修改时长会重新计时；时长写入 `sleep_timer_hours/minutes`。
  - **拔出耳机时自动暂停**（默认开）：原生 `PlaybackService` 用 `ACTION_AUDIO_BECOMING_NOISY` 广播（Go 版本 `registerReceiver`，Android 13+ 带 `RECEIVER_NOT_EXPORTED`），服务存活且正在播放时把 `sPlaying=false`、刷新 MediaSession 并 `onMediaAction('pause')` 给网页；开关存 SharedPreferences `auto_pause_unplug`。
  - **摇一摇切歌**（默认关）：`MainActivity` 注册加速度传感器（仅前台且开关打开时监听，`onPause` 注销），低通重力估计后的线性加速度超过 12 m/s² 触发，冷却 1.2 秒，触发 `onMediaAction('next')` 并弹 Toast「已切到下一首」；开关存 `shake_skip`，`setPref` 时即时生效。
  - 两个开关状态存在应用 SharedPreferences（`folia_native`），通过 `FoliaAndroid.getPref/setPref` 读写（新增 `useAndroidSwitch` 钩子）；`OPTIONS` 同步注册，设置搜索可搜到；四个语言文件补全文案。
- 顺带修正 `MainActivity.VERSION`（诊断报告里的版本号此前停在 `0.8.4-android.18`）→ `0.8.4-android.23`。
- 验证：`tools/test_android_phone_settings.cjs`（headless Chrome 800×360 真页面）：新分组页签出现、默认值正确（睡眠关 / 自动暂停开 / 摇一摇关 / 时长 15 分钟）；开启睡眠定时器后 15 分钟倒计时生效并在 3 秒内递减（14:59→14:56）；拖到 45 分钟重新计时（44:59）且 `sleep_timer_minutes=45`；关闭后提示恢复；摇一摇开关写入 `shake_skip=1`；自动暂停开关写入 `auto_pause_unplug=0/1`。`tsc` 无新增错误。
- 输出 `outputs/Folia-Android-0.8.4.apk`（160,964,873 字节，versionCode 26）；APK 内 JS 含 `androidPhoneSettings`，dex 含 `shake_skip` / `auto_pause_unplug` / `BECOMING_NOISY` / `0.8.4-android.26`。

## 9. 播放速度、时间/电量浮层、视频随机切换改为「播完一首歌后切换」（0.8.4-android.24）

- **播放速度（设置 → 播放控制 →「手机（Android）」）**：Chips 0.5× / 0.75× / 1× / 1.25× / 1.5× / 2×，写入 `localStorage.playback_speed`（新 store `src/stores/usePlaybackSpeedStore.ts`）。`usePlaybackAudioBridge` 把速度写到音频元素的 `defaultPlaybackRate`（换歌自动保持）和 `playbackRate`，并在 `loadstart/loadedmetadata/play` 时重申、`ratechange` 被改回时（如自动过渡的变速结束恢复 1×）在非 1× 时纠正。音调由浏览器 `preservesPitch` 默认保持。`syncMediaSession` 读取 `audio.playbackRate`，通知/胶囊的播放速率随之同步。
- **显示时间与电量（默认关）**：`MainActivity.NativeBridge` 新增 `getBattery()`（读 `ACTION_BATTERY_CHANGED` 粘性广播，返回 0–100 或 -1）；`setPref('status_overlay')` 通过 `CustomEvent('folia-pref')` 通知网页。`shim.js` 末尾新增状态浮层：开启时在右下角显示 `HH:MM · 电量%` 小胶囊（`pointer-events:none`，不挡触摸，z-index 2147483000），每 10 秒更新；关闭即移除；开关持久化在 SharedPreferences `status_overlay`。设置行同样由 `useAndroidSwitch` 驱动。
- **视频层随机切换改为「每播完一首歌之后再切换」**（按用户要求，替换 v22 的 45–90 秒定时器）：
  - `VideoLayer` 去掉定时切换；改为在「上一首非空 → 换到新歌」时、以及单曲循环/重播的时钟回绕（`currentTime` 从 ≥5s 跳回 ≤1.5s）时触发一次随机切换；两条信号同时到达时用 1.2 秒冷却去重，只切一次。
  - 歌曲身份用 `getPlaybackSongKey`（`utils/appPlaybackGuards`）比较，而不是对象引用：自动过渡释放 `transitionDisplay` 时同一首歌会以新对象出现，不会因此再切一次。
  - 刚启动/恢复后的第一首歌保留用户已选的视频；新歌切换尚未进入播放时挂起，进入 PLAYING 后再切；窗口隐藏（`paused`）期间挂起，恢复后执行；关闭再打开「随机切换」时以当前歌曲重新计基线，不会一开就换。
  - 文案 `videoLayerRandomDesc`（四语言）："每播完一首歌后，随机换一个已保存的视频（至少保存 2 个后可用）。" / "After each song finishes, switch to a random saved video (needs at least 2 saved videos)."
- 验证：`tools/test_android_phone_settings.cjs` 增加播放速度与浮层开关断言：Chips 默认 1×；点 1.5× → `playback_speed=1.5` 且仅 1.5× 选中；点回 1× → `1`；浮层开关写入 `status_overlay=1/0`。`tools/test_status_overlay.cjs` 加载真实 `shim.js`：关时无元素；`status_overlay=1` 重载后出现 `21:23 · 86%` 于 [709,332,81,20]（800×360 屏幕右下角）、`pointer-events:none`、点击穿透；`folia-pref` 事件可即时隐藏/显示。`tsc` 无新增错误。
- 说明：视频随机切换的触发依赖播放状态与歌曲变化，自动化环境无真实播放，未做端到端触发验证；逻辑已按上述条件实现并经过类型检查与构建。
- 版本 `0.8.4-android.24`（versionCode 24）；`MainActivity.VERSION` 改为 `0.8.4-android.24`。

## 10. 帮助页按 Folia-mobile 重写 + 检查更新（0.8.4-android.25）

- 需求：按 Folia-mobile 项目重写帮助页（原帮助页是上游 Folia 的「版本更新 / 遇到问题？/ Discord / QQ 群」与「非官方构建」提示，不适用于本移植版），并「继续加实用功能」。
- `HelpPage.tsx`：`isAndroidApp()` 时渲染新的 `AndroidHelpPage`（桌面/网页分支保持上游原样）。
  - 保留「版本更新」入口卡片（打开原发布说明）。
  - 新增「使用指南」分组（6 条图文行）：在线音源与首次启动、登录与本地数据、本地音乐、播放页视频层、手机专属功能、遇到问题（诊断报告）。
  - 新增「项目与反馈」分组：问题反馈（GitHub Issues）、下载新版本（GitHub Releases）、上游项目（chthollyphile/folia-major）、开源许可（AGPL-3.0，链接到仓库 LICENSE）；通过 `openOutsideLink` → `window.open`，APK 的 `shouldOverrideUrlLoading` 会用系统浏览器打开。
  - 「版本」卡片：版本行 `Folia-mobile 0.8.4-android.26 · Folia 0.8.4`（来自 `FoliaAndroid.getInfo().version`）+ 复制；设备行 `HONOR ELZ-AN00 · Android 15 · arm64-v8a`（model / sdk → Android 版本 / abi，可复制）；Folia-mobile 专属「非官方安卓移植」说明（替换上游的非官方构建提示）；「项目：`wanqiu-lhr/Folia-mobile`」。
  - 去掉：遇到问题？AI 帮助弹窗入口、Discord、QQ 群、FoundUpdateRow / ChinaDrivesRow（桌面更新器）。
  - 新增「检查更新」行：点击 `fetch('https://api.github.com/repos/wanqiu-lhr/Folia-mobile/releases/latest')`（12s 超时），用 `-android.N` 构建号与当前版本比较 → 「已是最新版本」/「发现新版本 {{version}}」+「下载新版本」（打开最新 Release 的 APK 资源 URL）/ 失败提示（可到下方 Releases 手动查看）。
- 文案：`help` 段新增 `mobile*` 键 31 个（zh-CN / en / in / vi）。
- 验证：`tools/test_help_page.cjs`（headless Chrome 800×360，FoliaAndroid stub 带 getInfo）：帮助页标题/分组/按钮正确；版本卡显示 `Folia-mobile 0.8.4-android.24 · Folia 0.8.4`（测试 stub 版本）与设备行；检查更新三种状态（fetch 挂掉 → 失败提示；返回 `v0.8.4-android.24` → 已是最新；返回 `v0.8.4-android.99` → 发现新版本 + 下载新版本按钮）；截图 3 张检查布局。`tsc` 无新增错误。
- 事故与恢复：一次本地化脚本因 `io.open(..., newline='\\n')` 写错把 `zh-CN.ts` 截断为 0 字节；用 `git show HEAD:` 取回上游原文 + `git apply --include=src/i18n/locales/zh-CN.ts` 重放 `patches/folia-0.8.4-android.patch`（v24 状态）后重新插入新键恢复，行数与 keys 校验一致。教训：修改大语言文件的脚本先写文件再运行，不要在内联 heredoc 里叠转义。
- 版本 `0.8.4-android.26`（versionCode 26，`MainActivity.VERSION` 同步），54 个网页文件 +1968 / −263 行。
- 输出：`outputs/Folia-Android-0.8.4.apk`（160,973,124 字节，sha256 d300e4f5…31b86），APK 内 JS 含 mobileBuildNotice / mobileUpdateFound / `wanqiu-lhr/Folia-mobile`，dex 含 `0.8.4-android.26`。

## 11. 5 个手机实用功能：音量键切歌 / 媒体音量滑块 / 睡眠定时增强 / 备份恢复 / 返回键优先关弹窗（0.8.4-android.26）

- 需求：用户要求「增加 5 个实用功能」。
- **音量键切歌**（开关 `volume_key_skip`，默认关）：`MainActivity.onKeyDown` 在开关打开时拦截 `VOLUME_UP/DOWN`，分别发 `onMediaAction('next'/'prev')` 并 Toast「下一首 / 上一首」；关闭时音量键照常。
- **应用内媒体音量滑块**：`NativeBridge.getMediaVolume()` / `setMediaVolume(int percent)`（`AudioManager.STREAM_MUSIC` 的 0–100% 映射）；PlaybackPage 的 `AndroidMediaVolumeRow` 读取初值并拖动调用 `setMediaVolume`（读取失败显示「无法读取当前音量」）。
- **睡眠定时器增强**：`AndroidSleepTimerRows` 增加常用时长 Chips（15/30/60/90/120 分钟，写入原 `sleep_timer_hours/minutes`）与「播完当前歌曲后暂停」开关。后者在 `useSleepTimerStore` 新增 `sleepTimerAfterTrack`（localStorage `sleep_timer_after_track`，一次性）；`App.tsx` 的 `onEnded` 在淡出判断之后、进入 `handleNextTrack` 之前检查该标志：为真则清零、`pausePlayback()`、提示 `notifications.sleepAfterTrackPaused` 并 return（不再续播）。单曲循环走 `<audio loop>` 不触发 `onEnded`，文案中已说明不生效。
- **设置备份与恢复**（新 `src/services/androidSettingsBackup.ts`，设置 → 播放控制 →「备份与恢复」分组，`AndroidBackupRows`）：
  - 导出：收集 localStorage（过滤敏感键名 `token|cookie|session|login|...` 与超过 120,000 字符的值）与原生偏好（新增 `NativeBridge.getAllPrefs()` 读 `folia_native`），JSON 形如 `{format:'folia-mobile-settings',version:1,app:'Folia-mobile',exportedAt,web,android}`；用 blob + `<a download>` 下载 `folia-mobile-settings-<YYYYMMDD-HHMMSS>.json`（APK 内由 shim 转存到 下载/Folia）。
  - 恢复：行内隐藏 `<input type=file accept=".json" data-folia-backup>` → 读取文本、校验 format/version、写回 localStorage 并逐项调用 `FoliaAndroid.setPref`，提示恢复数量后 900ms 自动 `location.reload()`。
  - 不含：登录状态/令牌、本地曲库、封面与已保存视频（IndexedDB）。
- **返回键优先关弹窗**：`MainActivity.onBackPressed` 先 `evaluateJavascript` 查 `.st-window,[role="dialog"],[aria-modal="true"]`，存在则只发 Escape 键（不弹「再按一次退出」、不累计双击）；不存在才走原来的双击退出（`handleBackExit`）。
- 验证：`tools/test_v26_features.cjs`（headless 800×360 stub：getMediaVolume=40 / setMediaVolume 记账 / getAllPrefs 来自 `__pref_*`）：媒体音量 40% → 拖到 70% 调用 setMediaVolume(70)；音量键切歌开关写 `__pref_volume_key_skip=1`；预设 30 分钟 → h=0/m=30，90 分钟 → h=1/m=30 且仅 90 分钟选中；「播完当前歌曲后暂停」写 `sleep_timer_after_track=1`；导出 `folia-mobile-settings-*.json`（24 个 web 键含 playback_speed/睡眠时长，无 cookie/token，android 含 volume_key_skip）；把备份改 speed=1.5/分钟=45/shake_skip=1 后经隐藏 input 导入 → localStorage 与 pref 恢复并自动刷新，重新打开设置显示 1.5× 选中、45 分钟、播完暂停开。`tsc` 无新增错误。音量键/返回键是原生交互，未在真机验证。
- 版本 `0.8.4-android.26`（versionCode 26；`MainActivity.VERSION` 同步），56 个网页文件 +2399 / −263 行。
- 输出：`outputs/Folia-Android-0.8.4.apk`（162,636,736 字节，sha256 3c046345…c514）；APK 内 JS 含 androidBackupExported / sleep_timer_after_track / volume_key_skip，dex 含 volume_key_skip / getMediaVolume / setMediaVolume / getAllPrefs / 0.8.4-android.26。

## 12. 播放历史、桌面悬浮歌词、播放页手势（0.8.4-android.27）

- **播放历史**（`stores/usePlayHistoryStore.ts`，localStorage `play_history_v1`，最多 100 条）：记录每首开始播放的歌（`getPlaybackSongKey` 去重、置顶），设置 → 播放控制 →「手机（Android）」→「播放历史」打开列表，点歌重新播放（`requestReplay` → App 用 `playSong(song, [song], false)` 起播），可单条移除与清空。
- **桌面悬浮歌词**（`LyricsOverlayWindow.java` + `hooks/useAndroidExtras.ts` 的 `useAndroidLyricsBridge` / `pickLyricLines`）：把当前句 + 下一句推给原生 `updateLyrics`；`TYPE_APPLICATION_OVERLAY` 悬浮窗，当前句跑马灯、下一句小字，可拖动并记忆位置（`lyrics_overlay_x/y`）；首次开启无权限时跳系统「显示在其他应用上层」页，返回自动开启；通知第 4 个动作 `ACTION_TOGGLE_LYRICS` 切换，`folia-pref` 事件同步设置页开关；`AndroidManifest` 增加 `SYSTEM_ALERT_WINDOW`，新增 `res/drawable/ic_lyrics.xml`。
- **播放页手势**（`hooks/useAndroidPlayerGestures.ts`，仅 `view==='player'`）：双击空白处切换播放/暂停，左滑下一首、右滑上一首；从按钮 / 链接 / 输入框 / 滑块 / 开关 / 页签 / 对话框 / 设置窗口起手、竖向拖动、长按都忽略；调试记录 `window.__foliaGestures`。
- 版本 `0.8.4-android.27`（versionCode 27）。

## 13. 桌面歌词样式与胶囊歌词、音乐账号与登录提示、5 个手机新功能（0.8.4-android.28）

- **桌面歌词样式与播放器一致**：`PlaybackPage.tsx` 的 `LYRICS_STYLES` 改为播放器 19 个歌词样式（调谐 / 商籁 / 凝彩 / 绘光 / 花火 / 町景 / 雾笺 / 隐喻 / 流光 / 心象 / 云阶 / 浮名 / 倾诉 / 回环 / 莫奈 / 时计 / 群唱 / 镜台 / 静止，标签复用 `ui.visualizer*` 键，默认流光，旧的 sans/light/heavy/serif/mono 自动映射）；`LyricsOverlayWindow.applyStyle()` 为每种样式定义字体族、字重/斜体、字距、字宽、字号倍率、光晕半径、底色/圆角/内边距（镜台=大字距+方块底、回环=细体+描边圆环胶囊、时计=等宽+方正深底、绘光=细体强光晕无底等）。
- **设置里登录音乐账号**：`GeneralPage.tsx` 新增 Android 专用分组「音乐账号」（`id=androidMusicAccounts`，已注册 OPTIONS 可搜索），每平台一行（PlatformMark + 名称 + 已登录昵称 / 未登录 / 已失效 / 检查中 + 登录 / 重新登录 / 账号按钮），点击 `openLoginWindow(providerId)` 打开原登录窗口；订阅 `omni.subscribeProviders` 与账户 store 实时刷新。
- **首次打开提示登录**：`components/login/AndroidLoginPrompt.tsx`（`login_prompt_done` 只提示一次；等原有首启弹窗 / 登录窗 / 其他弹窗关闭后再出现；已登录则静默跳过；「去登录」打开登录窗口，「暂不登录」或 Esc 关闭；登录成功自动消失）。
- **5 个新功能**：
  1. 通知栏 / 灵动胶囊显示当前歌词（`capsule_lyrics`，默认关）：`PlaybackService.secondaryLine()` 在开启且当前句非空时作为 METADATA ARTIST / DISPLAY_SUBTITLE 与通知正文，`updateLyricsOverlay` 检测到当前句变化时 `refreshCapsuleLyrics()`；
  2. 播放时保持屏幕常亮（`keep_screen_on`，默认开）：`setPlaying` 按 `playing && pref` 控制 `FLAG_KEEP_SCREEN_ON`，`setPref` 即时重算；
  3. 桌面歌词「显示下一句」开关（`lyrics_overlay_next`，默认开）与「重置位置」（桥 `resetLyricsOverlayPosition` → `LyricsOverlayWindow.resetPosition()` 清 x/y 回默认位）；
  4. 播放页手势开关（`player_gestures`，默认开）：手势钩子在 touchstart 时读取 pref；
  5. 「复制当前歌词」（桥 `copyText` → 原生 ClipboardManager；无歌词复制「歌名 - 歌手」）。
- **修复**：`MainActivity` 返回键/关闭弹层用的 Escape 事件改在 `document` 上派发（bubbles）——此前派发在 `window`，监听 `document` 的 Sheet（登录窗口、列表弹层）收不到，现在 Sheet 处理后会 stopPropagation，设置窗口（监听 window）仍能收到。
- 版本 `0.8.4-android.28`（versionCode 28）。

## 14. 桌面歌词开关移入播放器「歌词」页签；通知 / 胶囊控制桌面歌词（0.8.4-android.29）

- 去掉右侧悬浮按钮（删除 `AndroidLyricsOverlayButton.tsx` 与 `.folia-lyrics-fab` 样式），改为在播放器面板的 **「歌词」页签** 顶部（`SourceTab.tsx`，在线 / 本地 / Navidrome 歌曲共用）新增 Android 专用「桌面歌词」开关行（复用 `useLyricsOverlayEnabled`，状态与设置页、通知、胶囊经 `folia-pref` 同步）；行提示指向 设置 → 播放控制 → 桌面歌词 调整样式。
- 灵动胶囊 / 通知控制：`PlaybackService.applySession()` 为 `PlaybackState` 增加 CustomAction（`ACTION_TOGGLE_LYRICS`，名称「桌面歌词 / 关闭桌面歌词」，图标 `ic_lyrics`），`MediaSession.Callback.onCustomAction(String, Bundle)` 接管；新增 `toggleLyricsOverlayFromControl(Context)` 统一通知动作与自定义动作的开关逻辑（无权限 Toast 指引授权），`setLyricsOverlayEnabled` 刷新会话与通知按钮文字。
- 版本 `0.8.4-android.29`（versionCode 29）。

## 15. 1.0.0 正式版

- 版本号改为 **`1.0.0`**（`versionName "1.0.0"`，`versionCode 30`，`MainActivity.VERSION = "1.0.0"`），整合 android.1–29 全部功能。
- 帮助页「检查更新」改为按版本号数字逐段比较（`v1.0.0`、`v1.0.1`…；旧标签 `v0.8.4-android.N` 仍可正确比较），修复 1.0.0 下无法识别自身为最新版本的问题。
- 更新中英双语项目简介、发布说明与文档；补丁（62 个文件，约 +3742 / −264 行）含全部新增文件（`AndroidLoginPrompt.tsx`、`useAndroidExtras.ts`、`useAndroidLyricsOverlay.ts`、`useAndroidPlayerGestures.ts`、`usePlayHistoryStore.ts` 等）。

## 16. 1.0.1：桌面歌词锁定 / 透明度 / 点按播放、后台保活、播放页亮度音量手势（versionCode 31）

- **桌面歌词锁定（点击穿透）**：新偏好 `lyrics_overlay_locked`（默认关）。设置 → 播放控制 → 桌面歌词新增「锁定桌面歌词（点击穿透）」开关；播放器「歌词」页签在桌面歌词开启时显示同一开关（`SourceTab.tsx`）。`LyricsOverlayWindow.applyLockState()` 在 `WindowManager.LayoutParams` 上加减 `FLAG_NOT_TOUCHABLE` 并 `updateViewLayout`；锁定时不拦截触摸、拖动与点按失效。`MainActivity.setPref` 对 `lyrics_overlay_locked` 触发 `PlaybackService.refreshLyricsOverlayStyle()`。
- **桌面歌词透明度**：新偏好 `lyrics_overlay_opacity`（`'50' / '70' / '85' / '100'`，默认 `'100'`）。设置里 4 档 Chips；`LyricsOverlayWindow.applyStyle()` 读取后 `root.setAlpha(pct / 100f)`（文字与底色一起变淡）。
- **桌面歌词点按播放 / 暂停**：新偏好 `lyrics_overlay_tap_play`（默认开）。`LyricsOverlayWindow` 触摸监听区分拖动（移动超过 6dp）与点按（≤350ms 且未移动）：点按经构造参数 `onTap` → `PlaybackService.onLyricsOverlayTap()`（翻转 `sPlaying`、`applySession()`、`sendToPage("playpause")`），与通知按钮 / 手势一致；拖动仍移动位置并保存坐标。
- **后台保活（忽略电池优化）**：`AndroidManifest.xml` 增加 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`；JS 桥新增 `isIgnoringBatteryOptimizations()`（`PowerManager`）与 `requestIgnoreBatteryOptimizations()`（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + `package:` Uri，失败回退 `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`）。设置 → 播放控制 →「手机（Android）」新增「后台保活（忽略电池优化）」行：未加入显示「去设置」，已加入显示「已忽略电池优化」，监听窗口 focus / visibilitychange 刷新；诊断报告新增 `batteryOptimization` 行（`shim.js`）。
- **播放页手势扩展（亮度 / 音量）**：`useAndroidPlayerGestures.ts` 新增 `touchmove` 跟踪：垂直拖动（≥18px 且 |dy| > 1.4|dx|）左半屏调屏幕亮度、右半屏调媒体音量（屏高 85% 约对应 0→100%），屏中显示「亮度 xx% / 音量 xx%」OSD（约 700ms 后自动隐藏）；不触发双击 / 切歌；从可滚动容器内起手的垂直拖动放行给页面滚动。JS 桥新增 `getBrightness()`（优先窗口亮度，否则系统亮度换算 0–100）与 `setBrightness(int)`（仅改当前窗口 `screenBrightness`）。
- 版本 `1.0.1`（versionCode 31）；四语言新增 12 个键：`androidLyricsOpacity*`、`androidLyricsLock*`、`androidLyricsLockPanelHint`、`androidLyricsTapPlay*`、`androidBatteryOptimization*`。

## 17. 1.0.2：新手指引、触感反馈、动效优化（versionCode 32）

- **新手指引（14 步聚光引导）**：首次启动且无其它启动弹窗、界面就绪约 0.9 秒后自动开启；蒙层压暗 + 聚光框（阴影挖洞 + 强调色描边 + 脉冲）+ 卡片（进度条、「第 x / 14 步」、步骤圆点、上一步 / 下一步 / 跳过；键盘 ← → Esc Enter）。步骤：欢迎 → 首页资料库 → 搜索 → 墙面与探索 → 设置入口 → 设置总览 → 桌面歌词 → 播放页手势 → 后台保活 → 触感反馈 → 动效设置 → 播放页 → 播放页手势速查 → 准备就绪。涉及设置的步骤自动打开对应子页（播放控制 / 图形与动效），播放页步骤自动切到播放页、结束时回到首页；每步先 `scrollIntoView` 再测量，目标不可测量时退化为居中卡片。
  - 新文件：`src/components/onboarding/onboardingPrefs.ts`、`tourSteps.ts`、`tourNavigation.ts`、`OnboardingTour.tsx`、`OnboardingTourHost.tsx`、`onboardingTour.css`、`src/stores/useOnboardingTourStore.ts`；`App.tsx` 挂载 `<OnboardingTourHost />` 并通过 `useRegisterTourNavigation` 注入 `navigateToHome / navigateToPlayer`。
  - 完成或跳过写偏好 `onboarding_tour_done=1`（Web 为 localStorage `folia_onboarding_tour_done`），之后不再自动弹出；**设置 → 通用 → 新手指引 →「重新观看」** 可重播（不重置首启标记）。
- **触感反馈**：新偏好 `haptic_feedback`（默认开），设置 → 播放控制 → 手机（Android）新增「触感反馈」开关；全局 `pointerdown`（touch / pen）命中按钮 / 开关 / 页签等控件时调用 `FoliaAndroid.vibrate(8)`（40ms 节流；引导界面内与 `[data-no-haptic]` 内不触发），无桥接时退回 `navigator.vibrate`。原生 `MainActivity.NativeBridge.vibrate(int ms)` 使用 `VibrationEffect.createOneShot`（1–60ms）；`AndroidManifest.xml` 增加 `VIBRATE` 权限。
- **动效优化**：
  - 全局按压缩放 `useGlobalTouchFeedback.ts`：Web Animations API 动画独立 `scale` 属性，按下 120ms 缩到 0.94，松手从当前计算值 240ms 弹性回弹（快速点按不跳变），`uiMicroMotion` 减弱动效时关闭；`touchFeedback.css` 只保留 `:active` 静态回退。
  - 手势 OSD 升级（`useAndroidPlayerGestures.ts`）：玻璃胶囊（backdrop-blur、999px 圆角、内阴影）、亮度 / 音量 SVG 图标、标签 + 实时进度条；出现淡入 + 缩放、隐藏先淡出回缩再 `display:none`，减弱动效时无过渡；`textContent` 仍为「亮度 xx% / 音量 xx%」。
  - 引导自身动画（蒙层淡入、聚光框缓动、卡片入场、进度条）遵守 `data-reduce-motion` 的 `uiMicroMotion` / `transitionOverlay` 面。
- 版本 `1.0.2`（versionCode 32）；四语言新增 41 个键（`androidHapticFeedback*`、`onboardingTour*` 等）。

## 版本记录

| versionName | 说明 |
|---|---|
| 0.8.4-android.1 | 首个可运行封装：WebView + 本地服务 + 目录句柄 shim，加载出 Folia 首页 |
| 0.8.4-android.2 | 去思索、删速记簿、强制横屏、沉浸全屏、设置两列、播放面板放大 |
| 0.8.4-android.3 | 内置 Node 22 运行时 + 酷狗/QQ/网易云三后端 + 网易云网页模块；首页书脊缩小 |
| 0.8.4-android.4 | 修网易云连接（补 `generateConfig` 预热）与歌词（本地 `/api/lyric-proxy` 中转） |
| 0.8.4-android.5 | 修登录自检对同源本地 API 的误判（ELOOPBACK） |
| 0.8.4-android.6 | 应用内诊断面板；反代支持 POST 等任意方法 |
| 0.8.4-android.7 | 修网易云 `os.tmpdir()=/tmp` 导致的启动 ENOENT；固定端口 37821 持久化数据；设置页手机适配；文件选择器与下载保存 |
| 0.8.4-android.8 | 两个首启弹窗改为原生标记、仅首次打开显示 |
| 0.8.4-android.9 | 触屏样式、视口锁缩放、矮屏字号、诊断标签弱化 |
| 0.8.4-android.10 | 真正接入系统 `MediaSession` 与封面，适配灵动胶囊 / 原子岛等灵动岛 |
| 0.8.4-android.11 | 诊断补充「媒体会话 / 灵动胶囊」状态与「测试胶囊」按钮；通知渠道 v2、音频使用类型修正 |
| 0.8.4-android.12 | 诊断按钮从右侧悬浮标签移入设置窗口标题栏 |
| 0.8.4-android.13 | 播放时申请音频焦点；诊断补充音频焦点状态 |
| 0.8.4-android.14 | 修「测试胶囊正常、真实播放不上岛」：`playbackState='none'` 时按真实音频元素推断播放状态；无封面用占位封面 |
| 0.8.4-android.15 | 媒体桥事件环形日志与诊断段，定位网页侧未上报真实歌曲 |
| 0.8.4-android.16 | 根因修复：WebView 没有 `window.MediaSession`，垫片内安装最小 Media Session API polyfill |
| 0.8.4-android.17–19 | 内部迭代（未单独公开发布）：播控与诊断细节打磨；修复暂停后无法继续播放（不再暂停 WebView） |
| 0.8.4-android.20 | 首个公开发布版本：整理仓库与构建脚本，仅保留酷狗 / QQ 音乐 / 网易云音乐三个在线音源 |
| 0.8.4-android.21 | 安卓触控 UI 与组件打磨：设置紧凑顶栏 + 全宽双列（600px 起）、大号触控控件（页签/分段/按钮/下拉/滑块/开关热区）、卡片圆角与行高、帮助页隐藏键盘表、双列滚动高亮修复、主页书脊加大 |
| 0.8.4-android.22 | 视频层视频库：多视频添加并持久化到应用数据（重启自动恢复）、列表管理/设为当前/删除、播放时 45–90 秒随机切换 + 650ms 淡入淡出；Android 设置页不再每次重新选视频 |
| 0.8.4-android.23 | 手机专属实用功能：设置里新增睡眠定时器（5–240 分钟 + 实时倒计时 + 到点暂停）、拔出耳机/断开蓝牙自动暂停（默认开）、摇一摇切歌（默认关）；修正诊断版本号常量 |
| 0.8.4-android.24 | 播放速度 0.5×–2×（切歌保持）、右下角时间+电量浮层（默认关）、视频随机切换改为每播完一首歌后切换（替换 45–90 秒定时） |
| 0.8.4-android.25 | 帮助页按 Folia-mobile 重写（使用指南 / 项目与反馈 / 版本与设备 / AGPL 链接），新增「检查更新」对比 GitHub 最新 Release 并直达下载；移除上游 Discord / QQ 群 / 帮助弹窗 |
| 0.8.4-android.26 | 5 个实用功能：音量键切歌（可开关）、应用内媒体音量滑块、睡眠定时器常用时长 + 播完当前歌曲后暂停、设置导出/导入 JSON 备份、返回键先关弹窗再双击退出 |
| 0.8.4-android.27 | 播放历史（最多 100 首，可重播 / 单条移除 / 清空）、桌面悬浮歌词（当前句 + 下一句、可拖动记忆位置、首个通知第 4 个按钮切换）、播放页手势（双击暂停 / 继续、左滑下一首、右滑上一首） |
| 0.8.4-android.28 | 桌面歌词 19 种样式（与播放器歌词样式同名：调谐…镜台、静止，各有字体 / 字距 / 光效 / 底色）、显示下一句、重置位置、复制当前歌词；设置 → 通用 →「音乐账号」（网易云 / 酷狗 / QQ 音乐状态与登录入口）；首次启动「登录音乐账号」提示；胶囊 / 通知副标题显示歌词、播放时保持常亮、播放页手势开关；修复返回键关闭弹层事件派发 |
| 0.8.4-android.29 | 桌面歌词开关移入播放器「歌词」页签（状态与设置 / 通知 / 胶囊同步），移除右侧悬浮按钮；MediaSession 自定义动作 + 通知第 4 个动作共用 `toggleLyricsOverlayFromControl` 控制桌面歌词 |
| **1.0.0** | 正式版（versionCode 30）：整合全部功能，版本号 1.0.0，「检查更新」改为数字版本比较，重写中英双语项目简介与发布说明 |
| 1.0.1 | 桌面歌词锁定（点击穿透）、透明度 4 档（50/70/85/100%）、点按播放/暂停；后台保活（忽略电池优化设置行 + 诊断）；播放页左右半屏亮度 / 音量手势与胶囊 OSD（versionCode 31） |
| **1.0.2** | 14 步聚光新手指引（首启自动弹出，设置 → 通用可重播）、触感反馈开关 + 原生震动、按压缩放动效（WAAPI）、玻璃胶囊手势 OSD（versionCode 32） |
