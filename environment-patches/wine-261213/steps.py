"""Offline immutable runtime installation; APK alone commits the Wine version line."""
import json
from pathlib import Path
import os
import pwd
import re
import tempfile
import shutil
import subprocess
import sys
import tarfile
import uuid

METADATA = json.loads((Path(__file__).resolve().parent.parent / 'patch.json').read_text())
VERSION = METADATA['version']

def safe(path):
    for part in [path, *path.parents]:
        if part.is_symlink(): raise ValueError('Managed path is redirected')

def verify_tree(base, manifest):
    expected = set()
    for row in manifest:
        name = row['path']
        if Path(name).is_absolute() or '..' in Path(name).parts: raise ValueError('Unsafe runtime member')
        path = base / name
        if not path.parent.resolve().is_relative_to(base.resolve()): raise ValueError('Runtime member escapes')
        expected.add(name)
        if row['type'] == 'link':
            if not path.is_symlink() or os.readlink(path) != row['target'] or not path.resolve().is_relative_to(base.resolve()): raise ValueError('Runtime link differs')
        elif (path.is_symlink() or not path.is_file() or path.stat().st_size != row['size']
              or path.stat().st_mode & 0o777 != row['mode']): raise ValueError('Runtime file differs')
    actual = {str(p.relative_to(base)) for p in base.rglob('*') if p.is_symlink() or not p.is_dir()}
    if actual != expected: raise ValueError('Unexpected runtime files')

def convert_default_root(home):
    share = home / '.local/share'
    prefixes = share / 'spatialstudio/wine/prefixes'
    legacy = share / 'spatialstudio-wine-validation/261109-10/prefix'
    candidates = [legacy]
    if prefixes.is_dir() and prefixes.resolve() == prefixes:
        candidates.extend(p for p in prefixes.iterdir() if re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,63}', p.name))
    for prefix in candidates:
        devices = prefix / 'dosdevices'
        drive = devices / 'z:'
        if devices.resolve() != devices or not drive.is_symlink() or os.readlink(drive) != '/':
            continue
        with tempfile.TemporaryDirectory(dir=devices) as tmp:
            marker = Path(tmp) / "z:"
            marker.write_bytes(b'SpatialStudio Wine Z:/\n')
            marker.chmod(0o600)
            marker.replace(drive)

def main():
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or (sys.argv[2] not in METADATA['supportedSourceVersions'] or sys.argv[3:] != [VERSION, 'wine-runtime']): raise ValueError('Unsupported Wine patch invocation')
    payload = Path(__file__).resolve().parent
    root = Path('/opt/spatial-wine/versions')
    destination = root / VERSION
    entry = Path('/usr/local/bin/spatial-wine')
    safe(root); safe(destination); safe(entry)
    manifest = json.loads((payload / 'runtime-files.json').read_text())
    if sys.argv[1] == 'apply':
        root.mkdir(parents=True, exist_ok=True)
        if not destination.exists():
            staging = root / ('.' + VERSION + '-' + uuid.uuid4().hex); staging.mkdir()
            runtime = staging / 'runtime'; runtime.mkdir()
            process = subprocess.Popen(['zstd', '-dc', str(payload / 'wine-runtime.tar.zst')], stdout=subprocess.PIPE)
            try:
                with tarfile.open(fileobj=process.stdout, mode='r|') as archive:
                    for member in archive: archive.extract(member, runtime, filter='data')
                if process.wait(): raise ValueError('Runtime extraction failed')
                verify_tree(runtime, manifest)
                (staging / 'verified.json').write_text(json.dumps(dict(version=VERSION, policy='download-only-digest')) + '\n')
                staging.rename(destination)
            finally:
                process.stdout.close()
                if process.poll() is None: process.terminate(); process.wait()
                if staging.exists(): shutil.rmtree(staging)
        else: verify_tree(destination / 'runtime', manifest)
        if entry.exists() and entry.read_bytes() != (payload / 'launcher.py').read_bytes():
            if not entry.read_bytes().startswith(b'#!/usr/bin/python3\n# SpatialStudio-managed Wine launcher v1\n'): raise ValueError('Existing user launcher preserved')
        entry.parent.mkdir(parents=True, exist_ok=True)
        temporary = entry.with_name('.spatial-wine-' + uuid.uuid4().hex)
        shutil.copyfile(payload / 'launcher.py', temporary); temporary.chmod(0o755); temporary.replace(entry)
        convert_default_root(Path(pwd.getpwuid(1000).pw_dir))
    verify_tree(destination / 'runtime', manifest)
    if entry.is_symlink() or not entry.is_file() or not entry.stat().st_mode & 0o111: raise ValueError('Wine launcher postcondition failed')
    marker = json.loads((destination / 'verified.json').read_text())
    if marker != dict(version=VERSION, policy='download-only-digest'): raise ValueError('Wine runtime postcondition failed')

if __name__ == '__main__': main()
