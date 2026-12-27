# Folia-mobile

> 把开源歌词音乐播放器 **Folia** 装进安卓的 WebView + 内置 Node.js 22 运行时，做成一个可以直接安装的 Android 版本：离线也能管理本地曲库，在手机上就能用酷狗 / QQ 音乐 / 网易云音乐三个在线音源，支持横屏沉浸式全屏、系统媒体通知与「灵动胶囊 / 原子岛」。
>
> An unofficial Android port of the open-source lyric player **Folia**: a native Android shell (WebView + embedded Node.js 22 runtime) that packages Folia's web build together with three on-device online music backends, so it installs as a single APK.

**中文** | [English](#english)

> 本项目是社区爱好者基于 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major) `0.8.4` 制作的非官方安卓封装，与 Folia 原作者无关。原项目及本项目均以 **GNU AGPL-3.0** 开源，详见 [开源协议与合规](#开源协议与合规--license--compliance)。

---

## 中文

### 这是什么

Folia 是一个以桌面端（Electron）和网页版为主的动态歌词播放器。**Folia-mobile** 不改动它的核心体验，而是在外面包了一层自写的安卓原生容器：

- 用本地回环 HTTP 服务（`127.0.0.1:37821`）托管 Folia 的网页构建产物，并反代到设备本机的各个音源后端；
- 用 `assets/native/shim.js` 在页面启动前补齐 WebView 缺少的桌面浏览器能力；
- 用内嵌的 **Node.js 22（nodejs-mobile libnode）** 在手机本地同时跑三个在线音源的 API 服务与歌词/封面中转，无需任何外部服务器；
- 用安卓原生代码实现沉浸式全屏、强制横屏、系统文件选择、文件导出、媒体通知与真正的系统 `MediaSession`。

### 主要功能

- **本地音乐库**：通过系统「所有文件访问权限」只读扫描手机存储里的音频目录（标签、封面、歌词、时长）；导入的文件夹与扫描结果在重启后保留。
- **三个内置在线音源**（全部在手机本地运行，首次启动会自动解压到应用私有目录，约需 10–30 秒）：
  - 酷狗音乐（KuGouMusicApi `1.6.0`）
  - QQ 音乐（`@yakult-green-tea/qq-music-api` `3.3.9`）
  - 网易云音乐（`@neteasecloudmusicapienhanced/api` `4.41.1` + 社区网页音源模块 `irtrdr/folium-netease`）
  - 歌词/封面中转：本地实现 Folia 的 `/api/lyric-proxy` 白名单代理，酷狗/QQ 歌词与封面、无登录歌词兜底可用。
- **系统播放体验**：
  - 横屏锁定（`sensorLandscape`）、隐藏状态栏与导航栏的沉浸式全屏；
  - 真正的系统 `MediaSession` + `MediaStyle` 通知：歌名、歌手、专辑、**专辑封面**、播放状态、进度与上一首/播放暂停/下一首按钮；
  - 适配 **Honor 灵动胶囊 / vivo 原子岛 / OPPO·一加流体云 / 小米超级岛** 等所有读取系统 MediaSession 的「灵动岛」类特性：垫片为 WebView 补全缺失的 Media Session API（`MediaSession` / `MediaMetadata` / `navigator.mediaSession`），并在页面 `playbackState='none'` 时按真实音频元素的播放状态推断是否在播；无封面/下载中自动使用占位封面；
  - 播放时申请音频焦点；音量键/耳机键/蓝牙媒体键由系统会话接管并回传页面；修复了「暂停后再次点播放无法继续」的问题。
- **手机适配与界面优化**：
  - 设置页改为两列流式布局、矮屏紧凑行高、接近全屏的弹窗；导航中隐藏「快捷操作（键盘快捷键）」与「开发者」页，隐藏窗口按钮、鼠标光标、OBS、Linux 专用修复等桌面专属项；
  - 触屏基础优化：锁定视口缩放、去除点击高亮与长按菜单、禁止误选文字、细滚动条、小屏大标题缩小；
  - 系统文件选择器（导入设置备份、歌词、封面、视频层等）与导出保存到 `下载/Folia/`（歌单、歌词、设置备份等）；
  - 触控优先的设置与组件：Android 始终使用紧凑顶栏（菜单 / 搜索 / 关闭大按钮）让内容占满整屏宽；选项卡片 16px 圆角与细阴影、行高 48px、页签 42px、分段控件 / 按钮 / 下拉框 36–38px、滑块 22px 大圆点与 4px 轨道、开关与信息按钮扩大点击热区；设置页从 600px 宽起双列排布；帮助页不再显示键盘快捷键表；
  - **歌词后方视频层（视频库）**：可一次添加多个本地视频，保存在应用私有数据（IndexedDB）中，重启应用自动恢复、无需重新上传；设置里可切换当前视频、删除单个视频，并可开关「随机切换」（开启后每播完一首歌随机换一个已保存视频，新旧视频 650ms 淡入淡出）；也可继续使用视频 URL。视频保存在应用私有数据中，卸载应用或清除应用数据会一并删除；
  - **手机专属开关（设置 → 播放控制 →「手机（Android）」）**：**睡眠定时器**（5–240 分钟，实时倒计时，到点自动暂停播放）、**播放速度**（0.5×–2×，切歌后保持、音调不变）、**拔出耳机时自动暂停**（拔出有线耳机或断开蓝牙音频时自动暂停，默认开）、**摇一摇切歌**（晃动手机切到下一首，默认关）、**显示时间与电量**（屏幕右下角小胶囊，默认关，沉浸全屏时也可看时间）；
  - **帮助页（按 Folia-mobile 重写）**：使用指南（在线音源、登录与本地数据、本地音乐、视频层、手机专属功能、诊断）、项目与反馈（GitHub Issues / Releases / 上游 Folia / AGPL-3.0）、版本与设备信息（含复制）；「检查更新」会对比 GitHub 最新 Release，发现新版本可直接前往下载；不再显示上游 Folia 的 Discord / QQ 群与「遇到问题？」帮助弹窗；
  - **手机实用功能（v26）**：**音量键切歌**（音量加 / 减 = 下一首 / 上一首，默认关；开启后用「媒体音量」滑块调音量）、**应用内媒体音量滑块**、**睡眠定时器**新增常用时长一键选择（15/30/60/90/120 分钟）与「**播完当前歌曲后暂停**」、**设置备份与恢复**（导出 / 导入 JSON 到 下载/Folia，不含账号登录态、本地曲库与视频）、**返回键**优先关闭弹窗 / 设置窗口而不再误触退出；
  - 诊断功能放在「设置」页标题栏的「诊断」按钮里：一键采集中英文诊断报告（Node 状态、后端日志、代理日志、接口实时探测、媒体会话状态与「测试胶囊」按钮），方便反馈问题；
  - 移除「思索」教程与「速记簿」入口；首次启动的「版本更新」和「点击播放后进入哪个视图」两个引导弹窗通过原生 SharedPreferences 记住，**只在第一次打开时出现**；
  - 固定本地端口 `37821`（被占用时顺延），保证 localStorage / IndexedDB 的 origin 固定：**登录状态、设置、本地曲库在重启后都会保留**，不会每次打开都要求重新登录。
- **不改动 Folia 原有的本地播放、歌词动画（全屏播放页）、歌单与设置同步等能力**；所有差异见 [`docs/CHANGES.md`](docs/CHANGES.md) 与 [`patches/`](patches)。

### 下载与安装

- 安装包发布在本仓库的 **[Releases](../../releases)** 页面：`Folia-Android-0.8.4.apk`（当前 `0.8.4-android.26`）
  - 约 160 MB（其中内置 Node 22 运行时 `libnode.so` 约 113 MB）
  - 仅支持 `arm64-v8a`（64 位 ARM），Android 8.0+（minSdk 26，targetSdk 34）
  - 使用发布者自己的签名证书签名（v2 方案）。若此前装过其他签名的同包名版本，需要先卸载。
- 首次启动会解压内置后端（约 8000 个文件），期间在线音源暂时不可用，稍等即可。
- 首次添加本地文件夹时按提示授予「所有文件访问权限」；Android 13+ 首次启动会请求通知权限（用于播放通知/灵动胶囊）。
- 在线音源依赖各平台公开接口，可能因平台策略调整而失效，仅供个人学习研究使用。

### 项目结构

```
Folia-mobile/
├── android/                     Android 工程（纯 Java，无 AndroidX/第三方容器）
│   ├── app/src/main/
│   │   ├── java/top/izuna/foliaandroid/
│   │   │   ├── MainActivity.java       WebView 容器、沉浸式全屏、文件选择、JS 桥、下载保存
│   │   │   ├── AppServer.java          本地回环 HTTP 服务：静态资源、/__fs/*、反向代理、/__diag/*
│   │   │   ├── NodeRuntime.java        首次启动解压 nodeapp.zip 并启动 Node
│   │   │   ├── NodeBridge.java         JNI 声明
│   │   │   ├── PlaybackService.java    前台播放服务 + 系统 MediaSession（灵动胶囊/原子岛）
│   │   │   └── StorageUtil.java        存储权限
│   │   ├── cpp/
│   │   │   ├── node_bridge.cpp         JNI 调 node::Start，stdout/stderr 转到 logcat
│   │   │   └── CMakeLists.txt
│   │   ├── assets/native/shim.js       注入页面的垫片：目录句柄、IDB 重水合、MediaSession 桥与 polyfill、
│   │   │                               设置页诊断面板、下载桥（web.mjs 由构建脚本放入）
│   │   └── res/、AndroidManifest.xml
│   ├── app/build.gradle、build.gradle、settings.gradle、gradle.properties
├── nodeapp/                     内置 Node 后端入口
│   ├── main.js                  同一进程启动三音源（3901/3902/3903）与歌词中转（3904），写状态/日志
│   ├── package.json
│   └── relay/relay-server.mjs   Folia /api/lyric-proxy 的本地实现（复用上游 shared/lyric*.mjs）
├── patches/
│   ├── folia-0.8.4-android.patch            对 Folia 0.8.4 网页端的全部修改（56 个文件）
│   └── folium-netease-1.0.0-selfcheck.patch 对网易云网页音源模块的 3 行修改
├── scripts/
│   ├── build-web.sh             拉取/打补丁/构建 Folia 网页产物与网易云模块
│   ├── build-nodeapp.sh         安装三音源后端并打包 nodeapp.zip
│   └── build-apk.sh             下载 libnode、拷贝图标、Gradle 构建 APK
├── docs/
│   ├── ARCHITECTURE.md          架构与关键实现说明
│   ├── BUILD.md                 从源码构建的完整步骤与依赖版本
│   ├── CHANGES.md               相对上游 Folia 的改动清单（按版本）
│   └── LICENSE-COMPLIANCE.md    AGPL-3.0 合规说明与第三方组件清单
├── LICENSE                      GNU AGPL-3.0
├── NOTICE                       版权与修改声明
└── THIRD-PARTY-NOTICES.md       第三方组件许可
```

### 从源码构建（概要）

依赖：JDK 17、Gradle 8.9、Android SDK（platform 35、build-tools 35）、NDK `27.2.12479018`、CMake `3.22.1`、Node.js ≥ 20（含 npm）、Python 3、Git、curl。

```bash
export ANDROID_HOME=/path/to/android-sdk
# 可选：GitHub 访问慢时设置 GH_PROXY=https://gh-proxy.com/
scripts/build-web.sh       # 1) 拉取 Folia 0.8.4 + folium-netease，打补丁，构建网页产物到 assets/www
scripts/build-nodeapp.sh   # 2) 安装三音源后端，打包成 assets/nodeapp.zip
scripts/build-apk.sh       # 3) 下载 Node 22 运行时（libnode.so + 头文件），gradle assembleRelease
```

产物：`android/app/build/outputs/apk/release/app-release.apk`。完整说明（含版本钉选、国内网络镜像、常见问题、签名配置）见 [`docs/BUILD.md`](docs/BUILD.md)。仓库不提交体积巨大的二进制（网页构建产物、`nodeapp.zip`、`libnode.so`、图标），全部由上述脚本生成。

### 开源协议与合规

- **许可**：本项目整体以 **GNU Affero General Public License v3.0（AGPL-3.0）** 发布，许可证全文见 [`LICENSE`](LICENSE)。
- **上游来源**：
  - Folia — <https://github.com/chthollyphile/folia-major>（`0.8.4`，AGPL-3.0，main @ `a5e21ea224109b714782c855e3498c132630b546`，2026-12-24）
  - folium-netease — <https://github.com/irtrdr/folium-netease>（`1.0.0`，AGPL-3.0）
- **对应源码**：本仓库即完整对应源码——安卓容器全部源码、内置后端入口与歌词中转、对 Folia 与 folium-netease 的**可重放补丁**（`patches/`）、以及把上游还原并构建出 APK 的脚本（`scripts/`）。任何人都可以用这些脚本从公开上游重新生成与本仓库 Releases 中相同的二进制。
- **修改声明**：Folia 网页端共有 56 个文件被修改（约 +2399 / −263 行），内容包括移除「思索」与「速记簿」、设置页手机适配与两列布局、播放面板加宽、书脊收窄、首启标记原生持久化、QQ/网易云同源 API 自检放行、触屏样式与视口设置等，详见 [`docs/CHANGES.md`](docs/CHANGES.md) 与 [`patches/`](patches)。所有修改均未移除原版权声明，且同样以 AGPL-3.0 授权。
- **第三方组件**：Node.js 22（MIT 及第三方许可，经 [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) / AtFlun 构建）、KuGouMusicApi（MIT）、`@yakult-green-tea/qq-music-api`（MIT）、`@neteasecloudmusicapienhanced/api`（MIT）等；清单见 [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md)。
- **不提供任何担保**；在线音源接口由各音乐平台提供，本项目不托管、不分发任何音乐内容。

---

## English

### What is this

Folia is an open-source dynamic-lyric music player built primarily for desktop (Electron) and the web. **Folia-mobile** keeps its core experience intact and wraps the Folia `0.8.4` web build in a hand-written native Android shell:

- A loopback HTTP server (`127.0.0.1:37821`) serves Folia's web bundle inside a WebView and reverse-proxies to the on-device source backends.
- `assets/native/shim.js` is injected before the app boots and fills the desktop-browser gaps WebView lacks.
- An embedded **Node.js 22 runtime** ([nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) libnode, arm64-v8a) runs three online music source APIs and a lyric/cover relay locally on the phone — no external server is needed.
- Native code adds immersive full-screen, forced landscape, the system file picker, file export, and a real `MediaSession` + media notification.

### Features

- **Local library** — read-only scan of audio folders on shared storage (tags, covers, lyrics, durations) via "All files access"; imported folders and scan results persist across launches.
- **Three built-in online sources**, running on-device (unpacked on first launch, ~10–30 s):
  - KuGou Music (`KuGouMusicApi` `1.6.0`)
  - QQ Music (`@yakult-green-tea/qq-music-api` `3.3.9`)
  - NetEase Cloud Music (`@neteasecloudmusicapienhanced/api` `4.41.1` + the community web-source module `irtrdr/folium-netease`)
  - A local implementation of Folia's `/api/lyric-proxy` allow-listed relay (KuGou/QQ lyrics & covers, anonymous lyric fallback).
- **System playback integration**:
  - Landscape-locked (`sensorLandscape`), immersive full-screen with status/navigation bars hidden.
  - A genuine platform `MediaSession` + `MediaStyle` notification: title, artist, album, **album artwork**, play state, position and previous / play-pause / next actions.
  - Compatible with **Honor 灵动胶囊 (Magic Capsule), vivo 原子岛 (Atomic Island), OPPO/OnePlus 流体云 (Fluid Cloud), Xiaomi 超级岛 (Super Island)** and anything else that reads the system MediaSession: the shim polyfills the Media Session API WebView lacks (`MediaSession` / `MediaMetadata` / `navigator.mediaSession`) and infers `playbackState` from the real audio element when the page reports `'none'`; a placeholder cover is used while artwork is missing or loading.
  - Audio focus is requested during playback; headset/Bluetooth/capsule media keys are routed back into Folia's own transport; the "paused playback cannot resume" bug is fixed.
- **Mobile UX**:
  - Two-column, compact settings with an almost full-screen sheet; keyboard-only and desktop-only sections are removed on Android (shortcuts page, developer page, window buttons, cursor rows, OBS row, Linux-only fix, dead scratchpad entries).
  - Touch polish: locked viewport zoom, no tap highlight/long-press callouts, UI text not selectable, thin scrollbars, oversized headings scaled down on short screens.
  - System file picker for imports (settings backup, lyrics, covers, video layer) and exports saved to `Download/Folia/`.
  - Touch-first settings and controls: Android always uses the compact top bar (large menu / search / close buttons) so the options use the full screen width; cards get 16px radii and soft shadows, rows are 48px tall, anchor tabs 42px, segmented controls / buttons / selects 36–38px, sliders get a 22px thumb on a 4px track, switches and info buttons have enlarged hit areas; the two-column layout starts at 600px wide; the Help page hides desktop keyboard-shortcut tables;
  - **Video layer behind the lyrics (video library)**: add several local videos at once; they are stored in the app's private IndexedDB and restored after a restart with no need to upload again. In Settings you can pick the current video, delete one, and toggle "Shuffle videos" (once switched on, changes to a random saved video after each song finishes, with a 650ms cross-fade); a video URL still works too. Videos live in the app's private data and are removed when the app is uninstalled or its data is cleared;
  - **Phone-only switches (Settings -> Playback -> "Phone (Android)")**: **sleep timer** (5-240 minutes, live countdown, pauses playback when it runs out), **playback speed** (0.5x-2x, kept across songs, pitch unchanged), **pause when headphones are unplugged** (pauses when wired headphones are unplugged or Bluetooth audio disconnects; on by default), **shake to skip** (shake the phone for the next track; off by default), **show time and battery** (a small pill in the bottom-right corner, off by default, for the hidden status bar);
  - **Help page (rewritten for Folia-mobile)**: a guide (online sources, sign-in & local data, local music, video layer, phone features, diagnostics), project & feedback links (GitHub Issues / Releases / upstream Folia / AGPL-3.0), version and device info (copyable), and a "Check for updates" button that compares against the latest GitHub release and links straight to the download; the upstream Discord / QQ group and the "遇到问题?" help dialog are no longer shown;
  - **Phone utilities (v26)**: **volume-key track skipping** (volume up/down = next/previous, off by default; change volume with the Media volume slider while on), an in-app **Media volume slider**, **sleep timer** presets (15/30/60/90/120 min) and **"Pause after this track"**, **settings backup & restore** (export/import a JSON file via Downloads/Folia; sign-ins, the local library and videos are excluded), and the **back key** closing dialogs/settings before the double-back exit;
  - Diagnostics live behind a "诊断 / Diagnostics" button in the **Settings** title bar: a copyable report (Node state, backend logs, proxy log, live endpoint probes, media-session state and a "测试胶囊 / Test capsule" button).
  - "思索 (Ponder)" tutorials and "速记簿 (Scratchpad)" are removed; the two first-run dialogs (release notes and "which view opens when you press play") are remembered in native SharedPreferences and **shown only on the very first launch**.
  - A fixed loopback port (`37821`, with fallbacks) keeps the page origin stable, so **sign-ins, settings and the local library persist across restarts** instead of being wiped every launch.
- Everything else — local playback, lyric visualizers, playlists, settings sync — is untouched Folia. See [`docs/CHANGES.md`](docs/CHANGES.md) and [`patches/`](patches).

### Download & install

- The APK is attached to this repository's **[Releases](../../releases)**: `Folia-Android-0.8.4.apk` (currently `0.8.4-android.26`)
  - ~160 MB (the embedded Node 22 runtime `libnode.so` is ~113 MB)
  - `arm64-v8a` only, Android 8.0+ (minSdk 26, targetSdk 34), signed with the maintainer's release key (APK Signature Scheme v2).
- On first launch the app extracts the bundled backends (~8,000 files); online sources become available once it finishes.
- Grant "All files access" when adding a local folder for the first time; Android 13+ asks for notification permission on first launch (needed for the playback notification / capsule).
- Online sources rely on public endpoints of their platforms and may break when those change; for personal study only.

### Build from source (quick start)

Requirements: JDK 17, Gradle 8.9, Android SDK (platform 35, build-tools 35), NDK `27.2.12479018`, CMake `3.22.1`, Node.js ≥ 20 (with npm), Python 3, Git, curl.

```bash
export ANDROID_HOME=/path/to/android-sdk
# optional: GH_PROXY=https://gh-proxy.com/ when GitHub is slow
scripts/build-web.sh       # clone Folia 0.8.4 + folium-netease, apply patches, build web bundle
scripts/build-nodeapp.sh   # install the three backends, pack nodeapp.zip
scripts/build-apk.sh       # fetch Node 22 runtime (libnode.so + headers), gradle assembleRelease
```

Output: `android/app/build/outputs/apk/release/app-release.apk`. Full instructions (pinned versions, mirrors, signing, troubleshooting) are in [`docs/BUILD.md`](docs/BUILD.md). Large build artifacts (web bundle, `nodeapp.zip`, `libnode.so`, icon) are intentionally not committed; the scripts regenerate them.

### License & compliance

- **License**: the whole project is released under the **GNU Affero General Public License v3.0 (AGPL-3.0)** — see [`LICENSE`](LICENSE).
- **Upstream**: Folia (<https://github.com/chthollyphile/folia-major>, `0.8.4`, AGPL-3.0, main @ `a5e21ea224109b714782c855e3498c132630b546`) and folium-netease (<https://github.com/irtrdr/folium-netease>, `1.0.0`, AGPL-3.0).
- **Corresponding source**: this repository is the complete corresponding source — the whole Android shell, the bundled backend launcher and relay, replayable patches for Folia and folium-netease (`patches/`), and the scripts that rebuild the exact APK from public upstream (`scripts/`).
- **Modifications**: 56 files of the Folia web app are modified (~+2399 / −263 lines): removal of Ponder tutorials and the Scratchpad, mobile settings layout, wider player panel, narrower home spine, native-persisted first-run flags, same-origin API self-check exception for QQ/NetEase, touch CSS and viewport tweaks, etc. Details in [`docs/CHANGES.md`](docs/CHANGES.md) and [`patches/`](patches). All upstream copyright notices are kept and all modifications remain AGPL-3.0.
- **Third-party components**: Node.js 22 (MIT + third-party licenses, built by nodejs-mobile / AtFlun), KuGouMusicApi (MIT), `@yakult-green-tea/qq-music-api` (MIT), `@neteasecloudmusicapienhanced/api` (MIT) and others — see [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).
- No warranty of any kind. Online sources call public endpoints of their respective platforms; this project hosts and distributes no music. Use it for personal study only.
