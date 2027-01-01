"""Assemble the offline extension without executing ARM code on the build host."""
from datetime import datetime, timezone
from functools import cache
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

from fonts import install as install_fonts
from graphics import _DLLS
from inputs import HERE, ROOT, RUNTIME, SYSROOT, WINE_PATCHES, WORK, run

WINE = RUNTIME / 'wine'
UNIX = WINE / 'lib/wine/aarch64-unix'
GUEST = ROOT / 'tools/arch-arm-sysroot/usr/lib'
DEBIAN = SYSROOT / 'usr/lib/aarch64-linux-gnu'


def output(*args):
    return subprocess.check_output(args, text=True, env=dict(os.environ, LC_ALL='C'))


@cache
def elf(path):
    data = output('readelf', '-Whd', '--dyn-syms', path)
    if not re.search(r'Machine:\s+AArch64', data):
        raise ValueError(f'Expected AArch64 ELF: {path.name}')
    imports, exports = set(), set()
    for line in data.splitlines():
        fields = line.split()
        if len(fields) < 8 or not fields[0].endswith(':') or fields[4] not in ('GLOBAL', 'WEAK', 'UNIQUE'):
            continue
        name = fields[7]
        if fields[6] != 'UND':
            exports.add(name.replace('@@', '@'))
            if '@@' in name:
                exports.add(name.partition('@')[0])
        elif fields[4] != 'WEAK':
            imports.add(name)
    return re.findall(r'\(NEEDED\).*?\[(.*?)\]', data), imports, exports


def dependencies():
    # Resolve against the same guest ABI that owns Turnip, Wayland and glibc.
    # Only ship missing SONAMEs; never replace the guest loader or its GPU stack.
    private = RUNTIME / 'lib'
    if private.exists():
        shutil.rmtree(private)
    private.mkdir()
    roots = [WINE / 'bin/wineserver', UNIX / 'wine', *sorted(UNIX.glob('*.so'))]
    # Wine opens these backends with dlopen, not DT_NEEDED.
    config = (WORK / 'wine-build/include/config.h').read_text()
    dynamic = re.findall(r'^#define SONAME_LIB(?:DBUS_1|DRM|DRM_AMDGPU|EGL|FONTCONFIG|FREETYPE|GCRYPT|GMP|GNUTLS|VULKAN) "(.*?)"', config, re.M)

    @cache
    def resolve(name):
        # Arch's libpulse.so.0 resolves its matching libpulsecommon via this RUNPATH.
        for base in (UNIX, GUEST, GUEST / 'pulseaudio', DEBIAN, DEBIAN / 'pulseaudio'):
            path = base / name
            if path.is_file():
                if base in (UNIX, GUEST, GUEST / 'pulseaudio'):
                    return path
                return Path(shutil.copyfile(path, private / name))
        raise FileNotFoundError(f'Unresolved guest library: {name}')

    roots.extend(resolve(name) for name in dynamic)
    for root in roots:
        closure, pending = set(), [root]
        while pending:
            path = pending.pop()
            if path not in closure:
                closure.add(path)
                pending.extend(resolve(name) for name in elf(path)[0])
        missing = set().union(*(elf(path)[1] for path in closure))
        for path in closure:
            missing.difference_update(elf(path)[2])
        if missing:
            raise ValueError(f'Unresolved imports in {root.name}: {sorted(missing)}')
    notices = RUNTIME / 'licenses/debian'
    notices.mkdir(parents=True, exist_ok=True)
    for notice in (SYSROOT / 'usr/share/doc').glob('*/copyright'):
        if notice.is_file():
            shutil.copyfile(notice, notices / (notice.parent.name + '.copyright'))
    print(f'ARM64: {len(roots)} entry points, {len(list(private.iterdir()))} private libraries')


