#!/usr/bin/env python3
"""Resolve an APK-pinned download manifest for an explicitly requested local environment import."""
import argparse
import json
from pathlib import Path
import shutil
import sys
import tarfile
import zipfile
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import download,open_tar

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk',type=Path)
    parser.add_argument('--output',required=True,type=Path)
    args=parser.parse_args()
    if not args.output.resolve().is_relative_to(ROOT): raise ValueError('Output must stay in project')
    args.output.mkdir(parents=True,exist_ok=True)
    if args.apk:
        with zipfile.ZipFile(args.apk) as archive: body=json.loads(archive.read('assets/environment-patches/downloads.json'))
    else: body=json.loads((ROOT/'SpatialStudio/app/environment-patch-asset/environment-patches/downloads.json').read_text())
    rootfs=body['rootfs']; version=rootfs['rootfsVersion']
    download(rootfs['artifact'],args.output/f'rootfs-{version}.tar.gz')
    (args.output/'rootfs-manifest.json').write_text(json.dumps(rootfs['installManifest']))
    patch=body['patches'][0]['artifact']
    archive=download(patch,args.output/patch['fileName'])
    found=set()
    with open_tar(archive) as source:
        for member in source:
            name=member.name
            if name not in ('payload/guest-base.tar.zst','payload/guest-base-manifest.json'): continue
            if name in found or not member.isfile(): raise ValueError('Unsafe initial patch member')
            target=args.output/Path(name).name
            temporary=target.with_suffix('.partial')
            with source.extractfile(member) as input,temporary.open('wb') as output: shutil.copyfileobj(input,output,1024*1024)
            temporary.replace(target);found.add(name)
    if len(found)!=2: raise ValueError('Initial patch does not provide emulator base')
if __name__=='__main__': main()
