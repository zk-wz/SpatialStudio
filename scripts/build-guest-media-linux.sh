#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot
sysroot="$REPO_ROOT/tools/arch-arm-sysroot"
output="$REPO_ROOT/SpatialStudio/runtime-supervisor/build/generated/guest-media/guest-tools"
mkdir -p "$output"
zig cc -target aarch64-linux-gnu --sysroot "$sysroot" -std=c11 -O2 -fPIE -pie -Wall -Wextra -Werror -I"$sysroot/usr/include/glib-2.0" -I"$sysroot/usr/lib/glib-2.0/include" -I"$sysroot/usr/include/curl" "$REPO_ROOT/native/guest-media/mpris.c" "$sysroot/usr/lib/libgio-2.0.so" "$sysroot/usr/lib/libgobject-2.0.so" "$sysroot/usr/lib/libglib-2.0.so" "$sysroot/usr/lib/libcurl.so" -o "$output/mpris"
