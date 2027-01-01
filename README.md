# Folia-mobile

> 把开源歌词音乐播放器 **Folia** 装进安卓的 WebView + 内置 Node.js 22 运行时，做成一个可直接安装的 Android 版本：本地曲库 + 酷狗 / QQ 音乐 / 网易云音乐三个在手机本地运行的在线音源，横屏沉浸全屏、系统媒体通知与「灵动胶囊 / 原子岛」、桌面悬浮歌词、视频层视频库、播放页手势、睡眠定时器、倍速播放、播放历史、设置备份等一整套手机专属功能。
>
> An unofficial Android port of the open-source lyric player **Folia**: a native Android shell (WebView + embedded Node.js 22 runtime) that packages Folia's web build together with three on-device online music backends, plus a full set of phone features — desktop lyrics overlay, video-layer library, player gestures, sleep timer, playback speed, play history, settings backup and more — installable as a single APK.

**中文** | [English](#english)

> 本项目是社区爱好者基于 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major) `0.8.4` 制作的非官方安卓封装，与 Folia 原作者无关。原项目及本项目均以 **GNU AGPL-3.0** 开源，详见 [开源协议与合规](#开源协议与合规--license--compliance)。

**当前版本：`1.0.2`（versionCode 32）** · 安装包：`Folia-Android-1.0.2.apk`（见 [Releases](../../releases)）

---

## 中文

### 这是什么

Folia 是一个以桌面端（Electron）和网页版为主的动态歌词播放器。**Folia-mobile** 不改动它的核心体验，而是在外面包了一层自写的安卓原生容器：

- 用本地回环 HTTP 服务（`127.0.0.1:37821`）托管 Folia 的网页构建产物，并反代到设备本机的各个音源后端；
- 用 `assets/native/shim.js` 在页面启动前补齐 WebView 缺少的桌面浏览器能力（目录句柄、IndexedDB 重水合、Media Session polyfill、下载桥、状态浮层等）；
- 用内嵌的 **Node.js 22（nodejs-mobile libnode，arm64-v8a）** 在手机本地同时跑三个在线音源的 API 服务与歌词/封面中转，无需任何外部服务器；
- 用安卓原生代码实现沉浸式横屏、系统文件选择、文件导出、播放通知、真正的系统 `MediaSession`、桌面歌词悬浮窗、摇一摇/耳机拔出监听等。

### 主要功能

#### 音乐与音源
- **本地音乐库**：通过系统「所有文件访问权限」只读扫描手机存储里的音频目录（标签、封面、歌词、时长）；导入的文件夹与扫描结果重启后保留。
- **三个内置在线音源**（全部在手机本地运行，首次启动自动解压到应用私有目录，约 10–30 秒）：
  - 酷狗音乐（KuGouMusicApi `1.6.0`）
  - QQ 音乐（`@yakult-green-tea/qq-music-api` `3.3.9`）
  - 网易云音乐（`@neteasecloudmusicapienhanced/api` `4.41.1` + 社区网页音源模块 `irtrdr/folium-netease`）
  - 歌词/封面中转：本地实现 Folia 的 `/api/lyric-proxy` 白名单代理（酷狗 / QQ 歌词与封面、无登录歌词兜底）。
- **登录音乐账号**：
  - 首次打开应用时在原有引导之后弹出「登录音乐账号」（仅提示一次，已登录自动跳过；可「暂不登录」，之后随时在设置里登录）；
  - **设置 → 通用 → 音乐账号**：按平台列出 网易云 / 酷狗 / QQ 音乐，显示 未登录 / 已登录昵称 / 登录失效，点按钮打开登录窗口（扫码或表单登录、切换账号、退出登录都在同一个窗口）；
  - 登录状态保存在本机并能跨重启保持。

#### 播放与系统集成
- **系统播放体验**：横屏锁定、隐藏状态栏与导航栏的沉浸式全屏；真正的系统 `MediaSession` + `MediaStyle` 通知（歌名、歌手、专辑、专辑封面、播放状态、进度、上一首/播放暂停/下一首），适配 **Honor 灵动胶囊 / vivo 原子岛 / OPPO·一加流体云 / 小米超级岛** 等所有读取系统 MediaSession 的「灵动岛」类特性（垫片为 WebView 补全缺失的 Media Session API，并在页面 `playbackState='none'` 时按真实音频元素推断播放状态；无封面自动使用占位封面）；播放时申请音频焦点；耳机/蓝牙媒体键由系统会话接管并回传页面。
- **通知 / 灵动胶囊控制桌面歌词**：通知栏媒体控件的第 4 个按钮「桌面歌词 / 关闭桌面歌词」（展开通知或用媒体控制中心可见），以及 MediaSession 自定义动作（供会列出会话自定义动作的胶囊/媒体面板使用），与播放器内的开关共用同一状态；无悬浮窗权限时会提示去哪授权。
- **通知栏 / 灵动胶囊显示歌词**（开关，默认关）：开启后把当前歌词显示在媒体通知与胶囊的副标题上（部分机型胶囊只显示歌名）。
- **播放页手势**（开关，默认开）：播放页上 **双击** 空白处暂停/继续，**左滑** 下一首、**右滑** 上一首；**左半屏上下拖动** 调屏幕亮度、**右半屏上下拖动** 调媒体音量（屏中玻璃胶囊 OSD，亮度只改当前窗口、不改系统设置）；在按钮/滑块/弹窗起手、长按都会忽略，不误触；从歌词列表等可滚动区域起手的竖向拖动照常滚动页面。

#### 歌词与桌面歌词
- **歌词动画**：保留 Folia 原有的 19 种全屏歌词动画样式（调谐、商籁、凝彩、绘光、花火、町景、雾笺、隐喻、流光、心象、云阶、浮名、倾诉、回环、莫奈、时计、群唱、镜台、静止）及其参数设置。
- **桌面悬浮歌词**（在其他应用上方显示当前句 + 下一句）：
  - 开关在 **播放器面板的「歌词」页签** 顶部（本地歌曲与在线歌曲的歌词页签都有），与设置页、通知栏、灵动胶囊实时同步；首次开启会跳到系统「显示在其他应用上层」授权页，返回后自动开启；
  - **歌词样式与播放器一致**：19 种同名样式（镜台、回环、时计、绘光……），每种样式对应独立的字体族、字重/斜体、字距、字宽、字号倍率、光晕与底色（例如镜台=大字距+方块底、回环=细体+描边圆环、时计=等宽+方正深底）；另有 颜色 5 档（白/黄/粉/青/绿）与 字号 4 档（小/中/大/特大）；
  - **显示下一句** 开关；桌面歌词可自由拖动并记住位置，支持 **重置位置**；
  - **复制当前歌词**（没有歌词时复制「歌名 - 歌手」），方便分享；
  - 当前句超长时滚动显示（跑马灯），无歌词时显示 `♪ 歌名`；
  - **锁定（点击穿透）**：开启后桌面歌词不再拦截触摸，也不能拖动或点按（在 **设置 → 播放控制 → 桌面歌词**，或播放器「歌词」页签里桌面歌词开启时显示的同一开关）；
  - **透明度** 4 档（50% / 70% / 85% / 100%，默认 100%）；
  - **点按播放 / 暂停**（开关，默认开）：轻点桌面歌词即可播放 / 暂停，与播放器、通知同步；拖动仍可移动位置。

#### 播放控制与手机实用功能
（大多位于 **设置 → 播放控制 →「手机（Android）」**、**「桌面歌词」**、**「备份与恢复」** 分组）
- **睡眠定时器**：5–240 分钟（默认 15 分钟，常用时长 15/30/60/90/120 一键选择），实时倒计时，到点自动暂停；可开关「**播完当前歌曲后暂停**」。
- **播放速度**：0.5× / 0.75× / 1× / 1.25× / 1.5× / 2×，切歌后保持、音调不变，通知/胶囊的播放速率同步变化。
- **播放时保持屏幕常亮**（开关，默认开）。
- **拔出耳机自动暂停**（开关，默认开）：拔出有线耳机或断开蓝牙音频时自动暂停，避免突然外放。
- **摇一摇切歌**（开关，默认关）：晃动手机切到下一首，亮屏时可用，冷却 1.2 秒。
- **音量键切歌**（开关，默认关）：音量加 / 减 = 下一首 / 上一首；开启后用「媒体音量」滑块调音量。
- **应用内媒体音量滑块**：直接调系统媒体音量（0–100%，与系统音量条同步）。
- **显示时间与电量**（开关，默认关）：屏幕右下角 `时:分 · 电量%` 小胶囊，点击穿透，沉浸全屏时也能看时间。
- **播放历史**：自动记录最近播放的歌曲（最多 100 首），点「查看（N）」打开列表，点歌即重新播放，支持单条移除与清空。
- **后台保活（忽略电池优化）**：设置 → 播放控制 →「手机（Android）」显示当前是否已忽略电池优化，未加入时点「去设置」跳转系统授权页，返回后自动刷新；诊断报告同步显示状态。

#### 视频层视频库
- 在 **设置 → 播放页 → 视频层** 可一次添加多个本地视频，保存在应用私有数据（独立 IndexedDB 表）中，重启自动恢复、无需每次重新上传；列表可设为当前视频、删除单个视频；也可继续使用视频 URL。
- 「**随机切换**」开启后，每播完一首歌（或单曲循环/重播一轮）自动随机换一个已保存视频，新旧视频 650ms 淡入淡出。
- 视频保存在应用私有数据中，卸载应用或清除应用数据会一并删除。

#### 界面、数据与反馈
- **触控优先的设置与组件**：Android 始终使用紧凑顶栏（菜单 / 搜索 / 关闭大按钮）让选项占满整屏宽；选项卡片 16px 圆角与细阴影、行高 48px、页签 42px、分段控件 / 按钮 / 下拉框 36–38px、滑块 22px 大圆点与 4px 轨道、开关与信息按钮扩大点击热区；设置页 600px 宽起双列排布；帮助页隐藏桌面键盘快捷键表；播放面板与首页书脊针对横屏手机优化。
- **设置页内容裁剪**：隐藏键盘快捷键、开发者页、窗口按钮、鼠标光标、OBS、Linux 专用修复等桌面专属项；移除「思索（Ponder）」与「速记簿（Scratchpad）」。
- **首启引导只在第一次出现**：「版本更新」、「点击播放后进入哪个视图」与「登录音乐账号」都通过原生标记记住；登录状态、曲库、设置重启后保留（固定回环端口 37821 保证 origin 稳定）。
- **新手指引（14 步聚光引导）**：首次打开应用、启动弹窗结束后自动开启，用聚光框 + 卡片把 首页资料库 / 搜索 / 墙面与探索 → 设置入口与总览 → 桌面歌词 → 播放页手势 → 后台保活 → 触感反馈 → 动效设置 → 播放页与手势速查 逐一过一遍；涉及设置的步骤自动打开对应子页，播放页步骤自动切到播放页，完成后回到首页。完成或跳过后写入原生标记，不再自动弹出；可在 **设置 → 通用 → 新手指引 →「重新观看」** 重播。
- **触感反馈**（开关，默认开）：点击按钮 / 开关 / 页签等控件时轻震一下（8ms，40ms 节流，引导界面内与标注 `data-no-haptic` 的地方不震动）；位于 **设置 → 播放控制 → 手机（Android）**。
- **动效优化**：可交互控件按下时 120ms 缩小到 0.94、松手 240ms 弹性回弹（Web Animations API，减弱动效时关闭）；播放页亮度 / 音量手势提示升级为玻璃胶囊（SVG 图标 + 实时进度条 + 淡入淡出）。
- **帮助页（按 Folia-mobile 重写）**：使用指南（在线音源、登录与本地数据、本地音乐、视频层、手机专属功能、诊断）、项目与反馈（GitHub Issues / Releases / 上游 Folia / AGPL-3.0）、版本与设备信息（可复制）、**检查更新**（对比 GitHub 最新 Release 的数字版本，发现新版本可直接下载）。
- **设置备份与恢复**：导出显示、播放、歌词、音源等设置和手机开关为 JSON（保存到 `下载/Folia/`）；恢复时选择该文件自动写回并刷新页面（不含账号登录态、本地曲库、封面与已保存视频）。
- **诊断**：设置页标题栏的「诊断」按钮一键采集中英文诊断报告（Node 状态、后端日志、代理日志、接口实时探测、媒体会话状态与「测试胶囊」按钮），复制后反馈问题。
- **返回键** 优先关闭弹窗 / 弹层 / 设置窗口，没有弹层时才双击退出。
- 系统文件选择器（导入设置备份、歌词、封面、视频层等）与导出保存到 `下载/Folia/`（歌单、歌词、设置备份等）。
- 不改动 Folia 原有的本地播放、歌词动画（全屏播放页）、歌单与设置同步等能力；所有差异见 [`docs/CHANGES.md`](docs/CHANGES.md) 与 [`patches/`](patches)。

### 下载与安装

- 安装包发布在本仓库的 **[Releases](../../releases)** 页面：`Folia-Android-1.0.2.apk`（`1.0.2`，`versionCode 32`）
  - 约 162 MB（162,665,546 字节，其中内置 Node 22 运行时 `libnode.so` 约 113 MB）
  - SHA-256：`3987eaa9560dc654570c097471ba65f6562fe81d3b505afb1638e8929c0efda0`
  - 仅支持 `arm64-v8a`（64 位 ARM），Android 8.0+（minSdk 26，targetSdk 34）
  - 使用发布者自己的签名证书签名（v2 方案）。若此前装过其他签名的同包名版本，需要先卸载。
- 首次启动会解压内置后端（约 8000 个文件），期间在线音源暂时不可用，稍等即可。
- 首次添加本地文件夹时按提示授予「所有文件访问权限」；Android 13+ 首次播放会请求通知权限（用于播放通知 / 灵动胶囊）；首次开启桌面歌词会请求「显示在其他应用上层」。
- 在线音源依赖各平台公开接口，可能因平台策略调整而失效，仅供个人学习研究使用。

### 项目结构

```
Folia-mobile/
├── android/                     Android 工程（纯 Java，无 AndroidX / 第三方容器）
│   ├── app/src/main/
│   │   ├── java/top/izuna/foliaandroid/
│   │   │   ├── MainActivity.java         WebView 容器、沉浸式全屏、文件选择、JS 桥、下载保存、音量键/摇一摇/返回键处理
│   │   │   ├── AppServer.java            本地回环 HTTP 服务：静态资源、/__fs/*、反向代理、/__diag/*
│   │   │   ├── NodeRuntime.java          首次启动解压 nodeapp.zip 并启动 Node
│   │   │   ├── NodeBridge.java           JNI 声明
│   │   │   ├── PlaybackService.java      前台播放服务 + 系统 MediaSession（灵动胶囊/原子岛）、媒体通知、音频焦点、耳机拔出广播
│   │   │   ├── LyricsOverlayWindow.java  桌面歌词悬浮窗：19 种歌词样式 / 颜色 / 字号 / 下一句 / 拖动记忆位置
│   │   │   └── StorageUtil.java          存储权限
│   │   ├── cpp/
│   │   │   ├── node_bridge.cpp           JNI 调 node::Start，stdout/stderr 转到 logcat
│   │   │   └── CMakeLists.txt
│   │   ├── assets/native/shim.js         注入页面的垫片：目录句柄、IDB 重水合、MediaSession 桥与 polyfill、
│   │   │                                 设置页诊断面板、下载桥、时间电量浮层（web.mjs 由构建脚本放入）
│   │   └── res/（含 ic_lyrics.xml 通知/桌面歌词图标）、AndroidManifest.xml
│   ├── app/build.gradle、build.gradle、settings.gradle、gradle.properties
├── nodeapp/                     内置 Node 后端入口
│   ├── main.js                  同一进程启动三音源（3901/3902/3903）与歌词中转（3904），写状态/日志
│   ├── package.json
│   └── relay/relay-server.mjs   Folia /api/lyric-proxy 的本地实现（复用上游 shared/lyric*.mjs）
├── patches/
│   ├── folia-0.8.4-android.patch            对 Folia 0.8.4 网页端的全部修改（71 个文件，+5361 / −263 行）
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
- **修改声明**：Folia 网页端共有 71 个文件被修改（+5361 / −263 行），内容包括移除「思索」与「速记簿」、设置页手机适配与两列布局、播放面板加宽、书脊收窄、首启标记原生持久化、QQ / 网易云同源 API 自检放行、触屏样式与视口设置、视频层视频库、播放速度、睡眠定时增强、播放历史、桌面歌词样式 / 锁定（点击穿透）/ 透明度 / 点按播放暂停 / 推送、播放页手势（含左右半屏亮度与音量）、音乐账号设置组、首次登录提示、新手指引（14 步聚光引导）、触感反馈与按压缩放动效、后台保活（忽略电池优化）、帮助页重写与检查更新、设置备份等，详见 [`docs/CHANGES.md`](docs/CHANGES.md) 与 [`patches/`](patches)。所有修改均未移除原版权声明，且同样以 AGPL-3.0 授权。
- **第三方组件**：Node.js 22（MIT 及第三方许可，经 [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) / AtFlun 构建）、KuGouMusicApi（MIT）、`@yakult-green-tea/qq-music-api`（MIT）、`@neteasecloudmusicapienhanced/api`（MIT）等；清单见 [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md)。
- **不提供任何担保**；在线音源接口由各音乐平台提供，本项目不托管、不分发任何音乐内容。

---

## English

### What is this

Folia is an open-source dynamic-lyric music player built primarily for desktop (Electron) and the web. **Folia-mobile** keeps its core experience intact and wraps the Folia `0.8.4` web build in a hand-written native Android shell:

- A loopback HTTP server (`127.0.0.1:37821`) serves Folia's web bundle inside a WebView and reverse-proxies to the on-device source backends.
- `assets/native/shim.js` is injected before the app boots and fills the desktop-browser gaps WebView lacks (directory handles, IndexedDB rehydration, Media Session polyfill, download bridge, clock/battery pill, ...).
- An embedded **Node.js 22 runtime** ([nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) libnode, arm64-v8a) runs three online music source APIs and a lyric/cover relay locally on the phone — no external server is needed.
- Native code adds immersive landscape full-screen, the system file picker, file export, the playback notification, a real `MediaSession`, the desktop-lyrics overlay window, shake / headphone-unplug listeners and more.

### Features

#### Music & sources
- **Local library** — read-only scan of audio folders on shared storage (tags, covers, lyrics, durations) via "All files access"; imported folders and scan results persist across launches.
- **Three built-in online sources**, running on-device (unpacked on first launch, ~10–30 s):
  - KuGou Music (`KuGouMusicApi` `1.6.0`)
  - QQ Music (`@yakult-green-tea/qq-music-api` `3.3.9`)
  - NetEase Cloud Music (`@neteasecloudmusicapienhanced/api` `4.41.1` + the community web-source module `irtrdr/folium-netease`)
  - A local implementation of Folia's `/api/lyric-proxy` allow-listed relay (KuGou/QQ lyrics & covers, anonymous lyric fallback).
- **Music account sign-in**:
  - On the very first launch, after the existing startup dialogs, a one-time "Sign in to your music account" prompt appears (skipped automatically when already signed in; "Not now" is fine and you can sign in later in Settings);
  - **Settings → General → Music accounts**: one row per platform (NetEase Cloud Music / KuGou / QQ Music) showing Not signed in / Signed in as *nickname* / Sign-in expired, with a button that opens the normal login window (QR or form sign-in, account switch and sign-out all live there);
  - Sign-in state stays on this device and survives restarts.

#### Playback & system integration
- **System playback integration**: landscape-locked, immersive full-screen with status/navigation bars hidden; a genuine platform `MediaSession` + `MediaStyle` notification (title, artist, album, **album artwork**, play state, position, previous / play-pause / next), compatible with **Honor 灵动胶囊 (Magic Capsule), vivo 原子岛 (Atomic Island), OPPO/OnePlus 流体云 (Fluid Cloud), Xiaomi 超级岛 (Super Island)** and anything else that reads the system MediaSession (the shim polyfills the Media Session API WebView lacks and infers `playbackState` from the real audio element when the page reports `'none'`; a placeholder cover is used while artwork is missing); audio focus during playback; headset / Bluetooth media keys route back into Folia's transport.
- **Desktop lyrics from the notification / capsule**: the notification's 4th media action ("Desktop lyrics / Turn desktop lyrics off", visible in the expanded notification or the media control centre) and a MediaSession custom action (for capsules / media surfaces that list session custom actions) share the same state as the in-player switch; without the overlay permission a toast says where to grant it.
- **Lyrics on the notification / capsule** (switch, off by default): shows the current lyric as the subtitle of the media notification and capsule (some capsules only show the title).
- **Player gestures** (switch, on by default): on the player page, **double-tap** to pause/resume, **swipe left** for the next song, **swipe right** for the previous one, drag vertically on the **left half** to change screen brightness and on the **right half** to change media volume (glass pill OSD; brightness only affects the current window and never changes system settings); touches starting on buttons, sliders or dialogs and long presses are ignored; vertical drags starting in scrollable areas such as the lyric list scroll the page as usual.

#### Lyrics & desktop lyrics overlay
- **Lyric visualizers**: all 19 full-screen lyric animation styles of Folia (Tune, Sonnet, Tempera, Lumiere, Hanabi, Machi, Nebbia, Metaphor, Classic, Cadenza, Partita, Fume, Tilt, Claddagh, Monet, Pendolo, Cappella, Diorama, Still) and their tuning settings are kept.
- **Desktop lyrics overlay** (current + next line, above other apps):
  - Its switch sits at the top of the **player panel's "Lyrics" tab** (available for local and online songs) and stays in sync with Settings, the notification and the capsule; switching it on the first time opens the system "Display over other apps" page and turns the overlay on when you return;
  - **Same styles as the player**: the 19 lyric style names (Diorama, Claddagh, Pendolo, Lumiere, ...), each with its own typeface family, weight/italic, letter spacing, horizontal scale, size factor, glow and backdrop (e.g. Diorama = wide tracking + box backdrop, Claddagh = light with an outlined pill, Pendolo = monospace on a square dark plate); plus 5 colours (white / yellow / pink / cyan / green) and 4 sizes (S / M / L / XL);
  - **Show next line** switch; the overlay can be dragged anywhere and remembers its position, with **Reset position**;
  - **Copy current lyric** (copies "song - artist" when there is no lyric) for sharing;
  - Long lines scroll (marquee); without lyrics it shows `♪ song title`;
  - **Lock (touch-through)**: when on, the overlay no longer intercepts touches and cannot be dragged or tapped (**Settings → Playback → Desktop lyrics**, or the same switch shown in the player's Lyrics tab while the overlay is on);
  - **Opacity** in 4 steps (50 % / 70 % / 85 % / 100 %, default 100 %);
  - **Tap to play / pause** (switch, on by default): tap the overlay to toggle playback in sync with the player and notification; dragging still moves it.

#### Playback controls & phone utilities
(mostly in **Settings → Playback → "Phone (Android)", "Desktop lyrics" and "Backup & restore"** groups)
- **Sleep timer**: 5–240 minutes (default 15, one-tap presets 15/30/60/90/120), live countdown, pauses playback when it runs out; optional **"Pause after this track"**.
- **Playback speed**: 0.5× / 0.75× / 1× / 1.25× / 1.5× / 2×, kept across songs, pitch unchanged, synced to the notification/capsule playback rate.
- **Keep the screen on while playing** (switch, on by default).
- **Pause when headphones are unplugged** (switch, on by default): pauses when wired headphones are unplugged or Bluetooth audio disconnects.
- **Shake to skip** (switch, off by default): shake the phone for the next track while the screen is on (1.2 s cooldown).
- **Volume-key track skipping** (switch, off by default): volume up/down = next/previous; change volume with the Media volume slider while on.
- **In-app Media volume slider**: adjusts the system media volume (0–100 %, in step with the volume keys).
- **Show time and battery** (switch, off by default): a small `HH:MM · NN%` pill in the bottom-right corner, click-through, for the hidden status bar.
- **Play history**: records the recently played songs (up to 100); "View (N)" opens the list where tapping a song plays it again, with per-song remove and Clear history.
- **Background keep-alive (ignore battery optimization)**: Settings → Playback → "Phone (Android)" shows whether the app is exempt from battery optimization, with a "Go to settings" button that opens the system prompt and refreshes on return; the diagnostics report shows the state too.

#### Video layer library
- **Settings → Player → Video layer** lets you add several local videos at once; they are stored in a dedicated IndexedDB table in the app's private data and restored after a restart with no need to upload again. You can pick the current video and delete one; a video URL still works too.
- With **"Shuffle videos"** on, a different saved video is chosen after each song finishes (or each loop-one replay), with a 650 ms cross-fade between the old and new video.
- Videos live in the app's private data and are removed when the app is uninstalled or its data is cleared.

#### UI, data & feedback
- **Touch-first settings & controls**: Android always uses the compact top bar (large menu / search / close buttons) so options use the full screen width; cards get 16px radii and soft shadows, rows are 48px tall, anchor tabs 42px, segmented controls / buttons / selects 36–38px, sliders get a 22px thumb on a 4px track, switches and info buttons have enlarged hit areas; the two-column layout starts at 600px wide; the Help page hides desktop keyboard-shortcut tables; the player panel and home spine are tuned for landscape phones.
- **Trimmed settings**: keyboard shortcuts, developer page, window buttons, cursor rows, OBS, Linux-only fixes and other desktop-only entries are hidden; "思索 (Ponder)" tutorials and "速记簿 (Scratchpad)" are removed.
- **First-run dialogs appear only once**: release notes, "which view opens when you press play" and "Sign in to your music account" are remembered in native SharedPreferences; sign-ins, library and settings persist across restarts (fixed loopback port 37821 keeps the origin stable).
- **Onboarding tour (14 spotlight steps)**: on the very first launch, after the startup dialogs, a spotlight + card tour walks through the home library / search / wall & explore → Settings entry and overview → desktop lyrics → player gestures → background keep-alive → haptic feedback → motion settings → the player page and gesture cheat-sheet; steps about settings open the right sub-page automatically, the player step switches to the player page and returns home at the end. Finishing or skipping writes a native flag so it never auto-opens again; replay it via **Settings → General → Onboarding tour → Replay**.
- **Haptic feedback** (switch, on by default): a short 8 ms tick when tapping buttons / switches / tabs and similar controls (40 ms throttle; not inside the tour or anywhere marked `data-no-haptic`); under **Settings → Playback → Phone (Android)**.
- **Motion polish**: interactive controls scale to 0.94 over 120 ms on press and spring back over 240 ms on release (Web Animations API, off when reduced motion is on); the player-page brightness / volume gesture HUD is now a glass pill with an SVG icon, a live level bar and fade in/out.
- **Help page (rewritten for Folia-mobile)**: a guide (online sources, sign-in & local data, local music, video layer, phone features, diagnostics), project & feedback links (GitHub Issues / Releases / upstream Folia / AGPL-3.0), version and device info (copyable), and **Check for updates** (compares the numeric version of the latest GitHub release and links straight to the download).
- **Settings backup & restore**: export display/playback/lyrics/source settings and phone switches as JSON into `Download/Folia/`; restoring applies the file and reloads the page (sign-ins, the local library, covers and saved videos are excluded).
- **Diagnostics** behind the "诊断 / Diagnostics" button in the Settings title bar: a copyable report (Node state, backend logs, proxy log, live endpoint probes, media-session state and a "Test capsule" button).
- **Back key** closes an open dialog, sheet or the settings window first, and only exits (double press) when nothing is open.
- System file picker for imports (settings backup, lyrics, covers, video layer, ...) and exports saved to `Download/Folia/` (playlists, lyrics, settings backup, ...).
- Everything else — local playback, lyric visualizers, playlists, settings sync — is untouched Folia. See [`docs/CHANGES.md`](docs/CHANGES.md) and [`patches/`](patches).

### Download & install

- The APK is attached to this repository's **[Releases](../../releases)**: `Folia-Android-1.0.2.apk` (`1.0.2`, `versionCode 32`)
  - ~162 MB (162,665,546 bytes; the embedded Node 22 runtime `libnode.so` is ~113 MB)
  - SHA-256: `3987eaa9560dc654570c097471ba65f6562fe81d3b505afb1638e8929c0efda0`
  - `arm64-v8a` only, Android 8.0+ (minSdk 26, targetSdk 34), signed with the maintainer's release key (APK Signature Scheme v2). Uninstall any build signed with a different key first.
- On first launch the app extracts the bundled backends (~8,000 files); online sources become available once it finishes.
- Grant "All files access" when adding a local folder for the first time; Android 13+ asks for notification permission on first playback (needed for the playback notification / capsule); turning desktop lyrics on the first time asks for "Display over other apps".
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
- **Modifications**: 71 files of the Folia web app are modified (+5361 / −263 lines): removal of Ponder tutorials and the Scratchpad, mobile settings layout, wider player panel, narrower home spine, native-persisted first-run flags, same-origin API self-check exception for QQ/NetEase, touch CSS and viewport tweaks, video-layer library, playback speed, sleep-timer additions, play history, desktop-lyrics styles / lock (touch-through) / opacity / tap to play-pause / feed, player gestures (including left/right-half brightness and volume), the Music accounts settings group, first-launch sign-in prompt, the 14-step spotlight onboarding tour, haptic feedback and press-scale motion, background keep-alive (ignore battery optimization), rewritten Help page with update check, settings backup, etc. Details in [`docs/CHANGES.md`](docs/CHANGES.md) and [`patches/`](patches). All upstream copyright notices are kept and all modifications remain AGPL-3.0.
- **Third-party components**: Node.js 22 (MIT + third-party licenses, built by nodejs-mobile / AtFlun), KuGouMusicApi (MIT), `@yakult-green-tea/qq-music-api` (MIT), `@neteasecloudmusicapienhanced/api` (MIT) and others — see [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).
- No warranty of any kind. Online sources call public endpoints of their respective platforms; this project hosts and distributes no music. Use it for personal study only.
