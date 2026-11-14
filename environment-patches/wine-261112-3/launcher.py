#!/usr/bin/python3
# SpatialStudio-managed Wine launcher v1
"""Shared Windows x86-64 entry in the existing PRoot/Wayland session."""
import argparse
import fcntl
import json
import os
from pathlib import Path
import re
import shutil
import subprocess

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prefix-name', default='default')
    parser.add_argument('executable', type=Path)
    parser.add_argument('arguments', nargs=argparse.REMAINDER)
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,63}', args.prefix_name): raise ValueError('Invalid prefix name')
    versions = Path('/etc/spatialdesktop/.environment-version')
    if versions.is_symlink() or not versions.is_file() or versions.stat().st_size > 512: raise ValueError('Wine version unavailable')
    lines = [line.removeprefix('wine=') for line in versions.read_text().splitlines() if line.startswith('wine=')]
    if len(lines) != 1 or not re.fullmatch(r'[0-9]{6}(?:-[1-9][0-9]*)?', lines[0]): raise ValueError('Wine is not installed')
    runtime = Path('/opt/spatial-wine/versions') / lines[0] / 'runtime'
    if not (runtime.parent / 'verified.json').is_file(): raise ValueError('Wine runtime incomplete')
    executable = args.executable.resolve(strict=True)
    if not executable.is_file(): raise ValueError('Windows application unavailable')
    home = Path.home()
    legacy = home / '.local/share/spatialstudio-wine-validation/261109-10/prefix'
    prefix = legacy if args.prefix_name == 'default' and (legacy / 'system.reg').is_file() else home / '.local/share/spatialstudio/wine/prefixes' / args.prefix_name
    prefix.parent.mkdir(parents=True, exist_ok=True)
    env = dict(os.environ)
    for key in list(env):
        if key.startswith(('QEMU_', 'SPATIAL_VK_', 'SPATIAL_AUDIO_', 'SPATIAL_RPC_')) or key in (
                'LD_PRELOAD', 'VK_INSTANCE_LAYERS', 'VK_LAYER_PATH', 'VK_ADD_LAYER_PATH',
                'DXVK_HUD', 'DXVK_CONFIG_FILE', 'DXVK_CONFIG', 'PULSE_LATENCY_MSEC'): env.pop(key, None)
    wine = runtime / 'wine/bin/wine'
    env.update(QEMU_CPU='max,erms=off', WINEPREFIX=str(prefix), WINELOADER=str(wine),
        WINESERVER=str(wine.parent / 'wineserver'), WINEDEBUG='-all', WINEDLLOVERRIDES='dxgi,d3d11=n',
        VK_DRIVER_FILES=str(runtime / 'gpu/turnip.json'), DXVK_LOG_LEVEL='none', DXVK_LOG_PATH='none')
    libraries = ':'.join(str(runtime / p) for p in ('x86/usr/lib/x86_64-linux-gnu', 'x86/usr/lib/x86_64-linux-gnu/pulseaudio'))
    command = [str(runtime / 'qemu-x86_64'), '-L', str(runtime / 'x86'), '-E', 'LD_LIBRARY_PATH=' + libraries, str(wine)]
    with (prefix.parent / (prefix.name + '.spatialstudio.lock')).open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        created = not (prefix / 'system.reg').is_file()
        if created:
            if prefix.exists(): raise ValueError('Existing incomplete prefix preserved')
            setup = dict(env, WINEDLLOVERRIDES='mscoree,mshtml=')
            subprocess.run(command + ['reg.exe', 'add', r'HKCU\Software\Wine\Drivers', '/v', 'Graphics', '/d', 'wayland', '/f'], env=setup, check=True)
        marker = prefix / '.spatialstudio-dxvk.json'
        previous = json.loads(marker.read_text()) if marker.is_file() else {}
        installed = dict(runtimeVersion=lines[0])
        for dll in ('dxgi.dll', 'd3d11.dll'):
            source = runtime / 'dxvk/x64' / dll
            target = prefix / 'drive_c/windows/system32' / dll
            key = 'system32/' + dll
            builtin = runtime / 'wine/lib/wine/x86_64-windows' / dll
            owned = created or prefix == legacy or key in previous or (target.is_symlink() and target.resolve() == builtin.resolve())
            if target.exists() and not owned:
                raise ValueError('Custom DXVK module preserved')
            if previous.get('runtimeVersion') != lines[0] or not target.is_file():
                target.parent.mkdir(parents=True, exist_ok=True)
                replacement = target.with_name('.' + dll + '.spatialstudio-new')
                with source.open('rb') as src, replacement.open('xb') as dst: shutil.copyfileobj(src, dst)
                replacement.chmod(0o644); replacement.replace(target)
            installed[key] = True
        temporary = marker.with_suffix('.partial')
        temporary.write_text(json.dumps(installed, sort_keys=True) + '\n'); temporary.replace(marker)
    os.chdir(executable.parent)
    arguments = args.arguments[1:] if args.arguments[:1] == ['--'] else args.arguments
    os.execve(command[0], command + ['Z:' + str(executable).replace('/', '\\'), *arguments], env)

if __name__ == '__main__': main()
