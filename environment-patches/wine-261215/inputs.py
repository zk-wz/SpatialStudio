"""Pinned build inputs for the independent Wine capability (SBK Linux image)."""
import hashlib
import json
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = HERE / 'workspace'
LOCK = json.loads((HERE / 'inputs/runtime-sources.json').read_text())


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def fetch(cache, row):
    target = cache / row['filename']

    def verify(path):
        if path.is_symlink() or not path.is_file() or path.stat().st_size != row['size']:
            raise ValueError(f'Invalid input: {path}')
        with path.open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != row['sha256']:
                raise ValueError(f'Wrong SHA-256: {path}')

    if target.exists():
        verify(target)
    else:
        with tempfile.TemporaryDirectory(dir=cache) as temporary:
            part = Path(temporary) / target.name
            try:
                run('curl', '-fLSs', '--retry', '2', '-o', part, row['url'])
            except subprocess.CalledProcessError:
                if 'apiAssetUrl' not in row:
                    raise
                run('curl', '-fLSs', '-H', 'Accept: application/octet-stream', '-o', part, row['apiAssetUrl'])
            verify(part)
            os.replace(part, target)
    return target


def clean(directory):
    if directory.exists():
        shutil.rmtree(directory)
    directory.mkdir(parents=True)


def extract(archive, dest, *options):
    clean(dest)
    run('tar', '-xf', archive, '-C', dest, '--strip-components=1', *options)


def pipe(first, second):
    with subprocess.Popen(first, stdout=subprocess.PIPE) as source:
        run(*second, stdin=source.stdout)
        if source.wait():
            raise subprocess.CalledProcessError(source.returncode, first)


def unpack_source(cache, name, row):
    source = WORK / name
    extract(fetch(cache, row), source, *(['--exclude=*/roms/*'] if name == 'qemu' else []))
    for patch in row['patches']:
        run('patch', '--forward', '--batch', '--fuzz=0', '--no-backup-if-mismatch',
            '-p1', '-d', source, '-i', ROOT / patch)


def toolchain(arch, triple, prefix):
    # Both the native Unix modules and the guest ICD must use Debian's ABI,
    # not the newer glibc or libstdc++ from the rolling build image.
    root = WORK / arch
    (root / 'lib').symlink_to('usr/lib')
    lib = root / 'usr/lib' / triple
    inc = root / 'usr/include'
    if arch == 'amd64':
        (root / 'lib64').symlink_to('usr/lib64')
        (root / 'usr/share/wayland-protocols').symlink_to('/usr/share/wayland-protocols')
    internal = subprocess.check_output([prefix + 'gcc', '-print-file-name=include'], text=True).strip()
    flags = [f'--sysroot={root}', '-nostdinc', '-isystem', internal, '-isystem', str(inc / triple),
             '-isystem', str(inc), f'-B{lib}/', f'-L{lib}', f'-L{root}/usr/lib/gcc/{triple}/14']
    for name, compiler in (('cc', 'gcc'), ('cxx', 'g++')):
        args = [prefix + compiler]
        if name == 'cxx' and arch == 'amd64':
            args += ['-nostdinc++', '-isystem', str(inc / 'c++/14'), '-isystem', str(inc / triple / 'c++/14')]
        suffix = ' -UNDEBUG' if arch == 'arm64' else ''
        script = root / name
        script.write_text('#!/bin/sh\nexec ' + shlex.join(args + flags) + ' "$@"' + suffix + '\n')
        script.chmod(0o755)
    pc = root / 'pkg-config'
    search = str(lib / 'pkgconfig') + (':/usr/share/pkgconfig' if arch == 'amd64' else '')
    pc.write_text('#!/bin/sh\nunset PKG_CONFIG_PATH\nexport PKG_CONFIG_SYSROOT_DIR=' + shlex.quote(str(root)) +
                  '\nexport PKG_CONFIG_LIBDIR=' + shlex.quote(search) + '\nexec pkg-config "$@"\n')
    pc.chmod(0o755)


def prepare(cache):
    cache.mkdir(parents=True, exist_ok=True)
    for arch in ('amd64', 'arm64'):
        clean(WORK / arch)
    for row in LOCK['developmentPackages']:
        deb = fetch(cache, row)
        for arch in ('amd64', 'arm64'):
            if deb.name.endswith((f'_{arch}.deb', '_all.deb')):
                pipe(['bsdtar', '-xOf', deb, 'data.tar.*'], ['bsdtar', '-xf', '-', '-C', WORK / arch, './usr'])
    toolchain('arm64', 'aarch64-linux-gnu', 'aarch64-linux-gnu-')
    toolchain('amd64', 'x86_64-linux-gnu', '')
    for name, row in [('qemu', LOCK['qemu']), ('wine-source', LOCK['wineSource']), ('mesa', LOCK['graphics']['mesa'])]:
        unpack_source(cache, name, row)
    for row in LOCK['qemuBuildWheels']:
        shutil.copyfile(fetch(cache, row), WORK / 'qemu/python/wheels' / row['filename'])
    runtime = WORK / 'runtime'
    clean(runtime)
    # Only the existing private x86 sysroot is reused, not its Wine, QEMU, ICD or DXVK.
    pipe(['tar', '-xOf', fetch(cache, LOCK['runtimeDependencies']), 'payload/wine-runtime.tar.zst'],
         ['tar', '--zstd', '-xf', '-', '-C', runtime, './x86'])
    extract(fetch(cache, LOCK['wineDistribution']), runtime / 'wine')
    extract(fetch(cache, LOCK['graphics']['dxvk']), runtime / 'dxvk')
    for directory, name in [('bin', 'wineserver'), ('lib/wine/x86_64-unix', 'wine'),
                            ('lib/wine/x86_64-unix', 'wine-preloader')]:
        loader = runtime / 'wine' / directory / name
        loader.rename(loader.with_suffix('.real'))
    for path in ['qemu/COPYING', 'qemu/COPYING.LIB', 'wine-source/LICENSE', 'wine-source/COPYING.LIB',
                 'wine-source/AUTHORS', 'mesa/docs/license.rst']:
        source = WORK / path
        shutil.copyfile(source, runtime / (path.split('/')[0] + '-' + source.name))
    shutil.copytree(WORK / 'mesa/licenses', runtime / 'mesa-licenses')
    shutil.copyfile(fetch(cache, LOCK['graphics']['dxvkLicense']), runtime / 'DXVK-LICENSE')
    for name in ('qemu-build', 'wine-build', 'mesa-build'):
        clean(WORK / name)
