#!/usr/bin/env python3
"""Build the pinned official desktop application for Linux ARM64 on a Linux x64 builder."""
import hashlib
import json
import os
import shlex
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(HERE.parent / 'tools'))
from recipe_path import version_lock_path


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def fetch(row, cache):
    destination = cache / row['filename']
    if destination.exists():

        return destination
    part = destination.with_suffix(destination.suffix + '.part')
    for attempt in range(3):
        try:
            with urllib.request.urlopen(row['url'], timeout=90) as response, part.open('wb') as stream:
                shutil.copyfileobj(response, stream)

            part.replace(destination)
            return destination
        except (OSError, TimeoutError):
            part.unlink(missing_ok=True)
            if attempt == 2:
                raise
            time.sleep(2)


def unzip(archive, destination):
    if destination.exists():
        shutil.rmtree(destination)
    destination.mkdir(parents=True)
    with zipfile.ZipFile(archive) as package:
        for member in package.infolist():
            target = destination / member.filename
            if not target.resolve().is_relative_to(destination.resolve()):
                raise ValueError('Electron归档越界')
        package.extractall(destination)
        for member in package.infolist():
            mode = member.external_attr >> 16
            if mode:
                (destination / member.filename).chmod(mode & 0o777)


def main():
    version = sys.argv[1]
    lock = json.loads(version_lock_path(HERE, version).read_text())
    inputs = json.loads((HERE / lock['build'].get('toolchainLock', 'locks/build-inputs.json')).read_text())
    template = lock['build'].get('runtimeTemplate', 'locks/runtime-pnpm.yaml')
    node_dir = inputs['node']['filename'].removesuffix('.tar.gz')
    electron_version = inputs['electronArm64']['filename'].removeprefix('electron-v').removesuffix('-linux-arm64.zip')
    work = HERE / 'workspace' / version
    source = work / 'source'
    shared = work
    cache = shared / 'assets'
    cache.mkdir(exist_ok=True)
    toolchain = shared / 'toolchain'
    toolchain.mkdir(exist_ok=True)
    node_archive = fetch(inputs['node'], cache)
    with tarfile.open(node_archive) as archive:
        archive.extractall(toolchain, filter='data')
    node = toolchain / node_dir / 'bin/node'
    pnpm_root = toolchain / 'pnpm-11.28.5'
    pnpm_root.mkdir(exist_ok=True)
    with tarfile.open(fetch(inputs['pnpm'], cache)) as archive:
        archive.extractall(pnpm_root, filter='data')
    bin_dir = toolchain / 'bin'
    bin_dir.mkdir(exist_ok=True)
    pnpm_link = bin_dir / 'pnpm'
    pnpm_link.unlink(missing_ok=True)
    pnpm_link.symlink_to('../pnpm-11.28.5/package/bin/pnpm.cjs')
    host_libraries = toolchain / 'electron-host-libraries'
    host_libraries.mkdir(exist_ok=True)
    for row in inputs['hostLibraries']:
        subprocess.run(['dpkg-deb', '-x', str(fetch(row, cache)), str(host_libraries)], check=True)
    host_electron = toolchain / f'electron-{electron_version}-x64'
    unzip(fetch(inputs['electronX64'], cache), host_electron)
    env = os.environ.copy()
    for name, path in [('TMPDIR', shared / 't'), ('XDG_CACHE_HOME', work / 'cache'),
                       ('XDG_CONFIG_HOME', work / 'config'), ('XDG_STATE_HOME', work / 'state')]:
        path.mkdir(exist_ok=True)
        env[name] = str(path)
    env.update(PATH=str(bin_dir) + ':' + str(node.parent) + ':' + env.get('PATH', ''),
               DSH_CLIENT_COMMIT_HASH=lock['source']['commit'],
               DSH_DESKTOP_TARGET_PLATFORM='linux', DSH_DESKTOP_TARGET_ARCH='arm64',
               DSH_DESKTOP_BUILD_NODE_EXECUTABLE=str(host_electron / 'electron'),
               DSH_DESKTOP_RUNTIME_LOCKFILE=str(work / 'runtime-pnpm.lock.yaml'),
               LD_LIBRARY_PATH=str(host_libraries / 'usr/lib/x86_64-linux-gnu'))
    pnpm = str(bin_dir / 'pnpm')

    def run(args, cwd=source):
        print('执行：' + ' '.join(args[:6]), flush=True)
        subprocess.run(args, cwd=cwd, env=env, check=True)

    # The workspace and production lockfiles have separate closures and are both frozen.
    run([pnpm, 'install', '--frozen-lockfile', '--ignore-scripts', '--store-dir', str(shared / 'store')])
    run([pnpm, 'run', 'build:official', '--scope', 'artifacts'])
    target = source / 'apps/desktop/.desktop-build/targets/linux-arm64'
    for family in ['dsh', 'vendor']:
        run([pnpm, 'run', 'release:pack', '--family', family, '--out', str(target / 'packed' / family), '--concurrency', '6'])
    run([pnpm, 'pack', '--pack-destination', str(target / 'packed/dsh')], source / 'apps/desktop-host')
    (target / 'packed/landlock').mkdir(parents=True, exist_ok=True)
    if 'toolchainLock' in lock['build']:
        run([pnpm, 'run', 'build:ts'], source / 'native/system')
    run([pnpm, 'pack', '--pack-destination', str(target / 'packed/landlock')], source / 'native/system/packages/entry')
    unzip(fetch(inputs['electronArm64'], cache), target / 'electron')
    # Runtime downloads are verified by the upstream interpreter/wheel lock.
    runtime_cache = target.parent.parent / 'downloads'
    runtime_cache.parent.mkdir(parents=True, exist_ok=True)
    runtime_cache.symlink_to(shared / 'runtime-downloads', target_is_directory=True)
    (shared / 'runtime-downloads').mkdir(exist_ok=True)
    (work / 'pnpm-store').mkdir(exist_ok=True)
    (runtime_cache.parent / 'pnpm-store').symlink_to(work / 'pnpm-store', target_is_directory=True)
    run([pnpm, 'exec', 'tsx', 'apps/desktop/scripts/prepare-primary-runtime.ts'])
    runtime = target / 'runtime'
    shutil.copytree(source / 'apps/desktop/scripts/node-bin', runtime / 'bin')
    (runtime / 'bin/node').chmod(0o755)
    (runtime / 'cli/bin').mkdir(parents=True)
    shutil.copy(source / 'apps/desktop/cli/dsh', runtime / 'cli/bin/dsh')
    (runtime / 'cli/bin/dsh').chmod(0o755)
    shutil.copy(source / 'apps/desktop/lib/command-manager-entry.js', runtime / 'cli/command-manager.js')
    shutil.copy(source / 'apps/desktop/scripts/command-path.ps1', runtime / 'cli/command-path.ps1')
    node_version = subprocess.check_output([str(host_electron / 'electron'), '-p', 'process.versions.node'],
                                          env={**env, 'ELECTRON_RUN_AS_NODE': '1'}, text=True).strip()
    if node_dir != f'node-v{node_version}-linux-x64':
        raise ValueError('Electron内嵌Node版本漂移')
    (runtime / 'versions.json').write_text(json.dumps({'schemaVersion': 1, 'node': node_version, 'pnpm': '11.28.5'}) + '\n')
    run([pnpm, 'exec', 'tsx', 'apps/desktop/scripts/prepare-package-set.ts'])
    # Locally compiled tarballs are compiler outputs; external resolutions remain frozen.
    binding = r"""
import fs from 'node:fs';
import {createRequire} from 'node:module';
const require=createRequire(process.cwd()+'/package.json');
const yaml=require('js-yaml');
const [template,setFile,output]=process.argv.slice(1);
const lock=yaml.load(fs.readFileSync(template,'utf8'));
const records=JSON.parse(fs.readFileSync(setFile,'utf8')).packages;
const external=JSON.stringify(Object.fromEntries(Object.entries(lock.packages).filter(([k])=>!k.includes('@file:desktop-packages/'))));
for(const entry of records){
 const key=entry.name+'@file:desktop-packages/'+entry.file;
 const row=lock.packages[key];
 if(!row||row.resolution.tarball!=='file:desktop-packages/'+entry.file)throw Error('Local package set drift');
 row.resolution.integrity=entry.integrity;
}
if(external!==JSON.stringify(Object.fromEntries(Object.entries(lock.packages).filter(([k])=>!k.includes('@file:desktop-packages/')))))throw Error('External lock changed');
fs.writeFileSync(output,yaml.dump(lock,{lineWidth:-1,noRefs:true}));
"""
    run([str(node), '--input-type=module', '-e', binding,
         str(HERE / template), str(target / 'package-set/desktop-packages.json'),
         str(work / 'runtime-pnpm.lock.yaml')])
    # Cross builds defer native execution to the target; target bytes and manifests are still checked.
    run([pnpm, 'exec', 'tsx', 'apps/desktop/scripts/prepare-dsh.ts', '--defer-runtime-smoke'])
    # rc.2's runtime lock includes the upstream empty-frame fix in ws 8.23.2.
    # The separate Electron shell still resolves ws 8.21.3.
    if lock['build'].get('patchRuntimeWs', True):
        run([sys.executable, str(HERE / 'apply-ws-patch.py'), str(target / 'dsh/node_modules/ws')])
        run([str(node), '--input-type=module', '-e',
             "const m=await import('./apps/desktop/lib/types/runtime-tree.js');const r=process.argv[1];const d=m.readDesktopRuntime(r);m.writeDesktopRuntime(r,d.release,d.sharedPackages.map(p=>p.name),{platform:'linux',arch:'arm64'});",
             str(target / 'dsh')])
    # The collector reads the workspace's virtual store rather than the project's
    # link. Replace that package directory with a private copy before patching;
    # its original files may be hard-linked to the shared content-addressed store.
    shell_ws = source / 'apps/desktop/node_modules/ws'
    shell_origin = shell_ws.resolve()
    if not shell_ws.is_symlink() or not shell_origin.is_relative_to(source / 'node_modules'):
        raise ValueError('Unexpected shell WebSocket dependency layout')
    shell_private = work / 'shell-websocket'
    if shell_private.exists():
        shell_private.rename(work / f'shell-websocket.previous-{time.time_ns()}')
    shutil.copytree(shell_origin, shell_private)
    run([sys.executable, str(HERE / 'apply-ws-patch.py'), str(shell_private)])
    shutil.rmtree(shell_origin)
    shell_private.rename(shell_origin)
    config = {
        'appId': 'com.deepseek.harness', 'productName': 'DeepSeek Harness', 'executableName': 'deepseek-harness',
        'directories': {'output': str(work / 'electron-output')}, 'electronDist': str(target / 'electron'),
        'asar': True, 'asarUnpack': ['**/*.{node,dylib,dll,so,exe}', '**/*.so.*', '**/bin/**/*', '**/spawn-helper'], 'npmRebuild': False, 'nodeGypRebuild': False, 'publish': None,
        'extraMetadata': {'dshDesktopAppId': 'com.deepseek.harness', 'dshBuildCommit': lock['source']['commit'], 'dshBuildDirty': True},
        'files': ['lib/main.js', 'lib/operation-report-worker.js', 'lib/command-manager-entry.js', 'lib/welcome/**/*', 'lib/preload-*.cjs',
                  'renderer/**/*', 'package.json'],
        'extraResources': [{'from': str(runtime), 'to': 'runtime'}, {'from': str(target / 'dsh'), 'to': 'dsh', 'filter': ['**/*']},
                           {'from': str(target / 'dsh/node_modules'), 'to': 'dsh/node_modules', 'filter': ['**/*']},
                           {'from': str(source / 'apps/desktop/resources/icon.png'), 'to': 'icon.png'}],
        'linux': {'target': ['dir'], 'category': 'Development', 'icon': str(source / 'apps/desktop/resources/icon.png')},
    }
    config_path = work / 'electron-builder.json'
    config_path.write_text(json.dumps(config, indent=2) + '\n')
    run([pnpm, 'exec', 'electron-builder', '--linux', '--arm64', '--dir', '--config', str(config_path)], source / 'apps/desktop')
    product = work / 'electron-output/linux-arm64-unpacked'
    if not (product / 'resources/app.asar').is_file():
        raise ValueError('Electron应用未封装完成')
    run([str(node), '--input-type=module', '-e',
         "import {createRequire} from 'node:module';const req=createRequire(process.cwd()+'/apps/desktop/package.json');const build=createRequire(req.resolve('app-builder-lib/package.json'));const asar=await import(build.resolve('@electron/asar'));const body=asar.extractFile(process.argv[1],'node_modules/ws/lib/sender.js');if(!body.toString('utf8').includes('return dataLength === 0 ? [target] : [target, data];')||!body.toString('utf8').includes('if (dataLength === 0) return [target];'))throw Error('Packaged shell WebSocket patch missing');",
         str(product / 'resources/app.asar')])
    # Every resource tree passes the shared AArch64 and link-boundary checks when packaged.
    build = work / 'build'
    if build.exists():
        build.rename(work / f'build.previous-{time.time_ns()}')
    build.mkdir()
    product.rename(build / 'app')
    entries = build / 'applications'
    entries.mkdir()
    association = '' if lock.get('desktopEntries') else 'Exec=/usr/bin/deepseek-harness %U\nMimeType=x-scheme-handler/dsh;\n'
    (entries / 'deepseek-harness.desktop').write_text('[Desktop Entry]\nType=Application\nName=DeepSeek Harness\nComment=An open-source agent harness\n' + association + 'Icon=deepseek-harness\nCategories=Development;\nStartupWMClass=DeepSeek Harness\nTerminal=false\n')
    bins = build / 'bin'
    bins.mkdir()
    flags = lock['build']['guiArguments']
    normal = ['--ozone-platform=wayland', '--use-gl=angle', '--use-angle=gles', '--disable-features=Vulkan']
    if flags not in (normal, ['--no-sandbox', *normal]):
        raise ValueError('Unreviewed GUI argument set')
    launcher = bins / 'deepseek-harness'
    launcher.write_text('#!/bin/sh\nexec /usr/lib/deepseek-harness/deepseek-harness ' + ' '.join(shlex.quote(v) for v in flags) + ' "$@"\n')
    launcher.chmod(0o755)
    icons = build / 'icons'
    icons.mkdir()
    shutil.copy(HERE / 'store-icon.png', icons / 'deepseek-harness.png')
    licenses = build / 'licenses'
    licenses.mkdir()
    shutil.copy(source / 'LICENSE', licenses / 'LICENSE')
    shutil.copy(source / 'native/system/LICENSE', licenses / 'native-system-LICENSE')
    (work / 'toolchain.json').write_text(json.dumps({'node': node_version, 'pnpm': '11.28.5',
        'electron': electron_version, 'sourceCommit': lock['source']['commit'], 'target': 'linux-arm64',
        'buildInputs': inputs,
        'runtimeLockfile': str((work / 'runtime-pnpm.lock.yaml').relative_to(ROOT)),
        'runtimeTemplate': template,
        'corePackageSet': str((target / 'package-set/desktop-packages.json').relative_to(ROOT)), 'nativeExecution': 'deferred-to-device'}, indent=2) + '\n')


if __name__ == '__main__':
    main()
