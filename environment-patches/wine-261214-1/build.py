#!/usr/bin/env python3
"""Package the prepared validated runtime; no device, prefix, game or APK build."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]

def main():
    runtime = HERE / 'workspace/runtime'
    if not runtime.is_dir(): raise ValueError('Prepare the validated runtime input first')
    payload = HERE / 'workspace/output/payload'
    payload.mkdir(parents=True, exist_ok=True)
    workspace = HERE / 'workspace'
    unix = runtime / 'wine/lib/wine/x86_64-unix'
    shutil.copy2(workspace / 'qemu-build/build/qemu-x86_64', runtime / 'qemu-x86_64')
    shutil.copy2(workspace / 'winepulse-build/winepulse.so', unix / 'winepulse.so')
    for module, name in [('ntdll', 'ntdll.so'), ('mountmgr.sys', 'mountmgr.so')]:
        subprocess.run(['install', '-s', workspace / 'build/dlls' / module / name, unix / name], check=True)
    for name in ('wine', 'wine-preloader'):
        shutil.copy2(HERE / 'inputs' / name, unix / name)
    icd = runtime / 'gpu/turnip.json'
    driver = json.loads(icd.read_text())
    version = json.loads((HERE / 'patch.json').read_text())['version']
    driver['ICD']['library_path'] = f'/opt/spatial-wine/versions/{version}/runtime/gpu/libvulkan_freedreno.so'
    icd.write_text(json.dumps(driver, indent=2) + "\n")
    rows = []
    for path in sorted(runtime.rglob('*')):
        name = str(path.relative_to(runtime))
        if path.is_symlink():
            if not path.resolve().is_relative_to(runtime.resolve()): raise ValueError('Runtime link escapes')
            rows.append(dict(path=name, type='link', target=os.readlink(path)))
        elif path.is_file(): rows.append(dict(path=name, type='file', size=path.stat().st_size, mode=path.stat().st_mode & 0o777))
        elif not path.is_dir(): raise ValueError('Special runtime file')
    shutil.copyfile(HERE / 'steps.py', payload / 'steps.py')
    shutil.copyfile(ROOT / 'SpatialStudio/app/src/main/assets/guest-bin/spatial-wine', payload / 'launcher.py')
    (payload / 'runtime-files.json').write_text(json.dumps(rows, sort_keys=True, separators=(',', ':')) + '\n')
    subprocess.run(['tar', '--hard-dereference', '--sort=name', '--mtime=@0', '--owner=0', '--group=0', '--zstd', '-cf', str(payload / 'wine-runtime.tar.zst'), '-C', str(runtime), '.'], check=True)
    provenance = payload / 'sources'
    provenance.mkdir(exist_ok=True)
    for name in ('runtime-sources.json', 'NOTICE.txt'):
        shutil.copyfile(HERE / 'inputs' / name, provenance / name)
    for name in ('build-unix.sh', 'build-qemu.py', 'build-winepulse.py'):
        shutil.copyfile(HERE / name, provenance / name)
    sources = json.loads((HERE / 'inputs/runtime-sources.json').read_text())
    for patch in sources['qemu']['patches']:
        shutil.copy(ROOT / patch, provenance)
    for patch in ('0001-winepulse-pa-mainloop-timers.patch', '0001-virtual-z-root.patch'):
        shutil.copy(ROOT / 'upstream/patches/wine' / patch, provenance)
    shutil.copyfile(workspace / 'qemu-build/build-receipt.json', provenance / 'qemu-build.json')
    shutil.copyfile(ROOT / 'scripts/tests/qemu-int80-compat.c', provenance / 'qemu-int80-compat-probe.c')
    subprocess.run([sys.executable, str(ROOT / 'scripts/initial-software/prepare.py'), '--build-only', '--version', HERE.name], check=True, cwd=ROOT)

if __name__ == '__main__': main()
