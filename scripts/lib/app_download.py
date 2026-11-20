"""应用完整下载文件的路由定位与摘要元数据。"""
import copy
import hashlib
from pathlib import Path
import re
from urllib.parse import quote, unquote, urlsplit

from lib.artifact import validate


def bundle_parts(row):
    if 'parts' in row:
        return row['parts']
    return [dict(size=row['size'], urls=[row['url']])]


def local_download_path(storage, url):
    route = urlsplit(url).path.split('/')
    if len(route) != 4 or route[1] != 'files':
        return None
    release, encoded_name = route[2:]
    name = unquote(encoded_name)
    if (not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', release)
            or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', name)
            or '..' in name or not name.endswith('.tar.gz') or quote(name, safe='') != encoded_name):
        return None
    path = storage / release / name
    if path.parent.is_symlink() or path.is_symlink():
        return None
    return path


def require_hashes(row):
    if not isinstance(row.get('sha256'), str) or not re.fullmatch('[a-f0-9]{64}', row['sha256']):
        raise ValueError('应用下载信息缺少有效SHA-256')
    if 'parts' in row:
        validate(row, verify_patch=True, allow_extra_fields=True)
    return row


def describe(row, sources):
    """根据最终下载字节生成整体及逐卷摘要，保留下载地址与布局。"""
    result = copy.deepcopy(row)
    parts = result.get('parts', [dict(size=result['size'])])
    if len(sources) != len(parts):
        raise ValueError('应用下载文件与分卷数量不一致')
    whole = hashlib.sha256()
    for part, source in zip(parts, sources):
        source = Path(source)
        if source.stat().st_size != part['size']:
            raise ValueError('应用下载文件长度与下载信息不一致')
        digest = hashlib.sha256()
        with source.open('rb') as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b''):
                digest.update(block)
                whole.update(block)
        part['sha256'] = digest.hexdigest()
    result['sha256'] = whole.hexdigest()
    return require_hashes(result)
