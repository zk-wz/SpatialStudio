#!/usr/bin/env bash
# 在项目Arch宿主用冻结ARM sysroot交叉构建，不运行或修改模拟器。
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
version="$1"
work="$app_dir/workspace/$version"
sysroot="$work/sysroot"
[[ -d "$work/source" && -f "$sysroot/.recipe-input.json" ]]
export HOME="$work/host-home"
export TMPDIR="$work/tmp"
export XDG_CACHE_HOME="$work/cache"
export PKG_CONFIG_PATH=""
export PKG_CONFIG_SYSROOT_DIR="$sysroot"
export PKG_CONFIG_LIBDIR="$sysroot/usr/lib/pkgconfig:$sysroot/usr/share/pkgconfig"
unset LD_LIBRARY_PATH LD_PRELOAD CFLAGS CPPFLAGS LDFLAGS
mkdir -p "$HOME" "$TMPDIR" "$XDG_CACHE_HOME"
# wayland-protocols是构建输入XML，取项目Arch工具链的固定包版本并记录。
protocol_version="$(pacman -Q wayland-protocols | cut -d ' ' -f 2)"
lock_path=$(python3 "$app_dir/../tools/recipe_path.py" "$app_dir" "$version")
expected="$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["build"]["waylandProtocolsVersion"])' "$lock_path")"
[[ "$protocol_version" == "$expected" ]] || { echo 'wayland-protocols构建版本漂移'; exit 1; }
cp -a /usr/share/wayland-protocols "$sysroot/usr/share/"
cp /usr/share/pkgconfig/wayland-protocols.pc "$sysroot/usr/share/pkgconfig/"
python3 - "$work" <<'PY'
import json,pathlib,subprocess,sys
w=pathlib.Path(sys.argv[1]);s=str(w/'sysroot')
for name in ['lib', 'lib64']:
    link=w/'sysroot'/name
    if not link.exists(): link.symlink_to('usr/lib')
cross="[binaries]\nc = 'aarch64-linux-gnu-gcc'\nar = 'aarch64-linux-gnu-ar'\nstrip = 'aarch64-linux-gnu-strip'\npkg-config = 'pkg-config'\n[host_machine]\nsystem = 'linux'\ncpu_family = 'aarch64'\ncpu = 'aarch64'\nendian = 'little'\n[properties]\nneeds_exe_wrapper = true\nsys_root = "+repr(s)+"\npkg_config_libdir = ["+repr(s+'/usr/lib/pkgconfig')+", "+repr(s+'/usr/share/pkgconfig')+"]\n[built-in options]\nc_args = ["+repr('--sysroot='+s)+", '-isystem', "+repr(s+'/usr/include')+", "+repr('-B'+s+'/usr/lib/')+"]\nc_link_args = ["+repr('--sysroot='+s)+", "+repr('-L'+s+'/usr/lib')+", "+repr('-B'+s+'/usr/lib/')+", "+repr('-Wl,-rpath-link,'+s+'/usr/lib')+"]\n"
(w/'cross.ini').write_text(cross)
tools={name:subprocess.check_output(cmd,text=True).splitlines()[0] for name,cmd in {
 'gcc':['aarch64-linux-gnu-gcc','--version'],'meson':['meson','--version'],
 'ninja':['ninja','--version'],'wayland-protocols':['pacman','-Q','wayland-protocols']}.items()}
(w/'toolchain.json').write_text(json.dumps(tools,sort_keys=True,indent=2)+'\n')
(w/'pkg-config-native').write_text('#!/bin/sh\nunset PKG_CONFIG_SYSROOT_DIR PKG_CONFIG_LIBDIR PKG_CONFIG_PATH\nexec /usr/bin/pkg-config "$@"\n')
(w/'pkg-config-native').chmod(0o755)
(w/'native.ini').write_text('[binaries]\npkg-config = '+repr(str(w/'pkg-config-native'))+'\n')
PY
if [[ -d "$work/build" ]]; then
    python3 - "$work/build" <<'PY'
import shutil,sys
shutil.rmtree(sys.argv[1])
PY
fi
meson setup "$work/build" "$work/source" --cross-file "$work/cross.ini" --native-file "$work/native.ini" \
    --prefix=/usr --libdir=lib --sysconfdir=/etc --buildtype=release \
    --wrap-mode=nodownload -Dwindows=wayland -Dtest=disabled -Dman=disabled
meson compile -C "$work/build"
aarch64-linux-gnu-readelf -h "$work/build/imv" | grep -q 'Machine:.*AArch64'
