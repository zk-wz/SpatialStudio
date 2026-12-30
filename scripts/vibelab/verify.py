#!/usr/bin/env python3
"""在同一开发提交验收独立工程执行 ./gradlew assembleRelease 后的 APK，不启动构建。"""

import argparse
import hashlib
import json
import mmap
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path
from typing import TextIO, cast

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.artifact import validate
from lib.project_config import config_path, load_config, toolchain_values

ABI = 'arm64-v8a'
BRIDGE = 'com/zkwz/spatialstudio/NativeBridge'
COMPOSITOR = 'com/zkwz/spatialstudio/compositor/CompositorNative'
PIXELS = 'com/zkwz/spatialstudio/codec/CodecPixels'
NATIVE = 'libspatial_native.so'
CODEC = 'libspatial_codec_pixels.so'
RUNTIME = 'libspatial_runtime.so'
PROJECT_LIBS = {NATIVE, CODEC, RUNTIME, 'libspatial_guestinit.so', 'libxkbcommon.so'}
AAR_LIBS = {
    'libandroidx.graphics.path.so', 'libc++_shared.so', 'libopencv_java5.so',
    'libmlkit_google_ocr_pipeline.so', 'libonnxruntime.so', 'libonnxruntime4j_jni.so',
    'libbrotlicommon.so', 'libbrotlidec.so', 'libbrotlienc.so',
    'libjxl.so', 'libjxl_cms.so', 'libjxl_threads.so', 'libjxlcoder.so',
}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def output(*command, data=None):
    return subprocess.check_output(command, input=data).decode('utf-8')


def snapshot_inputs(root):
    # A freshly exported snapshot may be nested in the developer checkout.
    # Do not let Git walk up to its parent. Skip only Gradle's output locations.
    files = set()
    for directory, dirs, names in os.walk(root):
        folder = Path(directory)
        for name in dirs.copy():
            path = folder / name
            check(not path.is_symlink(), f'发布目录包含链接：{path}')
            if ((folder == root and name in ('.gradle', '.kotlin', 'build')) or
                    (folder.parent == root and name == 'build' and (folder / 'build.gradle.kts').is_file())):
                dirs.remove(name)
        files.update(str((folder / name).relative_to(root)) for name in names)
    return files


def verify_checkout(root):
    provenance = root / 'provenance.json'
    check(not provenance.is_symlink(), '来源清单不能是链接')
    manifest = json.loads(provenance.read_text())
    inputs = manifest['files']
    if (root / '.git').exists():
        tracked = set(output('git', '-C', root, 'ls-files', '-z').split('\0')) - {''}
        release = '发布提交 ' + output('git', '-C', root, 'rev-parse', 'HEAD').strip()
    else:
        tracked = snapshot_inputs(root)
        release = '未提交快照'
    difference = tracked ^ (inputs.keys() | {'provenance.json'})
    check(not difference, f'发布文件与来源清单不符：{sorted(difference)}')
    for name, entry in inputs.items():
        path = root / name
        check(path.resolve().is_relative_to(root) and not path.is_symlink() and path.is_file()
              and path.stat().st_size == entry['size'] > 0,
              f'文件缺失、链接或大小不符：{name}')
        with path.open('rb') as stream:
            check(hashlib.file_digest(stream, 'sha256').hexdigest() == entry['sha256'], f'检出内容不符：{name}')
    check((root / 'gradlew').stat().st_mode & 0o111, 'gradlew 缺失执行位')
    print(f'开发提交 {manifest["sourceCommit"]} → {release}，{len(inputs)} 份输入一致')


