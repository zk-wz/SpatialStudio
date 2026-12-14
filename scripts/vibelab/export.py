"""从隔离生产目录组装 Android 源码；不解析或截断开发版 Kotlin DSL。"""

import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

from gradle_project import MODULES, emit

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / 'SpatialStudio'
ABI = 'arm64-v8a'
ASSETS = 'app/src/main/assets'
REPRO = 'reproduction'
NDK = Path(os.environ['ANDROID_NDK_HOME'])
LLVM = NDK / 'toolchains/llvm/prebuilt/linux-x86_64/bin'


def run(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def read_json(path):
    return json.loads((ROOT / path).read_text())


class Project:
    def __init__(self, target):
        self.target = target
        self.files = {}
        self.host_paths = tuple(os.fsencode(path) + b'/' for path in (
            ROOT, Path.home(), NDK, os.environ['ANDROID_HOME'], os.environ['JAVA_HOME']))

    def put(self, path, data, source):
        dest = self.target / path
        if not dest.resolve().is_relative_to(self.target):
            raise ValueError(f'目标越界：{path}')
        if not data or data.startswith(b'version https://git-lfs.github.com/spec/v1'):
            raise ValueError(f'空文件或 LFS 指针：{source}')
        if (any(prefix in data for prefix in self.host_paths) or b'/mnt/c/' in data or
                re.search(rb'-----BEGIN (?:[A-Z]+ )?PRIVATE KEY-----', data) or
                dest.name in ('local.properties', 'spatialstudio.local.toml') or
                dest.suffix in ('.jks', '.keystore', '.p12', '.apk', '.aab')):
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

    def copy(self, src, path, *, elf=False):
        origin = str(src.relative_to(ROOT))
        if not src.resolve(strict=True).is_relative_to(ROOT):
            raise ValueError(f'来源越界：{origin}')
        if elf:
            if not re.search(r'Machine:\s+AArch64\b', run(LLVM / 'llvm-readelf', '-h', src)):
                raise ValueError(f'不是 AArch64：{origin}')
            # Zig 的 DWARF 含构建机路径。只移除调试节，不改变 SRT 映射布局。
            data = subprocess.check_output([LLVM / 'llvm-strip', '--strip-debug', '-o', '-', src])
        else:
            data = src.read_bytes()
        self.put(path, data, origin)

    def sources(self):
        emit(ROOT, self.put)
        for path in ('gradlew', 'gradlew.bat', 'gradle/wrapper/gradle-wrapper.jar',
                     'gradle/wrapper/gradle-wrapper.properties', 'gradle/libs.versions.toml'):
            self.copy(ANDROID / path, path)
        for name in run('git', 'ls-files', '-z').split('\0'):
            if not name or name.endswith('/AGENTS.md'):
                continue
            src = ROOT / name
            if name.startswith('SpatialStudio/gradle/'):
                path = str(src.relative_to(ANDROID))
                if path not in self.files:
                    self.copy(src, path)
            elif name.startswith('benchmarks/assets/benchmark-kit/') and not src.name.startswith('.'):
                self.copy(src, f'{ASSETS}/{src.relative_to(ROOT / "benchmarks/assets")}')
            elif name.startswith(('native/', 'SpatialStudio/spatial-runtime/', 'scripts/guest-audio/',
                                  'upstream/patches/smithay/', 'upstream/patches/usvg/', 'SpatialStudio/codec-bridge/src/main/c/')) or name == 'versions/manifest.json':
                self.copy(src, f'{REPRO}/{name}')
            elif name.startswith('SpatialStudio/'):
                rel = src.relative_to(ANDROID)
                parts = rel.parts
                if len(parts) >= 4 and parts[0] in MODULES and parts[1] == 'src' and parts[2] in ('main', 'release'):
                    path = str(rel)
                    if path.startswith('spatial-window-host/src/main/assets/'):
                        path = 'app/' + str(Path(*parts[1:]))
                    self.copy(src, path)
        self.put('.gitignore', b'.gradle/\n**/build/\n/local.properties\n/.idea/\n.kotlin/\n', 'scripts/vibelab/export.py')
        self.put('.gitattributes', b'* -text\n/gradlew text eol=lf\n', 'scripts/vibelab/export.py')
        self.copy(ROOT / 'scripts/vibelab/templates/README.md', 'README.md')

    def artifacts(self):
        app = ANDROID / 'app'
        for library in ('libspatial_runtime.so', 'libspatial_guestinit.so', 'libxkbcommon.so', 'libspatial_native.so', 'libspatial_codec_pixels.so'):
            module = 'codec-bridge' if library == 'libspatial_codec_pixels.so' else 'app'
            folder = 'generated/codec-jni' if module == 'codec-bridge' else ('rustJniLibs' if library == 'libspatial_native.so' else 'runtimeJniLibs')
            self.copy(ANDROID / module / 'build' / folder / ABI / library, f'{module}/src/main/jniLibs/{ABI}/{library}', elf=True)
        for name in ('guest-egl-probe', 'guest-vk-probe', 'guest-shm-client', 'guest-window-probe', 'package-service'):
            self.copy(app / 'guest-bin-asset/guest-bin' / name, f'{ASSETS}/guest-bin/{name}', elf=True)
        self.copy(app / 'build/generated/ime-bridge-assets/guest-bin/spatial-ime-helper.py', f'{ASSETS}/guest-bin/spatial-ime-helper.py')
        for group in ('environment-patches', 'wine-patches'):
            for name in ('downloads.json', 'progress-plan.json'):
                self.copy(app / 'environment-patch-asset' / group / name, f'{ASSETS}/{group}/{name}')
        for name in ('spatial-environments.json', 'environment-samples.json', 'photo-depth-model.json'):
            self.copy(app / 'build/generated/spatial-environments' / name, f'{ASSETS}/{name}')
        runtime = ANDROID / 'runtime-supervisor/build/generated'
        for group, name in [('file-associations', 'file-associations'), ('guest-media', 'mpris'), ('guest-network', 'address-monitor.so')]:
            self.copy(runtime / group / 'guest-tools' / name, f'runtime-supervisor/src/main/assets/guest-tools/{name}', elf=True)
        audio, = (runtime / 'guest-audio/guest-audio').glob('*.zip')
        self.copy(audio, f'runtime-supervisor/src/main/assets/guest-audio/{audio.name}')
        catalog = ANDROID / 'build/generated/appcenter-client'
        for module, folder, name in [('app', 'java', 'StoreIcons.kt'), ('runtime-supervisor-api', 'kotlin', 'GuestApplicationDefaults.kt')]:
            source = catalog / module / name
            package_name, = re.findall(r'^package ([\w.]+)', source.read_text(), re.MULTILINE)
            package = package_name.replace('.', '/')
            self.copy(source, f'{module}/src/main/{folder}/{package}/{name}')
        self.copy(catalog / 'app-assets/appcenter/public-catalog.json', f'{ASSETS}/appcenter/public-catalog.json')
        for module, name in [('app-catalog', 'curated-catalog.json'), ('app-catalog', 'catalog-translations.json'), ('package-manager', 'candidate-apps.json')]:
            self.copy(catalog / module / name, f'{module}/src/main/resources/{name}')

    def provenance(self):
        upstream = read_json('versions/manifest.json')['upstream']
        archives = {}
        for name, prefix, suffix, licenses in [('xkbcommon', 'libxkbcommon', 'tar.xz', ['LICENSE']), ('usvg', 'usvg', 'crate', ['LICENSE-APACHE', 'LICENSE-MIT'])]:
            base = f'{prefix}-{upstream[name]["version"]}'
            folder = ROOT / 'downloads' / name
            src = folder / base if name == 'xkbcommon' else ROOT / 'upstream/build' / base
            for license_file in licenses:
                self.copy(src / license_file, f'{REPRO}/licenses/{name}/{license_file}')
            archive = folder / f'{base}.{suffix}'
            archives[archive.name] = hashlib.sha256(archive.read_bytes()).hexdigest()
        self.copy(ROOT / 'upstream/smithay/LICENSE.txt', f'{REPRO}/licenses/smithay/LICENSE.txt')
        ndk, = re.findall(r'Pkg.Revision\s*=\s*(\S+)', (NDK / 'source.properties').read_text())
        tools = {cmd[0]: run(*cmd) for cmd in [('rustc', '+1.88.0', '--version'), ('cargo', '+1.88.0', 'ndk', '--version'), ('cargo-zigbuild', '--version'), ('zig', 'version'), ('java', '--version')]}
        tools['ndk'] = ndk
        record = {
            'sourceCommit': run('git', 'rev-parse', 'HEAD'), 'toolchain': tools, 'archives': archives,
            'submodules': {n: run('git', 'rev-parse', f'HEAD:upstream/{n}') for n in ('smithay', 'proot')},
            'environment': {n: read_json(f'versions/{n}.json') for n in ('environment-patches', 'wine-patches')},
            'files': self.files,
        }
        (self.target / 'provenance.json').write_text(json.dumps(record, ensure_ascii=False, sort_keys=True, indent=2) + '\n')


def export(out):
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent, prefix='.vibelab-') as folder:
        project = Project(Path(folder))
        project.sources()
        project.artifacts()
        project.provenance()
        if out.exists() or out.is_symlink():
            raise FileExistsError(out)
        project.target.rename(out)
        print(f'Vibe Lab：{len(project.files)} 个文件及来源清单 → {out}')


if __name__ == '__main__':
    export(Path(sys.argv[1]).absolute())
