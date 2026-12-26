# 从源码构建 / Building from source

> 目标：从公开上游重新构建出与本仓库 Releases 中一致的 `Folia-Android-0.8.4.apk`（`versionName 0.8.4-android.24`，`versionCode 24`）。

## 1. 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17 | Gradle / AGP 8.6.1 要求 |
| Gradle | 8.9 | 仓库不提交 wrapper jar；用系统安装的 `gradle` |
| Android SDK | platform **35**、build-tools **35.0.0** | `ANDROID_HOME` 需指向 SDK 根目录 |
| Android NDK | **27.2.12479018** | `app/build.gradle` 中 `ndkVersion` 固定 |
| CMake | **3.22.1** | 构建 JNI 桥 |
| Node.js | ≥ 20（开发用 24） | 构建 Folia 网页与其 tool 脚本、打包 nodeapp |
| npm | 随 Node | 安装依赖（`--ignore-scripts` 可避开不需要的 postinstall） |
| Python | 3 | 脚本用来解包 / 打 `nodeapp.zip` |
| Git、curl、unzip | 任意 | 拉取上游与下载运行时 |

Ubuntu 示例：

```bash
sudo apt-get install -y openjdk-17-jdk python3 git curl unzip
# Android commandline-tools 安装后：
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools" \
           "ndk;27.2.12479018" "cmake;3.22.1"
```

## 2. 一键构建

```bash
git clone https://github.com/wanqiu-lhr/Folia-mobile.git
cd Folia-mobile

export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17
export GRADLE_USER_HOME=$HOME/.gradle
# 可选：GitHub 访问慢 / 被墙时
# export GH_PROXY=https://gh-proxy.com/
# 可选：libnode 下载地址换成 GitHub 原址（默认 Gitee 镜像）
# export LIBZIP_URL=https://github.com/AtFlun/nodejs-mobile/releases/download/v22.23.2/android-libnode.zip

scripts/build-web.sh       # 上游 Folia 0.8.4 + folium-netease → 补丁 → 网页产物
scripts/build-nodeapp.sh   # 三个在线音源后端 + 歌词中转 → nodeapp.zip
scripts/build-apk.sh       # Node 22 运行时（libnode.so + 头文件）+ 图标 → assembleRelease
```

产物：`android/app/build/outputs/apk/release/app-release.apk`（未配置 `android/keystore.properties` 时为 debug 签名，可安装但签名指纹与 Releases 不同）。

## 3. 每一步做了什么

### 3.1 `scripts/build-web.sh`

1. 克隆（可经 `GH_PROXY`）`chthollyphile/folia-major` 到 `.work/folia-major`，检出与补丁对应的提交 `a5e21ea2…`（0.8.4，2026-12-24）。
2. 应用 `patches/folia-0.8.4-android.patch`（已应用则自动跳过）。
3. 克隆 `irtrdr/folium-netease` 到 `.work/folium-netease`，应用 `patches/folium-netease-1.0.0-selfcheck.patch`，`npm ci` 后 `node tools/web.mjs` 生成 `dist/web/web.mjs`。
4. 把 `web.mjs` 放到 `folia-major/public/__folia_sources/web.mjs`，写 `.env.local`：

   ```ini
   VITE_KUGOU_API_BASE=/kugou
   VITE_QQ_API_BASE=/qq
   VITE_FOLIA_WEB_SOURCES=[{"module":"/__folia_sources/web.mjs","apiBase":"/netease"}]
   ```

5. 在 `folia-major` 里 `npm ci`（首次会装很多包），`npx vite build`。
6. 复制 `dist/` 到 `android/app/src/main/assets/www/`，并把 `web.mjs` 复制为 `android/app/src/main/assets/native/web.mjs`。

> 构建日志里可能出现一条 `[nebbia-strokes] ... fetch failed` 的警告（某个可选字体笔顺数据在线下载失败），不影响产物。
> 本机若 npm 的 `postinstall` 脚本在 Windows 上被安全软件拦截，可设 `NPM_FLAGS="--ignore-scripts"`（默认已是）。

### 3.2 `scripts/build-nodeapp.sh`

