#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="$(build_input upstream.xkeyboardConfig.version)"
source_sha="$(build_input upstream.xkeyboardConfig.sha256)"
tarball="$DOWNLOADS_DIR/xkeyboard-config/xkeyboard-config-$version.tar.gz"
asset="$REPO_ROOT/SpatialStudio/app/xkb-asset/$(build_input upstream.xkeyboardConfig.asset)"
asset_sha="$(build_input upstream.xkeyboardConfig.assetSha256)"

download_file "$(build_input upstream.xkeyboardConfig.url)" "$tarball" "${source_sha:?missing xkeyboardConfig SHA-256}"
if [[ -f "$asset" ]] && printf '%s  %s\n' "$asset_sha" "$asset" | sha256sum --status -c -; then
    log "xkb data ready: $asset"
    exit 0
fi

require_command meson
require_command ninja
mkdir -p "$TMPDIR" "$(dirname "$asset")"
work="$(mktemp -d "$TMPDIR/xkeyboard-config.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
mkdir "$work/src"
tar -xf "$tarball" --strip-components=1 -C "$work/src"
meson setup "$work/build" "$work/src" --prefix=/usr --wrap-mode=nodownload -Dnls=false
ninja -C "$work/build" -j"${SPATIAL_BUILD_JOBS:-$(nproc)}"
DESTDIR="$work/stage" meson install -C "$work/build" --no-rebuild

# Since 2.45, share/X11/xkb is an absolute symlink outside DESTDIR.
xkb_root="$work/stage/usr/share/xkeyboard-config-${version%%.*}"
require_file "$xkb_root/rules/evdev"
require_file "$xkb_root/symbols/us"
cargo run --release --quiet --locked \
    --manifest-path "$REPO_ROOT/native/crates/rootfs-transcode/Cargo.toml" -- \
    --pack-xkb "$xkb_root" "$work/xkb.tar.zst"
printf '%s  %s\n' "$asset_sha" "$work/xkb.tar.zst" | sha256sum -c - || die "xkb asset SHA-256 mismatch"
mv "$work/xkb.tar.zst" "$asset"
log "xkb data ready: $asset"
