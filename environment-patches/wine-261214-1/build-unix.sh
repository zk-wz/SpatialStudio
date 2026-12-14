#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root=$(cd ../.. && pwd)
mkdir -p workspace
cd workspace
if [[ ! -f wine.tar.gz ]]; then
    curl -fLSs https://codeload.github.com/wine-mirror/wine/tar.gz/refs/tags/wine-11.21 -o wine.tar.gz
fi
rm -f wine-wine-11.21/include/wine/spatial_root.h
tar -xf wine.tar.gz
patch -d wine-wine-11.21 -p1 < "$root/upstream/patches/wine/0001-virtual-z-root.patch"
mkdir -p build/link
cd build
arch="$root/tools/arch-host/usr"
ln -sf "$(gcc -print-file-name=libdbus-1.so.3)" link/libdbus-1.so
DBUS_CFLAGS="-I$arch/include/dbus-1.0 -I$arch/lib/dbus-1.0/include" DBUS_LIBS="-L$PWD/link -ldbus-1" ../wine-wine-11.21/configure --enable-win64 --without-mingw --disable-tests --without-x --without-freetype
make -j10 dlls/ntdll/ntdll.so dlls/mountmgr.sys/mountmgr.so
