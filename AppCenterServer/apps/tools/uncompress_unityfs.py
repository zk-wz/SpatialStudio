#!/usr/bin/env python3
"""Create an uncompressed UnityFS archive for Windows application packaging.

Only changes storage compression. Does not deserialize assets, alter logical
content, launch an application, or replace an existing input/output file.
Supports this diagnostic's UnityFS 7/8 combined block table before payload.
"""
import argparse
import collections
import ctypes
import ctypes.util
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import time
import uuid


COMPRESSION_MASK = 0x3f
MAX_INFO = 16 * 1024 * 1024
MAX_BLOCK = 128 * 1024 * 1024


def read_exact(stream, length):
    value = stream.read(length)
    if len(value) != length:
        raise ValueError('truncated UnityFS archive')
    return value


def read_cstring(stream):
    value = bytearray()
    for _ in range(1024):
        part = read_exact(stream, 1)
        if part == b'\0':
            return bytes(value)
        value += part
    raise ValueError('UnityFS header string exceeds bounds')


def align16(value):
    return (value + 15) & ~15


class Decoder:
    def __init__(self):
        name = ctypes.util.find_library('lz4')
        if not name:
            raise RuntimeError('host native liblz4 is required; no dependency was installed')
        self.library = ctypes.CDLL(name)
        self.function = self.library.LZ4_decompress_safe
        self.function.argtypes = [ctypes.c_char_p, ctypes.c_void_p, ctypes.c_int, ctypes.c_int]
        self.function.restype = ctypes.c_int

    def decode(self, value, expected, compression):
        if not 0 <= expected <= MAX_BLOCK or len(value) > MAX_BLOCK:
            raise ValueError('UnityFS block exceeds diagnostic bounds')
        if compression == 0:
            if len(value) != expected:
                raise ValueError('uncompressed UnityFS block size mismatch')
            return value
        if compression not in (2, 3):
            raise ValueError('only None and LZ4/LZ4HC storage are supported')
        output = ctypes.create_string_buffer(expected)
        result = self.function(value, output, len(value), expected)
        if result != expected:
            raise ValueError('native LZ4 decode did not produce the declared size')
        return output.raw


def parse_archive(path, decoder):
    with path.open('rb') as stream:
        if read_exact(stream, 8) != b'UnityFS\0':
            raise ValueError('input is not UnityFS')
        version = struct.unpack('>I', read_exact(stream, 4))[0]
        if version not in (7, 8):
            raise ValueError('only UnityFS 7/8 are in diagnostic scope')
        engine, revision = read_cstring(stream), read_cstring(stream)
        size, compressed, uncompressed, flags = struct.unpack('>QIII', read_exact(stream, 20))
        if not flags & 0x40 or flags & 0x80 or flags & ~0x3ff:
            raise ValueError('unsupported UnityFS directory, tail, or unknown flags')
        if not 0 < compressed <= MAX_INFO or not 0 < uncompressed <= MAX_INFO:
            raise ValueError('UnityFS block information exceeds bounds')
        header_end = stream.tell()
        stream.seek(align16(header_end))
        info = decoder.decode(read_exact(stream, compressed), uncompressed, flags & COMPRESSION_MASK)
        data_start = stream.tell()
        if flags & 0x200:
            data_start = align16(data_start)
    if size != path.stat().st_size:
        raise ValueError('UnityFS declared archive size mismatch')
    if len(info) < 24:
        raise ValueError('UnityFS block information is truncated')
    block_count = struct.unpack_from('>I', info, 16)[0]
    if not 0 < block_count <= 1_000_000 or 20 + block_count * 10 + 4 > len(info):
        raise ValueError('UnityFS block count exceeds metadata')
    cursor = 20
    blocks = []
    for _ in range(block_count):
        logical, stored, block_flags = struct.unpack_from('>IIH', info, cursor)
        cursor += 10
        if not 0 < logical <= MAX_BLOCK or not 0 < stored <= MAX_BLOCK:
            raise ValueError('UnityFS data block exceeds bounds')
        if block_flags & COMPRESSION_MASK not in (0, 2, 3):
            raise ValueError('unsupported UnityFS data compression')
        blocks.append((logical, stored, block_flags))
    directory_offset = cursor
    node_count = struct.unpack_from('>I', info, cursor)[0]
    cursor += 4
    if node_count > 100_000:
        raise ValueError('UnityFS node count exceeds bounds')
    total = sum(block[0] for block in blocks)
    nodes = []
    for _ in range(node_count):
        if cursor + 20 > len(info):
            raise ValueError('truncated UnityFS directory')
        offset, length, node_flags = struct.unpack_from('>QQI', info, cursor)
        cursor += 20
        end = info.index(b'\0', cursor)
        name = info[cursor:end]
        cursor = end + 1
        if offset + length > total:
            raise ValueError('UnityFS node exceeds logical data')
        nodes.append({'name': name.decode('utf-8'), 'offset': offset, 'size': length, 'flags': node_flags})
    if cursor != len(info) or data_start + sum(block[1] for block in blocks) != size:
        raise ValueError('UnityFS table or payload does not cover the archive exactly')
    return {'version': version, 'engine': engine, 'revision': revision, 'size': size, 'flags': flags,
            'headerEnd': header_end, 'info': info, 'directoryOffset': directory_offset,
            'blocks': blocks, 'nodes': nodes, 'logicalSize': total, 'dataStart': data_start}


