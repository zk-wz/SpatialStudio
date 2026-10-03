"""版本 1 制品协议的输入/文件工具；不依赖设备。"""
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile

SHA = re.compile(r'[0-9a-f]{64}')
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+-]{0,179}')
CHUNK = 8 * 1024 * 1024
ROOT = Path(__file__).resolve().parents[2]


class Error(Exception):
    pass


def require(ok, message):
    if not ok:
        raise Error(message)


def unique(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, 'JSON 字段重复')
        result[key] = value
    return result


def load(path):
    require(path.stat().st_size <= 4 * 1024 * 1024, 'JSON 超限')
    return json.loads(path.read_text(encoding='utf-8'), object_pairs_hook=unique)


def save(path, value, private=False, preserve_access=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    previous = path.stat() if preserve_access and path.exists() else None
    fd, name = tempfile.mkstemp(prefix='.write-', dir=path.parent)
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as out:
            json.dump(value, out, ensure_ascii=False, indent=2)
            out.write('\n')
            out.flush()
            os.fsync(out.fileno())
        if previous:
            os.chown(name, previous.st_uid, previous.st_gid)
        os.chmod(name, previous.st_mode & 0o777 if previous else (0o600 if private else 0o644))
        os.replace(name, path)
        sync_dir(path.parent)
    finally:
        if os.path.exists(name):
            os.unlink(name)


def sync_dir(path):
    fd = os.open(path, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def digest(path):
    require(path.is_file(), '输入必须是普通文件')
    sha, size = hashlib.sha256(), 0
    with path.open('rb') as stream:
        while block := stream.read(CHUNK):
            size += len(block)
            sha.update(block)
    return sha.hexdigest(), size


def repo_path(value, root=ROOT):
    require(isinstance(value, str) and not Path(value).is_absolute(), '路径必须相对仓库')
    result = (root / value).resolve()
    require(result.is_relative_to(root.resolve()), '路径逃逸仓库')
    return result
