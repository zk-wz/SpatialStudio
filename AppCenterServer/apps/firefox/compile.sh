#!/usr/bin/env bash
# 在项目Arch构建域使用锁定ARM sysroot，生成完整Firefox程序与资源。
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
work="$app_dir/workspace/$1"
project="$(cd "$app_dir/../../.." && pwd)"
sysroot="$work/sysroot"
llvm="$project/tools/android-sdk/ndk/29.0.13599879/toolchains/llvm/prebuilt/linux-x86_64/bin"
rust="$project/tools/rustup-home/toolchains/1.90.0-x86_64-unknown-linux-gnu/bin"
[[ -f "$sysroot/.recipe-input.json" && -d "$work/source" ]]
[[ "$($rust/rustc --version)" == 'rustc 1.90.0 '* ]]
export TMPDIR="$work/tmp"
export XDG_CACHE_HOME="$work/cache"
export MOZBUILD_STATE_PATH="$work/mozbuild"
export CARGO_HOME="$project/tools/cargo-home"
export RUSTUP_HOME="$project/tools/rustup-home"
export RUSTUP_TOOLCHAIN=1.90.0
export MACH_BUILD_PYTHON_NATIVE_PACKAGE_SOURCE=pip
export MOZ_NOSPAM=1
mkdir -p "$TMPDIR" "$XDG_CACHE_HOME" "$MOZBUILD_STATE_PATH" "$work/host-tools"
python3 - "$app_dir" "$work" "$1" <<'PY'
import hashlib,json,pathlib,tarfile,urllib.request,subprocess,sys
app,w,version=pathlib.Path(sys.argv[1]),pathlib.Path(sys.argv[2]),sys.argv[3]
lock=json.loads((app/'versions'/f'{version}.json').read_text())
node=lock['build']['node']; p=w/'host-tools'/node['filename']
if not p.exists():
    with urllib.request.urlopen(node['url'],timeout=60) as r,p.open('wb') as f:
        while b:=r.read(1024*1024): f.write(b)
if hashlib.file_digest(p.open('rb'),'sha256').hexdigest()!=node['sha256']:
    raise SystemExit('Node构建工具hash不符')
target=w/'host-tools'/node['directory']
if not target.exists():
    with tarfile.open(p) as t:t.extractall(w/'host-tools',filter='data')
for tool in lock['build']['hostPackages']:
    p=w/'host-tools'/tool['filename']
    if not p.exists():
        with urllib.request.urlopen(tool['url'],timeout=60) as r,p.open('wb') as f:
            while b:=r.read(1024*1024):f.write(b)
    with p.open('rb') as f:
        if hashlib.file_digest(f,'sha256').hexdigest()!=tool['sha256']:
            raise SystemExit('Arch构建工具hash不符')
    proc=subprocess.Popen(['zstd','-dc',str(p)],stdout=subprocess.PIPE)
    with tarfile.open(fileobj=proc.stdout,mode='r|') as t:
        t.extractall(w/'host-tools/arch',filter='data')
    if proc.wait()!=0:raise SystemExit('Arch构建工具解包失败')
for name in ['lib','lib64']:
    p=w/'sysroot'/name
    if not p.exists():p.symlink_to('usr/lib')
(w/'node-path').write_text(str(target/'bin'))
PY
export PATH="$work/host-tools/arch/usr/bin:$work/host-tools/cbindgen/bin:$(cat "$work/node-path"):$rust:$llvm:$PATH"
if [[ ! -x "$work/host-tools/cbindgen/bin/cbindgen" ]]; then
    cargo install cbindgen --version 0.29.4 --locked --root "$work/host-tools/cbindgen"
fi
export PKG_CONFIG_PATH=""
export PKG_CONFIG_SYSROOT_DIR="$sysroot"
export PKG_CONFIG_LIBDIR="$sysroot/usr/lib/pkgconfig:$sysroot/usr/share/pkgconfig"
export CC="$llvm/clang --target=aarch64-linux-gnu --sysroot=$sysroot --gcc-install-dir=/usr/lib/gcc/aarch64-linux-gnu/16.1.0 -L$sysroot/usr/lib -B$sysroot/usr/lib/"
export CXX="$llvm/clang++ --target=aarch64-linux-gnu --sysroot=$sysroot --gcc-install-dir=/usr/lib/gcc/aarch64-linux-gnu/16.1.0 -L$sysroot/usr/lib -B$sysroot/usr/lib/"
export HOST_CC="$llvm/clang"
export HOST_CXX="$llvm/clang++"
export AR="$llvm/llvm-ar"
export RUSTFLAGS="-Cdebuginfo=0"
unset LD_LIBRARY_PATH LD_PRELOAD CFLAGS CPPFLAGS CXXFLAGS LDFLAGS
export MOZCONFIG="$work/mozconfig"
cat > "$MOZCONFIG" <<'MOZ'
ac_add_options --enable-application=browser
ac_add_options --target=aarch64-unknown-linux-gnu
ac_add_options --prefix=/usr
ac_add_options --enable-release
ac_add_options --enable-optimize="-g0 -O2"
ac_add_options --enable-linker=lld
ac_add_options --disable-bootstrap
ac_add_options --without-wasm-sandboxed-libraries
ac_add_options --with-system-nspr
ac_add_options --with-system-nss
ac_add_options --enable-alsa
ac_add_options --disable-crashreporter
ac_add_options --disable-updater
ac_add_options --disable-tests
ac_add_options --disable-install-strip
ac_add_options --enable-official-branding
ac_add_options --enable-update-channel=release
ac_add_options --with-distribution-id=org.spatialstudio
mk_add_options MOZ_OBJDIR=@TOPSRCDIR@/../build
mk_add_options MOZ_MAKE_FLAGS="-j8"
MOZ
python3 - "$work" "$llvm" "$rust" <<'PY'
import json,pathlib,subprocess,sys
w,llvm,rust=map(pathlib.Path,sys.argv[1:])
tools={n:subprocess.check_output(cmd,text=True).splitlines()[0] for n,cmd in {
    'clang':[str(llvm/'clang'),'--version'], 'rustc':[str(rust/'rustc'),'--version'],
    'node':['node','--version'], 'python':['python3','--version'],
    'cross-gcc':['aarch64-linux-gnu-gcc','--version']}.items()}
(w/'toolchain.json').write_text(json.dumps(tools,sort_keys=True,indent=2)+'\n')
PY
ulimit -n 4096
cd "$work/source"
./mach build --priority normal
./mach build package
[[ -x "$work/build/dist/firefox/firefox" && -f "$work/build/dist/firefox/libxul.so" ]]
aarch64-linux-gnu-readelf -h "$work/build/dist/firefox/libxul.so" | grep -q 'Machine:.*AArch64'
# 用户profile沿用原路径；不注入沙箱或解码偏好。
touch "$work/build/dist/firefox/is-packaged-app"
