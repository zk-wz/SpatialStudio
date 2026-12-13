#!/usr/bin/env bash
# Build a local ARM64 library for the existing Guest only. Does not install or publish.
set -euo pipefail
app="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$app/../../.." && pwd)"
work="$app/workspace/2.44.6-2"
sysroot="$repo/tools/arch-arm-sysroot"
source_dir=gdk-pixbuf-2.44.6
library=libgdk_pixbuf-2.0.so.0.4400.6
mkdir -p "$work/pc" "$work/sysroot"
cd "$work"
if [[ ! -f "$source_dir.tar.xz" ]]; then
    curl -fsSL "https://download.gnome.org/sources/gdk-pixbuf/2.44/$source_dir.tar.xz" -o "$source_dir.tar.xz.part"
    mv "$source_dir.tar.xz.part" "$source_dir.tar.xz"
fi
tar xf "$source_dir.tar.xz"
patch -d "$source_dir" --batch --forward --fuzz=0 -p1 < "$app/patches/0001-reuse-static-glycin-icons.patch"
tar xf "$app/../glycin/workspace/2.1.5-8/output/glycin-2.1.5-8-aarch64.pkg.tar.xz" -C sysroot usr/include/glycin-2 usr/lib/pkgconfig/glycin-2.pc usr/lib/libglycin-2.so usr/lib/libglycin-2.so.0
cp sysroot/usr/lib/pkgconfig/glycin-2.pc pc/
cat >cross <<END
[binaries]
c = ['zig','cc','-target','aarch64-linux-gnu.2.38']
ar = ['zig','ar']
pkg-config = 'pkg-config'
[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
[properties]
needs_exe_wrapper = true
sys_root = '$sysroot'
pkg_config_libdir = ['$work/pc','$sysroot/usr/lib/pkgconfig','$work/sysroot/usr/share/pkgconfig']
[built-in options]
c_args = ['-I$work/sysroot/usr/include/glycin-2']
c_link_args = ['-L$work/sysroot/usr/lib']
END
meson setup --reconfigure build "$source_dir" --cross-file cross -Dprefix=/usr -Dlibdir=lib -Dglycin=enabled -Dintrospection=disabled -Dtests=false -Dman=false --buildtype=release --wrap-mode=nodownload
ninja -C build "gdk-pixbuf/$library"
cp "build/gdk-pixbuf/$library" candidate.so
patchelf --remove-rpath candidate.so
