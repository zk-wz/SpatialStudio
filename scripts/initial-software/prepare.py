#!/usr/bin/env python3
"""Build the first patch from public, already compiled inputs; no package resolution."""
import argparse
import fcntl
import json
import os
from pathlib import Path, PurePosixPath
import posixpath
import shutil
import subprocess
import tarfile
import tempfile
from urllib.parse import urlparse

from canonical_archive import pack, sha

ROOT = Path(__file__).resolve().parents[2]
RECIPE = 'environment-patches/000001-initial-software'


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def write(path, body):
    path.parent.mkdir(parents=True, exist_ok=True)
    encoded = json.dumps(body, ensure_ascii=False, sort_keys=True, indent=2) + '\n'
    if not path.is_file() or path.read_text() != encoded:
        path.write_text(encoded)


def safe_name(name):
    path = PurePosixPath(name)
    if not name or path.is_absolute() or '..' in path.parts or path.as_posix() != name:
        raise ValueError('Unsafe archive path: ' + name)
    return path


def download(row, cache):
    url = urlparse(row['url'])
    if url.scheme != 'https' or url.netloc != 'gitcode.com' or '/releases/download/' not in url.path or 'latest' in url.path.lower():
        raise ValueError('Initial software must use a fixed GitCode release asset')
    safe_name(row['filename'])
    if '/' in row['filename']:
        raise ValueError('Invalid input filename')
    path = cache / row['filename']
    if path.is_file() and path.stat().st_size == row['bytes'] and sha(path) == row['sha256']:
        return path
    cache.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + '.partial')
    subprocess.run(['curl', '--fail', '--location', '--proto', '=https', '--proto-redir', '=https', '--retry', '3', '--connect-timeout', '30', '--output', str(temporary), row['url']], check=True)
    if temporary.stat().st_size != row['bytes'] or sha(temporary) != row['sha256']:
        temporary.unlink(missing_ok=True)
        raise ValueError('Downloaded compiled input differs from its published identity')
    temporary.replace(path)
    return path


def unpack_input(path, row, output):
    expected = {item['path']: item for item in row['files']}
    if len(expected) != len(row['files']):
        raise ValueError('Duplicate input file')
    seen = set()
    decoder = subprocess.Popen(['zstd', '-dc', str(path)], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=decoder.stdout, mode='r|') as archive:
            for member in archive:
                safe_name(member.name)
                if not member.isfile() or member.name not in expected or member.name in seen:
                    raise ValueError('Unexpected or nonregular compiled input')
                info = expected[member.name]
                if member.size != info['bytes']:
                    raise ValueError('Input member size mismatch')
                target = output / member.name
                target.parent.mkdir(parents=True, exist_ok=True)
                with archive.extractfile(member) as source, target.open('wb') as sink:
                    shutil.copyfileobj(source, sink)
                if sha(target) != info['sha256']:
                    raise ValueError('Input member hash mismatch')
                seen.add(member.name)
        # Drain USTAR padding before waiting, so the decoder cannot block on a full pipe.
        with open(os.devnull, 'wb') as sink:
            shutil.copyfileobj(decoder.stdout, sink)
        if decoder.wait() or seen != set(expected):
            raise ValueError('Incomplete compiled input archive')
    finally:
        decoder.stdout.close()
        if decoder.poll() is None:
            decoder.kill()
            decoder.wait()


def build(root, cache, output):
    selection = read(root / 'versions/environment-patches.json')
    if selection['selectedPatches'] != ['000001-initial-software'] or selection['targetRevision'] != 1:
        raise ValueError('This initial-only builder requires the selected a1 recipe; general updates are not enabled')
    recipe = root / RECIPE
    metadata = read(recipe / 'patch.json')
    inputs = read(recipe / 'inputs.json')
    upstream = read(root / 'versions/manifest.json')['upstream']
    original = upstream['rootfs']['sha256']
    if inputs['rootfsSourceSha256'] != original:
        raise ValueError('Initial software belongs to a different official source image')
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output, prefix='a1-') as temporary:
        staging = Path(temporary)
        payload = staging / 'payload'
        for row in inputs['archives']:
            unpack_input(download(row, cache), row, payload)
        if 'guestBase' in upstream:
            base = read(payload / 'guest-base-manifest.json')
            selected = upstream['guestBase']
            if (base['packages'], base['yayVersion'], base['revision']) != (selected['packages'], selected['yay']['version'], selected['revision']):
                raise ValueError('Preinstall selection differs from frozen a1; publish a new patch revision')
        files = {'payload/' + p.relative_to(payload).as_posix(): p for p in payload.rglob('*') if p.is_file()}
        files['install-plan.json'] = recipe / 'install-plan.json'
        patch = staging / 'patch.tar'
        pack(files, patch)
        actual = sha(patch)
        if actual != metadata['artifactSha256']:
            raise ValueError('Initial patch hash mismatch; do not rewrite a published patch hash')
        patch.replace(output / 'patch.tar')
        installed = output / 'payload'
        if installed.exists():
            shutil.rmtree(installed)
        payload.replace(installed)
        write(output / 'manifest.json', dict(schemaVersion=1, id=metadata['id'], revision=1, artifactSha256=actual, rootfsSourceSha256=original))
    return output / 'payload'


def copy_tree(source, target):
    # This destination is an APK build asset directory, never a live Guest/user tree.
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent, prefix='a1-assets-') as temporary:
        staged = Path(temporary) / 'contents'
        shutil.copytree(source, staged)
        if target.exists():
            shutil.rmtree(target)
        staged.replace(target)


