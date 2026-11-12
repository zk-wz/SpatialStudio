"""Extract original RT_GROUP_ICON/RT_ICON resources without executing the Windows program."""
import io
import struct
from pathlib import Path
from PIL import Image


def extract_icon(executable, ico_output, png_output):
    data = Path(executable).read_bytes()
    if data[:2] != b'MZ': raise ValueError('Expected a PE executable')
    pe = struct.unpack_from('<I', data, 60)[0]
    if data[pe:pe+4] != b'PE\0\0': raise ValueError('Invalid PE header')
    count, optional_size = struct.unpack_from('<H', data, pe+6)[0], struct.unpack_from('<H', data, pe+20)[0]
    optional = pe + 24
    magic = struct.unpack_from('<H', data, optional)[0]
    directory = optional + (112 if magic == 0x20b else 96 if magic == 0x10b else 0)
    if directory == optional: raise ValueError('Unknown PE format')
    sections = optional + optional_size
    def offset(rva):
        for i in range(count):
            virtual_size, address, raw_size, raw = struct.unpack_from('<IIII', data, sections+i*40+8)
            if address <= rva < address + max(virtual_size, raw_size):
                value = raw + rva - address
                if value >= len(data): break
                return value
        raise ValueError('PE resource RVA is outside the image')
    resource = offset(struct.unpack_from('<I', data, directory+16)[0])
    def entries(relative):
        base = resource + relative
        named, numbered = struct.unpack_from('<HH', data, base+12)
        if named+numbered > 4096: raise ValueError('PE resource directory too large')
        return [struct.unpack_from('<II', data, base+16+i*8) for i in range(named+numbered)]
    def resources(kind):
        selected = [target & 0x7fffffff for key, target in entries(0) if key == kind and target & 0x80000000]
        if len(selected) != 1: raise ValueError('Icon resource type is missing or ambiguous')
        result = {}
        for key, target in entries(selected[0]):
            if key & 0x80000000 or not target & 0x80000000: continue
            leaves = entries(target & 0x7fffffff)
            leaf = next((value for _, value in leaves if not value & 0x80000000), None)
            if leaf is None: continue
            address, size = struct.unpack_from('<II', data, resource+leaf)
            at = offset(address)
            if size > 16*1024*1024 or at+size > len(data): raise ValueError('Icon resource exceeds bounds')
            result[key] = data[at:at+size]
        return result
    groups, icons = resources(14), resources(3)
    group = groups[min(groups)]
    reserved, kind, count = struct.unpack_from('<HHH', group)
    if reserved != 0 or kind != 1 or not 0 < count <= 256 or len(group) != 6+14*count: raise ValueError('Invalid icon group')
    header = bytearray(struct.pack('<HHH', 0, 1, count)); bodies = []
    cursor = 6+16*count
    for i in range(count):
        row = group[6+14*i:20+14*i]
        size, identity = struct.unpack_from('<IH', row, 8)
        blob = icons[identity]
        if len(blob) != size: raise ValueError('Icon image size differs')
        header.extend(row[:12] + struct.pack('<I', cursor)); bodies.append(blob); cursor += len(blob)
    ico = bytes(header)+b''.join(bodies)
    Path(ico_output).parent.mkdir(parents=True, exist_ok=True); Path(ico_output).write_bytes(ico)
    image = Image.open(io.BytesIO(ico))
    size = max(image.ico.sizes(), key=lambda value: value[0]*value[1])
    image.ico.getimage(size).save(png_output, format='PNG')
    return size
