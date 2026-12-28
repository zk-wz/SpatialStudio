#!/usr/bin/env python3
"""Build the private headless PipeWire payload from fixed upstream Debian packages."""
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CACHE = ROOT / 'downloads/guest-audio'
OUTPUT = ROOT / 'SpatialStudio/runtime-supervisor/build/generated/guest-audio/guest-audio'
LIB = 'usr/lib/aarch64-linux-gnu/'
PW = 'libpipewire-0.3.so.0'
MODULES = ('protocol-native', 'access', 'metadata', 'spa-node-factory', 'client-node', 'adapter',
           'link-factory', 'session-manager', 'pipe-tunnel', 'protocol-pulse')
SPA = ('support/libspa-support', 'audioconvert/libspa-audioconvert', 'audiomixer/libspa-audiomixer')
FILES = {
    'pipewire-bin': {'usr/bin/pipewire': 'bin/pipewire',
                     **{f'usr/bin/{cmd}': f'bin/client/{cmd}' for cmd in ('pw-dump', 'pw-cli')}},
    'libpipewire-0.3-0t64': {LIB + PW: 'client-lib/' + PW},
    'libpipewire-0.3-modules': {LIB + f'pipewire-0.3/libpipewire-module-{m}.so': f'modules/libpipewire-module-{m}.so' for m in MODULES},
    'libspa-0.2-modules': {LIB + f'spa-0.2/{m}.so': f'spa/{m}.so' for m in SPA},
    'pipewire-media-session': {'usr/bin/pipewire-media-session': 'bin/pipewire-media-session'},
    'pipewire-alsa': {**{LIB + f'alsa-lib/libasound_module_{m}_pipewire.so': f'alsa/libasound_module_{m}_pipewire.so' for m in ('pcm', 'ctl')},
                      **{f'usr/share/alsa/alsa.conf.d/{c}.conf': f'alsa/{c}.conf' for c in ('50-pipewire', '99-pipewire-default')}},
    'gstreamer1.0-pipewire': {LIB + 'gstreamer-1.0/libgstpipewire.so': 'gstreamer-1.0/libgstpipewire.so'},
    'libasound2t64': {LIB + 'libasound.so.2': 'policy-lib/libasound.so.2'},
    'libselinux1': {LIB + 'libselinux.so.1': 'protocol-lib/libselinux.so.1'},
    'base-files': {f'usr/share/common-licenses/{name}': f'licenses/{name}' for name in ('LGPL-2.1', 'GPL-2', 'GPL-3')},
}


def deb_archive(filename, object_id, source):
    package = CACHE / filename
    if not package.is_file():
        partial = package.with_suffix('.part')
        subprocess.run(['curl', '-fLsS', '--retry', '2', '-o', partial, source + object_id], check=True)
        partial.replace(package)
    data = subprocess.check_output(['ar', 'p', package, 'data.tar.xz'])
    return tarfile.open(fileobj=io.BytesIO(data), mode='r:xz')


def compile_clients(stage, lock, prefix):
    for name, object_id in lock['headers'].items():
        with deb_archive(name, object_id, lock['source']) as deb:
            for member in deb:
                if member.isfile() and member.name.startswith('./usr/include/'):
                    dst = stage / member.name
                    dst.parent.mkdir(parents=True, exist_ok=True)
                    dst.write_bytes(deb.extractfile(member).read())
    inc = stage / 'usr/include'
    for name in ('ready', 'microphone'):
        subprocess.run(['zig', 'cc', '-target', 'aarch64-linux-gnu.2.38', '-O2', '-s',
                        '-fPIE', '-pie', '-I' + str(inc / 'pipewire-0.3'), '-I' + str(inc / 'spa-0.2'),
                        HERE / f'{name}.c', stage / 'client-lib' / PW, '-Wl,-rpath,' + prefix + '/client-lib',
                        '-o', stage / f'bin/spatial-audio-{name}'], check=True)


def runpath(dest, prefix):
    # Only private binaries/plugins get these lookup paths. Never expose policy/SELinux
    # libraries to the application's loader; client-lib contains exactly one SONAME.
    path = prefix + '/client-lib'
    if dest == 'bin/pipewire-media-session':
        return path + ':' + prefix + '/policy-lib'
    if dest == 'modules/libpipewire-module-protocol-native.so':
        return path + ':' + prefix + '/protocol-lib'
    # Some released launchers (e.g. osu!) replace LD_LIBRARY_PATH. dlopen of
    # the default PCM must still resolve its PipeWire client, not a Pulse PCM.
    if dest.startswith('bin/client/') or (dest.startswith(('alsa/', 'gstreamer-1.0/')) and dest.endswith('.so')):
        return '/usr/lib:' + path
    if dest == 'bin/pipewire' or dest.startswith('modules/'):
        return path
    return None


def main():
    sys.dont_write_bytecode = True
    spec = importlib.util.spec_from_file_location('wine_audio', HERE.parent / 'wine-audio/prepare.py')
    wine = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(wine)
    recipes = ('packages.json', 'pipewire.conf', 'client.conf', 'media-session.conf', 'alsa.conf', 'session.sh')
    inputs = {name: (HERE / name).read_bytes() for name in recipes}
    # This identity selects the immutable installation; it is not a device integrity gate.
    identity = hashlib.sha256(Path(__file__).read_bytes() + (HERE / 'ready.c').read_bytes() + (HERE / 'microphone.c').read_bytes() +
                              b''.join(inputs.values()) + wine.identity_inputs()).hexdigest()[:20]
    prefix = '/run/spatialdesktop/guest-audio/' + identity
    lock = json.loads(inputs['packages.json'])
    CACHE.mkdir(parents=True, exist_ok=True)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    building = OUTPUT.parent / 'guest-audio.zip.part'
    with tempfile.TemporaryDirectory() as temp, zipfile.ZipFile(building, 'w', zipfile.ZIP_DEFLATED) as archive:
        stage = Path(temp)

        def put(name, data):
            info = zipfile.ZipInfo(name)
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)

        for filename, object_id in lock['packages'].items():
            name = filename.split('_')[0]
            files = dict(FILES[name])
            if name != 'base-files':
                files[f'usr/share/doc/{name}/copyright'] = f'licenses/{name}.copyright'
            with deb_archive(filename, object_id, lock['source']) as deb:
                for src, dest in files.items():
                    # Resolve Debian symlinks to regular APK asset bytes at the requested SONAME.
                    with deb.extractfile('./' + src) as stream:
                        data = stream.read()
                    rpath = runpath(dest, prefix)
                    if rpath or dest == 'client-lib/' + PW:
                        target = stage / dest
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_bytes(data)
                        if rpath:
                            subprocess.run(['patchelf', '--set-rpath', rpath, target], check=True)
                            data = target.read_bytes()
                    put(dest, data)
        compile_clients(stage, lock, prefix)
        for binary in ('bin/spatial-audio-ready', 'bin/spatial-audio-microphone'):
            put(binary, (stage / binary).read_bytes())
        for name, body in inputs.items():
            put(name, body.replace(b'@PREFIX@', prefix.encode()) if name == 'alsa.conf' else body)
        wine.add_files(put, prefix, deb_archive)
    building.replace(OUTPUT / (identity + '.zip'))
    for old in OUTPUT.glob('*.zip'):
        if old.stem != identity:
            old.unlink()


if __name__ == '__main__':
    main()
