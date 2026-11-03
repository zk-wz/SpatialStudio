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
        descriptor=json.loads(archive.read('assets/environment-patches/downloads.json'))
        expected=json.loads((ROOT/'SpatialStudio/app/environment-patch-asset/environment-patches/downloads.json').read_text())
        if descriptor!=expected: raise ValueError('APK descriptor differs from selected build metadata')
        validate(descriptor['rootfs']['artifact'])
        for patch in descriptor['patches']: validate(patch['artifact'])
    print('APK environment descriptors and payload exclusion verified')
if __name__=='__main__': main()
