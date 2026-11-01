#!/usr/bin/env python3
"""Prepare downloaded fonts and describe their actual bytes for APK installation."""
import hashlib
import json
import os
from pathlib import Path
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
SOURCES = {
    'noto-color-emoji': ('noto-emoji', 'googlefonts/noto-emoji', ('NotoColorEmoji.ttf', 'LICENSE.txt')),
    'noto-sans-cjk-sc': ('noto-sans-cjk-sc', 'notofonts/noto-cjk', ('NotoSansCJKsc-Regular.otf', 'OFL-NotoSansCJK.txt')),
    'noto-sans-symbols2': ('noto-sans-symbols2', 'google/fonts', ('NotoSansSymbols2-Regular.ttf', 'OFL-NotoSansSymbols2.txt')),
}
OUTPUT = ROOT / 'SpatialStudio/app/shared-fonts-asset/shared-fonts'


def matches(path):
    return (path.is_file() and not path.is_symlink() and path.stat().st_size > 0)


def publish(path, body):
    if path.is_file() and not path.is_symlink() and path.read_bytes() == body:
        return
    fd, temporary = tempfile.mkstemp(prefix='.' + path.name + '-', dir=path.parent)
    try:
        with os.fdopen(fd, 'wb') as stream:
            stream.write(body)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temporary, 0o644)
        os.replace(temporary, path)
    finally:
        Path(temporary).unlink(missing_ok=True)


def main():
    specs = []
    for key, (cache_name, repository, names) in SOURCES.items():
        spec = json.loads((ROOT / 'scripts/fonts' / (key + '.json')).read_text())
        assert spec['schemaVersion'] == 1
        assert len(spec['commit']) == 40 and all(c in '0123456789abcdef' for c in spec['commit'])
        assert len(spec['files']) == len(names) and {item['name'] for item in spec['files']} == set(names)
        for item in spec['files']:
            assert item['url'].startswith('https://raw.githubusercontent.com/' + repository + '/' + spec['commit'] + '/')
        specs.append((ROOT / 'downloads/fonts' / cache_name, spec))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    entries = []
    for cache, spec in specs:
        cache.mkdir(parents=True, exist_ok=True)
        for item in spec['files']:
            cached = cache / item['name']
            if not matches(cached):
                last = None
                for _ in range(3):
                    try:
                        with urllib.request.urlopen(item['url'], timeout=45) as stream:
                            body = stream.read(16 * 1024 * 1024 + 1)
                        if not body or len(body) > 16 * 1024 * 1024:
                            raise ValueError('font asset empty or oversized: ' + item['name'])
                        publish(cached, body)
                        break
                    except (OSError, ValueError) as error:
                        last = error
                else:
                    raise RuntimeError('font asset download failed: ' + item['name']) from last
            publish(OUTPUT / item['name'], cached.read_bytes())
            body = cached.read_bytes()
            entries.append(dict(item, bytes=len(body), sha256=hashlib.sha256(body).hexdigest()))
    publish(OUTPUT / 'manifest.json', (json.dumps({'schemaVersion': 1, 'files': entries}, indent=2) + '\n').encode())
    print('shared font assets prepared: ' + ', '.join(spec['family'] + ' ' + spec['version'] for _, spec in specs))


if __name__ == '__main__':
    main()
