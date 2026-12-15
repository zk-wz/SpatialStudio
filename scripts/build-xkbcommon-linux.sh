#!/usr/bin/env bash

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

version="$(build_input upstream.xkbcommon.version)"
target="$(build_input upstream.xkbcommon.target)"
source_sha="$(build_input upstream.xkbcommon.sha256)"
tarball="$DOWNLOADS_DIR/xkbcommon/libxkbcommon-$version.tar.gz"
out_dir="$TOOLS_DIR/xkbcommon-android"
out_lib="$out_dir/lib/libxkbcommon.so"

download_file "$(build_input upstream.xkbcommon.source)" "$tarball" "${source_sha:?missing xkbcommon SHA-256}"
require_command meson
require_command ninja
require_command bison
require_command m4

llvm="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
clang="$llvm/$target-clang"
readelf_bin="$llvm/llvm-readelf"
[[ -x "$clang" && -x "$readelf_bin" ]] || die "Linux NDK toolchain missing"

# Gradle caches the finished library. Never reuse a Meson tree across toolchains or flags.
mkdir -p "$TMPDIR"
work="$(mktemp -d "$TMPDIR/xkbcommon.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
src_dir="$work/src"
build_dir="$work/build"
cross_file="$work/cross.ini"
mkdir "$src_dir"
tar -xf "$tarball" --strip-components=1 -C "$src_dir"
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
c_args = ['-ffile-prefix-map=$work=.', '-ffile-prefix-map=$ANDROID_NDK_HOME=ndk']
c_link_args = ['-Wl,-z,max-page-size=16384']
c_std = 'c11'
buildtype = 'release'
default_library = 'shared'
EOF

# The compositor supplies XKB_CONFIG_ROOT at runtime, not a host X11 data path.
meson setup "$build_dir" "$src_dir" --cross-file "$cross_file" --wrap-mode=nodownload \
    -Denable-x11=false -Denable-wayland=false -Denable-docs=false \
    -Denable-tools=false -Denable-xkbregistry=false \
    -Denable-bash-completion=false -Dxkb-config-root=/nonexistent \
    -Dxkb-config-extra-path=/nonexistent -Dx-locale-root=/nonexistent
# Honor the selected host m4 instead of bison's compiled-in default.
M4="$(command -v m4)" ninja -C "$build_dir" -j"${SPATIAL_BUILD_JOBS:-$(nproc)}" libxkbcommon.so
built_lib="$build_dir/libxkbcommon.so"
elf_header="$($readelf_bin -h "$built_lib")"
elf_dynamic="$($readelf_bin -d "$built_lib")"
grep -q 'Machine:.*AArch64' <<<"$elf_header" || die "libxkbcommon is not AArch64"
grep -q 'SONAME.*\[libxkbcommon\.so\]' <<<"$elf_dynamic" || die "unexpected libxkbcommon SONAME"
mkdir -p "$out_dir/lib"
cp "$built_lib" "$out_lib"
install -m644 "$src_dir/LICENSE" "$out_dir/LICENSE"
rm -rf "$out_dir/include"
cp -a "$src_dir/include" "$out_dir/include"
log "build-xkbcommon OK: $out_lib"
