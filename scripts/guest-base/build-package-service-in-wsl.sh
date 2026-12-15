#!/usr/bin/env bash
# Cross-build guest PackageService against the fixed ARM sysroot.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
source "$REPO/scripts/lib/arch-build-common.sh"
SRC="$REPO/native/package-service/package-service.c"
OUT_DIR="$REPO/tools/package-service"
BUILD_DIR="$BUILD_ROOT/package-service"

mkdir -p "$BUILD_DIR" "$OUT_DIR"
aarch64-linux-gnu-gcc -O2 -std=c11 -Wall -Wextra -pthread \
  -I"$SYSROOT/usr/include" -Wl,-rpath-link,"$SYSROOT/usr/lib" \
  -o "$BUILD_DIR/package-service" "$SRC" \
  "$SYSROOT"/usr/lib/{libalpm.so,libarchive.so,libcurl.so,libssl.so,libcrypto.so,libc.so.6}
cp "$BUILD_DIR/package-service" "$OUT_DIR/package-service"
echo "PACKAGE-SERVICE-OK: $OUT_DIR/package-service"
