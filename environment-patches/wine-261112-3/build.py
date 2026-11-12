#!/usr/bin/env python3
"""Package the prepared validated runtime; no device, prefix, game or APK build."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]

def sha(path):
    with path.open('rb') as stream: return hashlib.file_digest(stream, 'sha256').hexdigest()

def main():
    runtime = HERE / 'workspace/runtime'
    if not runtime.is_dir(): raise ValueError('Prepare the validated runtime input first')
    payload = HERE / 'workspace/output/payload'
    payload.mkdir(parents=True, exist_ok=True)
    rows = []
    for path in sorted(runtime.rglob('*')):
        name = str(path.relative_to(runtime))
        if path.is_symlink():
            if not path.resolve().is_relative_to(runtime.resolve()): raise ValueError('Runtime link escapes')
            rows.append(dict(path=name, type='link', target=os.readlink(path)))
        elif path.is_file(): rows.append(dict(path=name, type='file', size=path.stat().st_size, sha256=sha(path), mode=path.stat().st_mode & 0o777))
        elif not path.is_dir(): raise ValueError('Special runtime file')
    for name in ('steps.py', 'launcher.py'): shutil.copyfile(HERE / name, payload / name)
    (payload / 'runtime-files.json').write_text(json.dumps(rows, sort_keys=True, separators=(',', ':')) + '\n')
    subprocess.run(['tar', '--hard-dereference', '--sort=name', '--mtime=@0', '--owner=0', '--group=0', '--zstd', '-cf', str(payload / 'wine-runtime.tar.zst'), '-C', str(runtime), '.'], check=True)
    provenance = payload / 'sources'; provenance.mkdir(exist_ok=True)
    shutil.copyfile(HERE / 'inputs/runtime-sources.json', provenance / 'runtime-sources.json')
    shutil.copyfile(ROOT / 'upstream/patches/qemu/0001-linux-user-forward-known-lp64-gpu-ioctls.patch', provenance / 'qemu-gpu-sync.patch')
    shutil.copyfile(ROOT / 'upstream/patches/wine/0001-winepulse-pa-mainloop-timers.patch', provenance / 'winepulse-mainloop.patch')
    shutil.copyfile(HERE / 'workspace/input-receipt.json', provenance / 'input-receipt.json')
    (provenance / 'NOTICE.txt').write_text('QEMU 10.0.13: GPL-2.0/LGPL-2.1; Wine 11.21: LGPL-2.1; Mesa 26.2.2: MIT; DXVK 3.1.1: Zlib.\nOriginal component notices are retained in runtime. Fixed upstream URLs, hashes and local patches accompany this artifact.\nNo game, prefix, user data, namespace runtime or diagnostic observer is included.\n')
    shutil.copyfile(ROOT / 'upstream/patches/qemu/0009-linux-user-x86-64-int80-tls-compat.patch', provenance / 'qemu-int80-compat.patch')
    shutil.copyfile(HERE / 'workspace/qemu-build/build-receipt.json', provenance / 'qemu-int80-build.json')
    shutil.copyfile(ROOT / 'scripts/tests/qemu-int80-compat.c', provenance / 'qemu-int80-compat-probe.c')
    subprocess.run([sys.executable, str(ROOT / 'scripts/initial-software/prepare.py'), '--build-only', '--version', HERE.name], check=True, cwd=ROOT)

if __name__ == '__main__': main()
