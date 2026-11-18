"""应用完整下载文件的摘要元数据；不检查内部包或签名。"""
import copy
import hashlib
from pathlib import Path
import re

from lib.artifact import validate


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
