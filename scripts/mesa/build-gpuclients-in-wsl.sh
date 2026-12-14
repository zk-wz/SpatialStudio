#!/usr/bin/env bash
# Cross-build the GPU probe clients (guest-vk-probe, guest-egl-probe) for the
# Arch ARM guest. Runs INSIDE a Linux host (WSL2 archlinux x86_64 cross path,
# or aarch64 container native fallback). Never run on the device.
# Links against the fixed ARM sysroot supplied by the selected initial patch.
set -euo pipefail

REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
source "$REPO/scripts/lib/arch-build-common.sh"
SRC_DIR="$REPO/native/gpu-probes"
OUT_DIR="$REPO/tools/gpu-probes"
BUILD_DIR="$BUILD_ROOT/gpu-probes"

NATIVE=0
[[ "$(uname -m)" == "aarch64" ]] && NATIVE=1

# Only the isolated fallback provisions a separate host toolchain.
if [[ ${SPATIAL_BUILD_DOMAIN:-arch} != host ]]; then
  if ! command -v gcc >/dev/null || ! command -v wayland-scanner >/dev/null || [[ ! -f /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml ]]; then
    pacman -Syu --needed --noconfirm gcc wayland wayland-protocols
  fi
  if [[ $NATIVE == 0 ]] && ! command -v aarch64-linux-gnu-gcc >/dev/null; then
    pacman -S --needed --noconfirm aarch64-linux-gnu-gcc
  fi
fi
for tool in wayland-scanner gcc; do
  command -v "$tool" >/dev/null || { echo "FATAL: missing host tool: $tool" >&2; exit 2; }
done

if [[ $NATIVE == 0 ]]; then
  command -v aarch64-linux-gnu-gcc >/dev/null || { echo "FATAL: missing global aarch64-linux-gnu-gcc" >&2; exit 2; }

  # Sysroot must exist (Mesa build ran first). Fail fast if not.
  [[ -d "$SYSROOT/usr/include" ]] || {
    echo "FATAL: sysroot missing: $SYSROOT (run scripts/build-mesa-linux.sh first)" >&2
    exit 2
  }
  CC="aarch64-linux-gnu-gcc"
  # Final Guest packages ship the loader but not vulkan-headers. Expose only
  # Khronos headers after the target includes, never Bionic or Android libraries.
  khronos="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include"
  mkdir -p "$BUILD_DIR/khronos"
  for group in vulkan vk_video; do
    ln -sfnT "$khronos/$group" "$BUILD_DIR/khronos/$group"
  done
  EXTRA=(-I"$SYSROOT/usr/include" -idirafter "$BUILD_DIR/khronos")
  VK_LIB="$SYSROOT/usr/lib/libvulkan.so"
  EGL_LIB="$SYSROOT/usr/lib/libEGL.so"
  GLES_LIB="$SYSROOT/usr/lib/libGLESv2.so"
  WAYLAND_LIB="$SYSROOT/usr/lib/libwayland-client.so"
  WAYLAND_EGL_LIB="$SYSROOT/usr/lib/libwayland-egl.so"
else
  if [[ ${SPATIAL_BUILD_DOMAIN:-arch} != host ]]; then
    pacman -S --needed --noconfirm \
      base-devel wayland wayland-protocols vulkan-icd-loader libglvnd mesa libffi
  fi
  CC="gcc"
  EXTRA=()
  VK_LIB="-lvulkan"
  EGL_LIB="-lEGL"
  GLES_LIB="-lGLESv2"
  WAYLAND_EGL_LIB="-lwayland-egl"
  WAYLAND_LIB="-lwayland-client"
fi

mkdir -p "$BUILD_DIR" "$OUT_DIR"

# xdg-shell client code is generated at build time, never committed.
# (wayland-scanner 1.26 requires explicit input+output file args.)
wayland-scanner client-header \
  /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml \
  "$BUILD_DIR/xdg-shell-client-protocol.h"
wayland-scanner private-code \
  /usr/share/wayland-protocols/stable/xdg-shell/xdg-shell.xml \
  "$BUILD_DIR/xdg-shell-client-protocol.c"

# Cross mode links the target libs by explicit path: -L$SYSROOT/usr/lib would
# put the sysroot's libc.so linker script (absolute /usr/lib GROUP paths) into
# the search path and break the link. glibc itself resolves from the cross
# gcc's own sysroot (/usr/aarch64-linux-gnu).
CFLAGS=(-O2 -std=c11 -Wall -Wextra -I"$BUILD_DIR" "${EXTRA[@]}")
if [[ $NATIVE == 0 ]]; then
  # resolve DT_NEEDED of the explicit target .so files (libwayland-client
  # needs libffi.so.8) without putting the sysroot's libc.so script on the
  # regular -L path
  CFLAGS+=(-Wl,-rpath-link,"$SYSROOT/usr/lib")
fi

"$CC" "${CFLAGS[@]}" \
  -o "$BUILD_DIR/guest-vk-probe" \
  "$SRC_DIR/vk_probe.c" "$BUILD_DIR/xdg-shell-client-protocol.c" \
  "$VK_LIB" "$WAYLAND_LIB"

"$CC" "${CFLAGS[@]}" \
  -o "$BUILD_DIR/guest-egl-probe" \
  "$SRC_DIR/egl_probe.c" "$BUILD_DIR/xdg-shell-client-protocol.c" \
  "$EGL_LIB" "$GLES_LIB" "$WAYLAND_LIB" "$WAYLAND_EGL_LIB"

cp "$BUILD_DIR/guest-vk-probe" "$BUILD_DIR/guest-egl-probe" "$OUT_DIR/"
echo "PROBES-OK: $OUT_DIR"
