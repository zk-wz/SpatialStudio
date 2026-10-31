#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/lib/linux-common.sh"
keyring_sysroot="$REPO_ROOT/tools/arch-arm-sysroot"
keyring_output="$REPO_ROOT/SpatialStudio/runtime-supervisor/build/generated/credential-keyring/credential-keyring"
mkdir -p "$keyring_output"
zig cc -target aarch64-linux-gnu --sysroot "$keyring_sysroot" -std=c11 -O2 -Wall -Wextra -Werror -I"$keyring_sysroot/usr/include/glib-2.0" -I"$keyring_sysroot/usr/lib/glib-2.0/include" -I"$keyring_sysroot/usr/include/libsecret-1" "$REPO_ROOT/native/credential-keyring/service.c" "$keyring_sysroot/usr/lib/libsecret-1.so" "$keyring_sysroot/usr/lib/libgio-2.0.so" "$keyring_sysroot/usr/lib/libgobject-2.0.so" "$keyring_sysroot/usr/lib/libglib-2.0.so" -o "$keyring_output/keyring-helper"
python3 "$REPO_ROOT/scripts/guest-keyring/prepare.py"
