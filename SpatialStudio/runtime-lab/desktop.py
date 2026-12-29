"""Stage fixed project-built desktop fixtures for the isolated Debug APK."""
from pathlib import Path
import json
import re
import shutil
import subprocess

module = Path(__file__).resolve().parent
repo = module.parents[1]
apps = repo / 'AppCenterServer/apps'
build = module / 'build'
lib = build / 'linux/usr/lib'
base = build / 'base/usr/lib'
out = build / 'desktop'
fixtures = {
    'tabby': (apps/'tabby/workspace/1.0.238-7/stage/opt/Tabby', 'tabby'),
    'code': (apps/'vscode/workspace/1.140.0-8/stage/usr/share/code', 'code'),
    'firefox': (apps/'firefox/workspace/157.0.1-5/stage/usr/lib/firefox', 'firefox'),
    'office': (lib/'libreoffice/program', 'soffice.bin'),
}


def needed(path):
    header = subprocess.check_output(['readelf', '-d', path], text=True)
    return re.findall(r'NEEDED.*?\[(.*?)\]', header)


def stage(name, source, program):
    folder = out/"lo/program" if name == "office" else out/name
    if name in ('firefox', 'office'):
        if folder.exists():
            shutil.rmtree(folder)
        shutil.copytree(source, folder, dirs_exist_ok=True, symlinks=True)
        if name == "office":
            for resource in ("share", "presets"):
                shutil.copytree(source.parent/resource, folder.parent/resource, symlinks=True, dirs_exist_ok=True)
            for cfg in ("bootstraprc", "sofficerc"):
                (folder / cfg).unlink()
                shutil.copy2(build / "linux/etc/libreoffice" / cfg, folder)
    else:
        folder.mkdir(parents=True, exist_ok=True)
        if name in ("tabby", "code"):
            for resource in ("resources", "locales"):
                shutil.copytree(source/resource, folder/resource, symlinks=True, dirs_exist_ok=True)
        for child in source.iterdir():
            if child.is_file():
                shutil.copy2(child, folder)
    pending = [program]
    if name == 'firefox':
        pending.append('libxul.so')
    seen = set()
    missing = []
    while pending:
        filename = pending.pop()
        if filename in seen:
            continue
        seen.add(filename)
        for directory in (source, lib, base):
            image = directory/filename
            if image.is_file():
                pending.extend(needed(image))
                if directory != source:
                    shutil.copy2(image, out/'common'/filename)
                break
        else:
            missing.append(filename)
    print(name, len(seen), 'missing', sorted(missing))


(out/'common').mkdir(parents=True, exist_ok=True)
for name, (source, program) in fixtures.items():
    stage(name, source, program)

def electron_arguments():
    # Mirror ChromiumLaunch.adjust for the two direct Electron binaries.
    defaults = json.loads((apps/'chromium/app.json').read_text())['guestSetup']['chromiumFlags']
    for app, name in [('vscode', 'code'), ('tabby', 'tabby')]:
        launch = json.loads((apps/app/'app.json').read_text())['display'][0]['attributes']['launch']
        args = launch['execOverride'][1:]
        keys = {arg.partition('=')[0] for arg in args}
        args.extend(flag for flag in defaults if flag.partition('=')[0] not in keys)
        (out/(name + '.args')).write_text("\n".join(args) + "\n")


def graphics():
    patches = json.loads((repo/'versions/environment-patches.json').read_text())['selectedPatches']
    layers = [repo/'environment-patches'/patch/'workspace/output/payload' for patch in patches]
    payload = layers[0]
    for target, archive in [('xkb', 'xkb.tar.zst'), ('gpu', 'gpu-mesa.tar.zst')]:
        source = next(layer/archive for layer in reversed(layers) if (layer/archive).is_file())
        if (out/target).exists():
            shutil.rmtree(out/target)
        (out/target).mkdir()
        subprocess.run(['tar', '-xf', source, '-C', out/target], check=True)
    shutil.copytree(payload/'shared-fonts', out/'fonts', dirs_exist_ok=True)
    (out/'bin').mkdir(exist_ok=True)
    for exe in ('getent', 'which', 'grep'):
        shutil.copy2(base.parent/'bin'/exe, out/'bin'/exe)
    shutil.copytree(lib.parent/'libexec/spatialstudio-image', out/'libexec/spatialstudio-image', dirs_exist_ok=True)
    for exe in ('foot', 'bash', 'cat', 'env', 'id', 'uname', 'ls', 'basename', 'dirname', 'sed', 'readlink'):
        shutil.copy2(lib.parent/'bin'/exe, out/'bin'/exe)
    gallium, = (out/'gpu/lib').glob('libgallium-*.so')
    libraries = ['libEGL.so.1', 'libGL.so.1', 'libGLESv2.so.2', 'libvulkan.so.1',
                 'libEGL_mesa.so.0', 'libvulkan_freedreno.so', gallium.name]
    wine = out/'wine'
    unix = wine/'wine/lib/wine/aarch64-unix'
    for image in (wine/'wine/bin/wineserver', unix/'wine', *unix.glob('*.so')):
        libraries.extend(needed(image))
    libraries.extend(['libpackage2.so', 'libdeployment.so', 'libcuilo.so', 'libnumbertextlo.so', 'libsecret-1.so.0', 'oosplash', 'libvclplug_gtk3lo.so', 'libsdlo.so', 'libswlo.so', 'libsclo.so'])
    for path in (out/'code/resources/app/node_modules.asar.unpacked').rglob('*.node'):
        libraries.extend(needed(path))
    for path in [*(out/'bin').iterdir(), out/'libexec/spatialstudio-image/glycin-host-proxy']:
        libraries.extend(needed(path))
    seen = set()
    while libraries:
        filename = libraries.pop()
        if filename in seen:
            continue
        seen.add(filename)
        for directory in (out/'gpu/lib', lib/'libreoffice/program', lib, base, wine/'lib', unix):
            image = directory/filename
            if image.is_file():
                libraries.extend(needed(image))
                if directory in (lib, base):
                    shutil.copy2(image, out/'common'/filename)
                break
        else:
            print('unresolved', filename)
    etc = out/'share'
    etc.mkdir(exist_ok=True)
    for pattern in ('adwaita-icon-theme-*', 'adwaita-cursors-*', 'hicolor-icon-theme-*', 'glycin-*', 'shared-mime-info-*'):
        for package in (payload/'initial-apps/repo').glob(pattern+'.pkg.tar.xz'):
            subprocess.run(['tar', '-xf', package, '-C', etc, '--strip-components=2', 'usr/share'], check=True)
    subprocess.run(['update-mime-database', etc/'mime'], check=True)
    for pattern in ('gsettings-*.pkg.tar.xz', 'gtk3-*.pkg.tar.xz'):
        for package in (payload/'initial-apps/repo').glob(pattern):
            subprocess.run(['tar', '-xf', package, '-C', etc, '--strip-components=2',
                            'usr/share/glib-2.0/schemas'], check=True)
    subprocess.run(['glib-compile-schemas', etc/'glib-2.0/schemas'], check=True)


electron_arguments()
graphics()
