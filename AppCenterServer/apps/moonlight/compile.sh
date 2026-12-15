#!/usr/bin/env bash
# 固定FFmpeg ABI，仅为Moonlight附加真实Host硬解后端，不替换系统FFmpeg。
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
work="$app_dir/workspace/$1"
project="$(cd "$app_dir/../../.." && pwd)"
sysroot="$work/sysroot"
llvm="${ANDROID_NDK_HOME:?}/toolchains/llvm/prebuilt/linux-x86_64/bin"
crt=$(aarch64-linux-gnu-gcc -print-file-name=crtbeginS.o)
[[ -f $crt ]]
export PKG_CONFIG_PATH=""
export PKG_CONFIG_SYSROOT_DIR="$sysroot"
export PKG_CONFIG_LIBDIR="$sysroot/usr/lib/pkgconfig:$sysroot/usr/share/pkgconfig"
unset LD_LIBRARY_PATH LD_PRELOAD CFLAGS CPPFLAGS CXXFLAGS LDFLAGS
mkdir -p "$work/build" "$work/runtime" "$work/tmp"
export TMPDIR="$work/tmp"
for link in lib lib64; do [[ -e "$sysroot/$link" ]] || ln -s usr/lib "$sysroot/$link"; done
python3 - "$work" "$llvm" <<'PY'
import json,pathlib,subprocess,sys
w,llvm=map(pathlib.Path,sys.argv[1:])
(w/'toolchain.json').write_text(json.dumps({
 'clang':subprocess.check_output([str(llvm/'clang'),'--version'],text=True).splitlines()[0],
 'crossGcc':subprocess.check_output(['aarch64-linux-gnu-gcc','--version'],text=True).splitlines()[0],
 'ffmpeg':'9.0.2','codecProtocol':1,'transport':'cpu_yuv_copy'},sort_keys=True,indent=2)+'\n')
PY
cd "$work/build"
"$work/source/configure" --prefix=/usr --enable-cross-compile --arch=aarch64 --target-os=linux --cc="$llvm/clang --target=aarch64-linux-gnu --sysroot=$sysroot --gcc-install-dir=${crt%/*} -L$sysroot/usr/lib -B$sysroot/usr/lib/" --ar="$llvm/llvm-ar" --ranlib="$llvm/llvm-ranlib" --strip="$llvm/llvm-strip" --enable-shared --disable-static --disable-debug --disable-doc --disable-avdevice --disable-avfilter --disable-network --enable-libdav1d --enable-gpl --enable-version3 --enable-decoder=h264_spatial,hevc_spatial
make -j8
make install DESTDIR="$work/install"
# 固定包基准来自已验签快照；仅改运行库查找位置，不改Moonlight自检或警告逻辑。
python3 - "$work" "$project" <<'PY'
import json,pathlib,tarfile,sys,shutil
w,project=map(pathlib.Path,sys.argv[1:]);basis=json.loads((w/'basis.json').read_text())
snapshot=project/(w/'snapshot-path').read_text().strip().removeprefix('/work/')
with tarfile.open(snapshot/'repo'/basis['filename']) as t:
 (w/'moonlight').write_bytes(t.extractfile('usr/bin/moonlight').read())
for p in (w/'install/usr/lib').glob('*.so*'):
 target=w/'runtime'/p.name
 if target.exists() or target.is_symlink():target.unlink()
 if p.is_symlink(): target.symlink_to(p.readlink())
 else: shutil.copyfile(p,target)
(w/'moonlight').chmod(0o755)
PY
patchelf --set-rpath '$ORIGIN/../lib/spatialstudio-codec:/usr/lib' "$work/moonlight"
for codec_library in "$work"/runtime/lib*.so.*.*.*; do patchelf --set-rpath '$ORIGIN' "$codec_library"; done
aarch64-linux-gnu-readelf -h "$work/moonlight" | grep -q 'Machine:.*AArch64'
