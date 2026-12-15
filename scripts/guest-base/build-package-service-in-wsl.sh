#!/usr/bin/env bash
# Cross-build guest PackageService (libalpm) for Arch ARM. WSL archlinux or
# aarch64 container. Never runs on the headset.
set -euo pipefail

REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
source "$REPO/scripts/lib/arch-build-common.sh"
SRC="$REPO/native/package-service/package-service.c"
OUT_DIR="$REPO/tools/package-service"
BUILD_DIR="$BUILD_ROOT/package-service"

NATIVE=0
[[ "$(uname -m)" == "aarch64" ]] && NATIVE=1

mkdir -p "$BUILD_DIR" "$OUT_DIR"

if [[ ${SPATIAL_BUILD_DOMAIN:-arch} != host ]]; then
  for _ in $(seq 1 60); do
    [[ -f /var/lib/pacman/db.lck ]] || break
    sleep 2
  done
fi

if [[ $NATIVE == 0 ]]; then
  if [[ ${SPATIAL_BUILD_DOMAIN:-arch} != host ]]; then
    pacman -S --needed --noconfirm aarch64-linux-gnu-gcc
  fi
  command -v aarch64-linux-gnu-gcc >/dev/null || {
    echo "FATAL: aarch64-linux-gnu-gcc is required on the build host" >&2
    exit 2
  }
  [[ -d "$SYSROOT/usr/include" ]] || {
    echo "FATAL: sysroot missing: $SYSROOT (run scripts/build-mesa-linux.sh first)" >&2
    exit 2
  }
  CC="aarch64-linux-gnu-gcc"
  CFLAGS=(-O2 -std=c11 -Wall -Wextra -I"$SYSROOT/usr/include" -Wl,-rpath-link,"$SYSROOT/usr/lib")
  LIBS=(
    "$SYSROOT/usr/lib/libalpm.so"
    "$SYSROOT/usr/lib/libarchive.so"
    "$SYSROOT/usr/lib/libcurl.so"
    "$SYSROOT/usr/lib/libssl.so"
    "$SYSROOT/usr/lib/libcrypto.so"
    # Arch libraries can require newer GLIBC symbols than the cross compiler ships.
    "$SYSROOT/usr/lib/libc.so.6"
  )
else
  if [[ ${SPATIAL_BUILD_DOMAIN:-arch} != host ]]; then
    pacman -S --needed --noconfirm base-devel pacman
  fi
  CC="gcc"
  CFLAGS=(-O2 -std=c11 -Wall -Wextra)
  LIBS=(-lalpm -larchive)
fi

"$CC" "${CFLAGS[@]}" -pthread -o "$BUILD_DIR/package-service" "$SRC" "${LIBS[@]}"
cp "$BUILD_DIR/package-service" "$OUT_DIR/package-service"
echo "PACKAGE-SERVICE-OK: $OUT_DIR/package-service"
