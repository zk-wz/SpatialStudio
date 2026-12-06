# /// script
# dependencies = ["Pillow>=10"]
# ///
"""Bake the local additive light surrounding the clock's original HH:mm glyphs.

Usage: uv run scripts/bake-clock-digit-spill.py
Only needed when changing the donor glyphs or light profile; the APK ships the PNG.
"""
from pathlib import Path
from struct import iter_unpack, unpack

from PIL import Image, ImageDraw, ImageFilter

ASSETS = Path(__file__).resolve().parents[1] / 'SpatialStudio/spatial-window-host/src/main/assets/models/Clock'
TILE = 128
CELL_METRES = .054  # Same physical, square UV cell for every ClockGlyphBook.timeSpill quad.


def glyph(stream):
    nv, ni = unpack('>II', stream.read(8))
    vertices = [v[:2] for v in iter_unpack('>6f', stream.read(nv * 24))]
    indices = [i for i, in iter_unpack('>H', stream.read(ni * 2))]
    return vertices, indices


def light_tile(vertices, indices):
    x, y = zip(*vertices)
    cx, cy = (min(x) + max(x)) / 2, (min(y) + max(y)) / 2
    scale = TILE / CELL_METRES
    vertices = [(TILE / 2 + (x - cx) * scale, TILE / 2 - (y - cy) * scale) for x, y in vertices]
    mask = Image.new('L', (TILE, TILE))
    draw = ImageDraw.Draw(mask)
    for i in range(0, len(indices), 3):
        draw.polygon([vertices[k] for k in indices[i:i + 3]], fill=255)
    # Tight core and a weak skirt, in linear light. Black outside contributes nothing to ADD.
    tight = mask.filter(ImageFilter.GaussianBlur(.00085 * scale))
    skirt = mask.filter(ImageFilter.GaussianBlur(.00185 * scale))
    energy = Image.blend(tight, skirt, .22)
    def srgb(linear):
        return round(255 * (12.92 * linear if linear < .0031308 else 1.055 * linear ** (1 / 2.4) - .055))
    return Image.merge('RGB', tuple(energy.point([srgb(v / 255 * gain) for v in range(256)]) for gain in (.19, .27, .33)))


def main():
    atlas = Image.new('RGB', (TILE * 4, TILE * 4))
    with (ASSETS / 'glyphs.bin').open('rb') as stream:
        glyph(stream)  # Separate rigid divider; only the hours and minutes emit a halo.
        count, = unpack('>H', stream.read(2))
        for _ in range(count):
            char, _advance = unpack('>Hf', stream.read(6))
            slot = char - ord('0')  # ':' immediately follows '9'.
            atlas.paste(light_tile(*glyph(stream)), (slot % 4 * TILE, slot // 4 * TILE))
    atlas.save(ASSETS / 'DigitSpill.png', optimize=True)


if __name__ == '__main__':
    main()