def install_group(root, payload, group, output):
    mapping = {
        'fonts': ('shared-fonts', 'SpatialStudio/app/shared-fonts-asset/shared-fonts'),
        'ime': ('chinese-ime', 'SpatialStudio/app/guest-ime-asset/chinese-ime'),
        'keyring': ('credential-keyring', 'SpatialStudio/runtime-supervisor/build/generated/credential-keyring/credential-keyring'),
    }
    if group in mapping:
        source, destination = mapping[group]
        copy_tree(payload / source, root / destination)
    elif group in ('mesa', 'xkb'):
        name = 'gpu-mesa.tar.zst' if group == 'mesa' else 'xkb.tar.zst'
        target = root / f'SpatialStudio/app/{group}-asset' / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(payload / name, target)
    elif group == 'base':
        source = read(root / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json')
        expected = read(root / RECIPE / 'inputs.json')['rootfsSourceSha256']
        if source['sourceSha256'] != expected:
            raise ValueError('Downloaded official image does not match patch baseline')
        target = root / 'SpatialStudio/app/guest-base-asset'
        target.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(payload / 'guest-base.tar.zst', target / 'guest-base.tar.zst')
        manifest = read(payload / 'guest-base-manifest.json')
        # This field binds metadata to this build's transcoded image, not a historical output gate.
        manifest['rootfsAssetSha256'] = source['assetSha256']
        write(target / 'guest-base-manifest.json', manifest)
    elif group == 'index':
        write(root / 'SpatialStudio/app/environment-patch-asset/environment-patches/a1.json', read(output / 'manifest.json'))


def prepare_sysroot(root, inputs, cache):
    row = inputs['buildSysrootArchive']
    identity = row['sha256']
    target = root / 'tools/arch-arm-sysroot'
    stamp = target / '.initial-software-a1'
    if stamp.is_file() and stamp.read_text() == identity and (target / 'usr/include').is_dir():
        return
    archive = download(row, cache)
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent, prefix='initial-sysroot-') as directory:
        staging = Path(directory)
        process = subprocess.Popen(['zstd', '-dc', str(archive)], stdout=subprocess.PIPE)
        try:
            with tarfile.open(fileobj=process.stdout, mode='r|') as source:
                for member in source:
                    path = safe_name(member.name)
                    if path.parts[0] != 'usr' or not (member.isfile() or member.isdir() or member.issym() or member.islnk()):
                        raise ValueError('Unexpected build sysroot member')
                    if member.issym() and member.linkname.startswith('/'):
                        member.linkname = posixpath.relpath(member.linkname.lstrip('/'), posixpath.dirname(member.name))
                    source.extract(member, staging, filter='data')
            with open(os.devnull, 'wb') as sink:
                shutil.copyfileobj(process.stdout, sink)
            if process.wait():
                raise ValueError('Build sysroot decoder failed')
        finally:
            process.stdout.close()
            if process.poll() is None:
                process.kill()
                process.wait()
        for name in ('bin', 'sbin', 'lib'):
            (staging / name).symlink_to('usr/' + ('lib' if name == 'lib' else 'bin'))
        (staging / '.initial-software-a1').write_text(identity)
        previous = target.with_name('arch-arm-sysroot.previous-a1')
        if previous.exists():
            shutil.rmtree(previous)
        if target.exists():
            target.replace(previous)
        staging.replace(target)
        if previous.exists():
            shutil.rmtree(previous)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--group', choices=['all', 'base', 'fonts', 'ime', 'mesa', 'xkb', 'keyring', 'index', 'sysroot'], default='all')
    parser.add_argument('--build-only', action='store_true')
    parser.add_argument('--cache', type=Path)
    parser.add_argument('--output', type=Path)
    parser.add_argument('--initial-apps', type=Path)
    parser.add_argument('--selection', type=Path)
    parser.add_argument('--release', action='store_true')
    args = parser.parse_args()
    cache = args.cache or ROOT / 'downloads/initial-software/a1'
    output = args.output or ROOT / RECIPE / 'workspace/output'
    output.mkdir(parents=True, exist_ok=True)
    with (output / '.lock').open('w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        inputs = read(ROOT / RECIPE / 'inputs.json')
        if args.group == 'sysroot':
            prepare_sysroot(ROOT, inputs, cache)
            return
        payload = build(ROOT, cache, output)
        if args.build_only:
            return
        if args.initial_apps:
            manifest = read(payload / 'initial-apps/manifest.json')
            if args.release and manifest['channel'] != 'stable':
                raise ValueError('Testing initial software cannot enter an Android Release')
            selected = read(args.selection)
            expected = {row['appId']: row['version'] for row in manifest['apps']}
            actual = {row['appId']: row['version'] for row in selected['apps'] if row['appId'] in expected}
            if actual != expected:
                raise ValueError('Selected initial application versions differ from the fixed a1 patch')
            if args.initial_apps.exists():
                shutil.rmtree(args.initial_apps)
            copy_tree(payload / 'initial-apps', args.initial_apps)
            return
        groups = ('base', 'fonts', 'ime', 'mesa', 'xkb', 'keyring', 'index') if args.group == 'all' else (args.group,)
        for group in groups:
            install_group(ROOT, payload, group, output)
    print('Initial software a1: fixed compiled inputs verified and prepared')


if __name__ == '__main__':
    main()
