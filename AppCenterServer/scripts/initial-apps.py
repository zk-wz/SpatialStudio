#!/usr/bin/env python3
"""从本机已有合集或公开下载准备默认应用，不依赖历史快照。"""
import argparse
import filecmp
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'AppCenterServer/apps/tools')]
from lib.project_config import load_config
from recipes import client_documents, inside, digest


def encode(value):
    return (json.dumps(value, ensure_ascii=False, sort_keys=True, indent=2) + '\n').encode()


def picks(selection):
    registry, _ = client_documents(selection)
    body = json.loads(selection.read_text())
    ids = body.get('initialApps', [])
    if not isinstance(ids, list) or not 1 <= len(ids) <= 16 or len(set(ids)) != len(ids):
        raise ValueError('initialApps 必须是唯一的已选应用 ID 列表')
    return body, registry, [next(app for app in registry['apps'] if app['appId'] == app_id) for app_id in ids]


def filename(name):
    if not isinstance(name, str) or not name or Path(name).name != name or name in ('.', '..'):
        raise ValueError('默认应用合集成员路径非法')
    return name


def bundle_path(row, release):
    name = filename(row['filename'])
    candidates = [ROOT / 'downloads/appcenter/packages' / release / name]
    if (ROOT / 'spatialstudio.local.toml').is_file():
        cfg = load_config()
        candidates.insert(0, cfg.path_value('appcenter_files.data_dir') / cfg.get('appcenter.release_id') / name)
    # Existing bootstrap caches may be arranged in per-download directories.
    candidates.extend((ROOT / 'downloads/appcenter/bootstrap-cache').glob('*/' + name))
    target = ROOT / 'downloads/initial-apps/bundles' / name
    candidates.append(target)
    for candidate in candidates:
        if candidate.is_file() and not candidate.is_symlink() and candidate.stat().st_size == row['size'] and digest(candidate) == row['sha256'] and tarfile.is_tarfile(candidate):
            return candidate
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(name + f'.{os.getpid()}.part')
    try:
        subprocess.run(['curl', '--fail', '--location', '--retry', '3', '--output', str(part), row['url']], check=True)
        if part.stat().st_size != row['size'] or digest(part) != row['sha256'] or not tarfile.is_tarfile(part):
            raise ValueError('默认应用下载与公开安装包不匹配：' + name)
        part.replace(target)
    finally:
        part.unlink(missing_ok=True)
    return target


def collect(archive, repo, packages):
    with tarfile.open(archive, 'r:gz') as stream:
        first = stream.next()
        if first is None or first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
            raise ValueError('默认应用合集缺少清单')
        manifest = json.load(stream.extractfile(first))
        expected = {filename(row['filename']): row for row in manifest['files']}
        if len(expected) != len(manifest['files']):
            raise ValueError('默认应用合集成员重复')
        seen = set()
        for member in stream:
            if member.name == 'bundle.json':
                continue
            name = filename(member.name)
            if name not in expected or name in seen or not member.isfile() or member.size > 1024**3:
                raise ValueError('默认应用合集成员非法')
            seen.add(name)
            target = repo / name
            temporary = repo / ('.' + name)
            with stream.extractfile(member) as source, temporary.open('wb') as output:
                shutil.copyfileobj(source, output)
            if temporary.stat().st_size != expected[name]['size'] or digest(temporary) != expected[name]['sha256']:
                raise ValueError('默认应用合集成员完整性校验失败：' + name)
            if target.exists() and not filecmp.cmp(target, temporary, shallow=False):
                raise ValueError('默认应用合集包含冲突的软件包或数据库：' + name)
            temporary.replace(target)
        if seen != set(expected):
            raise ValueError('默认应用合集成员缺失')
        for package in manifest['packages']:
            old = packages.get(package['name'])
            if old is not None and (old['version'], old['filename']) != (package['version'], package['filename']):
                raise ValueError('默认应用依赖版本冲突：' + package['name'])
            packages[package['name']] = package


def prepare(selection, output, release=False):
    if not json.loads(selection.read_text()).get('initialApps'):
        output.mkdir(parents=True, exist_ok=True)
        (output / 'manifest.json').write_bytes(encode(dict(schemaVersion=1, enabled=False)))
        return
    _, registry, apps = picks(selection)
    public = json.loads((ROOT / 'AppCenterServer/bootstrap/gitcode-app.json').read_text())
    if release and public['catalog']['channel'] != 'stable':
        raise ValueError('Android Release 禁止使用 testing 默认应用')
    release_id = Path(urlsplit(public['sourceReleaseUrl']).path).name
    selected = []
    for app in apps:
        row = next((r for r in public['bundles'] if r['packageName'] == app['packageName']), None)
        if row is None:
            raise ValueError('公开供给缺少默认应用：' + app['packageName'])
        selected.append(row)
    (ROOT / 'tmp').mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='initial-apps-', dir=ROOT / 'tmp') as directory:
        staging = Path(directory)
        repo = staging / 'repo'
        repo.mkdir()
        packages = {}
        for row in selected:
            collect(bundle_path(row, release_id), repo, packages)
        targets = sorted({p for a in apps for p in [a['packageName'], *a.get('extraPackages', []), registry['entryPolicy']['packageName']]})
        if not set(targets) <= packages.keys() or not all((repo / p).is_file() for p in ('spatial.db', 'spatial.db.sig')):
            raise ValueError('默认应用仓库缺少目标软件或签名数据库')
        for package in packages.values():
            for name in (filename(package['filename']), filename(package['filename'] + '.sig')):
                if not (repo / name).is_file():
                    raise ValueError('默认应用仓库缺少软件包或签名：' + name)
        key = inside(public['repositoryPublicKey']).read_bytes()
        (staging / 'repository.asc').write_bytes(key)
        files = [dict(filename=p.name, size=p.stat().st_size, sha256=digest(p)) for p in sorted(repo.iterdir())]
        value = dict(schemaVersion=1, revision='initial-apps-v1', channel=public['catalog']['channel'],
                     releaseId=release_id, fingerprint=public['repositoryFingerprint'],
                     repositoryKeySha256=hashlib.sha256(key).hexdigest(),
                     apps=[dict(appId=a['appId'], desktopId=a['desktopId'], packageName=a['packageName'], version=a['version']) for a in apps],
                     targets=targets, files=files, packages=sorted(packages.values(), key=lambda p: p['name']))
        (staging / 'manifest.json').write_bytes(encode(value))
        if output.exists():
            shutil.rmtree(output)
        output.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(staging, output)
    print('默认应用离线仓库已准备：' + ', '.join(a['packageName'] for a in apps))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--selection', required=True)
    parser.add_argument('--output', required=True)
    parser.add_argument('--release', action='store_true')
    args = parser.parse_args()
    prepare(inside(args.selection), inside(args.output), args.release)
