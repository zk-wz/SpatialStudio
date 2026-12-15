#!/usr/bin/env bash
# Validate the x86-64 build toolchain without touching any host package database.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
source "$(cd "$(dirname "$0")" && pwd)/lib/bootstrap-linux-common.sh"

require_command curl
require_command rustup
require_command cargo
require_command tar
require_command zstd
require_command sha256sum
require_command gcc
require_command make
require_command git
require_command java
require_command python3
require_command bison
require_command m4
require_command pkg-config
require_command meson
require_command ninja
require_command autoconf
require_command automake
require_command libtoolize
require_command flock
for tool in aarch64-linux-gnu-gcc aarch64-linux-gnu-g++ flex patchelf wayland-scanner; do
    require_command "$tool"
done
python3 -c 'import mako, yaml, packaging'
configure_java_proxy

mkdir -p "$TOOLS_DIR" "$DOWNLOADS_DIR"

bootstrap_validate_android_sdk
bootstrap_prepare_rust
bootstrap_prepare_zig

log "bootstrap complete"
log "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
log "ANDROID_NDK_HOME=$ANDROID_NDK_HOME"
