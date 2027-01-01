"""Install the immutable Windows runtime. Only the APK commits the Wine version."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile

PAYLOAD = Path(__file__).resolve().parent
META = json.loads((PAYLOAD.parent / 'patch.json').read_text())
VERSION = META['version']
ROOT = Path('/opt/spatial-wine/versions')
DESTINATION = ROOT / VERSION
ENTRY = Path('/usr/local/bin/spatial-wine')
MARKER = dict(version=VERSION, policy='download-only-digest')


def safe(path):
    if any(part.is_symlink() for part in (path, *path.parents)):
        raise ValueError('Managed path is redirected')


def verify_tree(base, manifest):
    expected = set()
    root = base.resolve()
    for row in manifest:
        name = row['path']
        if Path(name).is_absolute() or '..' in Path(name).parts:
            raise ValueError('Unsafe runtime member')
        path = base / name
        if not path.parent.resolve().is_relative_to(root):
            raise ValueError('Runtime member escapes')
        expected.add(name)
        if row['type'] == 'link':
            if not path.is_symlink() or os.readlink(path) != row['target'] or not path.resolve().is_relative_to(root):
                raise ValueError('Runtime link differs')
        elif (path.is_symlink() or not path.is_file() or path.stat().st_size != row['size']
              or path.stat().st_mode & 0o777 != row['mode']):
            raise ValueError('Runtime file differs')
    actual = {str(p.relative_to(base)) for p in base.rglob('*') if p.is_symlink() or not p.is_dir()}
    if actual != expected:
        raise ValueError('Unexpected runtime files')


def install_runtime(manifest):
    ROOT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT, prefix='.' + VERSION + '-') as staging:
        directory = Path(staging) / VERSION
        runtime = directory / 'runtime'
        runtime.mkdir(parents=True)
        with subprocess.Popen(['zstd', '-dc', PAYLOAD / 'wine-runtime.tar.zst'], stdout=subprocess.PIPE) as process:
            with process.stdout, tarfile.open(fileobj=process.stdout, mode='r|') as archive:
                for member in archive:
                    archive.extract(member, runtime, filter='data')
                # tar stops at the end marker. Drain any padding before zstd closes.
                while process.stdout.read(65536):
                    pass
            if process.wait():
                raise ValueError('Runtime extraction failed')
        verify_tree(runtime, manifest)
        (directory / 'verified.json').write_text(json.dumps(MARKER) + '\n')
        directory.rename(DESTINATION)


def install_launcher():
    source = PAYLOAD / 'launcher.py'
    if ENTRY.exists():
        previous = ENTRY.read_bytes()
        if previous != source.read_bytes() and not previous.startswith(b'#!/usr/bin/python3\n# SpatialStudio-managed Wine launcher v1\n'):
            raise ValueError('Existing user launcher preserved')
    ENTRY.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ENTRY.parent, prefix='.spatial-wine-') as staging:
        temporary = Path(staging) / ENTRY.name
        shutil.copyfile(source, temporary)
        temporary.chmod(0o755)
        temporary.replace(ENTRY)


def main():
    if (len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or sys.argv[2] not in META['supportedSourceVersions']
            or sys.argv[3] != VERSION or sys.argv[4] not in META['effects']):
        raise ValueError('Unsupported Wine patch invocation')
    safe(DESTINATION)
    safe(ENTRY)
    apply = sys.argv[1] == 'apply'
    if sys.argv[4] == 'wine-launcher':
        if apply:
            install_launcher()
        if ENTRY.is_symlink() or not ENTRY.is_file() or not ENTRY.stat().st_mode & 0o111:
            raise ValueError('Wine launcher postcondition failed')
        return
    manifest = json.loads((PAYLOAD / 'runtime-files.json').read_text())
    if apply and not DESTINATION.exists():
        install_runtime(manifest)
    verify_tree(DESTINATION / 'runtime', manifest)
    if json.loads((DESTINATION / 'verified.json').read_text()) != MARKER:
        raise ValueError('Wine runtime postcondition failed')


if __name__ == '__main__':
    main()
