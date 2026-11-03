#!/usr/bin/env python3
"""从验签冻结输入生成单应用完整依赖安装合集；对外只发布tar.gz。"""
import gzip
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
from recipes import ROOT, digest, write

GPU_TARGETS = ['vulkan-icd-loader', 'vulkan-tools', 'libdrm', 'libglvnd', 'libxml2', 'zstd', 'systemd-libs']


def baseline_names():
    local = ROOT / 'tmp/appcenter-bundle-baseline/local'
    if local.exists(): shutil.rmtree(local)
    local.mkdir(parents=True)
    installed = {}
    from environment_baseline import final_archives
    for path in final_archives():
        process = subprocess.Popen(['zstd' if path.suffix=='.zst' else 'gzip', '-dc', str(path)], stdout=subprocess.PIPE)
        collected = {}
        try:
            with tarfile.open(fileobj=process.stdout, mode='r|') as archive:
                for member in archive:
                    marker = '/var/lib/pacman/local/'
                    if member.isfile() and marker in '/' + member.name:
                        relative = ('/' + member.name).split(marker, 1)[1]
                        if relative == 'ALPM_DB_VERSION': continue
                        pieces = relative.split('/')
                        if len(pieces) != 2 or pieces[1] not in ('desc', 'files', 'mtree'): continue
                        collected.setdefault(pieces[0], {})[pieces[1]] = archive.extractfile(member).read()
        finally:
            process.stdout.close()
            if process.wait(): raise ValueError('APK基线数据库读取失败')
        for folder, entries in collected.items():
            lines = entries['desc'].decode().splitlines()
            name = lines[lines.index('%NAME%') + 1]
            if name in installed: shutil.rmtree(local / installed[name])
            installed[name] = folder
            destination = local / folder; destination.mkdir()
            for filename, data in entries.items(): (destination / filename).write_bytes(data)
    (local / 'ALPM_DB_VERSION').write_text('9\n')
    return set(installed)


