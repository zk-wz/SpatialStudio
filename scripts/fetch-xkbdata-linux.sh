#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="2.44"
cache_dir="$DOWNLOADS_DIR/xkeyboard-config"
tarball="$cache_dir/xkeyboard-config-$version.tar.xz"
src_dir="$cache_dir/xkeyboard-config-$version"
build_dir="$src_dir/build-native-linux"
stage="$cache_dir/staged-linux"
xkb_root="$stage/usr/local/share/X11/xkb"
asset="$REPO_ROOT/SpatialStudio/app/xkb-asset/xkb.tar.zst"

download_file "https://xorg.freedesktop.org/releases/individual/data/xkeyboard-config/xkeyboard-config-$version.tar.xz" "$tarball"
printf '623a88fe63c6aefe3621bdfd5ba72764  %s\n' "$tarball" | md5sum -c - >/dev/null || \
    die "xkeyboard-config MD5 mismatch"
if [[ ! -f "$src_dir/meson.build" ]]; then
    tar -xf "$tarball" -C "$cache_dir"
fi
meson_bin="$MESON_VENV/bin/meson"
ninja_bin="$MESON_VENV/bin/ninja"
[[ -x "$meson_bin" && -x "$ninja_bin" ]] || die "Meson venv missing; run scripts/bootstrap-linux.sh"
if [[ ! -f "$xkb_root/rules/evdev" ]]; then
    rm -rf "$build_dir" "$stage"
    "$meson_bin" setup "$build_dir" "$src_dir"
    "$ninja_bin" -C "$build_dir"
    DESTDIR="$stage" "$meson_bin" install -C "$build_dir"
fi
require_file "$xkb_root/rules/evdev"
require_file "$xkb_root/symbols/us"
mkdir -p "$(dirname "$asset")"
if [[ ! -f "$asset" ]]; then
    cargo +1.88.0 run --release --quiet \
        --manifest-path "$REPO_ROOT/native/crates/rootfs-transcode/Cargo.toml" -- \
        --pack-xkb "$xkb_root" "$asset"
fi
log "xkb data ready: $asset"
