#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/lib/linux-common.sh"
python3 "$REPO_ROOT/scripts/initial-software/prepare.py" --group sysroot
association_sysroot="$REPO_ROOT/tools/arch-arm-sysroot"
association_output="$REPO_ROOT/SpatialStudio/runtime-supervisor/build/generated/file-associations/guest-tools"
mkdir -p "$association_output"
zig cc -target aarch64-linux-gnu --sysroot "$association_sysroot" -std=c11 -O2 -fPIE -pie -Wall -Wextra -Werror -I"$association_sysroot/usr/include/glib-2.0" -I"$association_sysroot/usr/lib/glib-2.0/include" -I"$association_sysroot/usr/include/gio-unix-2.0" "$REPO_ROOT/native/file-associations/service.c" "$association_sysroot/usr/lib/libgio-2.0.so" "$association_sysroot/usr/lib/libgobject-2.0.so" "$association_sysroot/usr/lib/libglib-2.0.so" -o "$association_output/file-associations"
