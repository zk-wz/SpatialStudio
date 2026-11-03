#!/usr/bin/env python3
"""生成单款锁定应用；下载/源码/sysroot/编译/制品均在该应用workspace。"""
import argparse
import copy
import fcntl
import io
import json
import os
from pathlib import Path
import posixpath
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request
from recipes import ROOT, recipe, digest, write, build_config, verified_snapshot, verify_package, artifact_matches_recipe, build_inputs_hash, artifact_snapshot_compatible, inside, identifier, standalone_source


def fields(text):
    out = {}
    for line in text.splitlines():
        if ' = ' in line:
            k, v = line.split(' = ', 1)
            out.setdefault(k, []).append(v)
    return out


def package_identity(path, name, version):
    with tarfile.open(path) as t:
        row = fields(t.extractfile('.PKGINFO').read().decode())
    if row.get('pkgname') != [name] or row.get('pkgver') != [version] or row.get('arch') not in (['aarch64'], ['any']):
        raise ValueError('实际包身份/版本/架构不一致')
    return row


def download(source, destination):
    if not destination.exists():
        part = destination.with_name(destination.name + '.part')
        try:
            with urllib.request.urlopen(source['url'], timeout=60) as stream, part.open('wb') as out:
                shutil.copyfileobj(stream, out)
            if digest(part) != source['sha256']:
                raise ValueError('源码SHA-256不符')
            part.replace(destination)
        finally:
            if part.exists(): part.unlink()
    if digest(destination) != source['sha256']:
        raise ValueError('缓存源码SHA-256不符')


def extract_sysroot(archive, root):
    """只读取构建用头文件/库；绝对guest软链接改为sysroot内部相对链接。"""
    for m in archive:
        name = m.name.removeprefix('./')
        if not name.startswith(('usr/include/', 'usr/lib/', 'usr/share/pkgconfig/', 'usr/share/wayland-protocols/')):
            continue
        if '..' in Path(name).parts or Path(name).is_absolute():
            raise ValueError('sysroot成员越界')
        p = root / name
        if not p.parent.resolve().is_relative_to(root.resolve()):
            raise ValueError('sysroot父链接越界')
        if m.isdir():
            p.mkdir(parents=True, exist_ok=True)
            continue
        if p.is_symlink() or p.is_file(): p.unlink()
        p.parent.mkdir(parents=True, exist_ok=True)
        if m.isfile():
            with archive.extractfile(m) as stream, p.open('wb') as out: shutil.copyfileobj(stream, out)
            p.chmod(m.mode & 0o777)
        elif m.issym():
            target = (root / m.linkname.lstrip('/')) if m.linkname.startswith('/') else p.parent / m.linkname
            if not target.resolve().is_relative_to(root.resolve()): raise ValueError('sysroot链接越界')
            p.symlink_to(os.path.relpath(target, p.parent))
        elif m.islnk():
            target = root / m.linkname.removeprefix('./').lstrip('/')
            if not target.resolve().is_relative_to(root.resolve()): raise ValueError('sysroot硬链接越界')
            if target.is_file():
                shutil.copyfile(target, p)
            elif not m.linkname.removeprefix('./').startswith(('usr/include/', 'usr/lib/')):
                continue  # 指向usr/bin的工具不属于交叉编译sysroot。
            else:
                raise ValueError('sysroot硬链接目标缺失')
        else:
            raise ValueError('sysroot成员类型无效')


def prepare_sysroot(work, snapshot, catalog):
    root = work / 'sysroot'
    marker = root / '.recipe-input.json'
    from environment_baseline import final_archives
    base, overlay = final_archives()
    files = [base, overlay] + [snapshot / 'repo' / row['filename'] for row in catalog['packages']]
    signature = dict(environmentVersion=catalog['environmentVersion'], rootfsVersion=catalog['rootfsVersion'],
                     releaseId=catalog['releaseId'], files=[[str(path), path.stat().st_size, path.stat().st_mtime_ns] for path in files])
    if marker.exists() and json.loads(marker.read_text()) == signature:
        return
    if root.exists(): shutil.rmtree(root)
    root.mkdir()
    for p in [base, overlay] + [snapshot / 'repo' / r['filename'] for r in catalog['packages']]:
        if p.name.endswith('.zst'):
            proc = subprocess.Popen(['zstd', '-dc', str(p)], stdout=subprocess.PIPE)
            try:
                with tarfile.open(fileobj=proc.stdout, mode='r|') as t: extract_sysroot(t, root)
            finally:
                proc.stdout.close()
                if proc.wait() != 0: raise ValueError('sysroot解压失败')
        else:
            with tarfile.open(p) as t: extract_sysroot(t, root)
    write(marker, signature)


