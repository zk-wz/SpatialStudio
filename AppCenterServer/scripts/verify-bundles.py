#!/usr/bin/env python3
"""验签当前目录，核对每个公开合集及其内部成员；不安装应用或修改制品。"""
import argparse
import json
from pathlib import Path
import sys
import tarfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/server'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
from lib.project_config import load_config
from service import load_release
from recipes import digest, identifier
from build_bundle import verify


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--release-id', help='核验指定已发布目录，供切换本机来源前检查')
    args = parser.parse_args()
    config = load_config()
    release = args.release_id or config.get('appcenter.release_id')
    identifier(release, r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}')
    catalog, _ = load_release(config.path_value('appcenter.data_dir') / 'releases' / release,
                              config.path_value('appcenter.catalog_public_key'))
    directory = config.path_value('appcenter_files.data_dir') / release
    if {p.name for p in directory.iterdir()} != {f['filename'] for f in catalog['files']}:
        raise ValueError('公开目录存在缺失或多余制品')
    rows = []
    for entry in catalog['files']:
        path = directory / entry['filename']
        if path.is_symlink() or path.stat().st_size != entry['size'] or digest(path) != entry['sha256']:
            raise ValueError('合集整体校验失败')
        with tarfile.open(path, 'r:gz') as archive:
            first = archive.next()
            if first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
                raise ValueError('合集清单缺失')
            manifest = json.loads(archive.extractfile(first).read())
        if any(manifest[field] != catalog[field] for field in ('runtimeId', 'architecture', 'rootfsAssetSha256',
                'overlayAssetSha256', 'repositorySha256', 'repositorySignatureSha256')):
            raise ValueError('合集基线或统一数据库不一致')
        if any(manifest[field] != entry[field] for field in ('packageName', 'version')):
            raise ValueError('合集应用身份不匹配')
        package = next(p for p in manifest['packages'] if p['name'] == entry['packageName'])
        if package['version'] != entry['version']: raise ValueError('合集内部主包版本不匹配')
        verify(path, manifest)
        rows.append(dict(filename=path.name, packageName=entry['packageName'], version=entry['version'],
                         size=entry['size'], sha256=entry['sha256'], packages=len(manifest['packages']), members=len(manifest['files'])))
        print(json.dumps(rows[-1], ensure_ascii=False), flush=True)
    print(json.dumps(dict(result='ok', releaseId=release, bundles=len(rows), applications=len(catalog['apps']),
                          totalBytes=sum(r['size'] for r in rows)), ensure_ascii=False), flush=True)


if __name__ == '__main__': main()
