#!/usr/bin/env python3
"""Compile the pinned upstream source, or explicitly import the tested publish tree."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import os
import urllib.request

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]


def validate_publish(path):
    if path.is_symlink() or not (path / 'osu!').is_file() or not (path / 'osu!.runtimeconfig.json').is_file():
        raise ValueError('Missing self-contained osu! publish tree')
    count = 0
    for entry in path.rglob('*'):
        if entry.is_symlink() or not entry.resolve().is_relative_to(path.resolve()):
            raise ValueError('Redirected publish member')
        if not entry.is_file():
            if not entry.is_dir():
                raise ValueError('Special publish member')
            continue
        with entry.open('rb') as stream:
            header = stream.read(20)
        if header[:4] == b'\x7fELF':
            if header[4:6] != b'\x02\x01' or int.from_bytes(header[18:20], 'little') != 183:
                raise ValueError('Expected Linux ARM64 ELF')
            count += 1
    if count < 20:
        raise ValueError('Incomplete native runtime')
    return count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('version')
    parser.add_argument('--reuse-publish', type=Path)
    args = parser.parse_args()
    lock = json.loads((HERE / 'versions' / (args.version + '.json')).read_text())
    work = HERE / 'workspace' / args.version
    build = work / 'build'
    product = build / 'app'
    build.mkdir(parents=True, exist_ok=True)
    receipt = build / 'publish-origin.json'
    if args.reuse_publish:
        original = (ROOT / args.reuse_publish).resolve()
        if not original.is_relative_to((HERE / 'workspace').resolve()):
            raise ValueError('Imported publish must stay in the application workspace')
        validate_publish(original)
        if product.exists() or receipt.exists():
            raise ValueError('Imported publish already exists; do not overwrite')
        shutil.copytree(original, product)
        for name in ['launch-native.py', 'preflight.py', 'preflight-result.json']:
            (product / name).unlink(missing_ok=True)
        receipt.write_text(json.dumps(dict(source=lock['source'], origin='explicitly imported tested ARM64 publish')))
    elif not receipt.exists():
        dotnet = shutil.which('dotnet') or str(Path.home() / '.dotnet/dotnet')
        sdk = subprocess.check_output([dotnet, '--version'], text=True).strip()
        if sdk != lock['build']['sdkVersion']:
            raise ValueError('Use the pinned .NET SDK ' + lock['build']['sdkVersion'])
        env = os.environ.copy()
        icu = build / 'host-icu'
        icu.mkdir(exist_ok=True)
        for library in (ROOT / 'tools/arch-host/usr/lib').glob('libicu*.so.*'):
            if library.is_file():
                link = icu / library.name
                if not link.exists():
                    link.symlink_to(library.resolve())
        if list(icu.iterdir()):
            env['LD_LIBRARY_PATH'] = str(icu)
        subprocess.run([dotnet, 'publish', str(work / 'source/osu.Desktop/osu.Desktop.csproj'), '-c', 'Release', '-r', 'linux-arm64', '--self-contained', 'true', '-o', str(product), '-p:PublishReadyToRun=false', '-p:RunAnalyzers=false', '--nologo'], env=env, check=True)
        receipt.write_text(json.dumps(dict(source=lock['source'], origin='source build', sdk=sdk)))
    if json.loads(receipt.read_text())['source'] != lock['source']:
        raise ValueError('Cached publish belongs to another source version')
    native_count = validate_publish(product)
    shutil.copyfile(HERE / 'launch.py', product / 'launch.py')
    desktop = build / 'applications/osu-arm64-trial.desktop'
    desktop.parent.mkdir(exist_ok=True)
    desktop.write_text('[Desktop Entry]\nType=Application\nName=osu! lazer\nComment=An open-source rhythm game\nExec=/usr/bin/python3 /usr/lib/osu-lazer/launch.py\nTryExec=/usr/lib/osu-lazer/osu!\nIcon=osu-lazer\nTerminal=false\nCategories=Game;\n')
    icons = build / 'icons'
    icons.mkdir(exist_ok=True)
    source = work / 'source'
    if source.is_dir():
        icon, license_file = source / 'assets/lazer.png', source / 'LICENCE'
    else:
        origin = HERE / 'workspace/2026.1005.0-native1/source/ppy-osu-9a10d93'
        icon, license_file = origin / 'assets/lazer.png', origin / 'LICENCE'
    shutil.copyfile(icon, icons / 'osu-lazer.png')
    notices = build / 'licenses'
    notices.mkdir(exist_ok=True)
    shutil.copyfile(license_file, notices / 'LICENCE')
    shutil.copyfile(HERE / 'THIRD-PARTY-NOTICES.txt', notices / 'THIRD-PARTY-NOTICES.txt')
    for filename in ['LICENSE.TXT', 'THIRD-PARTY-NOTICES.TXT']:
        cached = Path.home() / '.nuget/packages/microsoft.netcore.app.runtime.linux-arm64/10.0.0' / filename
        if cached.is_file():
            shutil.copyfile(cached, notices / ('dotnet-' + filename))
        else:
            remote = 'https://raw.githubusercontent.com/dotnet/runtime/v10.0.0/' + filename
            with urllib.request.urlopen(remote, timeout=45) as response:
                (notices / ('dotnet-' + filename)).write_bytes(response.read())
    (work / 'toolchain.json').write_text(json.dumps(dict(sdk=lock['build']['sdkVersion'], target='linux-arm64', selfContained=True, nativeLibraries=native_count)))


if __name__ == '__main__':
    main()
