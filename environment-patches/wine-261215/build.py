#!/usr/bin/env python3
"""Build Wine, the patched linux-user emulator and KGSL ICD without a device or prefix."""
import argparse
import json
import os
from pathlib import Path
import shlex

from inputs import HERE, LOCK, WORK, prepare, run

RUNTIME = WORK / 'runtime'
X86 = RUNTIME / 'x86/usr/lib/x86_64-linux-gnu'


def environment(arch):
    root = WORK / arch
    return dict(os.environ, CC=str(root / 'cc'), CXX=str(root / 'cxx'), PKG_CONFIG=str(root / 'pkg-config'))


def qemu(jobs):
    source = WORK / 'qemu'
    build = WORK / 'qemu-build'
    if (source / 'VERSION').read_text().strip() != LOCK['qemu']['version']:
        raise ValueError('Unexpected QEMU release')
    env = environment('arm64')
    env.update(AR='aarch64-linux-gnu-gcc-ar', NM='aarch64-linux-gnu-gcc-nm',
               RANLIB='aarch64-linux-gnu-gcc-ranlib', READELF='readelf')
    if not (build / 'build.ninja').is_file():
        run(source / 'configure', '--target-list=x86_64-linux-user', '--disable-system', '--static',
            '--enable-pie', '--cpu=aarch64', '--cross-prefix=aarch64-linux-gnu-', '--disable-docs',
            '--disable-tools', '--disable-guest-agent', '--disable-plugins', '--disable-capstone',
            '--disable-bsd-user', '--disable-download', '--disable-rust', '--disable-werror',
            '--disable-lto', cwd=build, env=env)
    options = {o['name']: o['value'] for o in json.loads((build / 'meson-info/intro-buildoptions.json').read_text())}
    required = {'optimization': '2', 'b_lto': False, 'b_ndebug': 'false', 'debug_tcg': False, 'debug_mutex': False}
    if not required.items() <= options.items():
        raise ValueError('Unexpected QEMU build options')
    run('ninja', '-C', build, '-j', str(jobs), 'qemu-x86_64', env=env)
    run('install', '-s', '--strip-program=aarch64-linux-gnu-strip', build / 'qemu-x86_64', RUNTIME / 'qemu-x86_64')


def wine(jobs):
    build = WORK / 'wine-build'
    env = environment('amd64')
    usr = WORK / 'amd64/usr'
    lib = usr / 'lib/x86_64-linux-gnu'
    env.update(DBUS_CFLAGS=f'-I{usr}/include/dbus-1.0 -I{lib}/dbus-1.0/include',
               DBUS_LIBS=f'-L{lib} -ldbus-1', LDFLAGS=f'-Wl,-rpath-link,{X86},-rpath-link,{X86}/pulseaudio')
    if not (build / 'Makefile').is_file():
        run(WORK / 'wine-source/configure', '--enable-win64', '--without-mingw', '--disable-tests',
            '--without-x', '--without-freetype', '--with-pulse', '--with-dbus', cwd=build, env=env)
    if '#define SONAME_LIBDBUS_1 "libdbus-1.so.3"' not in (build / 'include/config.h').read_text():
        raise ValueError('mountmgr lacks D-Bus support')
    modules = ['dlls/ntdll/ntdll.so', 'dlls/mountmgr.sys/mountmgr.so', 'dlls/winepulse.drv/winepulse.so']
    run('make', f'-j{jobs}', *modules, cwd=build, env=env)
    run('install', '-s', *(build / module for module in modules), RUNTIME / 'wine/lib/wine/x86_64-unix')


def mesa(jobs):
    build = WORK / 'mesa-build'
    env = environment('amd64')
    # Meson requires the scanner version to match libwayland-client exactly.
    # Keep Debian's libxml2 and loader private to this build tool.
    # Only shadow the scanner. The sysroot also contains a pkg-config wrapper
    # that delegates to the host binary via PATH.
    scanner = WORK / 'scanner-bin/wayland-scanner'
    scanner.parent.mkdir(exist_ok=True)
    command = [str(RUNTIME / 'x86/lib64/ld-linux-x86-64.so.2'), '--library-path', str(X86),
               str(WORK / 'amd64/usr/bin/wayland-scanner')]
    scanner.write_text('#!/bin/sh\nexec ' + shlex.join(command) + ' "$@"\n')
    scanner.chmod(0o755)
    env['PATH'] = str(scanner.parent) + os.pathsep + env['PATH']
    if not (build / 'build.ninja').is_file():
        run('meson', 'setup', build, WORK / 'mesa', '--wrap-mode=nodownload', '--buildtype=release',
            '-Dplatforms=wayland', '-Dvulkan-drivers=freedreno', '-Dfreedreno-kmds=kgsl',
            '-Dgallium-drivers=', '-Degl=disabled', '-Dglx=disabled', '-Dgbm=disabled', '-Dllvm=disabled',
            '-Dlibunwind=disabled', '-Dspirv-tools=disabled', '-Dgallium-va=disabled', '-Dvideo-codecs=',
            '-Dbuild-tests=false', env=env)
    directory = Path('src/freedreno/vulkan')
    driver = directory / 'libvulkan_freedreno.so'
    icd = directory / 'freedreno_icd.x86_64.json'
    run('ninja', '-C', build, '-j', str(jobs), driver, icd, env=env)
    gpu = RUNTIME / 'gpu'
    gpu.mkdir(exist_ok=True)
    run('install', '-s', build / driver, gpu / driver.name)
    manifest = json.loads((build / icd).read_text())
    version = json.loads((HERE / 'patch.json').read_text())['version']
    manifest['ICD']['library_path'] = f'/opt/spatial-wine/versions/{version}/runtime/gpu/{driver.name}'
    (gpu / 'turnip.json').write_text(json.dumps(manifest, indent=2) + '\n')


def main():
    stages = {'qemu': qemu, 'wine': wine, 'mesa': mesa}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, default=WORK / 'downloads')
    parser.add_argument('--jobs', type=int, default=2)
    parser.add_argument('--stage', choices=['prepare', *stages, 'package'])
    args = parser.parse_args()
    if args.jobs < 1:
        parser.error('--jobs must be positive')
    if args.stage in (None, 'prepare'):
        prepare(args.cache)
    for stage, build in stages.items():
        if args.stage in (None, stage):
            build(args.jobs)
    if args.stage in (None, 'package'):
        from package import package
        package(RUNTIME)


if __name__ == '__main__':
    main()
