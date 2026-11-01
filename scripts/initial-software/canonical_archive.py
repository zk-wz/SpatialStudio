"""Canonical uncompressed USTAR for already compiled initial software assets."""
import hashlib
from pathlib import Path
import tarfile


def sha(path):
    value = hashlib.sha256()
    with Path(path).open('rb') as stream:
        while block := stream.read(1024 * 1024):
            value.update(block)
    return value.hexdigest()


def pack(files, output):
    with tarfile.open(output, 'w', format=tarfile.USTAR_FORMAT, encoding='utf-8') as archive:
        for name, path in sorted(files.items()):
            path = Path(path)
            if not path.is_file() or path.is_symlink():
                raise ValueError('Only regular compiled input files can enter an initial software archive')
            info = tarfile.TarInfo(name)
            info.size, info.mode, info.mtime = path.stat().st_size, 0o644, 0
            info.uid = info.gid = 0
            info.uname = info.gname = ''
            with path.open('rb') as stream:
                archive.addfile(info, stream)
