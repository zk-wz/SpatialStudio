#!/usr/bin/env bash
# Cross-build guest PackageService (libalpm) for Arch ARM. WSL archlinux or
# aarch64 container. Never runs on the headset.
set -euo pipefail

REPO="${REPO_DIR:-/mnt/d/Projects/Development/XR/SpatialDesktop}"
SRC="$REPO/native/package-service/package-service.c"
OUT_DIR="$REPO/tools/package-service"
BUILD_DIR="/opt/sd-build/package-service"
SYSROOT="/opt/sd-arm-sysroot"
ARM_CONF="/tmp/archarm-pacman.conf"

NATIVE=0
[[ "$(uname -m)" == "aarch64" ]] && NATIVE=1

mkdir -p "$BUILD_DIR" "$OUT_DIR"

for _ in $(seq 1 60); do
  [[ -f /var/lib/pacman/db.lck ]] || break
  sleep 2
done

if [[ $NATIVE == 0 ]]; then
  pacman -S --needed --noconfirm aarch64-linux-gnu-gcc || true
  [[ -d "$SYSROOT/usr/include" ]] || {
    echo "FATAL: sysroot missing: $SYSROOT (run scripts/build-mesa.ps1 first)" >&2
    exit 2
  }
  if [[ ! -f "$ARM_CONF" ]]; then
    cat > "$ARM_CONF" <<EOF
[options]
Architecture = aarch64
DBPath = /opt/sd-arm-db/
CacheDir = /var/cache/pacman/pkg
SigLevel = Optional TrustAll
[core]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
[extra]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
[alarm]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
EOF
  fi
  pacman --config "$ARM_CONF" -r "$SYSROOT" -S --needed --noconfirm pacman libarchive curl openssl
  CC="aarch64-linux-gnu-gcc"
  CFLAGS=(-O2 -std=c11 -Wall -Wextra -I"$SYSROOT/usr/include" -Wl,-rpath-link,"$SYSROOT/usr/lib")
  LIBS=(
    "$SYSROOT/usr/lib/libalpm.so"
    "$SYSROOT/usr/lib/libarchive.so"
    "$SYSROOT/usr/lib/libcurl.so"
    "$SYSROOT/usr/lib/libssl.so"
    "$SYSROOT/usr/lib/libcrypto.so"
  )
else
  pacman -S --needed --noconfirm base-devel pacman
  CC="gcc"
  CFLAGS=(-O2 -std=c11 -Wall -Wextra)
  LIBS=(-lalpm)
fi

"$CC" "${CFLAGS[@]}" -o "$BUILD_DIR/package-service" "$SRC" "${LIBS[@]}"
cp "$BUILD_DIR/package-service" "$OUT_DIR/package-service"
echo "PACKAGE-SERVICE-OK: $OUT_DIR/package-service"
