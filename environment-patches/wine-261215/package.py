"""Validate the staged launcher ABI and produce the canonical offline Wine archive."""
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

from inputs import HERE, LOCK, ROOT, WORK, clean, run


def output(*command):
    return subprocess.check_output(command, text=True, env=dict(os.environ, LC_ALL='C'))


def complete_x86(runtime):
    # The previous dependency tree contains the SONAME links but not their target.
    usr = WORK / 'amd64/usr'
    libraries = usr / 'lib/x86_64-linux-gnu'
    elf = (libraries / 'libelf.so.1').resolve(strict=True)
    for directory in ('lib', 'usr/lib'):
        dest = runtime / 'x86' / directory / 'x86_64-linux-gnu'
        shutil.copy(elf, dest / elf.name)
        # Wine's Wayland driver requires wl_fixes_interface. Both search
        # roots in the inherited x86 tree still advertise the older ABI.
        for soname in ('libwayland-client.so.0', 'libwayland-egl.so.1'):
            source = (libraries / soname).resolve(strict=True)
            for stale in dest.glob(soname + '.*'):
                stale.unlink()
            shutil.copy(source, dest / source.name)
            link = dest / soname
            link.unlink(missing_ok=True)
            link.symlink_to(source.name)
    for package in ('libelf1t64', 'libwayland-client0', 'libwayland-egl1'):
        shutil.copyfile(usr / 'share/doc' / package / 'copyright', runtime / (package + '-copyright'))


def check_wine(runtime):
    wine = runtime / 'wine'
    unix = wine / 'lib/wine/x86_64-unix'
    for wrapper in (wine / 'bin/wineserver', unix / 'wine', unix / 'wine-preloader'):
        shutil.copyfile(HERE / 'inputs' / wrapper.name, wrapper)
        wrapper.chmod(0o755)
        run('sh', '-n', wrapper)
    for arch, dxvk, fmt in [('x86_64', 'x64', 'pei-x86-64'), ('i386', 'x32', 'pei-i386')]:
        pe = wine / 'lib/wine' / (arch + '-windows')
        dlls = ['dxgi.dll', 'd3d11.dll'] if dxvk == 'x64' else ['d3d9.dll']
        files = [pe / name for name in ['ntdll.dll', 'reg.exe', 'wineboot.exe', *dlls]]
        files.extend(runtime / 'dxvk' / dxvk / name for name in dlls)
        if output('objdump', '-f', *files).count('file format ' + fmt) != len(files):
            raise ValueError('Wine/DXVK PE architecture mismatch: ' + arch)
    symbols = output('readelf', '-W', '--dyn-syms', unix / 'winepulse.so')
    for name in ('__wine_unix_call_funcs', '__wine_unix_call_wow64_funcs'):
        if not any(row.endswith(' ' + name) and int(row.split()[2]) == 37 * 8 for row in symbols.splitlines()):
            raise ValueError('WinePulse Unix call table ABI mismatch: ' + name)
    if 'NtDelayExecution' in symbols or 'pa_stream_update_timing_info' in symbols:
        raise ValueError('Unpatched synchronous WinePulse timer')
    if 'X86-64' not in output('readelf', '-h', unix / 'wine-preloader.real'):
        raise ValueError('Expected x86-64 preloader')
    # The ALSA library is supplied by the APK's private PipeWire client, not the Wine tree.
    if 'libasound.so.2' not in output('readelf', '-d', unix / 'winealsa.so'):
        raise ValueError('Unexpected ALSA client ABI')


