#!/usr/bin/env python3
"""发布应用版本直链、下载摘要与完整依赖压缩包；不签名、不上传或代理包。"""
import argparse
import copy
from contextlib import nullcontext
import hashlib
import json
import os
import tempfile
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
from urllib.parse import quote, urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config
from lib.app_download import describe, require_hashes
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')


def digest(path):
    with path.open('rb') as stream: return hashlib.file_digest(stream, 'sha256').hexdigest()


def read_source(folder, public=None):
    body = json.loads((folder / 'catalog.json').read_bytes())
    if 'files' in body:
        body['files'] = [row for row in body['files'] if not row['filename'].endswith('.sig')]
    return body


def safe_url(value):
    p = urlsplit(value)
    if p.scheme != 'https' or not p.hostname or p.username or p.password or p.fragment or len(value) > 4096:
        raise ValueError('下载直链必须为 HTTPS，不能携带账号或fragment')
    return value


def write_metadata(body, folder, key, stem):
    folder.mkdir(parents=True, exist_ok=True)
    target = folder / (stem + '.json')
    target.write_bytes(json.dumps(body, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode())
    return target


def publish(catalog, repo, key, release, storage, base_url, links=None, bundles=None):
    """发布单应用合集链接和摘要；文件宿主不公开内部包或数据库。"""
    safe_url(base_url)
    if release.exists() or storage.exists(): raise ValueError('不可变目录或制品已存在，必须使用新release ID')
    if not bundles: raise ValueError('必须提供各应用完整依赖合集')
    draft = {k: copy.deepcopy(v) for k, v in catalog.items() if k not in ('files', 'packages', 'artifact')}
    draft['files'] = []
    sources = {}
    by_package = {}
    db = {f['filename']: f for f in catalog['files']}
    draft['repositorySha256'] = db['spatial.db']['sha256']
    draft['repositorySignatureSha256'] = ''
    for receipt in bundles:
        name = receipt['filename']
        if not NAME.fullmatch(name) or '..' in name or not name.endswith('.tar.gz') or name in sources:
            raise ValueError('合集文件名非法/重复')
        source = ROOT / receipt['path']
        if not source.resolve().is_relative_to(ROOT) or source.is_symlink() or not source.is_file():
            raise ValueError('合集内容发生变化')
        identity = receipt['packageName']
        if identity in by_package: raise ValueError('应用合集身份重复')
        by_package[identity] = receipt
        sources[name] = source
        from lib.artifact import split as split_artifact, validate as validate_artifact, materialize
        value=links[name] if links is not None else None
        if isinstance(value,dict):
            transport=dict(filename=name,size=source.stat().st_size,sha256=digest(source),parts=copy.deepcopy(value['parts']))
            validate_artifact(transport)
            materialize(transport,source,source.parent/'volumes')
            actual=describe(transport,[source.parent/'volumes'/part['fileName'] for part in transport['parts']])
            for old, computed in zip(transport['parts'],actual['parts']):
                if old.get('sha256') and old['sha256'] != computed['sha256']:
                    raise ValueError('直链分卷摘要与待发布文件不一致')
            transport=actual
        else:
            transport=split_artifact(source,source.parent if source.stat().st_size<=1_900_000_000 else source.parent/'volumes')
            for part in transport['parts']:
                if value is not None:
                    if len(transport['parts'])!=1: raise ValueError('分卷成品需要完整直链清单')
                    part['urls']=[safe_url(value)]
                else: part['urls']=[safe_url(base_url.rstrip('/')+'/'+quote(part['fileName'],safe=''))]
        for part in transport['parts']:
            volume=source.parent/'volumes'/part['fileName'] if isinstance(value,dict) or part['fileName']!=name else source
            sources[part['fileName']]=volume
        require_hashes(transport)
        draft['files'].append(dict(packageName=identity,version=receipt['version'],filename=name,
            size=transport['size'],sha256=transport['sha256'],parts=transport['parts']))
    if links is not None and set(links) != {row['filename'] for row in draft['files']}: raise ValueError('直链映射不完整或含未知合集')
    now = int(time.time())
    draft.update(schemaVersion=6, releaseId=release.name, sequence=max(now, catalog['sequence'] + 1),
                 generatedAt=now, expiresAt=now + 30 * 86400)
    if not 1 <= len(draft['apps']) <= 32: raise ValueError('应用集合超限')
    if {a['packageName'] for a in draft['apps']} != set(by_package): raise ValueError('合集与应用集合不匹配')
    for app in draft['apps']: app.pop('name', None)
    metadata_part = release.parent / ('.' + release.name + '.staging')
    storage_part = storage.parent / ('.' + storage.name + '.staging')
    if metadata_part.exists() or storage_part.exists(): raise ValueError('发现未完成发布，先核查')
    try:
        storage_part.mkdir(parents=True)
        for name, source in sources.items(): shutil.copyfile(source, storage_part / name)
        catalog_path = write_metadata(draft, metadata_part, key, 'catalog')
        catalog_hash = digest(catalog_path)
        identities = set()
        for app in draft['apps']:
            app_id, version = app['appId'], app['version']
            if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,127}', app_id) or not NAME.fullmatch(version) or '..' in version or app_id in identities:
                raise ValueError('应用身份/版本非法或重复')
            identities.add(app_id)
            if by_package[app['packageName']]['version'] != version: raise ValueError('应用与合集版本不一致')
            row = next(f for f in draft['files'] if f['packageName'] == app['packageName'])
            response = dict(schemaVersion=6, releaseId=release.name, catalogSha256=catalog_hash,
                            appId=app_id, **row)
            write_metadata(response, metadata_part / 'applications' / app_id / version, key, 'install')
        storage_part.rename(storage)
        metadata_part.rename(release)
        return draft
    except BaseException:
        for path in (metadata_part, storage_part):
            if path.exists(): shutil.rmtree(path)
        raise


