"""Split Table's authored metal and acrylic draw parts without changing their geometry.

Run with Python 3.14 after updating the Editor-exported Table.bundle.
The auxiliary bundle is used only by the aperture rendering path.
"""
from pathlib import Path
from runpy import run_path
from zipfile import ZipFile

ART = Path(__file__).resolve().parent
TABLE = ART.parents[1] / 'src/main/assets/models/Table'
pack = run_path(str(ART.parent / 'PassthroughFeather/pack.py'))
varint, read_int, typed, string_field = (pack[name] for name in
                                        ('varint', 'read_int', 'typed', 'string_field'))


def split_body(mesh):
    marker = b'\x3a' + typed(b'spatial::asset::MeshPart_V1')
    pos = mesh.index(marker) + len(marker)
    prefix = mesh[:pos]
    parts = []
    while mesh[pos] == 0x3a:
        size, start = read_int(mesh, pos + 1)
        part = mesh[start:start + size]
        pos = start + size
        # The first five MeshPart fields are indexStart, indexCount,
        # vertexStart, vertexCount and materialIndex. Use the authored spans.
        p = 0
        for _ in range(4):
            _, p = read_int(part, p)
            _, p = read_int(part, p)
        _, start = read_int(part, p)
        slot, end = read_int(part, start)
        parts.append((slot, part[:start] + varint(0) + part[end:]))
    buffers = mesh[pos:]
    return [(slot, prefix.replace(string_field(6, b'PedestalTableMesh'), string_field(6, name))
             + b'\x3a' + varint(len(part), 5) + part + buffers, name, key)
            for slot, part in parts
            for name, key in [(b'PedestalTableMetalAperture', b'Meshes/TableBody/Metal') if slot == 1
                              else (b'PedestalTableGlassAperture', b'Meshes/TableBody/Glass')]]


def main():
    with ZipFile(TABLE / 'Table.bundle') as src, ZipFile(TABLE / 'TableBodyParts.bundle', 'w') as dest:
        index = typed(b'spatial::asset::AssetInfoMap') + b'\x0a' + typed(b'spatial::asset::AssetInfo')
        for asset_id, (_, mesh, name, key) in enumerate(split_body(src.read('1.mesh.data')), 1):
            row = (string_field(1, b'mesh') + b'\x10' + varint(asset_id) + string_field(3, name)
                   + string_field(4, key) + string_field(6, b'ProtoBuf'))
            index += b'\x0a' + varint(len(row), 5) + row
            dest.writestr(f'{asset_id}.mesh.data', mesh, compress_type=93)
        dest.writestr('AssetInfo.json', index, compress_type=93)
        dest.writestr('BundleInfo.json', src.read('BundleInfo.json'), compress_type=93)


if __name__ == '__main__':
    main()