def patched_source(directory, lock, work):
    archive = work / lock['source']['filename']
    if Path(archive.name).name != lock['source']['filename']:
        raise ValueError('源码文件名非法')
    download(lock['source'], archive)
    source = work / 'source'
    if source.exists(): shutil.rmtree(source)
    unpack = work / 'unpack'
    if unpack.exists(): shutil.rmtree(unpack)
    unpack.mkdir()
    with tarfile.open(archive) as t: t.extractall(unpack, filter='data')
    children = list(unpack.iterdir())
    if len(children) != 1 or not children[0].is_dir(): raise ValueError('源码需要单一顶层目录')
    children[0].rename(source)
    unpack.rmdir()
    subprocess.run(['git', '-C', str(source), 'init', '-q'], check=True)
    checker = inside(lock['build'].get('sourceChecker', 'check-source.py'), directory)
    for patch in lock['patches']:
        p = directory / patch['file']
        subprocess.run([sys.executable, str(checker), str(source), '--patch', str(p)], check=True)
        subprocess.run(['git', '-C', str(source), 'apply', str(p)], check=True)
        subprocess.run([sys.executable, str(checker), str(source), '--patch', str(p)], check=True)
    return source


def replace_tree(stage, work, name, product):
    """安装完整构建资源树；拒绝越界路径/链接与特殊文件。"""
    for value in (name, product):
        if (not isinstance(value, str) or not value or Path(value).is_absolute()
                or '..' in Path(value).parts):
            raise ValueError('包资源树路径无效')
    destination, source = stage / name, work / product
    if (not destination.resolve().is_relative_to(stage.resolve())
            or not source.resolve().is_relative_to(work.resolve())
            or source.is_symlink() or not source.is_dir()):
        raise ValueError('包资源树路径越界或缺失')
    for path in source.rglob('*'):
        if not path.resolve().is_relative_to(source.resolve()):
            raise ValueError('包资源树链接越界')
        if path.is_symlink():
            if Path(os.readlink(path)).is_absolute() or not path.exists():
                raise ValueError('包资源树包含绝对或失效链接')
        elif not path.is_file() and not path.is_dir():
            raise ValueError('包资源树包含特殊文件')
        elif path.is_file():
            with path.open('rb') as stream: header = stream.read(20)
            if (header[:4] == b'\x7fELF' and
                    (header[4:6] != b'\x02\x01' or int.from_bytes(header[18:20], 'little') != 183)):
                raise ValueError('包资源树二进制必须为AArch64 ELF')
    if destination.is_dir(): shutil.rmtree(destination)
    elif destination.exists() or destination.is_symlink(): destination.unlink()
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copytree(source, destination, symlinks=True)


def package_member(member):
    """标准包的所有者元数据独立于开发机用户；不修改实际文件权限。"""
    member.uid = member.gid = 0
    member.uname = member.gname = 'root'
    return member


def extract_guest_package(archive, stage):
    """Extract safely in host storage, then preserve guest-absolute link payloads."""
    absolute_links = {}

    def guest_filter(member, destination):
        candidate = copy.copy(member)
        if candidate.issym() and candidate.linkname.startswith('/'):
            target = candidate.linkname.lstrip('/')
            if '..' in Path(target).parts:
                raise ValueError('包内Guest软链接目标越界')
            candidate.linkname = posixpath.relpath(target or '.', posixpath.dirname(candidate.name) or '.')
            absolute_links[candidate.name] = member.linkname
        return tarfile.data_filter(candidate, destination)

    archive.extractall(stage, filter=guest_filter)
    # Restore leaves before directory links; never follow a restored host-absolute parent.
    for name in sorted(absolute_links, key=lambda name: len(Path(name).parts), reverse=True):
        path = stage / name
        if not path.parent.resolve().is_relative_to(stage.resolve()) or not path.is_symlink():
            raise ValueError('包内Guest软链接恢复边界改变')
        path.unlink()
        path.symlink_to(absolute_links[name])


