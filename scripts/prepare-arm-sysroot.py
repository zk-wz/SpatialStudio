#!/usr/bin/env python3
"""Prepare build headers/libraries from pinned final artifacts, without producing a patch."""
import argparse
import json
import os
from pathlib import Path, PurePosixPath
import posixpath
import shutil
import subprocess
import sys
import tarfile
import tempfile
import tomllib
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.artifact import download,sha,open_tar

def extract_usr(stream,staging):
    # The base archive contains usr/lib hardlinks to usr/bin. The data filter
    # must be able to reread their targets even though bin is not extracted.
    with tarfile.open(fileobj=stream,mode='r:*' if stream.seekable() else 'r|*') as archive:
        for member in archive:
            name=member.name.removeprefix('./')
            if not name.startswith(('usr/include/','usr/lib/','usr/share/pkgconfig/')): continue
            if '..' in PurePosixPath(name).parts: raise ValueError('Unsafe sysroot member')
            member.name=name
            if member.issym() and member.linkname.startswith('/'):
                member.linkname=posixpath.relpath(member.linkname.lstrip('/'),posixpath.dirname(name))
            # An overlay replaces the directory entry, not the earlier symlink's
            # referent (which may intentionally be outside the extracted subset).
            dest = staging / name
            if not member.isdir() and (dest.is_symlink() or dest.is_file()):
                tarfile.data_filter(member, staging)
                dest.unlink()
            archive.extract(member,staging,filter='data')

def zstd_extract(path,staging):
    p=subprocess.Popen(['zstd','-dc',str(path)],stdout=subprocess.PIPE)
    try:
        extract_usr(p.stdout,staging)
        shutil.copyfileobj(p.stdout,open(os.devnull,'wb'))
        if p.wait(): raise ValueError('Sysroot decompression failed')
    finally:
        p.stdout.close()
        if p.poll() is None: p.kill();p.wait()

def apk_root(target,identity):
    with (ROOT/'spatial-build.toml').open('rb') as config:
        lock=next(record for record in tomllib.load(config)['asset'] if record['name']=='arm-sysroot.tar.zst')
    stamp=target/'.apk-only'
    if stamp.is_file() and stamp.read_text()==lock['sha256'] and (target/'.final-artifacts').read_text()==identity:
        return
    archive=Path(os.environ.get('SPATIAL_INPUTS',ROOT/'tmp/sbk/inputs'))/lock['name']
    if not archive.exists():
        raise FileNotFoundError(f'{archive} not installed. Use ./sbk debug or run scripts/prepare-arm-sysroot-linux.sh to reconstruct from full published archives.')
    if sha(archive)!=lock['sha256']:
        raise ValueError(f'APK sysroot SHA-256 mismatch: {archive}')
    with tempfile.TemporaryDirectory(dir=target.parent,prefix='apk-sysroot-') as tmp:
        staging=Path(tmp)
        subprocess.run(['tar','--no-same-owner','-xf',archive,'-C',staging],check=True)
        if (staging/'.final-artifacts').read_text()!=identity:
            raise ValueError('Rebuild the APK sysroot for the currently selected rootfs and patches')
        (staging/'.apk-only').write_text(lock['sha256'])
        if target.exists(): shutil.rmtree(target)
        staging.replace(target)

def sysroot_inputs(root, selection):
    for identity in selection['selectedPatches']:
        directory = root / 'environment-patches' / identity
        plan = json.loads((directory / 'install-plan.json').read_text())
        # /opt drivers, keymaps, sudoers, the local helper and desktop fonts are runtime data.
        # Preserve the APK-only sysroot fingerprint across these runtime updates.
        components = {operation['component'] for operation in plan['operations']}
        if plan['executor'] == 'local-script-v1' and components and components <= {'gpu-mesa', 'xkb', 'yay', 'sudo-policy', 'desktop-fonts'}:
            continue
        yield json.loads((directory / 'artifact.json').read_text())


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk',action='store_true',help='Reuse a full sysroot or install the pinned APK-only subset')
    args=parser.parse_args()
    rootfs=json.loads((ROOT/'versions/rootfs-download.json').read_text())['artifact']
    selection=json.loads((ROOT/'versions/environment-patches.json').read_text())
    patches=list(sysroot_inputs(ROOT, selection))
    target=ROOT/'tools/arch-arm-sysroot'
    identity=json.dumps([rootfs['sha256']]+[p['sha256'] for p in patches])
    if not (target/'.apk-only').exists() and (target/'.final-artifacts').is_file() and (target/'.final-artifacts').read_text()==identity: return
    (ROOT/'tools').mkdir(exist_ok=True)
    if args.apk:
        return apk_root(target,identity)
    cache=ROOT/'downloads/build-sysroot'
    cache.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT/'tools',prefix='sysroot-') as tmp:
        staging=Path(tmp)
        original=download(rootfs,cache/rootfs['fileName'],verify_patch=True)
        with original.open('rb') as source: extract_usr(source,staging)
        for descriptor in patches:
            artifact=download(descriptor,cache/descriptor['fileName'],verify_patch=True)
            with open_tar(artifact) as archive:
                try: member=archive.getmember('payload/guest-base.tar.zst')
                except KeyError as error:
                    raise ValueError('Selected patch does not provide a supported build sysroot payload') from error
                overlay=cache/'guest-base.tar.zst'
                with archive.extractfile(member) as source,overlay.open('wb') as sink: shutil.copyfileobj(source,sink,1024*1024)
                zstd_extract(overlay,staging)
                # Signed package members remain pinned by the complete final archive.
                for member in archive:
                    if not member.name.startswith('payload/initial-apps/repo/') or not member.name.endswith(('.pkg.tar.xz','.pkg.tar.zst')): continue
                    package=cache/'package'
                    with archive.extractfile(member) as source,package.open('wb') as sink: shutil.copyfileobj(source,sink,1024*1024)
                    if member.name.endswith('.zst'): zstd_extract(package,staging)
                    else:
                        with package.open('rb') as source: extract_usr(source,staging)
                    package.unlink()
        for name,relative in [('lib','usr/lib'),('bin','usr/bin'),('sbin','usr/bin')]: (staging/name).symlink_to(relative)
        if not (staging/'usr/include/alpm.h').is_file(): raise ValueError('Final artifacts do not provide required build headers')
        (staging/'.final-artifacts').write_text(identity)
        if target.exists(): shutil.rmtree(target)
        staging.replace(target)
    print('ARM build sysroot prepared from published final artifacts')
if __name__=='__main__': main()
