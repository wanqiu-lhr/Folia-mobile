# 开源协议与合规说明 / License & Compliance

## 结论 / Summary

- **Folia**（`chthollyphile/folia-major`）以 **GNU AGPL-3.0** 发布（`LICENSE`、`package.json` 的 `license: AGPL-3.0`）。
- **folium-netease**（`irtrdr/folium-netease`）以 **AGPL-3.0** 发布。
- 因此，**Folia-mobile 作为一个整体（安卓容器 + 打补丁后的 Folia 网页构建 + 内置后端打包）以 AGPL-3.0 发布**。本仓库的 `LICENSE` 为 AGPL-3.0 原文；所有新增代码与修改同样以 AGPL-3.0 授权给任何人。
- 我们没有添加任何额外限制（无 "non-commercial"、无附加条款），符合 AGPL-3.0 第 7 条对额外条款的限制。

## AGPL-3.0 下的义务与本项目的履行方式

| AGPL-3.0 要求 | 本项目的做法 |
|---|---|
| 分发二进制时须提供完整对应源码（§6） | 本仓库即对应源码：`android/`（容器全部代码）、`nodeapp/`（后端入口与歌词中转）、`patches/`（对 Folia 与 folium-netease 的全部补丁）、`scripts/`（还原上游 → 打补丁 → 构建网页产物与 nodeapp → 打包 APK 的脚本）。任何人可用 `docs/BUILD.md` 的步骤从公开上游重建出相同 APK。 |
| 修改过的文件须保留原版权声明并显著标注已修改（§5a） | 未删除任何上游版权/许可声明；修改清单与逐行 diff 见 `docs/CHANGES.md` 与 `patches/`；`NOTICE` 中声明了修改事实。 |
| 整体（派生作品）须以同一许可授权（§5b、§5c） | 整个仓库（含安卓容器代码）以 AGPL-3.0 发布。 |
| 若通过网络向用户提供修改版，须向这些用户提供对应源码（§13） | 本应用本身不对外提供网络服务（仅本机回环 127.0.0.1）；仓库公开托管于 GitHub 即提供源码。若有人二次分发 APK，需遵守同样义务。 |
| 不得附加限制（§7、§10） | 无附加限制。 |
| 保留许可证与免责声明（§1、§5） | `LICENSE` 原文随仓库分发；`THIRD-PARTY-NOTICES.md` 列出上游与第三方组件。 |

> 说明：本仓库不提交体积巨大的第三方二进制与构建产物（`libnode.so`、`nodeapp.zip`、Folia 网页构建产物、图标）。它们是**构建产物**，由 `scripts/` 从公开上游与 npm 依赖生成。上游源码本身不在本仓库中重复分发，而是通过固定 commit 的补丁精确指向（patches 可完整重放）。这种"补丁 + 脚本"的形式是 AGPL 项目常见的对应源码提供方式；若你需要完整树，也可以直接对上游 checkout 应用补丁得到。

## 上游与其许可

| 项目 | 链接 | 版本 / 锚点 | 许可 |
|---|---|---|---|
| Folia | https://github.com/chthollyphile/folia-major | `0.8.4`，main @ `a5e21ea224109b714782c855e3498c132630b546`（2026-12-24） | AGPL-3.0 |
| folium-netease | https://github.com/irtrdr/folium-netease | `1.0.0` | AGPL-3.0 |
| nodejs-mobile（libnode 构建来源） | https://github.com/nodejs-mobile/nodejs-mobile / https://gitee.com/AtFlun/nodejs-mobile | `v22.23.2` 的 `android-libnode.zip` | MIT（Node.js 及第三方许可见其分发物） |

## 非代码资源的说明

- 应用图标、通知小图标：图标派生自 Folia 上游的 `build/icon.png`（AGPL-3.0 项目资源），通知小图标 `ic_stat_folia.xml` 与通知 / 桌面歌词图标 `ic_lyrics.xml` 为本项目手绘的简单矢量；均随项目以 AGPL-3.0 提供。
- 本项目不包含、不托管任何音乐、歌词或封面内容；在线音源请求由用户设备直接发往各音乐平台公开接口，与本项目维护者无关。

## 与上游的关系 / Relationship with upstream

- 本项目是**非官方**社区移植，与 Folia 作者 `chthollyphile` 无隶属或背书关系。
- 本项目对 Folia 的修改均公开在 `patches/`；若上游合并了部分修复（如移动端登录自检的同源放行），欢迎以上游为准。
- 本项目未使用任何官方未公开的商标、素材或代码；"Folia" 名称仅用于指明来源。

## 无担保

本项目按"现状"提供，不附带任何明示或默示的担保（包括适销性、特定用途适用性、不侵权）。详见 `LICENSE` 第 15、16 条。
