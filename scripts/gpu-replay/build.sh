#!/usr/bin/env bash
set -euo pipefail
cd "${REPO_DIR:?run through the project Arch build entry}"
gpu_replay_jobs="${1:-2}"
[[ "$gpu_replay_jobs" =~ ^[1-8]$ ]] || { printf 'jobs must be 1..8\n' >&2; exit 2; }
python3 -c 'import sys; sys.path.insert(0,"scripts/gpu-replay"); from prepare import verify; verify()'
gpu_replay_source="$REPO_DIR/tools/gpu-replay/source"
gpu_replay_build="$REPO_DIR/tools/gpu-replay/build-arm64"
gpu_replay_cmake="$REPO_DIR/tools/gpu-replay/host-tools/cmake/data/bin/cmake"
# Re-resolve dependency locations after a toolchain/sysroot move; keep compiled objects.
"$gpu_replay_cmake" --fresh -S "$gpu_replay_source" -B "$gpu_replay_build" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$REPO_DIR/scripts/gpu-replay/arm64.cmake" -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_FLAGS_RELEASE='-O1 -DNDEBUG' -DGFXRECON_ENABLE_OPENXR=OFF -DGFXRECON_TOCPP_SUPPORT=OFF -DBUILD_WSI_XCB_SUPPORT=OFF -DBUILD_WSI_XLIB_SUPPORT=OFF -DBUILD_WSI_DISPLAY_SUPPORT=OFF -DBUILD_WSI_WAYLAND_SUPPORT=ON -DBUILD_WERROR=OFF -DHEADLESS=ON
"$gpu_replay_cmake" --build "$gpu_replay_build" --parallel "$gpu_replay_jobs" --target VkLayer_gfxreconstruct gfxrecon-replay gfxrecon-info gfxrecon-convert
mkdir -p "$REPO_DIR/tmp/gpu-replay/bin"
cp "$gpu_replay_build/layer/libVkLayer_gfxreconstruct.so" "$gpu_replay_build/tools/replay/gfxrecon-replay" "$gpu_replay_build/tools/info/gfxrecon-info" "$gpu_replay_build/tools/convert/gfxrecon-convert" "$REPO_DIR/tmp/gpu-replay/bin/"
aarch64-linux-gnu-strip --strip-unneeded "$REPO_DIR"/tmp/gpu-replay/bin/*
sha256sum "$REPO_DIR"/tmp/gpu-replay/bin/* > "$REPO_DIR/tmp/gpu-replay/SHA256SUMS"
