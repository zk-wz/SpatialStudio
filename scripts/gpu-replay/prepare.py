#!/usr/bin/env python3
"""Fetch only pinned upstream build inputs into the project tool directory."""
import json
import hashlib
import os
from pathlib import Path
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'tools/gpu-replay/source'
LOCK = json.loads((ROOT / 'scripts/gpu-replay/inputs.json').read_text())


def git(*args):
    return subprocess.check_output(['git', '-C', str(SOURCE), *args], text=True).strip()


def verify():
    if git('rev-parse', 'HEAD') != LOCK['commit']:
        raise RuntimeError('Unexpected GFXReconstruct source revision')
    if git('diff', '--name-only', 'HEAD', '--', '.', ':!external'):
        raise RuntimeError('Modified upstream sources; keep diagnostic code separate')
    for path, commit in LOCK['submodules'].items():
        actual = subprocess.check_output(['git', '-C', str(SOURCE / path), 'rev-parse', 'HEAD'], text=True).strip()
        if actual != commit:
            raise RuntimeError('Unexpected dependency revision: ' + path)


if __name__ == '__main__':
    if not SOURCE.exists():
        subprocess.run(['git', 'clone', '--depth', '1', '--branch', LOCK['tag'], LOCK['repository'], str(SOURCE)], check=True)
    if git('rev-parse', 'HEAD') != LOCK['commit']:
        raise RuntimeError('Refusing to change an existing tool checkout')
    subprocess.run(['git', '-C', str(SOURCE), 'submodule', 'update', '--init', '--depth', '1', *LOCK['submodules']], check=True)
    verify()
    cache = ROOT / 'downloads/gpu-replay'
    cache.mkdir(parents=True, exist_ok=True)
    wheel = cache / LOCK['cmake']['url'].rsplit('/', 1)[1]
    if not wheel.exists():
        # Existing project copy is only a cache; upstream hash remains authoritative.
        cached = ROOT / 'AppCenterServer/apps/blender/workspace/host-tools' / wheel.name
        if cached.exists():
            wheel.write_bytes(cached.read_bytes())
        else:
            with urllib.request.urlopen(LOCK['cmake']['url'], timeout=60) as response:
                wheel.write_bytes(response.read())
    if hashlib.sha256(wheel.read_bytes()).hexdigest() != LOCK['cmake']['sha256']:
        raise RuntimeError('CMake wheel hash mismatch')
    dest = ROOT / 'tools/gpu-replay/host-tools'
    with zipfile.ZipFile(wheel) as archive:
        for member in archive.infolist():
            target = (dest / member.filename).resolve()
            if not target.is_relative_to(dest.resolve()):
                raise RuntimeError('Unexpected archive path')
            archive.extract(member, dest)
            mode = member.external_attr >> 16
            if mode:
                os.chmod(target, mode & 0o777)
    print('GPU_REPLAY_INPUTS_OK')
