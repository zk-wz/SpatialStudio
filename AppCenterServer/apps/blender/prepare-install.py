#!/usr/bin/env python3
"""Install the normal desktop entry and licenses beside the portable payload."""
import json
from pathlib import Path
import shutil
import subprocess
import sys

app = Path(__file__).resolve().parent
work = app / 'workspace' / sys.argv[1]
usr = work / 'install/usr'
source = work / 'source'
# CMake uses the native interpreter for code generation; the portable runtime
# must contain the pinned target interpreter instead of the host's symlink.
python_bin = usr / 'lib/blender/5.2/python/bin'
python_bin.mkdir(parents=True, exist_ok=True)
python_link = python_bin / 'python3'
python_link.unlink(missing_ok=True)
target_python = work / 'lib-linux_arm64/python/bin/python3.13'
with target_python.open('rb') as stream:
    header = stream.read(20)
if header[:4] != b'\x7fELF' or int.from_bytes(header[18:20], 'little') != 183:
    raise ValueError('Portable Python must be the pinned AArch64 interpreter')
shutil.copyfile(target_python, python_bin / 'python3.13')
(python_bin / 'python3.13').chmod(0o755)
python_link.symlink_to('python3.13')
# The upstream portable Python contains bindings for all upstream build options.
# This candidate explicitly disables OSL, so do not ship its unusable binding.
osl_module = usr / 'lib/blender/5.2/python/lib/python3.13/site-packages/oslquery'
if osl_module.is_dir():
    shutil.rmtree(osl_module)
desktop = usr / 'share/applications/blender.desktop'
desktop.parent.mkdir(parents=True, exist_ok=True)
text = (source / 'release/freedesktop/blender.desktop').read_text()
assert text.count('Exec=blender %f') == 1
desktop.write_text(text.replace('Exec=blender %f', 'Exec=/usr/lib/blender/blender --gpu-backend opengl %f'))
icon = usr / 'share/icons/hicolor/scalable/apps/blender.svg'
icon.parent.mkdir(parents=True, exist_ok=True)
shutil.copyfile(source / 'release/freedesktop/icons/scalable/apps/blender.svg', icon)
binary = usr / 'bin/blender'
binary.parent.mkdir(parents=True, exist_ok=True)
binary.unlink(missing_ok=True)
binary.symlink_to('../lib/blender/blender')
licenses = usr / 'share/licenses/blender'
licenses.mkdir(parents=True, exist_ok=True)
shutil.copyfile(source / 'COPYING', licenses / 'COPYING')
shutil.copyfile(work / 'lib-linux_arm64/deps.md', licenses / 'dependencies.md')
shutil.copytree(source / 'release/license', licenses / 'third-party', dirs_exist_ok=True)
for name in ('license', 'licenses'):
    directory = work / 'lib-linux_arm64' / name
    if directory.is_dir():
        shutil.copytree(directory, licenses / name, dirs_exist_ok=True)
tools = {name: subprocess.check_output(command, text=True, stderr=subprocess.STDOUT).splitlines()[0] for name, command in {
    'gcc': ['aarch64-linux-gnu-gcc', '--version'], 'ninja': ['ninja', '--version'],
    'wayland-scanner': ['wayland-scanner', '--version'],
}.items()}
tools['libraries'] = json.loads((app / 'locks/build-inputs.json').read_text())['libraryCommit']
(work / 'toolchain.json').write_text(json.dumps(tools, indent=2) + '\n')