def verify_manifest(aapt, apk):
    android = json.loads((ROOT / 'versions/manifest.json').read_text())['android']
    app = (ROOT / 'SpatialStudio/app/build.gradle.kts').read_text()
    package, = re.findall(r'^\s*applicationId\s*=\s*"([^"]+)"', app, re.MULTILINE)
    check(android['abi'] == [ABI], f'版本清单 ABI 与 {ABI} 不符')
    expected = (package, str(android['versionCode']), android['versionName'])
    badging = output(aapt, 'dump', 'badging', apk)
    identity = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.MULTILINE)
    check(identity and identity.groups() == expected, f'APK 包名或版本不匹配，预期 {expected}')
    manifest = output(aapt, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', apk)
    check('application-debuggable' not in badging and f'{package}.debugcache' not in manifest,
          'APK 开启了调试或引用 Debug 预加载包')
    check(re.search(r':extractNativeLibs\(0x[0-9a-f]+\)=true\b', manifest), '缺少 extractNativeLibs=true')
    resources = output(aapt, 'dump', 'resources', apk)
    check('raw/appcenter_download_ca' not in resources and 'xml/appcenter_network_security' not in resources,
          'APK 包含 Debug CA 或测试网络配置')
    print(f'{package} versionCode={android["versionCode"]} versionName={android["versionName"]}，非调试，提取原生库')


def verify_downloads(archive, group):
    # 直接从开发提交读取，不能依赖生产机留下的 environment-patch-asset 或本地缓存。
    selection = json.loads((ROOT / f'versions/{group}.json').read_text())
    patches, steps = [], []
    downloads = {'schemaVersion': 1, 'selection': selection, 'patches': patches}
    if group == 'environment-patches':
        downloads['rootfs'] = json.loads((ROOT / 'versions/rootfs-download.json').read_text())
        validate(downloads['rootfs']['artifact'])
    for identity in selection['selectedPatches']:
        recipe = ROOT / 'environment-patches' / identity
        row = {key: json.loads((recipe / file).read_text()) for key, file in (
            ('metadata', 'patch.json'), ('installPlan', 'install-plan.json'),
            ('progress', 'progress.json'), ('artifact', 'artifact.json'),
        )}
        validate(row['artifact'], verify_patch=True)
        patches.append(row)
        steps.append({'id': identity, 'steps': row['progress']['steps']})
    files = {'downloads.json': downloads, 'progress-plan.json': {'schemaVersion': 1, 'patches': steps}}
    prefix = f'assets/{group}/'
    check({name.removeprefix(prefix) for name in archive.namelist() if name.startswith(prefix)} == files.keys(),
          f'{prefix} 应只包含下载及进度清单')
    for name, expected in files.items():
        check(json.loads(archive.read(prefix + name)) == expected, f'{prefix}{name} 与开发仓选择、配方或发布清单不符')
    print(f'{group} → {selection["targetVersion"]}，下载及进度清单一致')


def verify_file(archive, entry, source):
    with archive.open(entry) as actual, source.open('rb') as expected:
        check(hashlib.file_digest(actual, 'sha256').digest() == hashlib.file_digest(expected, 'sha256').digest(),
              f'{entry} 与输入 {source} 不符')


def verify_resources(root, archive, readelf):
    names = archive.namelist()
    check(len(names) == len(set(names)), 'APK 存在重复 ZIP 条目')
    check(not any(re.fullmatch(r'META-INF/[^/]+\.(RSA|DSA|EC)', name, re.I) for name in names),
          '独立 Release APK 不应包含本地 v1 签名')
    with Path(archive.filename).open('rb') as apk:
        apk.seek(archive.start_dir - 16)
        check(apk.read(16) != b'APK Sig Block 42', '独立 Release APK 不应包含本地签名块')
    # 与 verify-apk-environment.py 保持相同的环境负载排除范围，另排除 Debug 专属输入。
    blocked = ('assets/rootfs/', 'assets/initial-apps/', 'assets/shared-fonts/', 'assets/chinese-ime/',
               'assets/credential-keyring/', 'assets/archives/', 'assets/third-party/libmpv/')
    for name in names:
        check(not name.startswith(blocked) and name not in {
            'assets/guest-base.tar.zst', 'assets/gpu-mesa.tar.zst', 'assets/xkb.tar.zst',
            'assets/appcenter/config.json', 'res/raw/appcenter_download_ca.pem',
        }, f'APK 包含预加载或 Debug 条目：{name}')
    for group in ('environment-patches', 'wine-patches'):
        verify_downloads(archive, group)

    assets = root / 'app/src/main/assets'
    for name in ('appcenter/public-catalog.json', 'appcenter/ota-origin.txt', 'guest-bin/spatial-wine',
                 'guest-bin/spatial-ime-helper.py', 'guest-bin/qt_frontend.py', 'spatial-environments.json',
                 'environment-samples.json', 'photo-depth-model.json'):
        verify_file(archive, 'assets/' + name, assets / name)
    for path in assets.rglob('*'):
        if path.suffix in ('.bundle', '.ktx', '.zst') or path.name.endswith('.scenes.json'):
            entry = 'assets/' + path.relative_to(assets).as_posix()
            verify_file(archive, entry, path)
            if path.suffix != '.json':
                check(archive.getinfo(entry).compress_type == zipfile.ZIP_STORED, f'需要原样存储：{entry}')
    for path in (assets / 'benchmark-kit').rglob('*'):
        entry = path.relative_to(assets)
        if path.is_file() and not any(part.startswith('.') for part in entry.parts):
            verify_file(archive, 'assets/' + entry.as_posix(), path)
    runtime = root / 'runtime-supervisor/src/main/assets'
    for folder, source, tools in [
        ('guest-bin', assets, ('guest-egl-probe', 'guest-vk-probe', 'guest-shm-client', 'guest-window-probe', 'package-service')),
        ('guest-tools', runtime, ('file-associations', 'mpris', 'address-monitor.so')),
        ('guest-preloads', runtime, ('wps-popup.so',)),
    ]:
        for tool in tools:
            path = source / folder / tool
            verify_file(archive, f'assets/{folder}/{tool}', path)
            check(re.search(r'Machine:\s+AArch64\b', output(readelf, '-h', path)), f'{tool} 不是 AArch64')
    audio = list((runtime / 'guest-audio').glob('*.zip'))
    check(len(audio) == 1, '独立工程应包含一份 Guest 音频 ZIP')
    audio_entry = 'assets/guest-audio/' + audio[0].name
    check([n for n in names if n.startswith('assets/guest-audio/')] == [audio_entry], 'Guest 音频 ZIP 名称或数量不符')
    verify_file(archive, audio_entry, audio[0])
    for module, name in [('app-catalog', 'curated-catalog.json'), ('app-catalog', 'catalog-translations.json'),
                         ('package-manager', 'candidate-apps.json')]:
        verify_file(archive, name, root / module / 'src/main/resources' / name)
    resources = ROOT / 'SpatialStudio/spatial-window-host/src/main/resources'
    for path in (resources / 'hand-gesture').iterdir():
        verify_file(archive, path.relative_to(resources).as_posix(), path)
    print('Guest 工具、应用目录、classpath 资源和手势模型一致')


def load_segments(header):
    return [line.split() for line in header.splitlines() if line.lstrip().startswith('LOAD ')]


def verify_elf(root, archive, readelf):
    prefix = f'lib/{ABI}/'
    libs = {name for name in archive.namelist() if name.startswith('lib/')}
    expected = {prefix + name for name in PROJECT_LIBS | AAR_LIBS}
    check(libs == expected, f'APK 原生库差异：缺少 {sorted(expected - libs)}，多出 {sorted(libs - expected)}')
    exports = {}
    for name in sorted(PROJECT_LIBS | AAR_LIBS):
        if name in PROJECT_LIBS:
            module = 'codec-bridge' if name == CODEC else 'app'
            source = root / module / 'src/main/jniLibs' / ABI / name
        else:
            source = root / 'app/build/intermediates/merged_native_libs/release/mergeReleaseNativeLibs/out' / prefix / name
        data = archive.read(prefix + name)
        header = output(readelf, '-W', '-h', '-l', '-', data=data)
        check(re.search(r'Machine:\s+AArch64\b', header), f'{name} 不是 AArch64')
        loads = load_segments(header)
        check(loads, f'{name} 缺少 PT_LOAD')
        # AGP strip 可改写节表及 ELF 头里的节表索引；只比较加载布局及映射内容。
        check(loads == load_segments(output(readelf, '-W', '-l', source)), f'{name} PT_LOAD 布局或对齐与输入不符')
        with source.open('rb') as stream, mmap.mmap(stream.fileno(), 0, access=mmap.ACCESS_READ) as original:
            for row in loads:
                if name == NATIVE:
                    check(int(row[-1], 16) == 0x4000, f'{name} LOAD 对齐不是 0x4000')
                offset, size = int(row[1], 16), int(row[4], 16)
                region = slice(max(offset, 64), offset + size)
                check(memoryview(data)[region] == memoryview(original)[region],
                      f'{name} 在 {row[1]} 的 PT_LOAD 内容与输入不符')
        if name == RUNTIME:
            print(f'SRT：{len(loads)} 个加载段与生产输入一致，起始地址 {loads[0][2]}，对齐 {loads[0][-1]}')
        if name in (NATIVE, CODEC):
            symbols = output(readelf, '--dyn-syms', '--wide', '-', data=data)
            exports[name] = set(re.findall(r'\bFUNC\s+GLOBAL\s+DEFAULT\s+\d+\s+(Java_com_zkwz_spatialstudio_\w+)', symbols))
    print(f'{ABI}：{len(PROJECT_LIBS)} 个项目原生文件、{len(AAR_LIBS)} 个 AAR 库，ELF 加载段一致')
    return exports


def native_methods(root, javap, exports):
    # 以同一 Release 的 R8 前 JVM 描述符为基准，包括 private 的 CodecPixels.pack。
    result = {}
    for module, owner, library in [('app', BRIDGE, NATIVE), ('compositor-host', COMPOSITOR, NATIVE),
                                   ('codec-bridge', PIXELS, CODEC)]:
        # KGP can relocate the Kotlin compiler output between versions. Never
        # substitute a debug class or an optimized class from another build.
        build = root / module / 'build'
        compiled = build / f'tmp/kotlin-classes/release/{owner}.class'
        if not compiled.is_file():
            compiled, = (path for path in build.rglob(f'{owner}.class')
                         if 'compileReleaseKotlin' in path.relative_to(build).parts)
        declarations = output(javap, '-p', '-s', compiled)
        methods = set(re.findall(r'\bnative \S+ (\w+)\([^\n]*\);\s+descriptor: (\S+)', declarations))
        check(methods, f'{owner} 没有 native 声明')
        prefix = 'Java_' + owner.replace('/', '_') + '_'
        actual = {symbol.removeprefix(prefix) for symbol in exports[library] if symbol.startswith(prefix)}
        difference = actual ^ {method for method, _ in methods}
        check(not difference, f'{library} 的 JNI 导出与 {owner} 声明不符：{sorted(difference)}')
        result[owner] = methods
    return result


def callback_methods():
    # 读取 Rust GetMethodID 实际使用的字面量，不把相近的 Kotlin 接口当成回调契约。
    source = ROOT / 'native/crates/native-bridge/src'
    result = {}
    for file, listener in [('lib.rs', BRIDGE + '$RootfsProgressListener'),
                           ('compositor_jni.rs', COMPOSITOR + '$CompositorListener')]:
        rust = (source / file).read_text()
        call = r'\.get_method_id\(\s*&?(?:listener_)?class\s*,\s*'
        methods = re.findall(call + r'jni_str!\(\s*"(on\w+)"\s*\)\s*,\s*jni_sig!\(\s*"([^"]+)"\s*\)', rust)
        check(methods and len(methods) == len(re.findall(call, rust)), f'{file} 无法完整解析 JNI 回调')
        result[listener] = set(methods)
    return result


def reflective_methods(archive):
    container = 'com/pico/spatial/core/container/'
    result = {
        'com/pico/spatial/ui/platform/SpatialAudioEffectPlayerImpl': {
            ('<init>', '(Landroid/view/View;)V'), ('cancel$platform_release', '()V'),
        },
        container + 'ContextExtKt': {
            ('retrieveSpatialContainer', f'(Landroid/app/Activity;)L{container}SpatialContainer;'),
            ('getSpatialContainerStateObservable', f'(Landroid/app/Activity;)L{container}SpatialContainerStateObservable;'),
        },
        container + 'SpatialContainer': {('getContainerId$spatialsdk_core_core', '()I')},
        'org/opencv/core/MatOfInt': {('<init>', '(J)V')},
        'org/opencv/core/CvException': {('<init>', '(Ljava/lang/String;)V')},
        'com/awxkee/jxlcoder/InvalidImageSizeException': {('<init>', '(Ljava/lang/String;)V')},
    }
    for exception in ('LockPixels', 'InvalidCompressionOption', 'JXLCoderCompression', 'InvalidJXL', 'InvalidColorSpace'):
        result[f'com/awxkee/jxlcoder/{exception}Exception'] = {('<init>', '()V')}
    # Woodstox 的服务实现通过 META-INF/services 实例化，不能只保留工厂类名。
    schema = 'org.codehaus.stax2.validation.XMLValidationSchemaFactory'
    for service in ('com.ctc.wstx.shaded.msv.relaxng_datatype.DatatypeLibraryFactory',
                    'javax.xml.stream.XMLEventFactory', 'javax.xml.stream.XMLInputFactory',
                    'javax.xml.stream.XMLOutputFactory', schema, schema + '.dtd', schema + '.relaxng', schema + '.w3c'):
        lines = archive.read('META-INF/services/' + service).decode().splitlines()
        providers = [line.partition('#')[0].strip() for line in lines]
        check(any(providers), f'{service} 缺少服务实现')
        for provider in filter(None, providers):
            result[provider.replace('.', '/')] = {('<init>', '()V')}
    return result


def verify_dex(dexdump, apk, natives, callbacks, reflection):
    # 流式读取所有 classes*.dex 的定义，不在字符串表或调用点里猜测类/方法是否存活。
    required = natives | callbacks | reflection
    listeners = {f'L{owner};': owner for owner in callbacks}
    implementations = set()
    found = {}
    with subprocess.Popen([dexdump, '-n', apk], stdout=subprocess.PIPE, text=True, errors='replace') as process:
        lines = cast(TextIO, process.stdout)
        for line in lines:
            if line.startswith('  Class descriptor'):
                owner = line.split("'")[1][1:-1]
                inspect = owner in required
            elif line.startswith('    #') and "'" in line:
                listener = listeners.get(line.split("'")[1])
                if listener:
                    implementations.add(listener)
                    required[owner] = callbacks[listener]
                    inspect = True
            elif line.startswith('      name ') and inspect:
                name = line.split("'")[1]
                descriptor = next(lines).split("'")[1]
                flags = next(lines).split('(')[1].split(')')[0].split()
                if (name, descriptor) not in required[owner]:
                    continue
                if owner in natives:
                    valid = 'NATIVE' in flags and 'STATIC' not in flags
                else:
                    visible = 'PUBLIC' in flags or (owner == 'org/opencv/core/MatOfInt' and 'PROTECTED' in flags)
                    valid = (visible and ('STATIC' in flags) == owner.endswith('/ContextExtKt')
                             and ('ABSTRACT' not in flags or owner in callbacks))
                if valid:
                    found.setdefault(owner, set()).add((name, descriptor))
        check(process.wait() == 0, 'dexdump 无法读取 APK')
    missing = [f'{owner}.{name}{signature}' for owner, methods in required.items()
               for name, signature in sorted(methods - found.get(owner, set()))]
    check(not missing, 'R8 后 DEX 缺失或访问标志不符：\n' + '\n'.join(missing))
    check(implementations == callbacks.keys(), f'R8 后没有回调实现：{callbacks.keys() - implementations}')
    print(f'R8 后 DEX：{sum(map(len, natives.values()))} 个 JNI 方法与导出、'
          f'{sum(map(len, callbacks.values()))} 个回调及实现、PICO 反射和 XML 服务签名一致')


def verification_tools():
    sdk = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT')
    java = os.getenv('JAVA_HOME')
    readelf = shutil.which('llvm-readelf')
    if sdk and java and readelf:
        return Path(sdk), Path(java), Path(readelf)
    sdk, ndk, java, _ = toolchain_values(load_config() if config_path().is_file() else None)
    return sdk, java, ndk / 'toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root', type=Path, help='已执行 assembleRelease 的独立工程根目录')
    root = parser.parse_args().root.resolve()
    verify_checkout(root)
    apks = list(root.glob('**/build/outputs/apk/**/*.apk'))
    check(len(apks) == 1 and apks[0].parent == root / 'app/build/outputs/apk/release',
          f'独立工程应只有 app 的一份 Release APK，实际：{apks}')
    apk = apks[0]
    check((root / 'app/build/outputs/mapping/release/mapping.txt').stat().st_size > 0, '缺少 Release R8 映射')
    sdk, java, readelf = verification_tools()
    candidates = [p for p in (sdk / 'build-tools').iterdir() if re.fullmatch(r'\d+(?:\.\d+)*', p.name)
                  and (p / 'aapt2').is_file() and (p / 'dexdump').is_file()]
    check(candidates, 'Android Build Tools 缺少 aapt2 或 dexdump')
    tools = max(candidates, key=lambda p: tuple(map(int, p.name.split('.'))))
    verify_manifest(tools / 'aapt2', apk)
    with zipfile.ZipFile(apk) as archive:
        verify_resources(root, archive, readelf)
        exports = verify_elf(root, archive, readelf)
        reflection = reflective_methods(archive)
    natives = native_methods(root, java / 'bin/javap', exports)
    verify_dex(tools / 'dexdump', apk, natives, callback_methods(), reflection)
    print(f'独立 Release APK 静态验收通过：{apk}')


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, KeyError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        sys.exit(f'独立 Release APK 验收失败：{error}')
