"""Embed a shared, hash-locked Gecko creation-context module; never match app UI."""
import hashlib
import io
from pathlib import Path
import re
import zipfile

SOURCE = Path(__file__).with_name('gecko') / 'SpatialWindowContext.sys.mjs'
BOOTSTRAP = 'modules/BrowserContentHandler.sys.mjs'
MODULE = 'modules/SpatialWindowContext.sys.mjs'
ANCHOR = '/* This Source Code Form is subject to the terms of the Mozilla Public\n'
PREFIX = ('import { SpatialWindowContext } from "resource:///modules/SpatialWindowContext.sys.mjs";\n'
          'SpatialWindowContext.install();\n')


def sha(data):
    return hashlib.sha256(data).hexdigest()


def integrate(data, policy):
    from build_vendor import patch_zip_text
    source = SOURCE.read_bytes()
    if len(source) > 65536 or sha(source) != policy['moduleSha256']:
        raise ValueError('共享Gecko窗口模块漂移或超预算')
    if len(data) > 128 * 1024 * 1024 or sha(data) != policy['beforeSha256']:
        raise ValueError('Gecko窗口归档原文件漂移或超预算')
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if len(archive.infolist()) > 16384:
            raise ValueError('Gecko窗口归档成员超预算')
        if MODULE in archive.namelist():
            raise ValueError('Gecko窗口模块已存在，不能重复注入')
        if BOOTSTRAP not in archive.namelist():
            raise ValueError('Gecko公共启动入口缺失')
        info = archive.getinfo(BOOTSTRAP)
        if (info.file_size > 16 * 1024 * 1024 or info.flag_bits & 1
                or info.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)):
            raise ValueError('Gecko公共启动入口格式或预算无效')
        before = archive.read(BOOTSTRAP)
    after = (PREFIX + before.decode('utf-8')).encode('utf-8')
    if (not before.startswith(ANCHOR.encode())
            or sha(before) != policy['bootstrapBeforeSha256']
            or sha(after) != policy['bootstrapAfterSha256']):
        raise ValueError('Gecko公共启动入口漂移')
    patch = {'path': policy['path'], 'beforeSha256': sha(data), 'afterSha256': '0' * 64,
             'members': [{'path': BOOTSTRAP, 'beforeSha256': sha(before), 'afterSha256': sha(after),
                          'replacements': [{'old': ANCHOR, 'new': PREFIX + ANCHOR}]}]}
    output = io.BytesIO(patch_zip_text(data, patch))
    with zipfile.ZipFile(output, 'a', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        info = zipfile.ZipInfo(MODULE, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o100644 << 16
        archive.writestr(info, source, compresslevel=9)
    result = output.getvalue()
    if sha(result) != policy['afterSha256']:
        raise ValueError('Gecko窗口归档结果hash不符')
    return result


def validate_declaration(lock):
    policy = lock.get('geckoWindowContext')
    if policy is None:
        return None
    hashes = {'beforeSha256', 'afterSha256', 'bootstrapBeforeSha256',
              'bootstrapAfterSha256', 'moduleSha256'}
    package = lock['package']['name']
    if (not isinstance(policy, dict)
            or set(policy) != {'schemaVersion', 'path'} | hashes
            or type(policy['schemaVersion']) is not int or policy['schemaVersion'] != 1
            or not isinstance(policy['path'], str)
            or not re.fullmatch(r'usr/lib/[A-Za-z0-9._+-]+/(?:[A-Za-z0-9._+-]+/)*omni\.ja', policy['path'])
            or not policy['path'].startswith('usr/lib/' + package + '/')
            or any(part in ('.', '..') for part in Path(policy['path']).parts)
            or any(not isinstance(policy[k], str) or not re.fullmatch(r'[a-f0-9]{64}', policy[k]) for k in hashes)):
        raise ValueError('Gecko窗口集成声明无效或越界')
    return policy


def stage_integration(stage, lock):
    policy = validate_declaration(lock)
    if policy is None:
        return
    target = stage / policy['path']
    if (target.is_symlink() or not target.is_file()
            or any(p.is_symlink() for p in target.parents if p != stage)
            or not target.resolve().is_relative_to(stage.resolve())
            or target.stat().st_size > 128 * 1024 * 1024):
        raise ValueError('Gecko窗口归档路径无效或越界')
    result = integrate(target.read_bytes(), policy)
    target.write_bytes(result)
