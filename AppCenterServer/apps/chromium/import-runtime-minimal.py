#!/usr/bin/env python3
"""导入已锁定的新修订 构建产物，或收集本配方编译输出；生成标准签名 Arch 包。"""
import argparse
import fcntl
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile

APP = Path(__file__).resolve().parent
sys.path.insert(0, str(APP.parent / 'tools'))
from recipes import ROOT, recipe, digest, write, build_config, verified_snapshot, verify_package, build_inputs, recipe_state
from build_app import pack, package_identity

MEMBERS = ['chrome', 'chrome_crashpad_handler', 'chrome_100_percent.pak', 'chrome_200_percent.pak', 'resources.pak', 'icudtl.dat', 'v8_context_snapshot.bin', 'snapshot_blob.bin', 'libEGL.so', 'libGLESv2.so', 'libvulkan.so.1', 'libvk_swiftshader.so', 'vk_swiftshader_icd.json', 'locales', 'MEIPreload', 'PrivacySandboxAttestationsPreloaded', 'IwaKeyDistribution']

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('version')
    group = p.add_mutually_exclusive_group(required=True)
    group.add_argument('--archive', type=Path)
    group.add_argument('--build-output', type=Path)
    p.add_argument('--stage-only', action='store_true')
    args = p.parse_args()
    directory, app, lock = recipe('chromium', args.version)
    for name in lock['build']['inputs']:
        if not (APP / name).is_file():
            raise ValueError('构建输入缺失：' + name)
    work = APP / 'workspace' / args.version
    work.mkdir(parents=True, exist_ok=True)
    guard = (work / '.import.lock').open('a')
    fcntl.flock(guard, fcntl.LOCK_EX | fcntl.LOCK_NB)
    runtime = work / 'runtime'
    if runtime.exists():
        shutil.rmtree(runtime)
    runtime.mkdir()
    tree = runtime / 'chromium'
    if args.archive:
        origin = lock['build']['validatedImport']
        with tarfile.open(args.archive) as archive:
            archive.extractall(runtime, filter='data')
        provenance = dict(kind='local-import', revision=origin['revision'])
    else:
        tree.mkdir()
        for name in MEMBERS:
            source, target = args.build_output / name, tree / name
            if not source.exists():
                if name == 'snapshot_blob.bin':
                    continue
                raise ValueError('编译资源缺失：' + name)
            if source.is_dir():
                shutil.copytree(source, target)
            else:
                shutil.copy2(source, target)
        provenance = dict(kind='source-build')
    with (tree / 'chrome').open('rb') as stream:
        header = stream.read(20)
    if header[:6] != b'\x7fELF\x02\x01' or int.from_bytes(header[18:20], 'little') != 183:
        raise ValueError('Chromium 必须为 AArch64 ELF')
    (runtime / 'bin').mkdir()
    shutil.copy2(APP / 'chromium-launcher-minimal', runtime / 'bin/chromium')
    (runtime / 'bin/chromium').chmod(0o755)
    write(work / 'toolchain.json', dict(source=lock['source'], argsFile=lock['build'].get('argsFile', 'args.gn'), patches=lock['patches'], provenance=provenance))
    if args.stage_only:
        return
    config = build_config()
    snapshot, catalog = verified_snapshot(config)
    row = lock['package']
    basis = snapshot / 'repo' / row['filename']
    signature = Path(str(basis) + '.sig')
    if digest(basis) != row['sha256'] or digest(signature) != row['signatureSha256']:
        raise ValueError('官方基包漂移')
    verify_package(basis, signature, config)
    package_identity(basis, app['packageName'], row['version'])
    package = pack(directory, lock, work, basis)
    subprocess.run(['gpg', '--homedir', str(config.path_value('appcenter_build.gnupg_home')), '--batch', '--yes', '--local-user', config.get('appcenter.repository_fingerprint'), '--detach-sign', '--output', str(package) + '.sig', str(package)], check=True)
    verify_package(package, Path(str(package) + '.sig'), config, project=True)
    package_identity(package, app['packageName'], lock['packageVersion'])
    receipt = dict(schemaVersion=1, recipe='chromium', version=args.version, mode='source', packageName='chromium', packageVersion=lock['packageVersion'], architecture='aarch64', filename=package.name, path=str(package.relative_to(ROOT)), size=package.stat().st_size, sha256=digest(package), signatureSha256=digest(Path(str(package) + '.sig')), license=row['license'], source=lock['source']['url'], buildInputs=build_inputs(app), localInputs=recipe_state(APP,lock), versionInputs=lock, sourceReleaseId=catalog['releaseId'], environment={field:catalog[field] for field in ('rootfsVersion','environmentVersion','runtimeId','architecture')}, sourcePackages=[{field:row[field] for field in ('name','version','architecture')} for row in catalog['packages'] if row['name'] != 'spatialdesktop-app-entries'], validationStatus='candidate')
    write(work / 'artifact.json', receipt)
    print(json.dumps(receipt, ensure_ascii=False))

if __name__ == '__main__':
    main()
