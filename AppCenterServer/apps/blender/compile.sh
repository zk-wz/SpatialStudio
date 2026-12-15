#!/usr/bin/env bash
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
project="$(cd "$app_dir/../../.." && pwd)"
work=$app_dir/workspace/$1
# Cross-built generators are part of Blender's build, not guest validation.
command -v qemu-aarch64 >/dev/null || { echo 'Blender builder image requires qemu-aarch64' >&2; exit 2; }
python3 "$app_dir/prepare-build.py" "$1"
sysroot=$work/sysroot
libdir=$work/libraries
cmake=$project/AppCenterServer/apps/blender/workspace/host-tools/cmake/data/bin/cmake
mkdir -p "$work/build" "$work/tmp" "$work/host-home"
export HOME=$work/host-home TMPDIR=$work/tmp XDG_CACHE_HOME=$work/host-home/cache
export PKG_CONFIG_SYSROOT_DIR=$sysroot PKG_CONFIG_LIBDIR=$sysroot/usr/lib/pkgconfig:$sysroot/usr/share/pkgconfig PKG_CONFIG_PATH=
unset LD_LIBRARY_PATH LD_PRELOAD CFLAGS CPPFLAGS CXXFLAGS LDFLAGS
for name in lib lib64; do [[ -e "$sysroot/$name" ]] || ln -s usr/lib "$sysroot/$name"; done
cat > "$work/cross.cmake" <<EOF
set(CMAKE_SYSTEM_NAME Linux)
set(CMAKE_SYSTEM_PROCESSOR aarch64)
set(CMAKE_C_COMPILER /usr/bin/aarch64-linux-gnu-gcc)
set(CMAKE_CXX_COMPILER /usr/bin/aarch64-linux-gnu-g++)
set(CMAKE_AR /usr/bin/aarch64-linux-gnu-ar)
set(CMAKE_RANLIB /usr/bin/aarch64-linux-gnu-ranlib)
set(CMAKE_SYSROOT $sysroot)
set(CMAKE_FIND_ROOT_PATH $libdir $sysroot)
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_PACKAGE BOTH)
set(CMAKE_C_FLAGS_INIT "-B$sysroot/usr/lib/")
set(CMAKE_CXX_FLAGS_INIT "-B$sysroot/usr/lib/")
set(CMAKE_EXE_LINKER_FLAGS_INIT "-L$sysroot/usr/lib -Wl,-rpath-link,$sysroot/usr/lib$(find -L "$libdir" -type d -name lib -printf ' -Wl,-rpath-link,%p')")
set(CMAKE_CROSSCOMPILING_EMULATOR $work/qemu-target)
EOF
cat > "$work/qemu-target" <<EOF
#!/bin/bash
exec qemu-aarch64 -L $sysroot -E LD_LIBRARY_PATH=$(find -L "$libdir" -type d -name lib -printf "%p:")$sysroot/usr/lib "\$@"
EOF
chmod +x "$work/qemu-target"
"$cmake" -S "$work/source" -B "$work/build" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$work/cross.cmake" -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=/usr/lib/blender -DLIBDIR="$libdir" -DWITH_LIBS_PRECOMPILED=ON -DWITH_GHOST_WAYLAND=ON -DWITH_GHOST_X11=OFF -DWITH_VULKAN_BACKEND=OFF -DWITH_CYCLES_OSL=OFF -DWITH_LLVM=OFF -DWITH_OPENIMAGEDENOISE=OFF -DWITH_CYCLES_DEVICE_CUDA=OFF -DWITH_CYCLES_DEVICE_OPTIX=OFF -DWITH_CYCLES_DEVICE_HIP=OFF -DWITH_CYCLES_DEVICE_ONEAPI=OFF -DWITH_CYCLES_DEVICE_HIPRT=OFF -DWITH_COMPILER_ASAN=OFF -DWITH_COMPILER_CCACHE=OFF -DWITH_GTESTS=OFF -DWITH_BUILDINFO=OFF -DWITH_BLENDER_THUMBNAILER=OFF -DPYTHON_EXECUTABLE=/usr/bin/python3 -DWITH_INSTALL_PORTABLE=ON -DWITH_CPU_CHECK=OFF -DWITH_STRICT_BUILD_OPTIONS=ON -DCMAKE_C_FLAGS_RELEASE="-O2 -DNDEBUG" -DCMAKE_CXX_FLAGS_RELEASE="-O2 -DNDEBUG" -DNINJA_MAX_NUM_PARALLEL_COMPILE_HEAVY_JOBS=3

build_jobs="$(getconf _NPROCESSORS_ONLN)"
if ((build_jobs > 12)); then
    build_jobs=12
fi
"$cmake" --build "$work/build" --parallel "$build_jobs"
python3 - "$work/install" <<'PY'
from pathlib import Path
import shutil
import sys
destination = Path(sys.argv[1])
if destination.exists():
    shutil.rmtree(destination)
PY
DESTDIR="$work/install" "$cmake" --install "$work/build"
python3 "$app_dir/prepare-install.py" "$1"