def pack(directory, lock, work, basis, *, reuse_payload=False):
    stage = work / 'stage'
    if stage.exists(): shutil.rmtree(stage)
    stage.mkdir()
    if basis is None:
        if not standalone_source(lock):
            raise ValueError('缺少源码包基准')
        spec, row = lock['build']['newPackage'], lock['package']
        metadata = {'pkgname': [row['name']], 'pkgver': [lock['packageVersion']],
                    'pkgdesc': [spec['description']], 'url': [spec['url']],
                    'arch': [row['architecture']], 'license': row['license'], 'depend': spec['depends']}
        (stage / '.PKGINFO').write_text(''.join(f'{k} = {v}\n' for k, vs in metadata.items() for v in vs))
    else:
        with tarfile.open(basis) as t: extract_guest_package(t, stage)
    for name, product in ({} if reuse_payload else lock['build'].get('replaceTree', {})).items():
        replace_tree(stage, work, name, product)
    for name, product in ({} if reuse_payload else lock['build']['replace']).items():
        p = stage / name
        if not p.resolve().is_relative_to(stage.resolve()): raise ValueError('包替换路径越界')
        binary = work / product
        with binary.open('rb') as stream: header = stream.read(20)
        if header[:4] != b'\x7fELF' or int.from_bytes(header[18:20], 'little') != 183:
            raise ValueError('应用二进制必须为AArch64 ELF')
        shutil.copyfile(binary, p); p.chmod(0o755)
    info = fields((stage / '.PKGINFO').read_text())
    for name, source in lock.get('packageFiles', {}).items():
        target = stage / name
        if (not name.startswith('usr/') or '..' in Path(name).parts or
                target.is_symlink() or not target.parent.resolve().is_relative_to(stage.resolve())):
            raise ValueError('包安装策略文件路径越界')
        original = inside(source['file'], directory)
        if digest(original) != source['sha256']:
            raise ValueError('包安装策略文件hash改变')
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(original, target)
        target.chmod(0o755)
    from browser_defaults import stage_defaults
    _, app, _ = recipe(directory.name, lock['version'])
    from gecko_window_context import stage_integration
    stage_integration(stage, lock)
    stage_defaults(stage, app, lock)
    if any('WebBrowser' in row['categories'] for row in app['client']):
        info['depend'] = list(dict.fromkeys(info.get('depend', []) + ['xdg-utils', 'util-linux']))
    info['pkgver'] = [lock['packageVersion']]
    info['packager'] = ['SpatialDesktop application recipes']
    info['builddate'] = [str(int(time.time()))]
    info['size'] = [str(sum(p.stat().st_size for p in stage.rglob('*') if not p.is_symlink() and p.is_file() and not p.name.startswith('.')))]
    (stage / '.PKGINFO').write_text(''.join(f'{k} = {v}\n' for k, vs in info.items() for v in vs))
    for name in ['.MTREE', '.BUILDINFO']:
        p = stage / name
        if p.exists(): p.unlink()
    (stage / 'usr/share' / directory.name).mkdir(parents=True, exist_ok=True)
    write(stage / 'usr/share' / directory.name / 'spatialdesktop-build.json', dict(
        schemaVersion=1, upstreamVersion=lock['version'], packageVersion=lock['packageVersion'],
        source=lock['source'], patches=lock['patches'], build=lock['build'],
        browserDefaults=lock.get('browserDefaults'), repackFrom=lock.get('repackFrom'),
        geckoWindowContext=lock.get('geckoWindowContext'),
        toolchain=json.loads((work / 'toolchain.json').read_text())))
    output = work / 'output'
    output.mkdir(exist_ok=True)
    package = output / f'{info["pkgname"][0]}-{lock["packageVersion"]}-aarch64.pkg.tar.xz'
    if package.exists():
        raise ValueError('包版本已生成，不能覆盖；请提升包修订或核查构建回执')
    part = package.with_name(package.name + '.part')
    with tarfile.open(part, 'w:xz', preset=lock.get('packageCompressionPreset', 6)) as t:
        for p in sorted(stage.rglob('*')):
            t.add(p, arcname=str(p.relative_to(stage)), recursive=False, filter=package_member)
    part.replace(package)
    return package


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('app')
    parser.add_argument('version')
    args = parser.parse_args()
    directory, app, lock = recipe(args.app, args.version)
    work = directory / 'workspace' / args.version
    work.mkdir(parents=True, exist_ok=True)
    build_lock = (work / '.build.lock').open('a')
    try:
        fcntl.flock(build_lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        raise ValueError('同一配方版本已有构建，拒绝并发改写源码与产物')
    config = build_config()
    snapshot, catalog = verified_snapshot(config)
    if lock['mode'] == 'builtin':
        from environment_baseline import final_archives
        _, overlay = final_archives()
        member = f'var/lib/pacman/local/{app["packageName"]}-{lock["packageVersion"]}/desc'
        result = subprocess.run(['tar', '--zstd', '-xOf', str(overlay), './' + member], capture_output=True)
        if result.returncode != 0 or ('%VERSION%\n' + lock['packageVersion'] + '\n').encode() not in result.stdout:
            raise ValueError('内置应用与APK overlay包版本不一致')
        write(work / 'artifact.json', dict(schemaVersion=1, recipe=app['id'], version=args.version,
              mode='builtin', environmentVersion=catalog['environmentVersion'], validationStatus='candidate'))
        print('内置终端：不生成下载包')
        return
    row = lock['package']
    receipt_path = work / 'artifact.json'
    if receipt_path.exists():
        cached = json.loads(receipt_path.read_text())
        if (artifact_matches_recipe(cached, directory, app) and
                cached.get('versionSha256') == digest(directory / 'versions' / (args.version + '.json')) and
                artifact_snapshot_compatible(cached, config, catalog, digest(snapshot / 'catalog.json'))):
            p = (ROOT / cached['path']).resolve()
            if (not p.is_relative_to(work.resolve()) or not p.is_file() or
                    digest(p) != cached['sha256'] or digest(Path(str(p) + '.sig')) != cached['signatureSha256']):
                raise ValueError('已生成制品改变，不复用或覆盖')
            verify_package(p, Path(str(p) + '.sig'), config, project=lock['mode'] in ('source', 'binary'))
            if not app['client']:
                print(json.dumps(cached, ensure_ascii=False))
                return
            from build_bundle import build_recipe as build_bundle
            bundle = build_bundle(directory, app, lock, snapshot, catalog, config)
            print(json.dumps(bundle, ensure_ascii=False))
            return
    basis = None
    if lock['mode'] != 'binary' and not lock.get('repackFrom') and not standalone_source(lock):
        basis = snapshot / 'repo' / row['filename']
        sig = Path(str(basis) + '.sig')
        if digest(basis) != row['sha256'] or digest(sig) != row['signatureSha256']:
            raise ValueError('版本配方与快照包不一致')
        verify_package(basis, sig, config)
        package_identity(basis, app['packageName'], row['version'])
    if lock['mode'] == 'repository':
        if any('WebBrowser' in row['categories'] for row in app['client']):
            raise ValueError('浏览器需要重封装安装后策略，不能直接分发未适配的仓库包')
        out = work / 'output'; out.mkdir(exist_ok=True)
        package = out / basis.name
        shutil.copyfile(basis, package); shutil.copyfile(sig, Path(str(package) + '.sig'))
    elif lock['mode'] == 'binary':
        from build_vendor import build
        package = build(app, lock, work, config, directory=directory)
    elif lock.get('repackFrom'):
        origin = lock['repackFrom']
        identifier(origin['version'], r'[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}')
        previous_lock = json.loads((directory / 'versions' / (origin['version'] + '.json')).read_text())
        if previous_lock['version'] != origin['version']:
            raise ValueError('重封装前修订身份改变')
        if (lock['mode'] != 'source' or lock['packageVersion'] == previous_lock['packageVersion'] or
                any(lock[key] != previous_lock[key] for key in ('mode', 'package', 'source', 'patches', 'build')) or
                not lock.get('browserDefaults')):
            raise ValueError('安装策略重封装只能复用未改变的源码、补丁、编译配置及原始包')
        previous_work = directory / 'workspace' / origin['version']
        previous = json.loads((previous_work / 'artifact.json').read_text())
        previous_package = inside(previous['path'])
        if (not previous_package.is_relative_to(previous_work.resolve()) or
                previous.get('versionSha256') != digest(directory / 'versions' / (origin['version'] + '.json')) or
                digest(previous_package) != origin['sha256'] or
                digest(Path(str(previous_package) + '.sig')) != origin['signatureSha256']):
            raise ValueError('安装策略重封装的已签输入改变')
        package_identity(previous_package, app['packageName'], previous_lock['packageVersion'])
        verify_package(previous_package, Path(str(previous_package) + '.sig'), config, project=True)
        shutil.copyfile(previous_work / 'toolchain.json', work / 'toolchain.json')
        package = pack(directory, lock, work, previous_package, reuse_payload=True)
    else:
        write(work / 'basis.json', row)
        (work / 'snapshot-path').write_text('/work/' + str(snapshot.relative_to(ROOT)) + '\n')
        patched_source(directory, lock, work)
        if standalone_source(lock) and lock['build'].get('executor') == 'linux-host':
            # A fixed virtual project path also stabilizes upstream CSS module hashes.
            subprocess.run([str(ROOT / 'tools/host-proot/usr/bin/proot'), '-r', '/',
                            '-b', str(ROOT) + ':/work', '-w', '/work', '/bin/bash',
                            '/work/' + str((directory / lock['build']['script']).relative_to(ROOT)),
                            args.version], cwd=ROOT, check=True)
        else:
            prepare_sysroot(work, snapshot, catalog)
            runner = 'run-arch-native-linux.sh' if standalone_source(lock) and lock['build'].get('executor') == 'arch-native' else 'run-arch-linux.sh'
            subprocess.run([str(ROOT / 'scripts' / runner),
                            str((directory / lock['build']['script']).relative_to(ROOT)), args.version], check=True)
        package = pack(directory, lock, work, basis)
    if lock['mode'] in ('source', 'binary'):
        subprocess.run(['gpg', '--homedir', str(config.path_value('appcenter_build.gnupg_home')),
                        '--batch', '--yes', '--local-user', config.get('appcenter.repository_fingerprint'),
                        '--detach-sign', '--output', str(package) + '.sig', str(package)], check=True)
        verify_package(package, Path(str(package) + '.sig'), config, project=True)
    package_identity(package, app['packageName'], lock['packageVersion'])
    artifact = dict(schemaVersion=1, recipe=app['id'], version=args.version, mode=lock['mode'],
        packageName=app['packageName'], packageVersion=lock['packageVersion'], architecture=row['architecture'],
        filename=package.name, path=str(package.relative_to(ROOT)), size=package.stat().st_size, sha256=digest(package),
        signatureSha256=digest(Path(str(package) + '.sig')), license=row['license'],
        source=row['source'] if lock['mode'] == 'repository' else lock['source']['url'],
        recipeSha256=digest(directory / 'app.json'), buildInputsSha256=build_inputs_hash(app),
        versionSha256=digest(directory / 'versions' / (args.version + '.json')),
        sourceSnapshotSha256=digest(snapshot / 'catalog.json'), validationStatus='candidate')
    write(work / 'artifact.json', artifact)
    if not app['client']:
        print(json.dumps(artifact, ensure_ascii=False))
        return
    from build_bundle import build_recipe as build_bundle
    bundle = build_bundle(directory, app, lock, snapshot, catalog, config)
    print(json.dumps(bundle, ensure_ascii=False))


if __name__ == '__main__':
    import sys
    main()
