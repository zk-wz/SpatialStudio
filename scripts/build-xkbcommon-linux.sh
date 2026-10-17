#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="1.7.0"
tarball="$DOWNLOADS_DIR/xkbcommon/libxkbcommon-$version.tar.xz"
src_dir="$DOWNLOADS_DIR/xkbcommon/libxkbcommon-$version"
build_dir="$src_dir/build-android-linux"
out_dir="$TOOLS_DIR/xkbcommon-android"
out_lib="$out_dir/lib/libxkbcommon.so"
cross_file="$DOWNLOADS_DIR/xkbcommon/cross-android-linux.ini"

download_file "https://xkbcommon.org/download/libxkbcommon-$version.tar.xz" "$tarball"
printf 'b05b1a0d473189efb2dd995dd944f152  %s\n' "$tarball" | md5sum -c - >/dev/null || \
    die "libxkbcommon MD5 mismatch"
if [[ ! -f "$src_dir/meson.build" ]]; then
    tar -xf "$tarball" -C "$(dirname "$src_dir")"
fi

require_command meson
require_command ninja
meson_bin="$(command -v meson)"
ninja_bin="$(command -v ninja)"
require_command bison
require_command m4

llvm="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
clang="$llvm/clang"
readelf_bin="$llvm/llvm-readelf"
[[ -x "$clang" && -x "$readelf_bin" ]] || die "Linux NDK toolchain missing"
require_file "$ANDROID_NDK_HOME/source.properties"
ndk_identity="$(printf '%s\n' "$ANDROID_NDK_HOME"; cat "$ANDROID_NDK_HOME/source.properties")"
if [[ ! -f "$build_dir/.spatial-ndk" ]] || [[ "$(<"$build_dir/.spatial-ndk")" != "$ndk_identity" ]]; then
    rm -rf "$build_dir"
fi
cat > "$cross_file" <<EOF
[binaries]
c = '$clang'
ar = '$llvm/llvm-ar'
strip = '$llvm/llvm-strip'
bison = '$(command -v bison)'

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'

[built-in options]
c_args = ['--target=aarch64-linux-android35']
c_link_args = ['--target=aarch64-linux-android35', '-shared']
c_std = 'c11'
buildtype = 'release'
default_library = 'shared'
EOF

if [[ ! -f "$build_dir/build.ninja" ]]; then
    "$meson_bin" setup "$build_dir" "$src_dir" --cross-file "$cross_file" \
        -Denable-x11=false -Denable-wayland=false -Denable-docs=false \
        -Denable-tools=false -Denable-xkbregistry=false \
        -Denable-bash-completion=false -Dxkb-config-root=/nonexistent
fi
# Honor the selected host m4 instead of bison's compiled-in default.
M4="$(command -v m4)" "$ninja_bin" -C "$build_dir" libxkbcommon.so
built_lib="$build_dir/libxkbcommon.so"
elf_header="$($readelf_bin -h "$built_lib")"
elf_dynamic="$($readelf_bin -d "$built_lib")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "libxkbcommon is not AArch64"
grep -q 'SONAME.*libxkbcommon.so' <<<"$elf_dynamic" || die "libxkbcommon SONAME missing"
mkdir -p "$out_dir/lib"
cp "$built_lib" "$out_lib"
printf '%s\n' "$ndk_identity" > "$build_dir/.spatial-ndk"
rm -rf "$out_dir/include"
cp -a "$src_dir/include" "$out_dir/include"
log "build-xkbcommon OK: $out_lib"
