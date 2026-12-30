"""Install the private Mesa prefix. The APK owns the environment transaction."""
import ctypes
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

PAYLOAD = Path(__file__).resolve().parent
PREVIOUS = 'gpu-rev-20-mesa-26.3.2-incremental'


def verify_driver(prefix, version, load):
    for name in ('libvulkan_freedreno.so', 'libEGL_mesa.so', f'libgallium-{version}.so'):
        path = prefix / 'lib' / name
        if not path.resolve(strict=True).is_relative_to(prefix.resolve()):
            raise ValueError(f'External library link: {name}')
        with path.open('rb') as stream:
            header = stream.read(20)
        if header[:6] != b'\x7fELF\x02\x01' or header[18:20] != b'\xb7\x00':
            raise ValueError(f'Invalid AArch64 driver: {name}')
        if load:
            ctypes.CDLL(str(path))
    for name, library in [('vulkan/icd.d/spatial_freedreno.json', 'libvulkan_freedreno.so'),
                          ('glvnd/egl_vendor.d/50_spatial.json', 'libEGL_mesa.so')]:
        catalog = prefix / 'share' / name
        if json.loads(catalog.read_text())['ICD']['library_path'] != '../../../lib/' + library:
            raise ValueError(f'Unexpected loader path: {name}')


def update(root, apply):
    spec = json.loads((PAYLOAD / 'gpu-provision.json').read_text())
    version = spec['version']
    marker = root / 'usr/local/share/spatialdesktop/gpu-provision-v1'
    expected = (f'v1\nmesa-{version}\nvulkan-icd-loader\nvulkan-tools\nlibdrm\nlibglvnd\n'
                f'libxml2\nzstd\nsystemd-libs\n{spec["revision"]}\n')
    prefix = root / 'opt/spatial-gpu'
    if prefix.is_symlink() or not prefix.is_dir() or marker.is_symlink():
        raise ValueError('Managed graphics directory missing or redirected')
    current = marker.read_text()
    if not apply or current == expected:
        if current != expected:
            raise ValueError('Graphics update incomplete')
        verify_driver(prefix, version, load=root == Path('/'))
        return
    if PREVIOUS not in current.splitlines():
        raise ValueError('Refusing to replace an unmanaged driver')

    # An interrupted exchange can be repeated while the old marker is active.
    stage = prefix.with_name('.spatial-gpu-261230')
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir()
    try:
        subprocess.run(['tar', '--zstd', '--no-same-owner', '-xf', PAYLOAD / 'gpu-mesa.tar.zst',
                        '-C', stage], check=True)
        verify_driver(stage, version, load=root == Path('/'))
        at_fdcwd, exchange = -100, 2
        swap = ctypes.CDLL(None, use_errno=True).renameat2
        if swap(at_fdcwd, os.fsencode(stage), at_fdcwd, os.fsencode(prefix), exchange):
            error = ctypes.get_errno()
            raise OSError(error, os.strerror(error))
        with tempfile.NamedTemporaryFile(dir=marker.parent, delete=False) as output:
            temp = Path(output.name)
            try:
                output.write(expected.encode())
                output.flush()
                os.fchmod(output.fileno(), 0o644)
                os.fsync(output.fileno())
                temp.replace(marker)
            finally:
                temp.unlink(missing_ok=True)
    finally:
        shutil.rmtree(stage)

if __name__ == '__main__':
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or sys.argv[2:] != ["261222", "261230", "gpu-mesa"]:
        raise SystemExit('Unsupported patch invocation')
    update(Path('/'), sys.argv[1] == 'apply')
