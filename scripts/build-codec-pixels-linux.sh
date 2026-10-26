#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
project="$REPO_ROOT"
llvm="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
mkdir -p "$1/arm64-v8a"
"$llvm/aarch64-linux-android35-clang" -O3 -fPIC -fvisibility=hidden -Wall -Wextra -Werror -shared "$project/SpatialStudio/codec-bridge/src/main/c/codec_pixels.c" -Wl,-z,relro,-z,now -o "$1/arm64-v8a/libspatial_codec_pixels.so"
