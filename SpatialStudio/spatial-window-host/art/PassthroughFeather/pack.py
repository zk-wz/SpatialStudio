"""Build the standalone feather material with Python 3.14+ and PICO's Windows Editor tools.

Native Windows: python pack.py --editor-root <editor installation>
WSL: add --windows-runner <windows_interop.py> <config with bundle and matc aliases>
     --temp-dir <mounted Windows scratch directory>. No open Editor project is used.
"""

import argparse
import json
from pathlib import Path, PureWindowsPath
import re
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo


ART = Path(__file__).resolve().parent
OUTPUT = ART.parents[1] / 'src/main/assets/materials/PassthroughFeather.bundle'
KEY = b'Scenes/Feather/Root/Coverage'
INVERSE = b'ONE_MINUS_SRC_ALPHA'


def varint(value, width=1):
    out = bytearray()
    while value >= 128 or len(out) + 1 < width:
        out.append((value & 127) | 128)
        value >>= 7
    return bytes(out) + bytes([value])


def read_int(data, pos):
    value = 0
    for shift in range(0, 70, 7):
        byte = data[pos]
        pos += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, pos
    raise ValueError('Invalid asset index integer')


def string_field(number, value):
    return varint(number << 3 | 2) + varint(len(value)) + value


def typed(name):
    return b'\x02' + varint(len(name)) + name


def portable_index(data, key=KEY):
    # PICO's binary AssetInfoMap: a typed vector of length-prefixed AssetInfo messages.
    prefix = typed(b'spatial::asset::AssetInfoMap') + b'\x0a' + typed(b'spatial::asset::AssetInfo')
    if not data.startswith(prefix):
        raise ValueError('Expected binary AssetInfoMap')
    out = bytearray(prefix)
    pos = len(prefix)
    while pos < len(data):
        tag, start = read_int(data, pos)
        size, pos = read_int(data, start)
        width = pos - start
        row = data[pos:pos + size]
        pos += size
        # Field 3 (authoring filename) may be absolute. Field 4 and all dependency
        # addresses, including the /__shadergraphs/... keys, are runtime identifiers.
        header = re.match(rb'\x0a[\x01-\x7f][a-z_]+\x10[\x01-\x7f]\x1a', row)
        if tag != 10 or not header:
            raise ValueError('Unexpected asset index row')
        length, p = read_int(row, header.end())
        name = PureWindowsPath(row[p:p + length].decode())
        if name.is_absolute():
            row = row[:header.end() - 1] + string_field(3, name.name.encode()) + row[p + length:]
        out.extend(b'\x0a' + varint(len(row), width) + row)
    if string_field(4, key) not in out:
        raise ValueError('Missing material asset key')
    return bytes(out)


def blend_fields(first, source):
    return b''.join(string_field(n, val) for n, val in enumerate(
        (source, INVERSE, source, INVERSE, b'ADD', b'ADD'), first))


def dst_out_instance(data):
    # MaterialInstanceAssetData_V1 overrides the shader defaults. Leave every
    # other field intact, including the shared graph reference and uniform values.
    old = string_field(5, b'TRANSPARENT') + blend_fields(6, b'ONE')
    if not data.startswith(typed(b'spatial::asset::MaterialInstanceAssetData_V1')) or data.count(old) != 1:
        raise ValueError('Expected one transparent source-over instance')
    return data.replace(old, string_field(5, b'TRANSPARENT') + blend_fields(6, b'ZERO'))


def specialize(generated):
    # Keep the graph's bindings/array layout and identity; do not compile the
    # generated UsdPreviewSurface lighting or require its tangents, UV1 and color.
    identity = re.search(r'^    (name : [^\n]+,\n    guid : [^\n]+,)$', generated, re.M)[1]
    parameters = re.search(r'^    (parameters : \[.*?^    \],)$', generated, re.M | re.S)[1]
    source = (ART / 'Feather.mat').read_text(encoding='utf-8')
    return source.replace('${GRAPH_IDENTITY}', identity).replace('${GRAPH_PARAMETERS}', parameters)


