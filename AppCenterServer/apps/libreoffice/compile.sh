#!/usr/bin/env bash
# 只重编同版本上游oosplash，链接冻结包中的SAL和图形依赖。
set -euo pipefail
app_dir="$(cd "$(dirname "$0")" && pwd)"
version="$1"
work="$app_dir/workspace/$version"
sysroot="$work/sysroot"
source_dir="$work/source"
build_dir="$work/build"
[[ -f "$sysroot/.recipe-input.json" && -f "$source_dir/desktop/Executable_oosplash.mk" ]]
unset LD_LIBRARY_PATH LD_PRELOAD CFLAGS CPPFLAGS LDFLAGS PKG_CONFIG_PATH PKG_CONFIG_LIBDIR
mkdir -p "$build_dir/generated" "$work/tmp"
export TMPDIR="$work/tmp"
python3 "$app_dir/check-source.py" "$source_dir" --patch "$app_dir/patches/0001-check-proc-filesystem.patch"
python3 "$app_dir/test-startup-check.py" "$source_dir" "$build_dir/checks"
lock_path=$(python3 "$app_dir/../tools/recipe_path.py" "$app_dir" "$version")
python3 - "$work" "$lock_path" <<'PY'
import json
from pathlib import Path
import subprocess
import sys
work = Path(sys.argv[1])
lock = json.loads(Path(sys.argv[2]).read_text())
compiler = subprocess.check_output(['pacman', '-Q', 'aarch64-linux-gnu-gcc'], text=True).strip()
if compiler != lock['build']['compilerPackage']:
    raise ValueError('交叉编译器版本漂移')
generated = work / 'build/generated'
source = work / 'source/config_host'
sizes = dict(SAL_TYPES_ALIGNMENT2='2', SAL_TYPES_ALIGNMENT4='4', SAL_TYPES_ALIGNMENT8='8',
             SAL_TYPES_SIZEOFSHORT='__SIZEOF_SHORT__', SAL_TYPES_SIZEOFINT='__SIZEOF_INT__',
             SAL_TYPES_SIZEOFLONG='__SIZEOF_LONG__', SAL_TYPES_SIZEOFLONGLONG='__SIZEOF_LONG_LONG__',
             SAL_TYPES_SIZEOFPOINTER='__SIZEOF_POINTER__')
body = (source / 'config_typesizes.h.in').read_text()
for key, value in sizes.items():
    if body.count('#undef ' + key + '\n') != 1:
        raise ValueError('上游ABI模板改变')
    body = body.replace('#undef ' + key + '\n', '#define ' + key + ' ' + value + '\n')
(generated / 'config_typesizes.h').write_text(body)
for name, values in [('config_java.h', {'HAVE_FEATURE_JAVA': '1'}),
                      ('config_vclplug.h', {'USING_X11': '1'}),
                      ('config_features.h', {'HAVE_FEATURE_PAGEIN': '1', 'HAVE_FEATURE_UI': '1'})]:
    body = (source / (name + '.in')).read_text()
    for key, value in values.items():
        if body.count('#define ' + key + ' 0') != 1:
            raise ValueError('上游启动器功能模板改变')
        body = body.replace('#define ' + key + ' 0', '#define ' + key + ' ' + value)
    (generated / name).write_text(body)
(work / 'toolchain.json').write_text(json.dumps({
    'compilerPackage': compiler,
    'compiler': subprocess.check_output(['aarch64-linux-gnu-gcc', '--version'], text=True).splitlines()[0],
    'sources': ['args.c', 'file_image_unx.c', 'pagein.c', 'splashx.c', 'start.c'],
    'features': ['java', 'pagein', 'x11-splash'],
}, indent=2) + '\n')
for name in ['lib', 'lib64']:
    link = work / 'sysroot' / name
    if not link.exists():
        link.symlink_to('usr/lib')
PY
sources=()
for name in args file_image_unx pagein splashx start; do
    sources+=("$source_dir/desktop/unx/source/$name.c")
done
aarch64-linux-gnu-gcc --sysroot="$sysroot" -std=gnu11 -O2 -fPIE -pie -fstack-protector-strong -D_FORTIFY_SOURCE=2 -DUNX -DLINUX -DENABLE_PAGEIN -DENABLE_QUICKSTART_LIBPNG -I"$build_dir/generated" -I"$source_dir/include" -isystem "$sysroot/usr/include" -B"$sysroot/usr/lib/" "${sources[@]}" -L"$sysroot/usr/lib/libreoffice/program" -L"$sysroot/usr/lib" -Wl,-rpath-link,"$sysroot/usr/lib/libreoffice/program" -Wl,-rpath-link,"$sysroot/usr/lib" '-Wl,-rpath,$ORIGIN' -Wl,-z,relro,-z,now -l:libuno_sal.so.3 -lX11 -lXinerama -lpng16 -lm -o "$build_dir/oosplash"
aarch64-linux-gnu-readelf -h "$build_dir/oosplash"
aarch64-linux-gnu-readelf -d "$build_dir/oosplash"
