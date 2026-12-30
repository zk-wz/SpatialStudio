#!/usr/bin/env python3
"""Independent SPS bitstreams: dimensions/crop and bounded rejection."""
import ctypes
import errno
from pathlib import Path
import random
import sys

def ue(n):
    value = bin(n + 1)[2:]
    return '0' * (len(value) - 1) + value

def sps(width, height, high_depth=None, interlaced=False):
    coded_height = (height + 15) // 16 * 16
    bits = f'{66 if high_depth is None else 110:08b}' + '00000000' + '00101000' + ue(0)
    if high_depth is not None:
        bits += ue(1) + ue(high_depth) + ue(high_depth) + '00'
    bits += ue(0) + ue(0) + ue(0) + ue(1) + '0'
    bits += ue(width // 16 - 1) + ue(coded_height // 16 - 1)
    bits += '0' if interlaced else '1'
    if interlaced:
        bits += '0'
    bits += '1'
    if coded_height != height:
        bits += '1' + ue(0) + ue(0) + ue(0) + ue((coded_height - height) // 2)
    else:
        bits += '0'
    bits += '01'  # no VUI, RBSP stop bit
    bits += '0' * (-len(bits) % 8)
    payload = bytes(int(bits[n:n + 8], 2) for n in range(0, len(bits), 8))
    escaped = bytearray()
    zeros = 0
    for value in payload:
        if zeros == 2 and value <= 3:
            escaped.append(3)
            zeros = 0
        escaped.append(value)
        zeros = zeros + 1 if value == 0 else 0
    return b'\x00\x00\x00\x01\x67' + escaped

def main():
    library = ctypes.CDLL(str(Path(sys.argv[1]).resolve()), use_errno=True)
    parse = library.spatial_h264_dimensions
    parse.argtypes = [ctypes.c_void_p, ctypes.c_size_t, ctypes.POINTER(ctypes.c_uint), ctypes.POINTER(ctypes.c_uint)]
    parse.restype = ctypes.c_int
    def check(data):
        array = ctypes.create_string_buffer(data)
        width, height = ctypes.c_uint(), ctypes.c_uint()
        return parse(array, len(data), ctypes.byref(width), ctypes.byref(height)), width.value, height.value
    for width, height in ((64,64), (1920,1080), (3840,2160), (4096,2160)):
        packet = sps(width, height)
        assert check(packet) == (1,width,height)
        assert check(b'\x00\x00\x01\x09\xf0' + packet) == (1,width,height)
    assert check(sps(1920,1080,high_depth=2))[0] == -1
    assert ctypes.get_errno() == errno.ENOTSUP
    assert check(sps(1920,1080,interlaced=True))[0] == -1
    assert check(sps(48,64))[0] == -1
    assert check(sps(3840,2176))[0] == -1
    assert check(b'\x00\x00\x01\x67\xff')[0] == -1
    assert check(b'\x00\x00\x01\x09\xf0')[0] == 0
    # Even an escape beyond the crop fields must have a valid following byte.
    for suffix in (b'\x00\x00\x03', b'\x00\x00\x03\x04'):
        assert check(sps(64, 64) + suffix) == (-1, 0, 0)
        assert ctypes.get_errno() == errno.EINVAL
    packet = sps(64, 64, high_depth=0)
    assert check(packet + b'\x00\x00\x03\x01') == (1, 64, 64)
    assert check(packet.ljust(65536 + 5, b'\xff')) == (1, 64, 64)
    assert check(packet.ljust(65536 + 6, b'\xff')) == (-1, 0, 0)
    assert ctypes.get_errno() == errno.EINVAL
    rng = random.Random(17)
    for _ in range(5000):
        result, width, height = check(b'\x00\x00\x01\x67' + rng.randbytes(rng.randrange(128)))
        assert result in (-1, 0, 1)
        if result == 1:
            assert 64 <= width <= 4096 and 64 <= height <= 2160 and width % 2 == height % 2 == 0
    print('PASS: SPS dimensions, cropped 1080p, unsupported depth/interlace, malformed inputs')

if __name__ == '__main__':
    main()
