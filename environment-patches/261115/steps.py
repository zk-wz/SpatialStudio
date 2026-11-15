"""Upgrade the private ARM64 driver on the completed 261105 environment, offline."""
import ctypes
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import sys
import tarfile

PAYLOAD = Path(__file__).resolve().parent
PREFIX = Path('/opt/spatial-gpu')
MARKER = Path('/usr/local/share/spatialdesktop/gpu-provision-v1')
REVISION = 'gpu-rev-19-mesa-26.3.0-incremental'
OLD_REVISION = 'gpu-rev-18-mesa-26.2.2-offline-install'
STAGING = Path('/opt/.spatial-gpu-261115')


def safe(path):
    if any(part.is_symlink() for part in [path, *path.parents]):
        raise ValueError('Managed directory is redirected')


def rows():
    return json.loads((PAYLOAD / 'gpu-files.json').read_text())


def check_tree(base):
    for row in rows():
        name = PurePosixPath(row['path'])
        if name.is_absolute() or '..' in name.parts:
            raise ValueError('Unsafe driver member')
        path = base / str(name)
        safe(path.parent)
        if row['type'] == 'link':
            if (not path.is_symlink() or os.readlink(path) != row['target'] or
                    not path.resolve().is_relative_to(base.resolve()) or not path.is_file()):
                raise ValueError('Driver link postcondition failed')
        elif (path.is_symlink() or not path.is_file() or path.stat().st_size != row['size'] or
                path.stat().st_mode & 0o777 != row['mode']):
            raise ValueError('Driver file postcondition failed')
    for relative, library in [('share/vulkan/icd.d/spatial_freedreno.json', 'libvulkan_freedreno.so'),
                              ('share/glvnd/egl_vendor.d/50_spatial.json', 'libEGL_mesa.so')]:
        body = json.loads((base / relative).read_text())
        if body.get('ICD', {}).get('library_path') != '../../../lib/' + library:
            raise ValueError('Driver loader configuration differs')
    if not (base / 'lib/libgallium-26.3.0.so').is_file():
        raise ValueError('Driver version postcondition failed')


def check_dependencies(base):
    # Load the actual new ELF objects without opening a GPU or creating a window.
    # This checks the already layered system's glibc, libstdc++ and other dependencies.
    for name in ['libgallium-26.3.0.so', 'libEGL_mesa.so', 'libvulkan_freedreno.so']:
        ctypes.CDLL(str(base / 'lib' / name), mode=os.RTLD_NOW | os.RTLD_LOCAL)


def admission():
    safe(PREFIX); safe(MARKER)
    if not PREFIX.is_dir() or not MARKER.is_file() or MARKER.stat().st_size > 4096:
        raise ValueError('Completed historical GPU provision is required')
    lines = MARKER.read_text().splitlines()
    if not ((OLD_REVISION in lines and 'mesa-26.2.2' in lines) or
            (REVISION in lines and 'mesa-26.3.0' in lines)):
        raise ValueError('Unsupported installed GPU revision')
    # The APK validates and commits the environment ledger. The body never writes it.
    # Reject a bare baseline even if someone copied a GPU marker into it.
    env = Path('/etc/spatialdesktop/.environment-version')
    safe(env)
    if not env.is_file() or env.stat().st_size > 512 or env.read_text().splitlines()[2] != '261105':
        raise ValueError('This increment requires all previous patches through 261105')


def apply():
    admission(); safe(STAGING)
    if STAGING.exists():
        raise ValueError('Interrupted GPU staging requires explicit handling')
    STAGING.mkdir(mode=0o755)
    process = subprocess.Popen(['/usr/bin/zstd', '-dc', str(PAYLOAD / 'gpu-mesa.tar.zst')], stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=process.stdout, mode='r|') as archive:
            for member in archive:
                if not (member.isfile() or member.isdir() or member.issym()):
                    raise ValueError('Unsupported driver archive member')
                archive.extract(member, STAGING, filter='data')
        if process.wait():
            raise ValueError('Driver extraction failed')
        check_tree(STAGING)
        check_dependencies(STAGING)
        for row in rows():
            relative = row['path']; target = PREFIX / relative
            safe(target.parent)
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists() and target.is_dir() and not target.is_symlink():
                raise ValueError('Driver destination conflicts with directory')
            os.replace(STAGING / relative, target)
        # Remove only the superseded driver library, never system Mesa or user paths.
        old = PREFIX / 'lib/libgallium-26.2.2.so'
        if old.is_symlink() or (old.exists() and not old.is_file()):
            raise ValueError('Old managed library is redirected')
        old.unlink(missing_ok=True)
        check_tree(PREFIX)
        temporary = MARKER.with_name('.gpu-provision-261115')
        safe(temporary)
        marker = MARKER.read_text().splitlines()
        marker = ['mesa-26.3.0' if line == 'mesa-26.2.2' else REVISION if line == OLD_REVISION else line for line in marker]
        with temporary.open('x') as stream:
            stream.write('\n'.join(marker) + '\n'); stream.flush(); os.fsync(stream.fileno())
        os.replace(temporary, MARKER)
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate(); process.wait()
        if STAGING.exists():
            shutil.rmtree(STAGING)


def verify():
    admission(); check_tree(PREFIX); check_dependencies(PREFIX)
    if REVISION not in MARKER.read_text().splitlines():
        raise ValueError('Driver provision identity was not published')
    if (PREFIX / 'lib/libgallium-26.2.2.so').exists():
        raise ValueError('Superseded managed library remains')


if __name__ == '__main__':
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify') or sys.argv[2:] != ['261105', '261115', 'gpu-mesa']:
        raise SystemExit('Unsupported patch invocation')
    {'apply': apply, 'verify': verify}[sys.argv[1]]()