def check_abi(runtime):
    check_wine(runtime)
    headers = output('readelf', '-hl', runtime / 'qemu-x86_64')
    if 'AArch64' not in headers or 'DYN' not in headers or 'INTERP' in headers:
        raise ValueError('Expected AArch64 static PIE')
    driver = runtime / 'gpu/libvulkan_freedreno.so'
    needed = output('readelf', '-d', driver)
    if 'libdrm.so.2' not in needed or 'libwayland-client.so.0' not in needed:
        raise ValueError('Turnip lacks DRM or Wayland WSI')
    # Like ldd -r, force relocations in trace mode without entering Wine.
    # --list alone misses drivers whose SONAME exists but whose symbols don't.
    unix = runtime / 'wine/lib/wine/x86_64-unix'
    lib = runtime / 'x86/usr/lib/x86_64-linux-gnu'
    loader = runtime / 'x86/lib64/ld-linux-x86-64.so.2'
    libs = f'{lib}:{lib}/pulseaudio:{unix}'
    modules = ('wine.real', 'ntdll.so', 'win32u.so', 'mountmgr.so', 'winepulse.so', 'winewayland.so', 'winevulkan.so')
    trace = dict(os.environ, LC_ALL='C', LD_TRACE_LOADED_OBJECTS='1', LD_BIND_NOW='1', LD_WARN='1')
    for path in (runtime / 'wine/bin/wine', runtime / 'wine/bin/wineserver.real', driver,
                 lib / 'libvulkan.so.1', *(unix / name for name in modules)):
        dependencies = subprocess.check_output(
            [loader, '--inhibit-cache', '--library-path', libs, path],
            env=trace, text=True, stderr=subprocess.STDOUT)
        for line in dependencies.splitlines():
            if 'not found' in line or 'undefined symbol:' in line:
                raise ValueError(f'Unresolved import in {path.name}: {line.strip()}')
        for dep in re.findall(r'=> (/.*?) \(0x', dependencies):
            if not Path(dep).resolve(strict=True).is_relative_to(runtime):
                raise ValueError(f'Host library used by {path}: {dep}')


def inventory(runtime):
    for path in sorted(runtime.rglob('*')):
        name = path.relative_to(runtime).as_posix()
        if path.is_symlink():
            if not path.resolve(strict=True).is_relative_to(runtime):
                raise ValueError(f'Runtime link escapes: {name}')
            yield dict(path=name, type='link', target=os.readlink(path))
        elif path.is_file():
            stat = path.stat()
            yield dict(path=name, type='file', size=stat.st_size, mode=stat.st_mode & 0o777)
        elif not path.is_dir():
            raise ValueError(f'Special runtime file: {name}')


def package(runtime):
    complete_x86(runtime)
    check_abi(runtime)
    payload = WORK / 'output/payload'
    clean(payload)
    rows = list(inventory(runtime))
    budget = json.loads((HERE / 'patch.json').read_text())['installationBytes']
    if sum(row.get('size', 0) for row in rows) > budget:
        raise ValueError('Wine runtime exceeds installation budget')
    (payload / 'runtime-files.json').write_text(json.dumps(rows, sort_keys=True, separators=(',', ':')) + '\n')
    shutil.copyfile(HERE / 'steps.py', payload / 'steps.py')
    shutil.copyfile(ROOT / 'SpatialStudio/app/src/main/assets/guest-bin/spatial-wine', payload / 'launcher.py')
    # Wine compares wine.inf mtime with each prefix's .update-timestamp.
    # Use a deterministic release time, not zero across every generation.
    day, _, revision = json.loads((HERE / 'patch.json').read_text())['version'].partition('-')
    timestamp = int(datetime.strptime(day, '%y%m%d').replace(tzinfo=timezone.utc).timestamp()) + int(revision or 0)
    run('tar', '--hard-dereference', '--sort=name', f'--mtime=@{timestamp}', '--owner=0', '--group=0', '--zstd',
        '-cf', payload / 'wine-runtime.tar.zst', '-C', runtime, '.')
    provenance = payload / 'sources'
    shutil.copytree(HERE / 'inputs', provenance / 'inputs')
    for name in ('build.sh', 'build.py', 'inputs.py', 'package.py'):
        shutil.copyfile(HERE / name, provenance / name)
    for component in (LOCK['qemu'], LOCK['wineSource'], LOCK['graphics']['mesa']):
        for patch in component['patches']:
            shutil.copyfile(ROOT / patch, provenance / Path(patch).name)
    shutil.copyfile(ROOT / 'scripts/tests/qemu-int80-compat.c', provenance / 'qemu-int80-compat-probe.c')
    run(sys.executable, ROOT / 'scripts/initial-software/prepare.py', '--build-only', '--version', HERE.name, cwd=ROOT)
