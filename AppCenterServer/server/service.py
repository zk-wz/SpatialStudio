#!/usr/bin/env python3
"""只发签名目录/HTTPS直链；不读取、保存或转发安装包。"""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlsplit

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
    if catalog['schemaVersion'] != 2 or catalog['channel'] != 'testing' or catalog['releaseId'] != folder.name:
        raise ValueError('发布不兼容')
    artifact = catalog['artifact']
    url = urlsplit(artifact['url'])
    if url.scheme != 'https' or not url.hostname or url.username or url.password or url.fragment or len(artifact['url']) > 4096:
        raise ValueError('直链必须为 HTTPS，不能携带账号或 fragment')
    if artifact['format'] != 'zip' or type(artifact['size']) is not int or not 1 <= artifact['size'] <= 4 * 1024**3 or not re.fullmatch(r'[a-f0-9]{64}', artifact['sha256']):
        raise ValueError('制品元信息无效')
    names = set()
    if not 2 <= len(catalog['files']) <= 2048: raise ValueError('包文件元信息超限')
    for entry in catalog['files']:
        name = entry['filename']
        if not NAME.fullmatch(name) or '..' in name or name in names: raise ValueError('文件名不安全/重复')
        names.add(name)
        if type(entry['size']) is not int or not 1 <= entry['size'] <= 1024**3 or not re.fullmatch(r'[a-f0-9]{64}', entry['sha256']):
            raise ValueError('包文件元信息无效')
    if not names.issuperset({'spatial.db', 'spatial.db.sig'}): raise ValueError('缺仓库 DB 声明')
    # 不访问任何安装包路径，也不通过 HTTP 代理直链。
    files = {}
    for route, path in [('catalog',body), ('catalog.sig',signature)]:
        value = (path, digest(path))
        files[f"/v1/releases/{catalog['releaseId']}/{route}"] = value
        files[f'/v1/testing/{route}'] = value
    return catalog, files


def main():
    config = load_config()
    cfg = config.data['appcenter']
    catalog, files = load_release(config.path_value('appcenter.data_dir') / 'releases' / cfg['release_id'], config.path_value('appcenter.catalog_public_key'))
    Server((cfg['listen_host'], cfg['port']), files, 'catalog').serve_forever()


if __name__ == '__main__': main()
