#!/usr/bin/env bash
# Cross-build the GPU probe clients (guest-vk-probe, guest-egl-probe) for the
# Arch ARM guest. Runs INSIDE a Linux host (WSL2 archlinux x86_64 cross path,
# or aarch64 container native fallback). Never run on the device.
# Depends on the Arch ARM sysroot (built by build-in-wsl.sh); ensures any
# sysroot package this step needs that the Mesa build did not install.
set -euo pipefail

REPO="${REPO_DIR:-/mnt/d/Projects/Development/XR/SpatialDesktop}"
SRC_DIR="$REPO/native/gpu-probes"
OUT_DIR="$REPO/tools/gpu-probes"
BUILD_DIR="/opt/sd-build/gpu-probes"
SYSROOT="/opt/sd-arm-sysroot"
ARM_CONF="/tmp/archarm-pacman.conf"

NATIVE=0
[[ "$(uname -m)" == "aarch64" ]] && NATIVE=1

# The Mesa build may be running in the same distro (gradle chains both):
# wait out its pacman lock instead of failing the probe build.
for _ in $(seq 1 120); do
  [[ -f /var/lib/pacman/db.lck ]] || break
  sleep 5
done

pacman -Syu --noconfirm || {
  pacman-key --init
  pacman-key --populate archlinux
  pacman -Syu --noconfirm
}

if [[ $NATIVE == 0 ]]; then
  # Host tools: cross gcc + wayland-scanner + protocol XMLs.
  pacman -S --needed --noconfirm aarch64-linux-gnu-gcc wayland wayland-protocols

  # Sysroot must exist (Mesa build ran first). Fail fast if not.
  [[ -d "$SYSROOT/usr/include" ]] || {
    echo "FATAL: sysroot missing: $SYSROOT (run scripts/build-mesa.ps1 first)" >&2
    exit 2
  }
  # Recreate the ARM pacman.conf if the Mesa run predates it (idempotent).
  if [[ ! -f "$ARM_CONF" ]]; then
    cat > "$ARM_CONF" <<EOF
[options]
Architecture = aarch64
DBPath = /opt/sd-arm-db/
CacheDir = /var/cache/pacman/pkg
SigLevel = Required DatabaseOptional
CheckSpace

[core]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo

[extra]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo

[alarm]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo
EOF
  fi
  # Probe link-time deps: vulkan loader, glvnd EGL/GLESv2 dispatchers, GLES
  # headers (mesa package), wayland-client libs.
  pacman --config "$ARM_CONF" -r "$SYSROOT" -S --needed --noconfirm \
    vulkan-icd-loader libglvnd mesa wayland wayland-protocols libffi
  CC="aarch64-linux-gnu-gcc"
  EXTRA=(-I"$SYSROOT/usr/include")
  VK_LIB="$SYSROOT/usr/lib/libvulkan.so"
  EGL_LIB="$SYSROOT/usr/lib/libEGL.so"
  GLES_LIB="$SYSROOT/usr/lib/libGLESv2.so"
  WAYLAND_LIB="$SYSROOT/usr/lib/libwayland-client.so"
  WAYLAND_EGL_LIB="$SYSROOT/usr/lib/libwayland-egl.so"
else
  pacman -S --needed --noconfirm \
    base-devel wayland wayland-protocols vulkan-icd-loader libglvnd mesa libffi
  CC="gcc"
  EXTRA=()
  VK_LIB="-lvulkan"
  EGL_LIB="-lEGL"
  GLES_LIB="-lGLESv2"
  WAYLAND_EGL_LIB="-lwayland-egl"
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