def check_abi():
    info = output('readelf', '-Whl', UNIX / 'wine-preloader')
    if 'AArch64' not in info or 'DYN' not in info or 'INTERP' in info:
        raise ValueError('Expected AArch64 static PIE preloader')
    if 'libasound.so.2' not in elf(UNIX / 'winealsa.so')[0]:
        raise ValueError('Unexpected ALSA client ABI')
    symbols = output('readelf', '-W', '--dyn-syms', UNIX / 'winepulse.so')
    for name in ('__wine_unix_call_funcs', '__wine_unix_call_wow64_funcs'):
        if not any(row.endswith(' ' + name) and int(row.split()[2]) == 37 * 8 for row in symbols.splitlines()):
            raise ValueError('WinePulse Unix call table ABI mismatch: ' + name)
    # Valve's mainloop callback updates the timing information asynchronously.
    if 'NtDelayExecution' in symbols or 'pa_stream_update_timing_info' not in symbols:
        raise ValueError('Unexpected WinePulse timer ABI')
    for name in ('libarm64ecfex', 'libwow64fex'):
        if '__wine_unix_call_funcs' not in elf(UNIX / (name + '.so'))[2]:
            raise ValueError(f'FEX Unix dispatcher missing: {name}')
    pe = WINE / 'lib/wine/aarch64-windows'
    files = {'ARM64': [pe / 'reg.exe', pe / 'wineboot.exe', pe / 'libwow64fex.dll'],
             'ARM64EC': [pe / 'libarm64ecfex.dll'], 'ARM64X': [pe / 'ntdll.dll', pe / 'kernel32.dll'],
             'I386': [WINE / 'lib/wine/i386-windows' / name for name in ('ntdll.dll', 'reg.exe', 'kernel32.dll')]}
    for project, dlls in _DLLS.items():
        for arch, machine in (('x64', 'ARM64X'), ('x32', 'I386')):
            files[machine].extend(RUNTIME / project / arch / (name + '.dll') for name in dlls)
    for machine, paths in files.items():
        headers = output('llvm-readobj', '--file-headers', *paths)
        if re.findall(r'^  Machine: IMAGE_FILE_MACHINE_(\w+)', headers, re.M) != [machine] * len(paths):
            raise ValueError('Wine/FEX/Direct3D PE architecture mismatch: ' + machine)


def inventory():
    for path in sorted(RUNTIME.rglob('*')):
        name = path.relative_to(RUNTIME).as_posix()
        if path.is_symlink():
            if not path.resolve(strict=True).is_relative_to(RUNTIME):
                raise ValueError(f'Runtime link escapes: {name}')
            yield dict(path=name, type='link', target=os.readlink(path))
        elif path.is_file():
            stat = path.stat()
            yield dict(path=name, type='file', size=stat.st_size, mode=stat.st_mode & 0o777)
        elif not path.is_dir():
            raise ValueError(f'Special runtime file: {name}')


def package():
    # install-lib installs the loader but not the host-tools wrapper in bin/.
    entry = WINE / 'bin/wine'
    entry.unlink(missing_ok=True)
    entry.symlink_to('../lib/wine/aarch64-unix/wine')
    config = RUNTIME / 'share/fex-emu/Config.json'
    config.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(HERE / 'Config.json', config)
    install_fonts()
    dependencies()
    check_abi()
    meta = json.loads((HERE / 'patch.json').read_text())
    payload = WORK / 'output/payload'
    if payload.exists():
        shutil.rmtree(payload)
    payload.mkdir(parents=True)
    rows = list(inventory())
    if sum(row.get('size', 0) for row in rows) > meta['installationBytes']:
        raise ValueError('Wine runtime exceeds installation budget')
    (payload / 'runtime-files.json').write_text(json.dumps(rows, sort_keys=True, separators=(',', ':')) + '\n')
    shutil.copyfile(HERE / 'steps.py', payload / 'steps.py')
    shutil.copyfile(ROOT / 'SpatialStudio/app/src/main/assets/guest-bin/spatial-wine', payload / 'launcher.py')
    # wineboot compares the installed wine.inf mtime to the existing prefix timestamp.
    day, _, revision = meta['version'].partition('-')
    timestamp = int(datetime.strptime(day, '%y%m%d').replace(tzinfo=timezone.utc).timestamp()) + int(revision or 0)
    run('tar', '--hard-dereference', '--sort=name', f'--mtime=@{timestamp}', '--owner=0', '--group=0', '--zstd',
        '-cf', payload / 'wine-runtime.tar.zst', '-C', RUNTIME, '.')
    sources = payload / 'sources'
    sources.mkdir()
    for name in ('build.sh', 'build.py', 'inputs.py', 'package.py', 'fonts.py', 'wine.py', 'fex.py', 'graphics.py',
                 'wine.json', 'graphics.json', 'fex.json', 'toolchain.json', 'Config.json'):
        shutil.copyfile(HERE / name, sources / name)
    for patch in WINE_PATCHES:
        shutil.copyfile(patch, sources / patch.name)
    run(sys.executable, ROOT / 'scripts/initial-software/prepare.py', '--build-only', '--version', HERE.name, cwd=ROOT)
