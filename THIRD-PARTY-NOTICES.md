# 第三方组件与许可 / Third-party components and licenses

本仓库自身的代码（`android/`、`nodeapp/`、`scripts/`）以 AGPL-3.0 发布。以下是随源码引用或随 APK 分发的第三方组件。
All third-party components are used under their respective licenses; nothing here changes those licenses.

## 上游项目 / Upstream projects

| 组件 | 版本 / 来源 | 许可 |
|---|---|---|
| Folia (`chthollyphile/folia-major`) | 0.8.4 · https://github.com/chthollyphile/folia-major | GNU AGPL-3.0（全文见 `LICENSE`） |
| folium-netease (`irtrdr/folium-netease`) | 1.0.0 · https://github.com/irtrdr/folium-netease | GNU AGPL-3.0 |

APK 中的网页资源（`assets/www/`）是 Folia 0.8.4 的修改版构建（补丁见 `patches/`），其内嵌的 npm 依赖（React、framer-motion、lucide-react、i18next 等）按 Folia 上游的 `package.json`/`package-lock.json` 各自许可分发（MIT/ISC/Apache-2.0 等）。

## 内置 Node 运行时 / Embedded Node.js runtime

| 组件 | 说明 | 许可 |
|---|---|---|
| Node.js 22.23.2 | `libnode.so` 来自 [AtFlun/nodejs-mobile](https://gitee.com/AtFlun/nodejs-mobile) 的 `v22.23.2` android-libnode 构建（上游 [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile)） | Node.js 为 MIT，并包含 OpenSSL、V8、ICU、zlib 等第三方组件（各自许可，随 Node.js 分发物提供） |
| nodejs-mobile patches / libc++_shared.so | Android 适配与 C++ 标准库（随 NDK 分发） | MIT / Apache-2.0 with LLVM exception |

Node.js 的完整许可文本见 https://github.com/nodejs/node/blob/main/LICENSE 及分发物内的 `LICENSE` 文件。

## 内置在线音源后端（`nodeapp.zip`，构建时安装）/ Bundled backends (installed at build time)

| 包 | 版本 | 许可 |
|---|---|---|
| `@neteasecloudmusicapienhanced/api` | 4.41.1 · https://www.npmjs.com/package/@neteasecloudmusicapienhanced/api | MIT |
| `@yakult-green-tea/qq-music-api` | 3.3.9 · https://www.npmjs.com/package/@yakult-green-tea/qq-music-api | MIT |
| `kugoumusicapi` (MakcRe/KuGouMusicApi) | 1.6.0 · https://github.com/MakcRe/KuGouMusicApi （GitHub tag `v1.6.0` 源码压缩包，非 npm 发布） | MIT |

以及它们各自的传递依赖（express、koa、axios、jsdom、music-metadata、qrcode、node-forge 等），许可见各包 `package.json` 及 `node_modules/*/LICENSE`。

## 仅用于构建 / Build-time only

| 组件 | 许可 |
|---|---|
| Android Gradle Plugin 8.6.1 / Gradle 8.9 | Apache-2.0 |
| Android NDK 27.2.12479018 / CMake 3.22.1 | 各自随 Android SDK 的许可（Apache-2.0 / BSD 等） |
| Vite、TypeScript 等（来自上游 package.json） | MIT / Apache-2.0 |

## 免责声明 / Disclaimer

- 本项目不托管、不缓存、不分发任何音乐、歌词或封面内容。
- 在线音源功能通过各音乐平台公开接口实现，仅用于个人学习与研究；请遵守当地法律与平台服务条款，勿用于商业用途或大规模抓取。
- 本项目与各音乐平台、Folia 原作者、nodejs-mobile 均无隶属或背书关系。
