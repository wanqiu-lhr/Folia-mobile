#!/usr/bin/env bash
# Fetches the Node.js 22 Android runtime (libnode.so + headers), copies the launcher icon from the
# Folia tree, and builds android/app/build/outputs/apk/release/app-release.apk.
#
# Requirements: JDK 17, Gradle 8.9, Android SDK (platform 35, build-tools 35), NDK 27.2.12479018,
# CMake 3.22.1, ANDROID_HOME exported; build-web.sh and build-nodeapp.sh already run.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORK_DIR:-$ROOT/.work}"
FOLIA_DIR="${FOLIA_DIR:-$WORK/folia-major}"
ANDROID_DIR="$ROOT/android"

# Node 22.23.2 (nodejs-mobile libnode, arm64-v8a). Override with LIBZIP_URL if needed.
LIBZIP_URL="${LIBZIP_URL:-https://gitee.com/AtFlun/nodejs-mobile/releases/download/v22.23.2/android-libnode.zip}"
LIBZIP="$WORK/android-libnode.zip"

mkdir -p "$WORK"
if [ ! -f "$LIBZIP" ]; then
  echo "[apk] downloading Node 22 Android runtime ..."
  curl -L --retry 3 --max-time 1800 -o "$LIBZIP" "$LIBZIP_URL"
fi

python3 - "$LIBZIP" "$ANDROID_DIR" <<'PY'
import os, sys, zipfile
zip_path, android_dir = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(zip_path) as z:
    for info in z.infolist():
        name = info.filename
        if name == "libnode/bin/arm64-v8a/libnode.so":
            dst = os.path.join(android_dir, "app/src/main/jniLibs/arm64-v8a/libnode.so")
        elif name.startswith("libnode/include/"):
            dst = os.path.join(android_dir, "app/src/main/cpp", name.replace("libnode/", ""))
        else:
            continue
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with z.open(info) as src, open(dst, "wb") as out:
            out.write(src.read())
        print("[apk] extracted", name)
PY

# Launcher icon: Folia's own build/icon.png (build icon source, not committed here).
if [ -f "$FOLIA_DIR/build/icon.png" ]; then
  mkdir -p "$ANDROID_DIR/app/src/main/res/mipmap-xxxhdpi"
  cp "$FOLIA_DIR/build/icon.png" "$ANDROID_DIR/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png"
fi

cd "$ANDROID_DIR"
[ -f local.properties ] || echo "sdk.dir=${ANDROID_HOME:-$ANDROID_SDK_ROOT}" > local.properties
gradle --no-daemon assembleRelease
echo "[apk] built: $ANDROID_DIR/app/build/outputs/apk/release/app-release.apk"
