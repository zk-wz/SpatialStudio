#!/usr/bin/env python3
"""Prepare the pinned headless keyring component without changing package databases."""
import base64
import hashlib
import json
from pathlib import Path
import subprocess
import tarfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / 'SpatialStudio/runtime-supervisor/build/generated/credential-keyring/credential-keyring'


def main():
    manifest = ROOT / 'scripts/guest-keyring/packages.json'
    rows = json.loads(manifest.read_text())['packages']
    cache = ROOT / 'downloads/guest-keyring'
    cache.mkdir(parents=True, exist_ok=True)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    selected = {}
    for row in rows:
        package = cache / row['filename']
        if not package.exists():
            with urllib.request.urlopen(row['url'], timeout=60) as source:
                package.write_bytes(source.read())
        with package.open('rb') as source:
            if hashlib.file_digest(source, 'sha256').hexdigest() != row['sha256']:
                raise ValueError('credential component package hash mismatch')
        signature = package.with_name(package.name + '.sig')
        signature.write_bytes(base64.b64decode(row['signature'], validate=True))
        subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/apps/tools/verify-upstream.sh',
                        str(package.relative_to(ROOT)), str(signature.relative_to(ROOT))], check=True, stdout=subprocess.DEVNULL)
        with tarfile.open(package) as archive:
            for member in archive:
                name = member.name.removeprefix('./')
                if name == 'usr/bin/gnome-keyring-daemon' or name.startswith(('usr/lib/libgck-1.so.', 'usr/lib/libgcr-base-3.so.', 'usr/share/licenses/')):
                    if member.isfile() or member.issym() or member.islnk():
                        with archive.extractfile(member) as source:
                            selected[name] = (source.read(), bool(member.mode & 0o111))
    selected['packages.json'] = (manifest.read_bytes(), False)
    for license in json.loads(manifest.read_text()).get('licenses', []):
        path = cache / license['filename']
        if not path.exists():
            with urllib.request.urlopen(license['url'], timeout=30) as source:
                path.write_bytes(source.read())
        body = path.read_bytes()
        if hashlib.sha256(body).hexdigest() != license['sha256']:
            raise ValueError('credential component license hash mismatch')
        selected['licenses/' + license['filename']] = (body, False)
    selected['keyring-helper'] = ((OUTPUT / 'keyring-helper').read_bytes(), True)
    record = {'schemaVersion': 1, 'files': {name: {'sha256': hashlib.sha256(body).hexdigest(), 'bytes': len(body), 'executable': executable}
              for name, (body, executable) in sorted(selected.items())}}
    record['identity'] = hashlib.sha256(json.dumps(record, sort_keys=True, separators=(',', ':')).encode()).hexdigest()
    with zipfile.ZipFile(OUTPUT / 'component.zip', 'w', zipfile.ZIP_DEFLATED, compresslevel=1) as archive:
        for name, (body, _) in sorted(selected.items()):
            info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, body)
    record['archiveSha256'] = hashlib.sha256((OUTPUT / 'component.zip').read_bytes()).hexdigest()
    (OUTPUT / 'manifest.json').write_text(json.dumps(record, sort_keys=True, separators=(',', ':')) + '\n')
    # Only the manifest and archive are assets; the build binary stays outside that asset root.
    (OUTPUT / 'keyring-helper').unlink()
    print('Prepared offline credential service')


if __name__ == '__main__':
    main()