def package_snapshot(source, catalog, selection_path, cfg, folder):
    """选定应用按真实仓库重做共享入口审查，不修改原始快照。"""
    from desktop_policy import audit_desktops, build_policy, require_immutable_policy, require_published_policy_revision
    from environment_baseline import final_archives
    from recipes import client_documents, supply_audit_registry, validate_entry_versions
    registry = client_documents(selection_path)[0]
    policy = registry['entryPolicy']
    current = next(row for row in catalog['packages'] if row['name'] == policy['packageName'])
    packages = [row for row in catalog['packages'] if row is not current]
    validate_entry_versions(selection_path, packages)
    repo = folder / 'repo'
    repo.mkdir()
    original = source / 'repo'
    audit = audit_desktops(supply_audit_registry(selection_path, package_names={p['name'] for p in packages}),
                           list(final_archives()) + [original / p['filename'] for p in packages],
                           ROOT / 'SpatialStudio/app/src/main/res')
    package = build_policy(registry, repo, audit)
    require_published_policy_revision(package, cfg.path_value('appcenter.data_dir') / 'releases')
    if current['version'] == policy['version']:
        require_immutable_policy(package, original / current['filename'])
        return source
    catalog['files'] = [f for f in catalog['files'] if f['filename'] not in ('spatial.db', current['filename'])]
    for row in catalog['files']:
        os.link(original / row['filename'], repo / row['filename'])
    shutil.copyfile(original / 'spatial.db', repo / 'spatial.db.tar.gz')
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/apps/tools/update-bundle-db.sh',
                    str(repo.relative_to(ROOT)), package.name], check=True)
    current.update(version=policy['version'], filename=package.name, source='project:' + str(selection_path.relative_to(ROOT)))
    for path in (package, repo / 'spatial.db'):
        catalog['files'].append(dict(filename=path.name, size=path.stat().st_size, sha256=digest(path)))
    print(f'完整桌面入口审查通过，共 {len(audit)} 项', flush=True)
    return folder


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--selection', required=True, help='匹配客户端版本清单')
    p.add_argument('--from-release', required=True, help='仓库内的冻结快照')
    p.add_argument('--package', action='append', help='可重复指定应用包，共用一次入口审查和同一数据库')
    p.add_argument('--release-id', help='独立发布目录，默认使用当前本地配置')
    p.add_argument('--signing-key', help=argparse.SUPPRESS)
    p.add_argument('--links', help='仓库内逐合集GitCode HTTPS直链JSON；不自动上传')
    args = p.parse_args()
    cfg = load_config()
    source, key = (ROOT / args.from_release).resolve(), None
    if not source.is_relative_to(ROOT): raise ValueError('输入必须位于仓库内')
    links = None
    if args.links:
        path = (ROOT / args.links).resolve()
        if not path.is_relative_to(ROOT): raise ValueError('直链映射必须在仓库内')
        links = json.loads(path.read_text())
    catalog = read_source(source, None)
    sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
    from recipes import identifier, selection
    release_id = identifier(args.release_id or cfg.get('appcenter.release_id'), r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}')
    release = cfg.path_value('appcenter.data_dir') / 'releases' / release_id
    storage = cfg.path_value('appcenter_files.data_dir') / release.name
    from build_bundle import build, baseline_names
    selection_path = ROOT / args.selection
    picks = selection(selection_path)[1]
    staging = tempfile.TemporaryDirectory(dir=source.parent) if args.package else nullcontext()
    with staging as scratch:
        if args.package:
            picks = [row for row in picks if row[1]['packageName'] in args.package]
            catalog['apps'] = [a for a in catalog['apps'] if a['packageName'] in args.package]
            source = package_snapshot(source, catalog, selection_path, cfg, Path(scratch))
        baseline = baseline_names()
        bundles = [build(d, a, l, source, catalog, cfg, baseline) for d, a, l, _ in picks]
        result = publish(catalog, source / 'repo', key, release, storage,
                         cfg.get('appcenter_files.device_base_url') + '/files/' + release.name, links, bundles)
    print(json.dumps(dict(releaseId=release.name, packageFiles=len(result['files']), applications=len(result['apps']),
                          metadataBytes=(release / 'catalog.json').stat().st_size)))


if __name__ == '__main__': main()
