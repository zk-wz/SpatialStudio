#!/usr/bin/env python3
"""从版本选择列表和生成制品构建testing完整升级快照与单应用完整依赖合集签名直链，不安装软件。"""
import argparse
import hashlib
import importlib.util
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import time
from desktop_policy import build_policy, audit_desktops, require_immutable_policy, require_published_policy_revision
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def artifact_in_signed_snapshot(receipt, catalog):
    """An unchanged package may be reused from the verified source snapshot."""
    packages = [row for row in catalog['packages']
                if row['name'] == receipt['packageName']
                and row['version'] == receipt['packageVersion']
                and row['filename'] == receipt['filename']
                and row['architecture'] == receipt['architecture']]
    if len(packages) != 1:
        return False
    files = {row['filename']: row for row in catalog['files']}
    package = files.get(receipt['filename'])
    signature = files.get(receipt['filename'] + '.sig')
    return (package is not None and signature is not None
            and package['sha256'] == receipt['sha256']
            and package['size'] == receipt['size']
            and signature['sha256'] == receipt['signatureSha256'])


def selected_package_available(rows, profile, lock):
    """Accept a signed built revision or the pinned input for a source build."""
    if profile['version'] != lock['packageVersion']:
        return False
    versions = {lock['packageVersion']}
    if lock['mode'] == 'source':
        versions.add(lock['package']['version'])
        if lock.get('repackFrom'):
            versions.add(lock['repackFrom']['version'])
    return any(row[1] == profile['packageName'] and row[2] in versions for row in rows)


