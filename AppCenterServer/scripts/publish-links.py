#!/usr/bin/env python3
"""离线构建完整依赖 ZIP，签署仅含直链的目录；不上传、代理或重编译应用。"""
import argparse
import copy
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import time
from urllib.parse import urlsplit
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config


def digest(path):
    with path.open('rb') as stream: return hashlib.file_digest(stream, 'sha256').hexdigest()


def verify_signed_source(folder, public):
    pem = subprocess.run(['openssl', 'pkey', '-pubin', '-inform', 'DER', '-in', str(public), '-outform', 'PEM'],
                         check=True, capture_output=True).stdout
    subprocess.run(['openssl', 'dgst', '-sha256', '-verify', '/dev/stdin', '-signature', str(folder / 'catalog.sig'),
                    str(folder / 'catalog.json')], input=pem, check=True, capture_output=True)
    return json.loads((folder / 'catalog.json').read_bytes())


def publish(catalog, repo, key, release, artifact, url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password or parsed.fragment or len(url) > 4096:
        raise ValueError('下载直链必须为 HTTPS；不能携带账号或 fragment')
    if key.stat().st_mode & 0o077: raise ValueError('签名私钥必须为0600')
    if release.exists() or artifact.exists(): raise ValueError('不可变目录或制品已存在，必须使用新release ID')
    artifact.parent.mkdir(parents=True, exist_ok=True)
    part = artifact.with_suffix('.zip.part')
    if part.exists(): raise ValueError('发现旧制品part，先核查失败状态')
    names = set()
    try:
        with zipfile.ZipFile(part, 'w', compression=zipfile.ZIP_STORED, allowZip64=True) as output:
            for entry in catalog['files']:
                name = entry['filename']
                if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', name) or '..' in name or name in names:
                    raise ValueError('制品成员名非法/重复')
                names.add(name)
                source = repo / name
                if source.is_symlink() or not source.is_file(): raise ValueError('包文件必须为普通文件')
                info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                info.external_attr = 0o100600 << 16
                checksum, size = hashlib.sha256(), 0
                with source.open('rb') as stream, output.open(info, 'w', force_zip64=True) as target:
                    while chunk := stream.read(256 * 1024):
                        checksum.update(chunk)
                        size += len(chunk)
                        target.write(chunk)
                if size != entry['size'] or checksum.hexdigest() != entry['sha256']:
                    raise ValueError('已签来源的文件发生变化，停止发布')
        part.rename(artifact)
        draft = copy.deepcopy(catalog)
        now = int(time.time())
        draft.update(schemaVersion=2, releaseId=release.name, sequence=max(now, catalog['sequence'] + 1),
                     generatedAt=now, expiresAt=now + 30 * 86400,
                     artifact=dict(url=url, format='zip', size=artifact.stat().st_size, sha256=digest(artifact)))
        staging = release.parent / ('.' + release.name + '.staging')
        staging.mkdir(parents=True)
        body = staging / 'catalog.json'
        body.write_bytes(json.dumps(draft, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode())
        subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(key), '-out', str(staging / 'catalog.sig'), str(body)], check=True)
        staging.rename(release)
        return draft
    except BaseException:
        if part.exists(): part.unlink()
        raise


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--from-release', required=True, help='已经验签的旧快照，位于仓库内')
    p.add_argument('--signing-key', required=True)
    p.add_argument('--download-url', help='完整HTTPS直链；省略时用配置中的本地HTTPS文件服务')
    args = p.parse_args()
    cfg = load_config()
    source = (ROOT / args.from_release).resolve()
    key = (ROOT / args.signing_key).resolve()
    if not source.is_relative_to(ROOT) or not key.is_relative_to(ROOT): raise ValueError('输入必须位于仓库内')
    catalog = verify_signed_source(source, cfg.path_value('appcenter.catalog_public_key'))
    release = cfg.path_value('appcenter.data_dir') / 'releases' / cfg.get('appcenter.release_id')
    artifact = cfg.path_value('appcenter_files.data_dir') / (release.name + '.zip')
    url = args.download_url or cfg.get('appcenter_files.device_base_url') + '/files/' + artifact.name
    result = publish(catalog, source / 'repo', key, release, artifact, url)
    print(json.dumps(dict(releaseId=release.name, artifactBytes=result['artifact']['size'],
                          artifactSha256=result['artifact']['sha256'], metadataBytes=(release / 'catalog.json').stat().st_size)))


if __name__ == '__main__': main()
