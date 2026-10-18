#!/usr/bin/env python3
"""Fetch pinned official build inputs and verify every hydrated LFS object."""
import concurrent.futures
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import time
import urllib.request
import zipfile

APP = Path(__file__).resolve().parent
WORK = APP / 'workspace' / sys.argv[1]
ROOT = APP.parents[2]
LOCK = json.loads((APP / 'locks/build-inputs.json').read_text())


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def download(url, destination, expected, headers=None):
    if destination.is_file() and digest(destination) == expected:
        return
    part = destination.with_name(destination.name + '.part')
    destination.parent.mkdir(parents=True, exist_ok=True)
    for attempt in range(3):
        try:
            request = urllib.request.Request(url, headers=headers or {})
            with urllib.request.urlopen(request, timeout=120) as stream, part.open('wb') as out:
                shutil.copyfileobj(stream, out)
            if digest(part) != expected:
                raise ValueError('Blender build input hash mismatch')
            part.replace(destination)
            return
        except Exception:
            part.unlink(missing_ok=True)
            if attempt == 2:
                raise
            time.sleep(2)


if digest(ROOT / 'scripts/run-arch-native-linux.sh') != LOCK['archExecutorSha256']:
    raise ValueError('Pinned native Arch executor changed')


def hydrate(directory, manifest, repository):
    rows = json.loads((APP / 'locks' / manifest).read_text())
    cache = WORK / 'lfs-cache'
    cache.mkdir(exist_ok=True)
    missing = []
    for row in rows:
        target = directory / row['path']
        if not target.resolve().is_relative_to(directory.resolve()) or target.is_symlink():
            raise ValueError('Blender LFS path escapes input tree')
        if target.is_file() and target.stat().st_size == row['size'] and digest(target) == row['oid']:
            continue
        cached = cache / row['oid']
        if cached.is_file() and cached.stat().st_size == row['size'] and digest(cached) == row['oid']:
            shutil.copyfile(cached, target)
        else:
            missing.append(row)
    actions = {}
    for start in range(0, len(missing), 100):
        objects = [{key: row[key] for key in ('oid', 'size')} for row in missing[start:start + 100]]
        request = urllib.request.Request(repository + '/info/lfs/objects/batch', data=json.dumps({
            'operation': 'download', 'transfers': ['basic'], 'objects': objects,
        }).encode(), headers={'Content-Type': 'application/vnd.git-lfs+json', 'Accept': 'application/vnd.git-lfs+json'})
        with urllib.request.urlopen(request, timeout=60) as stream:
            for row in json.load(stream)['objects']:
                actions[row['oid']] = row['actions']['download']

    def fetch(row):
        action = actions[row['oid']]
        cached = cache / row['oid']
        download(action['href'], cached, row['oid'], action.get('header'))
        if cached.stat().st_size != row['size']:
            raise ValueError('Blender LFS size mismatch')
        shutil.copyfile(cached, directory / row['path'])

    # Several upstream filenames contain the same LFS object; download it once.
    unique = {row['oid']: row for row in missing}
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(fetch, unique.values()))
    for row in missing:
        shutil.copyfile(cache / row['oid'], directory / row['path'])
    print(manifest, 'verified', len(rows), flush=True)


library = WORK / 'lib-linux_arm64'
git = ['git', '-c', 'filter.lfs.smudge=', '-c', 'filter.lfs.process=', '-c', 'filter.lfs.required=false']
if not (library / '.git').exists():
    subprocess.run(git + ['init', str(library)], check=True)
    subprocess.run(git + ['-C', str(library), 'remote', 'add', 'origin', LOCK['libraryRepository']], check=True)
    subprocess.run(git + ['-C', str(library), 'fetch', '--depth', '1', 'origin', LOCK['libraryCommit']], check=True)
    subprocess.run(git + ['-C', str(library), 'checkout', '--detach', 'FETCH_HEAD'], check=True)
if subprocess.check_output(git + ['-C', str(library), 'rev-parse', 'HEAD'], text=True).strip() != LOCK['libraryCommit']:
    raise ValueError('Blender library commit mismatch')
hydrate(library, 'libraries-lfs.json', LOCK['libraryRepository'])
hydrate(WORK / 'source', 'source-lfs.json', 'https://projects.blender.org/blender/blender.git')

# Expose only enabled components to CMake's unconditional bundled-library glob.
# The original upstream checkout and every hydrated byte remain unchanged.
selected = WORK / 'libraries'
selected.mkdir(exist_ok=True)
components = {Path(row['path']).parts[0] for row in json.loads((APP / 'locks/libraries-lfs.json').read_text())}
components.update({'eigen', 'sse2neon', 'wayland-protocols'})
for component in sorted(components):
    link = selected / component
    if not link.is_symlink():
        link.symlink_to(Path('../lib-linux_arm64') / component, target_is_directory=True)

host = APP / 'workspace/host-tools'
wheel = host / LOCK['filename']
download(LOCK['url'], wheel, LOCK['digests']['sha256'])
with zipfile.ZipFile(wheel) as archive:
    archive.extractall(host)
for path in (host / 'cmake/data/bin').iterdir():
    path.chmod(0o755)
qemu = ROOT / 'tools/qemu-user-10.2.1+ds-1ubuntu3.2/usr/bin/qemu-aarch64'
if digest(qemu) != LOCK['qemuSha256']:
    raise ValueError('Pinned project QEMU missing or changed')
print('Blender build tools verified', flush=True)
