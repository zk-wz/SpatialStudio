#!/usr/bin/env python3
"""Package the APK link environment, not the guest image or its optional downloads."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile

from lib.artifact import sha

# C and Zig consumers: package-service, gpu-probes, mpris, file-associations and wps-popup.
LINK = ('alpm', 'archive', 'curl', 'ssl', 'crypto', 'EGL', 'GLESv2', 'wayland-client',
        'wayland-egl', 'vulkan', 'glib-2.0', 'gobject-2.0', 'gio-2.0', 'xcb')
HEADERS = ('alpm*.h', 'curl', 'gio-unix-2.0', 'glib-2.0', 'wayland*.h', 'EGL', 'GLES2',
           'KHR', 'vulkan', 'vk_video', 'archive*.h', 'openssl', 'xcb')


def includes(root):
    yield root / '.final-artifacts'
    yield root / 'usr/lib/glib-2.0/include'
    for pattern in HEADERS:
        yield from (root / 'usr/include').glob(pattern)
    pending = [f'lib{name}.so' for name in LINK]
    seen = set()
    while pending:
        name = pending.pop()
        if name in seen:
            continue
        seen.add(name)
        path = root / 'usr/lib' / name
        if not path.resolve(strict=True).is_relative_to(root / 'usr/lib'):
            raise ValueError(f'Library outside target: {path}')
        yield path
        if path.is_symlink():
            pending.append(path.readlink().name)
            continue
        dynamic = subprocess.check_output(['readelf', '-d', path], env={'LC_ALL': 'C', 'PATH': '/usr/bin:/bin'}, text=True)
        pending.extend(re.findall(r'\(NEEDED\).*?\[([^]]+)\]', dynamic))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    parser.add_argument('--sysroot', type=Path, default=Path(__file__).resolve().parents[1] / 'tools/arch-arm-sysroot')
    args = parser.parse_args()
    root = args.sysroot.resolve()
    files = sorted({str(path.relative_to(root)) for path in includes(root)})
    with tempfile.TemporaryDirectory(dir=args.output.parent) as stage:
        target = Path(stage) / 'arm-sysroot.tar.zst'
        subprocess.run(['tar', '--sort=name', '--owner=0', '--group=0', '--mtime=@0', '--format=gnu',
                        '-I', 'zstd -T1 -10', '-cf', target, '-C', root, *files], check=True)
        target.replace(args.output)
    print(json.dumps({'file': args.output.name, 'sha256': sha(args.output),
                      'inputs': json.loads((root / '.final-artifacts').read_text())}, indent=2))


if __name__ == '__main__':
    main()
