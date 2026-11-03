#!/usr/bin/env python3
"""从验签的包快照按当前环境数据库重新求解并发布完整合集；不安装或运行应用。"""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'AppCenterServer/apps/tools')]
from lib.project_config import load_config
from lib.environment_identity import environment_identity
from recipes import inside, selection, client_documents, write
from build_bundle import baseline_names, build
from build_app import package_identity


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', required=True, help='项目内已签包快照目录，必须含repo和完整包元数据')
    parser.add_argument('--source-public-key', required=True, help='验证来源快照的原始目录公钥')
    parser.add_argument('--selection', required=True)
    parser.add_argument('--release-id', required=True)
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', args.release_id):
        raise ValueError('发布ID无效')
    config = load_config()
    destinations = [config.path_value('appcenter.data_dir') / 'releases' / args.release_id,
                    config.path_value('appcenter_files.data_dir') / args.release_id,
                    ROOT / 'downloads/appcenter/snapshots/releases' / (args.release_id + '-inputs')]
    if any(path.exists() for path in destinations):
        raise ValueError('发布目录或输入快照已存在，请使用新release ID')
    source = inside(args.source)
    spec = importlib.util.spec_from_file_location('supply_publish', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(publisher)
    catalog = publisher.verify_signed_source(source, inside(args.source_public_key))
    if catalog['architecture'] != 'aarch64' or catalog['runtimeId'] != 'arch-arm-20260815-overlay-v1':
        raise ValueError('包快照的架构或runtime不受支持')
    registry = client_documents(inside(args.selection))[0]
    expected = {row['packageName']: row['version'] for row in registry['apps']}
    packages = {row['name']: row for row in catalog['packages']}
    if any(name not in packages or packages[name]['version'] != version for name, version in expected.items()):
        raise ValueError('来源快照不含所选应用的精确版本；请先构造匹配包快照')
    for row in catalog['files']:
        name = row['filename']
        if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', name) or '..' in name:
            raise ValueError('包快照文件名无效')
        path = source / 'repo' / name
        if path.is_symlink() or not path.is_file():
            raise ValueError('包快照成员缺失或为链接')
    keydir = config.path_value('appcenter_build.gnupg_home')
    for index, row in enumerate(catalog['packages'], 1):
        path = source / 'repo' / row['filename']
        package_identity(path, row['name'], row['version'])
        verified = False
        for ring in (keydir, ROOT / 'tools/arch-host/etc/pacman.d/gnupg'):
            if not ring.is_dir():
                continue
            result = subprocess.run(['gpg', '--homedir', str(ring), '--batch', '--verify', str(path) + '.sig', str(path)],
                                    stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            if result.returncode == 0:
                verified = True
                break
        if not verified:
            raise ValueError('软件包签名未通过项目或官方信任验证：' + path.name)
        if index % 50 == 0:
            print(f'已核对包身份与签名 {index}/{len(packages)}', flush=True)
    subprocess.run(['gpg', '--homedir', str(keydir), '--batch', '--verify',
                    str(source / 'repo/spatial.db.sig'), str(source / 'repo/spatial.db')],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    catalog = {k: v for k, v in catalog.items() if k not in ('rootfsAssetSha256', 'overlayAssetSha256')}
    catalog.update(environment_identity(ROOT))
    catalog['apps'] = [dict({field: row[field] for field in
                            ('appId', 'desktopId', 'packageName', 'version', 'launchProfileId')},
                           validationStatus='candidate') for row in registry['apps']]
    catalog['releaseId'] = args.release_id + '-inputs'
    baseline = baseline_names()
    receipts = []
    picks = [row for row in selection(inside(args.selection))[1] if row[1]['client']]
    for index, (directory, app, lock, _) in enumerate(picks, 1):
        print(f'[{index}] 按当前环境构造 {app["id"]}', flush=True)
        receipts.append(build(directory, app, lock, source, catalog, config, baseline))
    metadata = config.path_value('appcenter.data_dir') / 'releases' / args.release_id
    storage = config.path_value('appcenter_files.data_dir') / args.release_id
    result = publisher.publish(catalog, source / 'repo', config.path_value('appcenter_build.catalog_signing_key'),
                               metadata, storage, config.get('appcenter_files.device_base_url') + '/files/' + args.release_id,
                               bundles=receipts)
    snapshot = ROOT / 'downloads/appcenter/snapshots/releases' / catalog['releaseId']
    if snapshot.exists():
        raise ValueError('新输入快照已存在，拒绝覆盖')
    snapshot.mkdir(parents=True)
    (snapshot / 'repo').mkdir()
    for row in catalog['files']:
        os.link(source / 'repo' / row['filename'], snapshot / 'repo' / row['filename'])
    write(snapshot / 'catalog.json', catalog)
    subprocess.run(['openssl', 'dgst', '-sha256', '-sign',
                    str(config.path_value('appcenter_build.catalog_signing_key')),
                    '-out', str(snapshot / 'catalog.sig'), str(snapshot / 'catalog.json')], check=True)
    print(json.dumps(dict(result='ok', releaseId=args.release_id, bundles=len(result['files']),
                          **environment_identity(ROOT)), ensure_ascii=False), flush=True)


if __name__ == '__main__':
    main()