def write_bundle(template, shader, output):
    with ZipFile(template) as src, ZipFile(output, 'w') as dest:
        (shader_entry,) = (n for n in src.namelist() if n.endswith('.shader.data'))
        (instance_entry,) = (n for n in src.namelist() if n.endswith('.materialinstance.data'))
        (params_entry,) = (n for n in src.namelist() if n.endswith('.shader_origin_parm_info.data'))
        old_shader = src.read(shader_entry)
        name = re.search(rb'MAT_NAME\x00.{4}([^\x00]+)\x00', old_shader, re.S)[0]
        if name not in shader or shader.count(blend_fields(2, b'ZERO')) < 2 or b'\x05UNLIT' not in shader:
            raise ValueError('Compiled shader must retain graph identity and unlit destination-out pass state')
        for param in json.loads(src.read(params_entry))['uniformValues']:
            # Only actual MaterialParams fields are part of the binary ABI;
            # MaterialX metadata also describes graph nodes with no uniform.
            prefix = string_field(1, param.encode())
            record = re.search(rb':([\x80-\xff]{4}\x00)' + re.escape(prefix), old_shader)
            if record:
                size, start = read_int(old_shader, record.start(1))
                if old_shader[start:start + size] not in shader:
                    raise ValueError(f'Changed shader binding, type, offset or default: {param}')
        for item in src.infolist():
            n = item.filename
            if n == shader_entry:
                data = shader
            elif n == instance_entry:
                data = dst_out_instance(src.read(item))
            elif n == 'AssetInfo.json':
                data = portable_index(src.read(item))
            else:
                data = src.read(item)
            dest.writestr(ZipInfo(n), data, compress_type=item.compress_type)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--editor-root', required=True, type=Path)
    parser.add_argument('--windows-runner', nargs=2, metavar=('SCRIPT', 'CONFIG'))
    parser.add_argument('--temp-dir', type=Path)
    args = parser.parse_args()
    editor = args.editor_root.resolve()
    tools = {'bundle': editor / 'spatialbundle/spatialbundle.exe',
             'matc': editor / 'SpatialEditor/prebuilt/windows/amd64/matc.exe'}

    def native(path):
        if args.windows_runner:
            return subprocess.check_output(['wslpath', '-w', str(path)], text=True).strip()
        return str(path)

    def run(tool, *arguments):
        if args.windows_runner:
            script, config = args.windows_runner
            command = [sys.executable, script, '--config', config, 'run', tool]
        else:
            command = [str(tools[tool])]
        subprocess.run(command + [native(a) if isinstance(a, Path) else a for a in arguments], check=True)

    with TemporaryDirectory(dir=args.temp_dir) as tmp:
        work = Path(tmp).resolve()
        shutil.copytree(ART / 'Sources', work / 'Sources')
        template = work / 'Feather.bundle'
        run('bundle', 'pack', '-s', work / 'Sources', '-p', work, '-o', template, '--formats', 'usda',
            '--scene-files', work / 'Sources/Scenes/Feather.usda', '--compress-textures', 'astc4x4')
        (graph,) = (work / '.CacheData/MaterialCache').glob('*.mat')
        source = work / 'Coverage.mat'
        source.write_text(specialize(graph.read_text(encoding='utf-8')), encoding='utf-8')
        shader = work / 'Coverage.material'
        sdk = editor / 'SpatialEditor/resources/shader_sdk.db'
        run('matc', '--platform=android', '--api=vulkan', '--shader-sdk=' + native(sdk),
            '--output=' + native(shader), source)
        packed = work / OUTPUT.name
        write_bundle(template, shader.read_bytes(), packed)
        OUTPUT.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(packed, OUTPUT)
        print(OUTPUT)


if __name__ == '__main__':
    main()
