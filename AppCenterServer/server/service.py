#!/usr/bin/env python3
"""提供目录和下载链接；不绑定APK版本，不读取或转发安装包。"""
import json
import logging
from pathlib import Path
import re
import subprocess
import sys
import threading
from urllib.parse import urlsplit, quote

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(Path(__file__).resolve().parent))
from http_files import Server
from lib.project_config import load_config
from lib.artifact import validate as validate_artifact

MAX_CATALOG = 1024 * 1024
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')
RELEASE_NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}')


def file_tag(path):
    state = path.stat()
    return f'{state.st_ino:x}-{state.st_size:x}-{state.st_mtime_ns:x}'


def load_release(folder, public_key):
    folder = folder.resolve()
    body, signature = folder / 'catalog.json', folder / 'catalog.sig'
    if body.is_symlink() or body.stat().st_size > MAX_CATALOG:
        raise ValueError('目录无效')
    def pairs(items):
        out = {}
        for key, value in items:
            if key in out: raise ValueError('重复 JSON key')
            out[key] = value
        return out
    catalog = json.loads(body.read_bytes(), object_pairs_hook=pairs)
    names = set()
    for entry in catalog['files']:
        name = entry['filename']
        if not NAME.fullmatch(name) or '..' in name or name in names or not name.endswith('.tar.gz'): raise ValueError('文件名不安全/重复')
        names.add(name)
        if 'parts' in entry:
            validate_artifact(entry, allow_extra_fields=True)
        else:
            url = urlsplit(entry['url'])
            if url.scheme != 'https' or not url.hostname or url.username or url.password or url.fragment or len(entry['url']) > 4096:
                raise ValueError('包直链必须为HTTPS')
        if type(entry['size']) is not int or not 1 <= entry['size'] <= 16 * 1024 ** 3:
            raise ValueError('包文件元信息无效')
    # 不访问任何安装包路径，也不通过 HTTP 代理直链。
    files = {}
    for route, path in [('catalog', body)] + ([('catalog.sig', signature)] if signature.is_file() else []):
        value = (path, file_tag(path))
        files[f"/v1/releases/{folder.name}/{route}"] = value
        files[f'/v1/testing/{route}'] = value
    if not catalog['apps']: logging.warning('应用目录没有应用；服务继续运行，缺失目标返回404')
    identities = set()
    for app in catalog['apps']:
        app_id, version = app['appId'], app['version']
        if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,127}', app_id) or not NAME.fullmatch(version) or '..' in version or app_id in identities:
            raise ValueError('应用身份/版本非法或重复')
        identities.add(app_id)
        location = folder / 'applications' / app_id / version
        verify_install(location, None)
        route = '/v1/releases/' + folder.name + '/applications/' + quote(app_id, safe='') + '/' + quote(version, safe='') + '/install'
        files[route] = (location / 'install.json', file_tag(location / 'install.json'))
        if (location / 'install.sig').is_file():
            files[route + '.sig'] = (location / 'install.sig', file_tag(location / 'install.sig'))
    return catalog, files


def verify_install(folder, pem):
    body, signature = folder / 'install.json', folder / 'install.sig'
    if any(path.is_symlink() for path in (folder, folder.parent, folder.parent.parent)) or body.is_symlink() or body.stat().st_size > 128 * 1024:
        raise ValueError('安装链接无效')
    return json.loads(body.read_bytes())


def load_releases(folder, selected, public_key):
    """Keep immutable release routes; only the testing alias follows selection."""
    if not RELEASE_NAME.fullmatch(selected):
        raise ValueError('发布ID不安全')
    if not folder.exists():
        logging.warning('尚无已发布应用目录；服务正常启动，缺失资源返回404')
        return {}
    published = []
    for entry in folder.iterdir():
        if not RELEASE_NAME.fullmatch(entry.name):
            continue
        if entry.is_symlink():
            raise ValueError('发布目录不得为符号链接')
        if entry.is_dir():
            published.append(entry)
    current = folder / selected
    files = {}
    if current in published:
        _, files = load_release(current, public_key)
    else:
        logging.warning('选定发布尚未提供；服务正常启动，缺失资源返回404')
    for release in sorted(published):
        if release == current:
            continue
        _, routes = load_release(release, public_key)
        files.update((route, value) for route, value in routes.items()
                     if route.startswith('/v1/releases/'))
    return files


class CatalogRoutes(dict):
    """Pick up atomically published immutable releases without a process restart."""
    def __init__(self, folder, selected, public_key):
        super().__init__(load_releases(folder, selected, public_key))
        self.folder, self.selected, self.public_key = folder, selected, public_key
        self.loaded = {route.split('/')[3] for route in self if route.startswith('/v1/releases/')}
        self.lock = threading.Lock()

    def directory(self, route):
        source, _ = self[route.removesuffix("directory") + "catalog"]
        catalog = json.loads(source.read_bytes())
        from ota.prepare_catalog import directory_apps
        settings = load_config().data["appcenter"]
        packages = settings.get("debug_packages", [])
        apps = [row for row in catalog["apps"] if row["packageName"] in packages]
        selected = settings.get("debug_selection")
        options = {"selection": ROOT / selected} if selected else {}
        entries = directory_apps(apps, ROOT / "AppCenterServer/apps", **options)
        return json.dumps({"apps": entries}, ensure_ascii=False, separators=(",", ":")).encode()

    def get(self, route, default=None):
        if route.startswith('/v1/testing/'):
            release = self.selected
        else:
            match = re.match(r'/v1/releases/([A-Za-z0-9][A-Za-z0-9._-]{0,79})/', route)
            if match is None: return default
            release = match[1]
        with self.lock:
            if release not in self.loaded:
                folder = self.folder / release
                if folder.is_dir() and not folder.is_symlink():
                    try:
                        _, routes = load_release(folder, self.public_key)
                    except (ValueError, OSError, KeyError, subprocess.CalledProcessError):
                        logging.warning('新增应用目录未通过校验；不提供该发布，服务继续运行')
                        return default
                    self.update((path, value) for path, value in routes.items()
                                if release == self.selected or path.startswith('/v1/releases/'))
                    self.loaded.add(release)
            return super().get(route, default)


def main():
    sys.path.insert(0, str(ROOT / "AppCenterServer"))
    config = load_config()
    cfg = config.data['appcenter']
    files = CatalogRoutes(config.path_value('appcenter.data_dir') / 'releases', cfg['release_id'], None)
    Server((cfg['listen_host'], cfg['port']), files, 'catalog').serve_forever()


if __name__ == '__main__': main()
