#!/usr/bin/env python3
"""Pack the locked runtime-only update; never fetch or rebuild an ARM rootfs."""
import argparse
import json
from pathlib import Path
import shutil
import sys
import tarfile
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / 'scripts/initial-software'))
from prepare import produce, sha


def checked(cache, name, expected):
    source = cache / name
    if sha(source) != expected:
        raise ValueError(f'Unexpected upstream bytes: {name}')
    return source


def extract(archive, member, dest):
    with tarfile.open(archive) as tar:
        if not tar.getmember(member).isfile():
            raise ValueError(f'Expected a regular file: {member}')
        with tar.extractfile(member) as source, dest.open('xb') as target:
            shutil.copyfileobj(source, target)


def stage(cache, dest):
    inputs = json.loads((ROOT / 'versions/manifest.json').read_text())['upstream']
    mesa, xkb, yay = inputs['mesa'], inputs['xkeyboardConfig'], inputs['guestBase']['yay']
    if (mesa['version'], xkb['version'], yay['version']) != ('26.3.2', '2.49', '13.1.0'):
        raise ValueError('Use the production commit for the 261215 inputs')
    if json.loads((HERE / 'gpu-provision.json').read_text())['version'] != mesa['version']:
        raise ValueError('Mesa provision metadata mismatch')
    shutil.copyfile(checked(cache, 'gpu-mesa.tar.zst', mesa['artifactSha256']), dest / 'gpu-mesa.tar.zst')
    shutil.copyfile(checked(cache, 'xkb.tar.zst', xkb['assetSha256']), dest / 'xkb.tar.zst')
    licenses = dest / 'licenses'
    licenses.mkdir()
    extract(checked(cache, 'mesa-26.3.2.tar.xz', mesa['sha256']), 'mesa-26.3.2/docs/license.rst', licenses / 'Mesa.rst')
    extract(checked(cache, 'xkeyboard-config-2.49.tar.gz', xkb['sha256']),
            'xkeyboard-config-xkeyboard-config-2.49/COPYING', licenses / 'xkeyboard-config')
    extract(checked(cache, 'yay_13.1.0_aarch64.tar.gz', yay['sha256']), 'yay_13.1.0_aarch64/yay', dest / 'yay')
    if sha(dest / 'yay') != yay['binarySha256'] or yay['libalpm'] != 'libalpm.so.16':
        raise ValueError('Unexpected yay binary or libalpm ABI')
    shutil.copyfile(checked(cache, 'yay_13.1.0_LICENSE', yay['licenseSha256']), licenses / 'yay')
    for name in ('steps.py', 'gpu-provision.json'):
        shutil.copyfile(HERE / name, dest / name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', required=True, type=Path)
    args = parser.parse_args()
    output = HERE / 'workspace/output'
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        stage(args.cache, Path(temp))
        produce(HERE.name, Path(temp), HERE / 'workspace/final')
        payload = output / 'payload'
        if payload.is_dir():
            shutil.rmtree(payload)
        Path(temp).rename(payload)


if __name__ == '__main__':
    main()
