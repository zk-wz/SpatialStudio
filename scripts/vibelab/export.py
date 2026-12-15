"""Produce an Android-relative release overlay or combine one with tracked sources."""

import argparse
import hashlib
import json
import os
import re
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / 'SpatialStudio'
ABI = 'arm64-v8a'
ASSETS = 'app/src/main/assets'
REPRO = 'reproduction'
OVERLAY = 'prebuilt.json'


def run(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def read_json(path):
    return json.loads((ROOT / path).read_text())


def environment():
    return {n: read_json(f'versions/{n}.json') for n in ('environment-patches', 'wine-patches')}


def submodules():
    return {n: run('git', 'rev-parse', f'HEAD:upstream/{n}') for n in ('smithay', 'proot')}


def overlay_files(folder):
    if folder.is_symlink() or not folder.is_dir():
        raise ValueError(f'无效的预制目录：{folder}')
    paths = set()
    for path in folder.rglob('*'):
        if path.is_symlink() or not (path.is_dir() or path.is_file()):
            raise ValueError(f'预制目录含链接或特殊文件：{path}')
        if path.is_file():
            paths.add(str(path.relative_to(folder)))
    return paths


class Project:
    def __init__(self, target):
        self.target = target
        self.files = {}
        self.versions = read_json('versions/manifest.json')
        # Guest scripts also use paths relative to shell variables ($KIT_DIR/work/…).
        root_path = re.escape(os.fsencode(ROOT) + b'/')
        self.checkout = re.compile(rb'(?<![\w}])' + root_path if ROOT == Path('/work') else root_path)
        self.host_paths = tuple(os.fsencode(path) + b'/' for path in (
            Path.home(), os.getenv('ANDROID_NDK_HOME'), os.getenv('ANDROID_HOME'), os.getenv('JAVA_HOME')) if path)

    def put(self, path, data, source):
        dest = self.target / path
        if not dest.resolve().is_relative_to(self.target):
            raise ValueError(f'目标越界：{path}')
        if not data or data.startswith(b'version https://git-lfs.github.com/spec/v1'):
            raise ValueError(f'空文件或 LFS 指针：{source}')
        # /work is also the documented mount point in tracked Arch build scripts.
        mounted_script = ROOT == Path('/work') and path.startswith(f'{REPRO}/') and dest.suffix == '.sh'
        if ((not mounted_script and self.checkout.search(data)) or
                any(prefix in data for prefix in self.host_paths) or b'/mnt/c/' in data or
                re.search(rb'-----BEGIN (?:[A-Z]+ )*PRIVATE KEY-----', data) or
                dest.name in ('local.properties', 'spatialstudio.local.toml', 'keystore.properties') or
                dest.suffix.lower() in ('.jks', '.keystore', '.p12', '.apk', '.aab')):
            raise ValueError(f'本机路径、凭据或非源码包：{source}')
        digest = hashlib.sha256(data).hexdigest()
        if path in self.files:
            if self.files[path]['sha256'] != digest:
                raise ValueError(f'导出冲突：{path} ← {source} / {self.files[path]["source"]}')
            return
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)
        if path == 'gradlew':
            dest.chmod(0o755)
        self.files[path] = {'source': source, 'size': len(data), 'sha256': digest}

    def copy(self, src, path, *, llvm=None):
        origin = str(src.relative_to(ROOT))
        if src.is_symlink() or not src.resolve(strict=True).is_relative_to(ROOT):
            raise ValueError(f'来源越界或链接：{origin}')
        if llvm:
            if not re.search(r'Machine:\s+AArch64\b', run(llvm / 'llvm-readelf', '-h', src)):
                raise ValueError(f'不是 AArch64：{origin}')
            # Zig 的 DWARF 含构建机路径。只移除调试节，不改变 SRT 映射布局。
            data = subprocess.check_output([llvm / 'llvm-strip', '--strip-debug', '-o', '-', src])
        else:
            data = src.read_bytes()
        self.put(path, data, origin)

    def sources(self):
        modules = {line.split('=', 1)[0] for line in (ANDROID / 'gradle/modules.properties').read_text().splitlines()
                   if line and not line.startswith('#')}
        for path in ('gradlew', 'gradlew.bat', 'gradle/wrapper/gradle-wrapper.jar',
                     'gradle/wrapper/gradle-wrapper.properties', 'gradle/libs.versions.toml',
                     'gradle/modules.properties', 'settings.gradle.kts', 'build.gradle.kts',
                     'gradle.properties', 'app/proguard-rules.pro'):
            self.copy(ANDROID / path, path)
        for module in sorted(modules):
            self.copy(ANDROID / module / 'build.gradle.kts', f'{module}/build.gradle.kts')
        for name in run('git', 'ls-files', '-z').split('\0'):
            if not name or name.endswith('/AGENTS.md'):
                continue
            src = ROOT / name
            if name.startswith('benchmarks/assets/benchmark-kit/') and not src.name.startswith('.'):
                self.copy(src, f'{ASSETS}/{src.relative_to(ROOT / "benchmarks/assets")}')
            elif name.startswith(('native/', 'SpatialStudio/spatial-runtime/', 'scripts/guest-audio/',
                                  'upstream/patches/smithay/', 'upstream/patches/usvg/', 'SpatialStudio/codec-bridge/src/main/c/')) or name == 'versions/manifest.json':
                self.copy(src, f'{REPRO}/{name}')
            elif name.startswith('SpatialStudio/'):
                rel = src.relative_to(ANDROID)
                parts = rel.parts
                if len(parts) >= 4 and parts[0] in modules and parts[1] == 'src' and parts[2] in ('main', 'release'):
                    path = str(rel)
                    if path.startswith('spatial-window-host/src/main/assets/'):
                        path = 'app/' + str(Path(*parts[1:]))
                    self.copy(src, path)
        self.put('.gitignore', b'.gradle/\n**/build/\n/local.properties\n.kotlin/\n', 'scripts/vibelab/export.py')
        self.put('.gitattributes', b'* -text\n/gradlew text eol=lf\n', 'scripts/vibelab/export.py')
        self.copy(ROOT / 'scripts/vibelab/templates/README.md', 'README.md')

    def artifacts(self, overlay=None):
        # Share the exact allow-list between production and overlay ingestion. Never
        # accept a destination chosen by the downloaded provenance document.
        llvm = None if overlay else Path(os.environ['ANDROID_NDK_HOME']) / 'toolchains/llvm/prebuilt/linux-x86_64/bin'

        def add(src, path, *, elf=False):
            if overlay:
                self.put(path, (overlay / path).read_bytes(), str(src.relative_to(ROOT)))
            else:
                self.copy(src, path, llvm=llvm if elf else None)

        app = ANDROID / 'app'
        for library in ('libspatial_runtime.so', 'libspatial_guestinit.so', 'libxkbcommon.so', 'libspatial_native.so', 'libspatial_codec_pixels.so'):
            module = 'codec-bridge' if library == 'libspatial_codec_pixels.so' else 'app'
            folder = 'generated/codec-jni' if module == 'codec-bridge' else ('rustJniLibs' if library == 'libspatial_native.so' else 'runtimeJniLibs')
            add(ANDROID / module / 'build' / folder / ABI / library, f'{module}/src/main/jniLibs/{ABI}/{library}', elf=True)
        for name in ('guest-egl-probe', 'guest-vk-probe', 'guest-shm-client', 'guest-window-probe', 'package-service'):
            add(app / 'guest-bin-asset/guest-bin' / name, f'{ASSETS}/guest-bin/{name}', elf=True)
        add(app / 'build/generated/ime-bridge-assets/guest-bin/spatial-ime-helper.py', f'{ASSETS}/guest-bin/spatial-ime-helper.py')
        for group in ('environment-patches', 'wine-patches'):
            for name in ('downloads.json', 'progress-plan.json'):
                add(app / 'environment-patch-asset' / group / name, f'{ASSETS}/{group}/{name}')
        for name in ('spatial-environments.json', 'environment-samples.json', 'photo-depth-model.json'):
            add(app / 'build/generated/spatial-environments' / name, f'{ASSETS}/{name}')
        runtime = ANDROID / 'runtime-supervisor/build/generated'
        for group, name in [('file-associations', 'file-associations'), ('guest-media', 'mpris'), ('guest-network', 'address-monitor.so')]:
            add(runtime / group / 'guest-tools' / name, f'runtime-supervisor/src/main/assets/guest-tools/{name}', elf=True)
        audio_path = 'runtime-supervisor/src/main/assets/guest-audio'
        audio_src = runtime / 'guest-audio/guest-audio'
        audio, = (overlay / audio_path if overlay else audio_src).glob('*.zip')
        if not re.fullmatch(r'[0-9a-f]{20}\.zip', audio.name):
            raise ValueError(f'Guest 音频版本无效：{audio.name}')
        add(audio_src / audio.name, f'{audio_path}/{audio.name}')
        catalog = ANDROID / 'build/generated/appcenter-client'
        for module, folder, name in [('app', 'java', 'StoreIcons.kt'), ('runtime-supervisor-api', 'kotlin', 'GuestApplicationDefaults.kt')]:
            source = catalog / module / name
            if overlay:
                generated, = (overlay / module / 'src/main' / folder).rglob(name)
            else:
                generated = source
            package_name, = re.findall(r'^package ([\w.]+)', generated.read_text(), re.MULTILINE)
            package = package_name.replace('.', '/')
            add(source, f'{module}/src/main/{folder}/{package}/{name}')
        add(catalog / 'app-assets/appcenter/public-catalog.json', f'{ASSETS}/appcenter/public-catalog.json')
        for module, name in [('app-catalog', 'curated-catalog.json'), ('app-catalog', 'catalog-translations.json'), ('package-manager', 'candidate-apps.json')]:
            add(catalog / module / name, f'{module}/src/main/resources/{name}')
        for name, prefix, licenses in [('xkbcommon', 'libxkbcommon', ['LICENSE']), ('usvg', 'usvg', ['LICENSE-APACHE', 'LICENSE-MIT'])]:
            version = self.versions['upstream'][name]['version']
            src = ROOT / ('downloads/xkbcommon' if name == 'xkbcommon' else 'upstream/build') / f'{prefix}-{version}'
            for license_file in licenses:
                add(src / license_file, f'{REPRO}/licenses/{name}/{license_file}')
        add(ROOT / 'upstream/smithay/LICENSE.txt', f'{REPRO}/licenses/smithay/LICENSE.txt')

    def prepare(self):
        self.artifacts()
        upstream = self.versions['upstream']
        archives = {}
        for name, prefix, suffix in [('xkbcommon', 'libxkbcommon', 'tar.xz'), ('usvg', 'usvg', 'crate')]:
            archive = ROOT / 'downloads' / name / f'{prefix}-{upstream[name]["version"]}.{suffix}'
            with archive.open('rb') as stream:
                archives[archive.name] = hashlib.file_digest(stream, 'sha256').hexdigest()
            if 'sha256' in upstream[name] and archives[archive.name] != upstream[name]['sha256']:
                raise ValueError(f'上游归档摘要不匹配：{archive.name}')
        ndk, = re.findall(r'Pkg.Revision\s*=\s*(\S+)', (Path(os.environ['ANDROID_NDK_HOME']) / 'source.properties').read_text())
        toolchain = '+' + self.versions['rust']['toolchain']
        tools = {cmd[0]: run(*cmd) for cmd in [('rustc', toolchain, '--version'), ('cargo', toolchain, 'ndk', '--version'),
                                              ('cargo-zigbuild', '--version'), ('zig', 'version'), ('java', '--version')]}
        tools['ndk'] = ndk
        self.record(OVERLAY, {
            'prebuiltCommit': run('git', 'rev-parse', 'HEAD'), 'toolchain': tools, 'archives': archives,
            'submodules': submodules(), 'environment': environment(),
        })

    def snapshot(self, overlay):
        paths = overlay_files(overlay)
        record = read_json(overlay / OVERLAY)
        if (record.keys() != {'prebuiltCommit', 'toolchain', 'archives', 'submodules', 'environment', 'files'}
                or not re.fullmatch(r'[0-9a-f]{40}', record['prebuiltCommit'])):
            raise ValueError('预制来源清单字段或提交号无效')
        if record['submodules'] != submodules() or record['environment'] != environment():
            raise ValueError('预制物与当前上游提交或环境选择不一致，请重新生产')
        self.artifacts(overlay)
        if paths != self.files.keys() | {OVERLAY} or record.pop('files') != self.files:
            raise ValueError('预制物集合、来源、大小或摘要与清单不一致')
        self.sources()
        record['sourceCommit'] = run('git', 'rev-parse', 'HEAD')
        self.record('provenance.json', record)

    def record(self, name, record):
        record['files'] = self.files
        data = json.dumps(record, ensure_ascii=False, sort_keys=True, indent=2) + '\n'
        self.put(name, data.encode(), 'scripts/vibelab/export.py')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    commands.add_parser('prepare').add_argument('out', type=Path)
    snapshot = commands.add_parser('snapshot')
    snapshot.add_argument('overlay', type=Path)
    snapshot.add_argument('out', type=Path)
    args = parser.parse_args()
    out = args.out
    if not out.is_absolute() or out.exists() or out.is_symlink():
        parser.error('输出必须是不存在的绝对路径')
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent, prefix='.vibelab-') as folder:
        project = Project(Path(folder))
        if args.command == 'prepare':
            project.prepare()
        else:
            project.snapshot(args.overlay)
        if out.exists() or out.is_symlink():
            raise FileExistsError(out)
        project.target.rename(out)
        print(f'Vibe Lab：{len(project.files)} 个文件（含来源清单） → {out}')


if __name__ == '__main__':
    main()
