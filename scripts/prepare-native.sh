#!/usr/bin/env bash
# APK-only producer. Full rootfs, pacman, PRoot and emulator setup are separate workflows.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/lib/linux-common.sh
source scripts/lib/bootstrap-linux-common.sh
bootstrap_validate_android_sdk
for command in git rustup cargo python3 meson ninja zstd curl; do require_command "$command"; done
bootstrap_prepare_rust
bootstrap_prepare_zig
write_local_properties
mkdir -p tools tmp
bash scripts/sync-submodules.sh
python3 scripts/prepare-arm-sysroot.py --apk
# :app:prepareUsvg replays the pinned archive and patches before either Cargo target runs.
