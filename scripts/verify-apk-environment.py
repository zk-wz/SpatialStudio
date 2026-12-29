#!/usr/bin/env python3
"""Static APK integrity check: exact trusted descriptors, no downloaded environment payloads."""
import json
from pathlib import Path
import sys
import zipfile
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import validate

def main():
    with zipfile.ZipFile(sys.argv[1]) as archive:
        names=archive.namelist()
        if len(names)!=len(set(names)): raise ValueError('Duplicate APK entry')
        blocked=('assets/rootfs/','assets/initial-apps/','assets/shared-fonts/','assets/chinese-ime/','assets/credential-keyring/')
        if any(name.startswith(blocked) or name in ('assets/guest-base.tar.zst','assets/gpu-mesa.tar.zst','assets/xkb.tar.zst') for name in names):
            raise ValueError('APK contains downloadable environment payload')
        assets = ROOT / 'SpatialStudio/app/environment-patch-asset'
        debug = ROOT / 'SpatialStudio/app/build/generated/appcenter-assets/wine-patches'
        for lane in ('environment-patches', 'wine-patches'):
            directory = debug if lane == 'wine-patches' and (debug/'downloads.json').is_file() else assets/lane
            descriptor = json.loads(archive.read(f'assets/{lane}/downloads.json'))
            if descriptor != json.loads((directory/'downloads.json').read_text()):
                raise ValueError(f'APK {lane} descriptor differs from selected build metadata')
            if lane == 'environment-patches':
                validate(descriptor['rootfs']['artifact'])
            for patch in descriptor['patches']:
                validate(patch['artifact'], verify_patch=True)
    print('APK environment descriptors and payload exclusion verified')
if __name__=='__main__': main()