1. 在 `.work/nodeapp` 放入 `nodeapp/package.json`、`main.js`、`relay/relay-server.mjs`，并从 `folia-major/shared/` 复制 `lyricRelay.mjs`、`lyricProxyRelay.mjs`、`lyricProxyHosts.mjs`、`lyricFallbackHosts.mjs`。
2. `npm install --omit=dev` 安装：
   - `@neteasecloudmusicapienhanced/api@4.41.1`
   - `@yakult-green-tea/qq-music-api@3.3.9`
   - `express`
3. 下载 `MakcRe/KuGouMusicApi` tag `v1.6.0` 的 tarball（`kugoumusicapi` 未以该名字发布到 npm），再用 `npm install <tarball>` 安装为 `kugoumusicapi@1.6.0`（会带上它自己的依赖）。
4. 打成 `android/app/src/main/assets/nodeapp.zip`（zip 内路径以 `nodeapp/` 开头，约 8,316 个文件、29.3 MB；解压后约 69 MB）。

### 3.3 `scripts/build-apk.sh`

1. 下载 `android-libnode-v22.23.2.zip`（AtFlun/nodejs-mobile 的 Node 22.23.2 安卓构建），解出：
   - `libnode/bin/arm64-v8a/libnode.so` → `android/app/src/main/jniLibs/arm64-v8a/libnode.so`（约 113 MB）
   - `libnode/include/**` → `android/app/src/main/cpp/include/`
2. 复制 `folia-major/build/icon.png` → `android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png`。
3. 写 `android/local.properties`（若不存在），执行 `gradle --no-daemon assembleRelease`。

## 4. 签名

仓库不含任何签名密钥。发布构建请自建 keystore，并创建 `android/keystore.properties`（已在 `.gitignore` 中）：

```properties
storeFile=../release.keystore
storePassword=******
keyAlias=folia
keyPassword=******
```

生成密钥示例：

```bash
keytool -genkeypair -v -keystore release.keystore -alias folia \
  -keyalg RSA -keysize 2048 -validity 10000
```

没有该文件时，release 构建回退为 debug 签名（可以直接安装，但不能覆盖安装官方 Releases 的包，需要先卸载）。

## 5. 常见问题

- **Gradle 报 `Could not move temporary workspace … AccessDenied`（Windows + 某些杀毒/文件系统）**：Gradle 在 `caches/8.9/transforms` 下把临时目录原子改名失败。可把 `GRADLE_USER_HOME` 指到普通本地盘重试，或把报错里 `<hash>-<uuid>` 目录手动改名为 `<hash>` 后重跑（本仓库维护者环境用脚本自动做了这件事）。
- **`npm install` 卡在 npm registry**：设置 `npm_config_registry=https://registry.npmmirror.com`。
- **GitHub 克隆/下载慢**：设置 `GH_PROXY`（脚本会把它拼在克隆/下载 URL 前面），或手动把上游下载到 `.work/folia-major`、`.work/folium-netease`、`.work/kugoumusicapi-v1.6.0.tar.gz`。
- **没有 Android SDK / NDK**：必须准备；NDK 版本要精确为 `27.2.12479018`，CMake `3.22.1`，否则 AGP 会尝试下载或报错。
- **首次运行时在线音源不可用**：应用首次启动需要解压 `nodeapp.zip`（约 10–30 秒，视机型而定），期间 `/netease` 等请求会返回 502，解压并启动 Node 后自动恢复。设置页标题栏的「诊断」按钮可查看 Node 状态与各后端日志。
- **同一台设备装过别的签名的 Folia-mobile**：先卸载再安装（签名不同无法覆盖）。

## 6. 版本锚点

- Folia：`chthollyphile/folia-major` `main` @ `a5e21ea224109b714782c855e3498c132630b546`（`package.json` version `0.8.4`）
- folium-netease：`irtrdr/folium-netease` `1.0.0`
- KuGouMusicApi：`MakcRe/KuGouMusicApi` tag `v1.6.0`
- Node 运行时：`AtFlun/nodejs-mobile` release `v22.23.2` 的 `android-libnode.zip`
- 本应用：`versionName 0.8.4-android.24`，`versionCode 24`，`applicationId top.izuna.foliaandroid`