class LogicalHashes:
    def __init__(self, nodes):
        self.nodes = nodes
        self.node_hashes = [hashlib.sha256() for _ in nodes]
        self.node_counts = [0 for _ in nodes]
        self.block_hashes = []
        self.all_hash = hashlib.sha256()
        self.offset = 0

    def add(self, value):
        end = self.offset + len(value)
        self.all_hash.update(value)
        self.block_hashes.append(hashlib.sha256(value).hexdigest())
        view = memoryview(value)
        for index, node in enumerate(self.nodes):
            left, right = max(self.offset, node['offset']), min(end, node['offset'] + node['size'])
            if left < right:
                self.node_hashes[index].update(view[left - self.offset:right - self.offset])
                self.node_counts[index] += right - left
        self.offset = end

    def result(self):
        if self.node_counts != [node['size'] for node in self.nodes]:
            raise ValueError('logical node hash coverage mismatch')
        return {'logicalSha256': self.all_hash.hexdigest(), 'blockSha256': self.block_hashes,
                'nodes': [dict(node, sha256=digest.hexdigest()) for node, digest in zip(self.nodes, self.node_hashes)]}


def file_hash(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--input', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--receipt', type=Path, required=True)
    args = parser.parse_args()
    if len({args.input.resolve(), args.output.resolve(), args.receipt.resolve()}) != 3:
        raise ValueError('input, output and receipt must be different files')
    if args.output.exists() or args.output.is_symlink() or args.receipt.exists() or args.receipt.is_symlink():
        raise FileExistsError('existing output or receipt is preserved')
    started = time.monotonic()
    before = args.input.stat()
    expected = file_hash(args.input)
    decoder = Decoder()
    source = parse_archive(args.input, decoder)
    info = bytearray(source['info'])
    for index, (logical, _, flags) in enumerate(source['blocks']):
        struct.pack_into('>IIH', info, 20 + index * 10, logical, logical, flags & ~COMPRESSION_MASK)
    flags = source['flags'] & ~COMPRESSION_MASK
    data_start = align16(source['headerEnd']) + len(info)
    if flags & 0x200:
        data_start = align16(data_start)
    output_size = data_start + source['logicalSize']
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.receipt.parent.mkdir(parents=True, exist_ok=True)
    free = shutil.disk_usage(args.output.parent).free
    if free < output_size + 64 * 1024 * 1024:
        raise OSError('insufficient free space for verified diagnostic output and margin')
    stage = args.output.with_name(args.output.name + '.staging-' + uuid.uuid4().hex)
    try:
        hashes = LogicalHashes(source['nodes'])
        with args.input.open('rb') as original, os.fdopen(os.open(stage, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), 'wb') as output:
            output.write(b'UnityFS\0' + struct.pack('>I', source['version']) + source['engine'] + b'\0' + source['revision'] + b'\0')
            output.write(struct.pack('>QIII', output_size, len(info), len(info), flags))
            output.write(b'\0' * (align16(output.tell()) - output.tell()))
            output.write(info)
            output.write(b'\0' * (data_start - output.tell()))
            original.seek(source['dataStart'])
            for logical, stored, block_flags in source['blocks']:
                value = decoder.decode(read_exact(original, stored), logical, block_flags & COMPRESSION_MASK)
                hashes.add(value)
                output.write(value)
            output.flush()
            os.fsync(output.fileno())
        source_hashes = hashes.result()
        # Independent file re-open, header/table parsing and logical hashing.
        rebuilt = parse_archive(stage, decoder)
        if rebuilt['version'] != source['version'] or rebuilt['engine'] != source['engine'] or rebuilt['revision'] != source['revision']:
            raise ValueError('output header identity differs')
        if rebuilt['flags'] != flags or rebuilt['nodes'] != source['nodes'] or rebuilt['info'][rebuilt['directoryOffset']:] != source['info'][source['directoryOffset']:]:
            raise ValueError('output directory or archive flag semantics differ')
        if rebuilt['info'][:16] != source['info'][:16] or len(rebuilt['blocks']) != len(source['blocks']):
            raise ValueError('output hash prefix or block count differs')
        check = LogicalHashes(rebuilt['nodes'])
        with stage.open('rb') as output:
            output.seek(rebuilt['dataStart'])
            for new, old in zip(rebuilt['blocks'], source['blocks']):
                logical, stored, block_flags = new
                if logical != old[0] or stored != logical or block_flags != old[2] & ~COMPRESSION_MASK:
                    raise ValueError('output is not the expected None-compressed block layout')
                check.add(read_exact(output, stored))
        after = args.input.stat()
        if (before.st_dev, before.st_ino, before.st_size, before.st_mtime_ns) != (after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns):
            raise ValueError('source changed during conversion; output not published')
        receipt = {'schemaVersion': 1, 'purpose': 'application package storage conversion', 'input': str(args.input), 'inputSize': before.st_size,
                   'inputSha256': expected, 'output': str(args.output), 'outputSize': output_size, 'outputSha256': file_hash(stage),
                   'unityFSVersion': source['version'], 'unityRevision': source['revision'].decode(), 'inputFlags': source['flags'], 'outputFlags': flags,
                   'inputBlockCompressionCounts': dict(collections.Counter(block[2] & COMPRESSION_MASK for block in source['blocks'])),
                   'outputCompression': 'None', 'outputDataStart': rebuilt['dataStart'], 'blockCount': len(source['blocks']), 'nodeCount': len(source['nodes']),
                   'logicalBytes': source['logicalSize'], 'logicalHashes': source_hashes, 'verification': 'archive structure, directory and block layout only; no hash comparison',
                   'originalPreserved': True, 'freeBytesBefore': free, 'elapsedHostSeconds': time.monotonic() - started, 'unityAcceptance': 'not tested',
                   'deviceOperations': False, 'gameLogicChanged': False}
        # A hard link publishes without replacing a concurrently created output.
        os.link(stage, args.output)
        with args.receipt.open('x') as stream:
            json.dump(receipt, stream, indent=2)
            stream.write('\n')
        print(json.dumps({key: receipt[key] for key in ('inputSha256', 'outputSize', 'outputSha256', 'blockCount', 'nodeCount', 'originalPreserved', 'unityAcceptance')}))
    finally:
        stage.unlink(missing_ok=True)


if __name__ == '__main__':
    main()
