#!/usr/bin/env python3
"""签署应用版本直链与依赖元信息，发布单应用完整依赖压缩包；不上传或代理包。"""
import argparse
import copy
import hashlib
import json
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
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')


def digest(path):
    with path.open('rb') as stream: return hashlib.file_digest(stream, 'sha256').hexdigest()


def verify_signed_source(folder, public):
    pem = subprocess.run(['openssl', 'pkey', '-pubin', '-inform', 'DER', '-in', str(public), '-outform', 'PEM'],
                         check=True, capture_output=True).stdout
    subprocess.run(['openssl', 'dgst', '-sha256', '-verify', '/dev/stdin', '-signature', str(folder / 'catalog.sig'),
                    str(folder / 'catalog.json')], input=pem, check=True, capture_output=True)
    return json.loads((folder / 'catalog.json').read_bytes())


def safe_url(value):
    p = urlsplit(value)
    if p.scheme != 'https' or not p.hostname or p.username or p.password or p.fragment or len(value) > 4096:
        raise ValueError('下载直链必须为 HTTPS，不能携带账号或fragment')
    return value


def sign(body, folder, key, stem):
    folder.mkdir(parents=True, exist_ok=True)
    target = folder / (stem + '.json')
    target.write_bytes(json.dumps(body, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode())
    subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(key), '-out', str(folder / (stem + '.sig')), str(target)], check=True)
    return target


def publish(catalog, repo, key, release, storage, base_url, links=None, bundles=None):
    """签署单应用合集链接；文件宿主只保存tar.gz，不公开内部包或数据库。"""
    from lib.environment_identity import environment_identity, require_environment
    require_environment(catalog, environment_identity(ROOT))
    safe_url(base_url)
    if key.stat().st_mode & 0o077: raise ValueError('签名私钥必须为0600')
    if release.exists() or storage.exists(): raise ValueError('不可变目录或制品已存在，必须使用新release ID')
    if not bundles: raise ValueError('必须提供各应用完整依赖合集')
    draft = {k: copy.deepcopy(v) for k, v in catalog.items() if k not in ('files', 'packages', 'artifact')}
    draft['files'] = []
    sources = {}
    by_package = {}
    db = {f['filename']: f for f in catalog['files']}
    draft['repositorySha256'] = db['spatial.db']['sha256']
    draft['repositorySignatureSha256'] = db['spatial.db.sig']['sha256']
    for receipt in bundles:
        require_environment(receipt, environment_identity(ROOT))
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
        validate_artifact(transport)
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
        catalog_path = sign(draft, metadata_part, key, 'catalog')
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
            sign(response, metadata_part / 'applications' / app_id / version, key, 'install')
        storage_part.rename(storage)
        metadata_part.rename(release)
        return draft
    except BaseException:
        for path in (metadata_part, storage_part):
            if path.exists(): shutil.rmtree(path)
        raise


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--selection', required=True, help='匹配客户端版本清单')
    p.add_argument('--from-release', required=True, help='仓库内的已验签冻结快照')
    p.add_argument('--signing-key', required=True)
    p.add_argument('--links', help='仓库内逐合集GitCode HTTPS直链JSON；不自动上传')
    args = p.parse_args()
    cfg = load_config()
    source, key = [(ROOT / path).resolve() for path in (args.from_release, args.signing_key)]
    if not source.is_relative_to(ROOT) or not key.is_relative_to(ROOT): raise ValueError('输入必须位于仓库内')
    links = None
    if args.links:
        path = (ROOT / args.links).resolve()
        if not path.is_relative_to(ROOT): raise ValueError('直链映射必须在仓库内')
        links = json.loads(path.read_text())
    catalog = verify_signed_source(source, cfg.path_value('appcenter.catalog_public_key'))
    release = cfg.path_value('appcenter.data_dir') / 'releases' / cfg.get('appcenter.release_id')
    storage = cfg.path_value('appcenter_files.data_dir') / release.name
    sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
    from recipes import selection
    from build_bundle import build, baseline_names
    baseline = baseline_names()
    bundles = [build(d, a, l, source, catalog, cfg, baseline) for d, a, l, _ in selection(ROOT / args.selection)[1]]
    result = publish(catalog, source / 'repo', key, release, storage,
                     cfg.get('appcenter_files.device_base_url') + '/files/' + release.name, links, bundles)
    print(json.dumps(dict(releaseId=release.name, packageFiles=len(result['files']), applications=len(result['apps']),
                          metadataBytes=(release / 'catalog.json').stat().st_size)))


if __name__ == '__main__': main()
