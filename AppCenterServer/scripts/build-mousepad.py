#!/usr/bin/env python3
"""构建固定 NOTE 应用 testing 集合；使用真实基线 DB 和 pacman 完整升级求解，不安装软件。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def inside(value):
    path = (ROOT / value).resolve()
    if not path.is_relative_to(ROOT):
        raise ValueError('构建输入必须位于仓库内')
    return path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', required=True, help='实际受支持基线的 pacman local tar')
    parser.add_argument('--signing-key', required=True, help='仓库内被忽略的目录签名私钥')
    parser.add_argument('--gnupg-home', required=True, help='仓库内被忽略的 OpenPGP 签名目录')
    parser.add_argument('--with-chromium', action='store_true', help='加入 Chromium 153.0.8010.36-1 测试候选')
    parser.add_argument('--with-note-apps', action='store_true', help='加入 NOTE.md 全部 Linux GUI 候选')
    args = parser.parse_args()
    profiles = json.loads((ROOT / 'SpatialStudio/package-manager/src/main/resources/candidate-apps.json').read_text())['apps']
    selected = profiles if args.with_note_apps else [p for p in profiles if p['packageName'] == 'mousepad' or (args.with_chromium and p['packageName'] == 'chromium')]
    targets = sorted({p['packageName'] for p in selected} - {'mousepad'})
    if args.with_note_apps:
        targets += ['libreoffice-fresh-zh-cn', 'ttf-carlito', 'ttf-caladea', 'ttf-liberation']
    config = load_config()
    cfg = config.data['appcenter']
    base = ROOT / 'downloads/appcenter/snapshots'
    release = base / 'releases' / cfg['release_id']
    if release.exists():
        raise ValueError('不可变 release 已存在；请选择新 ID')
    baseline, key, gpg = map(inside, [args.baseline, args.signing_key, args.gnupg_home])
    # 私钥只读取，不复制进发布目录或 APK。
    if key.stat().st_mode & 0o077:
        raise ValueError('目录私钥权限必须为 0600')
    solve_root = ROOT / 'tmp/appcenter-first/solve-root'
    solve = solve_root / 'var/lib/pacman/local'
    # 每次从固定基线重新求解，不能混入上轮 local/sync 状态。
    if solve_root.exists():
        shutil.rmtree(solve_root)
    solve.mkdir(parents=True, exist_ok=True)
    with tarfile.open(baseline) as archive:
        for member in archive:
            name = member.name
            marker = '/var/lib/pacman/local/'
            if marker not in '/' + name:
                continue
            rel = ('/' + name).split(marker, 1)[1]
            target = solve / rel
            if not target.resolve().is_relative_to(solve.resolve()) or not (member.isfile() or member.isdir()):
                raise ValueError('非法基线 DB 成员')
            if member.isdir(): target.mkdir(parents=True, exist_ok=True)
            else:
                target.parent.mkdir(parents=True, exist_ok=True)
                with archive.extractfile(member) as source, target.open('wb') as out:
                    shutil.copyfileobj(source, out)
    if not (solve / 'ALPM_DB_VERSION').is_file(): raise ValueError('无实际 pacman 数据库版本')
    work = ROOT / 'tmp/appcenter-first'
    (work / 'pacman.conf').write_text('[options]\nArchitecture = aarch64\nSigLevel = Required DatabaseOptional\nDisableSandbox\nDisableDownloadTimeout\n' + ''.join(f'[{name}]\nServer = https://mirrors.nju.edu.cn/archlinuxarm/aarch64/$repo\n' for name in ('core','extra','alarm')))
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/scripts/snapshot-in-arch.sh'] + targets, check=True)
    rows = [line.split('|') for line in (work / 'solution.txt').read_text().splitlines() if line.count('|') == 3]
    for profile in selected:
        if not any(row[1:3] == [profile['packageName'], profile['version']] for row in rows):
            raise ValueError(f"固定候选版本漂移：{profile['packageName']} {profile['version']}；新版须重新审核")
    staging = base / 'staging' / cfg['release_id']
    if staging.exists(): raise ValueError('staging 已存在，先核查旧构建')
    repo = staging / 'repo'
    repo.mkdir(parents=True)
    packages = []
    for upstream, name, version, filename in rows:
        source = ROOT / 'downloads/appcenter/input' / filename
        if source.name != filename: raise ValueError('危险文件名')
        if not source.is_file():
            url = f'https://mirrors.nju.edu.cn/archlinuxarm/aarch64/{upstream}/{filename}'
            with urllib.request.urlopen(url, timeout=60) as response, source.open('wb') as out:
                shutil.copyfileobj(response, out)
            if source.stat().st_size > 1024*1024*1024: raise ValueError('包文件超限')
        signature = Path(str(source) + '.sig')
        if not signature.exists():
            url = f'https://mirrors.nju.edu.cn/archlinuxarm/aarch64/{upstream}/{filename}.sig'
            with urllib.request.urlopen(url, timeout=60) as response:
                data = response.read(16385)
            if not data or len(data) > 16384: raise ValueError('签名大小无效')
            signature.write_bytes(data)
        for item in (source, signature):
            if not item.is_file(): raise ValueError('缺少真实包/签名')
            os.link(item, repo / item.name)
        with tarfile.open(source) as archive:
            info = archive.extractfile('.PKGINFO').read().decode('utf-8')
        fields = {}
        for line in info.splitlines():
            if ' = ' in line:
                k, v = line.split(' = ', 1)
                fields.setdefault(k, []).append(v)
        if fields.get('pkgname') != [name] or fields.get('pkgver') != [version] or fields.get('arch') not in [['aarch64'], ['any']]:
            raise ValueError('包元信息与求解不一致')
        packages.append(dict(name=name, version=version, filename=filename, architecture=fields['arch'][0], source=f'https://mirrors.nju.edu.cn/archlinuxarm/aarch64/{upstream}/{filename}', license=fields.get('license', [])))
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/scripts/repository-in-arch.sh', str(repo.relative_to(ROOT)), str(gpg.relative_to(ROOT)), cfg['repository_fingerprint']], check=True)
    # 比对 repo-add 的实际元信息，不只信任手写的外层目录。
    expected = {pkg['name']: pkg for pkg in packages}
    found = set()
    with tarfile.open(repo / 'spatial.db.tar.gz') as database:
        for member in database:
            if not member.isfile() or not member.name.endswith('/desc'): continue
            text = database.extractfile(member).read().decode()
            fields = {}; current = None
            for line in text.splitlines():
                if line.startswith('%') and line.endswith('%'):
                    current = line; fields[current] = []
                elif line and current: fields[current].append(line)
            name = fields['%NAME%'][0]
            if name not in expected or name in found: raise ValueError('仓库 DB 包身份不一致')
            pkg = expected[name]; found.add(name)
            for field, value in [('%VERSION%',pkg['version']),('%ARCH%',pkg['architecture']),('%FILENAME%',pkg['filename']),('%SHA256SUM%',digest(repo/pkg['filename']))]:
                if fields.get(field) != [value]: raise ValueError('仓库 DB 版本/文件/hash 不一致')
            import base64
            if base64.b64decode(fields['%PGPSIG%'][0], validate=True) != (repo/(pkg['filename']+'.sig')).read_bytes():
                raise ValueError('仓库 DB 包签名不一致')
    if found != set(expected): raise ValueError('仓库 DB 不完整')
    # repo-add 的 symlink 不交给 HTTP；固定数据库字节使用常规文件名。
    shutil.copyfile(repo / 'spatial.db.tar.gz', repo / 'spatial.db.copy')
    (repo / 'spatial.db').unlink()
    (repo / 'spatial.db.copy').rename(repo / 'spatial.db')
    shutil.copyfile(repo / 'spatial.db.tar.gz.sig', repo / 'spatial.db.sig.copy')
    (repo / 'spatial.db.sig').unlink()
    (repo / 'spatial.db.sig.copy').rename(repo / 'spatial.db.sig')
    for item in list(repo.iterdir()):
        if item.name not in ('spatial.db','spatial.db.sig') and not (item.name.endswith('.pkg.tar.xz') or item.name.endswith('.pkg.tar.xz.sig')):
            item.unlink()
    files = [dict(filename=p.name, size=p.stat().st_size, sha256=digest(p)) for p in sorted(repo.iterdir())]
    rootfs = json.loads((ROOT / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json').read_text())
    overlay = json.loads((ROOT / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json').read_text())
    if rootfs['assetSha256'] != overlay['rootfsAssetSha256']: raise ValueError('APK base/overlay 不匹配')
    application_fields = ('appId', 'desktopId', 'name', 'packageName', 'version', 'launchProfileId')
    applications = [dict({field: p[field] for field in application_fields}, validationStatus='candidate') for p in selected]
    catalog = dict(schemaVersion=1, channel='testing', sequence=int(time.time()), generatedAt=int(time.time()), expiresAt=int(time.time())+30*86400, releaseId=cfg['release_id'], runtimeId='arch-arm-20260815-overlay-v1', architecture='aarch64', minimumApkVersion=1, rootfsAssetSha256=overlay['rootfsAssetSha256'], overlayAssetSha256=overlay['assetSha256'], apps=applications, files=files, packages=packages)
    body = staging / 'catalog.json'
    body.write_bytes(json.dumps(catalog, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode())
    subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(key), '-out', str(staging/'catalog.sig'), str(body)], check=True)
    release.parent.mkdir(parents=True, exist_ok=True)
    staging.rename(release)
    from importlib.util import spec_from_file_location, module_from_spec
    spec = spec_from_file_location('publish_links', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = module_from_spec(spec); spec.loader.exec_module(publisher)
    artifact = config.path_value('appcenter_files.data_dir') / (cfg['release_id'] + '.zip')
    metadata = config.path_value('appcenter.data_dir') / 'releases' / cfg['release_id']
    result = publisher.publish(catalog, release / 'repo', key, metadata, artifact,
                               config.get('appcenter_files.device_base_url') + '/files/' + artifact.name)
    print(json.dumps(dict(releaseId=cfg['release_id'], packages=len(packages), artifactBytes=result['artifact']['size'],
                          catalogSha256=digest(metadata/'catalog.json')), indent=2))

if __name__ == '__main__': main()
