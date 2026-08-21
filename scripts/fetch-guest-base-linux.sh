#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

artifact="$DOWNLOADS_DIR/guest-base/guest-base.tar.zst"
asset_dir="$REPO_ROOT/SpatialStudio/app/guest-base-asset"
if [[ ! -f "$REPO_ROOT/SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json" ]]; then
    bash "$REPO_ROOT/scripts/fetch-rootfs-linux.sh"
fi
if [[ ! -f "$artifact" ]]; then
    bash "$REPO_ROOT/scripts/run-arch-linux.sh" scripts/guest-base/build-in-wsl.sh
fi
require_file "$artifact"
mkdir -p "$asset_dir"
cp "$artifact" "$asset_dir/guest-base.tar.zst"
if [[ -f "$DOWNLOADS_DIR/guest-base/guest-base-manifest.json" ]]; then
    cp "$DOWNLOADS_DIR/guest-base/guest-base-manifest.json" "$asset_dir/guest-base-manifest.json"
fi
log "guest-base ready"
