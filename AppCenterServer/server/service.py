#!/usr/bin/env python3
"""只发签名目录/HTTPS直链；不读取、保存或转发安装包。"""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlsplit, quote

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(Path(__file__).resolve().parent))
from http_files import Server
from lib.project_config import load_config

MAX_CATALOG = 1024 * 1024
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def load_release(folder, public_key):
    folder = folder.resolve()
    body, signature = folder / 'catalog.json', folder / 'catalog.sig'
    if body.is_symlink() or signature.is_symlink() or body.stat().st_size > MAX_CATALOG:
        raise ValueError('目录无效')
    pem = subprocess.run(['openssl','pkey','-pubin','-inform','DER','-in',str(public_key),'-outform','PEM'],check=True,capture_output=True).stdout
    check = subprocess.run(['openssl','dgst','-sha256','-verify','/dev/stdin','-signature',str(signature),str(body)],input=pem,capture_output=True)
    if check.returncode: raise ValueError('目录验签失败')
    def pairs(items):
        out = {}
        for key, value in items:
            if key in out: raise ValueError('重复 JSON key')
            out[key] = value
        return out
    catalog = json.loads(body.read_bytes(), object_pairs_hook=pairs)
    if catalog['schemaVersion'] != 3 or catalog['channel'] != 'testing' or catalog['releaseId'] != folder.name or 'artifact' in catalog:
        raise ValueError('发布不兼容')
    names = set()
    if not 2 <= len(catalog['files']) <= 2048: raise ValueError('包文件元信息超限')
    for entry in catalog['files']:
        name = entry['filename']
        if not NAME.fullmatch(name) or '..' in name or name in names: raise ValueError('文件名不安全/重复')
        names.add(name)
        url = urlsplit(entry['url'])
        if url.scheme != 'https' or not url.hostname or url.username or url.password or url.fragment or len(entry['url']) > 4096:
            raise ValueError('包直链必须为HTTPS，不能携带账号或fragment')
        if type(entry['size']) is not int or not 1 <= entry['size'] <= 1024**3 or not re.fullmatch(r'[a-f0-9]{64}', entry['sha256']):
            raise ValueError('包文件元信息无效')
    if not names.issuperset({'spatial.db', 'spatial.db.sig'}): raise ValueError('缺仓库 DB 声明')
    # 不访问任何安装包路径，也不通过 HTTP 代理直链。
    files = {}
    for route, path in [('catalog',body), ('catalog.sig',signature)]:
        value = (path, digest(path))
        files[f"/v1/releases/{catalog['releaseId']}/{route}"] = value
        files[f'/v1/testing/{route}'] = value
    body_hash = digest(body)
    if not 1 <= len(catalog['apps']) <= 32 or not 1 <= len(catalog['packages']) <= 1023:
        raise ValueError('应用或包集合超限')
    package_rows = {p['name']: p for p in catalog['packages']}
    if len(package_rows) != len(catalog['packages']): raise ValueError('包身份重复')
    member_rows = {p['filename']: p for p in catalog['files']}
    identities = set()
    for app in catalog['apps']:
        app_id, version = app['appId'], app['version']
        if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,127}', app_id) or not NAME.fullmatch(version) or '..' in version or app_id in identities:
            raise ValueError('应用身份/版本非法或重复')
        identities.add(app_id)
        location = folder / 'applications' / app_id / version
        response = verify_install(location, pem)
        if response != dict(schemaVersion=3, releaseId=folder.name, catalogSha256=body_hash,
                            appId=app_id, version=version, **member_rows[package_rows[app['packageName']]['filename']]):
            raise ValueError('应用版本直链与目录不一致')
        if package_rows[app['packageName']]['version'] != version: raise ValueError('应用包版本不一致')
        route = '/v1/releases/' + folder.name + '/applications/' + quote(app_id, safe='') + '/' + quote(version, safe='') + '/install'
        files[route] = (location / 'install.json', digest(location / 'install.json'))
        files[route + '.sig'] = (location / 'install.sig', digest(location / 'install.sig'))
    return catalog, files


def verify_install(folder, pem):
    body, signature = folder / 'install.json', folder / 'install.sig'
    if any(path.is_symlink() for path in (folder, folder.parent, folder.parent.parent)) or body.is_symlink() or signature.is_symlink() or body.stat().st_size > 16384:
        raise ValueError('安装链接无效')
    subprocess.run(['openssl', 'dgst', '-sha256', '-verify', '/dev/stdin', '-signature', str(signature), str(body)],
                   input=pem, check=True, capture_output=True)
    return json.loads(body.read_bytes())


def main():
    config = load_config()
    cfg = config.data['appcenter']
    catalog, files = load_release(config.path_value('appcenter.data_dir') / 'releases' / cfg['release_id'], config.path_value('appcenter.catalog_public_key'))
    Server((cfg['listen_host'], cfg['port']), files, 'catalog').serve_forever()


if __name__ == '__main__': main()