def build(directory, app, lock, snapshot, catalog, config, baseline=None):
    work = directory / 'workspace' / lock['version']
    packages = {p['name']: p for p in catalog['packages']}
    files = {f['filename']: f for f in catalog['files']}
    targets = sorted((baseline if baseline is not None else baseline_names()) & packages.keys())
    targets = sorted(set(targets + GPU_TARGETS + app.get('installExtraPackages', []) +
                         [app['packageName'], 'spatialdesktop-app-entries']))
    # libalpm按APK真实local DB求解完整升级与递归依赖；基线已有包不从外源补缺。
    solve = work / 'bundle-solve'
    if solve.exists(): shutil.rmtree(solve)
    shutil.copytree(ROOT / 'tmp/appcenter-bundle-baseline/local', solve / 'var/lib/pacman/local')
    sync = solve / 'var/lib/pacman/sync'; sync.mkdir()
    shutil.copyfile(snapshot / 'repo/spatial.db', sync / 'spatial.db')
    shutil.copyfile(snapshot / 'repo/spatial.db.sig', sync / 'spatial.db.sig')
    conf = solve / 'pacman.conf'
    conf.write_text('[options]\nArchitecture = aarch64\nSigLevel = Required\nGPGDir = /work/' + str(config.path_value('appcenter_build.gnupg_home').relative_to(ROOT)) + '\nDisableSandbox\n[spatial]\nServer = file:///work/' + str((snapshot / 'repo').relative_to(ROOT)) + '\n')
    solution = solve / 'solution.txt'
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/apps/tools/solve-bundle.sh',
                    str(solve.relative_to(ROOT)), *targets], check=True)
    names = solution.read_text().splitlines()
    if not names or len(names) != len(set(names)) or not set(names).issubset(packages):
        raise ValueError('合集依赖求解不完整')
    names = sorted(set(names) | set(targets))
    members = ['spatial.db', 'spatial.db.sig']
    for name in sorted(names):
        members += [packages[name]['filename'], packages[name]['filename'] + '.sig']
    manifest = dict(schemaVersion=2, packageName=app['packageName'], version=lock['packageVersion'],
                    runtimeId=catalog['runtimeId'], architecture=catalog['architecture'],
                    rootfsVersion=catalog['rootfsVersion'], environmentVersion=catalog['environmentVersion'],
                    repositorySha256=files['spatial.db']['sha256'], repositorySignatureSha256=files['spatial.db.sig']['sha256'],
                    files=[{k: files[n][k] for k in ('filename', 'size', 'sha256')} for n in members],
                    packages=[packages[n] for n in sorted(names)])
    body = json.dumps(manifest, ensure_ascii=False, sort_keys=True, separators=(',', ':')).encode()
    # 依赖或DB变化产生新的合集身份；Linux主包版本与审核状态保持独立。
    import hashlib
    revision = hashlib.sha256(body).hexdigest()[:16]
    version = lock['packageVersion'].replace(':', '_')
    filename = f'{app["id"]}-{version}-{revision}-aarch64.tar.gz'
    output = work / 'bundles'; output.mkdir(exist_ok=True)
    target = output / filename
    if not target.exists():
        part = target.with_name(target.name + '.part')
        try:
            with part.open('wb') as raw, gzip.GzipFile(fileobj=raw, mode='wb', filename='', mtime=0, compresslevel=1) as compressed:
                with tarfile.open(fileobj=compressed, mode='w|', format=tarfile.USTAR_FORMAT) as archive:
                    info = tarfile.TarInfo('bundle.json'); info.size = len(body); info.mode = 0o644
                    archive.addfile(info, io.BytesIO(body))
                    for name in members:
                        source = snapshot / 'repo' / name
                        if source.is_symlink() or digest(source) != files[name]['sha256'] or source.stat().st_size != files[name]['size']:
                            raise ValueError('冻结合集成员改变')
                        info = tarfile.TarInfo(name); info.size = source.stat().st_size; info.mode = 0o644
                        with source.open('rb') as stream: archive.addfile(info, stream)
            part.replace(target)
        finally:
            if part.exists(): part.unlink()
    verify(target, manifest)
    receipt = dict(schemaVersion=1, recipe=app['id'], packageName=app['packageName'], version=lock['packageVersion'],
                   rootfsVersion=catalog['rootfsVersion'], environmentVersion=catalog['environmentVersion'],
                   filename=filename, path=str(target.relative_to(ROOT)), size=target.stat().st_size, sha256=digest(target),
                   repositorySha256=manifest['repositorySha256'], repositorySignatureSha256=manifest['repositorySignatureSha256'],
                   packages=len(names), members=len(members), sourceSnapshotSha256=digest(snapshot / 'catalog.json'))
    write(work / 'bundle-artifact.json', receipt)
    shutil.rmtree(solve)
    return receipt


