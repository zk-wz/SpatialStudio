#!/usr/bin/env python3
"""独立本地 HTTPS 文件宿主；目录服务不会导入或读取这些包。"""
import logging
from pathlib import Path
import re
import ssl
import sys
import threading
from urllib.parse import quote, unquote

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/server'))
from lib.project_config import load_config
from http_files import Server


class FileRoutes(dict):
    """Resolve newly published packages on demand, including after an empty start."""
    def __init__(self, folder, files):
        super().__init__(files)
        self.folder = folder
        self.lock = threading.Lock()
        self.stamps = {}

    def get(self, route, default=None):
        wine = re.fullmatch(r'/patches/(wine-([0-9]{6}(?:-[1-9][0-9]*)?))/(wine-environment-patch-\2\.tar)', route)
        if wine:
            return self._file(route, wine[1], wine[3], default)
        parts = route.split('/')
        if len(parts) != 4 or parts[1] != 'files': return default
        release, name = parts[2], unquote(parts[3])
        if (not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', release)
                or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', name)
                or '..' in name or not name.endswith('.tar.gz')
                or parts[3] != quote(name, safe='')): return default
        return self._file(route, release, name, default)

    def _file(self, route, release, name, default):
        directory = self.folder / release
        path = directory / name
        with self.lock:
            if directory.is_symlink() or path.is_symlink() or not path.is_file():
                self.pop(route, None)
                self.stamps.pop(route, None)
                return default
            stat = path.stat()
            stamp = (stat.st_ino, stat.st_mtime_ns, stat.st_ctime_ns, stat.st_size)
            if self.stamps.get(route) != stamp:
                self[route] = (path, f'{stat.st_ino:x}-{stat.st_size:x}-{stat.st_mtime_ns:x}')
                self.stamps[route] = stamp
            return super().get(route, default)


def file_table(folder):
    files = {}
    if not folder.exists():
        logging.warning('尚无本地安装包目录；文件服务正常启动，缺包返回404')
        return FileRoutes(folder, files)
    for release in folder.iterdir():
        if release.is_symlink(): raise ValueError('本地安装包目录不得为符号链接')
        if not release.is_dir() or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', release.name): continue
        for path in release.iterdir():
            if path.is_symlink(): raise ValueError('本地安装包不得为符号链接')
            if not path.is_file() or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', path.name) or '..' in path.name: continue
            if not path.name.endswith('.tar.gz'): continue
            # Hash only requested packages; starting a service must not read gigabytes.
            files['/files/' + release.name + '/' + quote(path.name, safe='')] = (path, None)
    if not files: logging.warning('本地安装包文件夹为空；文件服务正常启动，缺包返回404')
    return FileRoutes(folder, files)


def main():
    cfg = load_config()
    row = cfg.data['appcenter_files']
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(cfg.path_value('appcenter_files.tls_certificate'), cfg.path_value('appcenter_files.tls_private_key'))
    Server((row['listen_host'], row['port']), file_table(cfg.path_value('appcenter_files.data_dir')), 'local-files', context).serve_forever()


if __name__ == '__main__': main()
