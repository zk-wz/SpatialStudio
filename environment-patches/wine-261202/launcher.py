#!/usr/bin/python3
# SpatialStudio-managed Wine launcher v1
# SpatialStudio Wine preparation protocol v2
"""Shared Windows x86-64 entry in the existing PRoot/Wayland session."""
import argparse
import filecmp
import fcntl
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

# Reserved only for the separate --prepare-only command; never interpret a game exit as this.
INITIALIZATION_FAILED = 78

class InitializationFailed(Exception):
    pass

def atomic_json(path, value):
    with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, prefix=".spatialstudio-", delete=False) as stream:
        temporary = Path(stream.name)
        try:
            stream.write(json.dumps(value, sort_keys=True) + "\n")
            stream.close()
            temporary.replace(path)
        finally:
            temporary.unlink(missing_ok=True)

def prepare_prefix(prefix, legacy, runtime, version, command, env, reinitialize):
    pending = prefix.parent / (prefix.name + ".spatialstudio-initializing")
    created = not (prefix / "system.reg").is_file()
    existing = prefix.exists()
    if not reinitialize and (pending.exists() or (created and existing)):
        print("spatial-wine: initialization interrupted", file=sys.stderr)
        raise InitializationFailed()
    setup = dict(env, WINEDLLOVERRIDES="mscoree,mshtml=")
    marker = prefix / ".spatialstudio-dxvk.json"
    previous = json.loads(marker.read_text()) if marker.is_file() else {}
    dlls = ("dxgi.dll", "d3d11.dll")
    known = {}
    for dll in dlls:
        target = prefix / "drive_c/windows/system32" / dll
        builtin = runtime / "wine/lib/wine/x86_64-windows" / dll
        key = "system32/" + dll
        known[dll] = (not target.exists() or not existing or prefix == legacy or key in previous or
                      (target.is_symlink() and target.resolve() == builtin.resolve()))
        # Wine 11.21 can materialize a builtin as a regular file before system.reg exists.
        # An interrupted old deployment may also have copied DXVK before committing its marker.
        # Recognize those unmodified managed bytes, not arbitrary regular files or custom links.
        if not known[dll] and target.is_file() and not target.is_symlink():
            known[dll] = any(candidate.is_file() and filecmp.cmp(target, candidate, shallow=False)
                             for candidate in (builtin, runtime / "dxvk/x64" / dll))
        if not known[dll]:
            raise ValueError("Custom DXVK module preserved")
    stage = "initialization"
    try:
        if created or reinitialize:
            pending.touch()
            if reinitialize:
                stage = "wineboot"
                # Wine 11.21 normally requires the prefix's system DLL files; its own
                # bootstrap mode resolves missing builtins directly from the runtime.
                # Force the actual update in that mode, then use normal loading for reg.exe.
                bootstrap = dict(setup, WINEBOOTSTRAPMODE="1")
                subprocess.run(command + [r"C:\windows\system32\wineboot.exe", "--update"], env=bootstrap, check=True)
            stage = "wayland"
            subprocess.run(command + ["reg.exe", "add", r"HKCU\Software\Wine\Drivers", "/v", "Graphics", "/d", "wayland", "/f"], env=setup, check=True)
        stage = "dxvk"
        installed = dict(previous)
        for dll in dlls:
            source = runtime / "dxvk/x64" / dll
            target = prefix / "drive_c/windows/system32" / dll
            key = "system32/" + dll
            if reinitialize or previous.get("runtimeVersion") != version or not target.is_file():
                pending.touch()
                target.parent.mkdir(parents=True, exist_ok=True)
                # Record only ownership already established above, before changing the file.
                installed[key] = True
                atomic_json(marker, installed)
                with tempfile.NamedTemporaryFile(dir=target.parent, prefix="." + dll + ".spatialstudio-", delete=False) as dst:
                    replacement = Path(dst.name)
                    try:
                        with source.open("rb") as src:
                            shutil.copyfileobj(src, dst)
                        dst.close()
                        replacement.chmod(0o644)
                        replacement.replace(target)
                    finally:
                        replacement.unlink(missing_ok=True)
            installed[key] = True
        installed["runtimeVersion"] = version
        atomic_json(marker, installed)
        pending.unlink(missing_ok=True)
    except (subprocess.CalledProcessError, OSError) as failure:
        reason = f"exit={failure.returncode}" if isinstance(failure, subprocess.CalledProcessError) else type(failure).__name__
        print(f"spatial-wine: initialization failed stage={stage} {reason}", file=sys.stderr)
        raise InitializationFailed() from failure

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prefix-name', default='default')
    parser.add_argument('--prepare-only', action='store_true')
    parser.add_argument('--reinitialize', action='store_true')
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
        try:
            prepare_prefix(prefix, legacy, runtime, lines[0], command, env, args.reinitialize)
        except InitializationFailed:
            return INITIALIZATION_FAILED
    if args.prepare_only:
        return 0
    os.chdir(executable.parent)
    arguments = args.arguments[1:] if args.arguments[:1] == ['--'] else args.arguments
    os.execve(command[0], command + ['Z:' + str(executable).replace('/', '\\'), *arguments], env)

if __name__ == '__main__': raise SystemExit(main())
