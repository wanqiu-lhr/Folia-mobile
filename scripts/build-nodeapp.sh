#!/usr/bin/env bash
# Installs the three local Node.js music-source backends (KuGou / QQ / NetEase) plus Folia's lyric
# relay and packs them into android/app/src/main/assets/nodeapp.zip.
#   - npm registry: @neteasecloudmusicapienhanced/api 4.41.1, @yakult-green-tea/qq-music-api 3.3.9, express
#   - GitHub tarball: KuGouMusicApi v1.6.0 (kugoumusicapi is not published on npm under that name)
# Requirements: Node.js >= 20 (with npm), Python 3, and the patched Folia tree from build-web.sh
# (only its shared/lyric*.mjs files are copied).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORK_DIR:-$ROOT/.work}"
FOLIA_DIR="${FOLIA_DIR:-$WORK/folia-major}"
STAGE="$WORK/nodeapp"
NPM_FLAGS="${NPM_FLAGS:---ignore-scripts}"
GH_PROXY="${GH_PROXY:-}"

KUGOU_TAG="v1.6.0"
KUGOU_URL="${KUGOU_URL:-https://github.com/MakcRe/KuGouMusicApi/archive/refs/tags/$KUGOU_TAG.tar.gz}"
KUGOU_TARBALL="$WORK/kugoumusicapi-$KUGOU_TAG.tar.gz"

if [ ! -d "$FOLIA_DIR/shared" ]; then
  echo "[nodeapp] $FOLIA_DIR is missing - run scripts/build-web.sh first" >&2
  exit 1
fi

mkdir -p "$WORK"
if [ ! -f "$KUGOU_TARBALL" ]; then
  echo "[nodeapp] downloading KuGouMusicApi $KUGOU_TAG ..."
  curl -L --retry 3 --max-time 900 -o "$KUGOU_TARBALL" "$GH_PROXY$KUGOU_URL"
fi

rm -rf "$STAGE"
mkdir -p "$STAGE/relay"
cp "$ROOT/nodeapp/package.json" "$STAGE/"
cp "$ROOT/nodeapp/main.js" "$STAGE/"
cp "$ROOT/nodeapp/relay/relay-server.mjs" "$STAGE/relay/"
for f in lyricRelay.mjs lyricProxyRelay.mjs lyricProxyHosts.mjs lyricFallbackHosts.mjs; do
  cp "$FOLIA_DIR/shared/$f" "$STAGE/relay/"
done

# shellcheck disable=SC2086
( cd "$STAGE" && npm install --omit=dev $NPM_FLAGS --no-audit --no-fund )
# The KuGou tarball carries its own package.json (name kugoumusicapi, version 1.6.0) and dependencies.
# shellcheck disable=SC2086
( cd "$STAGE" && npm install --omit=dev $NPM_FLAGS --no-audit --no-fund "$KUGOU_TARBALL" )

mkdir -p "$ROOT/android/app/src/main/assets"
python3 - "$STAGE" "$ROOT/android/app/src/main/assets/nodeapp.zip" <<'PYZIP'
import os, sys, zipfile
src, out = sys.argv[1], sys.argv[2]
count = 0
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for dp, dn, fn in os.walk(src):
        rel_dir = os.path.relpath(dp, src).replace("\\", "/")
        if rel_dir == ".tmp" or rel_dir.startswith(".tmp/"):
            continue
        for f in sorted(fn):
            full = os.path.join(dp, f)
            if os.path.islink(full):
                continue
            rel = os.path.relpath(full, src).replace("\\", "/")
            z.write(full, "nodeapp/" + rel)
            count += 1
print(f"[nodeapp] zipped {count} files -> {out} ({os.path.getsize(out) / 1048576:.1f} MB)")
PYZIP
