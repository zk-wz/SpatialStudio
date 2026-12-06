"""Private amd64 client for the released Wine 11.21 WoW64 Unix ABI; no new Wine tree."""
import json
from pathlib import Path
import subprocess

HERE = Path(__file__).resolve().parent
LAUNCHER = HERE.parents[1] / 'environment-patches/wine-261112-3/launcher.py'
RECIPES = (HERE / 'prepare.py', HERE / 'packages.json', HERE / 'alsa.conf',
           HERE / 'audio.inf', HERE / 'launcher.patch', LAUNCHER)
LIB = 'usr/lib/x86_64-linux-gnu/'
MODULES = ('protocol-native', 'client-node', 'adapter', 'metadata', 'session-manager')
SPA = ('support/libspa-support', 'audioconvert/libspa-audioconvert')
FILES = {
    'pipewire-alsa': {f'alsa-lib/libasound_module_{kind}_pipewire.so': f'alsa/libasound_module_{kind}_pipewire.so' for kind in ('pcm', 'ctl')},
    'libpipewire-0.3-modules': {f'pipewire-0.3/libpipewire-module-{mod}.so': f'modules/libpipewire-module-{mod}.so' for mod in MODULES},
    'libspa-0.2-modules': {f'spa-0.2/{mod}.so': f'spa/{mod}.so' for mod in SPA},
    **{package: {soname: 'lib/' + soname} for package, soname in (
        ('libpipewire-0.3-0t64', 'libpipewire-0.3.so.0'), ('libasound2t64', 'libasound.so.2'),
        ('libselinux1', 'libselinux.so.1'), ('libpcre2-8-0', 'libpcre2-8.so.0'))},
}


def identity_inputs():
    return b''.join(path.read_bytes() for path in RECIPES)


def add_files(put, prefix, deb_archive):
    lock = json.loads((HERE / 'packages.json').read_bytes())
    for filename, object_id in lock['packages'].items():
        package = filename.split('_')[0]
        with deb_archive(filename, object_id, lock['source']) as deb:
            for src, dest in FILES[package].items():
                with deb.extractfile('./' + LIB + src) as stream:
                    put('wine/' + dest, stream.read())
            with deb.extractfile(f'./usr/share/doc/{package}/copyright') as stream:
                put('wine/licenses/' + package + '.copyright', stream.read())
    put('wine/packages.json', (HERE / 'packages.json').read_bytes())
    put('wine/audio.inf', (HERE / 'audio.inf').read_bytes())
    put('wine/alsa.conf', (HERE / 'alsa.conf').read_bytes().replace(b'@PREFIX@', prefix.encode()))
    launcher = subprocess.check_output(['patch', '--batch', '--fuzz=0', '--silent', '--output=-',
                                        LAUNCHER, HERE / 'launcher.patch'])
    put('bin/spatial-wine', launcher.replace(b'@PREFIX@', prefix.encode()))
