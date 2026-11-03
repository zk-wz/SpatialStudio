#!/usr/bin/env python3
"""从公开制品清单恢复本地HTTPS文件目录和签名目录，不部署远程服务。"""
import argparse
import copy
import fcntl
import importlib.util
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.request
from urllib.parse import quote, urlsplit

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/scripts'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
sys.path.insert(0, str(ROOT / 'AppCenterServer/server'))
from lib.environment_identity import environment_identity
from lib.artifact import validate as validate_artifact, download as download_artifact, split as split_artifact
from recipes import inside, digest, client_documents
from build_bundle import verify
from service import load_release
from client_source import validate_client_source, validate_bundle_source
from local_setup import signing_key, local_config

DEFAULT_MANIFEST = 'AppCenterServer/bootstrap/gitcode-app.json'
NAME = re.compile(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}')
FIELDS = ('runtimeId', 'architecture', 'rootfsVersion', 'environmentVersion',
          'repositorySha256', 'repositorySignatureSha256')


def https_url(url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password or parsed.fragment:
        raise ValueError('下载地址必须为不含凭据的HTTPS直链')
    return url


class HTTPSRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        https_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def load_manifest(path):
    body = json.loads(path.read_text())
    if body['schemaVersion'] != 1 or not 1 <= len(body['bundles']) <= 32:
        raise ValueError('制品清单格式不兼容')
    if body['catalog'].get('schemaVersion') not in (5, 6):
        raise ValueError('恢复清单须使用环境版本协议schema v5，请更新默认公开清单')
    names, packages = set(), set()
    for row in body['bundles']:
        name = row['filename']
        if not NAME.fullmatch(name) or '..' in name or not name.endswith('.tar.gz') or name in names:
            raise ValueError('制品文件名非法或重复')
        if row['packageName'] in packages or type(row['size']) is not int or not 1 <= row['size'] <= 4 * 1024**3:
            raise ValueError('制品身份或大小非法')
        if not re.fullmatch(r'[a-f0-9]{64}', row['sha256']):
            raise ValueError('制品hash非法')
        if 'parts' in row: validate_artifact(row)
        else: https_url(row['url'])
        names.add(name); packages.add(row['packageName'])
    if packages != {r['packageName'] for r in body['catalog']['apps']}:
        raise ValueError('制品与应用集合不一致')
    return body


def intact(path, row):
    if path.is_symlink():
        raise ValueError('制品路径不得为符号链接')
    return path.is_file() and path.stat().st_size == row['size'] and digest(path) == row['sha256']


def download(row, target, offline=False, opener=None):
    """保持部分下载，校验全部卷及整体后才发布缓存。"""
    if 'parts' in row:
        download_artifact(row,target,offline)
        return True
    if intact(target, row):
        return False
    if target.exists():
        raise ValueError('已完成缓存损坏，请核对后移除该缓存文件：' + target.name)
    if offline:
        raise ValueError('离线缓存缺少制品：' + target.name)
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(target.name + '.part')
    if part.is_symlink():
        raise ValueError('下载暂存路径不得为符号链接')
    if part.exists() and part.stat().st_size >= row['size']:
        if intact(part, row):
            part.replace(target); return False
        part.unlink()
    offset = part.stat().st_size if part.exists() else 0
    request = urllib.request.Request(https_url(row['url']), headers={
        'User-Agent': 'SpatialStudio-Dev-Bootstrap', 'Accept-Encoding': 'identity',
        **({'Range': f'bytes={offset}-'} if offset else {})})
    opener = opener or urllib.request.build_opener(HTTPSRedirect())
    with opener.open(request, timeout=60) as response:
        if response.status == 206:
            match = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', response.headers.get('Content-Range', ''))
            if not match or tuple(map(int, match.groups())) != (offset, row['size'] - 1, row['size']):
                raise ValueError('下载续传范围与锁定大小不一致')
        elif response.status == 200:
            offset = 0
        else:
            raise ValueError('下载HTTP状态不支持')
        if response.headers.get('Content-Encoding', 'identity') != 'identity':
            raise ValueError('下载服务不得转换压缩编码')
        length = response.headers.get('Content-Length')
        if length is not None and int(length) != row['size'] - offset:
            raise ValueError('下载长度与锁定大小不一致')
        total, last_report = offset, time.monotonic()
        with part.open('ab' if offset else 'wb') as stream:
            while block := response.read(1024 * 1024):
                total += len(block)
                if total > row['size']:
                    raise ValueError('下载内容超过锁定大小')
                stream.write(block)
                if time.monotonic() - last_report >= 20:
                    print(f'  {target.name}: {total}/{row["size"]} 字节', flush=True)
                    last_report = time.monotonic()
    if not intact(part, row):
        if part.stat().st_size == row['size']: part.unlink()
        raise ValueError('下载不完整或SHA-256不匹配：' + target.name)
    part.replace(target)
    return True


def verify_bundle(path, row, template, registry, *, downloaded=True):
    with tarfile.open(path, 'r:gz') as archive:
        first = archive.next()
        if first is None or first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
            raise ValueError('缺少有界合集清单')
        manifest = json.loads(archive.extractfile(first).read())
    validate_bundle_source(manifest, row, template, registry)
    verify(path, manifest, downloaded=downloaded)



def local_catalog(body, release_id, origin, now=None):
    now = int(time.time()) if now is None else now
    catalog = copy.deepcopy(body['catalog'])
    catalog.update(releaseId=release_id, sequence=now, generatedAt=now, expiresAt=now + 30 * 86400)
    catalog['files']=[]
    for source in body['bundles']:
        row=dict(source)
        if 'parts' in row:
            row['parts']=[dict(part,urls=[https_url(origin.rstrip('/')+'/files/'+release_id+'/'+quote(part['fileName'],safe=''))]) for part in row['parts']]
            row.pop('url',None)
        else: row['url']=https_url(origin.rstrip('/')+'/files/'+release_id+'/'+quote(row['filename'],safe=''))
        catalog['files'].append(row)
    if any('parts' in row for row in catalog['files']):
        catalog['schemaVersion']=6
        for row in catalog['files']:
            if 'parts' not in row:
                row['parts']=[dict(index=1,offset=0,fileName=row['filename'],size=row['size'],sha256=row['sha256'],urls=[row.pop('url')])]

    return catalog


def publish_catalog(catalog, folder, key, public):
    if folder.exists():
        existing, _ = load_release(folder, public)
        immutable = ('apps', 'files', 'schemaVersion', 'channel', 'minimumApkVersion') + FIELDS
        if any(existing[k] != catalog[k] for k in immutable):
            raise ValueError('既有签名发布不匹配，请使用新的release_id，不覆盖旧发布')
        if existing['expiresAt'] <= int(time.time()):
            raise ValueError('既有目录已过期，请配置新的release_id后重新生成')
        return False
    staging = folder.with_name('.' + folder.name + '.bootstrap')
    if staging.exists(): raise ValueError('存在未完成目录暂存，请核查：' + staging.name)
    spec = importlib.util.spec_from_file_location('bootstrap_publish', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = importlib.util.module_from_spec(spec); spec.loader.exec_module(publisher)
    try:
        publisher.sign(catalog, staging, key, 'catalog')
        sha = digest(staging / 'catalog.json')
        by_package = {r['packageName']: r for r in catalog['files']}
        for app in catalog['apps']:
            response = dict(schemaVersion=catalog["schemaVersion"], releaseId=folder.name, catalogSha256=sha,
                            appId=app['appId'], **by_package[app['packageName']])
            publisher.sign(response, staging / 'applications' / app['appId'] / app['version'], key, 'install')
        # Validate the staging bytes under their final immutable identity.
        folder.parent.mkdir(parents=True, exist_ok=True)
        staging.rename(folder)
        load_release(folder, public)
    except BaseException:
        if staging.exists(): shutil.rmtree(staging)
        if folder.exists(): shutil.rmtree(folder)
        raise
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--manifest', default=DEFAULT_MANIFEST)
    parser.add_argument('--offline', action='store_true', help='只使用已下载或显式复用的完整缓存')
    parser.add_argument('--reuse-dir', help='可选项目内现有完整合集目录，验hash后复用')
    parser.add_argument('--list', action='store_true', help='列出公开清单中的包名、版本和大小，不下载、不要求本机配置')
    targets = parser.add_mutually_exclusive_group()
    targets.add_argument('--package', action='append', default=[], help='仅下载指定包名或appId；可重复，名称见--list')
    targets.add_argument('--all', action='store_true', help='显式下载清单中全部安装包')
    args = parser.parse_args()
    body = load_manifest(inside(args.manifest))
    if args.list or not (args.package or args.all):
        for row in body['bundles']:
            print(f"{row['packageName']}\t{row['version']}\t{row['size']}\t{row['filename']}")
        print('selection=' + body['selection'])
        print('下载请指定 --package <名称>（可重复）或 --all；服务启动不需要预先下载。')
        return
    aliases = {a['appId']: a['packageName'] for a in body['catalog']['apps']}
    aliases.update({r['packageName']: r['packageName'] for r in body['bundles']})
    unknown = set(args.package) - set(aliases)
    if unknown:
        raise ValueError('清单不包含指定包：' + ', '.join(sorted(unknown)))
    requested = {aliases[name] for name in args.package}
    cfg = local_config(create=True)
    for field in ('appcenter.data_dir', 'appcenter_files.data_dir', 'appcenter.catalog_public_key',
                  'appcenter_build.catalog_signing_key', 'appcenter_files.tls_certificate', 'appcenter_files.tls_private_key'):
        if not cfg.path_value(field).is_relative_to(ROOT):
            raise ValueError('本地供给输出必须位于项目内：' + field)
    for field in ('appcenter.data_dir', 'appcenter_files.data_dir', 'appcenter_build.catalog_signing_key',
                  'appcenter_files.tls_certificate', 'appcenter_files.tls_private_key'):
        if subprocess.run(['git', 'check-ignore', '-q', str(cfg.path_value(field).relative_to(ROOT))], cwd=ROOT).returncode:
            raise ValueError('生成目录、制品与密钥必须位于Git忽略路径：' + field)
    registry = client_documents(inside(body['selection']))[0]
    validate_client_source(body['catalog'], registry, environment_identity(ROOT))
    if cfg.get('appcenter.repository_fingerprint') != body['repositoryFingerprint'] or digest(cfg.path_value('appcenter.repository_public_key')) != body['repositoryPublicKeySha256']:
        raise ValueError('包签名公开信任与制品清单不匹配')
    release_id = cfg.get('appcenter.release_id')
    target = cfg.path_value('appcenter_files.data_dir') / release_id
    metadata = cfg.path_value('appcenter.data_dir') / 'releases' / release_id
    cache = ROOT / 'downloads/appcenter/bootstrap-cache'
    lockfile = ROOT / 'tmp/appcenter-bootstrap.lock'
    lockfile.parent.mkdir(exist_ok=True)
    with lockfile.open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        target.mkdir(parents=True, exist_ok=True)
        if target.is_symlink() or {p.name for p in target.iterdir()} - ({r['filename'] for r in body['bundles']} | {p['fileName'] for r in body['bundles'] for p in r.get('parts',[])}):
            raise ValueError('公开目录存在符号链接或非清单制品')
        key, public = cfg.path_value('appcenter_build.catalog_signing_key'), cfg.path_value('appcenter.catalog_public_key')
        signing_key(key, public)
        selected = [r for r in body['bundles'] if args.all or r['packageName'] in requested]
        for index, row in enumerate(selected, 1):
            dest = target / row['filename']
            print(f'[{index}/{len(selected)}] {row["filename"]}', flush=True)
            if not intact(dest, row):
                if dest.exists(): raise ValueError('既有公开制品损坏，拒绝覆盖')
                source = cache / row['sha256'] / row['filename']
                if args.reuse_dir and not source.exists():
                    candidate = inside(args.reuse_dir) / row['filename']
                    if intact(candidate, row):
                        source.parent.mkdir(parents=True, exist_ok=True)
                        shutil.copyfile(candidate, source)
                download(row, source, args.offline)
                verify_bundle(source, row, body['catalog'], registry)
                part = dest.with_name('.' + dest.name + '.bootstrap')
                if part.exists(): raise ValueError('存在制品发布暂存，请核查后清理')
                shutil.copyfile(source, part); part.replace(dest)
            else:
                verify_bundle(dest, row, body['catalog'], registry)
        for row in body['bundles']:
            if not (target / row['filename']).is_file():
                print('WARNING: 缺少安装包：' + row['packageName'] + '；可使用 --package ' + row['packageName'] + ' 补充下载', flush=True)
        for row in selected:
            if 'parts' in row:
                source=target/row['filename']
                with source.open('rb') as stream:
                    for volume in row['parts']:
                        part=target/volume['fileName']
                        if part == source: continue
                        temporary=part.with_name(part.name+'.assembling')
                        with temporary.open('wb') as sink:
                            remaining=volume['size']
                            while remaining:
                                block=stream.read(min(1024*1024,remaining))
                                if not block: raise ValueError('Local volume source truncated')
                                sink.write(block); remaining-=len(block)
                        if digest(temporary)!=volume['sha256']: raise ValueError('Local volume mismatch')
                        temporary.replace(part)
        catalog = local_catalog(body, release_id, cfg.get('appcenter_files.device_base_url'))
        created = publish_catalog(catalog, metadata, key, public)
        subprocess.run([sys.executable, str(ROOT / 'AppCenterServer/scripts/init-local-files.py')], check=True)
        print(json.dumps(dict(result='ok', releaseId=release_id, bundles=len(selected),
                              applications=len(catalog['apps']), selection=body['selection'],
                              catalogCreated=created, totalBytes=sum(r['size'] for r in selected))), flush=True)
        print('所选安装包已就绪；运行中的服务自动识别新增目录与安装包，无需重启。客户端仍按所需版本及签名校验。')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        raise SystemExit('本地应用中心准备失败：' + str(error))
