#!/usr/bin/env python3
"""独立本地 HTTPS 文件宿主；目录服务不会导入或读取这些包。"""
import hashlib
from pathlib import Path
import re
import ssl
import sys
from urllib.parse import quote

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/server'))
from lib.project_config import load_config
from http_files import Server


def file_table(folder):
    files = {}
    for release in folder.iterdir():
        if release.is_symlink(): raise ValueError('本地安装包目录不得为符号链接')
        if not release.is_dir() or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', release.name): continue
        for path in release.iterdir():
            if path.is_symlink(): raise ValueError('本地安装包不得为符号链接')
            if not path.is_file() or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', path.name) or '..' in path.name: continue
            if not path.name.endswith(('.pkg.tar.xz', '.pkg.tar.xz.sig', '.pkg.tar.zst', '.pkg.tar.zst.sig')) and path.name not in ('spatial.db', 'spatial.db.sig'): continue
            with path.open('rb') as stream: sha = hashlib.file_digest(stream, 'sha256').hexdigest()
            files['/files/' + release.name + '/' + quote(path.name, safe='')] = (path, sha)
    if not files: raise ValueError('本地安装包文件夹为空')
    return files


def main():
    cfg = load_config()
    row = cfg.data['appcenter_files']
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(cfg.path_value('appcenter_files.tls_certificate'), cfg.path_value('appcenter_files.tls_private_key'))
    Server((row['listen_host'], row['port']), file_table(cfg.path_value('appcenter_files.data_dir')), 'local-files', context).serve_forever()


if __name__ == '__main__': main()
