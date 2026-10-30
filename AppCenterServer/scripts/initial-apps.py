#!/usr/bin/env python3
"""冻结默认应用的签名离线仓库，或从固定快照生成 APK 资产。"""
import argparse
import hashlib
import json
import shutil
import sys
import tarfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'AppCenterServer/apps/tools'), str(ROOT / 'AppCenterServer/server')]
from lib.project_config import load_config
from recipes import client_documents, inside, digest, write
from client_source import validate_client_source, validate_bundle_source
from service import load_release


def encode(value):
    return (json.dumps(value, ensure_ascii=False, sort_keys=True, indent=2) + '\n').encode()


def check_file(path, row):
    if path.is_symlink() or not path.is_file() or path.stat().st_size != row['size'] or digest(path) != row['sha256']:
        raise ValueError('默认应用快照文件校验失败：' + row['filename'])


def picks(selection):
    registry, _ = client_documents(selection)
    body = json.loads(selection.read_text())
    ids = body.get('initialApps', [])
    if not isinstance(ids, list) or not 1 <= len(ids) <= 16 or len(set(ids)) != len(ids):
        raise ValueError('initialApps 必须是唯一的已选应用 ID 列表')
    apps = [next(app for app in registry['apps'] if app['appId'] == app_id) for app_id in ids]
    return body, registry, apps


def freeze(selection):
    body, registry, apps = picks(selection)
    cfg = load_config()
    release = cfg.get('appcenter.release_id')
    catalog, _ = load_release(cfg.path_value('appcenter.data_dir') / 'releases' / release,
                              cfg.path_value('appcenter.catalog_public_key'))
    baseline = json.loads((ROOT / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    validate_client_source(catalog, registry, baseline)
    source = cfg.path_value('appcenter_files.data_dir') / release
    staging = ROOT / 'downloads/initial-apps/staging'
    if staging.exists():
        shutil.rmtree(staging)
    repo = staging / 'repo'
    repo.mkdir(parents=True)
    files, packages = {}, {}
    for app in apps:
        row = next(r for r in catalog['files'] if r['packageName'] == app['packageName'])
        archive = source / row['filename']
        check_file(archive, row)
        with tarfile.open(archive, 'r:gz') as stream:
            first = stream.next()
            if first is None or first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
                raise ValueError('合集缺少有界清单')
            manifest = json.load(stream.extractfile(first))
            validate_bundle_source(manifest, row, catalog, registry)
            expected = {r['filename']: r for r in manifest['files']}
            if len(expected) != len(manifest['files']):
                raise ValueError('合集成员重复')
            seen = set()
            for member in stream:
                name = member.name
                if name == 'bundle.json':  # tarfile iteration may include the header already consumed
                    continue
                spec = expected.get(name)
                if spec is None or name in seen or Path(name).name != name or not member.isfile() or member.size != spec['size']:
                    raise ValueError('合集包含未知、重复或不安全成员')
                seen.add(name)
                if name in files:
                    if files[name] != spec:
                        raise ValueError('默认应用依赖不一致')
                    continue
                target = repo / name
                with stream.extractfile(member) as src, target.open('wb') as out:
                    shutil.copyfileobj(src, out)
                check_file(target, spec)
                files[name] = spec
            if seen != set(expected):
                raise ValueError('合集成员缺失')
            for package in manifest['packages']:
                old = packages.get(package['name'])
                if old is not None and old != package:
                    raise ValueError('默认应用软件包版本不一致')
                packages[package['name']] = package
    key = cfg.path_value('appcenter.repository_public_key').read_bytes()
    (staging / 'repository.asc').write_bytes(key)
    value = dict(schemaVersion=1, revision='initial-apps-v1', channel=catalog['channel'], releaseId=release,
                 rootfsAssetSha256=catalog['rootfsAssetSha256'], overlayAssetSha256=catalog['overlayAssetSha256'],
                 fingerprint=cfg.get('appcenter.repository_fingerprint'), repositoryKeySha256=hashlib.sha256(key).hexdigest(),
                 apps=[dict(appId=a['appId'], desktopId=a['desktopId'], packageName=a['packageName'], version=a['version']) for a in apps],
                 targets=sorted({p for a in apps for p in [a['packageName'], *a['extraPackages'], registry['entryPolicy']['packageName']]}),
                 files=sorted(files.values(), key=lambda r: r['filename']), packages=sorted(packages.values(), key=lambda r: r['name']))
    raw = encode(value)
    snapshot = hashlib.sha256(raw).hexdigest()
    (staging / 'manifest.json').write_bytes(raw)
    destination = staging.parent / snapshot
    if destination.exists():
        shutil.rmtree(staging)
    else:
        staging.rename(destination)
    print(snapshot)


def prepare(selection, output, release=False):
    if not json.loads(selection.read_text()).get('initialApps'):
        if output.exists():
            shutil.rmtree(output)
        output.mkdir(parents=True)
        (output / 'manifest.json').write_bytes(encode(dict(schemaVersion=1, enabled=False)))
        return
    body, _, apps = picks(selection)
    snapshot = body.get('initialAppsSnapshotSha256', '')
    if len(snapshot) != 64 or any(c not in '0123456789abcdef' for c in snapshot):
        raise ValueError('清单必须锁定 initialAppsSnapshotSha256；先冻结默认应用仓库')
    source = ROOT / 'downloads/initial-apps' / snapshot
    raw = (source / 'manifest.json').read_bytes()
    if hashlib.sha256(raw).hexdigest() != snapshot:
        raise ValueError('默认应用快照清单摘要错误')
    manifest = json.loads(raw)
    expected = [dict(appId=a['appId'], desktopId=a['desktopId'], packageName=a['packageName'], version=a['version']) for a in apps]
    if manifest['apps'] != expected:
        raise ValueError('默认应用快照与客户端选择不匹配')
    if release and manifest['channel'] != 'stable':
        raise ValueError('Android Release 禁止使用 testing 默认应用快照')
    baseline = json.loads((ROOT / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    if manifest['rootfsAssetSha256'] != baseline['rootfsAssetSha256'] or manifest['overlayAssetSha256'] != baseline['assetSha256']:
        raise ValueError('默认应用快照与 APK 基线不一致')
    if hashlib.sha256((source / 'repository.asc').read_bytes()).hexdigest() != manifest['repositoryKeySha256']:
        raise ValueError('默认应用公钥摘要错误')
    output.mkdir(parents=True, exist_ok=True)
    repo = output / 'repo'
    repo.mkdir(exist_ok=True)
    allowed = {r['filename'] for r in manifest['files']}
    for old in repo.iterdir():
        if old.name not in allowed:
            old.unlink()
    for row in manifest['files']:
        name = row['filename']
        if Path(name).name != name:
            raise ValueError('快照成员路径非法')
        check_file(source / 'repo' / name, row)
        target = repo / name
        if not target.is_file() or target.stat().st_size != row['size'] or digest(target) != row['sha256']:
            shutil.copyfile(source / 'repo' / name, target)
    shutil.copyfile(source / 'repository.asc', output / 'repository.asc')
    (output / 'manifest.json').write_bytes(raw)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--selection', required=True)
    parser.add_argument('--freeze', action='store_true')
    parser.add_argument('--output')
    parser.add_argument('--release', action='store_true')
    args = parser.parse_args()
    if args.freeze:
        freeze(inside(args.selection))
    else:
        prepare(inside(args.selection), inside(args.output), args.release)
