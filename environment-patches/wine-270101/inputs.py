"""Build inputs for the ARM64 Wine capability. Only used by the patch producer."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = HERE / 'workspace'
RUNTIME = WORK / 'runtime'
CACHE = WORK / 'downloads'
SYSROOT = WORK / 'arm64'
LOCK = json.loads((HERE / 'toolchain.json').read_text())
WINE_PATCHES = [ROOT / 'upstream/patches/wine' / name for name in (
    '0001-proton-virtual-z-root.patch',
    '0002-winebus-shared-device-filter.patch',
    '0003-arm64-prefix-bootstrap.patch',
    '0004-arm64-virtual-memory.patch',
    '0005-wayland-client-parent.patch',
    '0006-nsiproxy-interface-query.patch',
    '0007-win32u-font-links.patch',
)]


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def fetch(url, name, entry=None):
    target = CACHE / name
    with tempfile.TemporaryDirectory(dir=CACHE) as tmp:
        path = target if target.exists() else Path(tmp) / name
        if path != target:
            run('curl', '-fLsS', '--retry', '2', '-o', path, url)
        if entry:
            if path.is_symlink() or not path.is_file() or path.stat().st_size != entry['size']:
                raise ValueError(f'Invalid input: {path}')
            with path.open('rb') as stream:
                if hashlib.file_digest(stream, 'sha256').hexdigest() != entry['sha256']:
                    raise ValueError(f'Wrong SHA-256: {path}')
        if path != target:
            path.replace(target)
    return target


def unpack(archive, dest):
    dest.mkdir(parents=True, exist_ok=True)
    run('tar', 'xf', archive, '--strip-components=1', '-C', dest)


def toolchain():
    CACHE.mkdir(parents=True, exist_ok=True)
    mingw = LOCK['mingw']
    path = WORK / Path(mingw['url']).name.removesuffix('.tar.xz')
    if not path.is_dir():
        archive = fetch(mingw['url'], Path(mingw['url']).name, mingw)
        with tempfile.TemporaryDirectory(dir=WORK) as tmp:
            unpack(archive, Path(tmp))
            Path(tmp).rename(path)
    os.environ['PATH'] = str(path / 'bin') + os.pathsep + os.environ['PATH']


def prepare_sources(component):
    pins = json.loads((HERE / f'{component}.json').read_text())
    revisions = dict.fromkeys((repo, ref) for repo, ref in pins.values())

    def archive(pair):
        repo, ref = pair
        return fetch(f'https://codeload.github.com/{repo}/tar.gz/{ref}', ref + '.tar.gz')

    with ThreadPoolExecutor(max_workers=5) as pool:
        archives = dict(zip(revisions, pool.map(archive, revisions)))
    for name, pair in sorted(pins.items()):
        dest = WORK / 'src' / name
        if '/' not in name and dest.exists():
            shutil.rmtree(dest)
        unpack(archives[tuple(pair)], dest)
    if component == 'wine':
        for patch in WINE_PATCHES:
            run('patch', '--batch', '--fuzz=0', '--no-backup-if-mismatch', '-p1',
                '-d', WORK / 'src/wine', '-i', patch)


def prepare_sysroot():
    def package(row):
        return fetch(LOCK['debian'] + row['file'], Path(row['file']).name, row)

    if SYSROOT.is_dir():
        shutil.rmtree(SYSROOT)
    SYSROOT.mkdir()
    (SYSROOT / 'lib').symlink_to('usr/lib')
    with ThreadPoolExecutor(max_workers=6) as pool:
        for deb in pool.map(package, LOCK['packages']):
            with subprocess.Popen(['bsdtar', '-xOf', deb, 'data.tar.*'], stdout=subprocess.PIPE) as source:
                run('bsdtar', '-xf', '-', '-C', SYSROOT, './usr', stdin=source.stdout)
                if source.wait():
                    raise subprocess.CalledProcessError(source.returncode, source.args)
