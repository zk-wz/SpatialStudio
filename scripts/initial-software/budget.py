"""Derive a conservative initial-install allocation from final production inputs."""
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import zipfile

def tar_bytes(path):
    process=None
    if path.suffix=='.zst':
        process=subprocess.Popen(['zstd','-dc',str(path)],stdout=subprocess.PIPE)
        archive=tarfile.open(fileobj=process.stdout,mode='r|')
    else: archive=tarfile.open(path,'r:*')
    try:
        total=sum(member.size for member in archive if member.isfile())
        if process:
            with open(os.devnull,'wb') as sink: shutil.copyfileobj(process.stdout,sink)
            if process.wait(): raise ValueError('Production archive decoder failed')
        return total
    finally:
        archive.close()
        if process:
            process.stdout.close()
            if process.poll() is None: process.kill();process.wait()

def installation_budget(payload):
    overlay=tar_bytes(payload/'guest-base.tar.zst')
    package_bytes=0
    repo=payload/'initial-apps/repo'
    for path in repo.iterdir():
        if not path.name.endswith(('.pkg.tar.xz','.pkg.tar.zst')): continue
        process=None
        if path.name.endswith('.zst'):
            process=subprocess.Popen(['zstd','-dc',str(path)],stdout=subprocess.PIPE)
            archive=tarfile.open(fileobj=process.stdout,mode='r|')
        else: archive=tarfile.open(path,'r|*')
        try:
            size=None
            for member in archive:
                if member.name.removeprefix('./')!='.PKGINFO': continue
                if not member.isfile() or member.size>65536: raise ValueError('Invalid package metadata')
                text=archive.extractfile(member).read().decode('utf-8')
                sizes=[line.split(' = ',1)[1] for line in text.splitlines() if line.startswith('size = ')]
                if len(sizes)!=1 or not sizes[0].isdigit(): raise ValueError('Package installed size missing')
                size=int(sizes[0]);break
            if size is None: raise ValueError('Package metadata missing')
            package_bytes+=size
        finally:
            archive.close()
            if process:
                process.stdout.close()
                if process.poll() is None: process.terminate()
                process.wait()
    components=0
    for name in ['gpu-mesa.tar.zst','xkb.tar.zst']:
        components+=tar_bytes(payload/name)
    for path in payload.rglob('component.zip'):
        with zipfile.ZipFile(path) as archive: components+=sum(row.file_size for row in archive.infolist())
    fonts=sum(path.stat().st_size for path in (payload/'shared-fonts').rglob('*') if path.is_file())
    # File repository staging and all declared package ISIZE values deliberately count even already-present packages.
    repository=sum(path.stat().st_size for path in repo.iterdir() if path.is_file())
    return dict(overlayExpandedBytes=overlay,installationBytes=overlay+package_bytes+components+fonts+repository+256*1024**2)
