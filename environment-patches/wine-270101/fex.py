"""Build Proton's two Windows FEX frontends and their AArch64 Wine UnixLibs."""
import json
import shutil

from inputs import HERE, WORK, RUNTIME, run


_SOURCE = WORK / 'src/fex'


def _licenses():
    dest = RUNTIME / 'licenses/fex'
    for name in (
        'LICENSE', 'External/cephes/LICENSE', 'External/tiny-json/LICENSE',
        'External/fmt/LICENSE', 'External/range-v3/LICENSE.txt',
        'External/rpmalloc/LICENSE', 'External/rpmalloc/UNLICENSE',
        'External/unordered_dense/LICENSE', 'External/xxhash/LICENSE',
        'Source/Common/cpp-optparse/LICENSE',
    ):
        (dest / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(_SOURCE / name, dest / name)

    # SoftFloat carries the BSD notice in its headers, not a separate license file.
    header = _SOURCE / 'External/SoftFloat-3e/include/SoftFloat-3e/softfloat.h'
    notice = header.read_text().split('*/', 1)[0] + '*/\n'
    (dest / 'SoftFloat-3e.txt').write_text(notice)
    for group in ('Common/CRT/Musl', 'include'):
        directory = _SOURCE / 'Source/Windows' / group
        notices = {line.removeprefix('// ') for path in directory.rglob('*.[ch]')
                   for line in path.read_text().splitlines() if line.startswith('// SPDX-')}
        (dest / f'{directory.name}.txt').write_text('\n'.join(sorted(notices)) + '\n')


def build(jobs: int):
    wine = RUNTIME / 'wine/lib/wine'
    windows = wine / 'aarch64-windows'
    windows.mkdir(parents=True, exist_ok=True)
    revision = json.loads((HERE / 'fex.json').read_text())['fex'][1]
    for arch, target in (('aarch64', 'wow64fex'), ('arm64ec', 'arm64ecfex')):
        out = WORK / f'fex-{arch}-build'
        run('cmake', '-S', _SOURCE, '-B', out, '-G', 'Ninja', '-DCMAKE_BUILD_TYPE=Release',
            f'-DCMAKE_TOOLCHAIN_FILE={_SOURCE}/Data/CMake/toolchain_mingw.cmake',
            f'-DMINGW_TRIPLE={arch}-w64-mingw32', '-DCMAKE_TRY_COMPILE_PLATFORM_VARIABLES=MINGW_TRIPLE',
            '-DENABLE_FEXCORE_PROFILER=ON', '-DENABLE_LTO=OFF', '-DBUILD_TESTING=OFF',
            '-DTUNE_CPU=none', '-DRANGES_NATIVE=OFF', '-DBUILD_STEAM_SUPPORT=ON',
            '-DOVERRIDE_VERSION=FEX-2610', f'-DOVERRIDE_HASH={revision[:7]}')
        # The full Runtime install also pulls in FEXOfflineCompiler. Keep only the
        # DLL after the upstream POST_BUILD step marks it as a Wine builtin.
        run('ninja', '-C', out, '-j', str(jobs), target)
        run('cmake', '-E', 'copy_if_different', out / f'Bin/lib{target}.dll', windows)

    out = WORK / 'fex-unixlib-build'
    run('cmake', '-S', _SOURCE / 'Source/Windows/UnixLib', '-B', out, '-G', 'Ninja',
        '-DCMAKE_BUILD_TYPE=Release', '-DCMAKE_SYSTEM_NAME=Linux', '-DCMAKE_SYSTEM_PROCESSOR=aarch64',
        '-DCMAKE_CXX_COMPILER=aarch64-linux-gnu-g++', f'-DCMAKE_INSTALL_LIBDIR={wine}/aarch64-unix')
    run('ninja', '-C', out, '-j', str(jobs), 'wow64fex_unixlib', 'arm64ecfex_unixlib')
    run('cmake', '--install', out, '--component', 'Runtime')
    _licenses()
