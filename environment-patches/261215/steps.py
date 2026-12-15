"""Offline update inside the managed ARM guest. The host owns the version transaction."""
import ctypes
import filecmp
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

PAYLOAD = Path(__file__).resolve().parent
SHARE = Path('usr/local/share/spatialdesktop')
OLD_YAY_BUILD = b'ghVzK1-Q00gK7M-cHDfH/HVNr9Zqi6iHi0G5UEKlE/Es0O-Zj9hTeTKKKdqkUF/uXhmvvwFT41vondQRFj6'


def install(dest, data, mode):
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=dest.parent, delete=False) as output:
        temp = Path(output.name)
        try:
            output.write(data)
            output.flush()
            os.fchmod(output.fileno(), mode)
            os.fsync(output.fileno())
            temp.replace(dest)
        finally:
            temp.unlink(missing_ok=True)


def yay(root, apply):
    target = root / 'usr/local/bin/yay'
    if target.is_symlink() or not target.is_file():
        return  # An explicit removal or user-managed link is not an upgrade target.
    binary = PAYLOAD / 'yay'
    if not filecmp.cmp(target, binary, shallow=False):
        with target.open('rb') as stream:
            if target.stat().st_size != 11611736 or OLD_YAY_BUILD not in stream.read(8192):
                return  # Do not replace an independently installed yay.
        if not apply:
            raise ValueError('Bundled yay was not upgraded')
        if not (root / 'usr/lib/libalpm.so.16').is_file():
            raise ValueError('Missing libalpm.so.16')
        install(target, binary.read_bytes(), 0o755)
    license_path = root / 'usr/local/share/licenses/yay/LICENSE'
    source = PAYLOAD / 'licenses/yay'
    if not license_path.exists() and not license_path.is_symlink() and apply:
        install(license_path, source.read_bytes(), 0o644)
    if not license_path.is_file() or not os.access(target, os.X_OK):
        raise ValueError('Missing yay executable or license')
    if not apply:
        result = subprocess.check_output([target, '--version'], text=True, timeout=15)
        if '13.1.0' not in result:
            raise ValueError('Unexpected yay runtime version')


def xkb(root, apply):
    # Actual unpacking happens in the Android host after activation, not in /usr/share.
    if not apply:
        entries = subprocess.check_output(['tar', '--zstd', '-tf', PAYLOAD / 'xkb.tar.zst'], text=True)
        if not {'rules/evdev', 'symbols/us'} <= set(entries.splitlines()):
            raise ValueError('Missing XKB layout data')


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
        ref = json.loads(catalog.read_text())['ICD']['library_path']
        if ref != '../../../lib/' + library:
            raise ValueError(f'Unexpected loader path: {ref}')


def gpu(root, apply):
    spec = json.loads((PAYLOAD / 'gpu-provision.json').read_text())
    version = spec['version']
    marker = root / SHARE / 'gpu-provision-v1'
    expected = (f'v1\nmesa-{version}\nvulkan-icd-loader\nvulkan-tools\nlibdrm\nlibglvnd\n'
                f'libxml2\nzstd\nsystemd-libs\n{spec["revision"]}\n')
    prefix = root / 'opt/spatial-gpu'
    if prefix.is_symlink() or not prefix.is_dir() or marker.is_symlink():
        raise ValueError('Managed graphics directory missing or redirected')
    current = marker.read_text()
    if apply and current != expected:
        if 'gpu-rev-19-mesa-26.3.0-incremental' not in current.splitlines():
            raise ValueError('Refusing to replace an unmanaged driver')
        # A private sibling and one RENAME_EXCHANGE keep the prefix usable even
        # after interruption. Retrying before the ledger commit is idempotent.
        stage = prefix.with_name('.spatial-gpu-261215')
        if stage.exists():
            shutil.rmtree(stage)
        stage.mkdir()
        try:
            subprocess.run(['tar', '--zstd', '--no-same-owner', '-xf', PAYLOAD / 'gpu-mesa.tar.zst', '-C', stage], check=True)
            verify_driver(stage, version, load=root == Path('/'))
            at_fdcwd, exchange = -100, 2
            swap = ctypes.CDLL(None, use_errno=True).renameat2
            if swap(at_fdcwd, os.fsencode(stage), at_fdcwd, os.fsencode(prefix), exchange):
                error = ctypes.get_errno()
                raise OSError(error, os.strerror(error))
            install(marker, expected.encode(), 0o644)
        finally:
            shutil.rmtree(stage)
    else:
        if current != expected:
            raise ValueError('Graphics update incomplete')
        verify_driver(prefix, version, load=root == Path('/'))


if __name__ == '__main__':
    action, source, target, step = sys.argv[1:]
    if action not in ('apply', 'verify') or (source, target) != ('261214', '261215'):
        raise ValueError('Unsupported update')
    {'gpu-mesa': gpu, 'yay': yay, 'xkb': xkb}[step](Path('/'), action == 'apply')