def prebuilt_baseline_compatible(receipt, config, current):
    """Unmodified upstream payloads are not compiled against the input snapshot."""
    if receipt['mode'] not in ('binary', 'repository'):
        return False
    spec = importlib.util.spec_from_file_location('binary_source_history', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(publisher)
    for folder in sorted(config.path_value('appcenter_build.source_release').parent.iterdir()):
        body = folder / 'catalog.json'
        if folder.is_symlink() or not folder.is_dir() or not body.is_file() or body.is_symlink():
            continue
        if digest(body) != receipt['sourceSnapshotSha256']:
            continue
        origin = publisher.verify_signed_source(folder, config.path_value('appcenter.catalog_public_key'))
        return all(origin.get(field) == current.get(field) for field in
                   ('rootfsAssetSha256', 'overlayAssetSha256', 'runtimeId', 'architecture'))
    return False


def inside(value):
    path = (ROOT / value).resolve()
    if not path.is_relative_to(ROOT):
        raise ValueError('构建输入必须位于仓库内')
    return path


def validate_snapshot_profiles(selected, original, locks, updates=()):
    """显式更新启动身份时仍锁定应用、desktop和包身份；不改变依赖校验。"""
    pending = set(updates)
    if len(pending) != len(updates):
        raise ValueError('启动配置更新重复')
    old = {row['appId']: row for row in original['apps']}
    identity = ('appId', 'desktopId', 'packageName')
    for row in selected:
        previous = old.get(row['appId'])
        if row['appId'] in pending:
            if (previous is None or any(row[k] != previous[k] for k in identity)
                    or row['launchProfileId'] == previous['launchProfileId']):
                raise ValueError('启动配置更新须保持已冻结应用身份且改变profile')
            pending.remove(row['appId'])
        elif locks[row['packageName']]['mode'] != 'binary':
            if previous is None and (locks[row['packageName']].get('build', {}).get('newPackage')
                                     or locks[row['packageName']]['mode'] == 'repository'):
                continue
            if (previous is None or any(row[k] != previous[k] for k in identity)
                    or row['launchProfileId'] != previous['launchProfileId']):
                raise ValueError('复用快照应用/版本集合不一致')
    if pending:
        raise ValueError('启动配置更新必须匹配所选且已冻结应用')


def binary_additions(rows, picks, artifacts, original=None, updates=()):
    """追加锁定厂商包或独立源码包；升级保留冻结依赖及已发布字节。"""
    current = {row[1]: row for row in rows}
    pinned = {}
    files = {f['filename']: f for f in (original or {}).get('files', [])}
    pending_updates = set(updates)
    for directory, app, lock, _ in picks:
        if lock['mode'] != 'binary' and not (lock['mode'] == 'source' and lock.get('build', {}).get('newPackage')):
            continue
        name = app['packageName']
        receipt, _ = artifacts[name]
        if name in current:
            old = current[name]
            updated = False
            if old[2:] != [receipt['packageVersion'], receipt['filename']]:
                if (not original or name not in pending_updates or old[2] == receipt['packageVersion']
                        or old[3] == receipt['filename']):
                    raise ValueError('厂商包版本漂移，须冻结新的受支持输入或显式选择主包升级')
                current[name] = ['vendor', name, receipt['packageVersion'], receipt['filename']]
                pending_updates.remove(name)
                updated = True
            if original and any((not updated and receipt['filename'] + suffix not in files) or
                                (receipt['filename'] + suffix in files and
                                 files[receipt['filename'] + suffix]['sha256'] != receipt[field])
                                for suffix, field in [('', 'sha256'), ('.sig', 'signatureSha256')]):
                raise ValueError('不可覆盖已签厂商包或签名')
        else:
            current[name] = ['vendor', name, receipt['packageVersion'], receipt['filename']]
        for dependency in lock.get('dependencies', []):
            dep_name = dependency['name']
            expected = ['extra', dep_name, dependency['version'], dependency['filename']]
            if dep_name in current:
                if current[dep_name][1:] != expected[1:]:
                    raise ValueError('厂商依赖与冻结输入版本不同')
                if original and any(files[dependency['filename'] + suffix]['sha256'] != dependency[field]
                                    for suffix, field in [('', 'sha256'), ('.sig', 'signatureSha256')]):
                    raise ValueError('厂商依赖与已签字节不同')
            else:
                current[dep_name] = expected
            source = directory / 'workspace' / lock['version'] / 'dependencies' / dependency['filename']
            if dep_name in pinned and pinned[dep_name][0] != dependency:
                raise ValueError('不同厂商配方锁定了冲突依赖')
            pinned[dep_name] = (dependency, source)
    if pending_updates:
        raise ValueError('显式厂商升级必须匹配已冻结且版本改变的所选主包')
    return list(current.values()), pinned


def repository_additions(rows, picks, original=None):
    """追加官方包配方中锁定的依赖；拒绝改写已签快照中的版本或字节。"""
    current = {row[1]: row for row in rows}
    existing_names = ({p['name'] for p in original['packages']}
                      if original is not None and 'packages' in original else set(current))
    pinned = {}
    files = {row['filename']: row for row in (original or {}).get('files', [])}
    for directory, app, lock, _ in picks:
        if lock['mode'] != 'repository':
            continue
        additions = list(lock.get('dependencies', []))
        if original is not None and app['packageName'] not in current:
            additions.insert(0, lock['package'])
        for dependency in additions:
            name = dependency['name']
            expected = [dependency['source'].split('/')[-2], name,
                        dependency['version'], dependency['filename']]
            if name in current:
                if current[name][1:] != expected[1:]:
                    raise ValueError('仓库附加依赖与冻结输入版本不同')
                if original and name in existing_names and any(files.get(dependency['filename'] + suffix, {}).get('sha256') != dependency[field]
                                    for suffix, field in [('', 'sha256'), ('.sig', 'signatureSha256')]):
                    raise ValueError('仓库附加依赖与已签字节不同: ' + name)
            if name in pinned and pinned[name][0] != dependency:
                raise ValueError('仓库配方锁定了冲突依赖')
            current[name] = expected
            source = directory / 'workspace' / lock['version'] / 'dependencies' / dependency['filename']
            pinned[name] = (dependency, source)
    return list(current.values()), pinned


def validate_dependency_metadata(dependency, identity, size):
    """仓库依赖核对完整元信息；旧厂商锁保留其原有字段契约。"""
    if (('architecture' in dependency and identity['arch'] != [dependency['architecture']])
            or ('size' in dependency and size != dependency['size'])
            or ('license' in dependency and identity.get('license', []) != dependency['license'])):
        raise ValueError('配方依赖的架构、大小或许可不匹配')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', help='实际受支持基线的 pacman local tar')
    parser.add_argument('--signing-key', help='仓库内被忽略的目录签名私钥')
    parser.add_argument('--gnupg-home', help='仓库内被忽略的 OpenPGP 签名目录')
    parser.add_argument('--selection', default='AppCenterServer/apps/client-versions/1.0.0.json')
    parser.add_argument('--release-id', help='构建指定发布ID，不提前切换本机服务与APK来源配置')
    parser.add_argument('--prepare-inputs', action='store_true', help='只制作上游完整升级输入快照，不要求应用制品或发布直链')
    parser.add_argument('--from-release', help='复用已验签的同版本完整升级快照，不重新求解上游')
    parser.add_argument('--update-binary', action='append', default=[], metavar='PACKAGE',
                        help='从已签输入升级所选厂商主包；版本/文件须改变，冻结依赖不可改变')
    parser.add_argument('--update-launch-profile', action='append', default=[], metavar='APP_ID',
                        help='显式更新已冻结应用的启动profile；应用/desktop/包身份及依赖校验保持')
    args = parser.parse_args()
    if args.baseline and not args.prepare_inputs:
        raise ValueError('--baseline 仅用于 --prepare-inputs；先冻结输入，再生成应用和发布')
    config = load_config()
    args.signing_key = args.signing_key or config.get('appcenter_build.catalog_signing_key')
    args.gnupg_home = args.gnupg_home or config.get('appcenter_build.gnupg_home')
    if not args.baseline and not args.from_release:
        args.from_release = str(config.path_value('appcenter_build.source_release').relative_to(ROOT))
    if args.update_launch_profile and not args.from_release:
        raise ValueError('启动配置更新必须基于已签冻结快照')
    sys.path.insert(0, str(ROOT / 'AppCenterServer/apps/tools'))
    from recipes import client_documents, selection, read, supply_audit_registry, validate_entry_versions, artifact_matches_recipe, artifact_snapshot_compatible, inside as recipe_inside
    selection_path = recipe_inside(args.selection)
    registry = client_documents(selection_path)[0]
    picks = selection(selection_path)[1]
    selected = registry['apps']
    targets = sorted({app['packageName'] for _, app, _, _ in picks})
    targets += sorted({name for _, app, _, _ in picks for name in app['extraPackages']})
    artifacts = {}
    locks = {}
    for directory, app, lock, _ in picks:
        locks[app['packageName']] = lock
        if (args.prepare_inputs and lock['mode'] != 'binary'
                and not (lock['mode'] == 'source' and lock.get('build', {}).get('newPackage'))):
            continue
        receipt = read(directory / 'workspace' / lock['version'] / 'artifact.json')
        if not artifact_matches_recipe(receipt, directory, app) or receipt['versionSha256'] != digest(directory / 'versions' / (lock['version'] + '.json')):
            raise ValueError('配方改变，需要重新生成应用包')
        if receipt['packageName'] != app['packageName'] or receipt['packageVersion'] != lock['packageVersion'] or receipt['validationStatus'] != 'candidate':
            raise ValueError('生成制品身份不匹配')
        path = recipe_inside(receipt['path'])
        if not path.is_relative_to(directory / 'workspace') or path.name != receipt['filename'] or path.stat().st_size != receipt['size'] or digest(path) != receipt['sha256'] or digest(Path(str(path) + '.sig')) != receipt['signatureSha256']:
            raise ValueError('生成制品内容改变')
        artifacts[app['packageName']] = (receipt, path)
        locks[app['packageName']] = lock
    cfg = dict(config.data['appcenter'])
    if args.release_id:
        if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,79}', args.release_id) or '..' in args.release_id:
            raise ValueError('发布ID不合法')
        cfg['release_id'] = args.release_id
    base = ROOT / 'downloads/appcenter/snapshots'
    release_id = cfg['release_id'] + ('-inputs' if args.prepare_inputs else '')
    release = base / 'releases' / release_id
    if release.exists():
        raise ValueError('不可变 release 已存在；请选择新 ID')
    if bool(args.baseline) == bool(args.from_release): raise ValueError('baseline 与 from-release 必须二选一')
    key, gpg = map(inside, [args.signing_key, args.gnupg_home])
    # 私钥只读取，不复制进发布目录或 APK。
    if key.stat().st_mode & 0o077:
        raise ValueError('目录私钥权限必须为 0600')
    source_repo = None
    if args.from_release:
        spec = importlib.util.spec_from_file_location('publish_links', ROOT / 'AppCenterServer/scripts/publish-links.py')
        publisher = importlib.util.module_from_spec(spec); spec.loader.exec_module(publisher)
        source = inside(args.from_release)
        original = publisher.verify_signed_source(source, config.path_value('appcenter.catalog_public_key'))
        if any(not (artifact_snapshot_compatible(receipt, config, original, digest(source / 'catalog.json'))
                    or artifact_in_signed_snapshot(receipt, original)
                    or ((receipt['mode'] == 'repository' or receipt['packageName'] in args.update_binary
                         or not any(p['name'] == receipt['packageName'] for p in original['packages'])) and
                        prebuilt_baseline_compatible(receipt, config, original)))
               for receipt, _ in artifacts.values()):
            raise ValueError('应用制品与发布的冻结依赖快照不同')
        validate_snapshot_profiles(selected, original, locks, args.update_launch_profile)
        source_repo = source / 'repo'
        if source_repo.is_symlink(): raise ValueError('快照目录不能为软链接')
        manifests = (ROOT / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-manifest.json', ROOT / 'SpatialStudio/app/guest-base-asset/guest-base-manifest.json')
        if (original['rootfsAssetSha256'], original['overlayAssetSha256']) != tuple(json.loads(p.read_text())['assetSha256'] for p in manifests):
            raise ValueError('复用快照与当前 APK base/overlay 不一致')
        signed_names = set()
        for row in original['files']:
            if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,199}', row['filename']) or '..' in row['filename'] or row['filename'] in signed_names:
                raise ValueError('快照成员名非法/重复')
            signed_names.add(row['filename'])
            item = source_repo / row['filename']
            if item.is_symlink() or not item.is_file() or item.stat().st_size != row['size'] or digest(item) != row['sha256']:
                raise ValueError('已签名快照内容发生变化')
        rows = [[p['source'].split('/')[-2], p['name'], p['version'], p['filename']]
                for p in original['packages'] if p['name'] != registry['entryPolicy']['packageName']]
    else:
        baseline = inside(args.baseline)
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
        targets = [name for name in targets if locks.get(name, {}).get('mode') != 'binary'
                   and not locks.get(name, {}).get('build', {}).get('newPackage')]
        targets += sorted({p['name'] for _, _, lock, _ in picks if lock['mode'] == 'binary' for p in lock['dependencies']})
        subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/scripts/snapshot-in-arch.sh'] + targets, check=True)
        rows = [line.split('|') for line in (work / 'solution.txt').read_text().splitlines() if line.count('|') == 3]
    # 扩充构建输入时保留已签厂商主包；显式主包升级在最终发布处理。
    preserve_binary = args.prepare_inputs and args.from_release
    preserved_binary_names = {p['name'] for p in original['packages']} if preserve_binary else set()
    if preserve_binary:
        if args.update_binary:
            raise ValueError('冻结输入不升级厂商包；请在最终发布显式升级')
        additions = [pick for pick in picks if pick[2].get('build', {}).get('newPackage')
                     or (pick[2]['mode'] == 'binary' and pick[1]['packageName'] not in preserved_binary_names)]
        rows, pinned = binary_additions(rows, additions, artifacts, original)
    else:
        rows, pinned = binary_additions(rows, picks, artifacts, original if args.from_release else None,
                                        args.update_binary)
    rows, repository_pins = repository_additions(rows, picks, original if args.from_release else None)
    for name, pair in repository_pins.items():
        if name in pinned and pinned[name][0] != pair[0]:
            raise ValueError('应用配方锁定了冲突依赖')
        pinned[name] = pair
    for profile in selected:
        if preserve_binary and locks[profile['packageName']]['mode'] == 'binary':
            continue
        if not selected_package_available(rows, profile, locks[profile['packageName']]):
            raise ValueError(f"固定候选版本漂移：{profile['packageName']} {profile['version']}；新版须重新审核")
    staging = base / 'staging' / release_id
    if staging.exists(): raise ValueError('staging 已存在，先核查旧构建')
    repo = staging / 'repo'
    repo.mkdir(parents=True)
    packages = []
    for upstream, name, version, filename in rows:
        if source_repo and name not in artifacts and name not in pinned and not {filename, filename + '.sig'}.issubset(signed_names): raise ValueError('包不在已签名成员表')
        source = (source_repo if source_repo else ROOT / 'downloads/appcenter/input') / filename
        custom = artifacts.get(name)
        if name in preserved_binary_names and locks.get(name, {}).get('mode') == 'binary':
            custom = None
        if custom:
            receipt, source = custom
            filename, version = receipt['filename'], receipt['packageVersion']
        elif name in pinned:
            dependency, source = pinned[name]
            signature = Path(str(source) + '.sig')
            from build_app import download, package_identity
            source.parent.mkdir(parents=True, exist_ok=True)
            download(dict(url=dependency['source'], sha256=dependency['sha256']), source)
            download(dict(url=dependency['source'] + '.sig', sha256=dependency['signatureSha256']), signature)
            if digest(source) != dependency['sha256'] or digest(signature) != dependency['signatureSha256']:
                raise ValueError('配方的冻结依赖字节改变')
            from recipes import verify_package
            verify_package(source, signature, config)
            identity = package_identity(source, dependency['name'], dependency['version'])
            validate_dependency_metadata(dependency, identity, source.stat().st_size)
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
        if custom:
            origin = custom[0]['source']
        elif name in pinned:
            origin = pinned[name][0]['source']
        elif source_repo:
            origin = next(p['source'] for p in original['packages'] if p['name'] == name)
        else:
            origin = f'https://mirrors.nju.edu.cn/archlinuxarm/aarch64/{upstream}/{filename}'
        packages.append(dict(name=name, version=version, filename=filename, architecture=fields['arch'][0], source=origin, license=fields.get('license', [])))
    policy = registry['entryPolicy']
    validate_entry_versions(selection_path, packages)
    entry_audit = audit_desktops(supply_audit_registry(selection_path, package_names={p['name'] for p in packages}), [ROOT / 'SpatialStudio/app/rootfs-asset/rootfs/rootfs-20260815.tar.zst',
        ROOT / 'SpatialStudio/app/guest-base-asset/guest-base.tar.zst'] + [repo / p['filename'] for p in packages],
                                ROOT / 'SpatialStudio/app/src/main/res')
    policy_package = build_policy(registry, repo, entry_audit)
    require_published_policy_revision(policy_package, base / 'releases')
    # A same-version policy must retain exactly the published bytes, including its audit.
    prior = [p for p in original['packages'] if p['name'] == policy['packageName'] and p['version'] == policy['version']] if args.from_release else []
    if prior:
        previous = inside(args.from_release) / 'repo' / prior[0]['filename']
        require_immutable_policy(policy_package, previous)
    print(f'完整桌面入口审查通过：{len(entry_audit)}项', flush=True)
    subprocess.run(['gpg', '--homedir', str(gpg), '--batch', '--yes', '--local-user', cfg['repository_fingerprint'],
                    '--detach-sign', '--output', str(policy_package) + '.sig', str(policy_package)], check=True)
    packages.append(dict(name=policy['packageName'], version=policy['version'], filename=policy_package.name,
                         architecture='any', source='project:' + str(selection_path.relative_to(ROOT)), license=['MIT']))
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/scripts/repository-in-arch.sh', str(repo.relative_to(ROOT)), str(gpg.relative_to(ROOT)), cfg['repository_fingerprint'], *[name for name in locks if locks[name]['mode'] in ('source', 'binary')]], check=True)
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
    if args.prepare_inputs:
        for p in applications:
            p['version'] = next(row['version'] for row in packages if row['name'] == p['packageName'])
    catalog = dict(schemaVersion=1, channel='testing', sequence=int(time.time()), generatedAt=int(time.time()), expiresAt=int(time.time())+30*86400, releaseId=release_id, runtimeId='arch-arm-20260815-overlay-v1', architecture='aarch64', minimumApkVersion=1, rootfsAssetSha256=overlay['rootfsAssetSha256'], overlayAssetSha256=overlay['assetSha256'], apps=applications, files=files, packages=packages)
    if preserve_binary:
        from recipes import snapshot_preserves_inputs
        if not snapshot_preserves_inputs(original, catalog):
            raise ValueError('扩充输入不能改变已有包版本、架构或包/签名字节')
    body = staging / 'catalog.json'
    body.write_bytes(json.dumps(catalog, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode())
    subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(key), '-out', str(staging/'catalog.sig'), str(body)], check=True)
    release.parent.mkdir(parents=True, exist_ok=True)
    staging.rename(release)
    if args.prepare_inputs:
        print(json.dumps(dict(inputSnapshot=str(release.relative_to(ROOT)), packages=len(packages))))
        return
    from importlib.util import spec_from_file_location, module_from_spec
    spec = spec_from_file_location('publish_links', ROOT / 'AppCenterServer/scripts/publish-links.py')
    publisher = module_from_spec(spec); spec.loader.exec_module(publisher)
    storage = config.path_value('appcenter_files.data_dir') / cfg['release_id']
    metadata = config.path_value('appcenter.data_dir') / 'releases' / cfg['release_id']
    from build_bundle import build as build_bundle, baseline_names
    baseline = baseline_names()
    bundles = [build_bundle(d, a, l, release, catalog, config, baseline) for d, a, l, _ in picks if a['client']]
    result = publisher.publish(catalog, release / 'repo', key, metadata, storage,
                               config.get('appcenter_files.device_base_url') + '/files/' + storage.name, bundles=bundles)
    print(json.dumps(dict(releaseId=cfg['release_id'], packages=len(packages), packageFiles=len(result['files']),
                          catalogSha256=digest(metadata/'catalog.json')), indent=2))

if __name__ == '__main__': main()
