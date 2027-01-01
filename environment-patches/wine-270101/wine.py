"""Build Valve Wine's native Unix side and its ARM64X and WoW64 modules."""
import os
import shlex
import shutil
import subprocess

from inputs import RUNTIME, SYSROOT, WORK, run

SOURCE = WORK / 'src/wine'
TOOLS = WORK / 'wine-tools'
BUILD = WORK / 'wine-build'
TRIPLE = 'aarch64-linux-gnu'


def guest_environment():
    # Use the SBK cross compiler but link against a fixed glibc baseline, not the
    # rolling compiler image. Only the build tools run inside the producer.
    inc = SYSROOT / 'usr/include'
    lib = SYSROOT / 'usr/lib' / TRIPLE
    gcc = TRIPLE + '-gcc'
    internal = subprocess.check_output([gcc, '-print-file-name=include'], text=True).strip()
    args = [gcc, f'--sysroot={SYSROOT}', '-nostdinc', '-isystem', internal,
            '-isystem', str(inc / TRIPLE), '-isystem', str(inc), f'-B{lib}/', f'-L{lib}']
    wrapper = SYSROOT / 'cc'
    wrapper.write_text('#!/bin/sh\nexec ' + shlex.join(args) + ' "$@"\n')
    wrapper.chmod(0o755)
    return dict(os.environ, CC=str(wrapper), CFLAGS=f'-O2 -ffile-prefix-map={WORK}=.',
                CROSSCFLAGS=f'-O2 -ffile-prefix-map={WORK}=.',
                LDFLAGS=f'-Wl,-rpath-link,{lib},-rpath-link,{lib}/pulseaudio',
                PKG_CONFIG='pkg-config', PKG_CONFIG_PATH='',
                PKG_CONFIG_LIBDIR=f'{lib}/pkgconfig:{SYSROOT}/usr/share/pkgconfig',
                PKG_CONFIG_SYSROOT_DIR=str(SYSROOT), WAYLAND_SCANNER=shutil.which('wayland-scanner'))


def configure(jobs):
    run('autoreconf', '-f', cwd=SOURCE)
    run('dlls/winevulkan/make_vulkan', '-x', 'vk.xml', '-X', 'video.xml', cwd=SOURCE,
        env=dict(os.environ, XDG_CACHE_HOME=str(WORK / 'cache')))
    run('tools/make_specfiles', cwd=SOURCE)
    TOOLS.mkdir(exist_ok=True)
    run(SOURCE / 'configure', '--enable-win64', '--without-mingw', '--disable-tests', '--without-x', cwd=TOOLS)
    # wrc locates locale.nls relative to its own tools directory, not BUILD.
    run('make', f'-j{jobs}', '__tooldeps__', 'nls/all', cwd=TOOLS)
    BUILD.mkdir(exist_ok=True)
    run(SOURCE / 'configure', '--build=x86_64-pc-linux-gnu', '--host=' + TRIPLE,
        '--with-wine-tools=' + str(TOOLS), '--with-mingw=clang',
        '--enable-archs=arm64ec,aarch64,i386,x86_64', '--disable-tests', '--without-x',
        '--with-wayland', '--with-vulkan', '--with-opengl', '--with-alsa', '--with-pulse',
        '--with-dbus', '--with-freetype', '--with-fontconfig', '--with-gnutls',
        '--prefix=/wine', '--libdir=/wine/lib', cwd=BUILD, env=guest_environment())


def build(jobs):
    if not (BUILD / 'Makefile').exists():
        configure(jobs)
    # Valve carries protocol.def changes outside the committed generated headers.
    run('tools/make_requests', cwd=SOURCE)
    run('make', f'-j{jobs}', 'install-lib', 'DESTDIR=' + str(RUNTIME), cwd=BUILD, env=guest_environment())
    dest = RUNTIME / 'licenses/wine'
    dest.mkdir(exist_ok=True, parents=True)
    for notice in ('LICENSE', 'COPYING.LIB', 'AUTHORS'):
        shutil.copyfile(SOURCE / notice, dest / notice)
