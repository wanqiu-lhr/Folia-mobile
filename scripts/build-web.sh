#!/usr/bin/env bash
# Builds the patched Folia 0.8.4 web bundle and the NetEase web-source module (folium-netease), then
# stages them into android/app/src/main/assets/www and android/app/src/main/assets/native.
# Requirements: git, Node.js >= 20, npm, Python 3.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORK_DIR:-$ROOT/.work}"
FOLIA_DIR="${FOLIA_DIR:-$WORK/folia-major}"
FOLIUM_NETEASE_DIR="${FOLIUM_NETEASE_DIR:-$WORK/folium-netease}"

# Upstream snapshot the patches were made against: folia-major main @ 2026-12-24, version 0.8.4.
FOLIA_COMMIT="${FOLIA_COMMIT:-a5e21ea224109b714782c855e3498c132630b546}"
FOLIA_REPO="${FOLIA_REPO:-https://github.com/chthollyphile/folia-major.git}"
FOLIUM_NETEASE_REPO="${FOLIUM_NETEASE_REPO:-https://github.com/irtrdr/folium-netease.git}"
# Set GH_PROXY (e.g. https://gh-proxy.com/) when GitHub is slow or blocked.
GH_PROXY="${GH_PROXY:-}"
NPM_FLAGS="${NPM_FLAGS:---ignore-scripts}"

mkdir -p "$WORK"

if [ ! -d "$FOLIA_DIR/.git" ]; then
  git clone "$GH_PROXY$FOLIA_REPO" "$FOLIA_DIR"
fi
git -C "$FOLIA_DIR" fetch --all --tags >/dev/null 2>&1 || true
git -C "$FOLIA_DIR" checkout -q "$FOLIA_COMMIT" 2>/dev/null || git -C "$FOLIA_DIR" checkout -q main
if git -C "$FOLIA_DIR" apply --check "$ROOT/patches/folia-0.8.4-android.patch" 2>/dev/null; then
  git -C "$FOLIA_DIR" apply "$ROOT/patches/folia-0.8.4-android.patch"
  echo "[web] applied patch folia-0.8.4-android.patch"
else
  echo "[web] patch already applied (or tree differs) - continuing"
fi

if [ ! -d "$FOLIUM_NETEASE_DIR/.git" ]; then
  git clone "$GH_PROXY$FOLIUM_NETEASE_REPO" "$FOLIUM_NETEASE_DIR"
fi
git -C "$FOLIUM_NETEASE_DIR" checkout -q main 2>/dev/null || true
if ! grep -q "Folia Android: a same-origin API" "$FOLIUM_NETEASE_DIR/netease/core/neteaseSelfCheck.ts"; then
  git -C "$FOLIUM_NETEASE_DIR" apply "$ROOT/patches/folium-netease-1.0.0-selfcheck.patch"
  echo "[web] applied patch folium-netease-1.0.0-selfcheck.patch"
fi

# shellcheck disable=SC2086
( cd "$FOLIUM_NETEASE_DIR" && npm ci $NPM_FLAGS --no-audit --no-fund && node tools/web.mjs )

(
  cd "$FOLIA_DIR"
  mkdir -p public/__folia_sources
  cp "$FOLIUM_NETEASE_DIR/dist/web/web.mjs" public/__folia_sources/web.mjs
  cat > .env.local <<'ENV'
VITE_KUGOU_API_BASE=/kugou
VITE_QQ_API_BASE=/qq
VITE_FOLIA_WEB_SOURCES=[{"module":"/__folia_sources/web.mjs","apiBase":"/netease"}]
ENV
  npm ci $NPM_FLAGS --no-audit --no-fund || npm install $NPM_FLAGS --no-audit --no-fund
  npx vite build
)

WWW="$ROOT/android/app/src/main/assets/www"
rm -rf "$WWW"
mkdir -p "$WWW"
cp -r "$FOLIA_DIR/dist/." "$WWW/"

# AppServer serves the NetEase web-source module from assets/native/web.mjs under /__folia_sources/web.mjs
# (aapt skips asset directories whose names start with an underscore).
cp "$FOLIUM_NETEASE_DIR/dist/web/web.mjs" "$ROOT/android/app/src/main/assets/native/web.mjs"
echo "[web] done: $WWW"
