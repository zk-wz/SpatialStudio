#!/usr/bin/env python3
"""Package the prepared candidate runtime; no device, prefix, game or APK build."""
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
    if not runtime.is_dir(): raise ValueError('Prepare the previous runtime input first')
    qemu = HERE / 'workspace/qemu-build/build/qemu-x86_64'
    shutil.copyfile(qemu, runtime / 'qemu-x86_64')
    (runtime / 'qemu-x86_64').chmod(0o755)
    icd = runtime / 'gpu/turnip.json'
    data = json.loads(icd.read_text())
    data['ICD']['library_path'] = '/opt/spatial-wine/versions/261202-2/runtime/gpu/libvulkan_freedreno.so'
    icd.write_text(json.dumps(data, indent=2) + '\n')
    receipt_path = HERE / 'workspace/input-receipt.json'
    receipt = json.loads(receipt_path.read_text())
    files = receipt.pop('validatedRuntimeFiles', receipt.get('runtimeFileSha256', {}))
    files['qemu-x86_64'] = sha(qemu)
    if 'gpu/turnip.json' in files: files['gpu/turnip.json'] = sha(icd)
    receipt['runtimeFileSha256'] = files
    receipt['sourceRuntimeVersion'] = '261202-1'
    receipt['qemuReplacement']['patch'] = '0012-linux-user-x86-decode-current-code-segment.patch'
    receipt['qemuReplacement']['deviceValidated'] = False
    receipt_path.write_text(json.dumps(receipt, indent=2) + '\n')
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
    shutil.copyfile(ROOT / 'upstream/patches/qemu/0010-linux-user-x86-preserve-synchronous-signal-trap.patch', provenance / 'qemu-signal-context.patch')
    shutil.copyfile(ROOT / 'upstream/patches/qemu/0011-linux-user-x86-64-init-compat-user-code-segment.patch', provenance / 'qemu-compat-code-segment.patch')
    shutil.copyfile(ROOT / 'upstream/patches/qemu/0012-linux-user-x86-decode-current-code-segment.patch', provenance / 'qemu-compat-decode.patch')
    shutil.copyfile(HERE / 'workspace/qemu-build/build-receipt.json', provenance / 'qemu-build.json')
    shutil.copyfile(ROOT / 'scripts/tests/qemu-int80-compat.c', provenance / 'qemu-int80-compat-probe.c')
    subprocess.run([sys.executable, str(ROOT / 'scripts/initial-software/prepare.py'), '--build-only', '--version', HERE.name], check=True, cwd=ROOT)

if __name__ == '__main__': main()
