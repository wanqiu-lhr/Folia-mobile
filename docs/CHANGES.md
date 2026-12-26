# 相对上游 Folia 的改动 / Changes vs upstream Folia

Base: `chthollyphile/folia-major` **0.8.4**, main @ `a5e21ea224109b714782c855e3498c132630b546` (2026-12-24).

所有网页端改动都保存在 [`patches/folia-0.8.4-android.patch`](../patches/folia-0.8.4-android.patch)（42 个文件，约 +637 / −206 行），可用 `git apply` 重放；网易云网页模块的改动在 [`patches/folium-netease-1.0.0-selfcheck.patch`](../patches/folium-netease-1.0.0-selfcheck.patch)。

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
