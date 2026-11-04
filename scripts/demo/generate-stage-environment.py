#!/usr/bin/env python3
"""Author the original PNG and metre-scale glTF 2.0 demo; preserve the pinned PICO IBL."""
import json
import math
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "downloads/full-stage-procedural-demo"


def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def landscape_color(elevation, azimuth):
    horizon = max(0, 1 - abs(elevation) / (math.pi / 2)) ** 3
    color = [22 + 135 * horizon, 45 + 105 * horizon, 80 + 62 * horizon]
    for ridge, base in ((0.10, (65, 101, 112)), (0.035, (36, 74, 83))):
        outline = ridge + 0.045 * math.sin(5 * azimuth) + 0.023 * math.sin(11 * azimuth + 1)
        if elevation < outline:
            color = list(base)
    if elevation < -0.18:
        blend = min(1, (-elevation - 0.18) / 0.7)
        color = [36 - 14 * blend, 74 - 26 * blend, 83 - 29 * blend]
    sun_distance = math.acos(max(-1, min(1, math.cos(elevation) * math.cos(azimuth - math.pi) * math.cos(0.24) + math.sin(elevation) * math.sin(0.24))))
    if sun_distance < 0.045:
        color = [255, 229, 176]
    return color


def panorama():
    width, height = 2048, 1024
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        elevation = math.pi * (0.5 - y / (height - 1))
        for x in range(width):
            azimuth = math.tau * x / width
            color = landscape_color(elevation, azimuth)
            rows.extend(round(max(0, min(255, channel))) for channel in color)
    header = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", header) + png_chunk(b"IDAT", zlib.compress(rows, 9)) + png_chunk(b"IEND", b"")


def build_scene(image):
    binary = bytearray()
    views, accessors, meshes, nodes = [], [], [], []

    def view(data, target=None):
        while len(binary) % 4:
            binary.append(0)
        index = len(views)
        entry = {"buffer": 0, "byteOffset": len(binary), "byteLength": len(data)}
        if target:
            entry["target"] = target
        views.append(entry)
        binary.extend(data)
        return index

    def accessor(values, components, kind, integer=False):
        index = len(accessors)
        flat = [n for value in values for n in value] if components > 1 else values
        data = struct.pack("<" + ("H" if integer else "f") * len(flat), *flat)
        entry = {"bufferView": view(data, 34963 if integer else 34962), "componentType": 5123 if integer else 5126, "count": len(values), "type": kind}
        if not integer:
            entry["min"] = [min(row[i] for row in values) for i in range(components)]
            entry["max"] = [max(row[i] for row in values) for i in range(components)]
        accessors.append(entry)
        return index

    def mesh(name, positions, indices, material, uvs=None):
        attributes = {"POSITION": accessor(positions, 3, "VEC3")}
        if uvs:
            attributes["TEXCOORD_0"] = accessor(uvs, 2, "VEC2")
        meshes.append({"name": name, "primitives": [{"attributes": attributes, "indices": accessor(indices, 1, "SCALAR", True), "material": material}]})
        nodes.append({"name": name, "mesh": len(meshes) - 1})

    positions, uvs, indices = [], [], []
    latitudes, longitudes = 48, 96
    for lat in range(latitudes + 1):
        theta = math.pi * lat / latitudes
        for lon in range(longitudes + 1):
            phi = math.tau * lon / longitudes
            positions.append((64 * math.sin(theta) * math.sin(phi), 1.6 + 64 * math.cos(theta), 64 * math.sin(theta) * math.cos(phi)))
            uvs.append((lon / longitudes, lat / latitudes))
    for lat in range(latitudes):
        for lon in range(longitudes):
            a = lat * (longitudes + 1) + lon
            b = a + longitudes + 1
            indices.extend((a, b, a + 1, a + 1, b, b + 1))
    mesh("sky-64m", positions, indices, 0, uvs)

    def quad(name, x0, z0, x1, z1, y, material):
        mesh(name, [(x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1)], [0, 2, 1, 0, 3, 2], material)

    quad("ground", -12, -12, 12, 12, -0.02, 1)
    # A sparse real 3D floor grid gives a stable scale and parallax reference.
    for step in range(-6, 7):
        quad(f"grid-x-{step}", step - 0.008, -6, step + 0.008, 6, 0, 2)
        quad(f"grid-z-{step}", -6, step - 0.008, 6, step + 0.008, 0, 2)
    # Three metre-scale posts remain fixed in Stage coordinates as the viewer moves.
    for index, x in enumerate((-2.0, 0.0, 2.0)):
        p = [(x + dx, y, -4 + dz) for y in (0, 1.2) for dz in (-0.12, 0.12) for dx in (-0.12, 0.12)]
        faces = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]
        mesh(f"post-{index}", p, [v for a, b, c, d in faces for v in (a, b, c, a, c, d)], 3 + index)

    image_view = view(image)

    def solid(color):
        return {"doubleSided": True, "pbrMetallicRoughness": {"baseColorFactor": [0, 0, 0, 1], "metallicFactor": 0, "roughnessFactor": 1}, "emissiveFactor": color}

    sky = solid([1, 1, 1])
    sky["emissiveTexture"] = {"index": 0}
    doc = {"asset": {"version": "2.0", "generator": "SpatialStudio environment demo (metres, Y up)"}, "scene": 0, "scenes": [{"nodes": list(range(len(nodes)))}], "nodes": nodes, "meshes": meshes, "materials": [sky, solid([0.08, 0.15, 0.17]), solid([0.21, 0.35, 0.37]), solid([0.8, 0.27, 0.15]), solid([0.18, 0.53, 0.7]), solid([0.7, 0.55, 0.18])], "textures": [{"source": 0, "sampler": 0}], "samplers": [{"wrapS": 10497, "wrapT": 33071, "magFilter": 9729, "minFilter": 9729}], "images": [{"bufferView": image_view, "mimeType": "image/png"}], "bufferViews": views, "accessors": accessors, "buffers": [{"byteLength": len(binary)}]}
    encoded = json.dumps(doc, separators=(",", ":")).encode()
    encoded += b" " * (-len(encoded) % 4)
    binary.extend(b"\0" * (-len(binary) % 4))
    return struct.pack("<III", 0x46546C67, 2, 28 + len(encoded) + len(binary)) + struct.pack("<I4s", len(encoded), b"JSON") + encoded + struct.pack("<I4s", len(binary), b"BIN\0") + binary


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    image = panorama()
    (OUTPUT / "panorama.png").write_bytes(image)
    (OUTPUT / "landscape.glb").write_bytes(build_scene(image))
    print("Generated original environment demo assets.")