def build_recipe(directory, app, lock, snapshot, catalog, config):
    """源码主包版本可能高于上游输入；先生成只含该主包变化的签名构建仓库。"""
    receipt = json.loads((directory / 'workspace' / lock['version'] / 'artifact.json').read_text())
    package = next((p for p in catalog['packages'] if p['name'] == app['packageName']), None)
    member = next((f for f in catalog['files'] if package and f['filename'] == package['filename']), None)
    if package and package['version'] == lock['packageVersion'] and member['sha256'] == receipt['sha256']:
        return build(directory, app, lock, snapshot, catalog, config)
    import copy
    derived = directory / 'workspace' / lock['version'] / 'bundle-input' / (digest(snapshot / 'catalog.json')[:16] + '-' + receipt['sha256'][:16])
    if not (derived / 'catalog.sig').exists():
        if derived.exists(): shutil.rmtree(derived)
        repo = derived / 'repo'; repo.mkdir(parents=True)
        body = copy.deepcopy(catalog)
        old_names = {'spatial.db', 'spatial.db.sig'}
        if package: old_names.update([package['filename'], package['filename'] + '.sig'])
        body['files'] = [f for f in body['files'] if f['filename'] not in old_names]
        for f in body['files']: os.link(snapshot / 'repo' / f['filename'], repo / f['filename'])
        # repo-add edits a private DB copy; original signed snapshot remains immutable.
        shutil.copyfile(snapshot / 'repo/spatial.db', repo / 'spatial.db.tar.gz')
        main = ROOT / receipt['path']
        for suffix in ('', '.sig'): shutil.copyfile(Path(str(main) + suffix), repo / (main.name + suffix))
        changed = [main.name]
        additions = []
        current = {p['name']: p for p in body['packages']}
        for dependency in lock.get('dependencies', []):
            if dependency['name'] in current:
                old = current[dependency['name']]
                if old['version'] != dependency['version'] or old['filename'] != dependency['filename']:
                    raise ValueError('厂商依赖与冻结输入不一致')
                old_files = {f['filename']: f for f in body['files']}
                if old_files[old['filename']]['sha256'] != dependency['sha256'] or old_files[old['filename'] + '.sig']['sha256'] != dependency['signatureSha256']:
                    raise ValueError('厂商依赖与冻结字节不一致')
                continue
            source = directory / 'workspace' / lock['version'] / 'dependencies' / dependency['filename']
            for suffix, field in [('', 'sha256'), ('.sig', 'signatureSha256')]:
                path = Path(str(source) + suffix)
                if path.is_symlink() or digest(path) != dependency[field]: raise ValueError('厂商依赖字节改变')
                shutil.copyfile(path, repo / path.name)
                additions.append(path.name)
            changed.append(source.name)
            from build_app import package_identity
            info = package_identity(source, dependency['name'], dependency['version'])
            body['packages'].append(dict(name=dependency['name'], version=dependency['version'], filename=source.name,
                                         architecture=info['arch'][0], source=dependency['source'], license=info.get('license', [])))
        subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/apps/tools/update-bundle-db.sh',
                        str(repo.relative_to(ROOT)), str(config.path_value('appcenter_build.gnupg_home').relative_to(ROOT)),
                        config.get('appcenter.repository_fingerprint'), *changed], check=True)
        for name in [main.name, main.name + '.sig', 'spatial.db', 'spatial.db.sig', *additions]:
            path = repo / name
            body['files'].append(dict(filename=name, size=path.stat().st_size, sha256=digest(path)))
        row = next((p for p in body['packages'] if p['name'] == app['packageName']), None)
        if row is None:
            row = dict(name=app['packageName'], architecture=receipt['architecture'], license=receipt['license'])
            body['packages'].append(row)
        row.update(version=lock['packageVersion'], filename=main.name, source=receipt['source'])
        for entry in body['apps']:
            if entry['packageName'] == app['packageName']: entry['version'] = lock['packageVersion']
        write(derived / 'catalog.json', body)
        subprocess.run(['openssl', 'dgst', '-sha256', '-sign', str(config.path_value('appcenter_build.catalog_signing_key')),
                        '-out', str(derived / 'catalog.sig'), str(derived / 'catalog.json')], check=True)
        for path in list(repo.iterdir()):
            if path.name not in {f['filename'] for f in body['files']}: path.unlink()
    # The derived receipt is locally signed; verify its bytes before consuming it.
    import importlib.util
    spec = importlib.util.spec_from_file_location('bundle_source', ROOT / 'AppCenterServer/scripts/publish-links.py')
    module = importlib.util.module_from_spec(spec); spec.loader.exec_module(module)
    body = module.verify_signed_source(derived, config.path_value('appcenter.catalog_public_key'))
    return build(directory, app, lock, derived, body, config)


def verify(path, manifest, *, downloaded=False):
    expected = {f['filename']: f for f in manifest['files']}
    seen = set()
    with gzip.open(path, 'rb') as compressed:
        with tarfile.open(fileobj=compressed, mode='r|') as archive:
            first = archive.next()
            if first is None or first.name != 'bundle.json' or not first.isfile() or first.size > 1024**2:
                raise ValueError('缺合集清单')
            if json.loads(archive.extractfile(first).read()) != manifest: raise ValueError('合集清单改变')
            import hashlib
            for index, member in enumerate(archive):
                if index == 0: continue
                row = expected.get(member.name)
                if not member.isfile() or row is None or member.name in seen or member.size != row['size']:
                    raise ValueError('合集成员非法/重复/缺失')
                seen.add(member.name)
                if hashlib.file_digest(archive.extractfile(member), 'sha256').hexdigest() != row['sha256']:
                    raise ValueError('合集成员hash不符')
        while compressed.read(256 * 1024): pass  # Consume trailer and validate gzip CRC.
    if seen != expected.keys(): raise ValueError('合集不完整')
