#!/usr/bin/env bash
# Cross-build the GPU probe clients (guest-vk-probe, guest-egl-probe) for the
# Arch ARM guest on the x86-64 build machine. Never run on the device.
# Links against the fixed ARM sysroot supplied by the selected initial patch.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
source "$REPO/scripts/lib/arch-build-common.sh"
SRC_DIR="$REPO/native/gpu-probes"
OUT_DIR="$REPO/tools/gpu-probes"
BUILD_DIR="$BUILD_ROOT/gpu-probes"

# The guest ships the Vulkan loader but not its headers. Do not expose Bionic.
khronos="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include"
mkdir -p "$BUILD_DIR/khronos" "$OUT_DIR"
for group in vulkan vk_video; do
  ln -sfnT "$khronos/$group" "$BUILD_DIR/khronos/$group"
done

# xdg-shell client code is generated at build time, never committed.
# (wayland-scanner 1.26 requires explicit input+output file args.)
wayland-scanner client-header \
  /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml \
  "$BUILD_DIR/xdg-shell-client-protocol.h"
wayland-scanner private-code \
  /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml \
  "$BUILD_DIR/xdg-shell-client-protocol.c"

# Use the guest's versioned libc for target symbol versions, not the host
# cross toolchain's libc or Arch's linker script with absolute GROUP paths.
CFLAGS=(-O2 -std=c11 -Wall -Wextra -I"$BUILD_DIR" -I"$SYSROOT/usr/include"
        -idirafter "$BUILD_DIR/khronos" -Wl,-rpath-link,"$SYSROOT/usr/lib")

aarch64-linux-gnu-gcc "${CFLAGS[@]}" \
  -o "$BUILD_DIR/guest-vk-probe" \
  "$SRC_DIR/vk_probe.c" "$BUILD_DIR/xdg-shell-client-protocol.c" \
  "$SYSROOT"/usr/lib/{libvulkan.so,libwayland-client.so,libc.so.6}

aarch64-linux-gnu-gcc "${CFLAGS[@]}" \
  -o "$BUILD_DIR/guest-egl-probe" \
  "$SRC_DIR/egl_probe.c" "$BUILD_DIR/xdg-shell-client-protocol.c" \
  "$SYSROOT"/usr/lib/{libEGL.so,libGLESv2.so,libwayland-client.so,libwayland-egl.so,libc.so.6}

cp "$BUILD_DIR/guest-vk-probe" "$BUILD_DIR/guest-egl-probe" "$OUT_DIR/"
echo "PROBES-OK: $OUT_DIR"
